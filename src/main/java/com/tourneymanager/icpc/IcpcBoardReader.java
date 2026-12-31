package com.tourneymanager.icpc;

import com.tourneymanager.auth.AuthUser;
import com.tourneymanager.common.ApiException;
import com.tourneymanager.icpc.IcpcService.*;
import com.tourneymanager.registration.Entrant;
import com.tourneymanager.registration.EntrantMapper;
import com.tourneymanager.team.Team;
import com.tourneymanager.team.TeamMapper;
import com.tourneymanager.team.TeamMember;
import com.tourneymanager.team.TeamMemberMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

/** Reads inside the caller's transaction. Authorization and visibility are resolved by IcpcService. */
@Component
@RequiredArgsConstructor
class IcpcBoardReader {
    private final IcpcRosterMapper rosterMapper;
    private final IcpcProblemMapper problemMapper;
    private final IcpcTeamRoomMapper roomMapper;
    private final IcpcAttemptMapper attemptMapper;
    private final EntrantMapper entrantMapper;
    private final TeamMapper teamMapper;
    private final TeamMemberMapper teamMemberMapper;

    ConsoleView buildBoard(long tournamentId, IcpcConfig cfg, AuthUser viewer, boolean isStaff,
                                   boolean revealFrozen, LocalDateTime now, boolean allRows) {
        boolean canViewProblems = isStaff || Boolean.TRUE.equals(cfg.getProblemsPublished());
        RosterBundle bundle = loadRoster(tournamentId, cfg);
        List<IcpcProblem> problems = canViewProblems ? problemMapper.findByTournament(tournamentId) : List.of();
        List<IcpcAttempt> allAttempts = canViewProblems ? attemptMapper.findByTournament(tournamentId) : List.of();

        IcpcScoringEngine.ScoreboardResult result = IcpcScoringEngine.compute(
                cfg, problems, bundle.teamInputs(), allAttempts, now, revealFrozen);

        Map<Long, IcpcScoringEngine.ProblemStats> statsByProblem = result.problemStats().stream()
                .collect(Collectors.toMap(IcpcScoringEngine.ProblemStats::problemId, s -> s));
        List<ProblemView> problemViews = problems.stream()
                .map(p -> toProblemView(p, statsByProblem.get(p.getId())))
                .toList();

        Map<Long, IcpcTeamRoom> roomByEntrant = roomMapper.findByTournament(tournamentId).stream()
                .collect(Collectors.toMap(IcpcTeamRoom::getEntrantId, r -> r));
        List<TeamRoomView> roomViews = new ArrayList<>(bundle.teamInputs().size());
        for (IcpcScoringEngine.TeamInput ti : bundle.teamInputs()) {
            IcpcTeamRoom room = roomByEntrant.get(ti.entrantId());
            List<TeamMemberBrief> members = bundle.membersByEntrant().getOrDefault(ti.entrantId(), List.of());
            roomViews.add(new TeamRoomView(
                    ti.entrantId(), ti.displayName(), ti.tag(),
                    room == null ? null : room.getMpLink(),
                    room == null ? null : room.getMpMatchId(),
                    room == null ? null : room.getLastImportedAt(),
                    room == null ? "" : room.getLastImportNote(),
                    members));
        }

        Map<Long, IcpcProblem> problemById = problems.stream()
                .collect(Collectors.toMap(IcpcProblem::getId, p -> p));
        List<AttemptView> recent = rows(bundle, problemById, result, allRows ? Integer.MAX_VALUE : 50, null, null, null);
        Long myEntrantId = findViewerEntrantId(viewer, bundle);
        BoardView board = new BoardView(
                tournamentId,
                toConfigView(cfg, result.freezeStartAt(), result.scoreboardFrozen()),
                result.showingFrozenTruth(),
                canViewProblems,
                now,
                problemViews,
                result.standings(),
                roomViews,
                recent.subList(0, Math.min(50, recent.size())),
                myEntrantId);
        return new ConsoleView(board, allRows ? recent : List.of());
    }

