package com.tourneymanager.bracket;

import com.tourneymanager.mappool.StageType;
import com.tourneymanager.tournament.BracketType;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Pure single/double elimination bracket planner.
 *
 * <p>Deterministic seeding order is built with the standard folding algorithm, e.g. for 8 seeds:
 * [1,8,4,5,2,7,3,6]. Byes are represented explicitly and propagated until no auto-completable match remains.
 * Every downstream link is recorded for the persistence layer and for live result propagation.</p>
 */
public final class BracketPlan {
    private BracketPlan() {
    }

    public record PlannedMatch(String key, BracketSection section, int roundNumber, String roundName, int matchNumber,
                               StageType stageType, Long entrant1Id, Long entrant2Id, boolean slot1Bye, boolean slot2Bye,
                               boolean autoCompleted, Long winnerEntrantId, String nextKey, Integer nextSlot,
                               String loserNextKey, Integer loserNextSlot) {
    }

    public record Plan(BracketType type, int bracketSize, int rounds, List<PlannedMatch> matches) {
    }

    private enum SlotKind { PENDING, BYE, FILLED }

    private static final class Slot {
        SlotKind kind = SlotKind.PENDING;
        Long entrantId;

        static Slot filled(long id) {
            Slot s = new Slot();
            s.kind = SlotKind.FILLED;
            s.entrantId = id;
            return s;
        }

        static Slot bye() {
            Slot s = new Slot();
            s.kind = SlotKind.BYE;
            return s;
        }
    }

    private static final class Draft {
        final String key;
        final BracketSection section;
        final int roundNumber;
        final String roundName;
        final int matchNumber;
        final StageType stageType;
        Slot slot1 = new Slot();
        Slot slot2 = new Slot();
        String nextKey;
        Integer nextSlot;
        String loserNextKey;
        Integer loserNextSlot;
        boolean autoCompleted;
        Long winnerEntrantId;
        boolean bothBye;

        Draft(String key, BracketSection section, int roundNumber, String roundName, int matchNumber, StageType stageType) {
            this.key = key;
            this.section = section;
            this.roundNumber = roundNumber;
            this.roundName = roundName;
            this.matchNumber = matchNumber;
            this.stageType = stageType;
        }
    }

