package com.tourneymanager.prelim;

import com.tourneymanager.bracket.BracketMatch;

import java.util.*;

/**
 * Unified Swiss standings calculator supporting CS Major WIN_LOSS_BUCKET (3W/3L)
 * and MP5 S21 FIXED_ROUNDS modes with the 6-tier Buchholz / Sonneborn-Berger ranking.
 */
public final class SwissStandingsCalculator {
    private SwissStandingsCalculator() {
    }

    public record SwissStandingRow(long entrantId, int initialSeed, int rank, SwissEntrantStatus status,
                                   String record, int wins, int losses, int byes, int mapsWon, int mapsLost,
                                   int mapDiff, int buchholzScore, int sbScore, Integer bestDefeatedOppRank,
                                   Integer bestOppRank, QualificationZone zone, Integer tiebreakOrder,
                                   Long tieGroup) implements QualificationTie {
    }

    private static final class Accumulator {
        final SwissEntry entry;
        int wins;
        int losses;
        int byes;
        int mapsWon;
        int mapsLost;
        final List<Long> allOpponents = new ArrayList<>();
        final List<Long> defeatedOpponents = new ArrayList<>();
        SwissEntrantStatus status = SwissEntrantStatus.ACTIVE;
        int buchholz;
        int sb;
        int baseRank;
        int bestDefeatedOppRank = Integer.MAX_VALUE;
        int bestOppRank = Integer.MAX_VALUE;

        Accumulator(SwissEntry entry) {
            this.entry = entry;
        }

        int mapDiff() {
            return mapsWon - mapsLost;
        }

        int statusOrder() {
            return switch (status) {
                case ADVANCED -> 0;
                case ACTIVE -> 1;
                case ELIMINATED -> 2;
            };
        }
    }