    List<AttemptView> attempts(long tournamentId, IcpcConfig cfg, boolean isStaff, boolean includeFrozen,
                               Long entrantId, Long problemId, IcpcAttemptStatus statusFilter) {
        boolean canViewProblems = isStaff || Boolean.TRUE.equals(cfg.getProblemsPublished());
        if (!canViewProblems) {
            return List.of();
        }
        boolean reveal = includeFrozen && isStaff;
        LocalDateTime now = LocalDateTime.now();
        RosterBundle bundle = loadRoster(tournamentId, cfg);
        List<IcpcProblem> problems = problemMapper.findByTournament(tournamentId);
        Map<Long, IcpcProblem> problemById = problems.stream()
                .collect(Collectors.toMap(IcpcProblem::getId, p -> p));
        List<IcpcAttempt> allAttempts = attemptMapper.findByTournament(tournamentId);
        IcpcScoringEngine.ScoreboardResult result = IcpcScoringEngine.compute(
                cfg, problems, bundle.teamInputs(), allAttempts, now, reveal);

        return rows(bundle, problemById, result, Integer.MAX_VALUE, entrantId, problemId, statusFilter);
    }

    private List<AttemptView> rows(RosterBundle bundle, Map<Long, IcpcProblem> problemById,
                                   IcpcScoringEngine.ScoreboardResult result, int limit,
                                   Long entrantId, Long problemId, IcpcAttemptStatus statusFilter) {
        List<AttemptView> views = new ArrayList<>();
        for (int i = result.evaluatedAttempts().size() - 1; i >= 0 && views.size() < limit; i--) {
            IcpcScoringEngine.EvaluatedAttempt ev = result.evaluatedAttempts().get(i);
            IcpcAttempt a = ev.attempt();
            if (entrantId != null && !Objects.equals(a.getEntrantId(), entrantId)) continue;
            if (problemId != null && !Objects.equals(a.getProblemId(), problemId)) continue;
            if (statusFilter != null && a.getStatus() != statusFilter) continue;
            IcpcProblem p = problemById.get(a.getProblemId());
            if (p == null) continue;
            String teamName = bundle.entrantNames().getOrDefault(a.getEntrantId(), "#" + a.getEntrantId());
            views.add(toAttemptView(ev, teamName, p.getCode()));
        }
        return views;
    }

    AttemptView buildSingleAttemptView(long tournamentId, IcpcConfig cfg, long attemptId) {
        RosterBundle bundle = loadRoster(tournamentId, cfg);
        List<IcpcProblem> problems = problemMapper.findByTournament(tournamentId);
        Map<Long, IcpcProblem> problemById = problems.stream()
                .collect(Collectors.toMap(IcpcProblem::getId, p -> p));
        List<IcpcAttempt> all = attemptMapper.findByTournament(tournamentId);
        IcpcScoringEngine.ScoreboardResult result = IcpcScoringEngine.compute(
                cfg, problems, bundle.teamInputs(), all, LocalDateTime.now(), true);
        IcpcScoringEngine.EvaluatedAttempt ev = result.evaluatedById().get(attemptId);
        if (ev == null) {
            throw ApiException.notFound("尝试记录不存在");
        }
        IcpcProblem p = problemById.get(ev.attempt().getProblemId());
        String teamName = bundle.entrantNames().getOrDefault(ev.attempt().getEntrantId(), "#" + ev.attempt().getEntrantId());
        return toAttemptView(ev, teamName, p == null ? "" : p.getCode());
    }

    private record RosterBundle(
            List<IcpcScoringEngine.TeamInput> teamInputs,
            Map<Long, String> entrantNames,
            Map<Long, List<TeamMemberBrief>> membersByEntrant,
            Map<Long, Long> entrantByOsuUserId
    ) {
    }

