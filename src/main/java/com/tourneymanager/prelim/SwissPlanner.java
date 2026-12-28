package com.tourneymanager.prelim;

import com.tourneymanager.bracket.BracketMatch;
import com.tourneymanager.mappool.StageType;
import com.tourneymanager.prelim.SwissStandingsCalculator.SwissStandingRow;
import org.jgrapht.alg.matching.blossom.v5.KolmogorovWeightedPerfectMatching;
import org.jgrapht.alg.matching.blossom.v5.ObjectiveSense;
import org.jgrapht.graph.DefaultWeightedEdge;
import org.jgrapht.graph.SimpleWeightedGraph;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IntSummaryStatistics;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Seeded opening round, then minimum-cost perfect matching over the entire active field. */
public final class SwissPlanner {
    public static final int MAX_ENTRANTS = 256;
    // A round has fewer than MAX_ENTRANTS pairs, each with a rank penalty below MAX_ENTRANTS.
    // Thus their sum is below one bye-rank step, which in turn cannot outweigh a single win.
    private static final double RANK_SCALE = (double) MAX_ENTRANTS * MAX_ENTRANTS * MAX_ENTRANTS;

    private SwissPlanner() {
    }

    public record PlannedSwissMatch(int roundNumber, int matchNumber, String swissBucket, StageType stageType,
                                    Long entrant1Id, Long entrant2Id, boolean slot2Bye, boolean rematch) {
    }

    private record Pair(int first, int second) {}

    public static List<PlannedSwissMatch> pairRound(SwissStageConfig config, int roundNumber,
                                                    List<SwissStandingRow> standings, List<BracketMatch> priorMatches) {
        if (standings.size() > MAX_ENTRANTS) {
            throw new IllegalArgumentException("Swiss field exceeds " + MAX_ENTRANTS + " entrants");
        }
        List<SwissStandingRow> active = standings.stream()
                .filter(s -> config.getMode() == SwissMode.FIXED_ROUNDS || s.status() == SwissEntrantStatus.ACTIVE)
                .sorted(Comparator.comparingInt(SwissStandingRow::rank).thenComparingLong(SwissStandingRow::entrantId))
                .toList();
        if (active.isEmpty()) return List.of();

        Map<Long, Set<Long>> played = new HashMap<>();
        Set<Long> hadBye = new HashSet<>();
        for (BracketMatch m : priorMatches) {
            if (!m.getStatus().terminal()) continue;
            if (Boolean.TRUE.equals(m.getSlot1Bye()) || Boolean.TRUE.equals(m.getSlot2Bye())) {
                if (m.getWinnerEntrantId() != null) hadBye.add(m.getWinnerEntrantId());
            } else if (m.getEntrant1Id() != null && m.getEntrant2Id() != null) {
                played.computeIfAbsent(m.getEntrant1Id(), k -> new HashSet<>()).add(m.getEntrant2Id());
                played.computeIfAbsent(m.getEntrant2Id(), k -> new HashSet<>()).add(m.getEntrant1Id());
            }
        }

        int n = active.size();
        List<Pair> pairs = roundNumber == 1 && priorMatches.isEmpty()
                ? openingPairs(n, config.getMode()) : optimalPairs(active, played, hadBye);
        StageType stage = roundNumber <= config.getPool1UntilRound() ? StageType.SWISS_1 : StageType.SWISS_2;
        List<PlannedSwissMatch> result = new ArrayList<>();
        for (Pair pair : pairs) {
            SwissStandingRow a = active.get(pair.first());
            SwissStandingRow b = pair.second() == n ? null : active.get(pair.second());
            String bucket = b == null || a.record().equals(b.record()) ? a.record() : a.record() + "/" + b.record();
            boolean repeat = b != null && played.getOrDefault(a.entrantId(), Set.of()).contains(b.entrantId());
            result.add(new PlannedSwissMatch(roundNumber, result.size() + 1, bucket, stage, a.entrantId(),
                    b == null ? null : b.entrantId(), b == null, repeat));
        }
        return result;
    }

