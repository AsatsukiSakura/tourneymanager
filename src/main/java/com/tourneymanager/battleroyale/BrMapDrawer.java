package com.tourneymanager.battleroyale;

import com.tourneymanager.common.ApiException;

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
        int futureRounds = BrShrinkFlowTable.fullTable(config.getFlowPreset()).values().stream()
                .filter(rounds -> rounds.contains(roundPlan))
                .mapToInt(rounds -> rounds.size() - roundPlan.roundNumber())
                .max().orElse(roundPlan.finalRound() ? 0 : 1);
        var choices = candidates(config, roundPlan, nextRoundGameIndex, futureRounds,
                allMaps, roundGames);
        return choices.get((rng == null ? new Random() : rng).nextInt(choices.size()));
    }

    public static List<BrRoomMap> candidates(BrConfig config, BrShrinkFlowTable.RoundPlan plan,
                                              int nextGame, int futureRounds, List<BrRoomMap> maps,
                                              List<BrRoomGame> roundGames) {
        boolean ensureFixed = Boolean.TRUE.equals(config.getEnsureFixedMapPerRound());
        boolean last = nextGame == plan.gamesCount();
        var used = roundGames.stream().filter(g -> g.getStatus() != BrGameStatus.VOID)
                .map(BrRoomGame::getMapId).toList();
        boolean hasFixed = maps.stream().anyMatch(m -> fixed(m) && used.contains(m.getId()));
        boolean reserveFinale = Boolean.TRUE.equals(config.getFinaleFixedMapLast())
                && maps.stream().noneMatch(m -> finale(m) && used.contains(m.getId()));
        var available = maps.stream().filter(m -> Boolean.TRUE.equals(m.getApproved())
                && m.getPlayedGameIndex() == null && !used.contains(m.getId())).toList();
        if (reserveFinale) {
            var finales = available.stream().filter(BrMapDrawer::finale).toList();
            if (finales.isEmpty()) throw ApiException.conflict("MISSING_FINALE", "请补充已审核的压轴固定图");
            if (plan.finalRound() && last) return finales;
            available = available.stream().filter(m -> !finale(m)).toList();
        }
        // The reserved finale itself covers the last round's fixed-map quota.
        int reserve = ensureFixed ? Math.max(0, futureRounds - (reserveFinale ? 1 : 0)) : 0;
        boolean needsFixed = ensureFixed && !hasFixed && !(reserveFinale && plan.finalRound());
        long fixedCount = available.stream().filter(BrMapDrawer::fixed).count();
        if (fixedCount < reserve + (needsFixed ? 1 : 0)) {
            throw ApiException.conflict("MISSING_FIXED_MAP", "普通固定图不足，无法满足本轮及后续各轮的固定图要求");
        }
        var choices = available.stream().filter(m -> fixed(m) ? fixedCount > reserve : !(needsFixed && last)).toList();
        if (choices.isEmpty()) {
            throw ApiException.conflict("NO_MAPS_AVAILABLE", "保留后续轮次用图后无可用谱面，请补充图池");
        }
        return choices;
    }

    private static boolean fixed(BrRoomMap map) {
        return map.getSource() == BrMapSource.HOST_FIXED;
    }

    private static boolean finale(BrRoomMap map) {
        return fixed(map) && Boolean.TRUE.equals(map.getIsFinale());
    }
}
