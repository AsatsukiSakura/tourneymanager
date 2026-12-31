package com.tourneymanager;

import com.tourneymanager.prelim.SwissPlanner;
import com.tourneymanager.registration.RegistrationMapper;
import com.tourneymanager.registration.RegistrationStatus;
import com.tourneymanager.support.ApiTestBase;
import com.tourneymanager.tournament.TournamentMapper;
import com.tourneymanager.tournament.TournamentStatus;
import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Transactional(propagation = Propagation.NOT_SUPPORTED)
class TournamentWriteConcurrencyTest extends ApiTestBase {
    @Autowired HikariDataSource dataSource;
    @Autowired JdbcTemplate jdbc;
    @Autowired RegistrationMapper registrations;
    @Autowired TournamentMapper tournaments;
    @Autowired TransactionTemplate transactions;
    private long id;
    private String host;
    private String base;

    private void setup(String extra) throws Exception {
        host = login(19200);
        id = createTournament(host, extra);
        base = "/api/tournaments/" + id;
        setStatus(id, host, "REGISTRATION");
    }

    @AfterEach
    void cleanup() {
        if (id == 0) return;
        jdbc.update("DELETE FROM br_rooms WHERE tournament_id = ?", id);
        jdbc.update("DELETE FROM bracket_matches WHERE tournament_id = ?", id);
        jdbc.update("DELETE FROM entrants WHERE tournament_id = ?", id);
        jdbc.update("DELETE FROM tournaments WHERE id = ?", id);
    }

    private List<Integer> race(Callable<ResultActions> first, Callable<ResultActions> second) throws Exception {
        var pool = Executors.newFixedThreadPool(2);
        var start = new CyclicBarrier(2);
        try {
            var results = List.of(first, second).stream().map(action -> pool.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                return action.call().andReturn().getResponse().getStatus();
            })).toList();
            return List.of(results.get(0).get(15, TimeUnit.SECONDS), results.get(1).get(15, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
            pool.awaitTermination(5, TimeUnit.SECONDS);
        }
    }

    @Test
    void startingIcpcAndWithdrawingTheOnlyTeamCannotBothSucceed() throws Exception {
        setup("\"format\":\"ICPC\",\"teamMinSize\":1,\"teamMaxSize\":1");
        String captain = login(19220);
        long team = body(post(base + "/teams", captain, Map.of("name", "Solo", "rank", 3000))).get("id").asLong();
        String path = "/api/teams/" + team;
        post(path + "/submit", captain, null).andExpect(status().isOk());
        post(path + "/review", host, Map.of("status", "APPROVED")).andExpect(status().isOk());
        post(base + "/icpc/problems", host, Map.of("beatmapId", 111, "artist", "A", "title", "T"))
                .andExpect(status().isCreated());
        var results = race(() -> post(base + "/icpc/start", host, null), () -> post(path + "/withdraw", captain, null));
        assertThat(results).isIn(List.of(200, 409), List.of(400, 200));
        var board = body(get(base + "/icpc", host));
        assertThat(board.get("standings").size()).isEqualTo(results.get(0) == 200 ? 1 : 0);
    }

