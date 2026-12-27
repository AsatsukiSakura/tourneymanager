package com.tourneymanager;

import com.tourneymanager.bracket.BracketMatch;
import com.tourneymanager.bracket.BracketSection;
import com.tourneymanager.bracket.GameStatus;
import com.tourneymanager.bracket.MatchGame;
import com.tourneymanager.bracket.MatchStatus;
import com.tourneymanager.mappool.StageType;
import com.tourneymanager.prelim.*;
import org.junit.jupiter.api.Test;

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
}