    public static Plan build(BracketType type, List<Long> entrantIdsBySeed) {
        if (entrantIdsBySeed == null || entrantIdsBySeed.size() < 2) {
            throw new IllegalArgumentException("At least two entrants are required to generate a bracket");
        }
        List<Long> entrants = entrantIdsBySeed.stream().filter(id -> id != null).toList();
        if (entrants.size() < 2) {
            throw new IllegalArgumentException("At least two entrants are required to generate a bracket");
        }
        if (type == BracketType.SPLIT_DOUBLE_ELIMINATION) {
            if (entrants.size() < 4) {
                throw new IllegalArgumentException("At least four entrants are required for split double elimination");
            }
            int wbCount = (entrants.size() + 1) / 2;
            return buildSplitDoubleElim(entrants.subList(0, wbCount), entrants.subList(wbCount, entrants.size()));
        }
        int size = nextPowerOfTwo(entrants.size());
        if (type == BracketType.DOUBLE_ELIMINATION) {
            size = Math.max(4, size);
        }
        if (size > 256) {
            throw new IllegalArgumentException("Bracket size cannot exceed 256");
        }
        int rounds = Integer.numberOfTrailingZeros(size);
        List<Integer> seedOrder = seedOrder(size);
        Map<String, Draft> drafts = new LinkedHashMap<>();
        List<StageType> wbTypes = wbStageTypes(rounds);

        // Winners bracket
        for (int r = 1; r <= rounds; r++) {
            int count = size >> r;
            for (int m = 1; m <= count; m++) {
                String key = wbKey(r, m);
                String name = type == BracketType.SINGLE_ELIMINATION
                        ? displayRoundName(wbTypes.get(r - 1))
                        : "Winners Round " + r;
                drafts.put(key, new Draft(key, BracketSection.WINNERS, r, name, m, wbTypes.get(r - 1)));
            }
        }
        // Fill winners round 1 from folded seed order
        int firstCount = size / 2;
        for (int m = 1; m <= firstCount; m++) {
            Draft d = drafts.get(wbKey(1, m));
            d.slot1 = seedSlot(seedOrder.get(2 * m - 2), entrants);
            d.slot2 = seedSlot(seedOrder.get(2 * m - 1), entrants);
        }
        // WB winner wiring
        for (int r = 1; r < rounds; r++) {
            int count = size >> r;
            for (int m = 1; m <= count; m++) {
                Draft d = drafts.get(wbKey(r, m));
                d.nextKey = wbKey(r + 1, (m - 1) / 2 + 1);
                d.nextSlot = (m % 2 == 1) ? 1 : 2;
            }
        }

        if (type == BracketType.SINGLE_ELIMINATION) {
            resolveAuto(drafts);
            return new Plan(type, size, rounds, toPlanned(drafts));
        }

        // Double elimination losers bracket
        int lbRounds = 2 * (rounds - 1);
        for (int j = 1; j <= rounds - 1; j++) {
            int count = size >> (j + 1);
            int r1 = 2 * j - 1;
            int r2 = 2 * j;
            StageType type1 = lbStageType(j, r1, rounds, wbTypes);
            StageType type2 = lbStageType(j, r2, rounds, wbTypes);
            for (int m = 1; m <= count; m++) {
                drafts.put(lbKey(r1, m), new Draft(lbKey(r1, m), BracketSection.LOSERS, r1,
                        "Losers Round " + r1, m, type1));
                drafts.put(lbKey(r2, m), new Draft(lbKey(r2, m), BracketSection.LOSERS, r2,
                        "Losers Round " + r2, m, type2));
            }
        }
        // WB losers drop to LB
        for (int m = 1; m <= firstCount; m++) {
            String dest = lbKey(1, (m - 1) / 2 + 1);
            Draft d = drafts.get(wbKey(1, m));
            d.loserNextKey = dest;
            d.loserNextSlot = (m % 2 == 1) ? 1 : 2;
        }
        for (int r = 2; r <= rounds; r++) {
            int count = size >> r;
            int lbRound = 2 * (r - 1);
            for (int m = 1; m <= count; m++) {
                Draft d = drafts.get(wbKey(r, m));
                d.loserNextKey = lbKey(lbRound, m);
                d.loserNextSlot = 2;
            }
        }
        // LB internal wiring
        for (int j = 1; j <= rounds - 1; j++) {
            int r1 = 2 * j - 1;
            int r2 = 2 * j;
            int count = size >> (j + 1);
            for (int m = 1; m <= count; m++) {
                Draft d = drafts.get(lbKey(r1, m));
                d.nextKey = lbKey(r2, m);
                d.nextSlot = 1;
            }
            Draft finalDraft = drafts.get(lbKey(r2, 1));
            if (j < rounds - 1) {
                int nextCount = size >> (j + 2);
                for (int m = 1; m <= count; m++) {
                    Draft d = drafts.get(lbKey(r2, m));
                    d.nextKey = lbKey(r2 + 1, (m - 1) / 2 + 1);
                    d.nextSlot = (m % 2 == 1) ? 1 : 2;
                }
            }
        }
        // Grand final
        Draft gf = new Draft(gfKey(), BracketSection.GRAND_FINAL, 1, "Grand Final", 1, StageType.GF);
        drafts.put(gf.key, gf);
        Draft wbFinal = drafts.get(wbKey(rounds, 1));
        wbFinal.nextKey = gf.key;
        wbFinal.nextSlot = 1;
        Draft lbFinal = drafts.get(lbKey(lbRounds, 1));
        lbFinal.nextKey = gf.key;
        lbFinal.nextSlot = 2;

        resolveAuto(drafts);
        return new Plan(type, size, rounds, toPlanned(drafts));
    }

