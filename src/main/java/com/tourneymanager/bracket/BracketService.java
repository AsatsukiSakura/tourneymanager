package com.tourneymanager.bracket;

import com.tourneymanager.auth.AuthUser;
import com.tourneymanager.auth.TournamentAuthService;
import com.tourneymanager.common.ApiException;
import com.tourneymanager.draft.DraftSession;
import com.tourneymanager.draft.DraftSessionMapper;
import com.tourneymanager.draft.DraftStatus;
import com.tourneymanager.mappool.Mappool;
import com.tourneymanager.mappool.MappoolMapper;
import com.tourneymanager.mappool.MappoolService;
import com.tourneymanager.mappool.MappoolSlot;
import com.tourneymanager.mappool.MappoolSlotMapper;
import com.tourneymanager.mappool.Stage;
import com.tourneymanager.mappool.StageMapper;
import com.tourneymanager.mappool.StageType;
import com.tourneymanager.osu.MpLinkParser;
import com.tourneymanager.osu.OsuApiClient;
import com.tourneymanager.osu.OsuModels.GameInfo;
import com.tourneymanager.osu.OsuModels.MatchInfo;
import com.tourneymanager.osu.OsuModels.ScoreInfo;
import com.tourneymanager.prelim.GroupStageService;
import com.tourneymanager.prelim.SwissStageService;
import com.tourneymanager.registration.Entrant;
import com.tourneymanager.registration.EntrantMapper;
import com.tourneymanager.team.TeamMember;
import com.tourneymanager.team.TeamMemberMapper;
import com.tourneymanager.tournament.BracketType;
import com.tourneymanager.tournament.PrelimFormat;
import com.tourneymanager.tournament.Tournament;
import com.tourneymanager.tournament.TournamentFormat;
import com.tourneymanager.tournament.TournamentMapper;
import com.tourneymanager.tournament.TournamentService;
import com.tourneymanager.tournament.TournamentStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.*;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class BracketService {
    private static final Set<Integer> VALID_BEST_OF = Set.of(1, 3, 5, 7, 9, 11, 13, 15);

    private final BracketMatchMapper matchMapper;
    private final MatchGameMapper gameMapper;
    private final MatchBanPickMapper banPickMapper;
    private final EntrantMapper entrantMapper;
    private final TeamMemberMapper teamMemberMapper;
    private final StageMapper stageMapper;
    private final MappoolMapper mappoolMapper;
    private final MappoolSlotMapper slotMapper;
    private final TournamentMapper tournamentMapper;
    private final TournamentService tournamentService;
    private final TournamentAuthService auth;
    private final OsuApiClient osuApiClient;
    private final TransactionTemplate transactions;
    private final DraftSessionMapper draftSessionMapper;
    private final GroupStageService groupStageService;
    private final SwissStageService swissStageService;

    // ---------------------------------------------------------------- records

    public record GenerateCommand(BracketType bracketType, Boolean force, Integer bestOf, Boolean grandFinalResetEnabled) {
        public GenerateCommand(BracketType bracketType, Boolean force, Integer bestOf) {
            this(bracketType, force, bestOf, null);
        }
    }

    public record MatchUpdateCommand(LocalDateTime scheduledAt, Integer bestOf, String mpLink, String notes) {
    }

    public record GameCommand(Long slotId, Long beatmapId, String beatmapTitle, String mods, Long entrant1Score,
                              Long entrant2Score, Long winnerEntrantId, GameStatus status, String reviewNote) {
    }

    public record ReviewCommand(GameStatus status, Long entrant1Score, Long entrant2Score, Long winnerEntrantId,
                                String reviewNote) {
    }

    public record ForfeitCommand(Long winnerEntrantId, String reason) {
    }

    public record BanPickCommand(BanPickPhase phase, Long entrantId, Long slotId, Integer actionOrder) {
    }

    public record EntrantInfo(long entrantId, String displayName, Integer seed, String kind, Long osuUserId, Long teamId) {
    }

    public record StageInfo(long id, String name, StageType type, int sortOrder, boolean mappoolPublished) {
    }

    public record MatchSummary(long id, long stageId, String stageName, BracketSection section, String groupCode,
                               String swissBucket, int roundNumber,
                               String roundName, int matchNumber, int bestOf, EntrantInfo entrant1, EntrantInfo entrant2,
                               Integer entrant1Score, Integer entrant2Score, Long winnerEntrantId, MatchStatus status,
                               LocalDateTime scheduledAt, String mpLink, boolean slot1Bye, boolean slot2Bye,
                               Long nextMatchId, Integer nextMatchSlot, Long loserNextMatchId, Integer loserNextMatchSlot,
                               int gamesCount, int pendingReviewCount, String notes) {
    }

    public record RoundView(BracketSection section, int roundNumber, String roundName, long stageId,
                            List<MatchSummary> matches) {
    }

    public record BracketResponse(long tournamentId, BracketType bracketType, boolean grandFinalResetEnabled,
                                  List<StageInfo> stages,
                                  List<EntrantInfo> entrants, List<RoundView> rounds, Long championEntrantId,
                                  int totalMatches, int completedMatches) {
    }

    public record GameView(long id, int gameIndex, Long slotId, String slotLabel, long beatmapId, String beatmapTitle,
                           String mods, long entrant1Score, long entrant2Score, Long winnerEntrantId, GameStatus status,
                           String reviewNote, Long mpGameId) {
    }

    public record BanPickView(long id, BanPickPhase phase, int actionOrder, long entrantId, long slotId,
                              MappoolService.SlotView slot) {
    }

    public record MatchMappool(long id, String name, boolean published, List<MappoolService.SlotView> slots) {
    }

    public record MatchDetail(long id, long tournamentId, long stageId, String stageName, BracketSection section,
                              String groupCode, String swissBucket,
                              int roundNumber, String roundName, int matchNumber, int bestOf, MatchStatus status,
                              EntrantInfo entrant1, EntrantInfo entrant2, Integer entrant1Score, Integer entrant2Score,
                              Long winnerEntrantId, LocalDateTime scheduledAt, LocalDateTime startedAt,
                              LocalDateTime completedAt, String mpLink, String notes, boolean slot1Bye, boolean slot2Bye,
                              Long nextMatchId, Integer nextMatchSlot, Long loserNextMatchId, Integer loserNextMatchSlot,
                              int pendingReviewCount, List<GameView> games, List<BanPickView> banPicks,
                              MatchMappool mappool) {
    }

    public record ImportSummary(long matchId, String mpLink, long mpMatchId, int gamesFetched, int imported,
                                int skippedExisting, int warmup, int replayed, int disconnectReview,
                                List<Long> unmatchedOsuUserIds, int entrant1Score, int entrant2Score) {
    }

    // ------------------------------------------------------------ generation

    @Transactional
    public BracketResponse generate(long tournamentId, GenerateCommand command) {
        Tournament tournament = tournamentService.lockTournament(tournamentId);
        auth.requirePermission(tournamentId, TournamentAuthService.PERM_BRACKET);
        auth.requireNotArchived(tournament);
        if (tournament.getFormat() == TournamentFormat.BATTLE_ROYALE
                || tournament.getFormat() == TournamentFormat.ICPC) {
            throw ApiException.conflict("FORMAT_MISMATCH",
                    tournament.getFormat() == TournamentFormat.ICPC
                            ? "ICPC 赛制不使用淘汰赛对阵"
                            : "吃鸡缩圈赛不使用淘汰赛对阵");
        }
        if (tournament.getStatus() != TournamentStatus.BRACKET) {
            throw ApiException.conflict("BRACKET_LOCKED", "只有 BRACKET 阶段可以生成淘汰赛对阵");
        }
        generateUnchecked(tournament, command == null ? new GenerateCommand(null, false, null) : command);
        return bracket(tournamentId);
    }

    /** Generation without permission checks; used by the authorized endpoint and the dev demo seeder. */
    @Transactional
    public void generateUnchecked(Tournament tournament, GenerateCommand command) {
        tournamentService.requireCurrentSeeding(tournament);
        long tournamentId = tournament.getId();
        int bestOf = command.bestOf() == null ? 5 : command.bestOf();
        if (!VALID_BEST_OF.contains(bestOf)) {
            throw ApiException.badRequest("INVALID_BEST_OF", "BO 必须为 1–15 之间的奇数");
        }
        long existing = matchMapper.countKnockoutByTournament(tournamentId);
        if (existing > 0) {
            if (!Boolean.TRUE.equals(command.force())) {
                throw ApiException.conflict("BRACKET_EXISTS", "对阵已生成；如需重建请使用 force=true");
            }
            if (matchMapper.countKnockoutPlayed(tournamentId) > 0) {
                throw ApiException.conflict("BRACKET_IN_PROGRESS", "已有比赛开始或结束，不能重建对阵");
            }
            matchMapper.clearKnockoutWiring(tournamentId);
            matchMapper.deleteKnockoutByTournament(tournamentId);
        }
        BracketType type = command.bracketType() == null ? tournament.getBracketType() : command.bracketType();
        boolean tournamentChanged = false;
        if (type != tournament.getBracketType()) {
            tournament.setBracketType(type);
            tournamentChanged = true;
        }
        if (command.grandFinalResetEnabled() != null
                && !command.grandFinalResetEnabled().equals(Boolean.TRUE.equals(tournament.getGrandFinalResetEnabled()))) {
            tournament.setGrandFinalResetEnabled(command.grandFinalResetEnabled());
            tournamentChanged = true;
        }
        if (tournamentChanged) {
            tournamentMapper.update(tournament);
        }

        PrelimFormat prelim = tournament.getPrelimFormat() == null ? PrelimFormat.NONE : tournament.getPrelimFormat();
        BracketPlan.Plan plan;
        if (prelim == PrelimFormat.GROUP_STAGE || prelim == PrelimFormat.SWISS) {
            List<Long> wbIds;
            List<Long> lbIds;
            if (prelim == PrelimFormat.GROUP_STAGE) {
                GroupStageService.QualifierResult q = groupStageService.extractQualifiers(tournamentId);
                wbIds = q.wbEntrants();
                lbIds = q.lbEntrants();
            } else {
                SwissStageService.QualifierResult q = swissStageService.extractQualifiers(tournamentId);
                wbIds = q.wbEntrants();
                lbIds = q.lbEntrants();
            }
            if (type == BracketType.SPLIT_DOUBLE_ELIMINATION) {
                if (wbIds.size() < 2 || lbIds.size() < 2) {
                    throw ApiException.conflict("NOT_ENOUGH_ENTRANTS", "分层双败淘汰赛需要胜者组和败者组各至少 2 名晋级者");
                }
                plan = BracketPlan.buildSplitDoubleElim(wbIds, lbIds);
            } else {
                List<Long> combined = new ArrayList<>(wbIds);
                combined.addAll(lbIds);
                if (combined.size() < 2) {
                    throw ApiException.conflict("NOT_ENOUGH_ENTRANTS", "至少需要 2 名晋级者才能生成淘汰赛对阵");
                }
                plan = BracketPlan.build(type, combined);
            }
        } else {
            List<Entrant> entrants = new ArrayList<>(entrantMapper.findActiveByTournament(tournamentId));
            if (tournament.getFormat() == TournamentFormat.TEAM_DRAFT) {
                DraftSession draftSession = draftSessionMapper.findByTournamentId(tournamentId).orElse(null);
                if (draftSession == null || draftSession.getStatus() != DraftStatus.FINALIZED) {
                    throw ApiException.conflict("DRAFT_NOT_FINALIZED", "选秀尚未锁定成队，无法生成淘汰赛对阵");
                }
                entrants.removeIf(e -> !"TEAM".equals(e.getKind()));
            }
            if (type == BracketType.SPLIT_DOUBLE_ELIMINATION && entrants.size() < 4) {
                throw ApiException.conflict("NOT_ENOUGH_ENTRANTS", "分池双败至少需要 4 名参赛者");
            }
            if (entrants.size() < 2) {
                throw ApiException.conflict("NOT_ENOUGH_ENTRANTS", "至少需要 2 名已通过的参赛者才能生成对阵");
            }
            if (entrants.size() > 256) {
                throw ApiException.conflict("TOO_MANY_ENTRANTS", "对阵规模不能超过 256");
            }
            entrants.sort(Comparator.comparing((Entrant e) -> e.getSeedValue() == null ? Integer.MAX_VALUE : e.getSeedValue())
                    .thenComparing(Entrant::getId));
            plan = BracketPlan.build(type, entrants.stream().map(Entrant::getId).toList());
        }

        Map<StageType, Stage> stages = ensureStages(tournamentId, plan);
        Map<String, Long> ids = new HashMap<>();
        LocalDateTime now = LocalDateTime.now();
        for (BracketPlan.PlannedMatch planned : plan.matches()) {
            BracketMatch match = new BracketMatch();
            match.setTournamentId(tournamentId);
            match.setStageId(stages.get(planned.stageType()).getId());
            match.setSection(planned.section());
            match.setRoundNumber(planned.roundNumber());
            match.setRoundName(planned.roundName());
            match.setMatchNumber(planned.matchNumber());
            match.setBestOf(bestOf);
            match.setEntrant1Id(planned.entrant1Id());
            match.setEntrant2Id(planned.entrant2Id());
            match.setSlot1Bye(planned.slot1Bye());
            match.setSlot2Bye(planned.slot2Bye());
            match.setNotes(planned.autoCompleted() ? "BYE 自动晋级" : "");
            if (planned.autoCompleted()) {
                match.setStatus(MatchStatus.COMPLETED);
                match.setWinnerEntrantId(planned.winnerEntrantId());
                match.setCompletedAt(now);
            } else {
                match.setStatus(MatchStatus.SCHEDULED);
            }
            matchMapper.insert(match);
            ids.put(planned.key(), match.getId());
        }
        for (BracketPlan.PlannedMatch planned : plan.matches()) {
            Long next = planned.nextKey() == null ? null : ids.get(planned.nextKey());
            Long loserNext = planned.loserNextKey() == null ? null : ids.get(planned.loserNextKey());
            if (next != null || loserNext != null) {
                matchMapper.updateWiring(ids.get(planned.key()), next, next == null ? null : planned.nextSlot(),
                        loserNext, loserNext == null ? null : planned.loserNextSlot());
            }
        }
    }

    private Map<StageType, Stage> ensureStages(long tournamentId, BracketPlan.Plan plan) {
        List<StageType> ordered = new ArrayList<>();
        for (BracketPlan.PlannedMatch m : plan.matches()) {
            if (!ordered.contains(m.stageType())) {
                ordered.add(m.stageType());
            }
        }
        ordered.sort(Comparator.comparingInt(Enum::ordinal));
        Map<StageType, Stage> result = new EnumMap<>(StageType.class);
        for (StageType type : ordered) {
            Stage stage = stageMapper.findByTournamentAndType(tournamentId, type.name()).orElse(null);
            if (stage == null) {
                stage = new Stage();
                stage.setTournamentId(tournamentId);
                stage.setName(BracketPlan.stageName(type));
                stage.setType(type);
                stage.setSortOrder(stageMapper.maxSortOrder(tournamentId) + 1);
                stageMapper.insert(stage);
                Mappool pool = new Mappool();
                pool.setStageId(stage.getId());
                pool.setName(stage.getName() + " Mappool");
                pool.setDescription("");
                pool.setPublished(false);
                mappoolMapper.insert(pool);
            }
            result.put(type, stage);
        }
        return result;
    }

    // ------------------------------------------------------------- read side

    public BracketResponse bracket(long tournamentId) {
        Tournament tournament = tournamentService.requireVisible(tournamentId);
        List<BracketMatch> matches = matchMapper.findByTournament(tournamentId).stream()
                .filter(m -> m.getSection().knockout())
                .toList();
        Map<Long, Entrant> entrants = entrantIndex(tournamentId);
        Map<Long, Stage> stages = new HashMap<>();
        List<StageInfo> stageInfos = new ArrayList<>();
        for (Stage stage : stageMapper.findByTournament(tournamentId)) {
            stages.put(stage.getId(), stage);
            if (stage.getType().knockout()) {
                boolean published = mappoolMapper.findByStageId(stage.getId())
                        .map(p -> Boolean.TRUE.equals(p.getPublished())).orElse(false);
                stageInfos.add(new StageInfo(stage.getId(), stage.getName(), stage.getType(), stage.getSortOrder(), published));
            }
        }
        Map<Long, GameCounts> counts = gameCounts(matches);
        Map<String, RoundView> rounds = new LinkedHashMap<>();
        Map<String, List<MatchSummary>> roundMatches = new LinkedHashMap<>();
        int completed = 0;
        for (BracketMatch match : matches) {
            MatchSummary summary = toSummary(match, entrants, stages, counts);
            String key = match.getSection() + "#" + match.getRoundNumber();
            roundMatches.computeIfAbsent(key, k -> new ArrayList<>()).add(summary);
            if (!rounds.containsKey(key)) {
                rounds.put(key, null);
            }
            if (match.getStatus().terminal()) {
                completed++;
            }
        }
        List<RoundView> roundViews = new ArrayList<>();
        for (Map.Entry<String, List<MatchSummary>> entry : roundMatches.entrySet()) {
            MatchSummary first = entry.getValue().get(0);
            roundViews.add(new RoundView(first.section(), first.roundNumber(), first.roundName(), first.stageId(), entry.getValue()));
        }
        List<EntrantInfo> entrantInfos = entrants.values().stream()
                .filter(e -> "ACTIVE".equals(e.getStatus()))
                .sorted(Comparator.comparing((Entrant e) -> e.getSeedValue() == null ? Integer.MAX_VALUE : e.getSeedValue())
                        .thenComparing(Entrant::getId))
                .map(BracketService::toEntrantInfo).toList();
        boolean resetEnabled = Boolean.TRUE.equals(tournament.getGrandFinalResetEnabled());
        return new BracketResponse(tournamentId, tournament.getBracketType(), resetEnabled, stageInfos, entrantInfos, roundViews,
                champion(matches, tournament.getBracketType(), resetEnabled), matches.size(), completed);
    }

    public List<MatchSummary> matches(long tournamentId, MatchStatus status, BracketSection section) {
        tournamentService.requireVisible(tournamentId);
        List<BracketMatch> matches = matchMapper.findByTournament(tournamentId).stream()
                .filter(m -> status == null || m.getStatus() == status)
                .filter(m -> section == null || m.getSection() == section)
                .toList();
        Map<Long, Entrant> entrants = entrantIndex(tournamentId);
        Map<Long, Stage> stages = new HashMap<>();
        stageMapper.findByTournament(tournamentId).forEach(s -> stages.put(s.getId(), s));
        Map<Long, GameCounts> counts = gameCounts(matches);
        return matches.stream().map(m -> toSummary(m, entrants, stages, counts)).toList();
    }

    public MatchDetail match(long matchId) {
        BracketMatch match = requireMatch(matchId);
        tournamentService.requireVisible(match.getTournamentId());
        return toDetail(match);
    }

    public MatchDetail toDetail(BracketMatch match) {
        AuthUser viewer = auth.currentUser().orElse(null);
        boolean staff = viewer != null && (auth.isSuperAdmin(viewer) || auth.isStaff(match.getTournamentId(), viewer.id()));
        boolean poolAccess = viewer != null && (auth.hasPermission(match.getTournamentId(), viewer, TournamentAuthService.PERM_MATCH)
                || auth.hasPermission(match.getTournamentId(), viewer, TournamentAuthService.PERM_MAPPOOL));
        return buildDetail(match, staff, poolAccess);
    }

    public MatchDetail buildDetail(BracketMatch match, boolean includeReviewNotes, boolean includeUnpublishedPool) {
        Map<Long, Entrant> entrants = entrantIndex(match.getTournamentId());
        Stage stage = stageMapper.findById(match.getStageId()).orElse(null);
        Mappool pool = mappoolMapper.findByStageId(match.getStageId()).orElse(null);
        boolean poolVisible = pool != null && (Boolean.TRUE.equals(pool.getPublished()) || includeUnpublishedPool);
        List<MappoolSlot> slots = pool == null ? List.of() : sortedSlots(pool.getId());
        Map<Long, MappoolSlot> slotById = new HashMap<>();
        slots.forEach(s -> slotById.put(s.getId(), s));
        List<MatchGame> games = gameMapper.findByMatchId(match.getId());
        int pending = (int) games.stream().filter(BracketService::pendingReview).count();
        List<GameView> gameViews = games.stream().map(g -> new GameView(g.getId(), g.getGameIndex(), g.getSlotId(),
                poolVisible && g.getSlotId() != null && slotById.containsKey(g.getSlotId()) ? slotById.get(g.getSlotId()).getLabel() : null,
                g.getBeatmapId(), g.getBeatmapTitle(), g.getMods(), g.getEntrant1Score(), g.getEntrant2Score(),
                g.getWinnerEntrantId(), g.getStatus(), includeReviewNotes ? g.getReviewNote() : null, g.getMpGameId())).toList();
        List<BanPickView> banPicks = banPickMapper.findByMatchId(match.getId()).stream()
                .map(bp -> new BanPickView(bp.getId(), bp.getPhase(), bp.getActionOrder(), bp.getEntrantId(), bp.getSlotId(),
                        poolVisible && slotById.containsKey(bp.getSlotId()) ? toSlotView(slotById.get(bp.getSlotId())) : null))
                .toList();
        MatchMappool mappool = poolVisible
                ? new MatchMappool(pool.getId(), pool.getName(), Boolean.TRUE.equals(pool.getPublished()),
                slots.stream().map(BracketService::toSlotView).toList())
                : null;
        return new MatchDetail(match.getId(), match.getTournamentId(), match.getStageId(), stage == null ? "" : stage.getName(),
                match.getSection(), match.getGroupCode(), match.getSwissBucket(), match.getRoundNumber(), match.getRoundName(), match.getMatchNumber(), match.getBestOf(),
                match.getStatus(), info(entrants, match.getEntrant1Id()), info(entrants, match.getEntrant2Id()),
                match.getEntrant1Score(), match.getEntrant2Score(), match.getWinnerEntrantId(), match.getScheduledAt(),
                match.getStartedAt(), match.getCompletedAt(), match.getMpLink(), match.getNotes(),
                Boolean.TRUE.equals(match.getSlot1Bye()), Boolean.TRUE.equals(match.getSlot2Bye()),
                match.getNextMatchId(), match.getNextMatchSlot(), match.getLoserNextMatchId(), match.getLoserNextMatchSlot(),
                pending, gameViews, banPicks, mappool);
    }

    /** Public read-side view of a whole mappool (published flag and sorted slots). */
    public MatchMappool toMatchMappool(Mappool pool) {
        return new MatchMappool(pool.getId(), pool.getName(), Boolean.TRUE.equals(pool.getPublished()),
                sortedSlots(pool.getId()).stream().map(BracketService::toSlotView).toList());
    }

    // ---------------------------------------------------------- match writes

    @Transactional
    public MatchDetail update(long matchId, MatchUpdateCommand command) {
        BracketMatch match = requireWritableMatch(matchId);
        if (match.getStatus().terminal()) {
            throw ApiException.conflict("MATCH_FINISHED", "比赛已结束，不能修改");
        }
        if (command.bestOf() != null) {
            if (match.getStatus() != MatchStatus.SCHEDULED) {
                throw ApiException.conflict("BEST_OF_LOCKED", "比赛开始后不能修改 BO");
            }
            if (!VALID_BEST_OF.contains(command.bestOf())) {
                throw ApiException.badRequest("INVALID_BEST_OF", "BO 必须为 1–15 之间的奇数");
            }
            match.setBestOf(command.bestOf());
        }
        if (command.scheduledAt() != null) {
            match.setScheduledAt(command.scheduledAt());
        }
        if (command.mpLink() != null) {
            match.setMpLink(command.mpLink().isBlank() ? null : MpLinkParser.parse(command.mpLink(), false).link());
        }
        if (command.notes() != null) {
            String notes = command.notes().trim();
            if (notes.length() > 500) {
                throw ApiException.badRequest("INVALID_NOTES", "备注不能超过 500 个字符");
            }
            match.setNotes(notes);
        }
        matchMapper.update(match);
        return toDetail(requireMatch(matchId));
    }

    @Transactional
    public MatchDetail start(long matchId) {
        BracketMatch match = requireWritableMatch(matchId);
        startUnchecked(match);
        return toDetail(requireMatch(matchId));
    }

    /** Starts a match without permission checks (dev seeder / internal use). */
    @Transactional
    public void startUnchecked(BracketMatch match) {
        transition(match, MatchStatus.LIVE);
        if (match.getEntrant1Id() == null || match.getEntrant2Id() == null) {
            throw ApiException.conflict("MATCH_NOT_READY", "双方参赛者尚未确定，不能开始比赛");
        }
        match.setStatus(MatchStatus.LIVE);
        match.setStartedAt(LocalDateTime.now());
        match.setEntrant1Score(0);
        match.setEntrant2Score(0);
        matchMapper.update(match);
    }

    @Transactional(propagation = Propagation.SUPPORTS)
    public ImportSummary importMatch(long matchId, String mpLink) {
        transactions.executeWithoutResult(status -> {
            BracketMatch current = requireMatch(matchId);
            requireMatchPermission(current);
            requireLive(current);
        });
        MpLinkParser.MpLink parsed = MpLinkParser.parse(mpLink, false);
        MatchInfo info = osuApiClient.getMatch(parsed.matchId());
        return transactions.execute(status -> importGames(matchId, parsed, info));
    }

    private ImportSummary importGames(long matchId, MpLinkParser.MpLink parsed, MatchInfo info) {
        BracketMatch match = requireWritableMatch(matchId);
        requireLive(match);
        Mappool pool = mappoolMapper.findByStageId(match.getStageId()).orElse(null);
        List<MappoolSlot> slots = pool == null ? List.of() : sortSlots(slotMapper.lockByPool(pool.getId()));
        Map<Long, List<MappoolSlot>> slotsByBeatmap = new HashMap<>();
        slots.forEach(s -> slotsByBeatmap.computeIfAbsent(s.getBeatmapId(), k -> new ArrayList<>()).add(s));
        Set<Long> side1 = playerIds(match.getEntrant1Id());
        Set<Long> side2 = playerIds(match.getEntrant2Id());

        int imported = 0;
        int skipped = 0;
        int warmup = 0;
        int replayed = 0;
        int disconnect = 0;
        Set<Long> unmatched = new TreeSet<>();
        for (GameInfo game : info.games()) {
            if (game.id() > 0 && gameMapper.countByMpGameId(matchId, game.id()) > 0) {
                skipped++;
                continue;
            }
            List<MappoolSlot> candidates = slotsByBeatmap.getOrDefault(game.beatmapId(), List.of());
            MappoolSlot slot = candidates.isEmpty() ? null : chooseSlot(candidates, game.mods());
            long s1 = 0;
            long s2 = 0;
            int matched1 = 0;
            int matched2 = 0;
            boolean failed = false;
            for (ScoreInfo score : game.scores()) {
                if (side1.contains(score.userId())) {
                    s1 += score.score();
                    matched1++;
                    failed |= !score.pass();
                } else if (side2.contains(score.userId())) {
                    s2 += score.score();
                    matched2++;
                    failed |= !score.pass();
                } else {
                    unmatched.add(score.userId());
                }
            }
            MatchGame row = new MatchGame();
            row.setMatchId(matchId);
            row.setGameIndex(gameMapper.maxGameIndex(matchId) + 1);
            row.setSlotId(slot == null ? null : slot.getId());
            row.setBeatmapId(game.beatmapId() > 0 ? game.beatmapId() : 0);
            row.setBeatmapTitle(slot != null ? slot.getArtist() + " - " + slot.getTitle() + " [" + slot.getVersion() + "]"
                    : truncate(game.beatmapTitle(), 255));
            row.setMods(truncate(game.mods() == null ? "" : game.mods(), 64));
            row.setEntrant1Score(s1);
            row.setEntrant2Score(s2);
            row.setMpGameId(game.id() > 0 ? game.id() : null);
            if (slot == null || (matched1 == 0 && matched2 == 0)) {
                row.setStatus(GameStatus.WARMUP);
                row.setReviewNote(slot == null ? "谱面不在本轮图池中，按暖场忽略" : "无参赛选手成绩，按暖场忽略");
                warmup++;
            } else {
                replayed += markReplays(matchId, slot.getId(), row.getGameIndex());
                if (failed || matched1 == 0 || matched2 == 0 || s1 == 0 || s2 == 0) {
                    row.setStatus(GameStatus.DISCONNECT_REVIEW);
                    row.setReviewNote("疑似掉线或未完成，需裁判裁定");
                    disconnect++;
                } else {
                    row.setStatus(GameStatus.ACTIVE);
                    row.setReviewNote(s1 == s2 ? "平分，需裁判裁定胜者" : "");
                    row.setWinnerEntrantId(s1 > s2 ? match.getEntrant1Id() : (s2 > s1 ? match.getEntrant2Id() : null));
                }
            }
            if (row.getBeatmapId() <= 0) {
                row.setBeatmapId(0L);
            }
            gameMapper.insert(row);
            imported++;
        }
        if (match.getMpLink() == null || match.getMpLink().isBlank()) {
            match.setMpLink(parsed.link());
        }
        recomputeSeries(match);
        matchMapper.update(match);
        BracketMatch refreshed = requireMatch(matchId);
        return new ImportSummary(matchId, parsed.link(), parsed.matchId(), info.games().size(), imported, skipped,
                warmup, replayed, disconnect, List.copyOf(unmatched),
                nz(refreshed.getEntrant1Score()), nz(refreshed.getEntrant2Score()));
    }

    @Transactional
    public MatchDetail addGame(long matchId, GameCommand command) {
        BracketMatch match = requireWritableMatch(matchId);
        addGameUnchecked(match, command);
        return toDetail(requireMatch(matchId));
    }

    /** Adds a game without permission checks (dev seeder / internal use). */
    @Transactional
    public void addGameUnchecked(BracketMatch match, GameCommand command) {
        long matchId = match.getId();
        requireLive(match);
        MatchGame game = new MatchGame();
        game.setMatchId(matchId);
        game.setGameIndex(gameMapper.maxGameIndex(matchId) + 1);
        if (command.slotId() != null) {
            MappoolSlot slot = requireSlotInMatchStage(match, command.slotId());
            game.setSlotId(slot.getId());
            game.setBeatmapId(slot.getBeatmapId());
            game.setBeatmapTitle(slot.getArtist() + " - " + slot.getTitle() + " [" + slot.getVersion() + "]");
        } else {
            if (command.beatmapId() == null || command.beatmapId() <= 0) {
                throw ApiException.badRequest("INVALID_BEATMAP", "请选择图池槽位或填写谱面 ID");
            }
            game.setBeatmapId(command.beatmapId());
            game.setBeatmapTitle(truncate(command.beatmapTitle() == null ? "" : command.beatmapTitle().trim(), 255));
        }
        game.setMods(normalizeMods(command.mods()));
        long s1 = command.entrant1Score() == null ? 0 : command.entrant1Score();
        long s2 = command.entrant2Score() == null ? 0 : command.entrant2Score();
        validateScores(s1, s2);
        game.setEntrant1Score(s1);
        game.setEntrant2Score(s2);
        GameStatus status = command.status() == null ? GameStatus.ACTIVE : command.status();
        game.setStatus(status);
        game.setReviewNote(normalizeNote(command.reviewNote()));
        game.setWinnerEntrantId(resolveWinner(match, status, s1, s2, command.winnerEntrantId()));
        gameMapper.insert(game);
        recomputeSeries(match);
        matchMapper.update(match);
    }

    @Transactional
    public MatchDetail reviewGame(long matchId, long gameId, ReviewCommand command) {
        BracketMatch match = requireWritableMatch(matchId);
        requireLive(match);
        MatchGame game = gameMapper.findById(gameId)
                .filter(g -> g.getMatchId() == matchId)
                .orElseThrow(() -> ApiException.notFound("对局不存在"));
        if (command.status() == null) {
            throw ApiException.badRequest("INVALID_STATUS", "请选择对局裁定状态");
        }
        long s1 = command.entrant1Score() == null ? game.getEntrant1Score() : command.entrant1Score();
        long s2 = command.entrant2Score() == null ? game.getEntrant2Score() : command.entrant2Score();
        validateScores(s1, s2);
        game.setEntrant1Score(s1);
        game.setEntrant2Score(s2);
        game.setStatus(command.status());
        if (command.reviewNote() != null) {
            game.setReviewNote(normalizeNote(command.reviewNote()));
        }
        game.setWinnerEntrantId(resolveWinner(match, command.status(), s1, s2, command.winnerEntrantId()));
        gameMapper.update(game);
        recomputeSeries(match);
        matchMapper.update(match);
        return toDetail(requireMatch(matchId));
    }

    @Transactional
    public MatchDetail finalizeMatch(long matchId) {
        BracketMatch match = requireWritableMatch(matchId);
        finalizeUnchecked(match);
        return toDetail(requireMatch(matchId));
    }

    /** Finalizes a match without permission checks (dev seeder / internal use). */
    @Transactional
    public void finalizeUnchecked(BracketMatch match) {
        long matchId = match.getId();
        transition(match, MatchStatus.COMPLETED);
        List<MatchGame> games = gameMapper.findByMatchId(matchId);
        long pending = games.stream().filter(BracketService::pendingReview).count();
        if (pending > 0) {
            throw ApiException.conflict("MATCH_HAS_PENDING_REVIEW", "仍有 " + pending + " 局待裁判复核，不能结束比赛");
        }
        int needed = match.getBestOf() / 2 + 1;
        recomputeSeries(match, games, needed);
        int a = nz(match.getEntrant1Score());
        int b = nz(match.getEntrant2Score());
        Long winner;
        if (a >= needed && b < needed) {
            winner = match.getEntrant1Id();
        } else if (b >= needed && a < needed) {
            winner = match.getEntrant2Id();
        } else {
            throw ApiException.conflict("MATCH_NOT_DECIDED",
                    "当前比分 " + a + ":" + b + " 未满足 BO" + match.getBestOf() + " 的获胜条件（需 " + needed + " 胜）");
        }
        match.setWinnerEntrantId(winner);
        match.setStatus(MatchStatus.COMPLETED);
        match.setCompletedAt(LocalDateTime.now());
        matchMapper.update(match);
        advance(match);
    }

    @Transactional
    public MatchDetail forfeit(long matchId, ForfeitCommand command) {
        BracketMatch match = requireWritableMatch(matchId);
        transition(match, MatchStatus.FORFEIT);
        if (match.getEntrant1Id() == null || match.getEntrant2Id() == null) {
            throw ApiException.conflict("MATCH_NOT_READY", "双方参赛者尚未确定，不能判定弃权");
        }
        if (command.winnerEntrantId() == null
                || (!command.winnerEntrantId().equals(match.getEntrant1Id()) && !command.winnerEntrantId().equals(match.getEntrant2Id()))) {
            throw ApiException.badRequest("INVALID_WINNER", "胜者必须是本场比赛的参赛者之一");
        }
        String reason = command.reason() == null ? "" : command.reason().trim();
        if (reason.length() > 500) {
            throw ApiException.badRequest("INVALID_REASON", "弃权原因不能超过 500 个字符");
        }
        recomputeSeries(match, gameMapper.findByMatchId(matchId), match.getBestOf() / 2 + 1);
        match.setWinnerEntrantId(command.winnerEntrantId());
        match.setStatus(MatchStatus.FORFEIT);
        match.setCompletedAt(LocalDateTime.now());
        match.setNotes(reason.isEmpty() ? "弃权" : "弃权：" + reason);
        matchMapper.update(match);
        advance(match);
        return toDetail(requireMatch(matchId));
    }

    @Transactional
    public BanPickView addBanPick(long matchId, BanPickCommand command) {
        BracketMatch match = requireWritableMatch(matchId);
        if (match.getStatus().terminal()) {
            throw ApiException.conflict("MATCH_FINISHED", "比赛已结束，不能修改 Ban/Pick");
        }
        if (command.phase() == null) {
            throw ApiException.badRequest("INVALID_PHASE", "请选择 BAN 或 PICK");
        }
        if (command.entrantId() == null
                || (!command.entrantId().equals(match.getEntrant1Id()) && !command.entrantId().equals(match.getEntrant2Id()))) {
            throw ApiException.badRequest("INVALID_ENTRANT", "Ban/Pick 必须由本场参赛者之一执行");
        }
        if (command.slotId() == null) {
            throw ApiException.badRequest("INVALID_SLOT", "请选择图池槽位");
        }
        MappoolSlot slot = requireSlotInMatchStage(match, command.slotId());
        if (banPickMapper.findByMatchAndSlot(matchId, slot.getId()).isPresent()) {
            throw ApiException.conflict("SLOT_ALREADY_USED", "该槽位已被 Ban 或 Pick");
        }
        int order = command.actionOrder() == null ? banPickMapper.maxActionOrder(matchId) + 1 : command.actionOrder();
        if (order < 1 || order > 99) {
            throw ApiException.badRequest("INVALID_ORDER", "行动顺序需在 1–99 之间");
        }
        boolean orderUsed = banPickMapper.findByMatchId(matchId).stream().anyMatch(bp -> bp.getActionOrder() == order);
        if (orderUsed) {
            throw ApiException.conflict("ORDER_ALREADY_USED", "该行动顺序已存在");
        }
        MatchBanPick bp = new MatchBanPick();
        bp.setMatchId(matchId);
        bp.setPhase(command.phase());
        bp.setActionOrder(order);
        bp.setEntrantId(command.entrantId());
        bp.setSlotId(slot.getId());
        banPickMapper.insert(bp);
        return new BanPickView(bp.getId(), bp.getPhase(), bp.getActionOrder(), bp.getEntrantId(), bp.getSlotId(), toSlotView(slot));
    }

    @Transactional
    public void deleteBanPick(long matchId, long banPickId) {
        BracketMatch match = requireWritableMatch(matchId);
        if (match.getStatus().terminal()) {
            throw ApiException.conflict("MATCH_FINISHED", "比赛已结束，不能修改 Ban/Pick");
        }
        if (banPickMapper.delete(banPickId, matchId) == 0) {
            throw ApiException.notFound("Ban/Pick 记录不存在");
        }
    }

    // ------------------------------------------------------- advancement

    private void advance(BracketMatch match) {
        Long winner = match.getWinnerEntrantId();
        Long loser = null;
        if (winner != null) {
            if (winner.equals(match.getEntrant1Id())) {
                loser = match.getEntrant2Id();
            } else if (winner.equals(match.getEntrant2Id())) {
                loser = match.getEntrant1Id();
            }
        }
        if (match.getNextMatchId() != null) {
            place(match.getNextMatchId(), match.getNextMatchSlot(), winner);
        }
        if (match.getLoserNextMatchId() != null) {
            place(match.getLoserNextMatchId(), match.getLoserNextMatchSlot(), loser);
        }
        if (match.getSection() == BracketSection.GRAND_FINAL && winner != null
                && winner.equals(match.getEntrant2Id()) && match.getEntrant1Id() != null) {
            Tournament tournament = tournamentService.requireEntity(match.getTournamentId());
            if (Boolean.TRUE.equals(tournament.getGrandFinalResetEnabled())) {
                createResetMatch(match);
            }
        }
    }

    private void createResetMatch(BracketMatch grandFinal) {
        if (matchMapper.findOne(grandFinal.getTournamentId(), BracketSection.GRAND_FINAL_RESET.name(), 1, 1).isPresent()) {
            return;
        }
        BracketMatch reset = new BracketMatch();
        reset.setTournamentId(grandFinal.getTournamentId());
        reset.setStageId(grandFinal.getStageId());
        reset.setSection(BracketSection.GRAND_FINAL_RESET);
        reset.setRoundNumber(1);
        reset.setRoundName("Grand Final Reset");
        reset.setMatchNumber(1);
        reset.setBestOf(grandFinal.getBestOf());
        reset.setEntrant1Id(grandFinal.getEntrant1Id());
        reset.setEntrant2Id(grandFinal.getEntrant2Id());
        reset.setSlot1Bye(false);
        reset.setSlot2Bye(false);
        reset.setStatus(MatchStatus.SCHEDULED);
        reset.setNotes("败者组冠军赢得总决赛首场，进行重置赛");
        matchMapper.insert(reset);
    }

    private void place(long targetId, Integer slot, Long entrantId) {
        BracketMatch target = lockMatch(targetId);
        boolean second = Integer.valueOf(2).equals(slot);
        Long occupant = second ? target.getEntrant2Id() : target.getEntrant1Id();
        boolean bye = Boolean.TRUE.equals(second ? target.getSlot2Bye() : target.getSlot1Bye());
        if (occupant != null || bye || target.getStatus() != MatchStatus.SCHEDULED) {
            if (Objects.equals(occupant, entrantId) && bye == (entrantId == null)) {
                return;
            }
            throw ApiException.conflict("BRACKET_SLOT_CONFLICT", "下游签位已确定，无法覆盖晋级结果");
        }
        if (second) {
            target.setEntrant2Id(entrantId);
            target.setSlot2Bye(entrantId == null);
        } else {
            target.setEntrant1Id(entrantId);
            target.setSlot1Bye(entrantId == null);
        }
        matchMapper.update(target);
        autoAdvanceBye(target);
    }

    private void autoAdvanceBye(BracketMatch match) {
        if (match.getStatus() != MatchStatus.SCHEDULED) {
            return;
        }
        boolean has1 = match.getEntrant1Id() != null;
        boolean has2 = match.getEntrant2Id() != null;
        boolean bye1 = Boolean.TRUE.equals(match.getSlot1Bye());
        boolean bye2 = Boolean.TRUE.equals(match.getSlot2Bye());
        boolean resolvable = (has1 && bye2) || (has2 && bye1) || (bye1 && bye2);
        if (!resolvable) {
            return;
        }
        match.setWinnerEntrantId(has1 ? match.getEntrant1Id() : (has2 ? match.getEntrant2Id() : null));
        match.setStatus(MatchStatus.COMPLETED);
        match.setCompletedAt(LocalDateTime.now());
        match.setNotes("BYE 自动晋级");
        matchMapper.update(match);
        if (match.getNextMatchId() != null) {
            place(match.getNextMatchId(), match.getNextMatchSlot(), match.getWinnerEntrantId());
        }
        if (match.getLoserNextMatchId() != null) {
            place(match.getLoserNextMatchId(), match.getLoserNextMatchSlot(), null);
        }
    }

    // ------------------------------------------------------------ helpers

    private void recomputeSeries(BracketMatch match) {
        recomputeSeries(match, gameMapper.findByMatchId(match.getId()), Integer.MAX_VALUE);
    }

    // Referees can still edit provisional games. Enforce the end point on settlement.
    private static void recomputeSeries(BracketMatch match, List<MatchGame> games, int winLimit) {
        int a = 0;
        int b = 0;
        for (MatchGame game : games) {
            if (game.getStatus() != GameStatus.ACTIVE || game.getWinnerEntrantId() == null) {
                continue;
            }
            if (a >= winLimit || b >= winLimit) {
                throw ApiException.conflict("EXTRA_ACTIVE_GAME", "比赛已分出胜负，请先复核第 " + game.getGameIndex() + " 局及之后的有效局");
            }
            if (game.getWinnerEntrantId().equals(match.getEntrant1Id())) {
                a++;
            } else if (game.getWinnerEntrantId().equals(match.getEntrant2Id())) {
                b++;
            }
        }
        match.setEntrant1Score(a);
        match.setEntrant2Score(b);
    }

    private int markReplays(long matchId, long slotId, int newIndex) {
        int count = 0;
        for (MatchGame previous : gameMapper.findByMatchAndSlot(matchId, slotId)) {
            if (previous.getStatus() == GameStatus.ACTIVE || previous.getStatus() == GameStatus.DISCONNECT_REVIEW) {
                previous.setStatus(GameStatus.REPLAYED);
                previous.setWinnerEntrantId(null);
                previous.setReviewNote("被第 " + newIndex + " 局重开覆盖");
                gameMapper.update(previous);
                count++;
            }
        }
        return count;
    }

    private Long resolveWinner(BracketMatch match, GameStatus status, long s1, long s2, Long explicitWinner) {
        if (explicitWinner != null && !explicitWinner.equals(match.getEntrant1Id()) && !explicitWinner.equals(match.getEntrant2Id())) {
            throw ApiException.badRequest("INVALID_WINNER", "胜者必须是本场比赛的参赛者之一");
        }
        if (status != GameStatus.ACTIVE) {
            return null;
        }
        if (explicitWinner != null) {
            return explicitWinner;
        }
        if (s1 == s2) {
            throw ApiException.badRequest("WINNER_REQUIRED", "比分相同，请明确指定该局胜者");
        }
        return s1 > s2 ? match.getEntrant1Id() : match.getEntrant2Id();
    }

    private static boolean pendingReview(MatchGame game) {
        return game.getStatus() == GameStatus.DISCONNECT_REVIEW
                || (game.getStatus() == GameStatus.ACTIVE && game.getWinnerEntrantId() == null);
    }

    private Set<Long> playerIds(Long entrantId) {
        Set<Long> ids = new HashSet<>();
        if (entrantId == null) {
            return ids;
        }
        Entrant entrant = entrantMapper.findById(entrantId).orElse(null);
        if (entrant == null) {
            return ids;
        }
        if ("PLAYER".equals(entrant.getKind()) && entrant.getOsuUserId() != null) {
            ids.add(entrant.getOsuUserId());
        } else if ("TEAM".equals(entrant.getKind()) && entrant.getTeamId() != null) {
            for (TeamMember member : teamMemberMapper.findActiveByTeamId(entrant.getTeamId())) {
                ids.add(member.getOsuUserId());
            }
        }
        return ids;
    }

    private MappoolSlot requireSlotInMatchStage(BracketMatch match, long slotId) {
        MappoolSlot slot = slotMapper.lockById(slotId).orElseThrow(() -> ApiException.notFound("图池槽位不存在"));
        Mappool pool = mappoolMapper.findByStageId(match.getStageId()).orElse(null);
        if (pool == null || !slot.getMappoolId().equals(pool.getId())) {
            throw ApiException.badRequest("SLOT_NOT_IN_STAGE", "该槽位不属于本场比赛的赛段图池");
        }
        return slot;
    }

    public BracketMatch requireMatch(long matchId) {
        return matchMapper.findById(matchId).orElseThrow(() -> ApiException.notFound("比赛不存在"));
    }

    private BracketMatch lockMatch(long matchId) {
        return matchMapper.findByIdForUpdate(matchId).orElseThrow(() -> ApiException.notFound("比赛不存在"));
    }

    private BracketMatch requireWritableMatch(long matchId) {
        BracketMatch match = lockMatch(matchId);
        requireMatchPermission(match);
        return match;
    }

    private void requireMatchPermission(BracketMatch match) {
        Tournament tournament = tournamentService.requireEntity(match.getTournamentId());
        auth.requirePermission(tournament.getId(), TournamentAuthService.PERM_MATCH);
        auth.requireNotArchived(tournament);
    }

    private static void transition(BracketMatch match, MatchStatus target) {
        if (!match.getStatus().allowedNext().contains(target)) {
            throw ApiException.conflict("INVALID_STATUS_TRANSITION",
                    "比赛状态不能从 " + match.getStatus() + " 变更为 " + target);
        }
    }

    private static void requireLive(BracketMatch match) {
        if (match.getStatus() != MatchStatus.LIVE) {
            throw ApiException.conflict("MATCH_NOT_LIVE", "只有进行中的比赛可以录入或复核对局");
        }
    }

    private static void validateScores(long s1, long s2) {
        if (s1 < 0 || s2 < 0 || s1 > 9_999_999_999L || s2 > 9_999_999_999L) {
            throw ApiException.badRequest("INVALID_SCORE", "分数需在 0–9,999,999,999 之间");
        }
    }

    private static String normalizeMods(String mods) {
        String value = mods == null || mods.isBlank() ? "NM" : mods.trim();
        if (value.length() > 64) {
            throw ApiException.badRequest("INVALID_MODS", "mods 不能超过 64 个字符");
        }
        return value;
    }

    private static String normalizeNote(String note) {
        String value = note == null ? "" : note.trim();
        if (value.length() > 500) {
            throw ApiException.badRequest("INVALID_NOTE", "复核备注不能超过 500 个字符");
        }
        return value;
    }

    private static String truncate(String value, int max) {
        if (value == null) {
            return "";
        }
        return value.length() > max ? value.substring(0, max) : value;
    }

    private static int nz(Integer value) {
        return value == null ? 0 : value;
    }

    private static MappoolSlot chooseSlot(List<MappoolSlot> candidates, String mods) {
        if (candidates.size() == 1) {
            return candidates.get(0);
        }
        String upper = mods == null ? "" : mods.toUpperCase(Locale.ROOT);
        List<String> priority = new ArrayList<>();
        if (upper.contains("DT") || upper.contains("NC")) priority.add("DT");
        if (upper.contains("HR")) priority.add("HR");
        if (upper.contains("HD")) priority.add("HD");
        if (upper.contains("FM") || upper.contains("FREEMOD")) priority.add("FM");
        priority.add("NM");
        priority.add("TB");
        for (String category : priority) {
            for (MappoolSlot slot : candidates) {
                if (slot.getCategory().name().equals(category)) {
                    return slot;
                }
            }
        }
        return candidates.get(0);
    }

    private Map<Long, Entrant> entrantIndex(long tournamentId) {
        Map<Long, Entrant> map = new LinkedHashMap<>();
        entrantMapper.findByTournament(tournamentId).forEach(e -> map.put(e.getId(), e));
        return map;
    }

    private Map<Long, GameCounts> gameCounts(List<BracketMatch> matches) {
        Map<Long, GameCounts> result = new HashMap<>();
        if (matches.isEmpty()) {
            return result;
        }
        List<Long> ids = matches.stream().map(BracketMatch::getId).toList();
        for (int i = 0; i < ids.size(); i += 500) {
            for (GameCounts c : gameMapper.countsByMatchIds(ids.subList(i, Math.min(ids.size(), i + 500)))) {
                result.put(c.getMatchId(), c);
            }
        }
        return result;
    }

    private MatchSummary toSummary(BracketMatch m, Map<Long, Entrant> entrants, Map<Long, Stage> stages,
                                   Map<Long, GameCounts> counts) {
        Stage stage = stages.get(m.getStageId());
        GameCounts c = counts.get(m.getId());
        return new MatchSummary(m.getId(), m.getStageId(), stage == null ? "" : stage.getName(), m.getSection(),
                m.getGroupCode(), m.getSwissBucket(),
                m.getRoundNumber(), m.getRoundName(), m.getMatchNumber(), m.getBestOf(), info(entrants, m.getEntrant1Id()),
                info(entrants, m.getEntrant2Id()), m.getEntrant1Score(), m.getEntrant2Score(), m.getWinnerEntrantId(),
                m.getStatus(), m.getScheduledAt(), m.getMpLink(), Boolean.TRUE.equals(m.getSlot1Bye()),
                Boolean.TRUE.equals(m.getSlot2Bye()), m.getNextMatchId(), m.getNextMatchSlot(), m.getLoserNextMatchId(),
                m.getLoserNextMatchSlot(), c == null || c.getTotalCount() == null ? 0 : c.getTotalCount(),
                c == null || c.getPendingCount() == null ? 0 : c.getPendingCount(), m.getNotes());
    }

    private static EntrantInfo info(Map<Long, Entrant> entrants, Long id) {
        if (id == null) {
            return null;
        }
        Entrant e = entrants.get(id);
        return e == null ? null : toEntrantInfo(e);
    }

    private static EntrantInfo toEntrantInfo(Entrant e) {
        return new EntrantInfo(e.getId(), e.getDisplayName(), e.getSeedValue(), e.getKind(), e.getOsuUserId(), e.getTeamId());
    }

    private static Long champion(List<BracketMatch> matches, BracketType type, boolean resetEnabled) {
        BracketMatch reset = null;
        BracketMatch grandFinal = null;
        BracketMatch winnersFinal = null;
        for (BracketMatch m : matches) {
            if (m.getSection() == BracketSection.GRAND_FINAL_RESET) {
                reset = m;
            } else if (m.getSection() == BracketSection.GRAND_FINAL) {
                grandFinal = m;
            } else if (m.getSection() == BracketSection.WINNERS
                    && (winnersFinal == null || m.getRoundNumber() > winnersFinal.getRoundNumber())) {
                winnersFinal = m;
            }
        }
        if (type.doubleElim() || grandFinal != null) {
            if (reset != null) {
                return reset.getStatus().terminal() ? reset.getWinnerEntrantId() : null;
            }
            if (grandFinal != null && grandFinal.getStatus().terminal() && grandFinal.getWinnerEntrantId() != null) {
                if (!resetEnabled || grandFinal.getWinnerEntrantId().equals(grandFinal.getEntrant1Id())) {
                    return grandFinal.getWinnerEntrantId();
                }
            }
            return null;
        }
        return winnersFinal != null && winnersFinal.getStatus().terminal() ? winnersFinal.getWinnerEntrantId() : null;
    }

    private List<MappoolSlot> sortedSlots(long mappoolId) {
        return sortSlots(slotMapper.findByMappoolId(mappoolId));
    }

    private static List<MappoolSlot> sortSlots(List<MappoolSlot> slots) {
        return slots.stream()
                .sorted(Comparator.comparingInt((MappoolSlot s) -> s.getCategory().ordinal())
                        .thenComparing(MappoolSlot::getOrderIndex))
                .toList();
    }

    private static MappoolService.SlotView toSlotView(MappoolSlot s) {
        return new MappoolService.SlotView(s.getId(), s.getMappoolId(), s.getCategory(), s.getOrderIndex(), s.getLabel(),
                s.getBeatmapId(), s.getBeatmapsetId(), s.getArtist(), s.getTitle(), s.getVersion(), s.getMapper(),
                s.getStarRating(), s.getMode(), s.getTotalLength(), s.getBpm(), s.getCustomNote(), s.getUpdatedAt());
    }
}