    private static List<Pair> openingPairs(int n, SwissMode mode) {
        int half = n / 2;
        List<Pair> pairs = new ArrayList<>();
        for (int i = 0; i < half; i++) {
            int opponent = mode == SwissMode.WIN_LOSS_BUCKET ? half + i : 2 * half - 1 - i;
            pairs.add(new Pair(i, opponent));
        }
        if (n % 2 == 1) pairs.add(new Pair(n - 1, n));
        return pairs;
    }

    private static List<Pair> optimalPairs(List<SwissStandingRow> rows, Map<Long, Set<Long>> played, Set<Long> hadBye) {
        int n = rows.size();
        int matches = n / 2;
        int maxWins = rows.stream().mapToInt(SwissStandingRow::wins).max().orElseThrow();
        int minWins = rows.stream().mapToInt(SwissStandingRow::wins).min().orElseThrow();

        // Each unit outweighs the entire round's possible cost in all lower tiers.
        // Minimize repeats, gaps > 1, cross-record matches, then total win gap.
        long crossRecord = (long) matches * (maxWins - minWins) + 1;
        long wideGap = (matches + 1L) * crossRecord;
        long repeat = (matches + 1L) * wideGap;

        Map<String, IntSummaryStatistics> positions = new HashMap<>();
        for (int i = 0; i < n; i++) {
            positions.computeIfAbsent(rows.get(i).record(), key -> new IntSummaryStatistics()).accept(i);
        }
        var graph = new SimpleWeightedGraph<Integer, DefaultWeightedEdge>(DefaultWeightedEdge.class);
        for (int i = 0; i < n; i++) graph.addVertex(i);
        for (int i = 0; i < n; i++) {
            SwissStandingRow a = rows.get(i);
            IntSummaryStatistics group = positions.get(a.record());
            int mirror = group.getMin() + group.getMax() - i;
            Set<Long> opponents = played.getOrDefault(a.entrantId(), Set.of());
            for (int j = i + 1; j < n; j++) {
                SwissStandingRow b = rows.get(j);
                int gap = Math.abs(a.wins() - b.wins());
                long cost = gap;
                boolean same = a.record().equals(b.record());
                if (!same) cost += crossRecord;
                if (gap > 1) cost += wideGap;
                if (opponents.contains(b.entrantId())) cost += repeat;
                // Prefer high vs low within a record and nearby ranks across record boundaries.
                int rankPenalty = same ? Math.abs(j - mirror) : j - i;
                graph.setEdgeWeight(graph.addEdge(i, j), cost + rankPenalty / RANK_SCALE);
            }
        }

        if (n % 2 == 1) {
            graph.addVertex(n);
            boolean allHadBye = rows.stream().allMatch(row -> hadBye.contains(row.entrantId()));
            for (int i = 0; i < n; i++) {
                if (allHadBye || !hadBye.contains(rows.get(i).entrantId())) {
                    // Exactly one bye edge; its fractional cost only breaks ties toward the lowest rank.
                    graph.setEdgeWeight(graph.addEdge(i, n), (n - 1 - i) / (double) MAX_ENTRANTS);
                }
            }
        }

        // All real pairs are present and there is always an eligible bye, so a perfect matching exists.
        var matching = new KolmogorovWeightedPerfectMatching<>(graph, ObjectiveSense.MINIMIZE).getMatching();
        if (!matching.isPerfect()) throw new IllegalStateException("Incomplete Swiss pairing");
        return matching.getEdges().stream()
                .map(edge -> new Pair(graph.getEdgeSource(edge), graph.getEdgeTarget(edge)))
                .sorted(Comparator.comparing((Pair pair) -> pair.second() == n).thenComparingInt(Pair::first))
                .toList();
    }
}
