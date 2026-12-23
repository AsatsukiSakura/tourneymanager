package com.tourneymanager;

import com.tourneymanager.bracket.BracketPlan;
import com.tourneymanager.bracket.BracketPlan.PlannedMatch;
import com.tourneymanager.bracket.BracketSection;
import com.tourneymanager.mappool.StageType;
import com.tourneymanager.tournament.BracketType;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.LongStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Pure unit tests for the bracket planner (no Spring, no database). */
class BracketPlanTest {

    private static List<Long> entrants(int n) {
        return LongStream.rangeClosed(1, n).boxed().toList();
    }

    private static Map<String, PlannedMatch> byKey(BracketPlan.Plan plan) {
        return plan.matches().stream().collect(Collectors.toMap(PlannedMatch::key, Function.identity()));
    }

    @Test
    void seedOrderFoldsHighAgainstLow() {
        assertThat(BracketPlan.seedOrder(2)).containsExactly(1, 2);
        assertThat(BracketPlan.seedOrder(4)).containsExactly(1, 4, 2, 3);
        assertThat(BracketPlan.seedOrder(8)).containsExactly(1, 8, 4, 5, 2, 7, 3, 6);
        assertThat(BracketPlan.seedOrder(16)).hasSize(16).startsWith(1, 16, 8, 9);
    }

    @Test
    void singleEliminationEightHasSevenMatchesAndStageNames() {
        BracketPlan.Plan plan = BracketPlan.build(BracketType.SINGLE_ELIMINATION, entrants(8));
        assertThat(plan.bracketSize()).isEqualTo(8);
        assertThat(plan.matches()).hasSize(7);
        Map<String, PlannedMatch> m = byKey(plan);
        assertThat(m.get("W-1-1").entrant1Id()).isEqualTo(1L);
        assertThat(m.get("W-1-1").entrant2Id()).isEqualTo(8L);
        assertThat(m.get("W-1-1").stageType()).isEqualTo(StageType.QF);
        assertThat(m.get("W-2-1").stageType()).isEqualTo(StageType.SF);
        assertThat(m.get("W-3-1").stageType()).isEqualTo(StageType.FINALS);
        assertThat(m.get("W-1-1").nextKey()).isEqualTo("W-2-1");
        assertThat(m.get("W-1-1").nextSlot()).isEqualTo(1);
        assertThat(m.get("W-1-2").nextSlot()).isEqualTo(2);
        assertThat(plan.matches()).noneMatch(PlannedMatch::autoCompleted);
    }

    @Test
    void singleEliminationWithByesAutoAdvancesTopSeeds() {
        BracketPlan.Plan plan = BracketPlan.build(BracketType.SINGLE_ELIMINATION, entrants(5));
        assertThat(plan.bracketSize()).isEqualTo(8);
        Map<String, PlannedMatch> m = byKey(plan);
        // Seeds 1, 2, 3 receive byes (opponents 8, 7, 6 do not exist).
        assertThat(m.get("W-1-1").slot2Bye()).isTrue();
        assertThat(m.get("W-1-1").autoCompleted()).isTrue();
        assertThat(m.get("W-1-1").winnerEntrantId()).isEqualTo(1L);
        // Seed 4 vs 5 is a real match.
        assertThat(m.get("W-1-2").autoCompleted()).isFalse();
        assertThat(m.get("W-1-2").entrant1Id()).isEqualTo(4L);
        assertThat(m.get("W-1-2").entrant2Id()).isEqualTo(5L);
        // Bye winners are placed into round two; 2 and 3 meet directly.
        assertThat(m.get("W-2-1").entrant1Id()).isEqualTo(1L);
        assertThat(m.get("W-2-1").entrant2Id()).isNull();
        assertThat(m.get("W-2-2").entrant1Id()).isEqualTo(2L);
        assertThat(m.get("W-2-2").entrant2Id()).isEqualTo(3L);
        assertThat(m.get("W-2-2").autoCompleted()).isFalse();
    }

