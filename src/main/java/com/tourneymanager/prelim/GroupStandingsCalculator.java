package com.tourneymanager.prelim;

import com.tourneymanager.bracket.BracketMatch;
import com.tourneymanager.bracket.GameStatus;
import com.tourneymanager.bracket.MatchGame;

import java.util.*;

/**
 * MP5 Group Stage standings calculator implementing 3-0 / 2-1 close-loss scoring
 * and the exact 7-clause recursive head-to-head + common-beatmap tiebreaker.
 */
public final class GroupStandingsCalculator {
    private GroupStandingsCalculator() {
    }

    public record GroupStandingRow(long entrantId, String groupCode, int slotNumber, int rank, int matchesPlayed,
                                   int wins, int losses, int closeWins, int closeLosses, int points,
                                   int mapsWon, int mapsLost, int mapDiff, QualificationZone zone,
                                   Integer tiebreakOrder, Long tieGroup, String tiebreakReason) implements QualificationTie {
    }

    private static final class Accumulator {
        final GroupEntry entry;
        int played;
        int wins;
        int losses;
        int closeWins;
        int closeLosses;
        int points;
        int mapsWon;
        int mapsLost;

        Accumulator(GroupEntry entry) {
            this.entry = entry;
        }
    }

    public static Map<String, List<GroupStandingRow>> compute(GroupStageConfig config,
                                                              List<GroupEntry> entries,
                                                              List<BracketMatch> groupMatches,
                                                              List<MatchGame> activeGames) {
        Map<String, List<GroupEntry>> entriesByGroup = new TreeMap<>();
        for (GroupEntry e : entries) {
            entriesByGroup.computeIfAbsent(e.getGroupCode(), k -> new ArrayList<>()).add(e);
        }
        Map<Long, BracketMatch> matchById = new HashMap<>();
        Map<String, List<BracketMatch>> matchesByGroup = new HashMap<>();
        for (BracketMatch m : groupMatches) {
            matchById.put(m.getId(), m);
            if (m.getGroupCode() != null) {
                matchesByGroup.computeIfAbsent(m.getGroupCode(), k -> new ArrayList<>()).add(m);
            }
        }
        // Per entrant -> beatmapId -> list of raw scores in ACTIVE group games
        Map<Long, Map<Long, List<Long>>> beatmapScores = new HashMap<>();
        for (MatchGame g : activeGames) {
            if (g.getStatus() != GameStatus.ACTIVE || g.getBeatmapId() == null || g.getBeatmapId() <= 0) {
                continue;
            }
            BracketMatch m = matchById.get(g.getMatchId());
            if (m == null || !m.getStatus().terminal()) {
                continue;
            }
            if (m.getEntrant1Id() != null) {
                beatmapScores.computeIfAbsent(m.getEntrant1Id(), k -> new HashMap<>())
                        .computeIfAbsent(g.getBeatmapId(), k -> new ArrayList<>())
                        .add(g.getEntrant1Score() == null ? 0L : g.getEntrant1Score());
            }
            if (m.getEntrant2Id() != null) {
                beatmapScores.computeIfAbsent(m.getEntrant2Id(), k -> new HashMap<>())
                        .computeIfAbsent(g.getBeatmapId(), k -> new ArrayList<>())
                        .add(g.getEntrant2Score() == null ? 0L : g.getEntrant2Score());
            }
        }

        Map<String, List<GroupStandingRow>> result = new LinkedHashMap<>();
        for (Map.Entry<String, List<GroupEntry>> ge : entriesByGroup.entrySet()) {
            String code = ge.getKey();
            List<GroupEntry> gEntries = ge.getValue();
            List<BracketMatch> gMatches = matchesByGroup.getOrDefault(code, List.of());
            Map<Long, Accumulator> accMap = new LinkedHashMap<>();
            for (GroupEntry e : gEntries) {
                accMap.put(e.getEntrantId(), new Accumulator(e));
            }
            for (BracketMatch m : gMatches) {
                if (!m.getStatus().terminal() || m.getEntrant1Id() == null || m.getEntrant2Id() == null) {
                    continue;
                }
                if (m.getWinnerEntrantId() == null) {
                    continue;
                }
                Accumulator a = accMap.get(m.getEntrant1Id());
                Accumulator b = accMap.get(m.getEntrant2Id());
                if (a == null || b == null) {
                    continue;
                }
                int s1 = nz(m.getEntrant1Score());
                int s2 = nz(m.getEntrant2Score());
                boolean winnerIsA = m.getWinnerEntrantId().equals(m.getEntrant1Id());
                boolean close = isCloseMatch(m, config.getBestOf());
                a.played++;
                b.played++;
                a.mapsWon += s1;
                a.mapsLost += s2;
                b.mapsWon += s2;
                b.mapsLost += s1;
                if (winnerIsA) {
                    a.wins++;
                    b.losses++;
                    if (close) {
                        a.closeWins++;
                        b.closeLosses++;
                        a.points += config.getCloseWinPoints();
                        b.points += config.getCloseLossPoints();
                    } else {
                        a.points += config.getWinPoints();
                        b.points += config.getLossPoints();
                    }
                } else {
                    b.wins++;
                    a.losses++;
                    if (close) {
                        b.closeWins++;
                        a.closeLosses++;
                        b.points += config.getCloseWinPoints();
                        a.points += config.getCloseLossPoints();
                    } else {
                        b.points += config.getWinPoints();
                        a.points += config.getLossPoints();
                    }
                }
            }

            List<Accumulator> initial = new ArrayList<>(accMap.values());
            List<Accumulator> ordered = new ArrayList<>();
            Map<Long, String> reasons = new HashMap<>();
            Map<Long, Long> unresolvedTies = new HashMap<>();

            // Clause 1: Total points DESC
            List<List<Accumulator>> byPoints = partitionDesc(initial, a -> (double) a.points);
            for (List<Accumulator> pCohort : byPoints) {
                if (pCohort.size() == 1) {
                    ordered.add(pCohort.get(0));
                    continue;
                }
                // Clause 2: Total map diff DESC
                List<List<Accumulator>> byDiff = partitionDesc(pCohort, a -> (double) (a.mapsWon - a.mapsLost));
                for (List<Accumulator> dCohort : byDiff) {
                    if (dCohort.size() == 1) {
                        reasons.put(dCohort.get(0).entry.getEntrantId(), "MAP_DIFF");
                        ordered.add(dCohort.get(0));
                        continue;
                    }
                    // Clause 3-7: recursive H2H + common beatmap + tiebreakOrder
                    resolveCohortRecursive(dCohort, gMatches, config, beatmapScores, ordered, reasons, unresolvedTies);
                }
            }

            List<GroupStandingRow> rows = new ArrayList<>();
            for (int i = 0; i < ordered.size(); i++) {
                Accumulator acc = ordered.get(i);
                int rank = i + 1;
                QualificationZone zone = rank <= config.getAdvanceWbPerGroup()
                        ? QualificationZone.WB
                        : (rank <= config.getAdvanceWbPerGroup() + config.getAdvanceLbPerGroup()
                        ? QualificationZone.LB
                        : QualificationZone.OUT);
                rows.add(new GroupStandingRow(
                        acc.entry.getEntrantId(),
                        code,
                        acc.entry.getSlotNumber(),
                        rank,
                        acc.played,
                        acc.wins,
                        acc.losses,
                        acc.closeWins,
                        acc.closeLosses,
                        acc.points,
                        acc.mapsWon,
                        acc.mapsLost,
                        acc.mapsWon - acc.mapsLost,
                        zone,
                        acc.entry.getTiebreakOrder(),
                        unresolvedTies.get(acc.entry.getEntrantId()),
                        reasons.getOrDefault(acc.entry.getEntrantId(), "")
                ));
            }
            result.put(code, rows);
        }
        return result;
    }

