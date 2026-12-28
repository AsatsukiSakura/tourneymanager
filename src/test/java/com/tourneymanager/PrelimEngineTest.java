package com.tourneymanager;

import com.tourneymanager.bracket.BracketMatch;
import com.tourneymanager.bracket.BracketSection;
import com.tourneymanager.bracket.GameStatus;
import com.tourneymanager.bracket.MatchGame;
import com.tourneymanager.bracket.MatchStatus;
import com.tourneymanager.mappool.StageType;
import com.tourneymanager.prelim.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;

class PrelimEngineTest {

    @Test
    void fiveTeamGroupRoundRobinAndSlotParityDualMappool() {
        List<GroupEntry> entries = new ArrayList<>();
        for (int s = 1; s <= 5; s++) {
            GroupEntry e = new GroupEntry();
            e.setGroupCode("A");
            e.setSlotNumber(s);
            e.setEntrantId((long) s);
            entries.add(e);
        }
        List<GroupStagePlanner.PlannedGroupMatch> matches =
                GroupStagePlanner.planRoundRobin(entries, DualMappoolMode.SLOT_PARITY);
        // C(5,2) = 10 matches
        assertThat(matches).hasSize(10);
        // 5 adjacent pairs on a 5-cycle -> GROUP_1; 5 non-adjacent pairs -> GROUP_2
        long pool1 = matches.stream().filter(m -> m.stageType() == StageType.GROUP_1).count();
        long pool2 = matches.stream().filter(m -> m.stageType() == StageType.GROUP_2).count();
        assertThat(pool1).isEqualTo(5);
        assertThat(pool2).isEqualTo(5);
    }

    @Test
    void groupScoringCloseLossAndSevenClauseCommonMapTiebreak() {
        GroupStageConfig cfg = new GroupStageConfig();
        cfg.setGroupCount(2);
        cfg.setBestOf(9);
        cfg.setWinPoints(3);
        cfg.setCloseWinPoints(2);
        cfg.setCloseLossPoints(1);
        cfg.setLossPoints(0);
        cfg.setAdvanceWbPerGroup(2);
        cfg.setAdvanceLbPerGroup(1);

        List<GroupEntry> entries = List.of(gEntry("A", 1, 1L), gEntry("A", 2, 2L), gEntry("A", 3, 3L));
        // Circular 3-way tie: 1 beats 2 (5-4), 2 beats 3 (5-4), 3 beats 1 (5-4) -> all 3 pts, diff 0, H2H all tied!
        BracketMatch m1 = groupMatch(1L, "A", 1L, 2L, 5, 4);
        BracketMatch m2 = groupMatch(2L, "A", 2L, 3L, 5, 4);
        BracketMatch m3 = groupMatch(3L, "A", 3L, 1L, 5, 4);
        // Common beatmap 99999 played by all three; entrant 3 highest avg score, then 2, then 1
        List<MatchGame> games = List.of(
                activeGame(1L, 99999L, 700_000L, 800_000L),
                activeGame(2L, 99999L, 820_000L, 900_000L),
                activeGame(3L, 99999L, 920_000L, 720_000L)
        );
        Map<String, List<GroupStandingsCalculator.GroupStandingRow>> res =
                GroupStandingsCalculator.compute(cfg, entries, List.of(m1, m2, m3), games);
        List<GroupStandingsCalculator.GroupStandingRow> rows = res.get("A");
        assertThat(rows).extracting(GroupStandingsCalculator.GroupStandingRow::entrantId)
                .containsExactly(3L, 2L, 1L);
        assertThat(rows).allSatisfy(r -> {
            assertThat(r.points()).isEqualTo(3);
            assertThat(r.closeWins()).isEqualTo(1);
            assertThat(r.closeLosses()).isEqualTo(1);
            assertThat(r.tied()).isFalse();
            assertThat(r.tiebreakReason()).isEqualTo("COMMON_MAP_SCORE");
        });
    }

