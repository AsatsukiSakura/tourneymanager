package com.tourneymanager.prelim;

import com.tourneymanager.bracket.BracketMatch;
import com.tourneymanager.mappool.StageType;

import java.util.*;

/**
 * Pure Swiss round pairing engine with backtracking rematch avoidance.
 * Supports CS Major WIN_LOSS_BUCKET (record buckets) and MP5 S21 FIXED_ROUNDS.
 */
public final class SwissPlanner {
    private SwissPlanner() {
    }

    public record PlannedSwissMatch(int roundNumber, int matchNumber, String swissBucket, StageType stageType,
                                    Long entrant1Id, Long entrant2Id, boolean slot2Bye) {
    }

    public static List<PlannedSwissMatch> pairRound(SwissStageConfig config,
                                                    int roundNumber,
                                                    List<SwissStandingsCalculator.SwissStandingRow> standings,
                                                    List<BracketMatch> priorMatches) {
        StageType stageType = roundNumber <= config.getPool1UntilRound() ? StageType.SWISS_1 : StageType.SWISS_2;
        Map<Long, Set<Long>> played = new HashMap<>();
        Set<Long> hadBye = new HashSet<>();
        for (BracketMatch m : priorMatches) {
            if (!m.getStatus().terminal()) {
                continue;
            }
            if ((Boolean.TRUE.equals(m.getSlot1Bye()) || Boolean.TRUE.equals(m.getSlot2Bye()))
                    && m.getWinnerEntrantId() != null) {
                hadBye.add(m.getWinnerEntrantId());
                continue;
            }
            if (m.getEntrant1Id() != null && m.getEntrant2Id() != null) {
                played.computeIfAbsent(m.getEntrant1Id(), k -> new HashSet<>()).add(m.getEntrant2Id());
                played.computeIfAbsent(m.getEntrant2Id(), k -> new HashSet<>()).add(m.getEntrant1Id());
            }
        }

        List<SwissStandingsCalculator.SwissStandingRow> active = standings.stream()
                .filter(s -> config.getMode() == SwissMode.FIXED_ROUNDS || s.status() == SwissEntrantStatus.ACTIVE)
                .sorted(Comparator.comparingInt(SwissStandingsCalculator.SwissStandingRow::rank))
                .toList();
        if (active.isEmpty()) {
            return List.of();
        }

        Long byeEntrantId = null;
        List<SwissStandingsCalculator.SwissStandingRow> toPair = new ArrayList<>(active);
        if (toPair.size() % 2 == 1) {
            int byeIdx = -1;
            for (int i = toPair.size() - 1; i >= 0; i--) {
                if (!hadBye.contains(toPair.get(i).entrantId())) {
                    byeIdx = i;
                    break;
                }
            }
            if (byeIdx < 0) {
                byeIdx = toPair.size() - 1;
            }
            byeEntrantId = toPair.remove(byeIdx).entrantId();
        }

        List<PlannedSwissMatch> result = new ArrayList<>();
        int matchNo = 1;

        if (config.getMode() == SwissMode.WIN_LOSS_BUCKET) {
            Map<String, List<SwissStandingsCalculator.SwissStandingRow>> buckets = new LinkedHashMap<>();
            for (SwissStandingsCalculator.SwissStandingRow row : toPair) {
                buckets.computeIfAbsent(row.record(), k -> new ArrayList<>()).add(row);
            }
            List<SwissStandingsCalculator.SwissStandingRow> floated = new ArrayList<>();
            List<String> bucketKeys = new ArrayList<>(buckets.keySet());
            for (int bIdx = 0; bIdx < bucketKeys.size(); bIdx++) {
                String key = bucketKeys.get(bIdx);
                List<SwissStandingsCalculator.SwissStandingRow> group = new ArrayList<>(floated);
                floated.clear();
                group.addAll(buckets.get(key));
                if (group.size() % 2 == 1 && bIdx < bucketKeys.size() - 1) {
                    floated.add(group.remove(group.size() - 1));
                }
                List<long[]> pairs = pairList(group, played, roundNumber == 1, true);
                if (pairs == null) {
                    // Fallback: float entire remaining into next bucket or relax rematches
                    if (bIdx < bucketKeys.size() - 1) {
                        floated.addAll(group);
                        continue;
                    }
                    pairs = pairList(group, played, roundNumber == 1, false);
                }
                for (long[] p : pairs) {
                    result.add(new PlannedSwissMatch(roundNumber, matchNo++, key, stageType, p[0], p[1], false));
                }
            }
            // Any leftover floated entrants (e.g., if a bucket failed to pair cleanly)
            if (!floated.isEmpty()) {
                List<long[]> pairs = pairList(floated, played, false, false);
                for (long[] p : pairs) {
                    result.add(new PlannedSwissMatch(roundNumber, matchNo++, "MIX", stageType, p[0], p[1], false));
                }
            }
        } else {
            // FIXED_ROUNDS: pair across entire active list minimizing win gap (preferring no rematches)
            List<long[]> pairs = pairWithWinConstraint(toPair, played, 0);
            if (pairs == null) {
                pairs = pairWithWinConstraint(toPair, played, 1);
            }
            if (pairs == null) {
                pairs = pairList(toPair, played, roundNumber == 1, true);
            }
            if (pairs == null) {
                pairs = pairList(toPair, played, roundNumber == 1, false);
            }
            Map<Long, SwissStandingsCalculator.SwissStandingRow> byId = new HashMap<>();
            for (SwissStandingsCalculator.SwissStandingRow r : standings) {
                byId.put(r.entrantId(), r);
            }
            for (long[] p : pairs) {
                String r1 = byId.get(p[0]).record();
                String r2 = byId.get(p[1]).record();
                String bucket = r1.equals(r2) ? r1 : r1 + "/" + r2;
                result.add(new PlannedSwissMatch(roundNumber, matchNo++, bucket, stageType, p[0], p[1], false));
            }
        }

        if (byeEntrantId != null) {
            final Long finalByeId = byeEntrantId;
            String rec = active.stream()
                    .filter(r -> r.entrantId() == finalByeId)
                    .map(SwissStandingsCalculator.SwissStandingRow::record)
                    .findFirst().orElse("BYE");
            result.add(new PlannedSwissMatch(roundNumber, matchNo, rec, stageType, finalByeId, null, true));
        }
        return result;
    }