    @Test
    void nextRoundRechecksTheSnapshotAfterCalculatingWithoutATransaction() throws Exception {
        setup("\"prelimFormat\":\"SWISS\"");
        setStatus(id, host, "QUALIFIERS");
        for (int i = 0; i < 4; i++) {
            jdbc.update("INSERT INTO entrants(tournament_id,kind,display_name) VALUES (?,'PLAYER',?)", id, "Player " + i);
        }
        String swiss = base + "/swiss";
        var matches = body(post(swiss + "/start", host, null).andExpect(status().isOk())).at("/rounds/0/matches");
        for (var match : matches) {
            post("/api/matches/" + match.get("id").asLong() + "/forfeit", host,
                    Map.of("winnerEntrantId", match.at("/entrant1/entrantId").asLong())).andExpect(status().isOk());
        }
        var planning = new CountDownLatch(1);
        var resume = new CountDownLatch(1);
        var executor = Executors.newSingleThreadExecutor();
        try {
            var pending = executor.submit(() -> {
                try (var ignored = Mockito.mockStatic(SwissPlanner.class, invocation -> {
                    assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
                    assertThat(dataSource.getHikariPoolMXBean().getActiveConnections()).isZero();
                    planning.countDown();
                    assertThat(resume.await(10, TimeUnit.SECONDS)).isTrue();
                    return invocation.callRealMethod();
                })) {
                    return post(swiss + "/next-round", host, null);
                }
            });
            assertThat(planning.await(10, TimeUnit.SECONDS)).isTrue();
            long winner = matches.at("/0/entrant1/entrantId").asLong();
            put(swiss + "/tiebreak", host, Map.of("items", List.of(Map.of("entrantId", winner, "tiebreakOrder", 1))))
                    .andExpect(status().isOk());
            resume.countDown();
            var stale = pending.get(10, TimeUnit.SECONDS).andExpect(status().isConflict());
            assertThat(body(stale).get("code").asText()).isEqualTo("SWISS_PAIRING_CHANGED");
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM bracket_matches WHERE tournament_id=? AND round_number=2",
                    Integer.class, id)).isZero();
            post(swiss + "/next-round", host, null).andExpect(status().isOk());
        } finally {
            resume.countDown();
            executor.shutdownNow();
            executor.awaitTermination(5, TimeUnit.SECONDS);
        }
    }

    @Test
    void lastSeatAndExclusiveCoachAreSerialized() throws Exception {
        setup("\"format\":\"TEAM_PREMADE\",\"coachEnabled\":true,\"teamMinSize\":2,\"teamMaxSize\":2");
        String captain = login(19201);
        String a = login(19202);
        String b = login(19203);
        long team = body(post(base + "/teams", captain, Map.of("name", "First"))).get("id").asLong();
        long other = body(post(base + "/teams", login(19204), Map.of("name", "Other"))).get("id").asLong();
        String path = "/api/teams/" + team;
        long first = body(post(path + "/invite", captain, Map.of("osuUserId", 19202))).get("id").asLong();
        long second = body(post(path + "/invite", captain, Map.of("osuUserId", 19203))).get("id").asLong();
        assertThat(race(() -> post(path + "/invitations/" + first + "/accept", a, null),
                () -> post(path + "/invitations/" + second + "/accept", b, null))).containsExactlyInAnyOrder(200, 409);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM team_members WHERE team_id = ? AND status='ACTIVE'",
                Integer.class, team)).isEqualTo(2);
        long coach = body(post(base + "/coaches/registrations", login(19205), Map.of("note", "coach"))
                .andExpect(status().isCreated())).get("id").asLong();
        post(base + "/coaches/" + coach + "/review", host, Map.of("status", "APPROVED")).andExpect(status().isOk());
        var assign = Map.of("coachRegistrationId", coach);
        assertThat(race(() -> put(path + "/coach", host, assign),
                () -> put("/api/teams/" + other + "/coach", host, assign))).containsExactlyInAnyOrder(200, 409);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM teams WHERE coach_registration_id = ?",
                Integer.class, coach)).isEqualTo(1);
    }

    @Test
    void twoCaptainsGetDistinctOrders() throws Exception {
        setup("\"format\":\"TEAM_DRAFT\",\"draftTiming\":\"BEFORE_QUALIFIERS\",\"teamMinSize\":2,\"teamMaxSize\":2");
        long[] regs = new long[2];
        for (int i = 0; i < 2; i++) {
            regs[i] = body(post(base + "/registrations", login(19301 + i), Map.of("rank", 300, "captainVolunteer", true)))
                    .get("id").asLong();
            post(base + "/registrations/" + regs[i] + "/review", host, Map.of("status", "APPROVED")).andExpect(status().isOk());
        }
        assertThat(race(() -> post(base + "/draft/captains", host, Map.of("registrationId", regs[0], "teamName", "Alpha")),
                () -> post(base + "/draft/captains", host, Map.of("registrationId", regs[1], "teamName", "Beta"))))
                .containsExactly(201, 201);
        assertThat(jdbc.queryForList("SELECT draft_order FROM draft_captains WHERE tournament_id = ? ORDER BY draft_order",
                Integer.class, id)).containsExactly(1, 2);
    }

    @Test
    void simultaneousFirstPicksStayUnique() throws Exception {
        setup("\"format\":\"BATTLE_ROYALE\"");
        String player = login(19401);
        long reg = body(post(base + "/registrations", player, Map.of("rank", 300))).get("id").asLong();
        long entrant = body(post(base + "/registrations/" + reg + "/review", host, Map.of("status", "APPROVED")))
                .get("entrantId").asLong();
        String rooms = base + "/battle-royale/rooms";
        long roomId = body(post(rooms, host, Map.of("code", "A", "name", "Test"))).at("/summary/id").asLong();
        post(rooms + "/" + roomId + "/players", host, Map.of("entrantId", entrant)).andExpect(status().isOk());
        String path = rooms + "/" + roomId + "/self-pick";
        assertThat(race(() -> put(path, player, Map.of("beatmapId", 1, "title", "One", "artist", "A")),
                () -> put(path, player, Map.of("beatmapId", 2, "title", "Two", "artist", "B")))).containsExactly(200, 200);
        put(path, player, Map.of("beatmapId", 3, "title", "Three", "artist", "C")).andExpect(status().isOk());
        assertThat(jdbc.queryForList("SELECT beatmap_id FROM br_room_maps WHERE room_id = ?", Long.class, roomId))
                .containsExactly(3L);
    }

    @Test
    void staleReviewAndTransitionCannotOverwriteCommittedDecisions() throws Exception {
        setup(null);
        String player = login(19501);
        long reg = body(post(base + "/registrations", player, Map.of("rank", 500))).get("id").asLong();
        var worker = Executors.newSingleThreadExecutor();
        try {
            transactions.executeWithoutResult(tx -> {
                var stale = registrations.findById(reg).orElseThrow();
                var expected = stale.getStatus();
                stale.setStatus(RegistrationStatus.APPROVED);
                try {
                    worker.submit(() -> post(base + "/registrations/me/withdraw", player, null)
                            .andExpect(status().isOk())).get(10, TimeUnit.SECONDS);
                } catch (Exception e) {
                    throw new AssertionError(e);
                }
                assertThat(registrations.review(stale, expected)).isZero();
            });
            setStatus(id, host, "QUALIFIERS");
            transactions.executeWithoutResult(tx -> {
                var old = tournaments.findById(id).orElseThrow();
                try {
                    worker.submit(() -> post(base + "/status", host, Map.of("status", "ARCHIVED"))
                            .andExpect(status().isOk())).get(10, TimeUnit.SECONDS);
                } catch (Exception e) {
                    throw new AssertionError(e);
                }
                assertThat(tournaments.updateStatus(id, old.getStatus(), TournamentStatus.BRACKET)).isZero();
            });
            assertThat(registrations.findById(reg).orElseThrow().getStatus()).isEqualTo(RegistrationStatus.WITHDRAWN);
            assertThat(tournaments.findById(id).orElseThrow().getStatus()).isEqualTo(TournamentStatus.ARCHIVED);
        } finally {
            worker.shutdownNow();
        }
    }
}