    /**
     * Split-entry double elimination (MP5 / CS Major style):
     * top qualifiers enter Winners Bracket round 1; lower qualifiers enter Losers Bracket round 1.
     */
    public static Plan buildSplitDoubleElim(List<Long> wbEntrantsRaw, List<Long> lbEntrantsRaw) {
        List<Long> wbEntrants = wbEntrantsRaw == null ? List.of() : wbEntrantsRaw.stream().filter(id -> id != null).toList();
        List<Long> lbEntrants = lbEntrantsRaw == null ? List.of() : lbEntrantsRaw.stream().filter(id -> id != null).toList();
        if (wbEntrants.size() < 2 || lbEntrants.size() < 2) {
            throw new IllegalArgumentException("Split double elimination requires at least 2 WB and 2 LB entrants");
        }
        int halfSize = Math.max(2, nextPowerOfTwo(Math.max(wbEntrants.size(), lbEntrants.size())));
        if (halfSize > 128) {
            throw new IllegalArgumentException("Bracket size cannot exceed 256");
        }
        int k = Integer.numberOfTrailingZeros(halfSize);
        List<Integer> halfSeeds = seedOrder(halfSize);
        Map<String, Draft> drafts = new LinkedHashMap<>();
        List<StageType> wbTypes = wbStageTypes(k);
        List<StageType> lbRefTypes = wbStageTypes(k + 1);

        // Winners Bracket: k rounds (W-1 .. W-k)
        for (int r = 1; r <= k; r++) {
            int count = halfSize >> r;
            for (int m = 1; m <= count; m++) {
                drafts.put(wbKey(r, m), new Draft(wbKey(r, m), BracketSection.WINNERS, r,
                        "Winners Round " + r, m, wbTypes.get(r - 1)));
            }
        }
        int wbFirstCount = halfSize / 2;
        for (int m = 1; m <= wbFirstCount; m++) {
            Draft d = drafts.get(wbKey(1, m));
            d.slot1 = seedSlot(halfSeeds.get(2 * m - 2), wbEntrants);
            d.slot2 = seedSlot(halfSeeds.get(2 * m - 1), wbEntrants);
        }
        for (int r = 1; r < k; r++) {
            int count = halfSize >> r;
            for (int m = 1; m <= count; m++) {
                Draft d = drafts.get(wbKey(r, m));
                d.nextKey = wbKey(r + 1, (m - 1) / 2 + 1);
                d.nextSlot = (m % 2 == 1) ? 1 : 2;
            }
        }

        // Losers Bracket: 2*k rounds (L-1 .. L-2k)
        for (int j = 1; j <= k; j++) {
            int count = halfSize >> j;
            int r1 = 2 * j - 1;
            int r2 = 2 * j;
            StageType t1 = splitLbStageType(j, r1, k, lbRefTypes);
            StageType t2 = splitLbStageType(j, r2, k, lbRefTypes);
            for (int m = 1; m <= count; m++) {
                drafts.put(lbKey(r1, m), new Draft(lbKey(r1, m), BracketSection.LOSERS, r1,
                        "Losers Round " + r1, m, t1));
                drafts.put(lbKey(r2, m), new Draft(lbKey(r2, m), BracketSection.LOSERS, r2,
                        "Losers Round " + r2, m, t2));
            }
        }
        // Seed L-1 with LB qualifiers
        for (int m = 1; m <= wbFirstCount; m++) {
            Draft d = drafts.get(lbKey(1, m));
            d.slot1 = seedSlot(halfSeeds.get(2 * m - 2), lbEntrants);
            d.slot2 = seedSlot(halfSeeds.get(2 * m - 1), lbEntrants);
        }
        // Wire WB losers into L-(2j) slot 2 (cross-wire on odd j when count > 1)
        for (int j = 1; j <= k; j++) {
            int count = halfSize >> j;
            int lbRound = 2 * j;
            for (int m = 1; m <= count; m++) {
                int targetMatch = (j % 2 == 1 && count > 1) ? (count - m + 1) : m;
                Draft d = drafts.get(wbKey(j, m));
                d.loserNextKey = lbKey(lbRound, targetMatch);
                d.loserNextSlot = 2;
            }
        }
        // Wire LB internal progression
        for (int j = 1; j <= k; j++) {
            int r1 = 2 * j - 1;
            int r2 = 2 * j;
            int count = halfSize >> j;
            for (int m = 1; m <= count; m++) {
                Draft d = drafts.get(lbKey(r1, m));
                d.nextKey = lbKey(r2, m);
                d.nextSlot = 1;
            }
            if (j < k) {
                for (int m = 1; m <= count; m++) {
                    Draft d = drafts.get(lbKey(r2, m));
                    d.nextKey = lbKey(r2 + 1, (m - 1) / 2 + 1);
                    d.nextSlot = (m % 2 == 1) ? 1 : 2;
                }
            }
        }

        // Grand Final
        Draft gf = new Draft(gfKey(), BracketSection.GRAND_FINAL, 1, "Grand Final", 1, StageType.GF);
        drafts.put(gf.key, gf);
        Draft wbFinal = drafts.get(wbKey(k, 1));
        wbFinal.nextKey = gf.key;
        wbFinal.nextSlot = 1;
        Draft lbFinal = drafts.get(lbKey(2 * k, 1));
        lbFinal.nextKey = gf.key;
        lbFinal.nextSlot = 2;

        resolveAuto(drafts);
        return new Plan(BracketType.SPLIT_DOUBLE_ELIMINATION, halfSize * 2, k, toPlanned(drafts));
    }

