package com.tourneymanager.icpc;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.*;

/**
 * Pure deterministic ACM-ICPC scoreboard engine for osu! team marathons.
 *
 * <p>Semantics:
 * <ul>
 *   <li>Pass threshold (default 500,000): distinct teammates reaching {@code >= passScoreThreshold} count toward
 *       {@code solversRequired} (default 2). Duplicate passes by the same player are redundant.</li>
 *   <li>Penalty threshold (default 400,000): attempts strictly below {@code penaltyScoreThreshold} before the team
 *       solves the problem add {@code wrongAttemptPenaltyMinutes} (default 15). Attempts in
 *       {@code [penaltyScoreThreshold, passScoreThreshold)} are safe near-misses (0 penalty).</li>
 *   <li>Penalty only applies to solved problems: {@code solveMinute + wrongAttempts * wrongAttemptPenaltyMinutes}.</li>
 *   <li>Violations, out-of-window plays, and voided attempts never alter scores or penalties.</li>
 *   <li>First Blood goes to the earliest visible solve per problem.</li>
 *   <li>During scoreboard freeze (when {@code now >= freezeStartAt} and not yet unfrozen), public views mask
 *       attempts at or after {@code freezeStartAt} as {@code FROZEN_PENDING} / {@code FROZEN}.</li>
 * </ul>
 */
public final class IcpcScoringEngine {
    private IcpcScoringEngine() {
    }

    public record TeamInput(long entrantId, String displayName, String tag, int memberCount) {
    }

    public record PlayerPass(long playerOsuUserId, String playerUsername, long score,
                             int elapsedMinutes, LocalDateTime attemptedAt) {
    }

    public record CellResult(
            long problemId, String problemCode, IcpcCellStatus cellStatus,
            boolean solved, boolean firstBlood,
            Integer solveMinute, int penaltyMinutes,
            int passCount, int wrongAttempts, int nearMissAttempts, int pendingFrozenCount,
            List<PlayerPass> passes
    ) {
    }

    public record TeamStanding(
            int rank, boolean tied, long entrantId, String displayName, String tag, int memberCount,
            int solvedCount, int totalPenaltyMinutes, int lastSolveMinute,
            int totalWrongAttempts, int totalNearMissAttempts, int pendingFrozenCount, int violationCount,
            List<CellResult> cells
    ) {
    }

    public record EvaluatedAttempt(
            IcpcAttempt attempt, IcpcAttemptOutcome outcome, int elapsedMinutes, boolean masked
    ) {
    }

    public record ProblemStats(
            long problemId, String code, int solvedCount, int attemptedTeams,
            int wrongAttempts, int nearMissAttempts, int pendingFrozenCount,
            Long firstBloodEntrantId, String firstBloodTeamName, Integer firstBloodMinute
    ) {
    }

    public record ScoreboardResult(
            LocalDateTime freezeStartAt, boolean scoreboardFrozen, boolean showingFrozenTruth,
            List<TeamStanding> standings, List<ProblemStats> problemStats,
            Map<Long, EvaluatedAttempt> evaluatedById, List<EvaluatedAttempt> evaluatedAttempts
    ) {
    }

    private static final class CellState {
        final IcpcProblem problem;
        final Map<Long, PlayerPass> passesByPlayer = new LinkedHashMap<>();
        boolean solved;
        boolean firstBlood;
        LocalDateTime solvedAt;
        long solveAttemptId = Long.MAX_VALUE;
        Integer solveMinute;
        int penaltyMinutes;
        int wrongAttempts;
        int nearMissAttempts;
        int pendingFrozenCount;

        CellState(IcpcProblem problem) {
            this.problem = problem;
        }
    }

    public static LocalDateTime freezeStartAt(IcpcConfig cfg) {
        int freezeMin = cfg.getFreezeMinutesBeforeEnd() == null ? 0 : cfg.getFreezeMinutesBeforeEnd();
        if (freezeMin <= 0 || cfg.getContestEndAt() == null) {
            return null;
        }
        return cfg.getContestEndAt().minusMinutes(freezeMin);
    }

    public static boolean isFrozen(IcpcConfig cfg, LocalDateTime now) {
        LocalDateTime freezeStart = freezeStartAt(cfg);
        if (freezeStart == null || Boolean.TRUE.equals(cfg.getScoreboardUnfrozen())) {
            return false;
        }
        if (cfg.getStatus() == IcpcStatus.SETUP) {
            return false;
        }
        return !now.isBefore(freezeStart);
    }

