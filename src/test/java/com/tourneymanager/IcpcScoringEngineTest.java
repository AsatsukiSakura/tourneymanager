package com.tourneymanager;

import com.tourneymanager.icpc.*;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class IcpcScoringEngineTest {
    private static final LocalDateTime START = LocalDateTime.of(2026, 12, 29, 20, 0, 0);

    private static IcpcConfig defaultConfig() {
        IcpcConfig cfg = new IcpcConfig();
        cfg.setTournamentId(1L);
        cfg.setStatus(IcpcStatus.LIVE);
        cfg.setContestStartAt(START);
        cfg.setContestEndAt(START.plusMinutes(180));
        cfg.setDurationMinutes(180);
        cfg.setSolversRequired(2);
        cfg.setPassScoreThreshold(500_000L);
        cfg.setPenaltyScoreThreshold(400_000L);
        cfg.setWrongAttemptPenaltyMinutes(15);
        cfg.setMaxSimultaneousPlayers(1);
        cfg.setFreezeMinutesBeforeEnd(60);
        cfg.setProblemsPublished(true);
        cfg.setScoreboardUnfrozen(false);
        return cfg;
    }

    private static IcpcProblem problem(long id, String code, int order) {
        IcpcProblem p = new IcpcProblem();
        p.setId(id);
        p.setTournamentId(1L);
        p.setCode(code);
        p.setSortOrder(order);
        p.setBeatmapId(100_000L + id);
        return p;
    }

    private static IcpcAttempt attempt(long id, long entrantId, long problemId, long osuId,
                                       long score, int minutesAfterStart, IcpcAttemptStatus status) {
        IcpcAttempt a = new IcpcAttempt();
        a.setId(id);
        a.setTournamentId(1L);
        a.setEntrantId(entrantId);
        a.setProblemId(problemId);
        a.setPlayerOsuUserId(osuId);
        a.setPlayerUsername("P" + osuId);
        a.setScore(score);
        a.setAttemptedAt(START.plusMinutes(minutesAfterStart));
        a.setStatus(status);
        a.setSource(IcpcAttemptSource.MANUAL);
        return a;
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.EnumSource(IcpcAttemptStatus.class)
    void visibilityIsIndependentOfValidity(IcpcAttemptStatus status) {
        var cfg = defaultConfig();
        cfg.setStatus(IcpcStatus.COMPLETED);
        var before = attempt(1, 10, 1, 101, 620000, 120, status);
        before.setAttemptedAt(before.getAttemptedAt().minusSeconds(1));
        var input = List.of(before, attempt(2, 10, 1, 101, 620000, 120, status),
                attempt(3, 10, 1, 101, 620000, 190, status));
        var teams = List.of(new IcpcScoringEngine.TeamInput(10, "A", "AA", 3));
        var problems = List.of(problem(1, "A", 1));
        var now = START.plusMinutes(200);
        assertThat(IcpcScoringEngine.compute(cfg, problems, teams, input, now, false).evaluatedAttempts())
                .extracting(IcpcScoringEngine.EvaluatedAttempt::masked).containsExactly(false, true, true);
        cfg.setScoreboardUnfrozen(true);
        assertThat(IcpcScoringEngine.compute(cfg, problems, teams, input, now, false).evaluatedAttempts())
                .noneMatch(IcpcScoringEngine.EvaluatedAttempt::masked);
    }

    @Test
    void computesSafeMissPenaltyFirstBloodAndRedundantPasses() {
        IcpcConfig cfg = defaultConfig();
        List<IcpcProblem> problems = List.of(problem(1, "A", 1), problem(2, "B", 2));
        List<IcpcScoringEngine.TeamInput> teams = List.of(
                new IcpcScoringEngine.TeamInput(10, "Alpha", "ALP", 3),
                new IcpcScoringEngine.TeamInput(20, "Beta", "BET", 3));

        List<IcpcAttempt> attempts = List.of(
                // Alpha on A: 1 failed (<400k -> +15m), 1 safe near-miss (450k -> 0m), P1 pass (20m),
                // P1 duplicate pass (redundant), P2 pass (35m) -> solved at 35m, penalty = 35 + 15 = 50m (First Blood!)
                attempt(1, 10, 1, 101, 399_999, 5, IcpcAttemptStatus.VALID),
                attempt(2, 10, 1, 101, 400_000, 10, IcpcAttemptStatus.VALID),
                attempt(3, 10, 1, 101, 500_000, 20, IcpcAttemptStatus.VALID),
                attempt(4, 10, 1, 101, 650_000, 25, IcpcAttemptStatus.VALID),
                attempt(5, 10, 1, 102, 520_000, 35, IcpcAttemptStatus.VALID),
                // Post-solve attempt on A by Alpha is redundant and adds zero penalty.
                attempt(6, 10, 1, 103, 100_000, 40, IcpcAttemptStatus.VALID),
                // Alpha on B: 3 failed attempts but UNSOLVED -> 0 penalty added to total!
                attempt(7, 10, 2, 101, 200_000, 50, IcpcAttemptStatus.VALID),
                attempt(8, 10, 2, 102, 150_000, 55, IcpcAttemptStatus.VALID),
                attempt(9, 10, 2, 103, 120_000, 60, IcpcAttemptStatus.VALID),
                // Non-VALID attempts never count.
                attempt(10, 10, 2, 101, 900_000, 62, IcpcAttemptStatus.VIOLATION_MULTI_PLAYER),
                attempt(11, 10, 2, 102, 900_000, 63, IcpcAttemptStatus.OUT_OF_WINDOW),
                attempt(12, 10, 2, 103, 900_000, 64, IcpcAttemptStatus.VOID),
                // Beta on A: solved cleanly at 45m (penalty 45m < Alpha's 50m -> Beta ranks #1!)
                attempt(13, 20, 1, 201, 550_000, 30, IcpcAttemptStatus.VALID),
                attempt(14, 20, 1, 202, 499_999, 38, IcpcAttemptStatus.VALID),
                attempt(15, 20, 1, 202, 510_000, 45, IcpcAttemptStatus.VALID));

        IcpcScoringEngine.ScoreboardResult res = IcpcScoringEngine.compute(
                cfg, problems, teams, attempts, START.plusMinutes(90), false);

        assertThat(res.scoreboardFrozen()).isFalse();
        assertThat(res.standings()).hasSize(2);

        IcpcScoringEngine.TeamStanding first = res.standings().get(0);
        IcpcScoringEngine.TeamStanding second = res.standings().get(1);
        assertThat(first.displayName()).isEqualTo("Beta");
        assertThat(first.rank()).isEqualTo(1);
        assertThat(first.solvedCount()).isEqualTo(1);
        assertThat(first.totalPenaltyMinutes()).isEqualTo(45);
        assertThat(first.cells().get(0).cellStatus()).isEqualTo(IcpcCellStatus.SOLVED);
        assertThat(first.cells().get(0).nearMissAttempts()).isEqualTo(1);
        assertThat(first.cells().get(0).wrongAttempts()).isZero();

        assertThat(second.displayName()).isEqualTo("Alpha");
        assertThat(second.rank()).isEqualTo(2);
        assertThat(second.solvedCount()).isEqualTo(1);
        assertThat(second.totalPenaltyMinutes()).isEqualTo(50);
        assertThat(second.violationCount()).isEqualTo(1);
        assertThat(second.cells().get(0).cellStatus()).isEqualTo(IcpcCellStatus.FIRST_BLOOD);
        assertThat(second.cells().get(0).firstBlood()).isTrue();
        assertThat(second.cells().get(0).wrongAttempts()).isEqualTo(1);
        assertThat(second.cells().get(0).nearMissAttempts()).isEqualTo(1);
        assertThat(second.cells().get(1).cellStatus()).isEqualTo(IcpcCellStatus.ATTEMPTED);
        assertThat(second.cells().get(1).penaltyMinutes()).isZero();

        assertThat(res.evaluatedById().get(4L).outcome()).isEqualTo(IcpcAttemptOutcome.REDUNDANT);
        assertThat(res.evaluatedById().get(6L).outcome()).isEqualTo(IcpcAttemptOutcome.REDUNDANT);
        assertThat(res.evaluatedById().get(10L).outcome()).isEqualTo(IcpcAttemptOutcome.VIOLATION_MULTI_PLAYER);
        assertThat(res.evaluatedById().get(11L).outcome()).isEqualTo(IcpcAttemptOutcome.OUT_OF_WINDOW);
        assertThat(res.evaluatedById().get(12L).outcome()).isEqualTo(IcpcAttemptOutcome.VOID);

        assertThat(res.problemStats().get(0).firstBloodTeamName()).isEqualTo("Alpha");
        assertThat(res.problemStats().get(0).firstBloodMinute()).isEqualTo(35);
    }

    @Test
    void handlesFreezeMaskingUnfreezeAndTs1CustomThresholds() {
        IcpcConfig cfg = defaultConfig();
        cfg.setSolversRequired(1);
        cfg.setPassScoreThreshold(300_000L);
        cfg.setPenaltyScoreThreshold(300_000L); // no safe-miss zone when penalty == pass
        cfg.setWrongAttemptPenaltyMinutes(20);
        cfg.setFreezeMinutesBeforeEnd(60); // freeze at +120m

        List<IcpcProblem> problems = List.of(problem(1, "A", 1));
        List<IcpcScoringEngine.TeamInput> teams = List.of(new IcpcScoringEngine.TeamInput(10, "SoloTeam", "S", 1));
        List<IcpcAttempt> attempts = List.of(
                attempt(1, 10, 1, 101, 299_999, 10, IcpcAttemptStatus.VALID),
                attempt(2, 10, 1, 101, 350_000, 125, IcpcAttemptStatus.VALID));

        // Public view during freeze masks attempt #2.
        IcpcScoringEngine.ScoreboardResult frozenPublic = IcpcScoringEngine.compute(
                cfg, problems, teams, attempts, START.plusMinutes(140), false);
        assertThat(frozenPublic.scoreboardFrozen()).isTrue();
        assertThat(frozenPublic.showingFrozenTruth()).isFalse();
        assertThat(frozenPublic.standings().get(0).solvedCount()).isZero();
        assertThat(frozenPublic.standings().get(0).cells().get(0).cellStatus()).isEqualTo(IcpcCellStatus.FROZEN_PENDING);
        assertThat(frozenPublic.standings().get(0).cells().get(0).pendingFrozenCount()).isEqualTo(1);
        assertThat(frozenPublic.evaluatedById().get(2L).masked()).isTrue();
        assertThat(frozenPublic.evaluatedById().get(2L).outcome()).isEqualTo(IcpcAttemptOutcome.FROZEN);

        // Staff reveal shows true solve with 125 + 20 = 145m penalty.
        IcpcScoringEngine.ScoreboardResult truth = IcpcScoringEngine.compute(
                cfg, problems, teams, attempts, START.plusMinutes(140), true);
        assertThat(truth.scoreboardFrozen()).isTrue();
        assertThat(truth.showingFrozenTruth()).isTrue();
        assertThat(truth.standings().get(0).solvedCount()).isEqualTo(1);
        assertThat(truth.standings().get(0).totalPenaltyMinutes()).isEqualTo(145);

        // Once unfrozen, public also sees true solve.
        cfg.setScoreboardUnfrozen(true);
        IcpcScoringEngine.ScoreboardResult unfrozen = IcpcScoringEngine.compute(
                cfg, problems, teams, attempts, START.plusMinutes(185), false);
        assertThat(unfrozen.scoreboardFrozen()).isFalse();
        assertThat(unfrozen.standings().get(0).solvedCount()).isEqualTo(1);
        assertThat(unfrozen.standings().get(0).totalPenaltyMinutes()).isEqualTo(145);
    }

    @Test
    void tiesShareRankAndSortByLastSolveMinute() {
        IcpcConfig cfg = defaultConfig();
        cfg.setSolversRequired(1);
        List<IcpcProblem> problems = List.of(problem(1, "A", 1), problem(2, "B", 2));
        List<IcpcScoringEngine.TeamInput> teams = List.of(
                new IcpcScoringEngine.TeamInput(1, "T1", "1", 1),
                new IcpcScoringEngine.TeamInput(2, "T2", "2", 1),
                new IcpcScoringEngine.TeamInput(3, "T3", "3", 1));
        List<IcpcAttempt> attempts = List.of(
                // T1: A@10, B@50 -> total 60, last 50
                attempt(1, 1, 1, 11, 600_000, 10, IcpcAttemptStatus.VALID),
                attempt(2, 1, 2, 11, 600_000, 50, IcpcAttemptStatus.VALID),
                // T2: A@20, B@40 -> total 60, last 40 (beats T1 on lastSolveMinute!)
                attempt(3, 2, 1, 21, 600_000, 20, IcpcAttemptStatus.VALID),
                attempt(4, 2, 2, 21, 600_000, 40, IcpcAttemptStatus.VALID),
                // T3: A@20, B@40 -> exact tie with T2
                attempt(5, 3, 1, 31, 600_000, 20, IcpcAttemptStatus.VALID),
                attempt(6, 3, 2, 31, 600_000, 40, IcpcAttemptStatus.VALID));

        IcpcScoringEngine.ScoreboardResult res = IcpcScoringEngine.compute(
                cfg, problems, teams, attempts, START.plusMinutes(60), false);
        assertThat(res.standings()).extracting(IcpcScoringEngine.TeamStanding::displayName)
                .containsExactly("T2", "T3", "T1");
        assertThat(res.standings()).extracting(IcpcScoringEngine.TeamStanding::rank)
                .containsExactly(1, 1, 3);
        assertThat(res.standings()).extracting(IcpcScoringEngine.TeamStanding::tied)
                .containsExactly(true, true, false);
    }
}
