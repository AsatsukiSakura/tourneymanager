package com.tourneymanager;

import com.fasterxml.jackson.databind.JsonNode;
import com.tourneymanager.bracket.MatchStatus;
import com.tourneymanager.support.ApiTestBase;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Bracket generation, match state machine, referee review, advancement (incl. double elimination) and B/P. */
class BracketApiTest extends ApiTestBase {
    private String host;
    private String referee;
    private long tournamentId;
    private final List<Long> seeds = new ArrayList<>(); // entrant ids in seed order (1-based index + 1)

    /** Tournament in BRACKET status with n approved players; seeds follow approval order. */
    private void setUp(int n, String bracketType) throws Exception {
        host = login(600L);
        referee = login(601L);
        tournamentId = createTournament(host, "\"bracketType\":\"" + bracketType + "\"");
        post("/api/tournaments/" + tournamentId + "/staff", host, "{\"osuUserId\":601,\"role\":\"REFEREE\"}").andExpect(status().isCreated());
        setStatus(tournamentId, host, "REGISTRATION");
        for (int i = 0; i < n; i++) {
            String player = login(610L + i);
            long regId = body(post("/api/tournaments/" + tournamentId + "/registrations", player, "{\"rank\":" + (100 + i) + "}"))
                    .get("id").asLong();
            seeds.add(body(post("/api/tournaments/" + tournamentId + "/registrations/" + regId + "/review", host,
                    "{\"status\":\"APPROVED\"}")).get("entrantId").asLong());
        }
        setStatus(tournamentId, host, "QUALIFIERS");
        setStatus(tournamentId, host, "BRACKET");
    }

    private long seed(int s) {
        return seeds.get(s - 1);
    }

    private JsonNode generate(String extra) throws Exception {
        return body(post("/api/tournaments/" + tournamentId + "/bracket/generate", host, extra == null ? "{}" : extra)
                .andExpect(status().isOk()));
    }

    private JsonNode bracket() throws Exception {
        return body(get("/api/tournaments/" + tournamentId + "/bracket", null).andExpect(status().isOk()));
    }

    private JsonNode find(String section, int round, int number) throws Exception {
        for (JsonNode r : bracket().get("rounds")) {
            for (JsonNode m : r.get("matches")) {
                if (m.get("section").asText().equals(section) && m.get("roundNumber").asInt() == round
                        && m.get("matchNumber").asInt() == number) {
                    return m;
                }
            }
        }
        return null;
    }

    private long side(JsonNode match, int slot) {
        JsonNode e = match.get("entrant" + slot);
        return e == null || e.isNull() ? -1 : e.get("entrantId").asLong();
    }

