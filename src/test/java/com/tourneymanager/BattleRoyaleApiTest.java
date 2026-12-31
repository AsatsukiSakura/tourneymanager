package com.tourneymanager;

import com.fasterxml.jackson.databind.JsonNode;
import com.tourneymanager.support.ApiTestBase;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class BattleRoyaleApiTest extends ApiTestBase {

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans = {true, false})
    void withdrawnPlayersCannotStartAndLiveCheckInIsLocked(boolean auto) throws Exception {
        String host = login(19501);
        long id = createTournament(host, "\"format\":\"BATTLE_ROYALE\"");
        setStatus(id, host, "REGISTRATION");
        String base = "/api/tournaments/" + id;
        String rooms = base + "/battle-royale/rooms";
        long[] entrants = new long[3];
        long[] regs = new long[3];
        String[] players = {login(19502), login(19503), login(19504)};
        for (int k = 0; k < 2; k++) {
            regs[k] = body(post(base + "/registrations", players[k], Map.of("rank", 2000))).get("id").asLong();
            entrants[k] = body(post(base + "/registrations/" + regs[k] + "/review", host,
                    Map.of("status", "APPROVED"))).get("entrantId").asLong();
        }
        String room;
        if (auto) {
            room = rooms + "/" + body(post(rooms + "/auto-assign", host, Map.of("roomCount", 1)))
                    .at("/rooms/0/id").asLong();
        } else {
            room = rooms + "/" + body(post(rooms, host, Map.of("code", "A", "name", "A"))).at("/summary/id").asLong();
            for (int k = 0; k < 2; k++) post(room + "/players", host, Map.of("entrantId", entrants[k]))
                    .andExpect(status().isOk());
        }
        put(room + "/self-pick", players[0], Map.of("beatmapId", 707, "artist", "A", "title", "Pick"))
                .andExpect(status().isOk());
        if (auto) post(base + "/registrations/me/withdraw", players[0], null).andExpect(status().isOk());
        else post(base + "/registrations/" + regs[0] + "/review", host, Map.of("status", "WITHDRAWN"))
                .andExpect(status().isOk());
        get(room, host).andExpect(jsonPath("$.standings.length()").value(1))
                .andExpect(jsonPath("$.maps.length()").value(0));
        post(room + "/start", host, null).andExpect(status().isConflict());
        long reg = body(post(base + "/registrations", players[2], Map.of("rank", 2000))).get("id").asLong();
        long third = body(post(base + "/registrations/" + reg + "/review", host,
                Map.of("status", "APPROVED"))).get("entrantId").asLong();
        post(room + "/players", host, Map.of("entrantId", third)).andExpect(status().isOk());
        post(room + "/start", host, null).andExpect(status().isOk());
        patch(room + "/players/" + third, host, Map.of("checkedIn", false)).andExpect(status().isConflict());
        post(base + "/registrations/me/withdraw", players[2], null).andExpect(status().isConflict());
    }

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

        String roomPath = "/api/tournaments/" + tid + "/battle-royale/rooms/" + roomId;
        patch(roomPath, host, Map.of("fixedMapsPublished", false))
                .andExpect(status().isOk()).andExpect(jsonPath("$.summary.fixedMapsPublished").value(false))
                .andExpect(jsonPath("$.summary.canViewFixedMaps").value(true))
                .andExpect(jsonPath("$.maps.length()").value(5));
        get(roomPath, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.summary.canViewFixedMaps").value(false))
                .andExpect(jsonPath("$.maps.length()").value(0));
        patch(roomPath, host, Map.of("fixedMapsPublished", true))
                .andExpect(status().isOk()).andExpect(jsonPath("$.summary.fixedMapsPublished").value(true));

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

        put("/api/tournaments/" + tid + "/battle-royale/config", host, Map.of("flowPreset", "CLASSIC_2025"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("BR_CONFIG_LOCKED"));

        // Play all 5 rounds (3 + 2 + 2 + 2 + 2 = 11 games)
        int[] gamesPerRound = {3, 2, 2, 2, 2};
        String lastMapTitle = null;
        String room = "/api/tournaments/" + tid + "/battle-royale/rooms/" + roomId;
        long firstGame = 0;
        long lastGame = 0;
        for (int r = 0; r < 5; r++) {
            for (int g = 0; g < gamesPerRound[r]; g++) {
                JsonNode drawn = body(post("/api/tournaments/" + tid + "/battle-royale/rooms/" + roomId + "/draw", host, null)
                        .andExpect(status().isOk()));
                JsonNode games = drawn.get("games");
                JsonNode curGame = games.get(games.size() - 1);
                long gameId = curGame.get("id").asLong();
                if (firstGame == 0) {
                    firstGame = gameId;
                    patch(room + "/maps/" + curGame.get("mapId").asLong(), host, Map.of("beatmapId", 9999, "bonusMod", "EZ"))
                            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("MAP_LOCKED"));
                }
                lastGame = gameId;
                lastMapTitle = curGame.get("mapTitle").asText();
                if (!(r == 4 && g == 1)) {
                    assertThat(lastMapTitle).isNotEqualTo("FINALE MAP");
                }
                List<Long> aliveIds = new ArrayList<>();
                for (JsonNode row : drawn.get("standings")) {
                    if ("ALIVE".equals(row.get("status").asText())) aliveIds.add(row.get("entrantId").asLong());
                }
                if (aliveIds.size() == 4 && g == 0) {
                    verifyFourPlayerRoster(host, room, gameId, aliveIds);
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
            JsonNode settled = body(post(room + "/advance-round", host, null).andExpect(status().isOk()));
            if (r == 0) {
                String game = room + "/games/" + firstGame;
                put(game + "/scores", host, Map.of("voidGame", true))
                        .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ROUND_SETTLED"));
                post(game + "/import", host, Map.of("mpLink", "123"))
                        .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ROUND_SETTLED"));
                assertThat(body(get(room, host))).isEqualTo(settled);
            }
        }

        // Verify FINALE map was played VERY last, room COMPLETED, champion crowned, lottery weights sum ~100
        assertThat(lastMapTitle).isEqualTo("FINALE MAP");
        JsonNode fin = body(get("/api/tournaments/" + tid + "/battle-royale/rooms/" + roomId, null).andExpect(status().isOk()));
        assertThat(fin.get("summary").get("status").asText()).isEqualTo("COMPLETED");
        assertThat(fin.get("summary").get("winnerDisplayName").asText()).isNotEmpty();
        assertThat(fin.get("games")).hasSize(11);
        assertThat(fin.get("standings").get(0).get("status").asText()).isEqualTo("WINNER");
        String game = room + "/games/" + lastGame;
        put(game + "/scores", host, Map.of("voidGame", true)).andExpect(status().isConflict());
        put(game + "/scores", host, Map.of("scores", List.of(
                Map.of("entrantId", fin.at("/standings/0/entrantId").asLong(), "rawScore", 0),
                Map.of("entrantId", fin.at("/standings/1/entrantId").asLong(), "rawScore", 999999))))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ROOM_NOT_LIVE"));
        post(game + "/import", host, Map.of("mpLink", "123")).andExpect(status().isConflict());
        assertThat(body(get(room, null))).isEqualTo(fin);
    }

    private void verifyFourPlayerRoster(String host, String room, long gameId, List<Long> ids) throws Exception {
        String path = room + "/games/" + gameId + "/scores";
        List<Map<String, Object>> scores = new ArrayList<>();
        scores.add(Map.of("entrantId", ids.get(0), "rawScore", 10));
        put(path, host, Map.of("scores", scores)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INCOMPLETE_SCORES"));
        for (int i = 1; i < 4; i++) {
            scores.add(Map.of("entrantId", ids.get(i), "rawScore", 0, "disconnected", true));
        }
        JsonNode saved = body(put(path, host, Map.of("scores", scores)).andExpect(status().isOk()));
        scores.set(0, scores.get(1));
        put(path, host, Map.of("scores", scores)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_SCORE_ENTRANT"));
        scores.set(0, Map.of("entrantId", -1, "rawScore", 0));
        put(path, host, Map.of("scores", scores)).andExpect(status().isBadRequest());
        assertThat(body(get(room, host))).isEqualTo(saved);

        scores.set(0, Map.of("entrantId", ids.get(0), "rawScore", 0));
        JsonNode games = body(put(path, host, Map.of("scores", scores)).andExpect(status().isOk())).get("games");
        JsonNode tied = games.get(games.size() - 1).get("scores");
        assertThat(tied).hasSize(4);
        for (JsonNode row : tied) {
            assertThat(row.get("zScore").doubleValue()).isZero();
            assertThat(row.get("pointsAwarded")).isEqualTo(tied.get(0).get("pointsAwarded"));
        }
    }

    @Test
    void autoAssignmentKeepsOnlyResidentPicksAndUsesManualPp() throws Exception {
        String host = login(18100);
        long id = createTournament(host, "\"format\":\"BATTLE_ROYALE\"");
        setStatus(id, host, "REGISTRATION");
        String base = "/api/tournaments/" + id;
        String rooms = base + "/battle-royale/rooms";
        List<Long> entrants = new ArrayList<>();
        for (int i = 1; i <= 4; i++) {
            long reg = body(post(base + "/registrations", login(18100 + i), Map.of("rank", 100 * i))).get("id").asLong();
            entrants.add(body(post(base + "/registrations/" + reg + "/review", host, Map.of("status", "APPROVED")))
                    .get("entrantId").asLong());
            if (i == 3) {
                post(rooms + "/auto-assign", host, Map.of("maxPlayersPerRoom", 2)).andExpect(status().isConflict());
                post(rooms + "/auto-assign", host, Map.of("maxPlayersPerRoom", 3)).andExpect(status().isOk())
                        .andExpect(jsonPath("$.rooms.length()").value(1));
            }
        }
        userService.syncOsuProfile(new com.tourneymanager.user.UserService.OsuProfile(
                18104, "User18104", null, "CN", new java.math.BigDecimal("5012.34"), 100));
        JsonNode overview = body(post(rooms + "/auto-assign", host, Map.of("roomCount", 1)).andExpect(status().isOk()));
        String room = rooms + "/" + overview.at("/rooms/0/id").asLong();
        var initial = body(get(room, host)).get("standings");
        for (JsonNode row : initial) {
            if (row.get("entrantId").asLong() == entrants.get(3)) {
                assertThat(row.get("ppSnapshot").asDouble()).isEqualTo(5012.34);
                assertThat(row.get("ppSource").asText()).isEqualTo("OSU_PROFILE");
                assertThat(row.hasNonNull("ppCapturedAt")).isTrue();
            } else {
                assertThat(row.hasNonNull("ppSnapshot")).isFalse();
            }
        }
        for (int i = 0; i < 4; i++) {
            patch(room + "/players/" + entrants.get(i), host, Map.of("ppSnapshot", 1000 + i))
                    .andExpect(status().isOk());
            put(room + "/self-pick", login(18101 + i), Map.of("beatmapId", 70 + i, "artist", "A", "title", "Map"))
                    .andExpect(status().isOk());
        }
        post(rooms + "/auto-assign", host, Map.of("roomCount", 5)).andExpect(status().isConflict());
        get(room, host).andExpect(jsonPath("$.maps.length()").value(4));
        post(rooms + "/auto-assign", host, Map.of("roomCount", 2)).andExpect(status().isOk());
        var detail = body(get(room, host).andExpect(jsonPath("$.maps.length()").value(2))
                .andExpect(jsonPath("$.standings[0].ppSource").value("MANUAL"))
                .andExpect(jsonPath("$.standings[0].ppRuleset").value("OSU")));
        assertThat(detail.get("standings").findValuesAsText("ppSnapshot")).allMatch(pp -> Double.parseDouble(pp) >= 1002);
        delete(room + "/players/" + entrants.get(3), host).andExpect(status().isOk());
        get(room, host).andExpect(jsonPath("$.maps.length()").value(1));
    }
}