    private RosterBundle loadRoster(long tournamentId, IcpcConfig cfg) {
        List<Entrant> activeTeams = cfg.getStatus() == IcpcStatus.SETUP
                ? entrantMapper.findActiveByTournament(tournamentId).stream().filter(e -> "TEAM".equals(e.getKind())).toList()
                : rosterMapper.findStarters(tournamentId);
        if (activeTeams.isEmpty()) {
            return new RosterBundle(List.of(), Map.of(), Map.of(), Map.of());
        }
        Map<Long, Team> teamsById = teamMapper.findByTournament(tournamentId).stream()
                .collect(Collectors.toMap(Team::getId, t -> t));
        Map<Long, List<TeamMember>> membersByTeam = teamMemberMapper.findActiveByTournament(tournamentId).stream()
                .collect(Collectors.groupingBy(TeamMember::getTeamId));

        List<IcpcScoringEngine.TeamInput> inputs = new ArrayList<>(activeTeams.size());
        Map<Long, String> names = new LinkedHashMap<>();
        Map<Long, List<TeamMemberBrief>> membersByEntrant = new LinkedHashMap<>();
        Map<Long, Long> entrantByOsuUserId = new HashMap<>();

        for (Entrant e : activeTeams) {
            Team team = e.getTeamId() == null ? null : teamsById.get(e.getTeamId());
            List<TeamMember> ms = e.getTeamId() == null ? List.of() : membersByTeam.getOrDefault(e.getTeamId(), List.of());
            inputs.add(new IcpcScoringEngine.TeamInput(e.getId(), e.getDisplayName(),
                    team == null ? null : team.getTag(), ms.size()));
            names.put(e.getId(), e.getDisplayName());
            membersByEntrant.put(e.getId(), memberViews(ms));
            for (TeamMember m : ms) {
                entrantByOsuUserId.putIfAbsent(m.getOsuUserId(), e.getId());
            }
        }
        return new RosterBundle(inputs, names, membersByEntrant, entrantByOsuUserId);
    }

    private Long findViewerEntrantId(AuthUser viewer, RosterBundle bundle) {
        if (viewer == null) return null;
        return bundle.entrantByOsuUserId().get(viewer.osuUserId());
    }

    static List<TeamMemberBrief> memberViews(List<TeamMember> members) {
        return members.stream()
                .map(m -> new TeamMemberBrief(m.getOsuUserId(), m.getUsername(), m.getMemberRole().name()))
                .toList();
    }

    static ConfigView toConfigView(IcpcConfig cfg, LocalDateTime freezeStartAt, boolean frozen) {
        return new ConfigView(
                cfg.getStatus(), cfg.getRunNumber(), cfg.getContestStartAt(), cfg.getContestEndAt(),
                cfg.getDurationMinutes(), cfg.getSolversRequired(),
                cfg.getPassScoreThreshold(), cfg.getPenaltyScoreThreshold(),
                cfg.getWrongAttemptPenaltyMinutes(), cfg.getMaxSimultaneousPlayers(),
                cfg.getFreezeMinutesBeforeEnd(), freezeStartAt,
                Boolean.TRUE.equals(cfg.getProblemsPublished()), frozen,
                Boolean.TRUE.equals(cfg.getScoreboardUnfrozen()),
                cfg.getNotes() == null ? "" : cfg.getNotes());
    }

    static ProblemView toProblemView(IcpcProblem p, IcpcScoringEngine.ProblemStats stats) {
        return new ProblemView(
                p.getId(), p.getCode(), p.getSortOrder(), p.getBalloonColor(),
                p.getBeatmapId(), p.getBeatmapsetId(), p.getArtist(), p.getTitle(), p.getVersion(), p.getMapper(),
                p.getStarRating(), p.getTotalLength(), p.getBpm(), p.getModSpec(), p.getMapStatus(), p.getNotes(),
                stats == null ? 0 : stats.solvedCount(),
                stats == null ? 0 : stats.attemptedTeams(),
                stats == null ? 0 : stats.wrongAttempts(),
                stats == null ? 0 : stats.nearMissAttempts(),
                stats == null ? 0 : stats.pendingFrozenCount(),
                stats == null ? null : stats.firstBloodEntrantId(),
                stats == null ? null : stats.firstBloodTeamName(),
                stats == null ? null : stats.firstBloodMinute());
    }

    private static AttemptView toAttemptView(IcpcScoringEngine.EvaluatedAttempt ev, String teamName, String problemCode) {
        IcpcAttempt a = ev.attempt();
        boolean masked = ev.masked();
        return new AttemptView(
                a.getId(), a.getEntrantId(), teamName, a.getProblemId(), problemCode,
                a.getPlayerOsuUserId(), a.getPlayerUsername(),
                masked ? null : a.getScore(),
                masked ? null : a.getAccuracy(),
                masked ? null : a.getMaxCombo(),
                masked ? "" : a.getPlayedMods(),
                !masked && Boolean.TRUE.equals(a.getPassedMap()),
                a.getAttemptedAt(), ev.elapsedMinutes(),
                a.getMpMatchId(), a.getMpGameId(), a.getSimultaneousPlayerCount(),
                a.getStatus(), a.getSource(), ev.outcome(), masked,
                masked ? "" : a.getNotes());
    }
}