    public static List<SwissStandingRow> compute(SwissStageConfig config,
                                                 List<SwissEntry> entries,
                                                 List<BracketMatch> swissMatches) {
        Map<Long, Accumulator> accMap = new LinkedHashMap<>();
        for (SwissEntry e : entries) {
            accMap.put(e.getEntrantId(), new Accumulator(e));
        }

        for (BracketMatch m : swissMatches) {
            if (!m.getStatus().terminal()) {
                continue;
            }
            Long e1 = m.getEntrant1Id();
            Long e2 = m.getEntrant2Id();
            boolean bye1 = Boolean.TRUE.equals(m.getSlot1Bye());
            boolean bye2 = Boolean.TRUE.equals(m.getSlot2Bye());
            if ((bye1 || bye2) && m.getWinnerEntrantId() != null) {
                Accumulator w = accMap.get(m.getWinnerEntrantId());
                if (w != null) {
                    w.wins++;
                    w.byes++;
                }
                continue;
            }
            if (e1 == null || e2 == null || m.getWinnerEntrantId() == null) {
                continue;
            }
            Accumulator a = accMap.get(e1);
            Accumulator b = accMap.get(e2);
            if (a == null || b == null) {
                continue;
            }
            int s1 = nz(m.getEntrant1Score());
            int s2 = nz(m.getEntrant2Score());
            a.mapsWon += s1;
            a.mapsLost += s2;
            b.mapsWon += s2;
            b.mapsLost += s1;
            a.allOpponents.add(e2);
            b.allOpponents.add(e1);
            if (m.getWinnerEntrantId().equals(e1)) {
                a.wins++;
                b.losses++;
                a.defeatedOpponents.add(e2);
            } else {
                b.wins++;
                a.losses++;
                b.defeatedOpponents.add(e1);
            }
        }

        boolean bucketMode = config.getMode() == SwissMode.WIN_LOSS_BUCKET;
        for (Accumulator a : accMap.values()) {
            if (bucketMode) {
                if (a.wins >= config.getWinsToAdvance()) {
                    a.status = SwissEntrantStatus.ADVANCED;
                } else if (a.losses >= config.getLossesToEliminate()) {
                    a.status = SwissEntrantStatus.ELIMINATED;
                } else {
                    a.status = SwissEntrantStatus.ACTIVE;
                }
            } else {
                a.status = SwissEntrantStatus.ACTIVE;
            }
        }

        // Compute Buchholz and Sonneborn-Berger
        for (Accumulator a : accMap.values()) {
            int bh = 0;
            for (Long oppId : a.allOpponents) {
                Accumulator opp = accMap.get(oppId);
                if (opp != null) {
                    bh += opp.wins;
                }
            }
            int sb = 0;
            for (Long oppId : a.defeatedOpponents) {
                Accumulator opp = accMap.get(oppId);
                if (opp != null) {
                    sb += opp.wins;
                }
            }
            a.buchholz = bh;
            a.sb = sb;
        }

        Comparator<Accumulator> baseCmp = (a, b) -> {
            if (bucketMode) {
                int c = Integer.compare(a.statusOrder(), b.statusOrder());
                if (c != 0) return c;
            }
            int c = Integer.compare(b.wins, a.wins);
            if (c != 0) return c;
            if (bucketMode) {
                c = Integer.compare(a.losses, b.losses);
                if (c != 0) return c;
            }
            c = Integer.compare(b.buchholz, a.buchholz);
            if (c != 0) return c;
            return Integer.compare(b.sb, a.sb);
        };

        List<Accumulator> baseSorted = new ArrayList<>(accMap.values());
        baseSorted.sort(baseCmp);
        for (int i = 0; i < baseSorted.size(); i++) {
            if (i > 0 && baseCmp.compare(baseSorted.get(i - 1), baseSorted.get(i)) == 0) {
                baseSorted.get(i).baseRank = baseSorted.get(i - 1).baseRank;
            } else {
                baseSorted.get(i).baseRank = i + 1;
            }
        }

        // Compute best defeated opponent rank & best opponent rank (tiers 4 & 5)
        for (Accumulator a : accMap.values()) {
            for (Long oppId : a.defeatedOpponents) {
                Accumulator opp = accMap.get(oppId);
                if (opp != null) {
                    a.bestDefeatedOppRank = Math.min(a.bestDefeatedOppRank, opp.baseRank);
                }
            }
            for (Long oppId : a.allOpponents) {
                Accumulator opp = accMap.get(oppId);
                if (opp != null) {
                    a.bestOppRank = Math.min(a.bestOppRank, opp.baseRank);
                }
            }
        }

        Comparator<Accumulator> beforeTiebreak = baseCmp
                .thenComparingInt(a -> a.bestDefeatedOppRank)
                .thenComparingInt(a -> a.bestOppRank)
                .thenComparing((a, b) -> Integer.compare(b.mapDiff(), a.mapDiff()));

        Comparator<Accumulator> fullCmp = beforeTiebreak
                .thenComparing(a -> a.entry.getTiebreakOrder(), Comparator.nullsLast(Integer::compareTo))
                .thenComparingInt(a -> a.entry.getInitialSeed())
                .thenComparingLong(a -> a.entry.getEntrantId());

        List<Accumulator> finalSorted = new ArrayList<>(accMap.values());
        finalSorted.sort(fullCmp);

        // Detect unresolved ties (equal across all tiers, including the manual order)
        Map<Long, Long> tiedIds = new HashMap<>();
        int i = 0;
        while (i < finalSorted.size()) {
            int j = i + 1;
            while (j < finalSorted.size() && beforeTiebreak.compare(finalSorted.get(i), finalSorted.get(j)) == 0) {
                j++;
            }
            if (j - i > 1) {
                Map<Integer, Long> firstByOrder = new HashMap<>();
                Map<Integer, Long> freq = new HashMap<>();
                for (int k = i; k < j; k++) {
                    freq.merge(finalSorted.get(k).entry.getTiebreakOrder(), 1L, Long::sum);
                }
                for (int k = i; k < j; k++) {
                    Accumulator a = finalSorted.get(k);
                    Integer tb = a.entry.getTiebreakOrder();
                    if (freq.getOrDefault(tb, 0L) > 1) {
                        tiedIds.put(a.entry.getEntrantId(), firstByOrder.computeIfAbsent(tb, kOrder -> a.entry.getEntrantId()));
                    }
                }
            }
            i = j;
        }

        List<SwissStandingRow> rows = new ArrayList<>();
        for (int idx = 0; idx < finalSorted.size(); idx++) {
            Accumulator a = finalSorted.get(idx);
            int rank = idx + 1;
            QualificationZone zone;
            if (bucketMode && a.status == SwissEntrantStatus.ELIMINATED) {
                zone = QualificationZone.OUT;
            } else if (rank <= config.getAdvanceWbCount()) {
                zone = QualificationZone.WB;
            } else if (rank <= config.getAdvanceWbCount() + config.getAdvanceLbCount()) {
                zone = QualificationZone.LB;
            } else {
                zone = QualificationZone.OUT;
            }
            rows.add(new SwissStandingRow(
                    a.entry.getEntrantId(),
                    a.entry.getInitialSeed(),
                    rank,
                    a.status,
                    a.wins + "-" + a.losses,
                    a.wins,
                    a.losses,
                    a.byes,
                    a.mapsWon,
                    a.mapsLost,
                    a.mapDiff(),
                    a.buchholz,
                    a.sb,
                    a.bestDefeatedOppRank == Integer.MAX_VALUE ? null : a.bestDefeatedOppRank,
                    a.bestOppRank == Integer.MAX_VALUE ? null : a.bestOppRank,
                    zone,
                    a.entry.getTiebreakOrder(),
                    tiedIds.get(a.entry.getEntrantId())
            ));
        }
        return rows;
    }

    private static int nz(Integer v) {
        return v == null ? 0 : v;
    }
}