    @Test
    void sixteenTeamCsMajorSwissCompletesInFiveRoundsWithNoRematches() {
        SwissStageConfig cfg = new SwissStageConfig();
        cfg.setMode(SwissMode.WIN_LOSS_BUCKET);
        cfg.setTotalRounds(5);
        cfg.setWinsToAdvance(3);
        cfg.setLossesToEliminate(3);
        cfg.setBestOf(9);
        cfg.setAdvanceWbCount(4);
        cfg.setAdvanceLbCount(4);
        cfg.setPool1UntilRound(2);

        List<SwissEntry> entries = new ArrayList<>();
        for (int i = 1; i <= 16; i++) {
            SwissEntry e = new SwissEntry();
            e.setEntrantId((long) i);
            e.setInitialSeed(i);
            entries.add(e);
        }
        List<BracketMatch> history = new ArrayList<>();
        Set<String> pairsSeen = new HashSet<>();
        long nextId = 1;
        for (int r = 1; r <= 5; r++) {
            List<SwissStandingsCalculator.SwissStandingRow> standings = SwissStandingsCalculator.compute(cfg, entries, history);
            List<SwissPlanner.PlannedSwissMatch> planned = SwissPlanner.pairRound(cfg, r, standings, history);
            assertThat(planned).isNotEmpty();
            for (SwissPlanner.PlannedSwissMatch pm : planned) {
                String pairKey = Math.min(pm.entrant1Id(), pm.entrant2Id()) + "-" + Math.max(pm.entrant1Id(), pm.entrant2Id());
                assertThat(pairsSeen.add(pairKey)).as("No rematch in round " + r + " for " + pairKey).isTrue();
                BracketMatch m = new BracketMatch();
                m.setId(nextId++);
                m.setSection(BracketSection.SWISS);
                m.setRoundNumber(r);
                m.setBestOf(9);
                m.setEntrant1Id(pm.entrant1Id());
                m.setEntrant2Id(pm.entrant2Id());
                m.setSlot1Bye(false);
                m.setSlot2Bye(false);
                // Lower seed wins most matches
                boolean aWins = pm.entrant1Id() < pm.entrant2Id();
                m.setEntrant1Score(aWins ? 5 : 3);
                m.setEntrant2Score(aWins ? 3 : 5);
                m.setWinnerEntrantId(aWins ? pm.entrant1Id() : pm.entrant2Id());
                m.setStatus(MatchStatus.COMPLETED);
                history.add(m);
            }
        }
        List<SwissStandingsCalculator.SwissStandingRow> finalRows = SwissStandingsCalculator.compute(cfg, entries, history);
        assertThat(finalRows.stream().filter(s -> s.status() == SwissEntrantStatus.ADVANCED).count()).isEqualTo(8);
        assertThat(finalRows.stream().filter(s -> s.status() == SwissEntrantStatus.ELIMINATED).count()).isEqualTo(8);
        assertThat(finalRows.stream().filter(s -> s.zone() == QualificationZone.WB).count()).isEqualTo(4);
        assertThat(finalRows.stream().filter(s -> s.zone() == QualificationZone.LB).count()).isEqualTo(4);
    }