    private static List<long[]> pairWithWinConstraint(List<SwissStandingsCalculator.SwissStandingRow> rows,
                                                      Map<Long, Set<Long>> played,
                                                      int maxWinDiff) {
        List<long[]> acc = new ArrayList<>();
        boolean[] used = new boolean[rows.size()];
        return backtrack(rows, used, played, maxWinDiff, acc) ? acc : null;
    }

    private static boolean backtrack(List<SwissStandingsCalculator.SwissStandingRow> rows,
                                     boolean[] used,
                                     Map<Long, Set<Long>> played,
                                     int maxWinDiff,
                                     List<long[]> acc) {
        int first = -1;
        for (int i = 0; i < rows.size(); i++) {
            if (!used[i]) {
                first = i;
                break;
            }
        }
        if (first < 0) {
            return true;
        }
        used[first] = true;
        SwissStandingsCalculator.SwissStandingRow a = rows.get(first);
        Set<Long> aPlayed = played.getOrDefault(a.entrantId(), Set.of());

        // Prefer high-vs-low within same win count, otherwise closest next candidate
        List<Integer> candidates = new ArrayList<>();
        for (int j = rows.size() - 1; j > first; j--) {
            if (!used[j]) {
                SwissStandingsCalculator.SwissStandingRow b = rows.get(j);
                if (Math.abs(a.wins() - b.wins()) <= maxWinDiff && !aPlayed.contains(b.entrantId())) {
                    candidates.add(j);
                }
            }
        }
        for (int j : candidates) {
            used[j] = true;
            acc.add(new long[]{a.entrantId(), rows.get(j).entrantId()});
            if (backtrack(rows, used, played, maxWinDiff, acc)) {
                return true;
            }
            acc.remove(acc.size() - 1);
            used[j] = false;
        }
        used[first] = false;
        return false;
    }

    private static List<long[]> pairList(List<SwissStandingsCalculator.SwissStandingRow> rows,
                                         Map<Long, Set<Long>> played,
                                         boolean topHalfVsBottomHalf,
                                         boolean forbidRematch) {
        int n = rows.size();
        if (n % 2 != 0) {
            return null;
        }
        if (topHalfVsBottomHalf) {
            // CS Major / standard Swiss R1: seed 1 vs seed n/2+1, 2 vs n/2+2, ...
            List<long[]> half = new ArrayList<>();
            boolean ok = true;
            for (int i = 0; i < n / 2; i++) {
                long a = rows.get(i).entrantId();
                long b = rows.get(i + n / 2).entrantId();
                if (forbidRematch && played.getOrDefault(a, Set.of()).contains(b)) {
                    ok = false;
                    break;
                }
                half.add(new long[]{a, b});
            }
            if (ok) {
                return half;
            }
        }
        List<long[]> acc = new ArrayList<>();
        boolean[] used = new boolean[n];
        if (!forbidRematch) {
            for (int i = 0; i < n / 2; i++) {
                acc.add(new long[]{rows.get(i).entrantId(), rows.get(n - 1 - i).entrantId()});
            }
            return acc;
        }
        return backtrack(rows, used, played, Integer.MAX_VALUE, acc) ? acc : null;
    }
}
