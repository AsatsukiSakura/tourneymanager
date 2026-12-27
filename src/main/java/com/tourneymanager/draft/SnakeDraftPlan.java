package com.tourneymanager.draft;

import com.tourneymanager.tournament.DraftMode;

import java.util.ArrayList;
import java.util.List;

/**
 * Pure, side-effect-free snake draft schedule calculator.
 *
 * <p>Odd rounds run forward (1..K), even rounds run in reverse (K..1).
 * In {@link DraftMode#CAPTAIN}, each playing captain picks (rosterSize - 1) teammates.
 * In {@link DraftMode#COACH}, each non-playing coach picks all rosterSize players.
 */
public final class SnakeDraftPlan {
    private SnakeDraftPlan() {
    }

    public record PickSlot(int pickNumber, int roundNumber, int pickInRound, int draftOrder, boolean reversedRound) {
    }

    public static int picksPerTeam(int rosterSize, DraftMode mode) {
        if (rosterSize < 2) {
            throw new IllegalArgumentException("rosterSize must be >= 2");
        }
        return mode == DraftMode.COACH ? rosterSize : (rosterSize - 1);
    }

    public static int totalPicks(int captainCount, int rosterSize) {
        return totalPicks(captainCount, rosterSize, DraftMode.CAPTAIN);
    }

    public static int totalPicks(int teamCount, int rosterSize, DraftMode mode) {
        if (teamCount < 2) {
            throw new IllegalArgumentException("captainCount must be >= 2");
        }
        return teamCount * picksPerTeam(rosterSize, mode);
    }

    public static PickSlot slotAt(int captainCount, int rosterSize, int pickNumber) {
        return slotAt(captainCount, rosterSize, DraftMode.CAPTAIN, pickNumber);
    }

    public static PickSlot slotAt(int teamCount, int rosterSize, DraftMode mode, int pickNumber) {
        int total = totalPicks(teamCount, rosterSize, mode);
        if (pickNumber < 1 || pickNumber > total) {
            throw new IllegalArgumentException("pickNumber out of range: " + pickNumber + " (1.." + total + ")");
        }
        int roundNumber = (pickNumber - 1) / teamCount + 1;
        int pickInRound = (pickNumber - 1) % teamCount + 1;
        boolean reversed = (roundNumber % 2 == 0);
        int draftOrder = reversed ? (teamCount - pickInRound + 1) : pickInRound;
        return new PickSlot(pickNumber, roundNumber, pickInRound, draftOrder, reversed);
    }

    public static List<PickSlot> schedule(int captainCount, int rosterSize) {
        return schedule(captainCount, rosterSize, DraftMode.CAPTAIN);
    }

    public static List<PickSlot> schedule(int teamCount, int rosterSize, DraftMode mode) {
        int total = totalPicks(teamCount, rosterSize, mode);
        List<PickSlot> slots = new ArrayList<>(total);
        for (int p = 1; p <= total; p++) {
            slots.add(slotAt(teamCount, rosterSize, mode, p));
        }
        return slots;
    }
}