    private static void resolveCohortRecursive(List<Accumulator> cohort,
                                               List<BracketMatch> groupMatches,
                                               GroupStageConfig config,
                                               Map<Long, Map<Long, List<Long>>> beatmapScores,
                                               List<Accumulator> ordered,
                                               Map<Long, String> reasons,
                                               Map<Long, Long> unresolvedTies) {
        if (cohort.size() == 1) {
            ordered.add(cohort.get(0));
            return;
        }
        Set<Long> ids = new HashSet<>();
        for (Accumulator a : cohort) {
            ids.add(a.entry.getEntrantId());
        }
        Map<Long, Integer> h2hPoints = new HashMap<>();
        Map<Long, Integer> h2hDiff = new HashMap<>();
        for (Long id : ids) {
            h2hPoints.put(id, 0);
            h2hDiff.put(id, 0);
        }
        for (BracketMatch m : groupMatches) {
            if (!m.getStatus().terminal() || m.getWinnerEntrantId() == null) {
                continue;
            }
            Long e1 = m.getEntrant1Id();
            Long e2 = m.getEntrant2Id();
            if (e1 == null || e2 == null || !ids.contains(e1) || !ids.contains(e2)) {
                continue;
            }
            int s1 = nz(m.getEntrant1Score());
            int s2 = nz(m.getEntrant2Score());
            h2hDiff.merge(e1, s1 - s2, Integer::sum);
            h2hDiff.merge(e2, s2 - s1, Integer::sum);
            boolean close = isCloseMatch(m, config.getBestOf());
            if (m.getWinnerEntrantId().equals(e1)) {
                h2hPoints.merge(e1, close ? config.getCloseWinPoints() : config.getWinPoints(), Integer::sum);
                h2hPoints.merge(e2, close ? config.getCloseLossPoints() : config.getLossPoints(), Integer::sum);
            } else {
                h2hPoints.merge(e2, close ? config.getCloseWinPoints() : config.getWinPoints(), Integer::sum);
                h2hPoints.merge(e1, close ? config.getCloseLossPoints() : config.getLossPoints(), Integer::sum);
            }
        }

        // Clause 4: Head-to-head points DESC
        List<List<Accumulator>> split4 = partitionDesc(cohort, a -> (double) h2hPoints.getOrDefault(a.entry.getEntrantId(), 0));
        if (split4.size() > 1) {
            for (List<Accumulator> sub : split4) {
                if (sub.size() == 1) {
                    reasons.put(sub.get(0).entry.getEntrantId(), "H2H_POINTS");
                    ordered.add(sub.get(0));
                } else {
                    resolveCohortRecursive(sub, groupMatches, config, beatmapScores, ordered, reasons, unresolvedTies);
                }
            }
            return;
        }

        // Clause 5: Head-to-head map diff DESC
        List<List<Accumulator>> split5 = partitionDesc(cohort, a -> (double) h2hDiff.getOrDefault(a.entry.getEntrantId(), 0));
        if (split5.size() > 1) {
            for (List<Accumulator> sub : split5) {
                if (sub.size() == 1) {
                    reasons.put(sub.get(0).entry.getEntrantId(), "H2H_MAP_DIFF");
                    ordered.add(sub.get(0));
                } else {
                    resolveCohortRecursive(sub, groupMatches, config, beatmapScores, ordered, reasons, unresolvedTies);
                }
            }
            return;
        }

        // Clause 6: Common beatmap average score sum DESC
        Set<Long> commonMaps = null;
        for (Long id : ids) {
            Set<Long> playedMaps = beatmapScores.getOrDefault(id, Map.of()).keySet();
            if (commonMaps == null) {
                commonMaps = new HashSet<>(playedMaps);
            } else {
                commonMaps.retainAll(playedMaps);
            }
        }
        if (commonMaps != null && !commonMaps.isEmpty()) {
            Set<Long> finalCommonMaps = commonMaps;
            Map<Long, Double> commonSums = new HashMap<>();
            for (Long id : ids) {
                double sum = 0.0;
                Map<Long, List<Long>> perMap = beatmapScores.getOrDefault(id, Map.of());
                for (Long bm : finalCommonMaps) {
                    List<Long> scores = perMap.get(bm);
                    if (scores != null && !scores.isEmpty()) {
                        double avg = scores.stream().mapToLong(Long::longValue).average().orElse(0.0);
                        sum += avg;
                    }
                }
                commonSums.put(id, sum);
            }
            List<List<Accumulator>> split6 = partitionDesc(cohort, a -> commonSums.getOrDefault(a.entry.getEntrantId(), 0.0));
            if (split6.size() > 1) {
                for (List<Accumulator> sub : split6) {
                    if (sub.size() == 1) {
                        reasons.put(sub.get(0).entry.getEntrantId(), "COMMON_MAP_SCORE");
                        ordered.add(sub.get(0));
                    } else {
                        resolveCohortRecursive(sub, groupMatches, config, beatmapScores, ordered, reasons, unresolvedTies);
                    }
                }
                return;
            }
        }

        // Clause 7: Manual tiebreak order (lot draw)
        List<Accumulator> sorted = new ArrayList<>(cohort);
        sorted.sort(Comparator.comparing((Accumulator a) -> a.entry.getTiebreakOrder(), Comparator.nullsLast(Integer::compareTo))
                .thenComparingInt(a -> a.entry.getSlotNumber())
                .thenComparingLong(a -> a.entry.getEntrantId()));
        Map<Integer, Long> firstByOrder = new HashMap<>();
        Map<Integer, Long> orderFreq = new HashMap<>();
        for (Accumulator a : sorted) {
            orderFreq.merge(a.entry.getTiebreakOrder(), 1L, Long::sum);
        }
        for (Accumulator a : sorted) {
            Integer tb = a.entry.getTiebreakOrder();
            if (orderFreq.getOrDefault(tb, 0L) > 1) {
                unresolvedTies.put(a.entry.getEntrantId(), firstByOrder.computeIfAbsent(tb, kOrder -> a.entry.getEntrantId()));
                reasons.put(a.entry.getEntrantId(), "UNRESOLVED_TIE");
            } else {
                reasons.put(a.entry.getEntrantId(), "MANUAL_TIEBREAK");
            }
            ordered.add(a);
        }
    }