    private static StageType splitLbStageType(int j, int lbRound, int k, List<StageType> lbRefTypes) {
        if (lbRound == 2 * k) {
            return StageType.FINALS;
        }
        if (lbRound == 2 * k - 1 && k >= 2) {
            return StageType.SF;
        }
        int idx = Math.min(lbRefTypes.size() - 1, Math.max(0, j - 1));
        return lbRefTypes.get(idx);
    }

    private static StageType lbStageType(int j, int lbRound, int rounds, List<StageType> wbTypes) {
        if (lbRound == 2 * (rounds - 1)) {
            return wbTypes.get(rounds - 1);
        }
        return wbTypes.get(Math.min(rounds - 2, j - 1));
    }

    private static void resolveAuto(Map<String, Draft> drafts) {
        boolean changed = true;
        while (changed) {
            changed = false;
            for (Draft d : drafts.values()) {
                if (d.autoCompleted) {
                    continue;
                }
                if (d.slot1.kind == SlotKind.PENDING || d.slot2.kind == SlotKind.PENDING) {
                    continue;
                }
                boolean b1 = d.slot1.kind == SlotKind.BYE;
                boolean b2 = d.slot2.kind == SlotKind.BYE;
                if (!b1 && !b2) {
                    continue; // both filled: a real match must be played
                }
                d.autoCompleted = true;
                d.bothBye = b1 && b2;
                Long winner = b1 ? d.slot2.entrantId : d.slot1.entrantId;
                d.winnerEntrantId = winner;
                Slot winnerOutcome = winner == null ? Slot.bye() : Slot.filled(winner);
                Slot loserOutcome = Slot.bye();
                if (d.nextKey != null) {
                    setDestination(drafts, d.nextKey, d.nextSlot, winnerOutcome);
                }
                if (d.loserNextKey != null) {
                    setDestination(drafts, d.loserNextKey, d.loserNextSlot, loserOutcome);
                }
                changed = true;
            }
        }
    }

    private static void setDestination(Map<String, Draft> drafts, String key, Integer slot, Slot outcome) {
        Draft dest = drafts.get(key);
        if (dest == null) {
            return;
        }
        Slot target = slot != null && slot == 2 ? dest.slot2 : dest.slot1;
        if (target.kind == SlotKind.PENDING) {
            target.kind = outcome.kind;
            target.entrantId = outcome.entrantId;
        }
    }

