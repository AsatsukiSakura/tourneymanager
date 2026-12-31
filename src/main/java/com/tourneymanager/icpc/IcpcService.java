package com.tourneymanager.icpc;

import com.tourneymanager.auth.AuthUser;
import com.tourneymanager.auth.TournamentAuthService;
import com.tourneymanager.common.ApiException;
import com.tourneymanager.osu.OsuApiClient;
import com.tourneymanager.osu.OsuModels;
import com.tourneymanager.osu.MpLinkParser;
import static com.tourneymanager.icpc.IcpcRules.*;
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
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class IcpcService {
    private static final int MAX_PROBLEMS = 26;
    private static final String[] BALLOON_PALETTE = {
            "#EF4444", "#F97316", "#F59E0B", "#EAB308", "#84CC16",
            "#22C55E", "#10B981", "#14B8A6", "#06B6D4", "#3B82F6",
            "#6366F1", "#8B5CF6", "#EC4899"
    };

    private final IcpcBoardReader reader;
    private final IcpcConfigMapper configMapper;
    private final IcpcRosterMapper rosterMapper;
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
            IcpcStatus status, long runNumber,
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

    @lombok.Getter
    @lombok.Setter
    public static class ConfigCommand {
        private LocalDateTime contestStartAt;
        private LocalDateTime contestEndAt;
        private Integer durationMinutes;
        private Integer solversRequired;
        private Long passScoreThreshold;
        private Long penaltyScoreThreshold;
        private Integer wrongAttemptPenaltyMinutes;
        private Integer maxSimultaneousPlayers;
        private Integer freezeMinutesBeforeEnd;
        private Boolean problemsPublished;
        private String notes;

        @com.fasterxml.jackson.annotation.JsonIgnore
        private boolean startProvided;
        @com.fasterxml.jackson.annotation.JsonIgnore
        private boolean endProvided;

        public void setContestStartAt(LocalDateTime value) {
            startProvided = true;
            contestStartAt = contestTime(value);
        }

        public void setContestEndAt(LocalDateTime value) {
            endProvided = true;
            contestEndAt = contestTime(value);
        }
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

    public record ImportRoomCommand(String mpLink, Long expectedMatchId, Long expectedRunNumber) {
    }

    public record RoomImportSummary(
            long entrantId, String teamName, long mpMatchId,
            int gamesFetched, int poolGamesMatched,
            int importedValid, int importedViolations, int importedOutOfWindow,
            int skippedExisting, int skippedNonPool, int skippedUnknownPlayer, int skippedUnverifiedTime,
            String error
    ) {
    }

    public record BatchImportSummary(int roomsAttempted, int roomsSucceeded, int roomsFailed,
                                     List<RoomImportSummary> results) {
    }

    public record RecordAttemptCommand(
            long entrantId, long problemId, long playerOsuUserId,
            Long score, BigDecimal accuracy, Integer maxCombo,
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
        return reader.buildBoard(tournamentId, findOrDefaultConfig(tournamentId), viewer, isStaff, includeFrozen && isStaff, LocalDateTime.now(), false).board();
    }

    public record ConsoleView(BoardView board, List<AttemptView> attempts) {}

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ConsoleView console(long tournamentId, boolean includeFrozen) {
        Tournament t = tournamentService.requireVisible(tournamentId);
        ensureIcpc(t);
        AuthUser viewer = auth.requireAuthUser();
        if (!isStaffViewer(tournamentId, viewer)) {
            throw ApiException.forbidden("FORBIDDEN", "仅赛事工作人员可查看评审台");
        }
        return reader.buildBoard(tournamentId, findOrDefaultConfig(tournamentId), viewer, includeFrozen, includeFrozen, LocalDateTime.now(), true);
    }

    /** Internal board loader that skips HTTP session lookup (for dev seeder / unit checks). */
    public BoardView boardUnchecked(long tournamentId, boolean revealFrozen) {
        Tournament t = tournamentService.requireEntity(tournamentId);
        ensureIcpc(t);
        return reader.buildBoard(tournamentId, findOrDefaultConfig(tournamentId), null, true, revealFrozen, LocalDateTime.now(), false).board();
    }

    public List<AttemptView> attempts(long tournamentId, Long entrantId, Long problemId,
                                      IcpcAttemptStatus statusFilter, boolean includeFrozen) {
        Tournament t = tournamentService.requireVisible(tournamentId);
        ensureIcpc(t);
        AuthUser viewer = auth.currentUser().orElse(null);
        return reader.attempts(tournamentId, findOrDefaultConfig(tournamentId), isStaffViewer(tournamentId, viewer),
                includeFrozen, entrantId, problemId, statusFilter);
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
            if (Boolean.FALSE.equals(cmd.getProblemsPublished())) {
                throw ApiException.conflict("ICPC_CONFIG_LOCKED", "比赛开始后不能撤回题面发布");
            }
            if (cmd.getFreezeMinutesBeforeEnd() != null
                    && !cmd.getFreezeMinutesBeforeEnd().equals(cfg.getFreezeMinutesBeforeEnd())) {
                if (status == IcpcStatus.COMPLETED || IcpcScoringEngine.isFrozen(cfg, LocalDateTime.now())) {
                    throw ApiException.conflict("ICPC_FREEZE_LOCKED", "封榜已生效或比赛已结束，不能修改封榜时长");
                }
            }
        }

        if (cmd.isStartProvided()) cfg.setContestStartAt(cmd.getContestStartAt());
        if (cmd.isEndProvided()) cfg.setContestEndAt(cmd.getContestEndAt());
        if (cmd.getDurationMinutes() != null) cfg.setDurationMinutes(cmd.getDurationMinutes());
        if (cmd.getSolversRequired() != null) cfg.setSolversRequired(cmd.getSolversRequired());
        if (cmd.getPassScoreThreshold() != null) cfg.setPassScoreThreshold(cmd.getPassScoreThreshold());
        if (cmd.getPenaltyScoreThreshold() != null) cfg.setPenaltyScoreThreshold(cmd.getPenaltyScoreThreshold());
        if (cmd.getWrongAttemptPenaltyMinutes() != null) cfg.setWrongAttemptPenaltyMinutes(cmd.getWrongAttemptPenaltyMinutes());
        if (cmd.getMaxSimultaneousPlayers() != null) cfg.setMaxSimultaneousPlayers(cmd.getMaxSimultaneousPlayers());
        if (cmd.getFreezeMinutesBeforeEnd() != null) cfg.setFreezeMinutesBeforeEnd(cmd.getFreezeMinutesBeforeEnd());
        if (cmd.getProblemsPublished() != null) cfg.setProblemsPublished(cmd.getProblemsPublished());
        if (cmd.getNotes() != null) cfg.setNotes(trimMax(cmd.getNotes(), 500));

        validateConfig(t, cfg);
        configMapper.update(cfg);
        LocalDateTime now = LocalDateTime.now();
        return IcpcBoardReader.toConfigView(cfg, IcpcScoringEngine.freezeStartAt(cfg), IcpcScoringEngine.isFrozen(cfg, now));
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
        return IcpcBoardReader.toProblemView(saved, null);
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
        return saved.stream().map(p -> IcpcBoardReader.toProblemView(p, null)).toList();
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
                if (enriched.beatmapId() != p.getBeatmapId()) {
                    // Partial metadata for the new map must never inherit fields from the old map.
                    p.setBeatmapsetId(null);
                    p.setVersion("");
                    p.setMapper("");
                    p.setStarRating(null);
                    p.setTotalLength(null);
                    p.setBpm(null);
                    p.setMapStatus("");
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
        return IcpcBoardReader.toProblemView(updated, null);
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
        Tournament tournament = lockIcpcTournamentNoAuth(tournamentId);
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
                : contestTime(defaultStartAt != null ? defaultStartAt : LocalDateTime.now());
        LocalDateTime endAt = cfg.getContestEndAt() != null
                ? cfg.getContestEndAt()
                : startAt.plusMinutes(cfg.getDurationMinutes());
        cfg.setContestStartAt(startAt);
        cfg.setContestEndAt(endAt);
        validateConfig(tournament, cfg);
        var sizes = teamMemberMapper.findActiveByTournament(tournamentId).stream()
                .collect(Collectors.groupingBy(TeamMember::getTeamId, Collectors.counting()));
        for (Entrant team : activeTeams) {
            long size = sizes.getOrDefault(team.getTeamId(), 0L);
            if (size < cfg.getSolversRequired() || size < tournament.getTeamMinSize()
                    || size > tournament.getTeamMaxSize()) {
                throw ApiException.conflict("ICPC_TEAM_SIZE", team.getDisplayName() + " 的实际人数不满足组队或过图要求");
            }
        }
        rosterMapper.capture(tournamentId);
        cfg.setRunNumber(cfg.getRunNumber() + 1);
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

    public record ResetPreview(Long tournamentId, Long count, Long revision) {}

    @Transactional
    public ResetPreview resetPreview(long tournamentId) {
        lockIcpcTournament(tournamentId, TournamentAuthService.PERM_MANAGE);
        var cfg = getOrCreateConfigForUpdate(tournamentId);
        return new ResetPreview(tournamentId, attemptMapper.countByTournament(tournamentId), cfg.getRevision());
    }

    @Transactional
    public BoardView reset(long tournamentId, ResetPreview confirmation) {
        lockIcpcTournament(tournamentId, TournamentAuthService.PERM_MANAGE);
        IcpcConfig cfg = getOrCreateConfigForUpdate(tournamentId);
        if (cfg.getStatus() == IcpcStatus.SETUP) {
            throw ApiException.conflict("INVALID_ICPC_STATUS", "比赛尚未开始，无需重置");
        }
        var current = new ResetPreview(tournamentId, attemptMapper.countByTournament(tournamentId), cfg.getRevision());
        if (!current.equals(confirmation)) {
            throw ApiException.conflict("ICPC_RESET_STALE", "比赛或提交已变更，请重新确认重置范围");
        }
        attemptMapper.deleteByTournament(tournamentId);
        rosterMapper.clear(tournamentId);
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
        var parsed = MpLinkParser.parse(rawLink, true);
        Long mpMatchId = parsed.matchId();
        String canonicalLink = parsed.link();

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
            if (!Objects.equals(mpMatchId, room.getMpMatchId())) {
                room.setLastImportedAt(null);
                room.setLastImportNote("");
            }
            room.setMpLink(canonicalLink);
            room.setMpMatchId(mpMatchId);
            roomMapper.update(room);
        }
        Team team = entrant.getTeamId() == null ? null : teamMapper.findById(entrant.getTeamId()).orElse(null);
        return new TeamRoomView(entrant.getId(), entrant.getDisplayName(),
                team == null ? null : team.getTag(),
                room.getMpLink(), room.getMpMatchId(), room.getLastImportedAt(),
                room.getLastImportNote(), IcpcBoardReader.memberViews(teamMemberMapper.findActiveByTeamId(entrant.getTeamId())));
    }

    @Transactional(propagation = Propagation.SUPPORTS)
    public RoomImportSummary importRoomFromMp(long tournamentId, long entrantId, ImportRoomCommand cmd) {
        record Snapshot(long mpMatchId, boolean usingBoundLink, long runNumber) {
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
            Long matchId = useBound ? (room == null ? null : room.getMpMatchId()) : MpLinkParser.parse(cmd.mpLink(), false).matchId();
            if (matchId == null) {
                throw ApiException.badRequest("MP_LINK_REQUIRED", "请先绑定该队的 MP 房间链接");
            }
            if (cmd != null && cmd.expectedMatchId() != null && (!useBound || !cmd.expectedMatchId().equals(matchId))) {
                throw ApiException.conflict("MP_LINK_CHANGED", "队伍 MP 房间链接已变更，请重新导入");
            }
            if (cmd != null && cmd.expectedRunNumber() != null && cmd.expectedRunNumber() != cfg.getRunNumber()) {
                throw ApiException.conflict("ICPC_RUN_CHANGED", "比赛已重开，请重新同步");
            }
            return new Snapshot(matchId, useBound, cfg.getRunNumber());
        });

        OsuModels.MatchInfo info = osuApiClient.getMatch(snap.mpMatchId());
        return transactions.execute(status -> persistRoomImport(tournamentId, entrantId, snap.mpMatchId(),
                snap.usingBoundLink(), info, snap.runNumber()));
    }

    @Transactional(propagation = Propagation.SUPPORTS)
    public BatchImportSummary importAllRoomsFromMp(long tournamentId) {
        record BoundTarget(long entrantId, String teamName, long mpMatchId, long runNumber) {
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
                            r.getMpMatchId(), cfg.getRunNumber()))
                    .toList();
        });

        List<RoomImportSummary> results = new ArrayList<>(targets.size());
        int succeeded = 0;
        int failed = 0;
        for (BoundTarget target : targets) {
            try {
                OsuModels.MatchInfo info = osuApiClient.getMatch(target.mpMatchId());
                RoomImportSummary sum = transactions.execute(status ->
                        persistRoomImport(tournamentId, target.entrantId(), target.mpMatchId(), true, info, target.runNumber()));
                results.add(sum);
                succeeded++;
            } catch (RuntimeException ex) {
                failed++;
                results.add(new RoomImportSummary(target.entrantId(), target.teamName(), target.mpMatchId(),
                        0, 0, 0, 0, 0, 0, 0, 0, 0, ex instanceof ApiException api ? api.code() : "IMPORT_FAILED"));
                if (ex instanceof ApiException api && Set.of("UNAUTHORIZED", "FORBIDDEN", "TOURNAMENT_ARCHIVED",
                        "ICPC_NOT_LIVE", "ICPC_RUN_CHANGED", "FORMAT_MISMATCH").contains(api.code())) break;
            }
        }
        return new BatchImportSummary(results.size(), succeeded, failed, List.copyOf(results));
    }

    private RoomImportSummary persistRoomImport(long tournamentId, long entrantId, long mpMatchId,
                                                boolean usingBoundLink, OsuModels.MatchInfo info,
                                                long expectedRunNumber) {
        lockIcpcTournament(tournamentId, TournamentAuthService.PERM_MATCH);
        IcpcConfig cfg = getOrCreateConfigForUpdate(tournamentId);
        if (cfg.getRunNumber() != expectedRunNumber) {
            throw ApiException.conflict("ICPC_RUN_CHANGED", "比赛已重开，请重新同步");
        }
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
        int skippedUnverifiedTime = 0;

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
            if (gameInstant == null || gameInstant.isAfter(Instant.now())) {
                skippedUnverifiedTime++;
                continue;
            }
            LocalDateTime attemptedAt = contestTime(LocalDateTime.ofInstant(gameInstant, ZoneId.systemDefault()));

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

        if (importedValid + importedViolations + importedOutOfWindow > 0) {
            configMapper.bumpRevision(tournamentId);
        }
        if (room != null) {
            room.setLastImportedAt(now);
            room.setLastImportNote("games=" + info.games().size() + ", valid=" + importedValid
                    + ", violations=" + importedViolations + ", outOfWindow=" + importedOutOfWindow
                    + ", skipped=" + skippedExisting + ", unverifiedTime=" + skippedUnverifiedTime);
            roomMapper.update(room);
        }

        return new RoomImportSummary(entrantId, entrant.getDisplayName(), mpMatchId,
                info.games().size(), poolGamesMatched,
                importedValid, importedViolations, importedOutOfWindow,
                skippedExisting, skippedNonPool, skippedUnknownPlayer, skippedUnverifiedTime, null);
    }

    // ------------------------------------------------------------- manual attempts & void

    @Transactional
    public AttemptView recordAttempt(long tournamentId, RecordAttemptCommand cmd) {
        lockIcpcTournament(tournamentId, TournamentAuthService.PERM_MATCH);
        IcpcAttempt attempt = recordAttemptInternal(tournamentId, cmd);
        return reader.buildSingleAttemptView(tournamentId, findOrDefaultConfig(tournamentId), attempt.getId());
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
        LocalDateTime now = LocalDateTime.now();
        validateAttempt(cmd, now);
        LocalDateTime attemptedAt = contestTime(cmd.attemptedAt() == null ? now : cmd.attemptedAt());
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
        configMapper.bumpRevision(tournamentId);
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
        configMapper.bumpRevision(tournamentId);
        return reader.buildSingleAttemptView(tournamentId, cfg, attemptId);
    }

    // ------------------------------------------------------------- helpers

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
        if (info.id() != cmd.beatmapId()) {
            throw ApiException.upstream("INVALID_BEATMAP_ID", "返回的谱面与请求 ID 不一致");
        }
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
                cmd.modSpec(),
                !isBlank(cmd.mapStatus()) ? cmd.mapStatus() : info.status(),
                cmd.notes());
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

    private Tournament lockIcpcTournament(long tournamentId, String permission) {
        Tournament t = tournamentService.lockTournament(tournamentId);
        ensureIcpc(t);
        auth.requirePermission(tournamentId, permission);
        auth.requireNotArchived(t);
        return t;
    }

    private Tournament lockIcpcTournamentNoAuth(long tournamentId) {
        Tournament t = tournamentService.lockTournament(tournamentId);
        ensureIcpc(t);
        return t;
    }

    private IcpcConfig findOrDefaultConfig(long tournamentId) {
        return configMapper.findByTournament(tournamentId).orElseGet(() -> defaultConfig(tournamentId));
    }

    private IcpcConfig defaultConfig(long tournamentId) {
        IcpcConfig cfg = new IcpcConfig();
        cfg.setTournamentId(tournamentId);
        if (Integer.valueOf(1).equals(tournamentService.requireEntity(tournamentId).getTeamMinSize())) {
            cfg.setSolversRequired(1);
        }
        return cfg;
    }

    private IcpcConfig getOrCreateConfigForUpdate(long tournamentId) {
        return configMapper.findByTournamentForUpdate(tournamentId).orElseGet(() -> {
            IcpcConfig cfg = defaultConfig(tournamentId);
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

    private boolean isStaffViewer(long tournamentId, AuthUser viewer) {
        if (viewer == null) return false;
        return auth.hasPermission(tournamentId, viewer, TournamentAuthService.PERM_MATCH)
                || auth.hasPermission(tournamentId, viewer, TournamentAuthService.PERM_MANAGE)
                || auth.hasPermission(tournamentId, viewer, TournamentAuthService.PERM_MAPPOOL);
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
