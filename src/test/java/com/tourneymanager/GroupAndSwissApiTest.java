package com.tourneymanager;

import com.fasterxml.jackson.databind.JsonNode;
import com.tourneymanager.support.ApiTestBase;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class GroupAndSwissApiTest extends ApiTestBase {
    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void swissByeAllowsResetUntilARealMatchStarts() throws Exception {
        String host = login(18791);
        long id = createTournament(host, "\"prelimFormat\":\"SWISS\"");
        setStatus(id, host, "REGISTRATION");
        setStatus(id, host, "QUALIFIERS");
        for (int i = 0; i < 5; i++) {
            jdbc.update("INSERT INTO entrants(tournament_id,kind,display_name) VALUES (?,'PLAYER',?)", id, "Player " + i);
        }
        String base = "/api/tournaments/" + id + "/swiss";
        post(base + "/start", host, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.eligibleCount").value(5))
                .andExpect(jsonPath("$.completedMatches").value(1))
                .andExpect(jsonPath("$.canReset").value(true));
        Long matchId = jdbc.queryForObject("SELECT MIN(id) FROM bracket_matches WHERE tournament_id=? AND status='SCHEDULED'", Long.class, id);
        post("/api/matches/" + matchId + "/start", host, null).andExpect(status().isOk());
        get(base, host).andExpect(jsonPath("$.canReset").value(false));
        post(base + "/reset", host, null).andExpect(status().isConflict());
    }

    @Test
    void oversizedSwissFieldFailsBeforePersistingEntriesOrMatches() throws Exception {
        String host = login(18790);
        long id = createTournament(host, "\"prelimFormat\":\"SWISS\"");
        setStatus(id, host, "REGISTRATION");
        setStatus(id, host, "QUALIFIERS");
        for (int i = 0; i < 257; i++) {
            jdbc.update("INSERT INTO entrants(tournament_id,kind,display_name) VALUES (?,'PLAYER',?)", id, "Player " + i);
        }
        post("/api/tournaments/" + id + "/swiss/start", host, null).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("TOO_MANY_ENTRANTS"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM swiss_entries WHERE tournament_id=?", Integer.class, id)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM bracket_matches WHERE tournament_id=?", Integer.class, id)).isZero();
    }


    @ParameterizedTest
    @ValueSource(strings = {"GROUP_STAGE", "SWISS", "SWISS_NEXT"})
    void withdrawnEntrantsBlockPublicationAndKeepHistory(String scenario) throws Exception {
        String host = login(18100);
        boolean groups = scenario.equals("GROUP_STAGE");
        boolean nextRound = scenario.equals("SWISS_NEXT");
        long id = createTournament(host, "\"prelimFormat\":\"" + (groups ? "GROUP_STAGE" : "SWISS") + "\"");
        String base = "/api/tournaments/" + id;
        setStatus(id, host, "REGISTRATION");
        List<Long> ids = new ArrayList<>();
        for (long osu = 18101; osu <= 18104; osu++) {
            long reg = body(post(base + "/registrations", login(osu), Map.of("rank", 500))).get("id").asLong();
            ids.add(body(post(base + "/registrations/" + reg + "/review", host, Map.of("status", "APPROVED")))
                    .get("entrantId").asLong());
        }
        setStatus(id, host, "QUALIFIERS");
        JsonNode rounds;
        if (groups) {
            put(base + "/groups/config", host, Map.of("groupCount", 2, "advanceWbPerGroup", 1, "advanceLbPerGroup", 0))
                    .andExpect(status().isOk());
            String assign = base + "/groups/assign";
            JsonNode valid = body(post(assign, host, manualGroups(ids, "AABB")).andExpect(status().isOk()));
            for (String invalid : List.of("ABBB", "AAB", "AAAA", "AABC")) {
                post(assign, host, manualGroups(ids, invalid)).andExpect(status().isBadRequest())
                        .andExpect(jsonPath("$.code").value("INVALID_ASSIGNMENT"));
                assertThat(body(get(base + "/groups", host))).isEqualTo(valid);
            }
            rounds = body(post(base + "/groups/generate-matches", host, null)
                    .andExpect(status().isOk())).get("groups");
            assertThat(rounds).hasSize(2);
            rounds.forEach(group -> assertThat(group.get("matches")).hasSize(1));
        } else {
            put(base + "/swiss/config", host, Map.of("mode", "FIXED_ROUNDS", "totalRounds", nextRound ? 2 : 1,
                    "advanceWbCount", 2, "advanceLbCount", 0)).andExpect(status().isOk());
            rounds = body(post(base + "/swiss/start", host, null).andExpect(status().isOk())).get("rounds");
        }
        for (JsonNode round : rounds) {
            for (JsonNode match : round.get("matches")) {
                post("/api/matches/" + match.get("id") + "/forfeit", host,
                        Map.of("winnerEntrantId", match.at("/entrant1/entrantId").asLong())).andExpect(status().isOk());
            }
        }
        String winner = login(rounds.at("/0/matches/0/entrant1/osuUserId").asLong());
        post(base + "/registrations/me/withdraw", winner, null).andExpect(status().isOk());
        if (!nextRound) {
            setStatus(id, host, "BRACKET");
        }
        post(base + (nextRound ? "/swiss/next-round" : "/bracket/generate"), host, "{}")
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PRELIM_ROSTER_CHANGED"));
        get(base + (groups ? "/groups" : "/swiss"), host)
                .andExpect(jsonPath("$.readyForBracket").value(false))
                .andExpect(jsonPath("$.completedMatches").value(2));
        get(base + "/bracket", host).andExpect(jsonPath("$.totalMatches").value(0));
    }

    private static Map<String, Object> manualGroups(List<Long> ids, String codes) {
        List<Map<String, Object>> assignments = new ArrayList<>();
        for (int i = 0; i < codes.length(); i++) {
            assignments.add(Map.of("entrantId", ids.get(i), "groupCode", codes.substring(i, i + 1), "slotNumber", i + 1));
        }
        return Map.of("mode", "MANUAL", "assignments", assignments);
    }

    @Test
    void groupStageToSplitDoubleElimWithSingleMatchGrandFinal() throws Exception {
        String host = login(9101L);

        long tid = createTournament(host,
                "\"prelimFormat\":\"GROUP_STAGE\",\"bracketType\":\"SPLIT_DOUBLE_ELIMINATION\",\"grandFinalResetEnabled\":false");
        setStatus(tid, host, "REGISTRATION");
        for (int i = 1; i <= 10; i++) {
            String player = login(9200L + i);
            long regId = body(post("/api/tournaments/" + tid + "/registrations", player,
                    "{\"rank\":" + (1000 + i * 100) + ",\"badgeCount\":0}")
                    .andExpect(status().isCreated())).get("id").asLong();
            post("/api/tournaments/" + tid + "/registrations/" + regId + "/review", host, "{\"status\":\"APPROVED\"}")
                    .andExpect(status().isOk());
        }
        setStatus(tid, host, "QUALIFIERS");

        // Configure 2x5 groups with close-loss 2-1 scoring
        put("/api/tournaments/" + tid + "/groups/config", host, """
                {"groupCount":2,"bestOf":9,"winPoints":3,"closeWinPoints":2,"closeLossPoints":1,"lossPoints":0,"advanceWbPerGroup":2,"advanceLbPerGroup":2,"dualMappoolMode":"SLOT_PARITY"}
                """)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.groupCount").value(2));

        post("/api/tournaments/" + tid + "/groups/assign", host, "{\"mode\":\"SNAKE_SEED\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.groups.length()").value(2))
                .andExpect(jsonPath("$.unassignedEntrants.length()").value(0));

        // Cannot generate bracket before group matches finish
        setStatus(tid, host, "BRACKET");
        post("/api/tournaments/" + tid + "/bracket/generate", host,
                "{\"bracketType\":\"SPLIT_DOUBLE_ELIMINATION\",\"bestOf\":5}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("GROUPS_NOT_READY"));

        JsonNode board = body(post("/api/tournaments/" + tid + "/groups/generate-matches", host, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalMatches").value(20)));

        // Complete all 20 group matches via forfeit
        for (JsonNode g : board.get("groups")) {
            for (JsonNode m : g.get("matches")) {
                long matchId = m.get("id").asLong();
                long e1 = m.get("entrant1").get("entrantId").asLong();
                post("/api/matches/" + matchId + "/forfeit", host,
                        "{\"winnerEntrantId\":" + e1 + ",\"reason\":\"test\"}")
                        .andExpect(status().isOk());
            }
        }

        get("/api/tournaments/" + tid + "/groups", null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.readyForBracket").value(true))
                .andExpect(jsonPath("$.status").value("COMPLETED"));

        // Generate Split DE knockout (10 matches); group matches remain preserved
        post("/api/tournaments/" + tid + "/bracket/generate", host,
                "{\"bracketType\":\"SPLIT_DOUBLE_ELIMINATION\",\"bestOf\":5,\"grandFinalResetEnabled\":false}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.bracketType").value("SPLIT_DOUBLE_ELIMINATION"))
                .andExpect(jsonPath("$.grandFinalResetEnabled").value(false))
                .andExpect(jsonPath("$.totalMatches").value(10));

        // Force-regenerate knockout preserves all 20 group matches!
        post("/api/tournaments/" + tid + "/bracket/generate", host,
                "{\"bracketType\":\"SPLIT_DOUBLE_ELIMINATION\",\"bestOf\":7,\"force\":true}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalMatches").value(10));
        get("/api/tournaments/" + tid + "/groups", null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalMatches").value(20));

        // Walk through the entire bracket and let LB winner win Grand Final -> immediate champion (no Reset)!
        long lastLbWinner = -1;
        for (int pass = 0; pass < 12; pass++) {
            JsonNode br = body(get("/api/tournaments/" + tid + "/bracket", null).andExpect(status().isOk()));
            boolean progressed = false;
            for (JsonNode round : br.get("rounds")) {
                for (JsonNode m : round.get("matches")) {
                    if ("SCHEDULED".equals(m.get("status").asText())
                            && !m.get("entrant1").isNull() && !m.get("entrant2").isNull()) {
                        long matchId = m.get("id").asLong();
                        boolean isGf = "GRAND_FINAL".equals(m.get("section").asText());
                        long winner = isGf
                                ? m.get("entrant2").get("entrantId").asLong()
                                : m.get("entrant1").get("entrantId").asLong();
                        if (isGf) lastLbWinner = winner;
                        post("/api/matches/" + matchId + "/forfeit", host,
                                "{\"winnerEntrantId\":" + winner + ",\"reason\":\"sim\"}")
                                .andExpect(status().isOk());
                        progressed = true;
                    }
                }
            }
            if (!progressed) break;
        }
        assertThat(lastLbWinner).isPositive();
        get("/api/tournaments/" + tid + "/bracket", null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalMatches").value(10))
                .andExpect(jsonPath("$.championEntrantId").value(lastLbWinner));
    }

    @Test
    void swissFixedRoundsAdvancesIntoSplitBracket() throws Exception {
        String host = login(9301L);

        long tid = createTournament(host,
                "\"prelimFormat\":\"SWISS\",\"bracketType\":\"SPLIT_DOUBLE_ELIMINATION\",\"grandFinalResetEnabled\":false");
        setStatus(tid, host, "REGISTRATION");
        for (int i = 1; i <= 10; i++) {
            String player = login(9400L + i);
            long regId = body(post("/api/tournaments/" + tid + "/registrations", player,
                    "{\"rank\":" + (1000 + i * 100) + ",\"badgeCount\":0}")
                    .andExpect(status().isCreated())).get("id").asLong();
            post("/api/tournaments/" + tid + "/registrations/" + regId + "/review", host, "{\"status\":\"APPROVED\"}")
                    .andExpect(status().isOk());
        }
        setStatus(tid, host, "QUALIFIERS");

        put("/api/tournaments/" + tid + "/swiss/config", host, """
                {"mode":"FIXED_ROUNDS","totalRounds":3,"winsToAdvance":3,"lossesToEliminate":3,"bestOf":9,"advanceWbCount":4,"advanceLbCount":4,"pool1UntilRound":2}
                """)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mode").value("FIXED_ROUNDS"))
                .andExpect(jsonPath("$.totalRounds").value(3));

        post("/api/tournaments/" + tid + "/swiss/start", host, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.currentRound").value(1))
                .andExpect(jsonPath("$.totalMatches").value(5));

        for (int r = 1; r <= 3; r++) {
            JsonNode sb = body(get("/api/tournaments/" + tid + "/swiss", null).andExpect(status().isOk()));
            for (JsonNode rv : sb.get("rounds")) {
                if (rv.get("roundNumber").asInt() == r) {
                    for (JsonNode m : rv.get("matches")) {
                        if ("SCHEDULED".equals(m.get("status").asText())) {
                            long e1 = m.get("entrant1").get("entrantId").asLong();
                            post("/api/matches/" + m.get("id").asLong() + "/forfeit", host,
                                    "{\"winnerEntrantId\":" + e1 + ",\"reason\":\"sim\"}")
                                    .andExpect(status().isOk());
                        }
                    }
                }
            }
            if (r < 3) {
                post("/api/tournaments/" + tid + "/swiss/next-round", host, null)
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.currentRound").value(r + 1));
            }
        }

        String swiss = "/api/tournaments/" + tid + "/swiss";
        JsonNode completed = body(get(swiss, host).andExpect(status().isOk()));
        List<Map<String, Object>> orders = new ArrayList<>();
        for (JsonNode row : completed.get("standings")) {
            if (row.get("tied").asBoolean()) {
                orders.add(Map.of("entrantId", row.get("entrantId").asLong(), "tiebreakOrder", row.get("initialSeed").asInt()));
            }
        }
        if (!orders.isEmpty()) {
            put(swiss + "/tiebreak", host, Map.of("items", orders)).andExpect(status().isOk());
        }
        get("/api/tournaments/" + tid + "/swiss", null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.readyForBracket").value(true))
                .andExpect(jsonPath("$.status").value("COMPLETED"));

        setStatus(tid, host, "BRACKET");
        post("/api/tournaments/" + tid + "/bracket/generate", host,
                "{\"bracketType\":\"SPLIT_DOUBLE_ELIMINATION\",\"bestOf\":11}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalMatches").value(10));
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 2})
    void onlyCrossZoneTiesRequireAPlayoffOrder(int wb) throws Exception {
        String host = login(18200);
        long id = createTournament(host, "\"prelimFormat\":\"SWISS\"");
        String base = "/api/tournaments/" + id;
        setStatus(id, host, "REGISTRATION");
        for (int i = 1; i <= 4; i++) {
            long reg = body(post(base + "/registrations", login(18200 + i), Map.of("rank", i))).get("id").asLong();
            post(base + "/registrations/" + reg + "/review", host, Map.of("status", "APPROVED")).andExpect(status().isOk());
        }
        setStatus(id, host, "QUALIFIERS");
        put(base + "/swiss/config", host, Map.of("mode", "FIXED_ROUNDS", "bestOf", 1, "totalRounds", 1,
                "advanceWbCount", wb, "advanceLbCount", 2 - wb)).andExpect(status().isOk());
        var matches = body(post(base + "/swiss/start", host, null).andExpect(status().isOk())).at("/rounds/0/matches");
        List<Map<String, Object>> order = new ArrayList<>();
        for (var match : matches) {
            long winner = match.at("/entrant1/entrantId").asLong();
            post("/api/matches/" + match.get("id").asLong() + "/forfeit", host, Map.of("winnerEntrantId", winner))
                    .andExpect(status().isOk());
            order.add(Map.of("entrantId", winner, "tiebreakOrder", order.size() + 1));
        }
        setStatus(id, host, "BRACKET");
        get(base + "/swiss", host).andExpect(jsonPath("$.readyForBracket").value(wb == 2));
        if (wb == 1) {
            post(base + "/bracket/generate", host, "{}").andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("UNRESOLVED_QUALIFICATION_TIE"));
            put(base + "/swiss/tiebreak", host, Map.of("items", order)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.readyForBracket").value(true));
        }
        post(base + "/bracket/generate", host, "{}").andExpect(status().isOk());
        put(base + "/swiss/tiebreak", host, Map.of("items", order)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("BRACKET_EXISTS"));
    }
}
