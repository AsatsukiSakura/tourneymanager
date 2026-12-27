package com.tourneymanager.battleroyale;

import java.util.List;
import java.util.Random;

/**
 * Pure map-drawer implementing MP5 rules:
 * - finale fixed map is held back and always drawn on the final round's last game (when enabled),
 * - every round includes at least one host fixed map (when enabled),
 * - otherwise draws uniformly from remaining unplayed approved maps.
 */
public final class BrMapDrawer {
    private BrMapDrawer() {
    }

    public static BrRoomMap drawNext(BrConfig config,
                                     BrShrinkFlowTable.RoundPlan roundPlan,
                                     int nextRoundGameIndex,
                                     List<BrRoomMap> allMaps,
                                     List<BrRoomGame> roundGames,
                                     Random rng) {
        boolean finaleLast = Boolean.TRUE.equals(config.getFinaleFixedMapLast());
        boolean ensureFixed = Boolean.TRUE.equals(config.getEnsureFixedMapPerRound());
        boolean isVeryLastGame = roundPlan.finalRound() && nextRoundGameIndex == roundPlan.gamesCount();

        List<BrRoomMap> available = allMaps.stream()
                .filter(m -> Boolean.TRUE.equals(m.getApproved()) && m.getPlayedGameIndex() == null)
                .toList();
        if (available.isEmpty()) {
            return null;
        }

        // 1. Final round's last game -> force the finale fixed map if present.
        if (finaleLast && isVeryLastGame) {
            BrRoomMap finale = available.stream()
                    .filter(m -> m.getSource() == BrMapSource.HOST_FIXED && Boolean.TRUE.equals(m.getIsFinale()))
                    .findFirst().orElse(null);
            if (finale != null) {
                return finale;
            }
        }

        // Exclude finale map from earlier draws when finaleFixedMapLast is enabled.
        List<BrRoomMap> nonFinale = finaleLast
                ? available.stream().filter(m -> !Boolean.TRUE.equals(m.getIsFinale())).toList()
                : available;
        if (nonFinale.isEmpty()) {
            return available.get(pickIndex(available.size(), rng));
        }

        // 2. Check if this round still needs a host fixed map.
        boolean roundHasFixed = roundGames.stream()
                .filter(g -> g.getStatus() != BrGameStatus.VOID)
                .anyMatch(g -> allMaps.stream().anyMatch(m -> m.getId().equals(g.getMapId()) && m.getSource() == BrMapSource.HOST_FIXED));
        boolean isLastGameOfRound = nextRoundGameIndex == roundPlan.gamesCount();
        if (ensureFixed && !roundHasFixed && isLastGameOfRound) {
            List<BrRoomMap> fixedPool = nonFinale.stream()
                    .filter(m -> m.getSource() == BrMapSource.HOST_FIXED)
                    .toList();
            if (!fixedPool.isEmpty()) {
                return fixedPool.get(pickIndex(fixedPool.size(), rng));
            }
        }

        return nonFinale.get(pickIndex(nonFinale.size(), rng));
    }

    private static int pickIndex(int size, Random rng) {
        if (size <= 1) return 0;
        return (rng == null ? new Random() : rng).nextInt(size);
    }
}
