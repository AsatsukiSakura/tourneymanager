package com.tourneymanager.draft;

import java.util.ArrayList;
import java.util.List;

/**
 * Pure, side-effect-free snake draft schedule calculator.
 *
 * <p>Odd rounds run forward (1..K), even rounds run in reverse (K..1).
 * Each captain picks (rosterSize - 1) teammates because captains occupy slot 1 of their team.
 */
public final class SnakeDraftPlan {
    private SnakeDraftPlan() {
    }

    public record PickSlot(int pickNumber, int roundNumber, int pickInRound, int draftOrder, boolean reversedRound) {
    }

    public static int totalPicks(int captainCount, int rosterSize) {
        if (captainCount < 2) {
            throw new IllegalArgumentException("captainCount must be >= 2");
        }
        if (rosterSize < 2) {
            throw new IllegalArgumentException("rosterSize must be >= 2");
        }
        return captainCount * (rosterSize - 1);
    }

    public static PickSlot slotAt(int captainCount, int rosterSize, int pickNumber) {
        int total = totalPicks(captainCount, rosterSize);
        if (pickNumber < 1 || pickNumber > total) {
            throw new IllegalArgumentException("pickNumber out of range: " + pickNumber + " (1.." + total + ")");
        }
        int roundNumber = (pickNumber - 1) / captainCount + 1;
        int pickInRound = (pickNumber - 1) % captainCount + 1;
        boolean reversed = (roundNumber % 2 == 0);
        int draftOrder = reversed ? (captainCount - pickInRound + 1) : pickInRound;
        return new PickSlot(pickNumber, roundNumber, pickInRound, draftOrder, reversed);
    }

    public static List<PickSlot> schedule(int captainCount, int rosterSize) {
        int total = totalPicks(captainCount, rosterSize);
        List<PickSlot> slots = new ArrayList<>(total);
        for (int p = 1; p <= total; p++) {
            slots.add(slotAt(captainCount, rosterSize, p));
        }
        return slots;
    }
}
