package com.tourneymanager;

import com.fasterxml.jackson.databind.JsonNode;
import com.tourneymanager.support.ApiTestBase;
import com.tourneymanager.tournament.TournamentStatus;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Tournament CRUD, strict input validation (MVP regression), lifecycle state machine and staff RBAC. */
class TournamentApiTest extends ApiTestBase {

    private static final Map<TournamentStatus, List<TournamentStatus>> PATH_TO = Map.of(
            TournamentStatus.DRAFT, List.of(),
            TournamentStatus.REGISTRATION, List.of(TournamentStatus.REGISTRATION),
            TournamentStatus.QUALIFIERS, List.of(TournamentStatus.REGISTRATION, TournamentStatus.QUALIFIERS),
            TournamentStatus.BRACKET, List.of(TournamentStatus.REGISTRATION, TournamentStatus.QUALIFIERS, TournamentStatus.BRACKET),
            TournamentStatus.COMPLETED, List.of(TournamentStatus.REGISTRATION, TournamentStatus.QUALIFIERS,
                    TournamentStatus.BRACKET, TournamentStatus.COMPLETED),
            TournamentStatus.ARCHIVED, List.of(TournamentStatus.ARCHIVED));

    private long tournamentIn(TournamentStatus status, String host) throws Exception {
        long id = createTournament(host, null);
        for (TournamentStatus step : PATH_TO.get(status)) {
            setStatus(id, host, step.name());
        }
        return id;
    }

