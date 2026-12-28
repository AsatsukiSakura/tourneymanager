package com.tourneymanager;

import com.fasterxml.jackson.databind.JsonNode;
import com.tourneymanager.registration.BwsCalculator;
import com.tourneymanager.registration.RegistrationStatus;
import com.tourneymanager.support.ApiTestBase;
import org.junit.jupiter.api.Test;

import java.util.EnumSet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Solo registration/review/roster and free-form premade teams. */
class RegistrationAndTeamApiTest extends ApiTestBase {

    private long soloTournament(String host, String extra) throws Exception {
        long id = createTournament(host, extra);
        setStatus(id, host, "REGISTRATION");
        return id;
    }

    private long teamTournament(String host) throws Exception {
        long id = createTournament(host, "\"format\":\"TEAM_PREMADE\",\"teamMinSize\":2,\"teamMaxSize\":3");
        setStatus(id, host, "REGISTRATION");
        return id;
    }

    @Test
    void bwsFormulaRewardsBadges() {
        assertThat(BwsCalculator.calculate(1000, 0)).isEqualByComparingTo("1000.00");
        assertThat(BwsCalculator.calculate(1000, 2)).isEqualByComparingTo("769.23");
        assertThat(BwsCalculator.calculate(1, 20)).isEqualByComparingTo("0.25");
    }

    @Test
    void reviewTransitionTableMatchesDesign() {
        assertThat(RegistrationStatus.PENDING.allowedReviewTargets()).containsExactlyInAnyOrder(
                RegistrationStatus.APPROVED, RegistrationStatus.WAITLISTED, RegistrationStatus.REJECTED, RegistrationStatus.WITHDRAWN);
        assertThat(RegistrationStatus.WAITLISTED.allowedReviewTargets()).containsExactlyInAnyOrder(
                RegistrationStatus.APPROVED, RegistrationStatus.REJECTED, RegistrationStatus.WITHDRAWN);
        assertThat(RegistrationStatus.APPROVED.allowedReviewTargets()).containsExactly(RegistrationStatus.WITHDRAWN);
        assertThat(RegistrationStatus.REJECTED.allowedReviewTargets()).isEqualTo(EnumSet.noneOf(RegistrationStatus.class));
    }

