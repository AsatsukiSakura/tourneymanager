package com.tourneymanager.icpc;

import com.tourneymanager.auth.AuthUser;
import com.tourneymanager.auth.TournamentAuthService;
import com.tourneymanager.common.ApiException;
import com.tourneymanager.osu.OsuApiClient;
import com.tourneymanager.osu.OsuModels;
import com.tourneymanager.registration.Entrant;
import com.tourneymanager.registration.EntrantMapper;
import com.tourneymanager.team.Team;
import com.tourneymanager.team.TeamMapper;
import com.tourneymanager.team.TeamMember;
import com.tourneymanager.team.TeamMemberMapper;
import com.tourneymanager.tournament.Tournament;
import com.tourneymanager.tournament.TournamentFormat;
import com.tourneymanager.tournament.TournamentService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class IcpcService {
    private static final Pattern MP_LINK_PATTERN = Pattern.compile("(?:/matches/|\\b)(\\d+)\\b");
    private static final int MAX_PROBLEMS = 26;
    private static final String[] BALLOON_PALETTE = {
            "#EF4444", "#F97316", "#F59E0B", "#EAB308", "#84CC16",
            "#22C55E", "#10B981", "#14B8A6", "#06B6D4", "#3B82F6",
            "#6366F1", "#8B5CF6", "#EC4899"
    };

    private final IcpcConfigMapper configMapper;
    private final IcpcProblemMapper problemMapper;
    private final IcpcTeamRoomMapper roomMapper;
    private final IcpcAttemptMapper attemptMapper;
    private final TournamentService tournamentService;
    private final EntrantMapper entrantMapper;
    private final TeamMapper teamMapper;
    private final TeamMemberMapper teamMemberMapper;
    private final TournamentAuthService auth;
    private final OsuApiClient osuApiClient;
    private final TransactionTemplate transactions;

    // ------------------------------------------------------------- DTOs

    public record ConfigView(
            IcpcStatus status,
            LocalDateTime contestStartAt, LocalDateTime contestEndAt,
            int durationMinutes, int solversRequired,
            long passScoreThreshold, long penaltyScoreThreshold,
            int wrongAttemptPenaltyMinutes, int maxSimultaneousPlayers,
            int freezeMinutesBeforeEnd, LocalDateTime freezeStartAt,
            boolean problemsPublished, boolean scoreboardFrozen,
            boolean scoreboardUnfrozen, String notes
    ) {
    }

    public record ProblemView(
            long id, String code, int sortOrder, String balloonColor,
            long beatmapId, Long beatmapsetId,
            String artist, String title, String version, String mapper,
            BigDecimal starRating, Integer totalLength, BigDecimal bpm,
            String modSpec, String mapStatus, String notes,
            int solvedCount, int attemptedTeams, int wrongAttempts,
            int nearMissAttempts, int pendingFrozenCount,
            Long firstBloodEntrantId, String firstBloodTeamName, Integer firstBloodMinute
    ) {
    }

    public record TeamRoomView(
            long entrantId, String teamName, String teamTag, String mpLink, Long mpMatchId,
            LocalDateTime lastImportedAt, String lastImportNote, List<TeamMemberBrief> members
    ) {
    }

    public record TeamMemberBrief(long osuUserId, String username, String role) {
    }

    public record AttemptView(
            long id, long entrantId, String teamName, long problemId, String problemCode,
            long playerOsuUserId, String playerUsername,
            Long score, BigDecimal accuracy, Integer maxCombo,
            String playedMods, boolean passedMap,
            LocalDateTime attemptedAt, int elapsedMinutes,
            Long mpMatchId, Long mpGameId, int simultaneousPlayerCount,
            IcpcAttemptStatus status, IcpcAttemptSource source,
            IcpcAttemptOutcome outcome, boolean masked, String notes
    ) {
    }

    public record BoardView(
            long tournamentId, ConfigView config, boolean showingFrozenTruth,
            boolean canViewProblems, LocalDateTime serverTime,
            List<ProblemView> problems,
            List<IcpcScoringEngine.TeamStanding> standings,
            List<TeamRoomView> rooms,
            List<AttemptView> recentAttempts,
            Long myEntrantId
    ) {
    }

    public record ConfigCommand(
            LocalDateTime contestStartAt, LocalDateTime contestEndAt,
            Integer durationMinutes, Integer solversRequired,
            Long passScoreThreshold, Long penaltyScoreThreshold,
            Integer wrongAttemptPenaltyMinutes, Integer maxSimultaneousPlayers,
            Integer freezeMinutesBeforeEnd, Boolean problemsPublished,
            String notes
    ) {
    }

    public record ProblemInputCommand(
            String code, Integer sortOrder, String balloonColor,
            long beatmapId, Long beatmapsetId,
            String artist, String title, String version, String mapper,
            BigDecimal starRating, Integer totalLength, BigDecimal bpm,
            String modSpec, String mapStatus, String notes
    ) {
    }

    public record BatchProblemsCommand(List<ProblemInputCommand> problems) {
    }

    public record FinishCommand(Boolean unfreeze) {
    }

    public record BindRoomCommand(String mpLink) {
    }

    public record ImportRoomCommand(String mpLink) {
    }

    public record RoomImportSummary(
            long entrantId, String teamName, long mpMatchId,
            int gamesFetched, int poolGamesMatched,
            int importedValid, int importedViolations, int importedOutOfWindow,
            int skippedExisting, int skippedNonPool, int skippedUnknownPlayer,
            String error
    ) {
    }

    public record BatchImportSummary(int roomsAttempted, int roomsSucceeded, int roomsFailed,
                                     List<RoomImportSummary> results) {
    }

    public record RecordAttemptCommand(
            long entrantId, long problemId, long playerOsuUserId,
            long score, BigDecimal accuracy, Integer maxCombo,
            String playedMods, Boolean passedMap, LocalDateTime attemptedAt,
            Integer simultaneousPlayerCount, String notes
    ) {
    }

    public record VoidAttemptCommand(String notes) {
    }

    // ------------------------------------------------------------- read side

    public BoardView board(long tournamentId, boolean includeFrozen) {
        Tournament t = tournamentService.requireVisible(tournamentId);
        ensureIcpc(t);
        AuthUser viewer = auth.currentUser().orElse(null);
        boolean isStaff = isStaffViewer(tournamentId, viewer);
        return buildBoard(t, viewer, isStaff, includeFrozen && isStaff, LocalDateTime.now());
    }

    /** Internal board loader that skips HTTP session lookup (for dev seeder / unit checks). */
    public BoardView boardUnchecked(long tournamentId, boolean revealFrozen) {
        Tournament t = tournamentService.requireEntity(tournamentId);
        ensureIcpc(t);
        return buildBoard(t, null, true, revealFrozen, LocalDateTime.now());
    }

    public List<AttemptView> attempts(long tournamentId, Long entrantId, Long problemId,
                                      IcpcAttemptStatus statusFilter, boolean includeFrozen) {
        Tournament t = tournamentService.requireVisible(tournamentId);
        ensureIcpc(t);
        AuthUser viewer = auth.currentUser().orElse(null);
        boolean isStaff = isStaffViewer(tournamentId, viewer);
        IcpcConfig cfg = findOrDefaultConfig(tournamentId);
        boolean canViewProblems = isStaff || Boolean.TRUE.equals(cfg.getProblemsPublished());
        if (!canViewProblems) {
            return List.of();
        }
        boolean reveal = includeFrozen && isStaff;
        LocalDateTime now = LocalDateTime.now();
        RosterBundle bundle = loadRoster(tournamentId);
        List<IcpcProblem> problems = problemMapper.findByTournament(tournamentId);
        Map<Long, IcpcProblem> problemById = problems.stream()
                .collect(Collectors.toMap(IcpcProblem::getId, p -> p));
        List<IcpcAttempt> allAttempts = attemptMapper.findByTournament(tournamentId);
        IcpcScoringEngine.ScoreboardResult result = IcpcScoringEngine.compute(
                cfg, problems, bundle.teamInputs(), allAttempts, now, reveal);

        List<AttemptView> views = new ArrayList<>();
        for (int i = result.evaluatedAttempts().size() - 1; i >= 0; i--) {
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

    private BoardView buildBoard(Tournament t, AuthUser viewer, boolean isStaff,
                                 boolean revealFrozen, LocalDateTime now) {
        long tournamentId = t.getId();
        IcpcConfig cfg = findOrDefaultConfig(tournamentId);
        boolean canViewProblems = isStaff || Boolean.TRUE.equals(cfg.getProblemsPublished());
        RosterBundle bundle = loadRoster(tournamentId);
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
        List<AttemptView> recent = new ArrayList<>();
        List<IcpcScoringEngine.EvaluatedAttempt> evals = result.evaluatedAttempts();
        for (int i = evals.size() - 1; i >= 0 && recent.size() < 50; i--) {
            IcpcScoringEngine.EvaluatedAttempt ev = evals.get(i);
            IcpcAttempt a = ev.attempt();
            IcpcProblem p = problemById.get(a.getProblemId());
            if (p == null) continue;
            String teamName = bundle.entrantNames().getOrDefault(a.getEntrantId(), "#" + a.getEntrantId());
            recent.add(toAttemptView(ev, teamName, p.getCode()));
        }

        Long myEntrantId = findViewerEntrantId(viewer, bundle);
        return new BoardView(
                tournamentId,
                toConfigView(cfg, result.freezeStartAt(), result.scoreboardFrozen()),
                result.showingFrozenTruth(),
                canViewProblems,
                now,
                problemViews,
                result.standings(),
                roomViews,
                recent,
                myEntrantId);
    }

    // ------------------------------------------------------------- config

    @Transactional
    public ConfigView updateConfig(long tournamentId, ConfigCommand cmd) {
        Tournament t = lockIcpcTournament(tournamentId, TournamentAuthService.PERM_MANAGE);
        IcpcConfig cfg = getOrCreateConfigForUpdate(tournamentId);
        if (cmd == null) {
            throw ApiException.badRequest("INVALID_CONFIG", "请提供配置内容");
        }
        IcpcStatus status = cfg.getStatus();
        if (status != IcpcStatus.SETUP) {
            if (hasLockedRuleChanges(cfg, cmd)) {
                throw ApiException.conflict("ICPC_CONFIG_LOCKED", "比赛已开始，不能修改计分或时间窗口规则");
            }
            if (Boolean.FALSE.equals(cmd.problemsPublished())) {
                throw ApiException.conflict("ICPC_CONFIG_LOCKED", "比赛开始后不能撤回题面发布");
            }
            if (cmd.freezeMinutesBeforeEnd() != null
                    && !cmd.freezeMinutesBeforeEnd().equals(cfg.getFreezeMinutesBeforeEnd())) {
                if (status == IcpcStatus.COMPLETED || IcpcScoringEngine.isFrozen(cfg, LocalDateTime.now())) {
                    throw ApiException.conflict("ICPC_FREEZE_LOCKED", "封榜已生效或比赛已结束，不能修改封榜时长");
                }
            }
        }

        if (cmd.contestStartAt() != null) cfg.setContestStartAt(cmd.contestStartAt());
        if (cmd.contestEndAt() != null) cfg.setContestEndAt(cmd.contestEndAt());
        if (cmd.durationMinutes() != null) cfg.setDurationMinutes(cmd.durationMinutes());
        if (cmd.solversRequired() != null) cfg.setSolversRequired(cmd.solversRequired());
        if (cmd.passScoreThreshold() != null) cfg.setPassScoreThreshold(cmd.passScoreThreshold());
        if (cmd.penaltyScoreThreshold() != null) cfg.setPenaltyScoreThreshold(cmd.penaltyScoreThreshold());
        if (cmd.wrongAttemptPenaltyMinutes() != null) cfg.setWrongAttemptPenaltyMinutes(cmd.wrongAttemptPenaltyMinutes());
        if (cmd.maxSimultaneousPlayers() != null) cfg.setMaxSimultaneousPlayers(cmd.maxSimultaneousPlayers());
        if (cmd.freezeMinutesBeforeEnd() != null) cfg.setFreezeMinutesBeforeEnd(cmd.freezeMinutesBeforeEnd());
        if (cmd.problemsPublished() != null) cfg.setProblemsPublished(cmd.problemsPublished());
        if (cmd.notes() != null) cfg.setNotes(trimMax(cmd.notes(), 500));

        validateConfig(t, cfg);
        configMapper.update(cfg);
        LocalDateTime now = LocalDateTime.now();
        return toConfigView(cfg, IcpcScoringEngine.freezeStartAt(cfg), IcpcScoringEngine.isFrozen(cfg, now));
    }

    // ------------------------------------------------------------- problems

    @Transactional(propagation = Propagation.SUPPORTS)
    public ProblemView addProblem(long tournamentId, ProblemInputCommand cmd) {
        transactions.executeWithoutResult(status -> {
            Tournament t = tournamentService.requireEntity(tournamentId);
            ensureIcpc(t);
            auth.requirePermission(tournamentId, TournamentAuthService.PERM_MAPPOOL);
            auth.requireNotArchived(t);
        });
        ProblemInputCommand enriched = enrichBeatmapIfNeeded(cmd);
        IcpcProblem saved = transactions.execute(status -> {
            lockIcpcTournament(tournamentId, TournamentAuthService.PERM_MAPPOOL);
            IcpcConfig cfg = getOrCreateConfigForUpdate(tournamentId);
            if (cfg.getStatus() != IcpcStatus.SETUP) {
                throw ApiException.conflict("PROBLEM_LOCKED", "比赛已开始，不能新增题目");
            }
            return insertProblem(tournamentId, enriched);
        });
        return toProblemView(saved, null);
    }

    @Transactional(propagation = Propagation.SUPPORTS)
    public List<ProblemView> batchAddProblems(long tournamentId, BatchProblemsCommand cmd) {
        if (cmd == null || cmd.problems() == null || cmd.problems().isEmpty()) {
            throw ApiException.badRequest("EMPTY_PROBLEMS", "请提供至少一张图池题目");
        }
        if (cmd.problems().size() > MAX_PROBLEMS) {
            throw ApiException.badRequest("TOO_MANY_PROBLEMS", "单场最多支持 26 张图（A–Z）");
        }
        transactions.executeWithoutResult(status -> {
            Tournament t = tournamentService.requireEntity(tournamentId);
            ensureIcpc(t);
            auth.requirePermission(tournamentId, TournamentAuthService.PERM_MAPPOOL);
            auth.requireNotArchived(t);
        });
        List<ProblemInputCommand> enriched = new ArrayList<>(cmd.problems().size());
        for (ProblemInputCommand p : cmd.problems()) {
            enriched.add(enrichBeatmapIfNeeded(p));
        }
        List<IcpcProblem> saved = transactions.execute(status -> {
            lockIcpcTournament(tournamentId, TournamentAuthService.PERM_MAPPOOL);
            IcpcConfig cfg = getOrCreateConfigForUpdate(tournamentId);
            if (cfg.getStatus() != IcpcStatus.SETUP) {
                throw ApiException.conflict("PROBLEM_LOCKED", "比赛已开始，不能批量新增题目");
            }
            List<IcpcProblem> out = new ArrayList<>(enriched.size());
            for (ProblemInputCommand p : enriched) {
                out.add(insertProblem(tournamentId, p));
            }
            return out;
        });
        return saved.stream().map(p -> toProblemView(p, null)).toList();
    }

    /** Internal problem creation without auth/HTTP calls (for dev seeder). */
    @Transactional
    public IcpcProblem addProblemUnchecked(long tournamentId, ProblemInputCommand cmd) {
        lockIcpcTournamentNoAuth(tournamentId);
        getOrCreateConfigForUpdate(tournamentId);
        return insertProblem(tournamentId, cmd);
    }

    @Transactional(propagation = Propagation.SUPPORTS)
    public ProblemView updateProblem(long tournamentId, long problemId, ProblemInputCommand cmd) {
        if (cmd == null) {
            throw ApiException.badRequest("INVALID_PROBLEM", "请提供题目信息");
        }
        IcpcProblem existing = transactions.execute(status -> {
            Tournament t = tournamentService.requireEntity(tournamentId);
            ensureIcpc(t);
            auth.requirePermission(tournamentId, TournamentAuthService.PERM_MAPPOOL);
            auth.requireNotArchived(t);
            IcpcConfig cfg = findOrDefaultConfig(tournamentId);
            IcpcProblem p = requireProblem(tournamentId, problemId);
            if (cfg.getStatus() != IcpcStatus.SETUP || attemptMapper.countByProblem(problemId) > 0) {
                requireUnlockedProblemChange(p, cmd);
            }
            return p;
        });
        boolean needsFetch = cmd.beatmapId() > 0 && cmd.beatmapId() != existing.getBeatmapId()
                && (isBlank(cmd.artist()) || isBlank(cmd.title()));
        ProblemInputCommand enriched = needsFetch ? enrichBeatmapIfNeeded(cmd) : cmd;

        IcpcProblem updated = transactions.execute(status -> {
            lockIcpcTournament(tournamentId, TournamentAuthService.PERM_MAPPOOL);
            IcpcConfig cfg = getOrCreateConfigForUpdate(tournamentId);
            IcpcProblem p = requireProblem(tournamentId, problemId);
            boolean locked = cfg.getStatus() != IcpcStatus.SETUP || attemptMapper.countByProblem(problemId) > 0;
            if (locked) {
                requireUnlockedProblemChange(p, enriched);
                if (enriched.balloonColor() != null) p.setBalloonColor(trimMax(enriched.balloonColor(), 16));
                if (enriched.notes() != null) p.setNotes(trimMax(enriched.notes(), 500));
                problemMapper.update(p);
                return p;
            }
            if (!isBlank(enriched.code())) p.setCode(normalizeCode(enriched.code()));
            if (enriched.sortOrder() != null) {
                validateSortOrder(enriched.sortOrder());
                p.setSortOrder(enriched.sortOrder());
            }
            if (enriched.balloonColor() != null) p.setBalloonColor(trimMax(enriched.balloonColor(), 16));
            if (enriched.beatmapId() > 0) {
                if (enriched.beatmapId() != p.getBeatmapId()
                        && problemMapper.findByTournamentAndBeatmap(tournamentId, enriched.beatmapId()).isPresent()) {
                    throw ApiException.conflict("DUPLICATE_BEATMAP", "该谱面已在题目列表中");
                }
                p.setBeatmapId(enriched.beatmapId());
            }
            if (enriched.beatmapsetId() != null) p.setBeatmapsetId(enriched.beatmapsetId());
            if (!isBlank(enriched.artist())) p.setArtist(trimMax(enriched.artist(), 255));
            if (!isBlank(enriched.title())) p.setTitle(trimMax(enriched.title(), 255));
            if (enriched.version() != null) p.setVersion(trimMax(enriched.version(), 255));
            if (enriched.mapper() != null) p.setMapper(trimMax(enriched.mapper(), 128));
            if (enriched.starRating() != null) p.setStarRating(enriched.starRating().setScale(2, RoundingMode.HALF_UP));
            if (enriched.totalLength() != null) p.setTotalLength(enriched.totalLength());
            if (enriched.bpm() != null) p.setBpm(enriched.bpm().setScale(2, RoundingMode.HALF_UP));
            if (!isBlank(enriched.modSpec())) p.setModSpec(normalizeModSpec(enriched.modSpec()));
            if (enriched.mapStatus() != null) p.setMapStatus(trimMax(enriched.mapStatus(), 24).toUpperCase(Locale.ROOT));
            if (enriched.notes() != null) p.setNotes(trimMax(enriched.notes(), 500));
            ensureUniqueProblemKeys(tournamentId, p, p.getId());
            problemMapper.update(p);
            return p;
        });
        return toProblemView(updated, null);
    }

    @Transactional
    public void deleteProblem(long tournamentId, long problemId) {
        lockIcpcTournament(tournamentId, TournamentAuthService.PERM_MAPPOOL);
        IcpcConfig cfg = getOrCreateConfigForUpdate(tournamentId);
        requireProblem(tournamentId, problemId);
        if (cfg.getStatus() != IcpcStatus.SETUP || attemptMapper.countByProblem(problemId) > 0) {
            throw ApiException.conflict("PROBLEM_LOCKED", "题目已开赛或已有尝试记录，不能删除");
        }
        problemMapper.delete(problemId, tournamentId);
    }

    // ------------------------------------------------------------- lifecycle

    @Transactional
    public BoardView start(long tournamentId) {
        lockIcpcTournament(tournamentId, TournamentAuthService.PERM_MANAGE);
        startUnchecked(tournamentId, LocalDateTime.now());
        return board(tournamentId, true);
    }

    @Transactional
    public void startUnchecked(long tournamentId, LocalDateTime defaultStartAt) {
        lockIcpcTournamentNoAuth(tournamentId);
        IcpcConfig cfg = getOrCreateConfigForUpdate(tournamentId);
        if (cfg.getStatus() != IcpcStatus.SETUP) {
            throw ApiException.conflict("INVALID_ICPC_STATUS", "当前状态不能开始比赛");
        }
        if (problemMapper.countByTournament(tournamentId) == 0) {
            throw ApiException.badRequest("NO_PROBLEMS", "请先添加至少一张图池题目");
        }
        List<Entrant> activeTeams = entrantMapper.findActiveByTournament(tournamentId).stream()
                .filter(e -> "TEAM".equals(e.getKind()))
                .toList();
        if (activeTeams.isEmpty()) {
            throw ApiException.badRequest("NO_TEAMS", "请先审核通过至少一支队伍");
        }
        LocalDateTime startAt = cfg.getContestStartAt() != null ? cfg.getContestStartAt()
                : (defaultStartAt != null ? defaultStartAt : LocalDateTime.now());
        LocalDateTime endAt = cfg.getContestEndAt() != null && cfg.getContestEndAt().isAfter(startAt)
                ? cfg.getContestEndAt()
                : startAt.plusMinutes(cfg.getDurationMinutes());
        cfg.setContestStartAt(startAt);
        cfg.setContestEndAt(endAt);
        cfg.setProblemsPublished(true);
        cfg.setScoreboardUnfrozen(false);
        cfg.setStatus(IcpcStatus.LIVE);
        configMapper.update(cfg);

        Map<Long, IcpcTeamRoom> existingRooms = roomMapper.findByTournament(tournamentId).stream()
                .collect(Collectors.toMap(IcpcTeamRoom::getEntrantId, r -> r));
        for (Entrant e : activeTeams) {
            if (!existingRooms.containsKey(e.getId())) {
                IcpcTeamRoom room = new IcpcTeamRoom();
                room.setTournamentId(tournamentId);
                room.setEntrantId(e.getId());
                room.setLastImportNote("");
                roomMapper.insert(room);
            }
        }
    }

    @Transactional
    public BoardView finish(long tournamentId, FinishCommand cmd) {
        lockIcpcTournament(tournamentId, TournamentAuthService.PERM_MANAGE);
        IcpcConfig cfg = getOrCreateConfigForUpdate(tournamentId);
        if (cfg.getStatus() != IcpcStatus.LIVE) {
            throw ApiException.conflict("INVALID_ICPC_STATUS", "只有进行中的比赛可以结束");
        }
        cfg.setStatus(IcpcStatus.COMPLETED);
        if (cmd != null && Boolean.TRUE.equals(cmd.unfreeze())) {
            cfg.setScoreboardUnfrozen(true);
        }
        configMapper.update(cfg);
        return board(tournamentId, true);
    }

    @Transactional
    public BoardView unfreeze(long tournamentId) {
        lockIcpcTournament(tournamentId, TournamentAuthService.PERM_MANAGE);
        IcpcConfig cfg = getOrCreateConfigForUpdate(tournamentId);
        if (cfg.getStatus() == IcpcStatus.SETUP) {
            throw ApiException.conflict("INVALID_ICPC_STATUS", "比赛尚未开始，无需解封");
        }
        cfg.setScoreboardUnfrozen(true);
        configMapper.update(cfg);
        return board(tournamentId, true);
    }

    @Transactional
    public BoardView reset(long tournamentId) {
        lockIcpcTournament(tournamentId, TournamentAuthService.PERM_MANAGE);
        IcpcConfig cfg = getOrCreateConfigForUpdate(tournamentId);
        if (cfg.getStatus() == IcpcStatus.SETUP) {
            throw ApiException.conflict("INVALID_ICPC_STATUS", "比赛尚未开始，无需重置");
        }
        attemptMapper.deleteByTournament(tournamentId);
        cfg.setStatus(IcpcStatus.SETUP);
        cfg.setScoreboardUnfrozen(false);
        configMapper.update(cfg);
        return board(tournamentId, true);
    }

    // ------------------------------------------------------------- rooms & MP import

    @Transactional
    public TeamRoomView bindRoom(long tournamentId, long entrantId, BindRoomCommand cmd) {
        Tournament t = tournamentService.lockTournament(tournamentId);
        ensureIcpc(t);
        auth.requireNotArchived(t);
        AuthUser current = auth.requireAuthUser();
        IcpcConfig cfg = getOrCreateConfigForUpdate(tournamentId);
        if (cfg.getStatus() == IcpcStatus.COMPLETED) {
            throw ApiException.conflict("CONTEST_COMPLETED", "比赛已结束，不能修改房间绑定");
        }
        Entrant entrant = requireActiveTeamEntrant(tournamentId, entrantId);
        boolean isMatchStaff = auth.hasPermission(tournamentId, current, TournamentAuthService.PERM_MATCH);
        if (!isMatchStaff && !isCaptainOfEntrant(entrant, current.id())) {
            throw ApiException.forbidden("FORBIDDEN", "只有裁判或该队队长可以绑定 MP 房间");
        }
        String link = cmd == null ? null : cmd.mpLink();
        return bindRoomInternal(tournamentId, entrant, link);
    }

    @Transactional
    public void bindRoomUnchecked(long tournamentId, long entrantId, String mpLink) {
        lockIcpcTournamentNoAuth(tournamentId);
        Entrant entrant = requireActiveTeamEntrant(tournamentId, entrantId);
        bindRoomInternal(tournamentId, entrant, mpLink);
    }

    private TeamRoomView bindRoomInternal(long tournamentId, Entrant entrant, String rawLink) {
        String trimmed = rawLink == null ? "" : rawLink.trim();
        Long mpMatchId = trimmed.isEmpty() ? null : parseMpMatchId(trimmed);
        String canonicalLink = mpMatchId == null ? null : "https://osu.ppy.sh/community/matches/" + mpMatchId;

        if (mpMatchId != null) {
            Optional<IcpcTeamRoom> conflict = roomMapper.findByTournamentAndMpMatchId(tournamentId, mpMatchId);
            if (conflict.isPresent() && !Objects.equals(conflict.get().getEntrantId(), entrant.getId())) {
                throw ApiException.conflict("MP_LINK_IN_USE", "该 MP 房间已绑定给其他队伍");
            }
        }
        IcpcTeamRoom room = roomMapper.findByTournamentAndEntrantForUpdate(tournamentId, entrant.getId()).orElse(null);
        if (room == null) {
            room = new IcpcTeamRoom();
            room.setTournamentId(tournamentId);
            room.setEntrantId(entrant.getId());
            room.setMpLink(canonicalLink);
            room.setMpMatchId(mpMatchId);
            room.setLastImportNote("");
            roomMapper.insert(room);
        } else {
            room.setMpLink(canonicalLink);
            room.setMpMatchId(mpMatchId);
            roomMapper.update(room);
        }
        RosterBundle bundle = loadRoster(tournamentId);
        Team team = entrant.getTeamId() == null ? null : teamMapper.findById(entrant.getTeamId()).orElse(null);
        return new TeamRoomView(entrant.getId(), entrant.getDisplayName(),
                team == null ? null : team.getTag(),
                room.getMpLink(), room.getMpMatchId(), room.getLastImportedAt(),
                room.getLastImportNote(), bundle.membersByEntrant().getOrDefault(entrant.getId(), List.of()));
    }

    @Transactional(propagation = Propagation.SUPPORTS)
    public RoomImportSummary importRoomFromMp(long tournamentId, long entrantId, ImportRoomCommand cmd) {
        record Snapshot(long mpMatchId, boolean usingBoundLink, String teamName) {
        }
        Snapshot snap = transactions.execute(status -> {
            Tournament t = tournamentService.requireEntity(tournamentId);
            ensureIcpc(t);
            auth.requirePermission(tournamentId, TournamentAuthService.PERM_MATCH);
            auth.requireNotArchived(t);
            IcpcConfig cfg = findOrDefaultConfig(tournamentId);
            if (cfg.getStatus() != IcpcStatus.LIVE) {
                throw ApiException.conflict("ICPC_NOT_LIVE", "只有进行中的比赛可以导入 MP 记录");
            }
            Entrant entrant = requireActiveTeamEntrant(tournamentId, entrantId);
            IcpcTeamRoom room = roomMapper.findByTournamentAndEntrant(tournamentId, entrantId).orElse(null);
            boolean useBound = cmd == null || isBlank(cmd.mpLink());
            Long matchId = useBound ? (room == null ? null : room.getMpMatchId()) : parseMpMatchId(cmd.mpLink());
            if (matchId == null) {
                throw ApiException.badRequest("MP_LINK_REQUIRED", "请先绑定该队的 MP 房间链接");
            }
            return new Snapshot(matchId, useBound, entrant.getDisplayName());
        });

        OsuModels.MatchInfo info = osuApiClient.getMatch(snap.mpMatchId());
        return transactions.execute(status -> persistRoomImport(tournamentId, entrantId, snap.mpMatchId(),
                snap.usingBoundLink(), info, true));
    }

    @Transactional(propagation = Propagation.SUPPORTS)
    public BatchImportSummary importAllRoomsFromMp(long tournamentId) {
        record BoundTarget(long entrantId, String teamName, long mpMatchId) {
        }
        List<BoundTarget> targets = transactions.execute(status -> {
            Tournament t = tournamentService.requireEntity(tournamentId);
            ensureIcpc(t);
            auth.requirePermission(tournamentId, TournamentAuthService.PERM_MATCH);
            auth.requireNotArchived(t);
            IcpcConfig cfg = findOrDefaultConfig(tournamentId);
            if (cfg.getStatus() != IcpcStatus.LIVE) {
                throw ApiException.conflict("ICPC_NOT_LIVE", "只有进行中的比赛可以导入 MP 记录");
            }
            Map<Long, Entrant> entrants = entrantMapper.findActiveByTournament(tournamentId).stream()
                    .filter(e -> "TEAM".equals(e.getKind()))
                    .collect(Collectors.toMap(Entrant::getId, e -> e));
            return roomMapper.findByTournament(tournamentId).stream()
                    .filter(r -> r.getMpMatchId() != null && entrants.containsKey(r.getEntrantId()))
                    .map(r -> new BoundTarget(r.getEntrantId(), entrants.get(r.getEntrantId()).getDisplayName(),
                            r.getMpMatchId()))
                    .toList();
        });

        List<RoomImportSummary> results = new ArrayList<>(targets.size());
        int succeeded = 0;
        int failed = 0;
        for (BoundTarget target : targets) {
            try {
                OsuModels.MatchInfo info = osuApiClient.getMatch(target.mpMatchId());
                RoomImportSummary sum = transactions.execute(status ->
                        persistRoomImport(tournamentId, target.entrantId(), target.mpMatchId(), true, info, false));
                results.add(sum);
                succeeded++;
            } catch (RuntimeException ex) {
                failed++;
                results.add(new RoomImportSummary(target.entrantId(), target.teamName(), target.mpMatchId(),
                        0, 0, 0, 0, 0, 0, 0, 0, ex.getMessage()));
            }
        }
        return new BatchImportSummary(targets.size(), succeeded, failed, List.copyOf(results));
    }

    private RoomImportSummary persistRoomImport(long tournamentId, long entrantId, long mpMatchId,
                                                boolean usingBoundLink, OsuModels.MatchInfo info,
                                                boolean checkAuth) {
        if (checkAuth) {
            lockIcpcTournament(tournamentId, TournamentAuthService.PERM_MATCH);
        } else {
            lockIcpcTournamentNoAuth(tournamentId);
        }
        IcpcConfig cfg = getOrCreateConfigForUpdate(tournamentId);
        if (cfg.getStatus() != IcpcStatus.LIVE) {
            throw ApiException.conflict("ICPC_NOT_LIVE", "只有进行中的比赛可以导入 MP 记录");
        }
        Entrant entrant = requireActiveTeamEntrant(tournamentId, entrantId);
        IcpcTeamRoom room = roomMapper.findByTournamentAndEntrantForUpdate(tournamentId, entrantId).orElse(null);
        if (usingBoundLink && (room == null || !Objects.equals(room.getMpMatchId(), mpMatchId))) {
            throw ApiException.conflict("MP_LINK_CHANGED", "队伍 MP 房间链接已变更，请重新导入");
        }
        Map<Long, IcpcProblem> problemByBeatmap = problemMapper.findByTournament(tournamentId).stream()
                .collect(Collectors.toMap(IcpcProblem::getBeatmapId, p -> p));
        Map<Long, TeamMember> membersByOsuId = entrant.getTeamId() == null ? Map.of()
                : teamMemberMapper.findActiveByTeamId(entrant.getTeamId()).stream()
                        .collect(Collectors.toMap(TeamMember::getOsuUserId, m -> m));

        LocalDateTime now = LocalDateTime.now();
        int poolGamesMatched = 0;
        int importedValid = 0;
        int importedViolations = 0;
        int importedOutOfWindow = 0;
        int skippedExisting = 0;
        int skippedNonPool = 0;
        int skippedUnknownPlayer = 0;

        for (OsuModels.GameInfo game : info.games()) {
            IcpcProblem problem = problemByBeatmap.get(game.beatmapId());
            if (problem == null) {
                skippedNonPool++;
                continue;
            }
            poolGamesMatched++;
            List<OsuModels.ScoreInfo> teamScores = game.scores().stream()
                    .filter(s -> membersByOsuId.containsKey(s.userId()))
                    .toList();
            if (teamScores.isEmpty()) {
                skippedUnknownPlayer += game.scores().size();
                continue;
            }
            skippedUnknownPlayer += (game.scores().size() - teamScores.size());

            Instant gameInstant = game.endTime() != null ? game.endTime() : game.startTime();
            LocalDateTime attemptedAt = gameInstant != null
                    ? LocalDateTime.ofInstant(gameInstant, ZoneId.systemDefault())
                    : now;

            boolean outsideWindow = (cfg.getContestStartAt() != null && attemptedAt.isBefore(cfg.getContestStartAt()))
                    || (cfg.getContestEndAt() != null && attemptedAt.isAfter(cfg.getContestEndAt()));
            int simultaneousCount = teamScores.size();
            IcpcAttemptStatus attemptStatus;
            if (outsideWindow) {
                attemptStatus = IcpcAttemptStatus.OUT_OF_WINDOW;
            } else if (simultaneousCount > cfg.getMaxSimultaneousPlayers()) {
                attemptStatus = IcpcAttemptStatus.VIOLATION_MULTI_PLAYER;
            } else {
                attemptStatus = IcpcAttemptStatus.VALID;
            }

            for (OsuModels.ScoreInfo s : teamScores) {
                if (attemptMapper.countMpGameScore(tournamentId, entrantId, game.id(), s.userId()) > 0) {
                    skippedExisting++;
                    continue;
                }
                TeamMember member = membersByOsuId.get(s.userId());
                IcpcAttempt attempt = new IcpcAttempt();
                attempt.setTournamentId(tournamentId);
                attempt.setEntrantId(entrantId);
                attempt.setProblemId(problem.getId());
                attempt.setPlayerOsuUserId(s.userId());
                attempt.setPlayerUsername(member.getUsername());
                attempt.setScore(Math.max(0L, s.score()));
                attempt.setAccuracy(s.accuracy() == null ? null
                        : BigDecimal.valueOf(s.accuracy()).setScale(2, RoundingMode.HALF_UP));
                attempt.setMaxCombo(s.maxCombo());
                attempt.setPlayedMods(trimMax(s.mods() == null || s.mods().isBlank() ? game.mods() : s.mods(), 32));
                attempt.setPassedMap(s.pass());
                attempt.setAttemptedAt(attemptedAt);
                attempt.setMpMatchId(mpMatchId);
                attempt.setMpGameId(game.id());
                attempt.setSimultaneousPlayerCount(simultaneousCount);
                attempt.setStatus(attemptStatus);
                attempt.setSource(IcpcAttemptSource.MP_IMPORT);
                attempt.setNotes(switch (attemptStatus) {
                    case VIOLATION_MULTI_PLAYER -> "同局 " + simultaneousCount + " 名队员同时上机（上限 "
                            + cfg.getMaxSimultaneousPlayers() + "）";
                    case OUT_OF_WINDOW -> "对局时间不在比赛窗口内";
                    default -> "";
                });
                attemptMapper.insert(attempt);
                switch (attemptStatus) {
                    case VALID -> importedValid++;
                    case VIOLATION_MULTI_PLAYER -> importedViolations++;
                    case OUT_OF_WINDOW -> importedOutOfWindow++;
                    default -> {
                    }
                }
            }
        }

        if (room != null) {
            room.setLastImportedAt(now);
            room.setLastImportNote("games=" + info.games().size() + ", valid=" + importedValid
                    + ", violations=" + importedViolations + ", outOfWindow=" + importedOutOfWindow
                    + ", skipped=" + skippedExisting);
            roomMapper.update(room);
        }

        return new RoomImportSummary(entrantId, entrant.getDisplayName(), mpMatchId,
                info.games().size(), poolGamesMatched,
                importedValid, importedViolations, importedOutOfWindow,
                skippedExisting, skippedNonPool, skippedUnknownPlayer, null);
    }

    // ------------------------------------------------------------- manual attempts & void

    @Transactional
    public AttemptView recordAttempt(long tournamentId, RecordAttemptCommand cmd) {
        lockIcpcTournament(tournamentId, TournamentAuthService.PERM_MATCH);
        IcpcAttempt attempt = recordAttemptInternal(tournamentId, cmd);
        return buildSingleAttemptView(tournamentId, attempt.getId());
    }

    @Transactional
    public IcpcAttempt recordAttemptUnchecked(long tournamentId, RecordAttemptCommand cmd) {
        lockIcpcTournamentNoAuth(tournamentId);
        return recordAttemptInternal(tournamentId, cmd);
    }

    private IcpcAttempt recordAttemptInternal(long tournamentId, RecordAttemptCommand cmd) {
        if (cmd == null) {
            throw ApiException.badRequest("INVALID_ATTEMPT", "请提供尝试记录");
        }
        IcpcConfig cfg = getOrCreateConfigForUpdate(tournamentId);
        if (cfg.getStatus() != IcpcStatus.LIVE) {
            throw ApiException.conflict("ICPC_NOT_LIVE", "只有进行中的比赛可以录入尝试记录");
        }
        Entrant entrant = requireActiveTeamEntrant(tournamentId, cmd.entrantId());
        requireProblem(tournamentId, cmd.problemId());
        TeamMember member = entrant.getTeamId() == null ? null
                : teamMemberMapper.findActiveByTeamId(entrant.getTeamId()).stream()
                        .filter(m -> m.getOsuUserId() == cmd.playerOsuUserId())
                        .findFirst().orElse(null);
        if (member == null) {
            throw ApiException.badRequest("INVALID_PLAYER", "该选手不是此队伍的有效成员");
        }
        if (cmd.score() < 0) {
            throw ApiException.badRequest("INVALID_SCORE", "分数不能为负数");
        }
        LocalDateTime attemptedAt = cmd.attemptedAt() == null ? LocalDateTime.now() : cmd.attemptedAt();
        if ((cfg.getContestStartAt() != null && attemptedAt.isBefore(cfg.getContestStartAt()))
                || (cfg.getContestEndAt() != null && attemptedAt.isAfter(cfg.getContestEndAt()))) {
            throw ApiException.badRequest("OUT_OF_CONTEST_WINDOW", "提交时间必须在比赛时间窗口内");
        }
        int simul = cmd.simultaneousPlayerCount() == null ? 1 : cmd.simultaneousPlayerCount();
        if (simul < 1 || simul > 16) {
            throw ApiException.badRequest("INVALID_SIMUL_COUNT", "同局上机人数须在 1–16 之间");
        }
        IcpcAttemptStatus status = simul > cfg.getMaxSimultaneousPlayers()
                ? IcpcAttemptStatus.VIOLATION_MULTI_PLAYER
                : IcpcAttemptStatus.VALID;

        IcpcAttempt attempt = new IcpcAttempt();
        attempt.setTournamentId(tournamentId);
        attempt.setEntrantId(entrant.getId());
        attempt.setProblemId(cmd.problemId());
        attempt.setPlayerOsuUserId(member.getOsuUserId());
        attempt.setPlayerUsername(member.getUsername());
        attempt.setScore(cmd.score());
        attempt.setAccuracy(cmd.accuracy() == null ? null : cmd.accuracy().setScale(2, RoundingMode.HALF_UP));
        attempt.setMaxCombo(cmd.maxCombo());
        attempt.setPlayedMods(trimMax(cmd.playedMods() == null ? "" : cmd.playedMods().trim().toUpperCase(Locale.ROOT), 32));
        attempt.setPassedMap(cmd.passedMap() == null || cmd.passedMap());
        attempt.setAttemptedAt(attemptedAt);
        attempt.setSimultaneousPlayerCount(simul);
        attempt.setStatus(status);
        attempt.setSource(IcpcAttemptSource.MANUAL);
        attempt.setNotes(trimMax(cmd.notes() == null ? "" : cmd.notes(), 500));
        attemptMapper.insert(attempt);
        return attempt;
    }

    @Transactional
    public AttemptView voidAttempt(long tournamentId, long attemptId, VoidAttemptCommand cmd) {
        lockIcpcTournament(tournamentId, TournamentAuthService.PERM_MATCH);
        IcpcConfig cfg = getOrCreateConfigForUpdate(tournamentId);
        if (cfg.getStatus() != IcpcStatus.LIVE) {
            throw ApiException.conflict("ICPC_NOT_LIVE", "只有进行中的比赛可以作废尝试记录");
        }
        IcpcAttempt attempt = attemptMapper.findById(attemptId, tournamentId)
                .orElseThrow(() -> ApiException.notFound("尝试记录不存在"));
        if (attempt.getStatus() == IcpcAttemptStatus.VOID) {
            throw ApiException.conflict("ATTEMPT_ALREADY_VOID", "该记录已作废");
        }
        String note = cmd == null || isBlank(cmd.notes()) ? attempt.getNotes() : trimMax(cmd.notes(), 500);
        attemptMapper.updateStatusAndNotes(attemptId, tournamentId, IcpcAttemptStatus.VOID, note);
        return buildSingleAttemptView(tournamentId, attemptId);
    }

    // ------------------------------------------------------------- helpers

    private AttemptView buildSingleAttemptView(long tournamentId, long attemptId) {
        IcpcConfig cfg = findOrDefaultConfig(tournamentId);
        RosterBundle bundle = loadRoster(tournamentId);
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

    private IcpcProblem insertProblem(long tournamentId, ProblemInputCommand cmd) {
        if (cmd == null) {
            throw ApiException.badRequest("INVALID_PROBLEM", "请提供题目信息");
        }
        if (cmd.beatmapId() <= 0) {
            throw ApiException.badRequest("INVALID_BEATMAP_ID", "谱面 ID 必须为正整数");
        }
        List<IcpcProblem> existing = problemMapper.findByTournament(tournamentId);
        if (existing.size() >= MAX_PROBLEMS) {
            throw ApiException.badRequest("TOO_MANY_PROBLEMS", "单场最多支持 26 张图（A–Z）");
        }
        int sortOrder = cmd.sortOrder() != null ? cmd.sortOrder() : nextSortOrder(existing);
        validateSortOrder(sortOrder);
        String code = !isBlank(cmd.code()) ? normalizeCode(cmd.code()) : String.valueOf((char) ('A' + sortOrder - 1));
        String artist = trimMax(cmd.artist() == null ? "" : cmd.artist(), 255);
        String title = trimMax(cmd.title() == null ? "" : cmd.title(), 255);
        if (artist.isEmpty() && title.isEmpty()) {
            throw ApiException.badRequest("BEATMAP_METADATA_REQUIRED", "请填写谱面曲名与曲师，或配置 osu! API 自动拉取");
        }
        String balloon = !isBlank(cmd.balloonColor())
                ? trimMax(cmd.balloonColor(), 16)
                : BALLOON_PALETTE[(sortOrder - 1) % BALLOON_PALETTE.length];

        IcpcProblem p = new IcpcProblem();
        p.setTournamentId(tournamentId);
        p.setCode(code);
        p.setSortOrder(sortOrder);
        p.setBalloonColor(balloon);
        p.setBeatmapId(cmd.beatmapId());
        p.setBeatmapsetId(cmd.beatmapsetId());
        p.setArtist(artist);
        p.setTitle(title);
        p.setVersion(trimMax(cmd.version() == null ? "" : cmd.version(), 255));
        p.setMapper(trimMax(cmd.mapper() == null ? "" : cmd.mapper(), 128));
        p.setStarRating(cmd.starRating() == null ? null : cmd.starRating().setScale(2, RoundingMode.HALF_UP));
        p.setTotalLength(cmd.totalLength());
        p.setBpm(cmd.bpm() == null ? null : cmd.bpm().setScale(2, RoundingMode.HALF_UP));
        p.setModSpec(normalizeModSpec(cmd.modSpec()));
        p.setMapStatus(trimMax(cmd.mapStatus() == null ? "" : cmd.mapStatus(), 24).toUpperCase(Locale.ROOT));
        p.setNotes(trimMax(cmd.notes() == null ? "" : cmd.notes(), 500));
        ensureUniqueProblemKeys(tournamentId, p, null);
        problemMapper.insert(p);
        return p;
    }

    private ProblemInputCommand enrichBeatmapIfNeeded(ProblemInputCommand cmd) {
        if (cmd == null || cmd.beatmapId() <= 0) {
            return cmd;
        }
        if (!isBlank(cmd.artist()) && !isBlank(cmd.title())) {
            return cmd;
        }
        OsuModels.BeatmapInfo info = osuApiClient.getBeatmap(cmd.beatmapId());
        return new ProblemInputCommand(
                cmd.code(), cmd.sortOrder(), cmd.balloonColor(),
                info.id(),
                cmd.beatmapsetId() != null ? cmd.beatmapsetId() : info.beatmapsetId(),
                !isBlank(cmd.artist()) ? cmd.artist() : info.artist(),
                !isBlank(cmd.title()) ? cmd.title() : info.title(),
                !isBlank(cmd.version()) ? cmd.version() : info.version(),
                !isBlank(cmd.mapper()) ? cmd.mapper() : info.mapper(),
                cmd.starRating() != null ? cmd.starRating() : info.starRating(),
                cmd.totalLength() != null ? cmd.totalLength() : info.totalLength(),
                cmd.bpm() != null ? cmd.bpm() : info.bpm(),
                cmd.modSpec(), cmd.mapStatus(), cmd.notes());
    }

    private void ensureUniqueProblemKeys(long tournamentId, IcpcProblem candidate, Long ignoreId) {
        for (IcpcProblem other : problemMapper.findByTournament(tournamentId)) {
            if (ignoreId != null && Objects.equals(other.getId(), ignoreId)) continue;
            if (other.getCode().equalsIgnoreCase(candidate.getCode())) {
                throw ApiException.conflict("DUPLICATE_PROBLEM_CODE", "题号 " + candidate.getCode() + " 已存在");
            }
            if (Objects.equals(other.getSortOrder(), candidate.getSortOrder())) {
                throw ApiException.conflict("DUPLICATE_PROBLEM_ORDER", "题目顺序 " + candidate.getSortOrder() + " 已被占用");
            }
            if (Objects.equals(other.getBeatmapId(), candidate.getBeatmapId())) {
                throw ApiException.conflict("DUPLICATE_BEATMAP", "谱面 ID " + candidate.getBeatmapId() + " 已在图池中");
            }
        }
    }

    private static void requireUnlockedProblemChange(IcpcProblem p, ProblemInputCommand cmd) {
        if ((cmd.beatmapId() > 0 && cmd.beatmapId() != p.getBeatmapId())
                || (!isBlank(cmd.code()) && !normalizeCode(cmd.code()).equals(p.getCode()))
                || (cmd.sortOrder() != null && !cmd.sortOrder().equals(p.getSortOrder()))
                || (!isBlank(cmd.modSpec()) && !normalizeModSpec(cmd.modSpec()).equals(p.getModSpec()))) {
            throw ApiException.conflict("PROBLEM_LOCKED", "题目已开赛或已有尝试记录，只能修改气球色和备注");
        }
    }

    private static boolean hasLockedRuleChanges(IcpcConfig cfg, ConfigCommand cmd) {
        return (cmd.contestStartAt() != null && !cmd.contestStartAt().equals(cfg.getContestStartAt()))
                || (cmd.contestEndAt() != null && !cmd.contestEndAt().equals(cfg.getContestEndAt()))
                || (cmd.durationMinutes() != null && !cmd.durationMinutes().equals(cfg.getDurationMinutes()))
                || (cmd.solversRequired() != null && !cmd.solversRequired().equals(cfg.getSolversRequired()))
                || (cmd.passScoreThreshold() != null && !cmd.passScoreThreshold().equals(cfg.getPassScoreThreshold()))
                || (cmd.penaltyScoreThreshold() != null && !cmd.penaltyScoreThreshold().equals(cfg.getPenaltyScoreThreshold()))
                || (cmd.wrongAttemptPenaltyMinutes() != null && !cmd.wrongAttemptPenaltyMinutes().equals(cfg.getWrongAttemptPenaltyMinutes()))
                || (cmd.maxSimultaneousPlayers() != null && !cmd.maxSimultaneousPlayers().equals(cfg.getMaxSimultaneousPlayers()));
    }

    private static void validateConfig(Tournament t, IcpcConfig cfg) {
        int maxTeamSize = t.getTeamMaxSize() == null ? 3 : t.getTeamMaxSize();
        if (cfg.getDurationMinutes() < 10 || cfg.getDurationMinutes() > 1440) {
            throw ApiException.badRequest("INVALID_CONFIG", "比赛时长须在 10–1440 分钟之间");
        }
        if (cfg.getSolversRequired() < 1 || cfg.getSolversRequired() > maxTeamSize) {
            throw ApiException.badRequest("INVALID_CONFIG", "每图需过人数须在 1–" + maxTeamSize + " 之间");
        }
        if (cfg.getPassScoreThreshold() < 1 || cfg.getPassScoreThreshold() > 10_000_000L) {
            throw ApiException.badRequest("INVALID_CONFIG", "过图分数线须在 1–10,000,000 之间");
        }
        if (cfg.getPenaltyScoreThreshold() < 0 || cfg.getPenaltyScoreThreshold() > cfg.getPassScoreThreshold()) {
            throw ApiException.badRequest("INVALID_CONFIG", "罚时阈值须满足 0 ≤ 罚时线 ≤ 过图线");
        }
        if (cfg.getWrongAttemptPenaltyMinutes() < 0 || cfg.getWrongAttemptPenaltyMinutes() > 180) {
            throw ApiException.badRequest("INVALID_CONFIG", "每次失败罚时须在 0–180 分钟之间");
        }
        if (cfg.getMaxSimultaneousPlayers() < 1 || cfg.getMaxSimultaneousPlayers() > 16) {
            throw ApiException.badRequest("INVALID_CONFIG", "同局最大上机人数须在 1–16 之间");
        }
        if (cfg.getFreezeMinutesBeforeEnd() < 0 || cfg.getFreezeMinutesBeforeEnd() > cfg.getDurationMinutes()) {
            throw ApiException.badRequest("INVALID_CONFIG", "封榜时长须在 0–比赛总时长之间");
        }
        if (cfg.getContestStartAt() != null && cfg.getContestEndAt() != null
                && !cfg.getContestStartAt().isBefore(cfg.getContestEndAt())) {
            throw ApiException.badRequest("INVALID_CONFIG", "比赛开始时间必须早于结束时间");
        }
    }

    private Tournament lockIcpcTournament(long tournamentId, String permission) {
        Tournament t = tournamentService.lockTournament(tournamentId);
        ensureIcpc(t);
        auth.requirePermission(tournamentId, permission);
        auth.requireNotArchived(t);
        return t;
    }

    private void lockIcpcTournamentNoAuth(long tournamentId) {
        Tournament t = tournamentService.lockTournament(tournamentId);
        ensureIcpc(t);
    }

    private IcpcConfig findOrDefaultConfig(long tournamentId) {
        return configMapper.findByTournament(tournamentId).orElseGet(() -> {
            IcpcConfig def = new IcpcConfig();
            def.setTournamentId(tournamentId);
            return def;
        });
    }

    private IcpcConfig getOrCreateConfigForUpdate(long tournamentId) {
        return configMapper.findByTournamentForUpdate(tournamentId).orElseGet(() -> {
            IcpcConfig cfg = new IcpcConfig();
            cfg.setTournamentId(tournamentId);
            configMapper.insert(cfg);
            return configMapper.findByTournamentForUpdate(tournamentId).orElseThrow();
        });
    }

    private IcpcProblem requireProblem(long tournamentId, long problemId) {
        return problemMapper.findById(problemId)
                .filter(p -> Objects.equals(p.getTournamentId(), tournamentId))
                .orElseThrow(() -> ApiException.notFound("题目不存在"));
    }

    private Entrant requireActiveTeamEntrant(long tournamentId, long entrantId) {
        return entrantMapper.findActiveByTournament(tournamentId).stream()
                .filter(e -> "TEAM".equals(e.getKind()) && Objects.equals(e.getId(), entrantId))
                .findFirst()
                .orElseThrow(() -> ApiException.notFound("队伍参赛资格不存在"));
    }

    private boolean isCaptainOfEntrant(Entrant entrant, long userId) {
        if (entrant.getTeamId() == null) return false;
        Team team = teamMapper.findById(entrant.getTeamId()).orElse(null);
        return team != null && Objects.equals(team.getCaptainUserId(), userId);
    }

    private record RosterBundle(
            List<IcpcScoringEngine.TeamInput> teamInputs,
            Map<Long, String> entrantNames,
            Map<Long, List<TeamMemberBrief>> membersByEntrant,
            Map<Long, Long> entrantByOsuUserId
    ) {
    }

    private RosterBundle loadRoster(long tournamentId) {
        List<Entrant> activeTeams = entrantMapper.findActiveByTournament(tournamentId).stream()
                .filter(e -> "TEAM".equals(e.getKind()))
                .toList();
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
            List<TeamMemberBrief> briefs = ms.stream()
                    .map(m -> new TeamMemberBrief(m.getOsuUserId(), m.getUsername(), m.getMemberRole().name()))
                    .toList();
            membersByEntrant.put(e.getId(), briefs);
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

    private boolean isStaffViewer(long tournamentId, AuthUser viewer) {
        if (viewer == null) return false;
        return auth.hasPermission(tournamentId, viewer, TournamentAuthService.PERM_MATCH)
                || auth.hasPermission(tournamentId, viewer, TournamentAuthService.PERM_MANAGE)
                || auth.hasPermission(tournamentId, viewer, TournamentAuthService.PERM_MAPPOOL);
    }

    private static ConfigView toConfigView(IcpcConfig cfg, LocalDateTime freezeStartAt, boolean frozen) {
        return new ConfigView(
                cfg.getStatus(), cfg.getContestStartAt(), cfg.getContestEndAt(),
                cfg.getDurationMinutes(), cfg.getSolversRequired(),
                cfg.getPassScoreThreshold(), cfg.getPenaltyScoreThreshold(),
                cfg.getWrongAttemptPenaltyMinutes(), cfg.getMaxSimultaneousPlayers(),
                cfg.getFreezeMinutesBeforeEnd(), freezeStartAt,
                Boolean.TRUE.equals(cfg.getProblemsPublished()), frozen,
                Boolean.TRUE.equals(cfg.getScoreboardUnfrozen()),
                cfg.getNotes() == null ? "" : cfg.getNotes());
    }

    private static ProblemView toProblemView(IcpcProblem p, IcpcScoringEngine.ProblemStats stats) {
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

    private static long parseMpMatchId(String link) {
        if (link == null || link.isBlank()) {
            throw ApiException.badRequest("INVALID_MP_LINK", "请填写 MP 房间链接或 ID");
        }
        Matcher m = MP_LINK_PATTERN.matcher(link.trim());
        if (!m.find()) {
            throw ApiException.badRequest("INVALID_MP_LINK", "无法从链接中识别 MP 房间 ID");
        }
        return Long.parseLong(m.group(1));
    }

    private static int nextSortOrder(List<IcpcProblem> existing) {
        Set<Integer> used = existing.stream().map(IcpcProblem::getSortOrder).collect(Collectors.toSet());
        for (int i = 1; i <= MAX_PROBLEMS; i++) {
            if (!used.contains(i)) return i;
        }
        throw ApiException.badRequest("TOO_MANY_PROBLEMS", "单场最多支持 26 张图（A–Z）");
    }

    private static void validateSortOrder(int sortOrder) {
        if (sortOrder < 1 || sortOrder > MAX_PROBLEMS) {
            throw ApiException.badRequest("INVALID_PROBLEM_ORDER", "题目顺序须在 1–26 之间");
        }
    }

    private static String normalizeCode(String raw) {
        String code = raw.trim().toUpperCase(Locale.ROOT);
        if (code.isEmpty() || code.length() > 8) {
            throw ApiException.badRequest("INVALID_PROBLEM_CODE", "题号长度须在 1–8 个字符之间");
        }
        return code;
    }

    private static String normalizeModSpec(String raw) {
        if (isBlank(raw)) return "NM";
        return trimMax(raw.trim().toUpperCase(Locale.ROOT), 32);
    }

    private static String trimMax(String raw, int max) {
        if (raw == null) return "";
        String t = raw.trim();
        return t.length() <= max ? t : t.substring(0, max);
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    private static void ensureIcpc(Tournament t) {
        if (t.getFormat() != TournamentFormat.ICPC) {
            throw ApiException.conflict("FORMAT_MISMATCH", "本赛事不是 ICPC 赛制");
        }
    }
}
