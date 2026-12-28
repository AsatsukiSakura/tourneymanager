package com.tourneymanager;

import com.fasterxml.jackson.databind.JsonNode;
import com.tourneymanager.support.ApiTestBase;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** End-to-end integration tests for Snake Draft (TEAM_DRAFT) in both BEFORE_QUALIFIERS and AFTER_QUALIFIERS modes. */
class TeamDraftApiTest extends ApiTestBase {

    private long registerAndApprove(long tournamentId, String host, String playerToken, int rank, int badges,
                                    boolean volunteer, String note) throws Exception {
        String payload = "{\"rank\":" + rank + ",\"badgeCount\":" + badges
                + ",\"captainVolunteer\":" + volunteer + ",\"note\":\"" + note + "\"}";
        long regId = body(post("/api/tournaments/" + tournamentId + "/registrations", playerToken, payload)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.captainVolunteer").value(volunteer)))
                .get("id").asLong();
        post("/api/tournaments/" + tournamentId + "/registrations/" + regId + "/review", host,
                "{\"status\":\"APPROVED\"}")
                .andExpect(status().isOk());
        return regId;
    }

    private void assertBracketBlocked(long id, String host) throws Exception {
        post("/api/tournaments/" + id + "/status", host, "{\"status\":\"BRACKET\"}")
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("DRAFT_NOT_FINALIZED"));
        get("/api/tournaments/" + id, host).andExpect(jsonPath("$.status").value("QUALIFIERS"));
    }

    @Test
    void beforeQualifiersFullSnakeDraftFlow() throws Exception {
        String host = login(600L);
        long id = createTournament(host,
                "\"format\":\"TEAM_DRAFT\",\"draftTiming\":\"BEFORE_QUALIFIERS\",\"teamMinSize\":2,\"teamMaxSize\":3");
        setStatus(id, host, "REGISTRATION");

        // Premade team creation is blocked for TEAM_DRAFT.
        String[] tokens = new String[6];
        long[] regIds = new long[6];
        for (int i = 0; i < 6; i++) {
            tokens[i] = login(610L + i);
        }
        post("/api/tournaments/" + id + "/teams", tokens[0], "{\"name\":\"Illegal\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("FORMAT_MISMATCH"));
        // Strict typing rejects non-boolean captainVolunteer.
        post("/api/tournaments/" + id + "/registrations", tokens[0], "{\"rank\":1000,\"captainVolunteer\":\"yes\"}")
                .andExpect(status().isBadRequest());

        for (int i = 0; i < 6; i++) {
            regIds[i] = registerAndApprove(id, host, tokens[i], 1000 + i * 500, 0, i < 3, "note-" + i);
        }
        // BEFORE_QUALIFIERS creates zero PLAYER entrants on approval.
        get("/api/tournaments/" + id + "/roster", null).andExpect(status().isOk())
                .andExpect(jsonPath("$.entrants.length()").value(0));

        // Anonymous board hides playerNote.
        JsonNode anonBoard = body(get("/api/tournaments/" + id + "/draft", null).andExpect(status().isOk()));
        assertThat(anonBoard.get("availablePlayers").get(0).get("playerNote").isNull()).isTrue();
        assertThat(anonBoard.get("status").asText()).isEqualTo("SETUP");

        setStatus(id, host, "QUALIFIERS");
        assertBracketBlocked(id, host); // No session

        // Appoint 2 captains (initially player 0 and player 1).
        JsonNode afterCap1 = body(post("/api/tournaments/" + id + "/draft/captains", host,
                "{\"registrationId\":" + regIds[0] + ",\"teamName\":\"Alpha\",\"teamTag\":\"ALP\"}")
                .andExpect(status().isCreated()));
        long cap1Id = afterCap1.at("/captains/0/id").asLong();
        JsonNode afterCap2 = body(post("/api/tournaments/" + id + "/draft/captains", host,
                "{\"registrationId\":" + regIds[1] + ",\"teamName\":\"Beta\",\"teamTag\":\"BET\"}")
                .andExpect(status().isCreated()));
        long cap2Id = afterCap2.at("/captains/1/id").asLong();

        // Captain can see notes and rename own team; cannot rename other captain's team.
        get("/api/tournaments/" + id + "/draft", tokens[0])
                .andExpect(jsonPath("$.availablePlayers[0].playerNote").isString());
        patch("/api/tournaments/" + id + "/draft/captains/" + cap1Id, tokens[0],
                "{\"teamName\":\"Alpha Renamed\",\"teamTag\":\"ALP2\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.captains[0].teamName").value("Alpha Renamed"));
        patch("/api/tournaments/" + id + "/draft/captains/" + cap1Id, tokens[1],
                "{\"teamName\":\"Hijack\"}")
                .andExpect(status().isForbidden());

        // Reorder by RANK_DESC -> player 1 (rank 1500) goes first, player 0 (rank 1000) second.
        JsonNode reordered = body(put("/api/tournaments/" + id + "/draft/order", host,
                "{\"sortBy\":\"RANK_DESC\"}").andExpect(status().isOk()));
        assertThat(reordered.at("/captains/0/id").asLong()).isEqualTo(cap2Id);
        assertThat(reordered.at("/captains/1/id").asLong()).isEqualTo(cap1Id);

        // Explicit reorder back to [cap1, cap2].
        put("/api/tournaments/" + id + "/draft/order", host,
                "{\"captainIds\":[" + cap1Id + "," + cap2Id + "]}").andExpect(status().isOk());

        // Roster size 4 fails against teamMaxSize=3.
        put("/api/tournaments/" + id + "/draft/config", host, "{\"rosterSize\":4}")
                .andExpect(status().isBadRequest());
        put("/api/tournaments/" + id + "/draft/config", host, "{\"rosterSize\":3}")
                .andExpect(status().isOk());

        assertBracketBlocked(id, host); // SETUP

        // Start draft -> LIVE, Pick #1 = cap1 (tokens[0]).
        post("/api/tournaments/" + id + "/draft/start", host, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("LIVE"))
                .andExpect(jsonPath("$.totalPicks").value(4))
                .andExpect(jsonPath("$.currentTurn.captainId").value(cap1Id));

        assertBracketBlocked(id, host); // LIVE

        // Early complete blocked before minSize=2 reached.
        post("/api/tournaments/" + id + "/draft/complete", host, null)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("TEAM_SIZE_INVALID"));

