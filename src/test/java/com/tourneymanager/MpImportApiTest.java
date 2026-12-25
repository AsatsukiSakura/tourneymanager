package com.tourneymanager;

import com.fasterxml.jackson.databind.JsonNode;
import com.tourneymanager.support.ApiTestBase;
import com.tourneymanager.support.OsuStubServer;
import com.tourneymanager.support.OsuStubServer.StubResponse;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.util.HashMap;
import java.util.Map;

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
        return "{\"id\":" + id + ",\"beatmap_id\":" + beatmapId + ",\"mods\":[" + mods + "],\"beatmap\":{\"title\":\"Map " + beatmapId
                + "\"},\"scores\":[" + String.join(",", scores) + "]}";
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

        STUB.setDefault("/api/v2/matches/9001", StubResponse.json(200, "{\"match\":{\"id\":9001},\"games\":["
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

        STUB.setDefault("/api/v2/matches/7001", StubResponse.json(200, "{\"match\":{\"id\":7001},\"games\":["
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

        // Upstream 404 is reported, not swallowed.
        STUB.setDefault("/api/v2/matches/7002", StubResponse.json(404, "{}"));
        post("/api/qualifier-sessions/" + session + "/import", host, "{\"mpLink\":\"7002\"}")
                .andExpect(status().isBadGateway()).andExpect(jsonPath("$.code").value("OSU_API_ERROR"));
        STUB.setDefault("/api/v2/matches/7003", new StubResponse(429, "{}", Map.of("Retry-After", "0")));
        post("/api/qualifier-sessions/" + session + "/import", host, "{\"mpLink\":\"7003\"}")
                .andExpect(status().isBadGateway()).andExpect(jsonPath("$.code").value("OSU_API_RATE_LIMITED"));
    }
}
