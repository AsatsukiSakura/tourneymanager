package com.tourneymanager;

import com.fasterxml.jackson.databind.JsonNode;
import com.tourneymanager.support.ApiTestBase;
import com.tourneymanager.support.OsuStubServer;
import com.tourneymanager.support.OsuStubServer.StubResponse;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class IcpcApiTest extends ApiTestBase {
    private static final OsuStubServer STUB = new OsuStubServer();

    @DynamicPropertySource
    static void osuProperties(DynamicPropertyRegistry registry) {
        registry.add("tourney.osu.client-id", () -> "4242");
        registry.add("tourney.osu.client-secret", () -> "stub-secret");
        registry.add("tourney.osu.token-url", () -> STUB.baseUrl() + "/oauth/token");
        registry.add("tourney.osu.api-base-url", () -> STUB.baseUrl() + "/api/v2");
        registry.add("tourney.osu.cache-ttl", () -> "0s");
    }

    @BeforeEach
    void resetStub() {
        STUB.reset();
        STUB.setDefault("/oauth/token", StubResponse.json(200,
                "{\"access_token\":\"client-tok\",\"expires_in\":3600}"));
    }

    @AfterAll
    static void stopStub() {
        STUB.close();
    }

    @Test
    void fullTs3IcpcLifecycleWithMpImportFreezeAndFormatGuards() throws Exception {
        String host = login(18001L);
        String p1 = login(18101L);
        String p2 = login(18102L);
        String p3 = login(18103L);
        String q1 = login(18201L);
        String q2 = login(18202L);
        String q3 = login(18203L);

        long tid = createTournament(host, "\"format\":\"ICPC\",\"teamMinSize\":3,\"teamMaxSize\":3");
        setStatus(tid, host, "REGISTRATION");

        // Individual registration must reject ICPC.
        post("/api/tournaments/" + tid + "/registrations", p1, "{\"rank\":3000}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("FORMAT_MISMATCH"));

        long entrantA = createApprovedTeam(tid, host, "Alpha", "ALP", p1, new String[]{p2, p3}, new long[]{18102L, 18103L});
        long entrantB = createApprovedTeam(tid, host, "Beta", "BET", q1, new String[]{q2, q3}, new long[]{18202L, 18203L});

        // Standard bracket/groups/swiss reject ICPC.
        setStatus(tid, host, "QUALIFIERS");
        setStatus(tid, host, "BRACKET");
        post("/api/tournaments/" + tid + "/bracket/generate", host, "{\"bestOf\":5}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("FORMAT_MISMATCH"));
        get("/api/tournaments/" + tid + "/roster", null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.entrants.length()").value(2))
                .andExpect(jsonPath("$.entrants[0].kind").value("TEAM"));

        // Configure contest window: started 140m ago, duration 180m, freeze 60m before end (now is inside freeze!).
        LocalDateTime start = LocalDateTime.now().minusMinutes(140).withSecond(0).withNano(0);
        LocalDateTime end = start.plusMinutes(180);
        put("/api/tournaments/" + tid + "/icpc/config", host, Map.of(
                "contestStartAt", start.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME),
                "contestEndAt", end.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME),
                "durationMinutes", 180,
                "solversRequired", 2,
                "passScoreThreshold", 500000,
                "penaltyScoreThreshold", 400000,
                "wrongAttemptPenaltyMinutes", 15,
                "maxSimultaneousPlayers", 1,
                "freezeMinutesBeforeEnd", 60,
                "problemsPublished", false))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.problemsPublished").value(false));

        // Add Problem A via beatmap lookup stub, Problem B directly.
        STUB.setDefault("/api/v2/beatmaps/800001", StubResponse.json(200, """
                {"id":800001,"beatmapset_id":700001,"artist":"xi","title":"Blue Zenith","version":"ICPC",
                 "creator":"Mapper","difficulty_rating":5.42,"mode":"osu","total_length":240,"bpm":200}
                """));
        long probA = body(post("/api/tournaments/" + tid + "/icpc/problems", host,
                "{\"code\":\"A\",\"beatmapId\":800001,\"modSpec\":\"NM\"}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.title").value("Blue Zenith"))
                .andExpect(jsonPath("$.starRating").value(5.42)))
                .get("id").asLong();
        long probB = body(post("/api/tournaments/" + tid + "/icpc/problems", host,
                "{\"code\":\"B\",\"beatmapId\":800002,\"artist\":\"Camellia\",\"title\":\"Exit\",\"version\":\"Extra\",\"starRating\":6.25,\"modSpec\":\"HD\"}")
                .andExpect(status().isCreated()))
                .get("id").asLong();

        // Unpublished problems are hidden from anonymous viewers, visible to staff.
        get("/api/tournaments/" + tid + "/icpc", null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.canViewProblems").value(false))
                .andExpect(jsonPath("$.problems.length()").value(0));
        get("/api/tournaments/" + tid + "/icpc", host)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.canViewProblems").value(true))
                .andExpect(jsonPath("$.problems.length()").value(2));

        // Start contest -> LIVE, auto-publishes problems.
        post("/api/tournaments/" + tid + "/icpc/start", host, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.config.status").value("LIVE"))
                .andExpect(jsonPath("$.config.problemsPublished").value(true));

        // Rules locked once LIVE.
        put("/api/tournaments/" + tid + "/icpc/config", host, Map.of("wrongAttemptPenaltyMinutes", 30))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ICPC_CONFIG_LOCKED"));
        // Problem beatmap locked once LIVE, balloon color still editable.
        patch("/api/tournaments/" + tid + "/icpc/problems/" + probA, host, Map.of("beatmapId", 800099))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PROBLEM_LOCKED"));
        patch("/api/tournaments/" + tid + "/icpc/problems/" + probA, host, Map.of("balloonColor", "#10B981"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balloonColor").value("#10B981"));

        // Captain binds Team A MP room; Team B captain cannot overwrite or reuse Team A's match id.
        put("/api/tournaments/" + tid + "/icpc/rooms/" + entrantA, p1,
                Map.of("mpLink", "https://osu.ppy.sh/community/matches/990001"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mpMatchId").value(990001));
        put("/api/tournaments/" + tid + "/icpc/rooms/" + entrantA, q1,
                Map.of("mpLink", "https://osu.ppy.sh/community/matches/990002"))
                .andExpect(status().isForbidden());
        put("/api/tournaments/" + tid + "/icpc/rooms/" + entrantB, q1,
                Map.of("mpLink", "https://osu.ppy.sh/community/matches/990001"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("MP_LINK_IN_USE"));
        put("/api/tournaments/" + tid + "/icpc/rooms/" + entrantB, q1,
                Map.of("mpLink", "https://osu.ppy.sh/community/matches/990002"))
                .andExpect(status().isOk());

        // Stub Team A MP events:
        // - game 1: warmup non-pool map (skipped)
        // - game 2: out-of-window (before start)
        // - game 3: probA, p1 scores 350k (+10m, failed penalty)
        // - game 4: probA, p1 scores 460k (+18m, safe near-miss)
        // - game 5: probA, p1 scores 550k (+25m, pass 1/2)
        // - game 6: probA, p2+p3 play simultaneously (+30m, VIOLATION_MULTI_PLAYER)
        // - game 7: probA, p2 scores 610k (+40m, solve -> 40 + 15 = 55m!)
        // - game 8: probB, p1 scores 520k (+130m, inside freeze!)
        // - game 9: probB, p2 scores 530k (+135m, inside freeze -> solved in truth!)
        ZoneId zone = ZoneId.systemDefault();
        String mpEventsA = """
                {"match":{"id":990001},"first_event_id":1,"latest_event_id":9,"events":[
                  {"id":1,"game":{"id":1,"beatmap_id":999999,"end_time":"%s","mods":[],"scores":[{"user_id":18101,"score":900000,"accuracy":0.99,"max_combo":900,"pass":true,"mods":[]}]}},
                  {"id":2,"game":{"id":2,"beatmap_id":800001,"end_time":"%s","mods":[],"scores":[{"user_id":18101,"score":600000,"accuracy":0.97,"max_combo":500,"pass":true,"mods":[]}]}},
                  {"id":3,"game":{"id":3,"beatmap_id":800001,"end_time":"%s","mods":[],"scores":[{"user_id":18101,"score":350000,"accuracy":0.90,"max_combo":200,"pass":true,"mods":[]}]}},
                  {"id":4,"game":{"id":4,"beatmap_id":800001,"end_time":"%s","mods":[],"scores":[{"user_id":18101,"score":460000,"accuracy":0.93,"max_combo":350,"pass":true,"mods":[]}]}},
                  {"id":5,"game":{"id":5,"beatmap_id":800001,"end_time":"%s","mods":[],"scores":[{"user_id":18101,"score":550000,"accuracy":0.96,"max_combo":520,"pass":true,"mods":[]}]}},
                  {"id":6,"game":{"id":6,"beatmap_id":800001,"end_time":"%s","mods":[],"scores":[
                    {"user_id":18102,"score":600000,"accuracy":0.97,"max_combo":600,"pass":true,"mods":[]},
                    {"user_id":18103,"score":600000,"accuracy":0.97,"max_combo":600,"pass":true,"mods":[]}]}},
                  {"id":7,"game":{"id":7,"beatmap_id":800001,"end_time":"%s","mods":[],"scores":[{"user_id":18102,"score":610000,"accuracy":0.98,"max_combo":700,"pass":true,"mods":[]}]}},
                  {"id":8,"game":{"id":8,"beatmap_id":800002,"end_time":"%s","mods":["HD"],"scores":[{"user_id":18101,"score":520000,"accuracy":0.95,"max_combo":480,"pass":true,"mods":["HD"]}]}},
                  {"id":9,"game":{"id":9,"beatmap_id":800002,"end_time":"%s","mods":["HD"],"scores":[{"user_id":18102,"score":530000,"accuracy":0.96,"max_combo":510,"pass":true,"mods":["HD"]}]}}
                ]}
                """.formatted(
                iso(start.plusMinutes(5), zone),
                iso(start.minusMinutes(5), zone),
                iso(start.plusMinutes(10), zone),
                iso(start.plusMinutes(18), zone),
                iso(start.plusMinutes(25), zone),
                iso(start.plusMinutes(30), zone),
                iso(start.plusMinutes(40), zone),
                iso(start.plusMinutes(130), zone),
                iso(start.plusMinutes(135), zone));
        STUB.setDefault("/api/v2/matches/990001", StubResponse.json(200, mpEventsA));
        STUB.setDefault("/api/v2/matches/990002", StubResponse.json(200, "{\"match\":{\"id\":990002},\"events\":[]}"));

        JsonNode importSum = body(post("/api/tournaments/" + tid + "/icpc/rooms/import-all", host, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.roomsAttempted").value(2))
                .andExpect(jsonPath("$.roomsSucceeded").value(2))
                .andExpect(jsonPath("$.roomsFailed").value(0)));
        JsonNode sumA = importSum.get("results").get(0);
        assertThat(sumA.get("importedValid").asInt()).isEqualTo(6);
        assertThat(sumA.get("importedViolations").asInt()).isEqualTo(2);
        assertThat(sumA.get("importedOutOfWindow").asInt()).isEqualTo(1);
        assertThat(sumA.get("skippedNonPool").asInt()).isEqualTo(1);

        // Idempotent re-import adds 0 duplicates.
        post("/api/tournaments/" + tid + "/icpc/rooms/" + entrantA + "/import", host, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.importedValid").value(0))
                .andExpect(jsonPath("$.skippedExisting").value(9));

        // Anonymous viewer cannot bypass freeze even with includeFrozen=true.
        JsonNode publicBoard = body(get("/api/tournaments/" + tid + "/icpc?includeFrozen=true", null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.config.scoreboardFrozen").value(true))
                .andExpect(jsonPath("$.showingFrozenTruth").value(false)));
        JsonNode alphaPub = publicBoard.get("standings").get(0);
        assertThat(alphaPub.get("solvedCount").asInt()).isEqualTo(1);
        assertThat(alphaPub.get("totalPenaltyMinutes").asInt()).isEqualTo(55);
        assertThat(alphaPub.get("violationCount").asInt()).isEqualTo(2);
        assertThat(alphaPub.get("cells").get(1).get("cellStatus").asText()).isEqualTo("FROZEN_PENDING");
        // Public attempts mask score on frozen submissions.
        JsonNode pubAttempts = body(get("/api/tournaments/" + tid + "/icpc/attempts?includeFrozen=true", null)
                .andExpect(status().isOk()));
        assertThat(pubAttempts.get(0).get("masked").asBoolean()).isTrue();
        assertThat(pubAttempts.get(0).get("score").isNull()).isTrue();

        // Staff with includeFrozen=true sees 2 solved maps.
        get("/api/tournaments/" + tid + "/icpc?includeFrozen=true", host)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.showingFrozenTruth").value(true))
                .andExpect(jsonPath("$.standings[0].solvedCount").value(2));

        // Manual attempt + void (terminal).
        long manualId = body(post("/api/tournaments/" + tid + "/icpc/attempts", host, Map.of(
                "entrantId", entrantB, "problemId", probB, "playerOsuUserId", 18201L,
                "score", 515000, "attemptedAt", start.plusMinutes(50).format(DateTimeFormatter.ISO_LOCAL_DATE_TIME)))
                .andExpect(status().isCreated())).get("id").asLong();
        post("/api/tournaments/" + tid + "/icpc/attempts/" + manualId + "/void", host, Map.of("notes", "wrong map"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("VOID"));
        post("/api/tournaments/" + tid + "/icpc/attempts/" + manualId + "/void", host, Map.of("notes", "again"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ATTEMPT_ALREADY_VOID"));

        // Finish + unfreeze reveals frozen results to everyone and locks writes.
        post("/api/tournaments/" + tid + "/icpc/finish", host, Map.of("unfreeze", true))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.config.status").value("COMPLETED"))
                .andExpect(jsonPath("$.config.scoreboardUnfrozen").value(true));
        get("/api/tournaments/" + tid + "/icpc", null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.config.scoreboardFrozen").value(false))
                .andExpect(jsonPath("$.standings[0].solvedCount").value(2));
        post("/api/tournaments/" + tid + "/icpc/attempts", host, Map.of(
                "entrantId", entrantB, "problemId", probA, "playerOsuUserId", 18201L,
                "score", 515000, "attemptedAt", start.plusMinutes(60).format(DateTimeFormatter.ISO_LOCAL_DATE_TIME)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ICPC_NOT_LIVE"));
    }

    @Test
    void supportsTs1SoloTeamMode() throws Exception {
        String host = login(18301L);
        String solo = login(18302L);
        long tid = createTournament(host, "\"format\":\"ICPC\",\"teamMinSize\":1,\"teamMaxSize\":1");
        setStatus(tid, host, "REGISTRATION");
        long teamId = body(post("/api/tournaments/" + tid + "/teams", solo,
                "{\"name\":\"OneManArmy\",\"tag\":\"OMA\",\"rank\":2000}")
                .andExpect(status().isCreated())).get("id").asLong();
        post("/api/teams/" + teamId + "/submit", solo, null)
                .andExpect(status().isOk());
        post("/api/teams/" + teamId + "/review", host, "{\"status\":\"APPROVED\"}")
                .andExpect(status().isOk());
        put("/api/tournaments/" + tid + "/icpc/config", host, Map.of("solversRequired", 1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.solversRequired").value(1));
    }

    private long createApprovedTeam(long tid, String host, String name, String tag,
                                    String captain, String[] memberTokens, long[] memberOsuIds) throws Exception {
        long teamId = body(post("/api/tournaments/" + tid + "/teams", captain,
                "{\"name\":\"" + name + "\",\"tag\":\"" + tag + "\",\"rank\":3000}")
                .andExpect(status().isCreated())).get("id").asLong();
        for (int i = 0; i < memberOsuIds.length; i++) {
            long memberId = body(post("/api/teams/" + teamId + "/invite", captain,
                    "{\"osuUserId\":" + memberOsuIds[i] + "}")
                    .andExpect(status().isCreated())).get("id").asLong();
            post("/api/teams/" + teamId + "/invitations/" + memberId + "/accept", memberTokens[i], null)
                    .andExpect(status().isOk());
        }
        post("/api/teams/" + teamId + "/submit", captain, null)
                .andExpect(status().isOk());
        return body(post("/api/teams/" + teamId + "/review", host, "{\"status\":\"APPROVED\"}")
                .andExpect(status().isOk())).get("entrantId").asLong();
    }

    private static String iso(LocalDateTime dt, ZoneId zone) {
        return OffsetDateTime.of(dt, zone.getRules().getOffset(dt)).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);
    }
}