    @Test
    void soloRegistrationLifecycleFeedsPublicRoster() throws Exception {
        String host = login(200L);
        String player = login(201L);
        long id = soloTournament(host, "\"minRank\":100,\"maxRank\":5000,\"maxBws\":4000");

        // Draft-time guards
        post("/api/tournaments/" + id + "/registrations", null, "{\"rank\":1000}").andExpect(status().isUnauthorized());
        post("/api/tournaments/" + id + "/registrations", player, "{\"rank\":50}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("RANK_OUT_OF_RANGE"));
        post("/api/tournaments/" + id + "/registrations", player, "{\"rank\":6000}").andExpect(status().isBadRequest());
        post("/api/tournaments/" + id + "/registrations", player, "{\"rank\":4900,\"badgeCount\":0}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("BWS_OUT_OF_RANGE"));
        post("/api/tournaments/" + id + "/registrations", player, "{\"rank\":1000,\"badgeCount\":21}").andExpect(status().isBadRequest());
        post("/api/tournaments/" + id + "/registrations", player, "{\"rank\":\"1000\"}").andExpect(status().isBadRequest());
        post("/api/tournaments/" + id + "/registrations", player, "{}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("RANK_REQUIRED"));

        // Badges lower BWS into range.
        JsonNode reg = body(post("/api/tournaments/" + id + "/registrations", player,
                "{\"rank\":4900,\"badgeCount\":2,\"note\":\" evenings \"}").andExpect(status().isCreated()));
        assertThat(reg.get("status").asText()).isEqualTo("PENDING");
        assertThat(reg.get("bwsScore").decimalValue()).isEqualByComparingTo("3769.23");
        assertThat(reg.get("playerNote").asText()).isEqualTo("evenings");
        long regId = reg.get("id").asLong();
        post("/api/tournaments/" + id + "/registrations", player, "{\"rank\":1000}").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ALREADY_REGISTERED"));
        get("/api/tournaments/" + id + "/registrations/me", player).andExpect(jsonPath("$.registration.id").value(regId));

        // Review queue is staff only.
        get("/api/tournaments/" + id + "/registrations", player).andExpect(status().isForbidden());
        post("/api/tournaments/" + id + "/registrations/" + regId + "/review", player, "{\"status\":\"APPROVED\"}")
                .andExpect(status().isForbidden());
        get("/api/tournaments/" + id + "/registrations?status=PENDING", host).andExpect(jsonPath("$.total").value(1));

        // Pending → waitlisted → approved creates an active entrant on the public roster.
        get("/api/tournaments/" + id + "/roster", null).andExpect(jsonPath("$.entrants.length()").value(0));
        post("/api/tournaments/" + id + "/registrations/" + regId + "/review", host, "{\"status\":\"WAITLISTED\",\"note\":\"full\"}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("WAITLISTED"));
        post("/api/tournaments/" + id + "/registrations/" + regId + "/review", host, "{\"status\":\"APPROVED\"}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.entrantId").isNumber());
        get("/api/tournaments/" + id + "/roster", null).andExpect(jsonPath("$.entrants.length()").value(1))
                .andExpect(jsonPath("$.entrants[0].displayName").value("User201"))
                .andExpect(jsonPath("$.entrants[0].kind").value("PLAYER"));
        JsonNode detail = body(get("/api/tournaments/" + id, player));
        assertThat(detail.get("myRoles").toString()).contains("PLAYER");

        // Illegal review edges.
        post("/api/tournaments/" + id + "/registrations/" + regId + "/review", host, "{\"status\":\"PENDING\"}")
                .andExpect(status().isConflict());
        post("/api/tournaments/" + id + "/registrations/" + regId + "/review", host, "{\"status\":\"REJECTED\"}")
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("INVALID_STATUS_TRANSITION"));

        // Player withdraws: entrant leaves the roster; they may re-register afterwards.
        post("/api/tournaments/" + id + "/registrations/me/withdraw", player, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("WITHDRAWN"));
        get("/api/tournaments/" + id + "/roster", null).andExpect(jsonPath("$.entrants.length()").value(0));
        post("/api/tournaments/" + id + "/registrations", player, "{\"rank\":1200}").andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.id").value(regId));
    }

    @Test
    void registrationRequiresOpenStageAndWindowAndSoloFormat() throws Exception {
        String host = login(210L);
        String player = login(211L);
        long draft = createTournament(host, null);
        post("/api/tournaments/" + draft + "/registrations", player, "{\"rank\":1000}").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("REGISTRATION_CLOSED"));
        long future = soloTournament(host, "\"registrationOpensAt\":\"2099-01-01T00:00:00\"");
        post("/api/tournaments/" + future + "/registrations", player, "{\"rank\":1000}").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("REGISTRATION_NOT_OPEN"));
        long past = soloTournament(host, "\"registrationClosesAt\":\"2000-01-01T00:00:00\"");
        post("/api/tournaments/" + past + "/registrations", player, "{\"rank\":1000}").andExpect(status().isConflict());
        long teams = teamTournament(host);
        post("/api/tournaments/" + teams + "/registrations", player, "{\"rank\":1000}").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("FORMAT_MISMATCH"));
    }

    @Test
    void premadeTeamLifecycle() throws Exception {
        String host = login(300L);
        String captain = login(301L);
        String friend = login(302L);
        String applicant = login(303L);
        String outsider = login(304L);
        long id = teamTournament(host);

        JsonNode team = body(post("/api/tournaments/" + id + "/teams", captain,
                "{\"name\":\"  Comet Club \",\"tag\":\"CMT\",\"description\":\"hi\",\"rank\":1500}")
                .andExpect(status().isCreated()));
        long teamId = team.get("id").asLong();
        assertThat(team.get("status").asText()).isEqualTo("DRAFT");
        assertThat(team.get("name").asText()).isEqualTo("Comet Club");
        assertThat(team.get("myRole").asText()).isEqualTo("CAPTAIN");
        post("/api/tournaments/" + id + "/teams", friend, "{\"name\":\"comet club\"}").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("TEAM_NAME_EXISTS"));
        post("/api/tournaments/" + id + "/teams", captain, "{\"name\":\"Second\"}").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ALREADY_IN_TEAM"));

        // Draft teams are publicly recruiting (but not on the approved list); invites and requests stay private.
        get("/api/tournaments/" + id + "/teams", null).andExpect(jsonPath("$.total").value(0));
        get("/api/tournaments/" + id + "/teams?recruiting=true", null).andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].status").value("DRAFT"));
        get("/api/tournaments/" + id + "/teams?recruiting=true&all=true", host).andExpect(status().isBadRequest());
        get("/api/teams/" + teamId, outsider).andExpect(status().isOk())
                .andExpect(jsonPath("$.joinRequests").value(nullValue()))
                .andExpect(jsonPath("$.myRole").value(nullValue()));

        // Submitting below the minimum size fails.
        post("/api/teams/" + teamId + "/submit", captain, null).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("TEAM_SIZE_INVALID"));

        // Only the captain invites; the invitee accepts.
        post("/api/teams/" + teamId + "/invite", friend, "{\"osuUserId\":302}").andExpect(status().isForbidden());
        JsonNode invite = body(post("/api/teams/" + teamId + "/invite", captain, "{\"osuUserId\":302,\"username\":\"Alternate\"}")
                .andExpect(status().isCreated()).andExpect(jsonPath("$.username").value("User302")));
        long memberId = invite.get("id").asLong();
        post("/api/teams/" + teamId + "/invite", captain, "{\"osuUserId\":302}").andExpect(status().isConflict());
        post("/api/teams/" + teamId + "/invitations/" + memberId + "/accept", outsider, null).andExpect(status().isForbidden());
        get("/api/tournaments/" + id + "/teams/mine", friend).andExpect(jsonPath("$.invitations.length()").value(1));
        post("/api/teams/" + teamId + "/invitations/" + memberId + "/accept", friend, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.members.length()").value(2));

        // Join request: applicant asks, captain approves → team at max size (3).
        post("/api/teams/" + teamId + "/join-requests", applicant, "{\"tournamentId\":" + (id + 1) + "}")
                .andExpect(status().isNotFound());
        JsonNode request = body(post("/api/teams/" + teamId + "/join-requests", applicant, "{\"tournamentId\":" + id + ",\"message\":\"pls\"}")
                .andExpect(status().isCreated()));
        post("/api/teams/" + teamId + "/join-requests", applicant, "{\"tournamentId\":" + id + "}").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("JOIN_REQUEST_PENDING"));
        get("/api/teams/" + teamId + "/join-requests", outsider).andExpect(status().isForbidden());
        post("/api/teams/" + teamId + "/join-requests/" + request.get("id").asLong() + "/review", friend,
                "{\"decision\":\"APPROVE\"}").andExpect(status().isForbidden());
        post("/api/teams/" + teamId + "/join-requests/" + request.get("id").asLong() + "/review", captain,
                "{\"decision\":\"MAYBE\"}").andExpect(status().isBadRequest());
        post("/api/teams/" + teamId + "/join-requests/" + request.get("id").asLong() + "/review", captain,
                "{\"decision\":\"APPROVE\"}").andExpect(status().isOk()).andExpect(jsonPath("$.members.length()").value(3));

        // Full team rejects further members.
        post("/api/teams/" + teamId + "/join-requests", outsider, "{\"tournamentId\":" + id + "}").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("TEAM_FULL"));

        // Members can't remove the captain; captain removes then re-adds via invite to stay within limits.
        JsonNode full = body(get("/api/teams/" + teamId, captain));
        long captainMemberId = -1;
        long applicantMemberId = -1;
        for (JsonNode m : full.get("members")) {
            if (m.get("captain").asBoolean()) captainMemberId = m.get("id").asLong();
            if (m.get("osuUserId").asLong() == 303) applicantMemberId = m.get("id").asLong();
        }
        delete("/api/teams/" + teamId + "/members/" + captainMemberId, captain).andExpect(status().isConflict());
        delete("/api/teams/" + teamId + "/members/" + applicantMemberId, captain).andExpect(status().isNoContent());
        String requests = "/api/teams/" + teamId + "/join-requests";
        long reapplied = body(post(requests, applicant, "{\"tournamentId\":" + id + "}").andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING"))).get("id").asLong();
        post(requests + "/" + reapplied + "/review", captain, "{\"decision\":\"APPROVE\"}").andExpect(status().isOk());
        post("/api/teams/" + teamId + "/leave", applicant, null).andExpect(status().isNoContent());
        post(requests, applicant, "{\"tournamentId\":" + id + "}").andExpect(status().isCreated());
        post(requests + "/" + reapplied + "/cancel", applicant, null).andExpect(status().isOk());
        post("/api/teams/" + teamId + "/leave", captain, null).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CAPTAIN_CANNOT_LEAVE"));
        post("/api/teams/" + teamId + "/invite", captain, "{\"osuUserId\":303}").andExpect(status().isCreated());

        // Submit → staff approve → becomes an ACTIVE TEAM entrant with public members.
        post("/api/teams/" + teamId + "/submit", captain, null).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PENDING"));
        // While under review the team is private again and leaves the recruiting list.
        get("/api/teams/" + teamId, outsider).andExpect(status().isNotFound());
        get("/api/teams/" + teamId, null).andExpect(status().isNotFound());
        get("/api/teams/" + teamId, friend).andExpect(status().isOk())
                .andExpect(jsonPath("$.members.length()").value(3));
        get("/api/teams/" + teamId, applicant).andExpect(status().isOk())
                .andExpect(jsonPath("$.myRole").value("INVITED"))
                .andExpect(jsonPath("$.members.length()").value(2));
        get("/api/tournaments/" + id, friend).andExpect(jsonPath("$.myRoles.length()").value(0));
        get("/api/tournaments/" + id + "/teams?recruiting=true", null).andExpect(jsonPath("$.total").value(0));
        post("/api/teams/" + teamId + "/review", captain, "{\"status\":\"APPROVED\"}").andExpect(status().isForbidden());
        get("/api/tournaments/" + id + "/teams?all=true", host).andExpect(jsonPath("$.total").value(1));
        post("/api/teams/" + teamId + "/review", host, "{\"status\":\"APPROVED\",\"note\":\"internal: checked ranks\"}").andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPROVED"))
                .andExpect(jsonPath("$.entrantId").isNumber());
        get("/api/tournaments/" + id + "/teams", null).andExpect(jsonPath("$.total").value(1));
        // Public view of an approved team hides join requests and the staff review note; the captain still sees it.
        get("/api/teams/" + teamId, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.joinRequests").value(nullValue()))
                .andExpect(jsonPath("$.reviewNote").value(nullValue()));
        get("/api/teams/" + teamId, captain).andExpect(jsonPath("$.reviewNote").value("internal: checked ranks"));
        get("/api/teams/" + teamId, applicant).andExpect(jsonPath("$.reviewNote").value(nullValue()));
        get("/api/tournaments/" + id + "/roster", null)
                .andExpect(jsonPath("$.entrants[0].kind").value("TEAM"))
                .andExpect(jsonPath("$.entrants[0].team.members.length()").value(2));

        // Approved team is locked for roster edits.
        post("/api/teams/" + teamId + "/invite", captain, "{\"osuUserId\":304}").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("TEAM_LOCKED"));
        JsonNode friendDetail = body(get("/api/tournaments/" + id, friend));
        assertThat(friendDetail.get("myRoles").toString()).contains("PLAYER");

        // Withdraw removes it from the roster and releases active members to join another team.
        post("/api/teams/" + teamId + "/withdraw", captain, null).andExpect(status().isOk());
        get("/api/tournaments/" + id + "/roster", null).andExpect(jsonPath("$.entrants.length()").value(0));
        get("/api/tournaments/" + id + "/teams/mine", friend).andExpect(jsonPath("$.team").value(nullValue()));
        post("/api/tournaments/" + id + "/teams", friend, "{\"name\":\"New Team\"}").andExpect(status().isCreated());
    }

    @Test
    void applicantCanCancelPendingJoinRequestAndReapply() throws Exception {
        String host = login(330L);
        String captain = login(331L);
        String applicant = login(332L);
        String stranger = login(333L);
        long id = teamTournament(host);
        long teamId = body(post("/api/tournaments/" + id + "/teams", captain, "{\"name\":\"Recruiters\"}")).get("id").asLong();
        long requestId = body(post("/api/teams/" + teamId + "/join-requests", applicant, "{\"tournamentId\":" + id + ",\"message\":\"hi\"}")
                .andExpect(status().isCreated())).get("id").asLong();
        post("/api/teams/" + teamId + "/join-requests/" + requestId + "/cancel", stranger, null).andExpect(status().isForbidden());
        post("/api/teams/" + teamId + "/join-requests/" + requestId + "/cancel", captain, null).andExpect(status().isForbidden());
        post("/api/teams/" + teamId + "/join-requests/" + requestId + "/cancel", applicant, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));
        post("/api/teams/" + teamId + "/join-requests/" + requestId + "/cancel", applicant, null).andExpect(status().isConflict());
        post("/api/teams/" + teamId + "/join-requests/" + requestId + "/review", captain, "{\"decision\":\"APPROVE\"}")
                .andExpect(status().isConflict());
        get("/api/teams/" + teamId, applicant).andExpect(jsonPath("$.myJoinRequestStatus").value("CANCELLED"));
        post("/api/teams/" + teamId + "/join-requests", applicant, "{\"tournamentId\":" + id + ",\"message\":\"again\"}").andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.id").value(requestId));
    }

    @Test
    void teamEndpointsRejectSoloTournaments() throws Exception {
        String host = login(310L);
        String player = login(311L);
        long solo = soloTournament(host, null);
        post("/api/tournaments/" + solo + "/teams", player, "{\"name\":\"Nope\"}").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("FORMAT_MISMATCH"));
    }

    @Test
    void declinedInvitationCanBeReissuedAndMemberCanLeave() throws Exception {
        String host = login(320L);
        String captain = login(321L);
        String friend = login(322L);
        long id = teamTournament(host);
        long teamId = body(post("/api/tournaments/" + id + "/teams", captain, "{\"name\":\"Duo\"}")).get("id").asLong();
        long memberId = body(post("/api/teams/" + teamId + "/invite", captain, "{\"osuUserId\":322}")).get("id").asLong();
        post("/api/teams/" + teamId + "/invitations/" + memberId + "/decline", friend, null).andExpect(status().isNoContent());
        post("/api/teams/" + teamId + "/invitations/" + memberId + "/accept", friend, null).andExpect(status().isConflict());
        long again = body(post("/api/teams/" + teamId + "/invite", captain, "{\"osuUserId\":322}").andExpect(status().isCreated()))
                .get("id").asLong();
        post("/api/teams/" + teamId + "/invitations/" + again + "/accept", friend, null).andExpect(status().isOk());
        post("/api/teams/" + teamId + "/leave", friend, null).andExpect(status().isNoContent());
        get("/api/teams/" + teamId, captain).andExpect(jsonPath("$.members.length()").value(1));
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(ints = {999999, 1000000, Integer.MAX_VALUE})
    void fullRankRangeRoundTrips(int rank) throws Exception {
        String host = login(18700);
        String player = login(18701);
        long id = soloTournament(host, "\"maxBws\":2147483647");
        String base = "/api/tournaments/" + id + "/registrations";
        for (int badges : new int[]{0, 2}) {
            var reg = body(post(base, player, java.util.Map.of("rank", rank, "badgeCount", badges))
                    .andExpect(status().isCreated()));
            assertThat(reg.get("bwsScore").decimalValue()).isEqualByComparingTo(BwsCalculator.calculate(rank, badges));
            post(base + "/me/withdraw", player, null).andExpect(status().isOk());
        }
        var team = body(post("/api/tournaments/" + teamTournament(host) + "/teams", player,
                java.util.Map.of("name", "Rank Cup", "rank", rank)).andExpect(status().isCreated()));
        assertThat(team.at("/members/0/bwsScore").decimalValue()).isEqualByComparingTo(BwsCalculator.calculate(rank, 0));
    }
}