    public static ScoreboardResult compute(
            IcpcConfig cfg,
            List<IcpcProblem> problems,
            List<TeamInput> teams,
            List<IcpcAttempt> attempts,
            LocalDateTime now,
            boolean revealFrozen
    ) {
        LocalDateTime effectiveNow = now == null ? LocalDateTime.now() : now;
        LocalDateTime freezeStart = freezeStartAt(cfg);
        boolean scoreboardFrozen = isFrozen(cfg, effectiveNow);
        boolean maskFrozen = scoreboardFrozen && !revealFrozen;
        boolean showingFrozenTruth = scoreboardFrozen && revealFrozen;

        long passThreshold = cfg.getPassScoreThreshold();
        long penaltyThreshold = cfg.getPenaltyScoreThreshold();
        int wrongPenaltyMin = cfg.getWrongAttemptPenaltyMinutes();
        int solversRequired = cfg.getSolversRequired();
        LocalDateTime contestStart = cfg.getContestStartAt();

        List<IcpcProblem> orderedProblems = problems.stream()
                .sorted(Comparator.comparingInt(IcpcProblem::getSortOrder).thenComparingLong(IcpcProblem::getId))
                .toList();
        Map<Long, IcpcProblem> problemById = new HashMap<>();
        for (IcpcProblem p : orderedProblems) {
            problemById.put(p.getId(), p);
        }

        Map<Long, TeamInput> teamById = new LinkedHashMap<>();
        Map<Long, Map<Long, CellState>> cellsByTeam = new LinkedHashMap<>();
        Map<Long, Integer> violationsByTeam = new HashMap<>();
        for (TeamInput team : teams) {
            teamById.put(team.entrantId(), team);
            Map<Long, CellState> map = new LinkedHashMap<>();
            for (IcpcProblem p : orderedProblems) {
                map.put(p.getId(), new CellState(p));
            }
            cellsByTeam.put(team.entrantId(), map);
            violationsByTeam.put(team.entrantId(), 0);
        }

        List<IcpcAttempt> sortedAttempts = attempts.stream()
                .sorted(Comparator.comparing(IcpcAttempt::getAttemptedAt)
                        .thenComparing(a -> a.getId() == null ? 0L : a.getId()))
                .toList();

        List<EvaluatedAttempt> evaluatedList = new ArrayList<>(sortedAttempts.size());
        Map<Long, EvaluatedAttempt> evaluatedById = new HashMap<>();

        for (IcpcAttempt attempt : sortedAttempts) {
            Map<Long, CellState> teamCells = cellsByTeam.get(attempt.getEntrantId());
            if (teamCells == null || !problemById.containsKey(attempt.getProblemId())) {
                continue;
            }
            CellState cell = teamCells.get(attempt.getProblemId());
            int elapsed = contestStart == null
                    ? 0
                    : (int) Math.max(0L, Duration.between(contestStart, attempt.getAttemptedAt()).toMinutes());

            boolean masked = maskFrozen && !attempt.getAttemptedAt().isBefore(freezeStart);
            IcpcAttemptStatus status = attempt.getStatus();
            if (status != IcpcAttemptStatus.VALID) {
                if (status == IcpcAttemptStatus.VIOLATION_MULTI_PLAYER) {
                    violationsByTeam.merge(attempt.getEntrantId(), 1, Integer::sum);
                }
                IcpcAttemptOutcome outcome = switch (status) {
                    case VIOLATION_MULTI_PLAYER -> IcpcAttemptOutcome.VIOLATION_MULTI_PLAYER;
                    case OUT_OF_WINDOW -> IcpcAttemptOutcome.OUT_OF_WINDOW;
                    case VOID -> IcpcAttemptOutcome.VOID;
                    case VALID -> throw new IllegalStateException();
                };
                EvaluatedAttempt ev = new EvaluatedAttempt(attempt, outcome, elapsed, masked);
                evaluatedList.add(ev);
                if (attempt.getId() != null) evaluatedById.put(attempt.getId(), ev);
                continue;
            }

            if (masked) {
                if (!cell.solved) {
                    cell.pendingFrozenCount++;
                }
                EvaluatedAttempt ev = new EvaluatedAttempt(attempt, IcpcAttemptOutcome.FROZEN, elapsed, true);
                evaluatedList.add(ev);
                if (attempt.getId() != null) evaluatedById.put(attempt.getId(), ev);
                continue;
            }

            IcpcAttemptOutcome outcome;
            if (cell.solved || cell.passesByPlayer.containsKey(attempt.getPlayerOsuUserId())) {
                outcome = IcpcAttemptOutcome.REDUNDANT;
            } else if (attempt.getScore() >= passThreshold) {
                outcome = IcpcAttemptOutcome.PASS;
                cell.passesByPlayer.put(attempt.getPlayerOsuUserId(), new PlayerPass(
                        attempt.getPlayerOsuUserId(), attempt.getPlayerUsername(),
                        attempt.getScore(), elapsed, attempt.getAttemptedAt()));
                if (cell.passesByPlayer.size() >= solversRequired) {
                    cell.solved = true;
                    cell.solvedAt = attempt.getAttemptedAt();
                    cell.solveAttemptId = attempt.getId() == null ? 0L : attempt.getId();
                    cell.solveMinute = elapsed;
                    cell.penaltyMinutes = elapsed + cell.wrongAttempts * wrongPenaltyMin;
                }
            } else if (attempt.getScore() < penaltyThreshold) {
                outcome = IcpcAttemptOutcome.FAILED_PENALTY;
                cell.wrongAttempts++;
            } else {
                outcome = IcpcAttemptOutcome.NEAR_MISS;
                cell.nearMissAttempts++;
            }

            EvaluatedAttempt ev = new EvaluatedAttempt(attempt, outcome, elapsed, masked);
            evaluatedList.add(ev);
            if (attempt.getId() != null) evaluatedById.put(attempt.getId(), ev);
        }

        // First Blood per problem (earliest solvedAt, then attemptId, then entrantId).
        Map<Long, Long> firstBloodEntrantByProblem = new HashMap<>();
        Map<Long, Integer> firstBloodMinuteByProblem = new HashMap<>();
        for (IcpcProblem problem : orderedProblems) {
            long bestEntrant = -1L;
            CellState bestCell = null;
            for (TeamInput team : teams) {
                CellState cell = cellsByTeam.get(team.entrantId()).get(problem.getId());
                if (!cell.solved) continue;
                if (bestCell == null || isEarlierSolve(cell, team.entrantId(), bestCell, bestEntrant)) {
                    bestCell = cell;
                    bestEntrant = team.entrantId();
                }
            }
            if (bestCell != null) {
                bestCell.firstBlood = true;
                firstBloodEntrantByProblem.put(problem.getId(), bestEntrant);
                firstBloodMinuteByProblem.put(problem.getId(), bestCell.solveMinute);
            }
        }

        // Build problem stats.
        List<ProblemStats> problemStats = new ArrayList<>(orderedProblems.size());
        for (IcpcProblem problem : orderedProblems) {
            int solvedCount = 0;
            int attemptedTeams = 0;
            int wrongSum = 0;
            int nearMissSum = 0;
            int frozenSum = 0;
            for (TeamInput team : teams) {
                CellState c = cellsByTeam.get(team.entrantId()).get(problem.getId());
                if (c.solved) solvedCount++;
                if (c.solved || !c.passesByPlayer.isEmpty() || c.wrongAttempts > 0
                        || c.nearMissAttempts > 0 || c.pendingFrozenCount > 0) {
                    attemptedTeams++;
                }
                wrongSum += c.wrongAttempts;
                nearMissSum += c.nearMissAttempts;
                frozenSum += c.pendingFrozenCount;
            }
            Long fbId = firstBloodEntrantByProblem.get(problem.getId());
            String fbName = fbId == null ? null : teamById.get(fbId).displayName();
            Integer fbMin = firstBloodMinuteByProblem.get(problem.getId());
            problemStats.add(new ProblemStats(problem.getId(), problem.getCode(),
                    solvedCount, attemptedTeams, wrongSum, nearMissSum, frozenSum, fbId, fbName, fbMin));
        }

        // Build raw standings before rank assignment.
        List<TeamStanding> rawStandings = new ArrayList<>(teams.size());
        for (TeamInput team : teams) {
            Map<Long, CellState> map = cellsByTeam.get(team.entrantId());
            int solvedCount = 0;
            int totalPenalty = 0;
            int lastSolve = 0;
            int totalWrong = 0;
            int totalNearMiss = 0;
            int totalFrozen = 0;
            List<CellResult> cellResults = new ArrayList<>(orderedProblems.size());
            for (IcpcProblem problem : orderedProblems) {
                CellState c = map.get(problem.getId());
                IcpcCellStatus status = resolveCellStatus(c);
                if (c.solved) {
                    solvedCount++;
                    totalPenalty += c.penaltyMinutes;
                    if (c.solveMinute != null && c.solveMinute > lastSolve) {
                        lastSolve = c.solveMinute;
                    }
                }
                totalWrong += c.wrongAttempts;
                totalNearMiss += c.nearMissAttempts;
                totalFrozen += c.pendingFrozenCount;
                cellResults.add(new CellResult(
                        problem.getId(), problem.getCode(), status,
                        c.solved, c.firstBlood, c.solveMinute,
                        c.solved ? c.penaltyMinutes : 0,
                        c.passesByPlayer.size(), c.wrongAttempts, c.nearMissAttempts, c.pendingFrozenCount,
                        List.copyOf(c.passesByPlayer.values())));
            }
            rawStandings.add(new TeamStanding(
                    0, false, team.entrantId(), team.displayName(), team.tag(), team.memberCount(),
                    solvedCount, totalPenalty, lastSolve,
                    totalWrong, totalNearMiss, totalFrozen,
                    violationsByTeam.getOrDefault(team.entrantId(), 0),
                    List.copyOf(cellResults)));
        }

        rawStandings.sort(Comparator.comparingInt(TeamStanding::solvedCount).reversed()
                .thenComparingInt(TeamStanding::totalPenaltyMinutes)
                .thenComparingInt(TeamStanding::lastSolveMinute)
                .thenComparingLong(TeamStanding::entrantId));

        List<TeamStanding> ranked = new ArrayList<>(rawStandings.size());
        for (int i = 0; i < rawStandings.size(); i++) {
            TeamStanding cur = rawStandings.get(i);
            boolean tiedPrev = i > 0 && sameRankKey(cur, rawStandings.get(i - 1));
            boolean tiedNext = i + 1 < rawStandings.size() && sameRankKey(cur, rawStandings.get(i + 1));
            int rank = tiedPrev ? ranked.get(i - 1).rank() : i + 1;
            ranked.add(new TeamStanding(
                    rank, tiedPrev || tiedNext, cur.entrantId(), cur.displayName(), cur.tag(), cur.memberCount(),
                    cur.solvedCount(), cur.totalPenaltyMinutes(), cur.lastSolveMinute(),
                    cur.totalWrongAttempts(), cur.totalNearMissAttempts(), cur.pendingFrozenCount(),
                    cur.violationCount(), cur.cells()));
        }

        return new ScoreboardResult(freezeStart, scoreboardFrozen, showingFrozenTruth,
                List.copyOf(ranked), List.copyOf(problemStats),
                Collections.unmodifiableMap(evaluatedById), List.copyOf(evaluatedList));
    }

