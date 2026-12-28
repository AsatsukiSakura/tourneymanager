package com.tourneymanager;

import com.fasterxml.jackson.databind.JsonNode;
import com.tourneymanager.battleroyale.BrGameStatus;
import com.tourneymanager.battleroyale.BrRoomGame;
import com.tourneymanager.battleroyale.BrRoomGameMapper;
import com.tourneymanager.support.ApiTestBase;
import com.tourneymanager.support.OsuStubServer;
import com.tourneymanager.support.OsuStubServer.StubResponse;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import com.zaxxer.hikari.HikariDataSource;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** mp link import for knockout matches and qualifier lobbies, against a stubbed osu! API. */
class MpImportApiTest extends ApiTestBase {
    private static final OsuStubServer STUB = new OsuStubServer();

    @DynamicPropertySource
    static void osuProperties(DynamicPropertyRegistry registry) {
        registry.add("tourney.osu.client-id", () -> "4242");
        registry.add("tourney.osu.client-secret", () -> "stub-secret");
        registry.add("tourney.osu.token-url", () -> STUB.baseUrl() + "/oauth/token");
        registry.add("tourney.osu.api-base-url", () -> STUB.baseUrl() + "/api/v2");
        registry.add("tourney.osu.cache-ttl", () -> "0s");
    }

    @Autowired
    com.tourneymanager.osu.OsuApiClient osuApiClient;

    @Autowired
    BrRoomGameMapper roomGames;