    private static List<List<Accumulator>> partitionDesc(List<Accumulator> list,
                                                         java.util.function.ToDoubleFunction<Accumulator> metric) {
        List<Accumulator> sorted = new ArrayList<>(list);
        sorted.sort((a, b) -> Double.compare(metric.applyAsDouble(b), metric.applyAsDouble(a)));
        List<List<Accumulator>> groups = new ArrayList<>();
        for (Accumulator a : sorted) {
            double val = metric.applyAsDouble(a);
            if (groups.isEmpty()) {
                groups.add(new ArrayList<>(List.of(a)));
            } else {
                List<Accumulator> last = groups.get(groups.size() - 1);
                double lastVal = metric.applyAsDouble(last.get(0));
                if (Math.abs(val - lastVal) < 1e-6) {
                    last.add(a);
                } else {
                    groups.add(new ArrayList<>(List.of(a)));
                }
            }
        }
        return groups;
    }

    static boolean isCloseMatch(BracketMatch m, int defaultBo) {
        if (m.getStatus() != com.tourneymanager.bracket.MatchStatus.COMPLETED) {
            return false;
        }
        int bo = m.getBestOf() == null || m.getBestOf() <= 0 ? defaultBo : m.getBestOf();
        int needed = bo / 2 + 1;
        int s1 = nz(m.getEntrant1Score());
        int s2 = nz(m.getEntrant2Score());
        return Math.max(s1, s2) == needed && Math.abs(s1 - s2) == 1;
    }

    private static int nz(Integer v) {
        return v == null ? 0 : v;
    }
}