    private static boolean isEarlierSolve(CellState a, long aEntrant, CellState b, long bEntrant) {
        int cmp = a.solvedAt.compareTo(b.solvedAt);
        if (cmp != 0) return cmp < 0;
        cmp = Long.compare(a.solveAttemptId, b.solveAttemptId);
        if (cmp != 0) return cmp < 0;
        return Long.compare(aEntrant, bEntrant) < 0;
    }

    private static IcpcCellStatus resolveCellStatus(CellState c) {
        if (c.firstBlood) return IcpcCellStatus.FIRST_BLOOD;
        if (c.solved) return IcpcCellStatus.SOLVED;
        if (c.pendingFrozenCount > 0) return IcpcCellStatus.FROZEN_PENDING;
        if (!c.passesByPlayer.isEmpty()) return IcpcCellStatus.PARTIAL;
        if (c.wrongAttempts > 0 || c.nearMissAttempts > 0) return IcpcCellStatus.ATTEMPTED;
        return IcpcCellStatus.UNATTEMPTED;
    }

    private static boolean sameRankKey(TeamStanding a, TeamStanding b) {
        return a.solvedCount() == b.solvedCount()
                && a.totalPenaltyMinutes() == b.totalPenaltyMinutes()
                && a.lastSolveMinute() == b.lastSolveMinute();
    }
}