    private static List<PlannedMatch> toPlanned(Map<String, Draft> drafts) {
        List<PlannedMatch> result = new ArrayList<>();
        for (Draft d : drafts.values()) {
            result.add(new PlannedMatch(d.key, d.section, d.roundNumber, d.roundName, d.matchNumber, d.stageType,
                    d.slot1.entrantId, d.slot2.entrantId, d.slot1.kind == SlotKind.BYE, d.slot2.kind == SlotKind.BYE,
                    d.autoCompleted, d.autoCompleted ? d.winnerEntrantId : null,
                    d.nextKey, d.nextSlot, d.loserNextKey, d.loserNextSlot));
        }
        return result;
    }

    private static Slot seedSlot(int seed, List<Long> entrants) {
        if (seed <= entrants.size()) {
            return Slot.filled(entrants.get(seed - 1));
        }
        return Slot.bye();
    }

    private static String wbKey(int round, int match) {
        return "W-" + round + "-" + match;
    }

    private static String lbKey(int round, int match) {
        return "L-" + round + "-" + match;
    }

    private static String gfKey() {
        return "GF-1-1";
    }

    public static int nextPowerOfTwo(int n) {
        int value = 1;
        while (value < n) {
            value <<= 1;
        }
        return value;
    }

    /** Standard bracket folding order: size=8 -> [1,8,4,5,2,7,3,6]. */
    public static List<Integer> seedOrder(int size) {
        List<Integer> order = new ArrayList<>(List.of(1));
        int current = 1;
        while (current < size) {
            int next = current * 2;
            List<Integer> folded = new ArrayList<>(next);
            for (int seed : order) {
                folded.add(seed);
                folded.add(next + 1 - seed);
            }
            order = folded;
            current = next;
        }
        return order;
    }

    private static List<StageType> wbStageTypes(int rounds) {
        List<StageType> types = new ArrayList<>();
        for (int r = 1; r <= rounds; r++) {
            int remaining = rounds - r + 1;
            types.add(switch (remaining) {
                case 1 -> StageType.FINALS;
                case 2 -> StageType.SF;
                case 3 -> StageType.QF;
                case 4 -> StageType.RO16;
                case 5 -> StageType.RO32;
                case 6 -> StageType.RO64;
                case 7 -> StageType.RO128;
                default -> StageType.RO256;
            });
        }
        return types;
    }

    public static String displayRoundName(StageType type) {
        return switch (type) {
            case QUALIFIERS -> "Qualifiers";
            case GROUP_1 -> "Group Pool 1";
            case GROUP_2 -> "Group Pool 2";
            case SWISS_1 -> "Swiss Pool 1";
            case SWISS_2 -> "Swiss Pool 2";
            case RO256 -> "Round of 256";
            case RO128 -> "Round of 128";
            case RO64 -> "Round of 64";
            case RO32 -> "Round of 32";
            case RO16 -> "Round of 16";
            case QF -> "Quarterfinals";
            case SF -> "Semifinals";
            case FINALS -> "Finals";
            case GF -> "Grand Final";
        };
    }

    public static String stageName(StageType type) {
        return displayRoundName(type);
    }

    public static String roundNameFor(StageType type, BracketType bracketType, int roundNumber, BracketSection section) {
        if (bracketType == BracketType.SINGLE_ELIMINATION) {
            return displayRoundName(type);
        }
        return switch (section) {
            case GROUP -> "Group Round " + roundNumber;
            case SWISS -> "Swiss Round " + roundNumber;
            case WINNERS -> "Winners Round " + roundNumber;
            case LOSERS -> "Losers Round " + roundNumber;
            case GRAND_FINAL -> "Grand Final";
            case GRAND_FINAL_RESET -> "Grand Final Reset";
        };
    }
}
