package com.tourneymanager;

import com.tourneymanager.draft.SnakeDraftPlan;
import com.tourneymanager.tournament.DraftMode;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SnakeDraftPlanTest {

    @Test
    void twoCaptainsRosterThreeFollowsSnakeOrder() {
        List<SnakeDraftPlan.PickSlot> schedule = SnakeDraftPlan.schedule(2, 3);
        assertThat(schedule).hasSize(4);
        assertThat(schedule).extracting(SnakeDraftPlan.PickSlot::draftOrder).containsExactly(1, 2, 2, 1);
        assertThat(schedule).extracting(SnakeDraftPlan.PickSlot::roundNumber).containsExactly(1, 1, 2, 2);
        assertThat(schedule).extracting(SnakeDraftPlan.PickSlot::reversedRound).containsExactly(false, false, true, true);
    }

    @Test
    void twoCoachesRosterThreePicksFullSixAcrossThreeSnakeRounds() {
        assertThat(SnakeDraftPlan.picksPerTeam(3, DraftMode.COACH)).isEqualTo(3);
        assertThat(SnakeDraftPlan.totalPicks(2, 3, DraftMode.COACH)).isEqualTo(6);
        List<SnakeDraftPlan.PickSlot> schedule = SnakeDraftPlan.schedule(2, 3, DraftMode.COACH);
        assertThat(schedule).hasSize(6);
        assertThat(schedule).extracting(SnakeDraftPlan.PickSlot::draftOrder).containsExactly(1, 2, 2, 1, 1, 2);
        assertThat(schedule).extracting(SnakeDraftPlan.PickSlot::roundNumber).containsExactly(1, 1, 2, 2, 3, 3);
        assertThat(schedule).extracting(SnakeDraftPlan.PickSlot::reversedRound)
                .containsExactly(false, false, true, true, false, false);
    }

    @Test
    void threeCoachesRosterTwoProducesSixPicks() {
        assertThat(SnakeDraftPlan.totalPicks(3, 2, DraftMode.COACH)).isEqualTo(6);
        List<SnakeDraftPlan.PickSlot> schedule = SnakeDraftPlan.schedule(3, 2, DraftMode.COACH);
        assertThat(schedule).extracting(SnakeDraftPlan.PickSlot::draftOrder).containsExactly(1, 2, 3, 3, 2, 1);
    }

    @Test
    void threeCaptainsRosterFourAlternatesForwardAndReverse() {
        List<SnakeDraftPlan.PickSlot> schedule = SnakeDraftPlan.schedule(3, 4);
        assertThat(schedule).hasSize(9);
        assertThat(schedule).extracting(SnakeDraftPlan.PickSlot::draftOrder)
                .containsExactly(1, 2, 3, 3, 2, 1, 1, 2, 3);
        assertThat(schedule).extracting(SnakeDraftPlan.PickSlot::pickInRound)
                .containsExactly(1, 2, 3, 1, 2, 3, 1, 2, 3);
    }

    @Test
    void fourCaptainsRosterFiveMatchesSnakeFormula() {
        List<SnakeDraftPlan.PickSlot> schedule = SnakeDraftPlan.schedule(4, 5);
        assertThat(schedule).hasSize(16);
        assertThat(schedule).extracting(SnakeDraftPlan.PickSlot::draftOrder)
                .containsExactly(
                        1, 2, 3, 4,
                        4, 3, 2, 1,
                        1, 2, 3, 4,
                        4, 3, 2, 1
                );
    }

    @Test
    void rejectsInvalidDimensionsAndPickNumbers() {
        assertThatThrownBy(() -> SnakeDraftPlan.totalPicks(1, 3)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SnakeDraftPlan.totalPicks(2, 1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SnakeDraftPlan.slotAt(2, 3, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SnakeDraftPlan.slotAt(2, 3, 5)).isInstanceOf(IllegalArgumentException.class);
    }
}