        // Non-captain and out-of-turn captain rejected.
        post("/api/tournaments/" + id + "/draft/picks", tokens[2], draftPick(id, host, regIds[3]))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("NOT_YOUR_TURN"));
        post("/api/tournaments/" + id + "/draft/picks", tokens[1], draftPick(id, host, regIds[3]))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("NOT_YOUR_TURN"));

        // P1: cap1 self-pick regIds[2] -> next is P2 (cap2).
        String stalePick = draftPick(id, host, regIds[3]);
        post("/api/tournaments/" + id + "/draft/picks", tokens[0], draftPick(id, host, regIds[2]))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.currentTurn.pickNumber").value(2))
                .andExpect(jsonPath("$.currentTurn.captainId").value(cap2Id))
                .andExpect(jsonPath("$.picks[0].staffOverride").value(false));
        post("/api/tournaments/" + id + "/draft/picks", host, stalePick)
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("DRAFT_CHANGED"));
        String staleUndo = draftUndo(id, host);

        // P2: cap2 self-pick regIds[3] -> snake reverse! P3 is cap2 again!
        post("/api/tournaments/" + id + "/draft/picks", tokens[1], draftPick(id, host, regIds[3]))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.currentTurn.pickNumber").value(3))
                .andExpect(jsonPath("$.currentTurn.captainId").value(cap2Id))
                .andExpect(jsonPath("$.currentTurn.reversedRound").value(true));

        // Drafted player cannot withdraw; staff cannot withdraw drafted player.
        post("/api/tournaments/" + id + "/registrations/me/withdraw", tokens[2], null)
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("WITHDRAW_LOCKED"));
        post("/api/tournaments/" + id + "/registrations/" + regIds[2] + "/review", host, "{\"status\":\"WITHDRAWN\"}")
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PLAYER_IN_DRAFT"));

        post("/api/tournaments/" + id + "/draft/picks/undo", host, staleUndo)
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("DRAFT_CHANGED"));
        // P3: cap2 picks regIds[4]; undo by host; host override picks regIds[5] (staffOverride=true).
        post("/api/tournaments/" + id + "/draft/picks", tokens[1], draftPick(id, host, regIds[4]))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.currentTurn.pickNumber").value(4));
        post("/api/tournaments/" + id + "/draft/picks/undo", host, draftUndo(id, host))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.currentTurn.pickNumber").value(3));
        post("/api/tournaments/" + id + "/draft/picks", host, draftPick(id, host, regIds[5]))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.picks[2].staffOverride").value(true))
                .andExpect(jsonPath("$.currentTurn.pickNumber").value(4))
                .andExpect(jsonPath("$.currentTurn.captainId").value(cap1Id));

        // P4: cap1 picks regIds[4] -> auto COMPLETED.
        post("/api/tournaments/" + id + "/draft/picks", tokens[0], draftPick(id, host, regIds[4]))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("COMPLETED"));

        assertBracketBlocked(id, host); // COMPLETED

        // Finalize -> FINALIZED, 2 TEAM entrants with null seeds, roster returns TEAM entries.
        post("/api/tournaments/" + id + "/draft/finalize", host, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("FINALIZED"))
                .andExpect(jsonPath("$.captains[0].teamStatus").value("APPROVED"))
                .andExpect(jsonPath("$.captains[0].entrantId").isNumber())
                .andExpect(jsonPath("$.captains[0].teamSeed").value(nullValue()));
        get("/api/tournaments/" + id + "/roster", null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.entrants.length()").value(2))
                .andExpect(jsonPath("$.entrants[0].kind").value("TEAM"))
                .andExpect(jsonPath("$.entrants[0].team.members.length()").value(3));

        // The finalized roster unlocks bracket generation.
        setStatus(id, host, "BRACKET");
        post("/api/tournaments/" + id + "/bracket/generate", host, "{\"bracketType\":\"SINGLE_ELIMINATION\",\"bestOf\":5}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalMatches").value(1));
    }

    @Test
    void afterQualifiersPreservesIndividualSeedingAndComputesTeamSeeds() throws Exception {
        String host = login(700L);
        long id = createTournament(host,
                "\"format\":\"TEAM_DRAFT\",\"draftTiming\":\"AFTER_QUALIFIERS\",\"teamMinSize\":2,\"teamMaxSize\":2");
        setStatus(id, host, "REGISTRATION");

        String[] tokens = new String[6];
        long[] regIds = new long[6];
        for (int i = 0; i < 6; i++) {
            tokens[i] = login(710L + i);
            regIds[i] = registerAndApprove(id, host, tokens[i], 2000 + i * 100, 0, i < 2, "");
        }
        // Draft write is blocked during REGISTRATION in AFTER_QUALIFIERS mode.
        post("/api/tournaments/" + id + "/draft/captains", host, "{\"registrationId\":" + regIds[0] + "}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DRAFT_STAGE_BLOCKED"));

        // Roster shows 6 individual PLAYER entrants before draft finalization.
        get("/api/tournaments/" + id + "/roster", null)
                .andExpect(jsonPath("$.entrants.length()").value(6))
                .andExpect(jsonPath("$.entrants[0].kind").value("PLAYER"));

        setStatus(id, host, "QUALIFIERS");
        JsonNode stage = body(post("/api/tournaments/" + id + "/stages", host,
                "{\"name\":\"Qualifiers\",\"type\":\"QUALIFIERS\"}").andExpect(status().isCreated()));
        long stageId = stage.get("id").asLong();
        long poolId = stage.at("/mappool/id").asLong();
        long slotId = body(post("/api/mappools/" + poolId + "/slots", host,
                "{\"category\":\"NM\",\"orderIndex\":1,\"beatmapId\":77001,\"artist\":\"A\",\"title\":\"T\",\"version\":\"V\",\"mapper\":\"M\"}")
                .andExpect(status().isCreated())).get("id").asLong();
        post("/api/mappools/" + poolId + "/publish", host, null).andExpect(status().isOk());
        long sessionId = body(post("/api/tournaments/" + id + "/qualifier-sessions", host,
                "{\"stageId\":" + stageId + ",\"name\":\"Lobby Q\"}").andExpect(status().isCreated())).get("id").asLong();

        // Enter scores descending: player 0 best (seed 1), player 5 worst (seed 6).
        JsonNode roster = body(get("/api/tournaments/" + id + "/roster", null));
        Map<Long, Long> entrantByOsu = new HashMap<>();
        for (JsonNode e : roster.get("entrants")) {
            entrantByOsu.put(e.get("osuUserId").asLong(), e.get("entrantId").asLong());
        }
        for (int i = 0; i < 6; i++) {
            long entId = entrantByOsu.get(710L + i);
            put("/api/qualifier-sessions/" + sessionId + "/scores/" + entId + "/" + slotId, host,
                    "{\"score\":" + (900_000 - i * 50_000) + ",\"mods\":\"NM\"}").andExpect(status().isOk());
        }
        post("/api/tournaments/" + id + "/seeding/generate", host, "{\"stageId\":" + stageId + "}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.standings.length()").value(6));

        // Appoint captains: player 5 (seed 6) and player 4 (seed 5), reorder by QUALIFIER_SEED_ASC -> player 4 first.
        long c1 = body(post("/api/tournaments/" + id + "/draft/captains", host,
                "{\"registrationId\":" + regIds[5] + ",\"teamName\":\"Team FiveSix\"}")
                .andExpect(status().isCreated())).at("/captains/0/id").asLong();
        long c2 = body(post("/api/tournaments/" + id + "/draft/captains", host,
                "{\"registrationId\":" + regIds[4] + ",\"teamName\":\"Team Four\"}")
                .andExpect(status().isCreated())).at("/captains/1/id").asLong();
        put("/api/tournaments/" + id + "/draft/order", host, "{\"sortBy\":\"QUALIFIER_SEED_ASC\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.captains[0].id").value(c2))
                .andExpect(jsonPath("$.captains[0].qualifierSeed").value(5));

        post("/api/tournaments/" + id + "/draft/start", host, null).andExpect(status().isOk());
        post("/api/tournaments/" + id + "/draft/picks", tokens[4], draftPick(id, host, regIds[2]))
                .andExpect(status().isCreated());
        // Reset back to SETUP, restart, pick again.
        post("/api/tournaments/" + id + "/draft/reset", host, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SETUP"))
                .andExpect(jsonPath("$.picksMade").value(0))
                .andExpect(jsonPath("$.captains.length()").value(2));

        post("/api/tournaments/" + id + "/draft/start", host, null).andExpect(status().isOk());
        // Team Four (seed 5) picks player 0 (seed 1) -> avg seed 3.0 -> Team seed 1!
        post("/api/tournaments/" + id + "/draft/picks", tokens[4], draftPick(id, host, regIds[0]))
                .andExpect(status().isCreated());
        // Team FiveSix (seed 6) picks player 3 (seed 4) -> avg seed 5.0 -> Team seed 2!
        post("/api/tournaments/" + id + "/draft/picks", tokens[5], draftPick(id, host, regIds[3]))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("COMPLETED"));

        // Finalize -> teams get seeds 1 & 2, player entrants retired, roster switches to TEAM.
        JsonNode finalized = body(post("/api/tournaments/" + id + "/draft/finalize", host, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("FINALIZED")));
        patch("/api/qualifier-sessions/" + sessionId, host, java.util.Map.of("status", "VOID"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("DRAFT_FINALIZED"));
        patch("/api/qualifier-sessions/" + sessionId, host, java.util.Map.of("name", "Corrected"))
                .andExpect(status().isOk());
        assertThat(finalized.at("/captains/0/teamSeed").asInt()).isEqualTo(1);
        assertThat(finalized.at("/captains/1/teamSeed").asInt()).isEqualTo(2);

        get("/api/tournaments/" + id + "/roster", null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.entrants.length()").value(2))
                .andExpect(jsonPath("$.entrants[0].kind").value("TEAM"))
                .andExpect(jsonPath("$.entrants[0].seed").value(1));

        get("/api/qualifier-sessions/" + sessionId + "/detail", host)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.historicalEntrants.length()").value(6))
                .andExpect(jsonPath("$.historicalEntrants[0].kind").value("PLAYER"));
        get("/api/tournaments/" + id, host).andExpect(jsonPath("$.draftFinalized").value(true));

        // Individual qualifier standings are STILL preserved publicly!
        get("/api/tournaments/" + id + "/seeding?stageId=" + stageId, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.standings.length()").value(6));

        // Editing qualifier scores or regenerating seeding is now locked.
        long ent0 = entrantByOsu.get(710L);
        put("/api/qualifier-sessions/" + sessionId + "/scores/" + ent0 + "/" + slotId, host,
                "{\"score\":999999,\"mods\":\"NM\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DRAFT_FINALIZED"));
        post("/api/tournaments/" + id + "/seeding/generate", host, "{\"stageId\":" + stageId + "}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DRAFT_FINALIZED"));

        // Transition to BRACKET and generate bracket succeeds.
        setStatus(id, host, "BRACKET");
        post("/api/tournaments/" + id + "/bracket/generate", host, "{\"bracketType\":\"SINGLE_ELIMINATION\",\"bestOf\":5}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalMatches").value(1));
    }

    @Test
    void bracketBlockedUntilDraftFinalizedAndNonDraftRejected() throws Exception {
        String host = login(800L);
        long solo = createTournament(host, null);
        get("/api/tournaments/" + solo + "/draft", host)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("FORMAT_MISMATCH"));

        long id = createTournament(host,
                "\"format\":\"TEAM_DRAFT\",\"draftTiming\":\"AFTER_QUALIFIERS\",\"teamMinSize\":2,\"teamMaxSize\":2");
        setStatus(id, host, "REGISTRATION");
        for (int i = 0; i < 4; i++) {
            registerAndApprove(id, host, login(810L + i), 1000 + i * 100, 0, i < 2, "");
        }
        setStatus(id, host, "QUALIFIERS");
        setStatus(id, host, "BRACKET");
        post("/api/tournaments/" + id + "/bracket/generate", host, "{\"bracketType\":\"SINGLE_ELIMINATION\",\"bestOf\":5}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DRAFT_NOT_FINALIZED"));
    }
}