    /** Plays a match to completion: the given winner takes 3 of 4 games in a BO5. */
    private JsonNode play(long matchId, long winner) throws Exception {
        JsonNode match = body(post("/api/matches/" + matchId + "/start", referee, null).andExpect(status().isOk()));
        boolean firstWins = match.at("/entrant1/entrantId").asLong() == winner;
        long[][] games = {{900_000, 800_000}, {700_000, 750_000}, {910_000, 820_000}, {880_000, 860_000}};
        for (int i = 0; i < games.length; i++) {
            long a = games[i][0];
            long b = games[i][1];
            boolean wantFirst = i == 1 ? !firstWins : firstWins; // game 2 goes to the loser: 3-1
            long s1 = wantFirst ? Math.max(a, b) : Math.min(a, b);
            long s2 = wantFirst ? Math.min(a, b) : Math.max(a, b);
            post("/api/matches/" + matchId + "/games", referee,
                    "{\"beatmapId\":" + (5000 + i) + ",\"beatmapTitle\":\"Game " + (i + 1) + "\",\"entrant1Score\":" + s1
                            + ",\"entrant2Score\":" + s2 + "}").andExpect(status().isCreated());
        }
        return body(post("/api/matches/" + matchId + "/finalize", referee, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.winnerEntrantId").value(winner)));
    }

    @Test
    void matchStatusEdgeTableMatchesDesign() {
        assertThat(MatchStatus.SCHEDULED.allowedNext()).containsExactlyInAnyOrder(MatchStatus.LIVE, MatchStatus.FORFEIT);
        assertThat(MatchStatus.LIVE.allowedNext()).containsExactlyInAnyOrder(MatchStatus.COMPLETED, MatchStatus.FORFEIT);
        assertThat(MatchStatus.COMPLETED.allowedNext()).isEqualTo(EnumSet.noneOf(MatchStatus.class));
        assertThat(MatchStatus.FORFEIT.allowedNext()).isEqualTo(EnumSet.noneOf(MatchStatus.class));
    }

    @Test
    void doubleEliminationPlaysThroughGrandFinalReset() throws Exception {
        setUp(4, "DOUBLE_ELIMINATION");
        JsonNode generated = generate(null);
        assertThat(generated.get("bracketType").asText()).isEqualTo("DOUBLE_ELIMINATION");
        assertThat(generated.get("totalMatches").asInt()).isEqualTo(6);
        assertThat(generated.get("championEntrantId").isNull()).isTrue();

        JsonNode w1 = find("WINNERS", 1, 1);
        JsonNode w2 = find("WINNERS", 1, 2);
        assertThat(side(w1, 1)).isEqualTo(seed(1));
        assertThat(side(w1, 2)).isEqualTo(seed(4));
        assertThat(side(w2, 1)).isEqualTo(seed(2));
        assertThat(side(w2, 2)).isEqualTo(seed(3));

        play(w1.get("id").asLong(), seed(1));
        play(w2.get("id").asLong(), seed(2));
        // Losers of WB round 1 meet in LB round 1.
        JsonNode l1 = find("LOSERS", 1, 1);
        assertThat(List.of(side(l1, 1), side(l1, 2))).containsExactly(seed(4), seed(3));
        JsonNode wf = find("WINNERS", 2, 1);
        assertThat(List.of(side(wf, 1), side(wf, 2))).containsExactly(seed(1), seed(2));

        play(wf.get("id").asLong(), seed(1));
        play(l1.get("id").asLong(), seed(3));
        // LB final: LB R1 winner (slot 1) vs WB final loser (slot 2).
        JsonNode lf = find("LOSERS", 2, 1);
        assertThat(List.of(side(lf, 1), side(lf, 2))).containsExactly(seed(3), seed(2));
        play(lf.get("id").asLong(), seed(3));

        JsonNode gf = find("GRAND_FINAL", 1, 1);
        assertThat(List.of(side(gf, 1), side(gf, 2))).containsExactly(seed(1), seed(3));
        // The losers-bracket champion wins the first grand final → bracket reset match is created.
        play(gf.get("id").asLong(), seed(3));
        JsonNode afterGf = bracket();
        assertThat(afterGf.get("championEntrantId").isNull()).isTrue();
        assertThat(afterGf.get("totalMatches").asInt()).isEqualTo(7);
        JsonNode reset = find("GRAND_FINAL_RESET", 1, 1);
        assertThat(reset).isNotNull();
        assertThat(List.of(side(reset, 1), side(reset, 2))).containsExactly(seed(1), seed(3));
        play(reset.get("id").asLong(), seed(3));
        JsonNode done = bracket();
        assertThat(done.get("championEntrantId").asLong()).isEqualTo(seed(3));
        assertThat(done.get("completedMatches").asInt()).isEqualTo(7);

        // The finished bracket can no longer be regenerated.
        post("/api/tournaments/" + tournamentId + "/bracket/generate", host, "{\"force\":true}")
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("BRACKET_IN_PROGRESS"));
    }

    @Test
    void doubleEliminationWinnersChampionTakesTitleWithoutReset() throws Exception {
        setUp(4, "DOUBLE_ELIMINATION");
        generate(null);
        play(find("WINNERS", 1, 1).get("id").asLong(), seed(1));
        play(find("WINNERS", 1, 2).get("id").asLong(), seed(2));
        play(find("WINNERS", 2, 1).get("id").asLong(), seed(1));
        play(find("LOSERS", 1, 1).get("id").asLong(), seed(3));
        play(find("LOSERS", 2, 1).get("id").asLong(), seed(2));
        play(find("GRAND_FINAL", 1, 1).get("id").asLong(), seed(1));
        JsonNode done = bracket();
        assertThat(done.get("championEntrantId").asLong()).isEqualTo(seed(1));
        assertThat(find("GRAND_FINAL_RESET", 1, 1)).isNull();
    }

    @Test
    void singleEliminationByesAndForfeitAdvancement() throws Exception {
        setUp(5, "SINGLE_ELIMINATION");
        JsonNode generated = generate("{\"bestOf\":3}");
        assertThat(generated.get("totalMatches").asInt()).isEqualTo(7);
        assertThat(generated.get("completedMatches").asInt()).isEqualTo(3); // three byes auto-advance
        assertThat(generated.get("stages").findValuesAsText("type")).contains("QF", "SF", "FINALS");

        JsonNode sf1 = find("WINNERS", 2, 1);
        assertThat(side(sf1, 1)).isEqualTo(seed(1));
        assertThat(side(sf1, 2)).isEqualTo(-1); // awaiting 4 vs 5
        post("/api/matches/" + sf1.get("id").asLong() + "/start", referee, null).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("MATCH_NOT_READY"));

        // Regenerating before play is allowed only with force=true.
        post("/api/tournaments/" + tournamentId + "/bracket/generate", host, "{}").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("BRACKET_EXISTS"));
        generate("{\"force\":true,\"bestOf\":3}");

