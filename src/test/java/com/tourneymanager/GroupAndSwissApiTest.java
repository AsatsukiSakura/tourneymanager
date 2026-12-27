package com.tourneymanager;

import com.fasterxml.jackson.databind.JsonNode;
import com.tourneymanager.support.ApiTestBase;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class GroupAndSwissApiTest extends ApiTestBase {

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
}
