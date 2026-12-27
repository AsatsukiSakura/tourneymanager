package com.tourneymanager.battleroyale;

import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Exact verbatim MP5 Battle Royale shrink-circle flow tables (2–15 players).
 * Every row guarantees sum(gamesCount) == startingPlayers + 5.
 */
public final class BrShrinkFlowTable {
    public record RoundPlan(int roundNumber, int fromCount, int toCount, int eliminateCount,
                            int gamesCount, int cumulativeGames, boolean finalRound) {
    }

    private static final Map<BrFlowPreset, Map<Integer, List<RoundPlan>>> TABLES = new EnumMap<>(BrFlowPreset.class);

    static {
        Map<Integer, List<RoundPlan>> classic = new LinkedHashMap<>();
        classic.put(2, build(new int[][]{{2, 0, 0, 7}}));
        classic.put(3, build(new int[][]{{3, 2, 1, 5}, {2, 0, 0, 3}}));
        classic.put(4, build(new int[][]{{4, 3, 1, 4}, {3, 2, 1, 3}, {2, 0, 0, 2}}));
        classic.put(5, build(new int[][]{{5, 4, 1, 3}, {4, 3, 1, 3}, {3, 2, 1, 2}, {2, 0, 0, 2}}));
        classic.put(6, build(new int[][]{{6, 5, 1, 3}, {5, 4, 1, 2}, {4, 3, 1, 2}, {3, 2, 1, 2}, {2, 0, 0, 2}}));
        classic.put(7, build(new int[][]{{7, 6, 1, 3}, {6, 4, 2, 3}, {4, 3, 1, 2}, {3, 2, 1, 2}, {2, 0, 0, 2}}));
        classic.put(8, build(new int[][]{{8, 7, 1, 3}, {7, 5, 2, 3}, {5, 3, 2, 3}, {3, 2, 1, 2}, {2, 0, 0, 2}}));
        classic.put(9, build(new int[][]{{9, 8, 1, 3}, {8, 6, 2, 3}, {6, 4, 2, 3}, {4, 2, 2, 3}, {2, 0, 0, 2}}));
        classic.put(10, build(new int[][]{{10, 8, 2, 4}, {8, 6, 2, 3}, {6, 4, 2, 3}, {4, 2, 2, 3}, {2, 0, 0, 2}}));
        classic.put(11, build(new int[][]{{11, 9, 2, 4}, {9, 6, 3, 4}, {6, 4, 2, 3}, {4, 2, 2, 3}, {2, 0, 0, 2}}));
        classic.put(12, build(new int[][]{{12, 10, 2, 4}, {10, 7, 3, 4}, {7, 4, 3, 4}, {4, 2, 2, 3}, {2, 0, 0, 2}}));
        classic.put(13, build(new int[][]{{13, 10, 3, 5}, {10, 7, 3, 4}, {7, 4, 3, 4}, {4, 2, 2, 3}, {2, 0, 0, 2}}));
        classic.put(14, build(new int[][]{{14, 11, 3, 5}, {11, 8, 3, 4}, {8, 5, 3, 4}, {5, 3, 2, 3}, {3, 0, 0, 3}}));
        classic.put(15, build(new int[][]{{15, 12, 3, 5}, {12, 9, 3, 4}, {9, 6, 3, 4}, {6, 3, 3, 4}, {3, 0, 0, 3}}));
        TABLES.put(BrFlowPreset.CLASSIC_2025, Map.copyOf(classic));

        Map<Integer, List<RoundPlan>> summer2026 = new LinkedHashMap<>();
        for (int n = 2; n <= 6; n++) {
            summer2026.put(n, classic.get(n));
        }
        summer2026.put(7, build(new int[][]{{7, 6, 1, 3}, {6, 5, 1, 2}, {5, 4, 1, 2}, {4, 3, 1, 2}, {3, 0, 0, 3}}));
        summer2026.put(8, build(new int[][]{{8, 7, 1, 3}, {7, 5, 2, 3}, {5, 4, 1, 2}, {4, 3, 1, 2}, {3, 0, 0, 3}}));
        summer2026.put(9, build(new int[][]{{9, 8, 1, 3}, {8, 6, 2, 3}, {6, 5, 1, 2}, {5, 3, 2, 3}, {3, 0, 0, 3}}));
        summer2026.put(10, build(new int[][]{{10, 9, 1, 3}, {9, 7, 2, 3}, {7, 5, 2, 3}, {5, 3, 2, 3}, {3, 0, 0, 3}}));
        summer2026.put(11, build(new int[][]{{11, 9, 2, 4}, {9, 7, 2, 3}, {7, 5, 2, 3}, {5, 3, 2, 3}, {3, 0, 0, 3}}));
        summer2026.put(12, build(new int[][]{{12, 10, 2, 4}, {10, 7, 3, 4}, {7, 5, 2, 3}, {5, 3, 2, 3}, {3, 0, 0, 3}}));
        summer2026.put(13, build(new int[][]{{13, 11, 2, 4}, {11, 8, 3, 4}, {8, 6, 2, 4}, {6, 3, 3, 3}, {3, 0, 0, 3}}));
        summer2026.put(14, build(new int[][]{{14, 12, 2, 4}, {12, 9, 3, 4}, {9, 6, 3, 4}, {6, 3, 3, 4}, {3, 0, 0, 3}}));
        summer2026.put(15, build(new int[][]{{15, 13, 2, 4}, {13, 10, 3, 5}, {10, 7, 3, 4}, {7, 4, 3, 4}, {4, 0, 0, 3}}));
        TABLES.put(BrFlowPreset.SUMMER_2026, Map.copyOf(summer2026));
    }

    private BrShrinkFlowTable() {
    }

    public static List<RoundPlan> plan(BrFlowPreset preset, int startingPlayers) {
        BrFlowPreset safePreset = preset == null ? BrFlowPreset.SUMMER_2026 : preset;
        List<RoundPlan> rows = TABLES.get(safePreset).get(startingPlayers);
        if (rows == null) {
            throw new IllegalArgumentException("Starting players must be between 2 and 15, got " + startingPlayers);
        }
        return rows;
    }

    public static Map<Integer, List<RoundPlan>> fullTable(BrFlowPreset preset) {
        BrFlowPreset safePreset = preset == null ? BrFlowPreset.SUMMER_2026 : preset;
        Map<Integer, List<RoundPlan>> ordered = new LinkedHashMap<>();
        for (int n = 2; n <= 15; n++) {
            ordered.put(n, TABLES.get(safePreset).get(n));
        }
        return ordered;
    }

    private static List<RoundPlan> build(int[][] spec) {
        RoundPlan[] out = new RoundPlan[spec.length];
        int cumulative = 0;
        for (int i = 0; i < spec.length; i++) {
            int from = spec[i][0];
            int to = spec[i][1];
            int elim = spec[i][2];
            int games = spec[i][3];
            cumulative += games;
            out[i] = new RoundPlan(i + 1, from, to, elim, games, cumulative, i == spec.length - 1);
        }
        return List.of(out);
    }
}