        JsonNode qf2 = find("WINNERS", 1, 2);
        assertThat(List.of(side(qf2, 1), side(qf2, 2))).containsExactly(seed(4), seed(5));
        long qf2Id = qf2.get("id").asLong();
        post("/api/matches/" + qf2Id + "/forfeit", referee, "{\"winnerEntrantId\":" + seed(1) + "}")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_WINNER"));
        post("/api/matches/" + qf2Id + "/forfeit", referee, "{\"winnerEntrantId\":" + seed(5) + ",\"reason\":\"no-show\"}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("FORFEIT"))
                .andExpect(jsonPath("$.notes").value("弃权：no-show"));
        assertThat(side(find("WINNERS", 2, 1), 2)).isEqualTo(seed(5));
        post("/api/matches/" + qf2Id + "/forfeit", referee, "{\"winnerEntrantId\":" + seed(4) + "}")
                .andExpect(status().isConflict());
        post("/api/tournaments/" + tournamentId + "/bracket/generate", host, "{\"force\":true}")
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("BRACKET_IN_PROGRESS"));
    }

    @Test
    void matchStateMachineAndRefereeReview() throws Exception {
        setUp(2, "SINGLE_ELIMINATION");
        generate("{\"bestOf\":3}");
        JsonNode finalMatch = find("WINNERS", 1, 1);
        long id = finalMatch.get("id").asLong();
        long a = side(finalMatch, 1);
        long b = side(finalMatch, 2);

        // SCHEDULED: no games, no finalize; bestOf editable.
        post("/api/matches/" + id + "/games", referee, "{\"beatmapId\":1,\"entrant1Score\":1,\"entrant2Score\":0}")
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("MATCH_NOT_LIVE"));
        post("/api/matches/" + id + "/finalize", referee, null).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_STATUS_TRANSITION"));
        patch("/api/matches/" + id, referee, "{\"bestOf\":4}").andExpect(status().isBadRequest());
        patch("/api/matches/" + id, referee, "{\"bestOf\":5,\"scheduledAt\":\"2026-12-24T20:00:00\",\"mpLink\":\"https://osu.ppy.sh/community/matches/42\"}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.bestOf").value(5))
                .andExpect(jsonPath("$.mpLink").value("https://osu.ppy.sh/community/matches/42"));
        patch("/api/matches/" + id, referee, "{\"mpLink\":\"not a link\"}").andExpect(status().isBadRequest());

        post("/api/matches/" + id + "/start", referee, null).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("LIVE"));
        post("/api/matches/" + id + "/start", referee, null).andExpect(status().isConflict());
        patch("/api/matches/" + id, referee, "{\"bestOf\":3}").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("BEST_OF_LOCKED"));

        // A tie needs an explicit winner.
        post("/api/matches/" + id + "/games", referee, "{\"beatmapId\":1,\"entrant1Score\":500,\"entrant2Score\":500}")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("WINNER_REQUIRED"));
        post("/api/matches/" + id + "/games", referee, "{\"beatmapId\":1,\"entrant1Score\":500,\"entrant2Score\":500,\"winnerEntrantId\":" + a + "}")
                .andExpect(status().isCreated()).andExpect(jsonPath("$.entrant1Score").value(1));
        post("/api/matches/" + id + "/games", referee, "{\"beatmapId\":1,\"entrant1Score\":1,\"entrant2Score\":0,\"winnerEntrantId\":999999}")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_WINNER"));
        post("/api/matches/" + id + "/games", referee, "{\"entrant1Score\":1,\"entrant2Score\":0}")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_BEATMAP"));
        // Warmup and disconnect games.
        JsonNode warm = body(post("/api/matches/" + id + "/games", referee,
                "{\"beatmapId\":2,\"entrant1Score\":100,\"entrant2Score\":900,\"status\":\"WARMUP\"}").andExpect(status().isCreated()));
        assertThat(warm.get("entrant2Score").asInt()).isZero();
        JsonNode dc = body(post("/api/matches/" + id + "/games", referee,
                "{\"beatmapId\":3,\"entrant1Score\":0,\"entrant2Score\":700000,\"status\":\"DISCONNECT_REVIEW\",\"reviewNote\":\"dc\"}")
                .andExpect(status().isCreated()));
        assertThat(dc.get("pendingReviewCount").asInt()).isEqualTo(1);
        long dcGame = dc.get("games").get(2).get("id").asLong();
        post("/api/matches/" + id + "/games", referee, "{\"beatmapId\":4,\"entrant1Score\":1000,\"entrant2Score\":10}").andExpect(status().isCreated());
        post("/api/matches/" + id + "/games", referee, "{\"beatmapId\":5,\"entrant1Score\":1000,\"entrant2Score\":10}").andExpect(status().isCreated());
        // 3 counted wins but a disconnect still awaits a ruling.
        post("/api/matches/" + id + "/finalize", referee, null).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("MATCH_HAS_PENDING_REVIEW"));

        // Ruling: the disconnected game is replayed in the other player's favour (counted), giving 3-1.
        patch("/api/matches/" + id + "/games/" + dcGame + "/review", login(699L), "{\"status\":\"VOID\"}").andExpect(status().isForbidden());
        patch("/api/matches/" + id + "/games/" + dcGame + "/review", referee, "{\"status\":\"ACTIVE\",\"reviewNote\":\"keep score\"}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.pendingReviewCount").value(0))
                .andExpect(jsonPath("$.entrant1Score").value(3)).andExpect(jsonPath("$.entrant2Score").value(1));
        // Reclassifying a counted game as WARMUP removes it from the series score.
        long firstGame = body(get("/api/matches/" + id, referee)).get("games").get(0).get("id").asLong();
        patch("/api/matches/" + id + "/games/" + firstGame + "/review", referee, "{\"status\":\"WARMUP\"}")
                .andExpect(jsonPath("$.entrant1Score").value(2));
        post("/api/matches/" + id + "/finalize", referee, null).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("MATCH_NOT_DECIDED"));
        patch("/api/matches/" + id + "/games/" + firstGame + "/review", referee,
                "{\"status\":\"ACTIVE\",\"entrant1Score\":10,\"entrant2Score\":20}")
                .andExpect(jsonPath("$.entrant2Score").value(2));
        post("/api/matches/" + id + "/games", referee, "{\"beatmapId\":6,\"entrant1Score\":2000,\"entrant2Score\":10}").andExpect(status().isCreated());
        JsonNode finished = body(post("/api/matches/" + id + "/finalize", referee, null).andExpect(status().isOk()));
        assertThat(finished.get("winnerEntrantId").asLong()).isEqualTo(a);
        assertThat(finished.get("entrant1Score").asInt()).isEqualTo(3);
        assertThat(finished.get("entrant2Score").asInt()).isEqualTo(2);
        assertThat(bracket().get("championEntrantId").asLong()).isEqualTo(a);
        assertThat(b).isNotEqualTo(a);

        // Terminal: everything is locked.
        post("/api/matches/" + id + "/forfeit", referee, "{\"winnerEntrantId\":" + b + "}").andExpect(status().isConflict());
        patch("/api/matches/" + id, referee, "{\"notes\":\"x\"}").andExpect(status().isConflict());
        patch("/api/matches/" + id + "/games/" + firstGame + "/review", referee, "{\"status\":\"VOID\"}")
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("MATCH_NOT_LIVE"));
    }

    @Test
    void bracketAndMatchPermissions() throws Exception {
        setUp(2, "SINGLE_ELIMINATION");
        String mappooler = login(640L);
        String player = login(641L);
        post("/api/tournaments/" + tournamentId + "/staff", host, "{\"osuUserId\":640,\"role\":\"MAPPOOLER\"}").andExpect(status().isCreated());
        post("/api/tournaments/" + tournamentId + "/bracket/generate", referee, "{}").andExpect(status().isForbidden());
        post("/api/tournaments/" + tournamentId + "/bracket/generate", null, "{}").andExpect(status().isUnauthorized());
        generate(null);
        long id = find("WINNERS", 1, 1).get("id").asLong();
        for (String token : new String[]{mappooler, player}) {
            post("/api/matches/" + id + "/start", token, null).andExpect(status().isForbidden());
            post("/api/matches/" + id + "/forfeit", token, "{\"winnerEntrantId\":" + seed(1) + "}").andExpect(status().isForbidden());
        }
        get("/api/matches/" + id, null).andExpect(status().isOk());
        get("/api/tournaments/" + tournamentId + "/matches?status=SCHEDULED", null).andExpect(jsonPath("$.length()").value(1));
        get("/api/tournaments/" + tournamentId + "/matches?status=LIVE", null).andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void generationRequiresBracketStageAndEnoughEntrants() throws Exception {
        host = login(650L);
        long id = createTournament(host, null);
        setStatus(id, host, "REGISTRATION");
        setStatus(id, host, "QUALIFIERS");
        post("/api/tournaments/" + id + "/bracket/generate", host, "{}").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("BRACKET_LOCKED"));
        setStatus(id, host, "BRACKET");
        post("/api/tournaments/" + id + "/bracket/generate", host, "{}").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("NOT_ENOUGH_ENTRANTS"));
        post("/api/tournaments/" + id + "/bracket/generate", host, "{\"bestOf\":4}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_BEST_OF"));
        get("/api/tournaments/" + id + "/bracket", null).andExpect(jsonPath("$.totalMatches").value(0));
    }

    @Test
    void banPickRules() throws Exception {
        setUp(2, "SINGLE_ELIMINATION");
        generate(null);
        JsonNode match = find("WINNERS", 1, 1);
        long id = match.get("id").asLong();
        long stage = match.get("stageId").asLong();
        long pool = -1;
        for (JsonNode s : body(get("/api/tournaments/" + tournamentId + "/stages", host))) {
            if (s.get("id").asLong() == stage) {
                pool = s.at("/mappool/id").asLong();
            }
        }
        long nm1 = body(post("/api/mappools/" + pool + "/slots", host,
                "{\"category\":\"NM\",\"orderIndex\":1,\"beatmapId\":11,\"artist\":\"A\",\"title\":\"T\",\"version\":\"V\"}")).get("id").asLong();
        long hd1 = body(post("/api/mappools/" + pool + "/slots", host,
                "{\"category\":\"HD\",\"orderIndex\":1,\"beatmapId\":12,\"artist\":\"A\",\"title\":\"T\",\"version\":\"V\"}")).get("id").asLong();
        JsonNode ban = body(post("/api/matches/" + id + "/banpicks", referee,
                "{\"phase\":\"BAN\",\"entrantId\":" + seed(1) + ",\"slotId\":" + nm1 + "}").andExpect(status().isCreated()));
        assertThat(ban.get("actionOrder").asInt()).isEqualTo(1);
        post("/api/matches/" + id + "/banpicks", referee, "{\"phase\":\"PICK\",\"entrantId\":" + seed(2) + ",\"slotId\":" + nm1 + "}")
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SLOT_ALREADY_USED"));
        post("/api/matches/" + id + "/banpicks", referee, "{\"phase\":\"PICK\",\"entrantId\":999999,\"slotId\":" + hd1 + "}")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_ENTRANT"));
        post("/api/matches/" + id + "/banpicks", referee, "{\"phase\":\"PICK\",\"entrantId\":" + seed(2) + ",\"slotId\":" + hd1 + ",\"actionOrder\":1}")
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ORDER_ALREADY_USED"));
        post("/api/matches/" + id + "/banpicks", referee, "{\"phase\":\"PICK\",\"entrantId\":" + seed(2) + ",\"slotId\":" + hd1 + "}")
                .andExpect(status().isCreated()).andExpect(jsonPath("$.actionOrder").value(2));
        // Unpublished pool: the public sees B/P order but not the slot details.
        JsonNode publicView = body(get("/api/matches/" + id, null));
        assertThat(publicView.get("banPicks").size()).isEqualTo(2);
        assertThat(publicView.get("banPicks").get(0).get("slot").isNull()).isTrue();
        assertThat(publicView.get("mappool").isNull()).isTrue();
        assertThat(body(get("/api/matches/" + id, referee)).get("mappool").get("slots").size()).isEqualTo(2);
        delete("/api/matches/" + id + "/banpicks/" + ban.get("id").asLong(), referee).andExpect(status().isNoContent());
        delete("/api/matches/" + id + "/banpicks/" + ban.get("id").asLong(), referee).andExpect(status().isNotFound());
        // Slots from another stage's pool are rejected.
        long otherStage = body(post("/api/tournaments/" + tournamentId + "/stages", host, "{\"name\":\"Q\",\"type\":\"QUALIFIERS\"}")).at("/mappool/id").asLong();
        long foreign = body(post("/api/mappools/" + otherStage + "/slots", host,
                "{\"category\":\"NM\",\"orderIndex\":1,\"beatmapId\":13,\"artist\":\"A\",\"title\":\"T\",\"version\":\"V\"}")).get("id").asLong();
        post("/api/matches/" + id + "/banpicks", referee, "{\"phase\":\"BAN\",\"entrantId\":" + seed(1) + ",\"slotId\":" + foreign + "}")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("SLOT_NOT_IN_STAGE"));
    }

    @Test
    void obsSnapshotIsPublicReadOnlyAndHidesDrafts() throws Exception {
        setUp(2, "SINGLE_ELIMINATION");
        get("/api/obs/tournaments/" + tournamentId, null).andExpect(status().isOk()).andExpect(jsonPath("$.match").doesNotExist());
        generate(null);
        long id = find("WINNERS", 1, 1).get("id").asLong();
        post("/api/matches/" + id + "/start", referee, null).andExpect(status().isOk());
        post("/api/matches/" + id + "/games", referee,
                "{\"beatmapId\":1,\"entrant1Score\":0,\"entrant2Score\":5,\"status\":\"DISCONNECT_REVIEW\",\"reviewNote\":\"SECRET-NOTE\"}");
        JsonNode obs = body(get("/api/obs/tournaments/" + tournamentId, null).andExpect(status().isOk()));
        assertThat(obs.at("/match/id").asLong()).isEqualTo(id);
        assertThat(obs.at("/match/status").asText()).isEqualTo("LIVE");
        assertThat(obs.toString()).doesNotContain("SECRET-NOTE");
        get("/api/obs/tournaments/" + tournamentId + "?matchId=999999", null).andExpect(status().isNotFound());
        long draft = createTournament(host, null);
        get("/api/obs/tournaments/" + draft, null).andExpect(status().isNotFound());
    }

    @Test
    void obsIntermissionSelectsTheLastPublishedKnockoutPoolInStageOrder() throws Exception {
        setUp(2, "SINGLE_ELIMINATION");
        String snapshotPath = "/api/obs/tournaments/" + tournamentId;
        long qualifierPool = createStagePool("Qualifiers", "QUALIFIERS", 30);
        long quarterfinalsPool = createStagePool("Quarterfinals", "QF", 10);
        long semifinalsPool = createStagePool("Semifinals", "SF", 20);
        post("/api/mappools/" + qualifierPool + "/publish", host, null).andExpect(status().isOk());
        get(snapshotPath, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.match").doesNotExist())
                .andExpect(jsonPath("$.mappool").doesNotExist())
                .andExpect(jsonPath("$.stageName").doesNotExist());

        post("/api/mappools/" + quarterfinalsPool + "/slots", host,
                "{\"category\":\"NM\",\"orderIndex\":1,\"beatmapId\":123,\"artist\":\"A\",\"title\":\"T\",\"version\":\"V\"}")
                .andExpect(status().isCreated());
        post("/api/mappools/" + quarterfinalsPool + "/publish", host, null).andExpect(status().isOk());
        get(snapshotPath, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.match").doesNotExist())
                .andExpect(jsonPath("$.stageName").value("Quarterfinals"))
                .andExpect(jsonPath("$.mappool.id").value(quarterfinalsPool))
                .andExpect(jsonPath("$.mappool.published").value(true))
                .andExpect(jsonPath("$.mappool.slots[0].label").value("NM1"));

        post("/api/mappools/" + semifinalsPool + "/publish", host, null).andExpect(status().isOk());
        get(snapshotPath, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.stageName").value("Semifinals"))
                .andExpect(jsonPath("$.mappool.id").value(semifinalsPool));
    }

    private long createStagePool(String name, String type, int sortOrder) throws Exception {
        return body(post("/api/tournaments/" + tournamentId + "/stages", host,
                "{\"name\":\"%s\",\"type\":\"%s\",\"sortOrder\":%d}".formatted(name, type, sortOrder))
                .andExpect(status().isCreated())).at("/mappool/id").asLong();
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(ints = {2, 3, 4})
    void splitNeedsAtLeastFourPlayers(int n) throws Exception {
        setUp(n, "SPLIT_DOUBLE_ELIMINATION");
        if (n == 4) {
            generate(null);
        } else {
            post("/api/tournaments/" + tournamentId + "/bracket/generate", host, "{}")
                    .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("NOT_ENOUGH_ENTRANTS"));
        }
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(ints = {0, 497, 498, 500})
    void fullForfeitReasonFitsInNotes(int length) throws Exception {
        setUp(2, "SINGLE_ELIMINATION");
        generate(null);
        var match = find("WINNERS", 1, 1);
        String reason = "雨".repeat(length);
        post("/api/matches/" + match.get("id").asLong() + "/forfeit", referee,
                java.util.Map.of("winnerEntrantId", side(match, 1), "reason", reason))
                .andExpect(status().isOk()).andExpect(jsonPath("$.notes").value(length == 0 ? "弃权" : "弃权：" + reason));
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"AAA", "AAB", "ABA"})
    void firstTwoWinsEndBestOfThree(String winners) throws Exception {
        setUp(2, "SINGLE_ELIMINATION");
        generate("{\"bestOf\":3}");
        String path = "/api/matches/" + find("WINNERS", 1, 1).get("id").asLong();
        post(path + "/start", referee, null).andExpect(status().isOk());
        for (int i = 0; i < 3; i++) {
            boolean a = winners.charAt(i) == 'A';
            post(path + "/games", referee, java.util.Map.of("beatmapId", 100 + i,
                    "entrant1Score", a ? 2 : 1, "entrant2Score", a ? 1 : 2)).andExpect(status().isCreated());
        }
        var result = post(path + "/finalize", referee, null);
        if ("ABA".equals(winners)) result.andExpect(status().isOk());
        else result.andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("EXTRA_ACTIVE_GAME"));
    }
}