    @Test
    void createsNormalizedTournamentAndCreatorBecomesHost() throws Exception {
        String host = login(100L);
        JsonNode created = body(post("/api/tournaments", host, """
                {"name":"  Spring Cup  ","ruleset":"OSU","startDate":"2026-12-01","description":"  First event  "}
                """).andExpect(status().isCreated()));
        long id = created.get("id").asLong();
        assertThat(created.get("name").asText()).isEqualTo("Spring Cup");
        assertThat(created.get("description").asText()).isEqualTo("First event");
        assertThat(created.get("status").asText()).isEqualTo("DRAFT");
        assertThat(created.get("format").asText()).isEqualTo("SOLO_1V1");
        assertThat(created.get("seedingMethod").asText()).isEqualTo("Z_SCORE");
        assertThat(created.get("myRoles").toString()).contains("HOST");
        get("/api/tournaments/" + id + "/staff", host).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].role").value("HOST"))
                .andExpect(jsonPath("$[0].osuUserId").value(100));
    }

    @Test
    void anonymousCannotCreate() throws Exception {
        post("/api/tournaments", null, "{\"name\":\"Cup\",\"ruleset\":\"OSU\"}").andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{}", "{\"name\":\"  \u3000 \u00a0\",\"ruleset\":\"OSU\"}",
            "{\"name\":\"Cup\",\"ruleset\":\"UNKNOWN\"}",
            "{\"name\":\"Cup\",\"ruleset\":0}",
            "{\"name\":\"Cup\",\"ruleset\":\"OSU\",\"startDate\":\"2026-02-30\"}",
            "{\"name\":\"Cup\",\"ruleset\":\"OSU\",\"extra\":1}", "{broken",
            "{\"name\":123,\"ruleset\":\"OSU\"}", "{\"name\":true,\"ruleset\":\"OSU\"}",
            "{\"name\":\"Cup\",\"ruleset\":\"OSU\",\"minRank\":\"100\"}",
            "{\"name\":\"Cup\",\"ruleset\":\"OSU\",\"minRank\":1.5}",
            "{\"name\":\"Cup\",\"ruleset\":\"OSU\",\"minRank\":5000,\"maxRank\":100}",
            "{\"name\":\"Cup\",\"ruleset\":\"OSU\",\"minRank\":0}",
            "{\"name\":\"Cup\",\"ruleset\":\"OSU\",\"minBws\":-1}",
            "{\"name\":\"Cup\",\"ruleset\":\"OSU\",\"format\":\"TEAM_DRAFT\",\"draftTiming\":\"INVALID\"}",
            "{\"name\":\"Cup\",\"ruleset\":\"OSU\",\"format\":\"TEAM_PREMADE\",\"teamMinSize\":4,\"teamMaxSize\":2}",
            "{\"name\":\"Cup\",\"ruleset\":\"OSU\",\"format\":\"TEAM_PREMADE\",\"teamMinSize\":1}",
            "{\"name\":\"Cup\",\"ruleset\":\"OSU\",\"registrationOpensAt\":\"2026-12-02T00:00:00\",\"registrationClosesAt\":\"2026-12-01T00:00:00\"}"
    })
    void rejectsInvalidTournamentWithoutWriting(String payload) throws Exception {
        String host = login(101L);
        post("/api/tournaments", host, payload).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").isNotEmpty())
                .andExpect(jsonPath("$.code").isNotEmpty());
        get("/api/tournaments?mine=true", host).andExpect(jsonPath("$.total").value(0));
    }

    @Test
    void rejectsExcessiveFieldsAndWrongMediaType() throws Exception {
        String host = login(102L);
        post("/api/tournaments", host, json.createObjectNode().put("name", "x".repeat(121)).put("ruleset", "OSU").toString())
                .andExpect(status().isBadRequest());
        post("/api/tournaments", host, json.createObjectNode().put("name", "Cup").put("ruleset", "OSU")
                .put("description", "x".repeat(2001)).toString()).andExpect(status().isBadRequest());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/tournaments")
                        .header("satoken", host).contentType("text/plain").content("name=Cup"))
                .andExpect(status().isUnsupportedMediaType());
    }

    @Test
    void supportsAllRulesetsAndTeamFormatDefaults() throws Exception {
        String host = login(103L);
        for (String mode : new String[]{"OSU", "TAIKO", "CATCH", "MANIA"}) {
            post("/api/tournaments", host, "{\"name\":\"Cup\",\"ruleset\":\"" + mode + "\"}")
                    .andExpect(status().isCreated()).andExpect(jsonPath("$.ruleset").value(mode));
        }
        post("/api/tournaments", host, "{\"name\":\"Teams\",\"ruleset\":\"OSU\",\"format\":\"TEAM_PREMADE\"}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.teamMinSize").value(2))
                .andExpect(jsonPath("$.teamMaxSize").value(4));
        post("/api/tournaments", host, "{\"name\":\"Draft\",\"ruleset\":\"OSU\",\"format\":\"TEAM_DRAFT\"}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.format").value("TEAM_DRAFT"))
                .andExpect(jsonPath("$.draftTiming").value("BEFORE_QUALIFIERS"))
                .andExpect(jsonPath("$.teamMinSize").value(2))
                .andExpect(jsonPath("$.teamMaxSize").value(4));
        long draftId = body(post("/api/tournaments", host,
                "{\"name\":\"Draft After\",\"ruleset\":\"OSU\",\"format\":\"TEAM_DRAFT\",\"draftTiming\":\"AFTER_QUALIFIERS\",\"teamMinSize\":2,\"teamMaxSize\":3}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.draftTiming").value("AFTER_QUALIFIERS"))).get("id").asLong();
        setStatus(draftId, host, "REGISTRATION");
        put("/api/tournaments/" + draftId, host,
                "{\"name\":\"Draft After\",\"ruleset\":\"OSU\",\"format\":\"TEAM_DRAFT\",\"draftTiming\":\"BEFORE_QUALIFIERS\",\"teamMinSize\":2,\"teamMaxSize\":3}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DRAFT_TIMING_LOCKED"));
    }

    @Test
    void draftIsHiddenFromPublicButVisibleToStaffAndListingFiltersWork() throws Exception {
        String host = login(104L);
        String stranger = login(105L);
        long draft = createTournament(host, "\"ruleset\":\"OSU\"".isEmpty() ? null : null);
        long open = createTournament(host, null);
        setStatus(open, host, "REGISTRATION");
        get("/api/tournaments/" + draft, null).andExpect(status().isNotFound());
        get("/api/tournaments/" + draft, stranger).andExpect(status().isNotFound());
        get("/api/tournaments/" + draft, host).andExpect(status().isOk());
        JsonNode publicList = body(get("/api/tournaments?size=50", null).andExpect(status().isOk()));
        assertThat(publicList.get("items").findValuesAsText("id")).contains(String.valueOf(open)).doesNotContain(String.valueOf(draft));
        JsonNode mine = body(get("/api/tournaments?mine=true", host));
        assertThat(mine.get("total").asInt()).isEqualTo(2);
        get("/api/tournaments?mine=true", null).andExpect(status().isUnauthorized());
        get("/api/tournaments?status=REGISTRATION&q=test&size=5&sort=name,asc", null).andExpect(status().isOk())
                .andExpect(jsonPath("$.size").value(5));
        get("/api/tournaments?status=NOPE", null).andExpect(status().isBadRequest());
        get("/api/tournaments?size=1000", null).andExpect(jsonPath("$.size").value(50));
    }

    @ParameterizedTest
    @EnumSource(TournamentStatus.class)
    void lifecycleAllowsOnlyLegalEdges(TournamentStatus from) throws Exception {
        String host = login(110L);
        Set<TournamentStatus> legal = from.allowedNext();
        for (TournamentStatus target : TournamentStatus.values()) {
            long id = tournamentIn(from, host);
            var result = post("/api/tournaments/" + id + "/status", host, "{\"status\":\"" + target + "\"}");
            if (legal.contains(target)) {
                result.andExpect(status().isOk()).andExpect(jsonPath("$.status").value(target.name()));
            } else {
                result.andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("INVALID_STATUS_TRANSITION"));
                get("/api/tournaments/" + id, host).andExpect(jsonPath("$.status").value(from.name()));
            }
        }
    }

    @Test
    void lifecycleEdgeTableMatchesDesign() {
        assertThat(TournamentStatus.DRAFT.allowedNext()).containsExactlyInAnyOrder(TournamentStatus.REGISTRATION, TournamentStatus.ARCHIVED);
        assertThat(TournamentStatus.REGISTRATION.allowedNext()).containsExactlyInAnyOrder(TournamentStatus.QUALIFIERS, TournamentStatus.ARCHIVED);
        assertThat(TournamentStatus.QUALIFIERS.allowedNext()).containsExactlyInAnyOrder(TournamentStatus.BRACKET, TournamentStatus.ARCHIVED);
        assertThat(TournamentStatus.BRACKET.allowedNext()).containsExactlyInAnyOrder(TournamentStatus.COMPLETED, TournamentStatus.ARCHIVED);
        assertThat(TournamentStatus.COMPLETED.allowedNext()).containsExactly(TournamentStatus.ARCHIVED);
        assertThat(TournamentStatus.ARCHIVED.allowedNext()).isEqualTo(EnumSet.noneOf(TournamentStatus.class));
    }

    @Test
    void archivedTournamentIsReadOnly() throws Exception {
        String host = login(111L);
        long id = createTournament(host, null);
        setStatus(id, host, "ARCHIVED");
        get("/api/tournaments/" + id, null).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ARCHIVED"));
        put("/api/tournaments/" + id, host, "{\"name\":\"Renamed\",\"ruleset\":\"OSU\"}")
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("TOURNAMENT_ARCHIVED"));
        post("/api/tournaments/" + id + "/staff", host, "{\"osuUserId\":5,\"role\":\"REFEREE\"}")
                .andExpect(status().isConflict());
        post("/api/tournaments/" + id + "/stages", host, "{\"name\":\"Q\",\"type\":\"QUALIFIERS\"}")
                .andExpect(status().isConflict());
    }

    @Test
    void formatAndRulesetLockAfterDraft() throws Exception {
        String host = login(112L);
        long id = createTournament(host, null);
        put("/api/tournaments/" + id, host, "{\"name\":\"Cup\",\"ruleset\":\"TAIKO\",\"format\":\"TEAM_PREMADE\"}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.ruleset").value("TAIKO"));
        setStatus(id, host, "REGISTRATION");
        put("/api/tournaments/" + id, host, "{\"name\":\"Cup\",\"ruleset\":\"TAIKO\",\"format\":\"SOLO_1V1\"}")
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("FORMAT_LOCKED"));
        put("/api/tournaments/" + id, host, "{\"name\":\"Cup\",\"ruleset\":\"OSU\",\"format\":\"TEAM_PREMADE\"}")
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("RULESET_LOCKED"));
        put("/api/tournaments/" + id, host, "{\"name\":\"Renamed Cup\",\"ruleset\":\"TAIKO\",\"format\":\"TEAM_PREMADE\"}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.name").value("Renamed Cup"));
    }

    @Test
    void onlyManagersCanEditOrTransition() throws Exception {
        String host = login(120L);
        String referee = login(121L);
        String player = login(122L);
        long id = createTournament(host, null);
        post("/api/tournaments/" + id + "/staff", host, "{\"osuUserId\":121,\"role\":\"REFEREE\"}").andExpect(status().isCreated());
        for (String token : new String[]{referee, player}) {
            post("/api/tournaments/" + id + "/status", token, "{\"status\":\"REGISTRATION\"}").andExpect(status().isForbidden());
            put("/api/tournaments/" + id, token, "{\"name\":\"Hijack\",\"ruleset\":\"OSU\"}").andExpect(status().isForbidden());
        }
        post("/api/tournaments/" + id + "/status", null, "{\"status\":\"REGISTRATION\"}").andExpect(status().isUnauthorized());
        // Super admin from OSU_ADMIN_IDS can manage any tournament.
        post("/api/tournaments/" + id + "/status", login(SUPER_ADMIN), "{\"status\":\"REGISTRATION\"}").andExpect(status().isOk());
    }

    @Test
    void staffRoleManagementRbac() throws Exception {
        String host = login(130L);
        String admin = login(131L);
        String mappooler = login(132L);
        long id = createTournament(host, null);
        post("/api/tournaments/" + id + "/staff", host, "{\"osuUserId\":131,\"role\":\"ADMIN\"}").andExpect(status().isCreated());
        post("/api/tournaments/" + id + "/staff", host, "{\"osuUserId\":132,\"username\":\"Pooler\",\"role\":\"MAPPOOLER\"}")
                .andExpect(status().isCreated()).andExpect(jsonPath("$.username").value("User132"));
        // ADMIN can add non-HOST roles, but not HOST.
        post("/api/tournaments/" + id + "/staff", admin, "{\"osuUserId\":133,\"role\":\"REFEREE\"}")
                .andExpect(status().isCreated()).andExpect(jsonPath("$.username").value("Player 133"));
        post("/api/tournaments/" + id + "/staff", admin, "{\"osuUserId\":133,\"username\":\"Ref\",\"role\":\"COMMENTATOR\"}")
                .andExpect(status().isCreated()).andExpect(jsonPath("$.username").value("Ref"));
        post("/api/tournaments/" + id + "/staff", admin, "{\"osuUserId\":133,\"role\":\"HOST\"}").andExpect(status().isForbidden());
        // MAPPOOLER cannot manage staff at all.
        post("/api/tournaments/" + id + "/staff", mappooler, "{\"osuUserId\":134,\"role\":\"REFEREE\"}").andExpect(status().isForbidden());
        // Duplicate role is a conflict; invalid role value is a 400.
        post("/api/tournaments/" + id + "/staff", host, "{\"osuUserId\":133,\"role\":\"REFEREE\"}").andExpect(status().isConflict());
        post("/api/tournaments/" + id + "/staff", host, "{\"osuUserId\":133,\"role\":\"JUDGE\"}").andExpect(status().isBadRequest());

        JsonNode staff = body(get("/api/tournaments/" + id + "/staff", host));
        long hostRoleId = -1;
        for (JsonNode role : staff) {
            if (role.get("role").asText().equals("HOST")) {
                hostRoleId = role.get("id").asLong();
            }
        }
        // ADMIN cannot remove HOST; HOST cannot remove the last HOST.
        delete("/api/tournaments/" + id + "/staff/" + hostRoleId, admin).andExpect(status().isForbidden());
        delete("/api/tournaments/" + id + "/staff/" + hostRoleId, host).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("LAST_HOST"));
        // With a second HOST the original can step down.
        post("/api/tournaments/" + id + "/staff", host, "{\"osuUserId\":131,\"role\":\"HOST\"}").andExpect(status().isCreated());
        delete("/api/tournaments/" + id + "/staff/" + hostRoleId, host).andExpect(status().isNoContent());
        delete("/api/tournaments/" + id + "/staff/999999", admin).andExpect(status().isNotFound());
    }

    @Test
    void permissionsAreScopedPerTournament() throws Exception {
        String hostA = login(140L);
        String hostB = login(141L);
        long a = createTournament(hostA, null);
        long b = createTournament(hostB, null);
        post("/api/tournaments/" + b + "/status", hostA, "{\"status\":\"REGISTRATION\"}").andExpect(status().isForbidden());
        JsonNode detail = body(get("/api/tournaments/" + a, hostA));
        assertThat(detail.get("myPermissions").toString()).contains("manage");
        setStatus(b, hostB, "REGISTRATION");
        JsonNode other = body(get("/api/tournaments/" + b, hostA));
        assertThat(other.get("myPermissions").size()).isZero();
    }

    @Test
    void draftModeAndCoachEnabledDefaultsAutoEnableAndLockAfterDraft() throws Exception {
        String host = login(113L);
        long captainDraftId = createTournament(host, "\"format\":\"TEAM_DRAFT\",\"draftTiming\":\"BEFORE_QUALIFIERS\"");
        get("/api/tournaments/" + captainDraftId, host)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.draftMode").value("CAPTAIN"))
                .andExpect(jsonPath("$.coachEnabled").value(false));

        long coachDraftId = createTournament(host,
                "\"format\":\"TEAM_DRAFT\",\"draftTiming\":\"BEFORE_QUALIFIERS\",\"draftMode\":\"COACH\",\"coachEnabled\":false");
        get("/api/tournaments/" + coachDraftId, host)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.draftMode").value("COACH"))
                .andExpect(jsonPath("$.coachEnabled").value(true));

        setStatus(coachDraftId, host, "REGISTRATION");
        put("/api/tournaments/" + coachDraftId, host,
                "{\"name\":\"Locked\",\"ruleset\":\"OSU\",\"format\":\"TEAM_DRAFT\",\"draftMode\":\"CAPTAIN\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DRAFT_MODE_LOCKED"));

        long premadeId = createTournament(host, "\"format\":\"TEAM_PREMADE\",\"coachEnabled\":true");
        get("/api/tournaments/" + premadeId, host)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.coachEnabled").value(true));
        setStatus(premadeId, host, "REGISTRATION");
        put("/api/tournaments/" + premadeId, host,
                "{\"name\":\"Locked Premade\",\"ruleset\":\"OSU\",\"format\":\"TEAM_PREMADE\",\"coachEnabled\":false}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("COACH_CONFIG_LOCKED"));
    }

    @Test
    void missingResourcesReturnNotFoundWithStructuredError() throws Exception {
        get("/api/tournaments/999999", null).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.code").value("NOT_FOUND"))
                .andExpect(jsonPath("$.path").value("/api/tournaments/999999"));
        get("/api/tournaments/abc", null).andExpect(status().isBadRequest());
        get("/api/does-not-exist", null).andExpect(status().isNotFound());
        get("/api/health", null).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ok"));
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {" ", ",", ",,", "name,,asc", "unknown", "name,asc"})
    void sortNeverFailsOnEmptySegments(String sort) throws Exception {
        get("/api/tournaments?sort=" + sort, null).andExpect(status().isOk());
    }
}