    @Test
    void doubleEliminationEightWiresLosersAndGrandFinal() {
        BracketPlan.Plan plan = BracketPlan.build(BracketType.DOUBLE_ELIMINATION, entrants(8));
        Map<String, PlannedMatch> m = byKey(plan);
        long winners = plan.matches().stream().filter(x -> x.section() == BracketSection.WINNERS).count();
        long losers = plan.matches().stream().filter(x -> x.section() == BracketSection.LOSERS).count();
        long grand = plan.matches().stream().filter(x -> x.section() == BracketSection.GRAND_FINAL).count();
        assertThat(winners).isEqualTo(7);
        assertThat(losers).isEqualTo(6);
        assertThat(grand).isEqualTo(1);
        // WB round-1 losers pair up in LB round 1.
        assertThat(m.get("W-1-1").loserNextKey()).isEqualTo("L-1-1");
        assertThat(m.get("W-1-1").loserNextSlot()).isEqualTo(1);
        assertThat(m.get("W-1-2").loserNextKey()).isEqualTo("L-1-1");
        assertThat(m.get("W-1-2").loserNextSlot()).isEqualTo(2);
        // WB round-2 losers drop into LB round 2, slot 2.
        assertThat(m.get("W-2-1").loserNextKey()).isEqualTo("L-2-1");
        assertThat(m.get("W-2-1").loserNextSlot()).isEqualTo(2);
        // WB final loser drops into the LB final.
        assertThat(m.get("W-3-1").loserNextKey()).isEqualTo("L-4-1");
        // Champions of each side meet in the grand final.
        assertThat(m.get("W-3-1").nextKey()).isEqualTo("GF-1-1");
        assertThat(m.get("W-3-1").nextSlot()).isEqualTo(1);
        assertThat(m.get("L-4-1").nextKey()).isEqualTo("GF-1-1");
        assertThat(m.get("L-4-1").nextSlot()).isEqualTo(2);
        assertThat(m.get("L-1-1").nextKey()).isEqualTo("L-2-1");
        assertThat(m.get("L-2-1").nextKey()).isEqualTo("L-3-1");
    }

    @Test
    void doubleEliminationThreeEntrantsPropagatesByesIntoLosersBracket() {
        BracketPlan.Plan plan = BracketPlan.build(BracketType.DOUBLE_ELIMINATION, entrants(3));
        Map<String, PlannedMatch> m = byKey(plan);
        assertThat(plan.bracketSize()).isEqualTo(4);
        // Seed 1 has a bye in WB round 1; its "loser" is a bye in LB round 1.
        assertThat(m.get("W-1-1").autoCompleted()).isTrue();
        assertThat(m.get("L-1-1").slot1Bye()).isTrue();
        assertThat(m.get("L-1-1").autoCompleted()).isFalse(); // waits for the 2v3 loser
    }

    @Test
    void doubleEliminationTwoEntrantsIsPaddedToFour() {
        BracketPlan.Plan plan = BracketPlan.build(BracketType.DOUBLE_ELIMINATION, entrants(2));
        assertThat(plan.bracketSize()).isEqualTo(4);
        Map<String, PlannedMatch> m = byKey(plan);
        assertThat(m.get("W-2-1").entrant1Id()).isEqualTo(1L);
        assertThat(m.get("W-2-1").entrant2Id()).isEqualTo(2L);
        // Both LB round-1 slots are byes, so the empty LB match auto-completes with no winner.
        assertThat(m.get("L-1-1").autoCompleted()).isTrue();
        assertThat(m.get("L-1-1").winnerEntrantId()).isNull();
    }

    @Test
    void rejectsTooFewEntrants() {
        assertThatThrownBy(() -> BracketPlan.build(BracketType.SINGLE_ELIMINATION, entrants(1)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> BracketPlan.build(BracketType.SINGLE_ELIMINATION, List.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsMoreThan256Entrants() {
        assertThatThrownBy(() -> BracketPlan.build(BracketType.SINGLE_ELIMINATION, entrants(257)))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
