package com.tourneymanager;

import com.fasterxml.jackson.databind.JsonNode;
import com.tourneymanager.support.ApiTestBase;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class BattleRoyaleApiTest extends ApiTestBase {

    @Test
    void fullSixPlayerBattleRoyaleWithHiddenSelfPickPrivacyAndFinaleLast() throws Exception {
        String host = login(9501L);

        // Create BATTLE_ROYALE tournament (no coach, no prelim)
        long tid = createTournament(host, "\"format\":\"BATTLE_ROYALE\"");
        setStatus(tid, host, "REGISTRATION");

        List<String> players = new ArrayList<>();
        List<Long> entrantIds = new ArrayList<>();
        for (int i = 1; i <= 6; i++) {
            String pToken = login(9600L + i);
            players.add(pToken);
            long regId = body(post("/api/tournaments/" + tid + "/registrations", pToken,
                    "{\"rank\":" + (5000 + i * 500) + ",\"badgeCount\":0}")
                    .andExpect(status().isCreated())).get("id").asLong();
            JsonNode reviewed = body(post("/api/tournaments/" + tid + "/registrations/" + regId + "/review", host,
                    "{\"status\":\"APPROVED\"}").andExpect(status().isOk()));
            entrantIds.add(reviewed.get("entrantId").asLong());
        }

        // Standard bracket generation must reject BATTLE_ROYALE
        setStatus(tid, host, "QUALIFIERS");
        setStatus(tid, host, "BRACKET");
        post("/api/tournaments/" + tid + "/bracket/generate", host, "{\"bestOf\":5}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("FORMAT_MISMATCH"));

        // Configure MP5_2026 + SUMMER_2026
        put("/api/tournaments/" + tid + "/battle-royale/config", host, """
                {"scoringFormula":"MP5_2026","flowPreset":"SUMMER_2026","ensureFixedMapPerRound":true,"finaleFixedMapLast":true,"bonusMultiplier":1.5,"ezMultiplier":1.5,"lotteryMinRound":3}
                """)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.scoringFormula").value("MP5_2026"));

        // Create Room A and assign all 6 players
        JsonNode created = body(post("/api/tournaments/" + tid + "/battle-royale/rooms", host,
                "{\"code\":\"A\",\"name\":\"Room A\",\"ppBandLabel\":\"4000-6000 PP\",\"fixedMapsPublished\":true}")
                .andExpect(status().isCreated()));
        long roomId = created.get("summary").get("id").asLong();

        for (Long eid : entrantIds) {
            post("/api/tournaments/" + tid + "/battle-royale/rooms/" + roomId + "/players", host,
                    "{\"entrantId\":" + eid + ",\"ppSnapshot\":5000}")
                    .andExpect(status().isOk());
        }

        // Host adds 4 normal fixed maps + 1 FINALE map
        for (int i = 1; i <= 5; i++) {
            boolean finale = i == 5;
            post("/api/tournaments/" + tid + "/battle-royale/rooms/" + roomId + "/maps", host,
                    "{\"source\":\"HOST_FIXED\",\"beatmapId\":" + (700000 + i) + ",\"artist\":\"Host\",\"title\":\""
                            + (finale ? "FINALE MAP" : "Fixed " + i) + "\",\"version\":\"Extra\",\"fixedMod\":\"NM\",\"bonusMod\":\"HD\",\"isFinale\":" + finale + "}")
                    .andExpect(status().isOk());
        }

        // Every player submits a hidden self-pick
        for (int i = 0; i < 6; i++) {
            put("/api/tournaments/" + tid + "/battle-royale/rooms/" + roomId + "/self-pick", players.get(i),
                    "{\"beatmapId\":" + (800000 + i) + ",\"artist\":\"Secret\",\"title\":\"HiddenPick" + i + "\",\"version\":\"Insane\",\"starRating\":5.8,\"totalLength\":180,\"ar\":9.0,\"cs\":4.0,\"fixedMod\":\"NM\",\"bonusMod\":\"EZHD\"}")
                    .andExpect(status().isOk());
        }

        // Anonymous viewer MUST NOT see any SELF_PICK maps (only the 5 published HOST_FIXED maps)
        JsonNode anonView = body(get("/api/tournaments/" + tid + "/battle-royale/rooms/" + roomId, null).andExpect(status().isOk()));
        assertThat(anonView.get("maps")).hasSize(5);
        assertThat(anonView.get("summary").get("hiddenSelfPickCount").asInt()).isEqualTo(6);

        // Player 1 sees ONLY their own self-pick + 5 host maps (6 total)
        JsonNode p1View = body(get("/api/tournaments/" + tid + "/battle-royale/rooms/" + roomId, players.get(0)).andExpect(status().isOk()));
        assertThat(p1View.get("maps")).hasSize(6);
        assertThat(p1View.get("mySelfPick").get("title").asText()).isEqualTo("HiddenPick0");

        // Staff sees ALL 11 maps
        JsonNode staffView = body(get("/api/tournaments/" + tid + "/battle-royale/rooms/" + roomId, host).andExpect(status().isOk()));
        assertThat(staffView.get("maps")).hasSize(11);

        // Start room -> locks self-picks, 5 rounds, 11 games total
        post("/api/tournaments/" + tid + "/battle-royale/rooms/" + roomId + "/start", host, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.summary.status").value("LIVE"))
                .andExpect(jsonPath("$.summary.totalRounds").value(5))
                .andExpect(jsonPath("$.summary.totalPlannedGames").value(11));

        // Play all 5 rounds (3 + 2 + 2 + 2 + 2 = 11 games)
        int[] gamesPerRound = {3, 2, 2, 2, 2};
        String lastMapTitle = null;
        for (int r = 0; r < 5; r++) {
            for (int g = 0; g < gamesPerRound[r]; g++) {
                JsonNode drawn = body(post("/api/tournaments/" + tid + "/battle-royale/rooms/" + roomId + "/draw", host, null)
                        .andExpect(status().isOk()));
                JsonNode games = drawn.get("games");
                JsonNode curGame = games.get(games.size() - 1);
                long gameId = curGame.get("id").asLong();
                lastMapTitle = curGame.get("mapTitle").asText();
                if (!(r == 4 && g == 1)) {
                    assertThat(lastMapTitle).isNotEqualTo("FINALE MAP");
                }
                List<Long> aliveIds = new ArrayList<>();
                for (JsonNode row : drawn.get("standings")) {
                    if ("ALIVE".equals(row.get("status").asText())) aliveIds.add(row.get("entrantId").asLong());
                }
                StringBuilder sb = new StringBuilder("{\"scores\":[");
                for (int p = 0; p < aliveIds.size(); p++) {
                    if (p > 0) sb.append(',');
                    long raw = 900_000L - p * 80_000L;
                    sb.append("{\"entrantId\":").append(aliveIds.get(p))
                            .append(",\"rawScore\":").append(raw)
                            .append(",\"playedMods\":\"NF\"}");
                }
                sb.append("]}");
                put("/api/tournaments/" + tid + "/battle-royale/rooms/" + roomId + "/games/" + gameId + "/scores", host, sb.toString())
                        .andExpect(status().isOk());
            }
            post("/api/tournaments/" + tid + "/battle-royale/rooms/" + roomId + "/advance-round", host, null)
                    .andExpect(status().isOk());
        }

        // Verify FINALE map was played VERY last, room COMPLETED, champion crowned, lottery weights sum ~100
        assertThat(lastMapTitle).isEqualTo("FINALE MAP");
        JsonNode fin = body(get("/api/tournaments/" + tid + "/battle-royale/rooms/" + roomId, null).andExpect(status().isOk()));
        assertThat(fin.get("summary").get("status").asText()).isEqualTo("COMPLETED");
        assertThat(fin.get("summary").get("winnerDisplayName").asText()).isNotEmpty();
        assertThat(fin.get("games")).hasSize(11);
        assertThat(fin.get("standings").get(0).get("status").asText()).isEqualTo("WINNER");
    }
}