    @Test
    void fourteenTeamS21FixedRoundsPairsFourRoundsWithoutRematches() {
        SwissStageConfig cfg = new SwissStageConfig();
        cfg.setMode(SwissMode.FIXED_ROUNDS);
        cfg.setTotalRounds(4);
        cfg.setWinsToAdvance(3);
        cfg.setLossesToEliminate(3);
        cfg.setBestOf(9);
        cfg.setAdvanceWbCount(4);
        cfg.setAdvanceLbCount(4);
        cfg.setPool1UntilRound(2);

        List<SwissEntry> entries = new ArrayList<>();
        for (int i = 1; i <= 14; i++) {
            SwissEntry e = new SwissEntry();
            e.setEntrantId((long) i);
            e.setInitialSeed(i);
            entries.add(e);
        }
        List<BracketMatch> history = new ArrayList<>();
        Set<String> pairsSeen = new HashSet<>();
        long nextId = 1;
        for (int r = 1; r <= 4; r++) {
            List<SwissStandingsCalculator.SwissStandingRow> standings = SwissStandingsCalculator.compute(cfg, entries, history);
            List<SwissPlanner.PlannedSwissMatch> planned = SwissPlanner.pairRound(cfg, r, standings, history);
            assertThat(planned).hasSize(7);
            for (SwissPlanner.PlannedSwissMatch pm : planned) {
                String pairKey = Math.min(pm.entrant1Id(), pm.entrant2Id()) + "-" + Math.max(pm.entrant1Id(), pm.entrant2Id());
                assertThat(pairsSeen.add(pairKey)).as("No rematch in S21 round " + r + " for " + pairKey).isTrue();
                assertThat(pm.stageType()).isEqualTo(r <= 2 ? StageType.SWISS_1 : StageType.SWISS_2);
                BracketMatch m = new BracketMatch();
                m.setId(nextId++);
                m.setSection(BracketSection.SWISS);
                m.setRoundNumber(r);
                m.setBestOf(9);
                m.setEntrant1Id(pm.entrant1Id());
                m.setEntrant2Id(pm.entrant2Id());
                m.setSlot1Bye(false);
                m.setSlot2Bye(false);
                boolean aWins = (pm.entrant1Id() + r) % 2 == 0;
                m.setEntrant1Score(aWins ? 5 : 2);
                m.setEntrant2Score(aWins ? 2 : 5);
                m.setWinnerEntrantId(aWins ? pm.entrant1Id() : pm.entrant2Id());
                m.setStatus(MatchStatus.COMPLETED);
                history.add(m);
            }
        }
        assertThat(history).hasSize(28);
    }

    @ParameterizedTest
    @EnumSource(SwissMode.class)
    @Timeout(5)
    void fiftyEntrantsWithTwoOddWinGroupsRelaxTheWinGapWithoutRematches(SwissMode mode) {
        SwissStageConfig cfg = fixedConfig();
        cfg.setMode(mode);
        List<SwissEntry> entries = swissEntrants(50);
        List<BracketMatch> history = new ArrayList<>();
        for (int i = 1; i <= 25; i++) {
            BracketMatch match = groupMatch(i, null, i, 51 - i, 5, 0);
            match.setSection(BracketSection.SWISS);
            match.setRoundNumber(1);
            history.add(match);
        }
        var standings = SwissStandingsCalculator.compute(cfg, entries, history);
        assertThat(standings.stream().filter(row -> row.wins() == 1)).hasSize(25);
        var round = SwissPlanner.pairRound(cfg, 2, standings, history);
        assertThat(round).hasSize(25);
        Set<Long> paired = new HashSet<>();
        for (var match : round) {
            assertThat(match.entrant1Id() + match.entrant2Id()).isNotEqualTo(51L);
            paired.add(match.entrant1Id());
            paired.add(match.entrant2Id());
        }
        assertThat(paired).hasSize(50);
        long crossRecord = round.stream()
                .filter(match -> (match.entrant1Id() <= 25) != (match.entrant2Id() <= 25))
                .count();
        assertThat(crossRecord).as("cross-record matches").isEqualTo(1);
        assertThat(round.size() - crossRecord).as("same-record matches").isEqualTo(24);
    }

    @Test
    void noRematchFeasibilityAgreesWithExhaustivePairingOnSmallGraphs() {
        Random rng = new Random(20261227);
        SwissStageConfig cfg = fixedConfig();
        var standings = SwissStandingsCalculator.compute(cfg, swissEntrants(8), List.of());
        for (int trial = 0; trial < 300; trial++) {
            boolean[][] allowed = new boolean[8][8];
            List<BracketMatch> history = new ArrayList<>();
            for (int a = 0; a < 8; a++) {
                for (int b = a + 1; b < 8; b++) {
                    allowed[a][b] = allowed[b][a] = rng.nextBoolean();
                    if (!allowed[a][b]) {
                        history.add(groupMatch(history.size() + 1, null, a + 1, b + 1, 5, 0));
                    }
                }
            }
            var round = SwissPlanner.pairRound(cfg, 2, standings, history);
            assertThat(round).hasSize(4);
            boolean noRematch = round.stream().allMatch(m ->
                    allowed[m.entrant1Id().intValue() - 1][m.entrant2Id().intValue() - 1]);
            assertThat(noRematch).as("graph %s", trial).isEqualTo(canPair(allowed, 0xff));
        }
    }

