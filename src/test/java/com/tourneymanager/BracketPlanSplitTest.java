package com.tourneymanager;

import com.tourneymanager.bracket.BracketPlan;
import com.tourneymanager.bracket.BracketSection;
import com.tourneymanager.mappool.StageType;
import com.tourneymanager.tournament.BracketType;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BracketPlanSplitTest {

    @Test
    void eightEntrantSplitDoubleElimMatchesMp5Structure() {
        BracketPlan.Plan plan = BracketPlan.buildSplitDoubleElim(
                List.of(1L, 2L, 3L, 4L),
                List.of(5L, 6L, 7L, 8L)
        );
        assertThat(plan.type()).isEqualTo(BracketType.SPLIT_DOUBLE_ELIMINATION);
        assertThat(plan.matches()).hasSize(10);

        Map<String, BracketPlan.PlannedMatch> byKey = plan.matches().stream()
                .collect(Collectors.toMap(BracketPlan.PlannedMatch::key, m -> m));

        // Winners Bracket: 2 SF -> 1 Finals
        assertThat(byKey.get("W-1-1").entrant1Id()).isEqualTo(1L);
        assertThat(byKey.get("W-1-1").entrant2Id()).isEqualTo(4L);
        assertThat(byKey.get("W-1-1").stageType()).isEqualTo(StageType.SF);
        assertThat(byKey.get("W-1-2").entrant1Id()).isEqualTo(2L);
        assertThat(byKey.get("W-1-2").entrant2Id()).isEqualTo(3L);
        assertThat(byKey.get("W-2-1").stageType()).isEqualTo(StageType.FINALS);

        // Losers Bracket: L-1 seeded with LB qualifiers, cross-wired WB losers into L-2 slot 2
        assertThat(byKey.get("L-1-1").entrant1Id()).isEqualTo(5L);
        assertThat(byKey.get("L-1-1").entrant2Id()).isEqualTo(8L);
        assertThat(byKey.get("L-1-2").entrant1Id()).isEqualTo(6L);
        assertThat(byKey.get("L-1-2").entrant2Id()).isEqualTo(7L);
        assertThat(byKey.get("W-1-1").loserNextKey()).isEqualTo("L-2-2");
        assertThat(byKey.get("W-1-1").loserNextSlot()).isEqualTo(2);
        assertThat(byKey.get("W-1-2").loserNextKey()).isEqualTo("L-2-1");
        assertThat(byKey.get("W-1-2").loserNextSlot()).isEqualTo(2);
        assertThat(byKey.get("L-3-1").stageType()).isEqualTo(StageType.SF);
        assertThat(byKey.get("L-4-1").stageType()).isEqualTo(StageType.FINALS);
        assertThat(byKey.get("W-2-1").loserNextKey()).isEqualTo("L-4-1");

        // Grand Final
        BracketPlan.PlannedMatch gf = byKey.get("GF-1-1");
        assertThat(gf.section()).isEqualTo(BracketSection.GRAND_FINAL);
        assertThat(gf.stageType()).isEqualTo(StageType.GF);
        assertThat(byKey.get("W-2-1").nextKey()).isEqualTo("GF-1-1");
        assertThat(byKey.get("L-4-1").nextKey()).isEqualTo("GF-1-1");
    }

    @Test
    void sixteenEntrantSplitDoubleElimCreates22Matches() {
        BracketPlan.Plan plan = BracketPlan.buildSplitDoubleElim(
                List.of(1L, 2L, 3L, 4L, 5L, 6L, 7L, 8L),
                List.of(9L, 10L, 11L, 12L, 13L, 14L, 15L, 16L)
        );
        // WB: 4+2+1=7; LB: 4+4+2+2+1+1=14; GF: 1 -> 22
        assertThat(plan.matches()).hasSize(22);
    }

    @Test
    void rejectsLessThanTwoInEitherHalf() {
        assertThatThrownBy(() -> BracketPlan.buildSplitDoubleElim(List.of(1L), List.of(2L, 3L)))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