    @Autowired HikariDataSource dataSource;
    @Autowired JdbcTemplate jdbc;

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void slowMetadataDoesNotHoldAConnectionOrWriteAfterArchival() throws Exception {
        String host = login(19600);
        long id = createTournament(host, null);
        var executor = Executors.newSingleThreadExecutor();
        var waiting = new CountDownLatch(1);
        var resume = new CountDownLatch(1);
        try {
            long pool = body(post("/api/tournaments/" + id + "/stages", host, Map.of("name", "Q", "type", "QUALIFIERS"))
                    .andExpect(status().isCreated())).at("/mappool/id").asLong();
            String path = "/api/v2/beatmaps/456";
            STUB.setDefault(path, StubResponse.json(200, """
                    {"id":456,"version":"Extra","beatmapset":{"artist":"A","title":"Song"}}
                    """));
            STUB.beforeReply(p -> {
                if (!path.equals(p)) return;
                waiting.countDown();
                try {
                    resume.await(8, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            });
            var result = executor.submit(() -> post("/api/mappools/" + pool + "/slots", host,
                    Map.of("category", "NM", "orderIndex", 1, "beatmapId", 456)));
            assertThat(waiting.await(5, TimeUnit.SECONDS)).isTrue();
            assertThat(dataSource.getHikariPoolMXBean().getActiveConnections()).isZero();
            get("/api/tournaments", null).andExpect(status().isOk());
            setStatus(id, host, "ARCHIVED");
            resume.countDown();
            result.get(8, TimeUnit.SECONDS).andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("TOURNAMENT_ARCHIVED"));
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM mappool_slots WHERE mappool_id = ?", Integer.class, pool)).isZero();
        } finally {
            resume.countDown();
            executor.shutdownNow();
            executor.awaitTermination(5, TimeUnit.SECONDS);
            jdbc.update("DELETE FROM tournaments WHERE id = ?", id);
        }
    }

    @AfterAll
    static void stopStub() {
        STUB.close();
    }

    @BeforeEach
    void stub() {
        STUB.reset();
        osuApiClient.clearCaches();
        STUB.setDefault("/oauth/token", StubResponse.json(200, "{\"access_token\":\"t\",\"expires_in\":86400}"));
    }

    private static String score(long user, long value, boolean pass) {
        return "{\"user_id\":" + user + ",\"score\":" + value + ",\"accuracy\":0.97,\"max_combo\":500,\"pass\":" + pass + "}";
    }

    private static String game(long id, long beatmapId, String mods, String... scores) {
        return "{\"id\":" + id + ",\"game\":{\"id\":" + id + ",\"beatmap_id\":" + beatmapId + ",\"mods\":[" + mods + "],\"beatmap\":{\"title\":\"Map " + beatmapId
                + "\"},\"scores\":[" + String.join(",", scores) + "]}}";
    }

    private String slot(String category, int order, long beatmapId) {
        return "{\"category\":\"" + category + "\",\"orderIndex\":" + order + ",\"beatmapId\":" + beatmapId
                + ",\"artist\":\"A\",\"title\":\"T" + beatmapId + "\",\"version\":\"V\"}";
    }

    @Test
    void knockoutImportClassifiesWarmupReplayAndDisconnect() throws Exception {
        String host = login(700L);
        long id = createTournament(host, null);
        setStatus(id, host, "REGISTRATION");
        Map<Long, Long> entrantByOsu = new HashMap<>();
        for (long osu : new long[]{701, 702}) {
            String player = login(osu);
            long reg = body(post("/api/tournaments/" + id + "/registrations", player, "{\"rank\":500}")).get("id").asLong();
            entrantByOsu.put(osu, body(post("/api/tournaments/" + id + "/registrations/" + reg + "/review", host,
                    "{\"status\":\"APPROVED\"}")).get("entrantId").asLong());
        }
        setStatus(id, host, "QUALIFIERS");
        setStatus(id, host, "BRACKET");
        JsonNode bracket = body(post("/api/tournaments/" + id + "/bracket/generate", host, "{\"bestOf\":3}").andExpect(status().isOk()));
        JsonNode match = bracket.get("rounds").get(0).get("matches").get(0);
        long matchId = match.get("id").asLong();
        long stageId = match.get("stageId").asLong();
        long pool = -1;
        for (JsonNode s : body(get("/api/tournaments/" + id + "/stages", host))) {
            if (s.get("id").asLong() == stageId) pool = s.at("/mappool/id").asLong();
        }
        post("/api/mappools/" + pool + "/slots", host, slot("NM", 1, 101)).andExpect(status().isCreated());
        post("/api/mappools/" + pool + "/slots", host, slot("FM", 1, 101)).andExpect(status().isCreated());
        post("/api/mappools/" + pool + "/slots", host, slot("HD", 1, 102)).andExpect(status().isCreated());
        post("/api/mappools/" + pool + "/slots", host, slot("DT", 1, 103)).andExpect(status().isCreated());
        boolean osu701First = match.at("/entrant1/osuUserId").asLong() == 701;
        long e701 = entrantByOsu.get(701L);

        STUB.setDefault("/api/v2/matches/9001", StubResponse.json(200, "{\"match\":{\"id\":9001},\"events\":["
                + game(1, 999, "", score(701, 100, true), score(702, 200, true)) + ","          // warmup: not in pool
                + game(2, 101, "", score(701, 900_000, true), score(702, 800_000, true)) + "," // NM1: 701 wins
                + game(3, 102, "\"HD\"", score(701, 50_000, false), score(702, 700_000, true)) + "," // HD1: fail → review
                + game(4, 101, "", score(701, 600_000, true), score(702, 650_000, true)) + "," // NM1 replayed: 702 wins
                + game(5, 103, "{\"acronym\":\"DT\"}", score(701, 990_000, true), score(702, 100_000, true), score(555, 5, true)) + ","
                + game(6, 101, "\"FM\"") + "," // Scoreless games still exercise slot selection without changing the result.
                + game(7, 101, "\"FREEMOD\"")
                + "]}"));

        post("/api/matches/" + matchId + "/import", host, "{\"mpLink\":\"9001\"}").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("MATCH_NOT_LIVE"));
        post("/api/matches/" + matchId + "/start", host, null).andExpect(status().isOk());
        post("/api/matches/" + matchId + "/import", host, "{\"mpLink\":\"https://evil.example/9001\"}").andExpect(status().isBadRequest());
        JsonNode summary = body(post("/api/matches/" + matchId + "/import", host,
                "{\"mpLink\":\"https://osu.ppy.sh/community/matches/9001\"}").andExpect(status().isOk()));
        assertThat(summary.get("gamesFetched").asInt()).isEqualTo(7);
        assertThat(summary.get("imported").asInt()).isEqualTo(7);
        assertThat(summary.get("warmup").asInt()).isEqualTo(3);
        assertThat(summary.get("replayed").asInt()).isEqualTo(1);
        assertThat(summary.get("disconnectReview").asInt()).isEqualTo(1);
        assertThat(summary.get("unmatchedOsuUserIds").toString()).isEqualTo("[555]");

        JsonNode detail = body(get("/api/matches/" + matchId, host));
        JsonNode games = detail.get("games");
        assertThat(games.get(0).get("status").asText()).isEqualTo("WARMUP");
        assertThat(games.get(1).get("status").asText()).isEqualTo("REPLAYED");
        assertThat(games.get(1).get("reviewNote").asText()).contains("重开");
        assertThat(games.get(2).get("status").asText()).isEqualTo("DISCONNECT_REVIEW");
        assertThat(games.get(3).get("status").asText()).isEqualTo("ACTIVE");
        assertThat(games.get(3).get("slotLabel").asText()).isEqualTo("NM1");
        assertThat(games.get(4).get("slotLabel").asText()).isEqualTo("DT1");
        assertThat(games.get(4).get("mpGameId").asLong()).isEqualTo(5);
        assertThat(games.get(5).get("slotLabel").asText()).isEqualTo("FM1");
        assertThat(games.get(6).get("slotLabel").asText()).isEqualTo("FM1");
        assertThat(detail.get("pendingReviewCount").asInt()).isEqualTo(1);
        // Counted: NM1 replay (702) + DT1 (701) → 1:1 regardless of side order.
        assertThat(detail.get("entrant1Score").asInt() + detail.get("entrant2Score").asInt()).isEqualTo(2);
        assertThat(detail.get("mpLink").asText()).isEqualTo("https://osu.ppy.sh/community/matches/9001");

        // Re-import is idempotent by osu! game id.
        JsonNode again = body(post("/api/matches/" + matchId + "/import", host, "{\"mpLink\":\"9001\"}").andExpect(status().isOk()));
        assertThat(again.get("imported").asInt()).isZero();
        assertThat(again.get("skippedExisting").asInt()).isEqualTo(7);

        // Referee rules the HD1 disconnect for 701, then finalizes 2:1.
        long dcGame = games.get(2).get("id").asLong();
        patch("/api/matches/" + matchId + "/games/" + dcGame + "/review", host,
                "{\"status\":\"ACTIVE\",\"winnerEntrantId\":" + e701 + ",\"reviewNote\":\"702 judged at fault\"}").andExpect(status().isOk());
        JsonNode done = body(post("/api/matches/" + matchId + "/finalize", host, null).andExpect(status().isOk()));
        assertThat(done.get("winnerEntrantId").asLong()).isEqualTo(e701);
        assertThat(osu701First ? done.get("entrant1Score").asInt() : done.get("entrant2Score").asInt()).isEqualTo(2);

    }