    @Test
    @Timeout(10)
    void largestFieldKeepsAllEvenGroupsTogetherAndCoversAllEntrants() {
        var cfg = fixedConfig();
        var entries = swissEntrants(256);
        List<BracketMatch> history = new ArrayList<>();
        for (int i = 1; i <= 128; i++) history.add(groupMatch(i, null, i, 257 - i, 5, 0));
        var standings = SwissStandingsCalculator.compute(cfg, entries, history);
        var games = SwissPlanner.pairRound(cfg, 2, standings, history);
        Set<Long> ids = new HashSet<>();
        for (var game : games) {
            assertThat(game.rematch()).isFalse();
            assertThat(game.entrant1Id() <= 128).isEqualTo(game.entrant2Id() <= 128);
            assertThat(game.entrant1Id() + game.entrant2Id()).isEqualTo(game.entrant1Id() <= 128 ? 129L : 385L);
            ids.add(game.entrant1Id());
            ids.add(game.entrant2Id());
        }
        assertThat(ids).hasSize(256);
    }

    private record Cost(int repeats, int wideGaps, int crosses, int totalGap) {
        static final Comparator<Cost> ORDER = Comparator.comparingInt(Cost::repeats)
                .thenComparingInt(Cost::wideGaps).thenComparingInt(Cost::crosses).thenComparingInt(Cost::totalGap);

        Cost add(SwissStandingsCalculator.SwissStandingRow a, SwissStandingsCalculator.SwissStandingRow b,
                 boolean played) {
            int gap = Math.abs(a.wins() - b.wins());
            return new Cost(repeats + (played ? 1 : 0), wideGaps + (gap > 1 ? 1 : 0),
                    crosses + (a.record().equals(b.record()) ? 0 : 1), totalGap + gap);
        }
    }

    @Test
    void weightedObjectiveMatchesExhaustiveEnumeration() {
        var cfg = fixedConfig();
        var entrants = swissEntrants(8);
        Random random = new Random(20261228);
        for (int trial = 0; trial < 150; trial++) {
            boolean[][] played = new boolean[8][8];
            List<BracketMatch> history = new ArrayList<>();
            for (int i = 0; i < 8; i++) {
                for (int j = i + 1; j < 8; j++) {
                    if (random.nextInt(4) > trial % 4) continue;
                    played[i][j] = played[j][i] = true;
                    history.add(groupMatch(history.size() + 1, null, i + 1, j + 1, random.nextBoolean() ? 5 : 1, 3));
                }
            }
            var rows = SwissStandingsCalculator.compute(cfg, entrants, history).stream()
                    .sorted(Comparator.comparingLong(SwissStandingsCalculator.SwissStandingRow::entrantId)).toList();
            var round = SwissPlanner.pairRound(cfg, 3, rows, history);
            Cost actual = new Cost(0, 0, 0, 0);
            for (var game : round) {
                int i = game.entrant1Id().intValue() - 1;
                int j = game.entrant2Id().intValue() - 1;
                actual = actual.add(rows.get(i), rows.get(j), played[i][j]);
            }
            assertThat(actual).as("trial %s", trial).isEqualTo(bestCost(rows, played, 0xff));
        }
    }

    private static Cost bestCost(List<SwissStandingsCalculator.SwissStandingRow> rows, boolean[][] played, int mask) {
        if (mask == 0) return new Cost(0, 0, 0, 0);
        int first = Integer.numberOfTrailingZeros(mask);
        Cost best = null;
        for (int j = first + 1; j < rows.size(); j++) {
            if ((mask & (1 << j)) == 0) continue;
            Cost rest = bestCost(rows, played, mask ^ (1 << first) ^ (1 << j));
            Cost candidate = rest.add(rows.get(first), rows.get(j), played[first][j]);
            if (best == null || Cost.ORDER.compare(candidate, best) < 0) best = candidate;
        }
        return best;
    }

    private static boolean canPair(boolean[][] allowed, int remaining) {
        if (remaining == 0) return true;
        int first = Integer.numberOfTrailingZeros(remaining);
        for (int j = first + 1; j < allowed.length; j++) {
            if ((remaining & (1 << j)) != 0 && allowed[first][j]
                    && canPair(allowed, remaining ^ (1 << first) ^ (1 << j))) {
                return true;
            }
        }
        return false;
    }

