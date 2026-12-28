package com.tourneymanager;

import com.tourneymanager.battleroyale.*;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;

class BattleRoyaleEngineTest {

    @Test
    void shrinkFlowTablesMatchMp5SpecAndSumToNPlusFive() {
        for (BrFlowPreset preset : BrFlowPreset.values()) {
            for (int n = 2; n <= 15; n++) {
                List<BrShrinkFlowTable.RoundPlan> plan = BrShrinkFlowTable.plan(preset, n);
                assertThat(plan).isNotEmpty();
                int totalGames = plan.stream().mapToInt(BrShrinkFlowTable.RoundPlan::gamesCount).sum();
                assertThat(totalGames).as(preset + " N=" + n).isEqualTo(n + 5);
                assertThat(plan.get(plan.size() - 1).finalRound()).isTrue();
                assertThat(plan.get(plan.size() - 1).toCount()).isEqualTo(0);
            }
        }
        // Spot check MP5 2026 Summer N=10 & N=15 vs CLASSIC_2025
        List<BrShrinkFlowTable.RoundPlan> c10 = BrShrinkFlowTable.plan(BrFlowPreset.CLASSIC_2025, 10);
        assertThat(c10.get(0).gamesCount()).isEqualTo(4);
        assertThat(c10.get(4).fromCount()).isEqualTo(2);

        List<BrShrinkFlowTable.RoundPlan> s10 = BrShrinkFlowTable.plan(BrFlowPreset.SUMMER_2026, 10);
        assertThat(s10.get(0).gamesCount()).isEqualTo(3);
        assertThat(s10.get(4).fromCount()).isEqualTo(3);
        assertThat(s10.get(4).gamesCount()).isEqualTo(3);
    }

    @Test
    void scoringFormulasTieAveragingAndMultiplicativeModBoosts() {
        BrConfig cfg2026 = new BrConfig();
        cfg2026.setScoringFormula(BrScoringFormula.MP5_2026);
        cfg2026.setBonusMultiplier(new BigDecimal("1.50"));
        cfg2026.setEzMultiplier(new BigDecimal("1.50"));

        BrRoomMap map = new BrRoomMap();
        map.setFixedMod("DT");
        map.setBonusMod("EZHD");
        map.setForcedMod("");

        // Player 1: raw 400_000 w/ NFDTEZHD -> matches bonus (x1.5) AND EZ (x1.5) => 400_000 * 2.25 = 900_000!
        // Player 2: raw 900_000 w/ NFDT -> no boost => 900_000 (ties Player 1!)
        // Player 3: raw 500_000 w/ NFDT -> 500_000
        // Player 4: raw 300_000 w/ NFDTEZ -> EZ only (x1.5, does NOT match bonus EZHD) => 450_000
        // Player 5: raw 100_000 w/ NF -> 100_000
        List<BrScoringEngine.RawScoreInput> inputs = List.of(
                new BrScoringEngine.RawScoreInput(1L, 400_000L, "NFDTEZHD", false, ""),
                new BrScoringEngine.RawScoreInput(2L, 900_000L, "NFDT", false, ""),
                new BrScoringEngine.RawScoreInput(3L, 500_000L, "NFDT", false, ""),
                new BrScoringEngine.RawScoreInput(4L, 300_000L, "NFDTEZ", false, ""),
                new BrScoringEngine.RawScoreInput(5L, 100_000L, "NF", false, "")
        );

        List<BrScoringEngine.ScoredEntry> scored = BrScoringEngine.scoreGame(cfg2026, map, 5, inputs);
        Map<Long, BrScoringEngine.ScoredEntry> byId = new HashMap<>();
        scored.forEach(s -> byId.put(s.entrantId(), s));

        assertThat(byId.get(1L).bonusApplied()).isTrue();
        assertThat(byId.get(1L).ezApplied()).isTrue();
        assertThat(byId.get(1L).adjustedScore()).isEqualTo(900_000L);
        assertThat(byId.get(2L).bonusApplied()).isFalse();
        assertThat(byId.get(2L).ezApplied()).isFalse();
        assertThat(byId.get(4L).bonusApplied()).isFalse();
        assertThat(byId.get(4L).ezApplied()).isTrue();
        assertThat(byId.get(4L).adjustedScore()).isEqualTo(450_000L);

        // MP5_2026 (n=5): ranks 1..5 -> 100, 75, 50, 25, 0. Tie at 1st/2nd -> avg(100, 75) = 87.5!
        assertThat(byId.get(1L).pointsAwarded()).isEqualByComparingTo("87.5");
        assertThat(byId.get(2L).pointsAwarded()).isEqualByComparingTo("87.5");
        assertThat(byId.get(3L).pointsAwarded()).isEqualByComparingTo("50");
        assertThat(byId.get(4L).pointsAwarded()).isEqualByComparingTo("25");
        assertThat(byId.get(5L).pointsAwarded()).isEqualByComparingTo("0");

        // Switch to MP5_2025: (n-r+1)/n * 100 -> 100, 80, 60, 40, 20. Tie at 1st/2nd -> 90!
        BrConfig cfg2025 = new BrConfig();
        cfg2025.setScoringFormula(BrScoringFormula.MP5_2025);
        List<BrScoringEngine.ScoredEntry> scored25 = BrScoringEngine.scoreGame(cfg2025, map, 5, inputs);
        assertThat(scored25.get(0).pointsAwarded()).isEqualByComparingTo("90");
        assertThat(scored25.get(1).pointsAwarded()).isEqualByComparingTo("90");
        assertThat(scored25.get(4).pointsAwarded()).isEqualByComparingTo("20");
    }