    @Test
    void battleRoyaleImportsOnlyTheReplacementAndSettlesExactlySevenGames() throws Exception {
        String host = login(7310);
        long id = createTournament(host, "\"format\":\"BATTLE_ROYALE\"");
        String base = "/api/tournaments/" + id;
        setStatus(id, host, "REGISTRATION");
        List<Long> ids = new ArrayList<>();
        for (long osu : List.of(7311L, 7312L)) {
            long reg = body(post(base + "/registrations", login(osu), Map.of("rank", 500))).get("id").asLong();
            ids.add(body(post(base + "/registrations/" + reg + "/review", host, Map.of("status", "APPROVED")))
                    .get("entrantId").asLong());
        }
        setStatus(id, host, "QUALIFIERS");
        setStatus(id, host, "BRACKET");
        String rooms = base + "/battle-royale/rooms";
        long roomId = body(post(rooms, host, Map.of("code", "A", "name", "Final"))
                .andExpect(status().isCreated())).at("/summary/id").asLong();
        String room = rooms + "/" + roomId;
        for (long entrant : ids) {
            post(room + "/players", host, Map.of("entrantId", entrant)).andExpect(status().isOk());
        }
        for (int i = 0; i < 8; i++) {
            post(room + "/maps", host, Map.of("beatmapId", 1000 + i, "title", "Final", "artist", "A", "isFinale", i == 7))
                    .andExpect(status().isOk());
        }
        JsonNode maps = body(post(room + "/start", host, null).andExpect(status().isOk())).get("maps");
        var scores = Map.of("scores", List.of(Map.of("entrantId", ids.get(0), "rawScore", 100),
                Map.of("entrantId", ids.get(1), "rawScore", 90)));
        long voidId = 0;
        for (int i = 0; i < 8; i++) {
            JsonNode map = maps.get(i);
            JsonNode drawn = body(post(room + "/draw", host, Map.of("explicitMapId", map.get("id").asLong()))
                    .andExpect(status().isOk())).get("games").get(i);
            assertThat(drawn.get("roundGameIndex").asInt()).isEqualTo(Math.max(i, 1));
            long gameId = drawn.get("id").asLong();
            String path = room + "/games/" + gameId;
            if (i == 0) {
                voidId = gameId;
                put(path + "/scores", host, Map.of("voidGame", true)).andExpect(status().isOk());
            } else if (i == 1) {
                String event = game(99, map.get("beatmapId").asLong(), "", score(7311, 100, true));
                STUB.setDefault("/api/v2/matches/123", StubResponse.json(200, "{\"events\":[" + event + "]}"));
                for (int attempt = 0; attempt < 2; attempt++) {
                    post(path + "/import", host, Map.of("mpLink", "123")).andExpect(status().isOk())
                            .andExpect(jsonPath("$.games[1].mpGameId").value(99))
                            .andExpect(jsonPath("$.games[1].scores.length()").value(2))
                            .andExpect(jsonPath("$.games[1].scores[0].rawScore").value(100))
                            .andExpect(jsonPath("$.games[1].scores[1].disconnected").value(true));
                }
            } else {
                put(path + "/scores", host, scores).andExpect(status().isOk());
            }
        }
        put(room + "/games/" + voidId + "/scores", host, scores)
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("GAME_VOID"));
        post(room + "/games/" + voidId + "/import", host, Map.of("mpLink", "123"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("GAME_VOID"));
        // Simulate legacy data with eight active games. The settlement guard must stand on its own.
        BrRoomGame legacy = roomGames.findById(voidId).orElseThrow();
        legacy.setStatus(BrGameStatus.COMPLETED);
        roomGames.update(legacy);
        post(room + "/advance-round", host, null).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_ROUND_GAMES"));
        get(room, host).andExpect(jsonPath("$.summary.status").value("LIVE"))
                .andExpect(jsonPath("$.summary.winnerEntrantId").doesNotExist());
        legacy.setStatus(BrGameStatus.VOID);
        roomGames.update(legacy);
        post(room + "/advance-round", host, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.summary.completedGames").value(7))
                .andExpect(jsonPath("$.summary.winnerEntrantId").value(ids.get(0).intValue()));
    }

    @Test
    void qualifierImportAggregatesTeamScoresAndOverwrites() throws Exception {
        String host = login(720L);
        String captain = login(721L);
        String mate = login(722L);
        long id = createTournament(host, "\"format\":\"TEAM_PREMADE\",\"teamMinSize\":2,\"teamMaxSize\":2");
        setStatus(id, host, "REGISTRATION");
        long teamId = body(post("/api/tournaments/" + id + "/teams", captain, "{\"name\":\"Pair\"}")).get("id").asLong();
        long member = body(post("/api/teams/" + teamId + "/invite", captain, "{\"osuUserId\":722}")).get("id").asLong();
        post("/api/teams/" + teamId + "/invitations/" + member + "/accept", mate, null).andExpect(status().isOk());
        post("/api/teams/" + teamId + "/submit", captain, null).andExpect(status().isOk());
        long entrant = body(post("/api/teams/" + teamId + "/review", host, "{\"status\":\"APPROVED\"}")).get("entrantId").asLong();
        JsonNode stage = body(post("/api/tournaments/" + id + "/stages", host, "{\"name\":\"Q\",\"type\":\"QUALIFIERS\"}"));
        long pool = stage.at("/mappool/id").asLong();
        post("/api/mappools/" + pool + "/slots", host, slot("NM", 1, 201)).andExpect(status().isCreated());
        post("/api/mappools/" + pool + "/slots", host, slot("HR", 1, 202)).andExpect(status().isCreated());
        setStatus(id, host, "QUALIFIERS");
        long session = body(post("/api/tournaments/" + id + "/qualifier-sessions", host,
                "{\"stageId\":" + stage.get("id").asLong() + ",\"name\":\"Lobby\"}")).get("id").asLong();

        STUB.setDefault("/api/v2/matches/7001", StubResponse.json(200, "{\"match\":{\"id\":7001},\"events\":["
                + game(11, 201, "", score(721, 400_000, true), score(722, 350_000, true), score(999, 1, true)) + ","
                + game(12, 202, "\"HR\"", score(721, 300_000, true), score(722, 310_000, true)) + ","
                + game(13, 888, "", score(721, 1, true)) + ","                       // warmup map
                + game(14, 201, "", score(721, 500_000, true), score(722, 450_000, true)) // NM1 replay: last wins
                + "]}"));
        JsonNode summary = body(post("/api/qualifier-sessions/" + session + "/import", host, "{\"mpLink\":\"7001\"}")
                .andExpect(status().isOk()));
        assertThat(summary.get("imported").asInt()).isEqualTo(2);
        assertThat(summary.get("overwritten").asInt()).isEqualTo(1);
        assertThat(summary.get("ignoredWarmup").asInt()).isEqualTo(1);
        assertThat(summary.get("unmatchedOsuUserIds").toString()).isEqualTo("[999]");

        JsonNode detail = body(get("/api/qualifier-sessions/" + session + "/detail", host));
        Map<String, Long> byLabel = new HashMap<>();
        for (JsonNode s : detail.get("scores")) {
            assertThat(s.get("entrantId").asLong()).isEqualTo(entrant);
            assertThat(s.get("source").asText()).isEqualTo("MP_IMPORT");
            byLabel.put(s.get("slotLabel").asText(), s.get("score").asLong());
        }
        assertThat(byLabel).containsEntry("NM1", 950_000L).containsEntry("HR1", 610_000L);
        assertThat(detail.at("/session/mpMatchId").asLong()).isEqualTo(7001L);

        post("/api/qualifier-sessions/" + session + "/import", host, Map.of("mpLink", "7001"))
                .andExpect(status().isOk());
        JsonNode repeated = body(get("/api/qualifier-sessions/" + session + "/detail", host)).get("scores");
        assertThat(repeated).hasSize(2);
        for (String field : List.of("id", "score", "slotId", "gameIndex")) {
            assertThat(repeated.findValues(field)).isEqualTo(detail.get("scores").findValues(field));
        }

        // Upstream 404 is reported, not swallowed.
        STUB.setDefault("/api/v2/matches/7002", StubResponse.json(404, "{}"));
        post("/api/qualifier-sessions/" + session + "/import", host, "{\"mpLink\":\"7002\"}")
                .andExpect(status().isBadGateway()).andExpect(jsonPath("$.code").value("OSU_API_ERROR"));
        STUB.setDefault("/api/v2/matches/7003", new StubResponse(429, "{}", Map.of("Retry-After", "0")));
        post("/api/qualifier-sessions/" + session + "/import", host, "{\"mpLink\":\"7003\"}")
                .andExpect(status().isBadGateway()).andExpect(jsonPath("$.code").value("OSU_API_RATE_LIMITED"));
    }
}