    private static SwissStageConfig fixedConfig() {
        SwissStageConfig cfg = new SwissStageConfig();
        cfg.setMode(SwissMode.FIXED_ROUNDS);
        cfg.setPool1UntilRound(2);
        cfg.setTotalRounds(4);
        cfg.setAdvanceWbCount(4);
        cfg.setAdvanceLbCount(4);
        cfg.setWinsToAdvance(3);
        cfg.setLossesToEliminate(3);
        return cfg;
    }

    private static List<SwissEntry> swissEntrants(int count) {
        List<SwissEntry> entries = new ArrayList<>();
        for (int i = 1; i <= count; i++) {
            SwissEntry entry = new SwissEntry();
            entry.setEntrantId((long) i);
            entry.setInitialSeed(i);
            entries.add(entry);
        }
        return entries;
    }

    private static GroupEntry gEntry(String code, int slot, long entrantId) {
        GroupEntry e = new GroupEntry();
        e.setGroupCode(code);
        e.setSlotNumber(slot);
        e.setEntrantId(entrantId);
        return e;
    }

    private static BracketMatch groupMatch(long id, String groupCode, long e1, long e2, int s1, int s2) {
        BracketMatch m = new BracketMatch();
        m.setId(id);
        m.setSection(BracketSection.GROUP);
        m.setGroupCode(groupCode);
        m.setBestOf(9);
        m.setEntrant1Id(e1);
        m.setEntrant2Id(e2);
        m.setEntrant1Score(s1);
        m.setEntrant2Score(s2);
        m.setWinnerEntrantId(s1 > s2 ? e1 : e2);
        m.setStatus(MatchStatus.COMPLETED);
        return m;
    }

    private static MatchGame activeGame(long matchId, long beatmapId, long s1, long s2) {
        MatchGame g = new MatchGame();
        g.setMatchId(matchId);
        g.setBeatmapId(beatmapId);
        g.setEntrant1Score(s1);
        g.setEntrant2Score(s2);
        g.setStatus(GameStatus.ACTIVE);
        return g;
    }

    @Test
    void bucketPairingReconsidersEarlyPairsBeforeAllowingAnyRepeat() {
        var cfg = fixedConfig();
        cfg.setMode(SwissMode.WIN_LOSS_BUCKET);
        List<BracketMatch> history = new ArrayList<>();
        Set<Long> byes = new HashSet<>();
        for (int round = 1; round <= 3; round++) {
            var standings = SwissStandingsCalculator.compute(cfg, swissEntrants(5), history);
            var planned = SwissPlanner.pairRound(cfg, round, standings, history);
            Set<Long> seen = new HashSet<>();
            for (var p : planned) {
                assertThat(seen.add(p.entrant1Id())).isTrue();
                BracketMatch game = new BracketMatch();
                game.setRoundNumber(round);
                game.setStatus(MatchStatus.COMPLETED);
                game.setEntrant1Id(p.entrant1Id());
                game.setEntrant2Id(p.entrant2Id());
                game.setWinnerEntrantId(p.entrant1Id());
                game.setEntrant1Score(1);
                game.setEntrant2Score(0);
                game.setSlot2Bye(p.slot2Bye());
                if (p.slot2Bye()) {
                    assertThat(byes.add(p.entrant1Id())).isTrue();
                } else {
                    assertThat(seen.add(p.entrant2Id())).isTrue();
                    assertThat(p.rematch()).isFalse();
                    assertThat(history).noneMatch(m -> !Boolean.TRUE.equals(m.getSlot2Bye())
                            && Set.of(m.getEntrant1Id(), m.getEntrant2Id()).equals(Set.of(p.entrant1Id(), p.entrant2Id())));
                }
                history.add(game);
            }
            assertThat(seen).hasSize(5);
        }
        var two = SwissStandingsCalculator.compute(cfg, swissEntrants(2), List.of());
        assertThat(SwissPlanner.pairRound(cfg, 2, two, List.of(groupMatch(1, "A", 1, 2, 5, 1))))
                .singleElement().matches(SwissPlanner.PlannedSwissMatch::rematch);
    }
}