    @Test
    void drawerHoldsFinaleMapForVeryLastGameAndGuaranteesFixedMapPerRound() {
        BrConfig cfg = new BrConfig();
        cfg.setEnsureFixedMapPerRound(true);
        cfg.setFinaleFixedMapLast(true);

        BrRoomMap fixed1 = makeMap(1L, BrMapSource.HOST_FIXED, false);
        BrRoomMap finale = makeMap(2L, BrMapSource.HOST_FIXED, true);
        BrRoomMap self1 = makeMap(3L, BrMapSource.SELF_PICK, false);
        BrRoomMap self2 = makeMap(4L, BrMapSource.SELF_PICK, false);
        List<BrRoomMap> all = List.of(fixed1, finale, self1, self2);

        // Round 1 (not final), game 1 already used self1; game 2 is last game of round -> must draw fixed1, NEVER finale!
        BrShrinkFlowTable.RoundPlan r1 = new BrShrinkFlowTable.RoundPlan(1, 3, 2, 1, 2, 2, false);
        self1.setPlayedGameIndex(1);
        BrRoomGame g1 = new BrRoomGame();
        g1.setMapId(self1.getId());
        g1.setStatus(BrGameStatus.COMPLETED);

        BrRoomMap drawnR1G2 = BrMapDrawer.drawNext(cfg, r1, 2, all, List.of(g1), new Random(42));
        assertThat(drawnR1G2).isNotNull();
        assertThat(drawnR1G2.getId()).isEqualTo(fixed1.getId());

        // Final round's very last game -> MUST draw finale!
        fixed1.setPlayedGameIndex(2);
        BrShrinkFlowTable.RoundPlan rFinal = new BrShrinkFlowTable.RoundPlan(2, 2, 0, 0, 2, 4, true);
        BrRoomMap drawnLast = BrMapDrawer.drawNext(cfg, rFinal, 2, all, List.of(), new Random(42));
        assertThat(drawnLast).isNotNull();
        assertThat(drawnLast.getId()).isEqualTo(finale.getId());
    }

    private static BrRoomMap makeMap(long id, BrMapSource src, boolean finale) {
        BrRoomMap m = new BrRoomMap();
        m.setId(id);
        m.setSource(src);
        m.setIsFinale(finale);
        m.setApproved(true);
        return m;
    }

    @Test
    void everyPresetReservesFixedMapsUntilTheFinale() {
        BrConfig cfg = new BrConfig();
        for (BrFlowPreset preset : BrFlowPreset.values()) {
            for (int n = 2; n <= 15; n++) {
                var plans = BrShrinkFlowTable.plan(preset, n);
                for (int seed = 0; seed < 32; seed++) {
                    Random random = new Random(seed);
                    List<BrRoomMap> maps = new ArrayList<>();
                    for (int i = 1; i <= n + 5; i++) {
                        maps.add(makeMap(i, i <= plans.size() ? BrMapSource.HOST_FIXED : BrMapSource.SELF_PICK, i == 1));
                    }
                    Set<Long> seen = new HashSet<>();
                    for (var plan : plans) {
                        List<BrRoomGame> games = new ArrayList<>();
                        boolean fixed = false;
                        for (int i = 1; i <= plan.gamesCount(); i++) {
                            var choices = BrMapDrawer.candidates(cfg, plan, i, plans.size() - plan.roundNumber(), maps, games);
                            BrRoomMap map = choices.get(random.nextInt(choices.size()));
                            assertThat(seen.add(map.getId())).isTrue();
                            assertThat(map.getIsFinale()).isEqualTo(plan.finalRound() && i == plan.gamesCount());
                            fixed |= map.getSource() == BrMapSource.HOST_FIXED;
                            map.setPlayedGameIndex(seen.size());
                            BrRoomGame game = new BrRoomGame();
                            game.setMapId(map.getId());
                            game.setStatus(BrGameStatus.COMPLETED);
                            games.add(game);
                        }
                        assertThat(fixed).isTrue();
                    }
                }
            }
        }
    }
}
