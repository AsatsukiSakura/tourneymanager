package com.tourneymanager;

import com.fasterxml.jackson.databind.JsonNode;
import com.tourneymanager.support.ApiTestBase;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Integration tests for Coach role registration, mutual exclusion, premade team matching, and COACH draft mode. */
class CoachAndCoachDraftApiTest extends ApiTestBase {

    private long registerPlayer(long tid, String token, int rank) throws Exception {
        return body(post("/api/tournaments/" + tid + "/registrations", token,
                "{\"rank\":" + rank + ",\"badgeCount\":0,\"captainVolunteer\":false,\"note\":\"p\"}")
                .andExpect(status().isCreated())).get("id").asLong();
    }

    private long registerCoach(long tid, String token, String note) throws Exception {
        return body(post("/api/tournaments/" + tid + "/coaches/registrations", token,
                "{\"note\":\"" + note + "\"}")
                .andExpect(status().isCreated())).get("id").asLong();
    }

    private void approveCoach(long tid, String host, long coachRegId) throws Exception {
        post("/api/tournaments/" + tid + "/coaches/" + coachRegId + "/review", host,
                "{\"status\":\"APPROVED\",\"note\":\"ok\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPROVED"));
    }

    @Test
    void coachRegistrationLifecycleAndMutualExclusion() throws Exception {
        String host = login(900L);
        String coach = login(901L);
        String player = login(902L);

        // Coach registration has no rank/BWS requirement even with strict min/max rank on tournament.
        long soloDraft = createTournament(host,
                "\"format\":\"TEAM_DRAFT\",\"draftTiming\":\"BEFORE_QUALIFIERS\",\"draftMode\":\"COACH\","
                        + "\"minRank\":100,\"maxRank\":5000,\"teamMinSize\":2,\"teamMaxSize\":2");
        setStatus(soloDraft, host, "REGISTRATION");

        long coachRegId = registerCoach(soloDraft, coach, "No rank limit coach");
        // Registered coach cannot register as a player in same tournament.
        post("/api/tournaments/" + soloDraft + "/registrations", coach, "{\"rank\":1000}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ROLE_CONFLICT"));

        // Registered player cannot register as a coach in same tournament.
        registerPlayer(soloDraft, player, 1500);
        post("/api/tournaments/" + soloDraft + "/coaches/registrations", player, "{\"note\":\"dual\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ROLE_CONFLICT"));

        // Approve & verify public pool hides reviewNote while staff sees it.
        approveCoach(soloDraft, host, coachRegId);
        get("/api/tournaments/" + soloDraft + "/coaches", null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].reviewNote").doesNotExist());
        get("/api/tournaments/" + soloDraft + "/coaches?all=true", host)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].reviewNote").value("ok"));

        // Withdraw unbound coach succeeds and clears conflict; can re-apply or switch roles.
        post("/api/tournaments/" + soloDraft + "/coaches/me/withdraw", coach, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("WITHDRAWN"));
        post("/api/tournaments/" + soloDraft + "/registrations", coach, "{\"rank\":1000}")
                .andExpect(status().isCreated());

        // Premade team mutual exclusion.
        long premade = createTournament(host, "\"format\":\"TEAM_PREMADE\",\"coachEnabled\":true,\"teamMinSize\":2,\"teamMaxSize\":2");
        setStatus(premade, host, "REGISTRATION");
        String premadeCoach = login(903L);
        String cap = login(904L);
        String member = login(905L);
        registerCoach(premade, premadeCoach, "Premade coach");

        // Coach cannot create a team, join, or be invited as a player.
        post("/api/tournaments/" + premade + "/teams", premadeCoach, "{\"name\":\"Illegal\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ROLE_CONFLICT"));

        long teamId = body(post("/api/tournaments/" + premade + "/teams", cap, "{\"name\":\"Alpha\",\"tag\":\"ALP\"}")
                .andExpect(status().isCreated())).get("id").asLong();
        post("/api/teams/" + teamId + "/invite", cap, "{\"osuUserId\":903}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ROLE_CONFLICT"));
        post("/api/teams/" + teamId + "/join-requests", premadeCoach, "{\"message\":\"hi\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ROLE_CONFLICT"));

        // Team member cannot register as coach.
        post("/api/teams/" + teamId + "/invite", cap, "{\"osuUserId\":905}").andExpect(status().isCreated());
        post("/api/tournaments/" + premade + "/coaches/registrations", member, "{\"note\":\"nope\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ROLE_CONFLICT"));
    }

    @Test
    void premadeTeamCoachMatchingRandomAssignAndRosterExposure() throws Exception {
        String host = login(910L);
        long id = createTournament(host, "\"format\":\"TEAM_PREMADE\",\"coachEnabled\":true,\"teamMinSize\":2,\"teamMaxSize\":2");
        setStatus(id, host, "REGISTRATION");

        String capA = login(911L);
        String memA = login(912L);
        String capB = login(913L);
        String memB = login(914L);
        String coach1 = login(915L);
        String coach2 = login(916L);

        long teamA = body(post("/api/tournaments/" + id + "/teams", capA, "{\"name\":\"Team A\",\"tag\":\"TA\"}")
                .andExpect(status().isCreated())).get("id").asLong();
        long memAInvite = body(post("/api/teams/" + teamA + "/invite", capA, "{\"osuUserId\":912}")
                .andExpect(status().isCreated())).get("id").asLong();
        post("/api/teams/" + teamA + "/invitations/" + memAInvite + "/accept", memA, null).andExpect(status().isOk());

        long teamB = body(post("/api/tournaments/" + id + "/teams", capB, "{\"name\":\"Team B\",\"tag\":\"TB\"}")
                .andExpect(status().isCreated())).get("id").asLong();
        long memBInvite = body(post("/api/teams/" + teamB + "/invite", capB, "{\"osuUserId\":914}")
                .andExpect(status().isCreated())).get("id").asLong();
        post("/api/teams/" + teamB + "/invitations/" + memBInvite + "/accept", memB, null).andExpect(status().isOk());

        long c1Reg = registerCoach(id, coach1, "c1");
        long c2Reg = registerCoach(id, coach2, "c2");
        approveCoach(id, host, c1Reg);
        approveCoach(id, host, c2Reg);

        // Captain A invites coach1 AND Team B receives coach1 application -> coach1 accepts Team A -> auto-cancels Team B proposal.
        long inviteId = body(post("/api/teams/" + teamA + "/coach/invite", capA,
                "{\"coachRegistrationId\":" + c1Reg + ",\"message\":\"join A\"}")
                .andExpect(status().isCreated())).get("id").asLong();
        long applyId = body(post("/api/teams/" + teamB + "/coach/apply", coach1,
                "{\"message\":\"apply B\"}")
                .andExpect(status().isCreated())).get("id").asLong();
        post("/api/teams/" + teamA + "/coach/proposals/" + inviteId + "/review", coach1,
                "{\"decision\":\"APPROVE\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPROVED"));
        get("/api/teams/" + teamB + "/coach/proposals", capB)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(applyId))
                .andExpect(jsonPath("$[0].status").value("CANCELLED"));

        // Bound coach cannot withdraw while attached to a team.
        post("/api/tournaments/" + id + "/coaches/me/withdraw", coach1, null)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("WITHDRAW_LOCKED"));

        // Coach is excluded from team size limit: Team A still submits & approves with 2 players + 1 coach.
        post("/api/teams/" + teamA + "/submit", capA, null).andExpect(status().isOk());
        post("/api/teams/" + teamA + "/review", host, "{\"status\":\"APPROVED\"}").andExpect(status().isOk());
        get("/api/tournaments/" + id + "/roster", null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.entrants[0].kind").value("TEAM"))
                .andExpect(jsonPath("$.entrants[0].team.members.length()").value(2))
                .andExpect(jsonPath("$.entrants[0].team.coach.osuUserId").value(915));

        // After team approval, captain cannot unbind (TEAM_LOCKED); staff can unbind, assign coach2, and random-assign remaining Team B <-> coach1.
        delete("/api/teams/" + teamA + "/coach", capA)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("TEAM_LOCKED"));
        delete("/api/teams/" + teamA + "/coach", host).andExpect(status().isNoContent());
        put("/api/teams/" + teamA + "/coach", host, "{\"coachRegistrationId\":" + c2Reg + "}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.osuUserId").value(916));
        post("/api/tournaments/" + id + "/coaches/random-assign", host, "{\"approvedTeamsOnly\":false}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.assignedCount").value(1))
                .andExpect(jsonPath("$.unmatchedTeams").value(0))
                .andExpect(jsonPath("$.unmatchedCoaches").value(0))
                .andExpect(jsonPath("$.assignments[0].teamId").value(teamB))
                .andExpect(jsonPath("$.assignments[0].coachOsuUserId").value(915));
    }

    @Test
    void coachDraftEndToEndWithPlayingCaptainAndAfterQualifiersSeeding() throws Exception {
        String host = login(920L);
        long id = createTournament(host,
                "\"format\":\"TEAM_DRAFT\",\"draftTiming\":\"AFTER_QUALIFIERS\",\"draftMode\":\"COACH\","
                        + "\"teamMinSize\":2,\"teamMaxSize\":2");
        setStatus(id, host, "REGISTRATION");

        String[] playerTokens = new String[4];
        long[] playerRegs = new long[4];
        for (int i = 0; i < 4; i++) {
            playerTokens[i] = login(930L + i);
            playerRegs[i] = registerPlayer(id, playerTokens[i], 1000 + i * 200);
            post("/api/tournaments/" + id + "/registrations/" + playerRegs[i] + "/review", host,
                    "{\"status\":\"APPROVED\"}").andExpect(status().isOk());
        }

        String coachA = login(940L);
        String coachB = login(941L);
        long coachAReg = registerCoach(id, coachA, "Coach A");
        long coachBReg = registerCoach(id, coachB, "Coach B");
        approveCoach(id, host, coachAReg);
        approveCoach(id, host, coachBReg);

        // Move to QUALIFIERS and seed players: p0=seed 1, p1=seed 2, p2=seed 3, p3=seed 4.
        setStatus(id, host, "QUALIFIERS");
        JsonNode stage = body(post("/api/tournaments/" + id + "/stages", host,
                "{\"name\":\"Qualifiers\",\"type\":\"QUALIFIERS\"}").andExpect(status().isCreated()));
        long stageId = stage.get("id").asLong();
        long poolId = stage.at("/mappool/id").asLong();
        long slotId = body(post("/api/mappools/" + poolId + "/slots", host,
                "{\"category\":\"NM\",\"orderIndex\":1,\"beatmapId\":99001,\"artist\":\"A\",\"title\":\"T\",\"version\":\"V\",\"mapper\":\"M\"}")
                .andExpect(status().isCreated())).get("id").asLong();
        post("/api/mappools/" + poolId + "/publish", host, null).andExpect(status().isOk());
        long sessionId = body(post("/api/tournaments/" + id + "/qualifier-sessions", host,
                "{\"stageId\":" + stageId + ",\"name\":\"Lobby C\"}").andExpect(status().isCreated())).get("id").asLong();

        JsonNode roster = body(get("/api/tournaments/" + id + "/roster", null));
        Map<Long, Long> entrantByOsu = new HashMap<>();
        for (JsonNode e : roster.get("entrants")) {
            entrantByOsu.put(e.get("osuUserId").asLong(), e.get("entrantId").asLong());
        }
        for (int i = 0; i < 4; i++) {
            long entId = entrantByOsu.get(930L + i);
            put("/api/qualifier-sessions/" + sessionId + "/scores/" + entId + "/" + slotId, host,
                    "{\"score\":" + (900_000 - i * 40_000) + ",\"mods\":\"NM\"}").andExpect(status().isOk());
        }
        post("/api/tournaments/" + id + "/seeding/generate", host, "{\"stageId\":" + stageId + "}")
                .andExpect(status().isOk());

        // Appoint 2 approved coaches.
        long capA = body(post("/api/tournaments/" + id + "/draft/captains", host,
                "{\"coachRegistrationId\":" + coachAReg + ",\"teamName\":\"Crimson\",\"teamTag\":\"CRM\"}")
                .andExpect(status().isCreated())).at("/captains/0/id").asLong();
        long capB = body(post("/api/tournaments/" + id + "/draft/captains", host,
                "{\"coachRegistrationId\":" + coachBReg + ",\"teamName\":\"Azure\",\"teamTag\":\"AZR\"}")
                .andExpect(status().isCreated())).at("/captains/1/id").asLong();

        // COACH mode rejects BWS_ASC / QUALIFIER_SEED_ASC, supports REGISTERED_ASC, RANK_ASC, RANDOM.
        put("/api/tournaments/" + id + "/draft/order", host, "{\"sortBy\":\"BWS_ASC\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_SORT"));
        put("/api/tournaments/" + id + "/draft/order", host, "{\"sortBy\":\"RANDOM\"}")
                .andExpect(status().isOk());
        put("/api/tournaments/" + id + "/draft/order", host, "{\"sortBy\":\"REGISTERED_ASC\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.captains[0].id").value(capA))
                .andExpect(jsonPath("$.captains[1].id").value(capB));

        // totalPicks = K * rosterSize = 2 * 2 = 4.
        post("/api/tournaments/" + id + "/draft/start", host, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.draftMode").value("COACH"))
                .andExpect(jsonPath("$.totalPicks").value(4));

        // Pick #1 by Coach A -> player 0 auto-becomes playing captain.
        post("/api/tournaments/" + id + "/draft/picks", coachA, "{\"registrationId\":" + playerRegs[0] + "}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.captains[0].playingCaptainOsuUserId").value(930));

        // Undo Pick #1 restores empty roster and clears playing captain.
        post("/api/tournaments/" + id + "/draft/picks/undo", host, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.picksMade").value(0))
                .andExpect(jsonPath("$.captains[0].members.length()").value(0));

        // Pick all 4 players in snake order:
        // P1: Coach A picks p3 (seed 4) [playing cap]
        // P2: Coach B picks p0 (seed 1) [playing cap]
        // P3: Coach B picks p1 (seed 2) -> avg seed 1.5 -> Team seed 1!
        // P4: Coach A picks p2 (seed 3) -> avg seed 3.5 -> Team seed 2!
        post("/api/tournaments/" + id + "/draft/picks", coachA, "{\"registrationId\":" + playerRegs[3] + "}")
                .andExpect(status().isCreated());
        post("/api/tournaments/" + id + "/draft/picks", coachB, "{\"registrationId\":" + playerRegs[0] + "}")
                .andExpect(status().isCreated());
        post("/api/tournaments/" + id + "/draft/picks", coachB, "{\"registrationId\":" + playerRegs[1] + "}")
                .andExpect(status().isCreated());
        post("/api/tournaments/" + id + "/draft/picks", coachA, "{\"registrationId\":" + playerRegs[2] + "}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("COMPLETED"));

        // Switch Coach A's playing captain from p3 (933) to p2 (932).
        put("/api/tournaments/" + id + "/draft/captains/" + capA + "/playing-captain", coachA, "{\"osuUserId\":932}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.captains[0].playingCaptainOsuUserId").value(932));

        // Finalize -> TEAM entrants with coach attached, playing captain preserved, seeds averaged from playing members only.
        JsonNode finalized = body(post("/api/tournaments/" + id + "/draft/finalize", host, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("FINALIZED")));
        assertThat(finalized.at("/captains/0/teamSeed").asInt()).isEqualTo(2);
        assertThat(finalized.at("/captains/1/teamSeed").asInt()).isEqualTo(1);
        assertThat(finalized.at("/captains/0/playingCaptainOsuUserId").asLong()).isEqualTo(932L);

        JsonNode finalRoster = body(get("/api/tournaments/" + id + "/roster", null).andExpect(status().isOk()));
        assertThat(finalRoster.get("entrants").size()).isEqualTo(2);
        assertThat(finalRoster.at("/entrants/0/kind").asText()).isEqualTo("TEAM");
        assertThat(finalRoster.at("/entrants/0/seed").asInt()).isEqualTo(1);
        assertThat(finalRoster.at("/entrants/0/team/coach/osuUserId").asLong()).isEqualTo(941L);
        assertThat(finalRoster.at("/entrants/0/team/members").size()).isEqualTo(2);
        assertThat(finalRoster.at("/entrants/1/team/coach/osuUserId").asLong()).isEqualTo(940L);

        // Reset test on a second fresh COACH draft verifies reset clears all team members.
        long id2 = createTournament(host,
                "\"format\":\"TEAM_DRAFT\",\"draftTiming\":\"BEFORE_QUALIFIERS\",\"draftMode\":\"COACH\","
                        + "\"teamMinSize\":2,\"teamMaxSize\":2");
        setStatus(id2, host, "REGISTRATION");
        long[] r2 = new long[4];
        for (int i = 0; i < 4; i++) {
            r2[i] = registerPlayer(id2, playerTokens[i], 1000 + i * 100);
            post("/api/tournaments/" + id2 + "/registrations/" + r2[i] + "/review", host,
                    "{\"status\":\"APPROVED\"}").andExpect(status().isOk());
        }
        long cA2 = registerCoach(id2, coachA, "A2");
        long cB2 = registerCoach(id2, coachB, "B2");
        approveCoach(id2, host, cA2);
        approveCoach(id2, host, cB2);
        post("/api/tournaments/" + id2 + "/draft/captains", host,
                "{\"coachRegistrationId\":" + cA2 + ",\"teamName\":\"R1\"}").andExpect(status().isCreated());
        post("/api/tournaments/" + id2 + "/draft/captains", host,
                "{\"coachRegistrationId\":" + cB2 + ",\"teamName\":\"R2\"}").andExpect(status().isCreated());
        post("/api/tournaments/" + id2 + "/draft/start", host, null).andExpect(status().isOk());
        post("/api/tournaments/" + id2 + "/draft/picks", coachA, "{\"registrationId\":" + r2[0] + "}")
                .andExpect(status().isCreated());
        post("/api/tournaments/" + id2 + "/draft/reset", host, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SETUP"))
                .andExpect(jsonPath("$.picksMade").value(0))
                .andExpect(jsonPath("$.captains[0].members.length()").value(0))
                .andExpect(jsonPath("$.captains[1].members.length()").value(0));
    }
}
