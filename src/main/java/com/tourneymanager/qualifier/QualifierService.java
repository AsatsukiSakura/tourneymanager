package com.tourneymanager.qualifier;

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
import com.tourneymanager.osu.OsuApiClient;
import com.tourneymanager.osu.OsuModels.GameInfo;
import com.tourneymanager.osu.OsuModels.MatchInfo;
import com.tourneymanager.osu.OsuModels.ScoreInfo;
import com.tourneymanager.registration.Entrant;
import com.tourneymanager.registration.EntrantMapper;
import com.tourneymanager.registration.RegistrationMapper;
import com.tourneymanager.team.TeamMember;
import com.tourneymanager.team.TeamMemberMapper;
import com.tourneymanager.tournament.DraftTiming;
import com.tourneymanager.tournament.SeedingMethod;
import com.tourneymanager.tournament.Tournament;
import com.tourneymanager.tournament.TournamentMapper;
import com.tourneymanager.tournament.TournamentFormat;
import com.tourneymanager.tournament.TournamentService;
import com.tourneymanager.tournament.TournamentStatus;
import com.tourneymanager.user.User;
import com.tourneymanager.user.UserMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import com.tourneymanager.osu.MpLinkParser.MpLink;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class QualifierService {
    private final QualifierSessionMapper sessionMapper;
    private final QualifierScoreMapper scoreMapper;
    private final StageMapper stageMapper;
    private final MappoolMapper mappoolMapper;
    private final MappoolSlotMapper slotMapper;
    private final EntrantMapper entrantMapper;
    private final TeamMemberMapper teamMemberMapper;
    private final TournamentService tournamentService;
    private final TournamentMapper tournamentMapper;
    private final TournamentAuthService auth;
    private final OsuApiClient osuApiClient;
    private final TransactionTemplate transactions;
    private final UserMapper userMapper;
    private final RegistrationMapper registrationMapper;
    private final DraftSessionMapper draftSessionMapper;

    public record SessionCommand(Long stageId, String name, String mpLink, LocalDateTime playedAt) {
    }

    public record SessionUpdateCommand(String name, String mpLink, LocalDateTime playedAt, QualifierSessionStatus status) {
    }

    public record ScoreCommand(Long score, BigDecimal accuracy, Integer maxCombo, String mods) {
    }

    public record SessionView(long id, long tournamentId, long stageId, String stageName, String name, String mpLink,
                              Long mpMatchId, QualifierSessionStatus status, LocalDateTime playedAt,
                              String createdByUsername, long scoreCount, LocalDateTime createdAt, LocalDateTime updatedAt) {
    }

    public record EntrantOption(long entrantId, String displayName, String kind, Long osuUserId) {
    }

    public record ScoreView(long id, long sessionId, long entrantId, String entrantName, long slotId, String slotLabel,
                            long score, BigDecimal accuracy, Integer maxCombo, String mods, Integer gameIndex,
                            String source, LocalDateTime updatedAt) {
    }

    public record SessionDetail(SessionView session, List<MappoolService.SlotView> slots,
                                List<EntrantOption> entrants, List<EntrantOption> historicalEntrants, List<ScoreView> scores) {
    }

    public record ImportSummary(long sessionId, String mpLink, long matchId, int gamesFetched, int imported,
                                int overwritten, int ignoredWarmup, int ignoredUnmatched,
                                List<Long> unmatchedOsuUserIds) {
    }

    public record SeedingSlot(long id, String label, String category, int orderIndex) {
    }

    public record SeedingRow(int seed, long entrantId, String displayName, String kind, Long osuUserId, Long teamId,
                             long totalScore, BigDecimal averageRank, BigDecimal averageZ, int mapsPlayed,
                             Map<Long, Long> scores) {
    }

    public record SeedingResponse(long tournamentId, long stageId, SeedingMethod method, boolean generated, boolean stale,
                                  List<SeedingSlot> slots, List<SeedingRow> standings) {
    }

    public List<SessionView> listSessions(long tournamentId) {
        tournamentService.requireVisible(tournamentId);
        return sessionMapper.findByTournament(tournamentId).stream().map(this::toSessionView).toList();
    }

    @Transactional
    public SessionView createSession(long tournamentId, SessionCommand command) {
        Tournament tournament = tournamentService.requireEntity(tournamentId);
        User user = auth.requireCurrentUser();
        auth.requirePermission(tournamentId, TournamentAuthService.PERM_QUALIFIER);
        auth.requireNotArchived(tournament);
        if (command.stageId() == null) {
            throw ApiException.badRequest("STAGE_REQUIRED", "请选择资格赛赛段");
        }
        Stage stage = stageMapper.findById(command.stageId())
                .filter(s -> s.getTournamentId() == tournamentId)
                .orElseThrow(() -> ApiException.notFound("资格赛赛段不存在"));
        if (stage.getType() != StageType.QUALIFIERS) {
            throw ApiException.badRequest("INVALID_STAGE", "资格赛场次只能绑定 QUALIFIERS 赛段");
        }
        String name = requireName(command.name(), 80, "请填写场次名称");
        MpLink parsed = parseMpLink(command.mpLink(), true);
        QualifierSession session = new QualifierSession();
        session.setTournamentId(tournamentId);
        session.setStageId(stage.getId());
        session.setName(name);
        session.setMpLink(parsed.link());
        session.setMpMatchId(parsed.matchId());
        session.setStatus(QualifierSessionStatus.SCHEDULED);
        session.setPlayedAt(command.playedAt());
        session.setCreatedByUserId(user.getId());
        sessionMapper.insert(session);
        return toSessionView(sessionMapper.findById(session.getId()).orElseThrow());
    }

    @Transactional
    public SessionView updateSession(long sessionId, SessionUpdateCommand command) {
        Tournament tournament = tournamentService.lockQualifierTournament(sessionId);
        QualifierSession session = requireSession(sessionId);
        auth.requirePermission(tournament.getId(), TournamentAuthService.PERM_QUALIFIER);
        auth.requireNotArchived(tournament);
        if (command.name() != null) {
            session.setName(requireName(command.name(), 80, "请填写场次名称"));
        }
        if (command.mpLink() != null) {
            MpLink parsed = parseMpLink(command.mpLink(), true);
            session.setMpLink(parsed.link());
            session.setMpMatchId(parsed.matchId());
        }
        if (command.playedAt() != null) {
            session.setPlayedAt(command.playedAt());
        }
        if (command.status() != null) {
            if (command.status() == session.getStatus()) {
                throw ApiException.conflict("INVALID_STATUS_TRANSITION", "场次已处于该状态");
            }
            if (!session.getStatus().allowedNext().contains(command.status())) {
                throw ApiException.conflict("INVALID_STATUS_TRANSITION",
                        "资格赛场次状态不能从 " + session.getStatus() + " 变更为 " + command.status());
            }
            if (command.status() == QualifierSessionStatus.VOID) {
                requireDraftNotFinalizedForAfterQualifiers(tournament);
                if (scoreMapper.countBySession(sessionId) > 0) tournamentService.invalidateSeeding(tournament);
            }
            session.setStatus(command.status());
        }
        sessionMapper.update(session);
        return toSessionView(sessionMapper.findById(sessionId).orElseThrow());
    }

    public SessionDetail detail(long sessionId) {
        QualifierSession session = requireSession(sessionId);
        Tournament tournament = tournamentService.requireEntity(session.getTournamentId());
        auth.requirePermission(tournament.getId(), TournamentAuthService.PERM_QUALIFIER);
        Stage stage = requireStage(session.getStageId());
        Mappool pool = mappoolMapper.findByStageId(stage.getId()).orElse(null);
        AuthUser user = auth.requireAuthUser();
        boolean mapPoolAccess = auth.hasPermission(tournament.getId(), user, TournamentAuthService.PERM_MAPPOOL);
        if (pool != null && !Boolean.TRUE.equals(pool.getPublished()) && !mapPoolAccess) {
            throw ApiException.forbidden("MAPPOOL_UNPUBLISHED", "图池尚未发布，无法进入成绩录入");
        }
        List<MappoolSlot> slots = pool == null ? List.of() : sortedSlots(pool.getId());
        Map<Long, MappoolSlot> slotById = new HashMap<>();
        slots.forEach(s -> slotById.put(s.getId(), s));
        Map<Long, Entrant> entrantById = new HashMap<>();
        List<EntrantOption> entrantOptions = new ArrayList<>();
        for (Entrant entrant : entrantMapper.findByTournament(tournament.getId())) {
            entrantById.put(entrant.getId(), entrant);
            if ("ACTIVE".equals(entrant.getStatus())) {
                entrantOptions.add(new EntrantOption(entrant.getId(), entrant.getDisplayName(), entrant.getKind(), entrant.getOsuUserId()));
            }
        }
        List<ScoreView> scores = scoreMapper.findBySessionId(sessionId).stream()
                .map(sc -> toScoreView(sc, entrantById.get(sc.getEntrantId()), slotById.get(sc.getSlotId())))
                .toList();
        List<EntrantOption> historical = scores.stream().map(ScoreView::entrantId).distinct()
                .map(entrantById::get).filter(e -> e != null && !"ACTIVE".equals(e.getStatus()))
                .map(e -> new EntrantOption(e.getId(), e.getDisplayName(), e.getKind(), e.getOsuUserId())).toList();
        return new SessionDetail(toSessionView(session), slots.stream().map(this::toSlotView).toList(), entrantOptions, historical, scores);
    }

    @Transactional
    public ScoreView putScore(long sessionId, long entrantId, long slotId, ScoreCommand command) {
        Tournament tournament = tournamentService.lockQualifierTournament(sessionId);
        QualifierSession session = requireSession(sessionId);
        auth.requirePermission(tournament.getId(), TournamentAuthService.PERM_QUALIFIER);
        auth.requireNotArchived(tournament);
        requireDraftNotFinalizedForAfterQualifiers(tournament);
        if (session.getStatus() == QualifierSessionStatus.VOID) {
            throw ApiException.conflict("SESSION_VOID", "已作废的场次不能录入成绩");
        }
        if (command.score() == null || command.score() < 0 || command.score() > 9_999_999_999L) {
            throw ApiException.badRequest("INVALID_SCORE", "分数需在 0–9,999,999,999 之间");
        }
        BigDecimal accuracy = command.accuracy();
        if (accuracy != null && (accuracy.signum() < 0 || accuracy.compareTo(BigDecimal.valueOf(100)) > 0)) {
            throw ApiException.badRequest("INVALID_ACCURACY", "准确率需在 0–100 之间");
        }
        if (accuracy != null && accuracy.scale() > 4) {
            accuracy = accuracy.setScale(4, RoundingMode.HALF_UP);
        }
        Integer maxCombo = command.maxCombo();
        if (maxCombo != null && (maxCombo < 0 || maxCombo > 100000)) {
            throw ApiException.badRequest("INVALID_MAX_COMBO", "最大连击数超出范围");
        }
        String mods = command.mods() == null || command.mods().isBlank() ? "NM" : command.mods().trim();
        if (mods.length() > 64) {
            throw ApiException.badRequest("INVALID_MODS", "mods 不能超过 64 个字符");
        }
        Entrant entrant = entrantMapper.findById(entrantId)
                .filter(e -> tournament.getId().equals(e.getTournamentId()))
                .orElseThrow(() -> ApiException.notFound("参赛席位不存在"));
        if (!"ACTIVE".equals(entrant.getStatus())) {
            throw ApiException.badRequest("ENTRANT_INACTIVE", "该参赛席位当前不是 ACTIVE 状态");
        }
        MappoolSlot slot = requireSlotInSessionStage(session, slotId);
        QualifierScore existing = scoreMapper.findOne(sessionId, entrantId, slotId).orElse(null);
        QualifierScore score = existing == null ? new QualifierScore() : existing;
        score.setTournamentId(tournament.getId());
        score.setStageId(session.getStageId());
        score.setSessionId(sessionId);
        score.setEntrantId(entrantId);
        score.setSlotId(slot.getId());
        score.setScoreValue(command.score());
        score.setAccuracy(accuracy);
        score.setMaxCombo(maxCombo);
        score.setMods(mods);
        score.setGameIndex(null);
        score.setSource("MANUAL");
        if (existing == null) {
            scoreMapper.insert(score);
        } else {
            scoreMapper.update(score);
        }
        tournamentService.invalidateSeeding(tournament);
        return toScoreView(scoreMapper.findOne(sessionId, entrantId, slotId).orElseThrow(), entrant, slot);
    }

    @Transactional
    public void deleteScore(long sessionId, long entrantId, long slotId) {
        Tournament tournament = tournamentService.lockQualifierTournament(sessionId);
        QualifierSession session = requireSession(sessionId);
        auth.requirePermission(tournament.getId(), TournamentAuthService.PERM_QUALIFIER);
        auth.requireNotArchived(tournament);
        requireDraftNotFinalizedForAfterQualifiers(tournament);
        if (session.getStatus() == QualifierSessionStatus.VOID) {
            throw ApiException.conflict("SESSION_VOID", "已作废的场次不能修改成绩");
        }
        if (scoreMapper.deleteOne(sessionId, entrantId, slotId) == 0) {
            throw ApiException.notFound("成绩记录不存在");
        }
        tournamentService.invalidateSeeding(tournament);
    }

    @Transactional(propagation = Propagation.SUPPORTS)
    public ImportSummary importMatch(long sessionId, String mpLink) {
        transactions.executeWithoutResult(status -> requireImportPermission(requireSession(sessionId)));
        MpLink parsed = parseMpLink(mpLink, false);
        MatchInfo match = osuApiClient.getMatch(parsed.matchId());
        return transactions.execute(status -> importGames(sessionId, parsed, match));
    }

    private Tournament requireImportPermission(QualifierSession session) {
        Tournament tournament = tournamentService.requireEntity(session.getTournamentId());
        auth.requirePermission(tournament.getId(), TournamentAuthService.PERM_QUALIFIER);
        auth.requireNotArchived(tournament);
        requireDraftNotFinalizedForAfterQualifiers(tournament);
        if (session.getStatus() == QualifierSessionStatus.VOID) {
            throw ApiException.conflict("SESSION_VOID", "已作废的场次不能导入成绩");
        }
        return tournament;
    }

    private ImportSummary importGames(long sessionId, MpLink parsed, MatchInfo match) {
        tournamentService.lockQualifierTournament(sessionId);
        QualifierSession session = sessionMapper.findByIdForUpdate(sessionId)
                .orElseThrow(() -> ApiException.notFound("资格赛场次不存在"));
        Tournament tournament = requireImportPermission(session);
        Stage stage = requireStage(session.getStageId());
        Mappool pool = mappoolMapper.findByStageId(stage.getId()).orElse(null);
        List<MappoolSlot> slots = pool == null ? List.of() : sortedSlots(pool.getId());
        Map<Long, List<MappoolSlot>> slotsByBeatmap = new HashMap<>();
        for (MappoolSlot slot : slots) {
            slotsByBeatmap.computeIfAbsent(slot.getBeatmapId(), k -> new ArrayList<>()).add(slot);
        }
        Map<Long, Long> userToEntrant = buildUserEntrantMap(tournament.getId());
        Map<Long, Entrant> entrantById = new HashMap<>();
        for (Entrant e : entrantMapper.findActiveByTournament(tournament.getId())) {
            entrantById.put(e.getId(), e);
        }
        Map<Long, MappoolSlot> slotById = new HashMap<>();
        slots.forEach(s -> slotById.put(s.getId(), s));

        Map<ScoreKey, ImportedGame> latest = new LinkedHashMap<>();
        Set<ScoreKey> overwrittenKeys = new HashSet<>();
        Set<Long> unmatchedUsers = new LinkedHashSet<>();
        int warmup = 0;
        int unmatchedGames = 0;
        int overwritten = 0;
        int imported = 0;
        for (GameInfo game : match.games()) {
            List<MappoolSlot> candidates = slotsByBeatmap.getOrDefault(game.beatmapId(), List.of());
            if (candidates.isEmpty()) {
                warmup++;
                continue;
            }
            MappoolSlot slot = chooseSlot(candidates, game.mods());
            Map<Long, Agg> agg = new LinkedHashMap<>();
            for (ScoreInfo sc : game.scores()) {
                Long entrantId = userToEntrant.get(sc.userId());
                if (entrantId == null) {
                    unmatchedUsers.add(sc.userId());
                    continue;
                }
                agg.computeIfAbsent(entrantId, k -> new Agg()).add(sc);
            }
            if (agg.isEmpty()) {
                unmatchedGames++;
                continue;
            }
            for (Map.Entry<Long, Agg> entry : agg.entrySet()) {
                ScoreKey key = new ScoreKey(entry.getKey(), slot.getId());
                if (latest.containsKey(key) || overwrittenKeys.contains(key)) {
                    overwritten++;
                }
                overwrittenKeys.add(key);
                latest.put(key, new ImportedGame(game, entry.getValue()));
            }
        }
        for (Map.Entry<ScoreKey, ImportedGame> entry : latest.entrySet()) {
            ScoreKey key = entry.getKey();
            ImportedGame importedGame = entry.getValue();
            Agg agg = importedGame.agg();
            QualifierScore existing = scoreMapper.findOne(sessionId, key.entrantId(), key.slotId()).orElse(null);
            if (existing != null) {
                overwritten++;
            }
            QualifierScore score = existing == null ? new QualifierScore() : existing;
            score.setTournamentId(tournament.getId());
            score.setStageId(session.getStageId());
            score.setSessionId(sessionId);
            score.setEntrantId(key.entrantId());
            score.setSlotId(key.slotId());
            score.setScoreValue(agg.total);
            score.setAccuracy(agg.accuracy());
            score.setMaxCombo(agg.maxCombo);
            score.setMods(importedGame.game().mods());
            score.setGameIndex(importedGame.game().id() > Integer.MAX_VALUE ? null : (int) importedGame.game().id());
            score.setSource("MP_IMPORT");
            if (existing == null) {
                scoreMapper.insert(score);
            } else {
                scoreMapper.update(score);
            }
            imported++;
        }
        if (imported > 0) tournamentService.invalidateSeeding(tournament);
        // Normalize link and record match id on the session.
        String link = parsed.link() != null ? parsed.link() : "https://osu.ppy.sh/community/matches/" + parsed.matchId();
        session.setMpLink(link);
        session.setMpMatchId(parsed.matchId());
        if (session.getPlayedAt() == null) {
            session.setPlayedAt(LocalDateTime.now());
        }
        sessionMapper.update(session);
        List<Long> unmatched = unmatchedUsers.stream().sorted().toList();
        return new ImportSummary(sessionId, link, parsed.matchId(), match.games().size(), imported, overwritten,
                warmup, unmatchedGames, unmatched);
    }

    public SeedingResponse seeding(long tournamentId, Long stageId, SeedingMethod requestedMethod) {
        tournamentService.requireVisible(tournamentId);
        Tournament tournament = tournamentService.requireEntity(tournamentId);
        Stage stage = resolveStage(tournamentId, stageId);
        SeedingMethod method = requestedMethod == null ? tournament.getSeedingMethod() : requestedMethod;
        boolean generated = !tournament.isSeedingStale()
                && (tournament.getSeededStageId() == null || tournament.getSeededStageId().equals(stage.getId()))
                && (tournament.getSeededMethod() == null || tournament.getSeededMethod() == method)
                && seedingEntrants(tournament).stream().anyMatch(e -> e.getSeedValue() != null);
        return computeSeeding(tournament, stage, method, generated);
    }

    @Transactional
    public SeedingResponse generateSeeding(long tournamentId, Long stageId, SeedingMethod requestedMethod) {
        Tournament tournament = tournamentService.lockTournament(tournamentId);
        auth.requirePermission(tournamentId, TournamentAuthService.PERM_QUALIFIER);
        auth.requireNotArchived(tournament);
        requireDraftNotFinalizedForAfterQualifiers(tournament);
        if (tournament.getStatus() != TournamentStatus.QUALIFIERS) {
            throw ApiException.conflict("SEEDING_LOCKED", "只有 QUALIFIERS 阶段可以生成种子排名");
        }
        return generateSeedingUnchecked(tournament, stageId, requestedMethod);
    }

    /** Writes seeds without permission checks (dev seeder / internal use). */
    @Transactional
    public SeedingResponse generateSeedingUnchecked(Tournament tournament, Long stageId, SeedingMethod requestedMethod) {
        long tournamentId = tournament.getId();
        Stage stage = resolveStage(tournamentId, stageId);
        SeedingMethod method = requestedMethod == null ? tournament.getSeedingMethod() : requestedMethod;
        SeedingResponse computed = computeSeeding(tournament, stage, method, false);
        if (computed.standings().isEmpty()) {
            return computed;
        }
        tournamentMapper.publishSeeds(tournamentId, stage.getId(), method);
        tournament.setSeedingStale(false);
        entrantMapper.clearSeeds(tournamentId);
        int seed = 1;
        for (SeedingRow row : computed.standings()) {
            entrantMapper.updateSeed(row.entrantId(), seed++);
        }
        return new SeedingResponse(tournamentId, stage.getId(), method, true, false, computed.slots(), computed.standings());
    }

    private SeedingResponse computeSeeding(Tournament tournament, Stage stage, SeedingMethod method, boolean generated) {
        Mappool pool = mappoolMapper.findByStageId(stage.getId()).orElse(null);
        List<MappoolSlot> allSlots = pool == null ? List.of() : sortedSlots(pool.getId());
        List<MappoolSlot> counted = allSlots.stream().filter(s -> s.getCategory() != com.tourneymanager.mappool.SlotCategory.TB).toList();
        if (counted.isEmpty()) {
            counted = allSlots;
        }
        List<SeedingSlot> slotViews = counted.stream()
                .map(s -> new SeedingSlot(s.getId(), s.getLabel(), s.getCategory().name(), s.getOrderIndex())).toList();
        if (counted.isEmpty()) {
            return new SeedingResponse(tournament.getId(), stage.getId(), method, generated, tournament.isSeedingStale(), slotViews, List.of());
        }
        Set<Long> countedIds = new LinkedHashSet<>();
        counted.forEach(s -> countedIds.add(s.getId()));
        List<Entrant> activeEntrants = seedingEntrants(tournament);
        Map<Long, Map<Long, Long>> bestScores = new LinkedHashMap<>();
        for (Entrant e : activeEntrants) {
            bestScores.put(e.getId(), new HashMap<>());
        }
        for (QualifierScore score : scoreMapper.findByTournamentStage(tournament.getId(), stage.getId())) {
            if (!countedIds.contains(score.getSlotId())) {
                continue;
            }
            Map<Long, Long> map = bestScores.get(score.getEntrantId());
            if (map == null) {
                continue;
            }
            map.merge(score.getSlotId(), score.getScoreValue(), Math::max);
        }
        Map<Long, Entrant> entrantById = new LinkedHashMap<>();
        List<Entrant> participants = new ArrayList<>();
        for (Entrant e : activeEntrants) {
            if (!bestScores.get(e.getId()).isEmpty()) {
                entrantById.put(e.getId(), e);
                participants.add(e);
            }
        }
        if (participants.isEmpty()) {
            return new SeedingResponse(tournament.getId(), stage.getId(), method, generated, tournament.isSeedingStale(), slotViews, List.of());
        }
        Map<Long, Long> totals = new HashMap<>();
        Map<Long, BigDecimal> avgRank = new HashMap<>();
        Map<Long, BigDecimal> avgZ = new HashMap<>();
        Map<Long, Integer> mapsPlayed = new HashMap<>();
        for (Entrant e : participants) {
            long total = 0;
            int played = 0;
            for (MappoolSlot slot : counted) {
                Long value = bestScores.get(e.getId()).get(slot.getId());
                if (value != null) {
                    total += value;
                    played++;
                }
            }
            totals.put(e.getId(), total);
            mapsPlayed.put(e.getId(), played);
        }
        if (method == SeedingMethod.AVG_RANK) {
            Map<Long, BigDecimal> rankSums = new HashMap<>();
            participants.forEach(e -> rankSums.put(e.getId(), BigDecimal.ZERO));
            for (MappoolSlot slot : counted) {
                List<Map.Entry<Entrant, Long>> ordered = participants.stream()
                        .map(e -> Map.entry(e, bestScores.get(e.getId()).getOrDefault(slot.getId(), 0L)))
                        .sorted((a, b) -> Long.compare(b.getValue(), a.getValue()))
                        .toList();
                long previousScore = Long.MIN_VALUE;
                int previousRank = 0;
                for (int i = 0; i < ordered.size(); i++) {
                    Map.Entry<Entrant, Long> item = ordered.get(i);
                    int rank = item.getValue() == previousScore ? previousRank : i + 1;
                    previousScore = item.getValue();
                    previousRank = rank;
                    rankSums.merge(item.getKey().getId(), BigDecimal.valueOf(rank), BigDecimal::add);
                }
            }
            BigDecimal divisor = BigDecimal.valueOf(counted.size());
            for (Entrant e : participants) {
                avgRank.put(e.getId(), rankSums.get(e.getId()).divide(divisor, 4, RoundingMode.HALF_UP));
            }
        } else if (method == SeedingMethod.Z_SCORE) {
            Map<Long, BigDecimal> zSums = new HashMap<>();
            participants.forEach(e -> zSums.put(e.getId(), BigDecimal.ZERO));
            for (MappoolSlot slot : counted) {
                double[] scores = new double[participants.size()];
                double sum = 0;
                for (int i = 0; i < participants.size(); i++) {
                    scores[i] = bestScores.get(participants.get(i).getId()).getOrDefault(slot.getId(), 0L);
                    sum += scores[i];
                }
                double mean = sum / scores.length;
                double variance = 0;
                for (double s : scores) {
                    variance += (s - mean) * (s - mean);
                }
                double std = Math.sqrt(variance / scores.length);
                for (int i = 0; i < participants.size(); i++) {
                    double z = std == 0 ? 0.0 : (scores[i] - mean) / std;
                    zSums.merge(participants.get(i).getId(), BigDecimal.valueOf(z), BigDecimal::add);
                }
            }
            BigDecimal divisor = BigDecimal.valueOf(counted.size());
            for (Entrant e : participants) {
                avgZ.put(e.getId(), zSums.get(e.getId()).divide(divisor, 4, RoundingMode.HALF_UP));
            }
        }
        Comparator<Entrant> comparator = switch (method) {
            case TOTAL_SCORE -> (a, b) -> {
                int c = Long.compare(totals.get(b.getId()), totals.get(a.getId()));
                if (c != 0) return c;
                return tieBreak(a, b);
            };
            case AVG_RANK -> (a, b) -> {
                int c = avgRank.get(a.getId()).compareTo(avgRank.get(b.getId()));
                if (c != 0) return c;
                c = Long.compare(totals.get(b.getId()), totals.get(a.getId()));
                if (c != 0) return c;
                return tieBreak(a, b);
            };
            case Z_SCORE -> (a, b) -> {
                int c = avgZ.get(b.getId()).compareTo(avgZ.get(a.getId()));
                if (c != 0) return c;
                c = Long.compare(totals.get(b.getId()), totals.get(a.getId()));
                if (c != 0) return c;
                return tieBreak(a, b);
            };
        };
        List<Entrant> ordered = participants.stream().sorted(comparator).toList();
        List<SeedingRow> standings = new ArrayList<>();
        int seed = 1;
        for (Entrant e : ordered) {
            Map<Long, Long> rowScores = new LinkedHashMap<>();
            for (MappoolSlot slot : counted) {
                rowScores.put(slot.getId(), bestScores.get(e.getId()).getOrDefault(slot.getId(), 0L));
            }
            BigDecimal ar = avgRank.getOrDefault(e.getId(), BigDecimal.ZERO);
            BigDecimal az = avgZ.getOrDefault(e.getId(), BigDecimal.ZERO);
            standings.add(new SeedingRow(seed++, e.getId(), e.getDisplayName(), e.getKind(), e.getOsuUserId(),
                    e.getTeamId(), totals.get(e.getId()), ar, az, mapsPlayed.get(e.getId()), rowScores));
        }
        return new SeedingResponse(tournament.getId(), stage.getId(), method, generated, tournament.isSeedingStale(), slotViews, standings);
    }

    private void requireDraftNotFinalizedForAfterQualifiers(Tournament tournament) {
        if (isAfterQualifiersDraft(tournament)) {
            DraftSession session = draftSessionMapper.findByTournamentId(tournament.getId()).orElse(null);
            if (session != null && session.getStatus() == DraftStatus.FINALIZED) {
                throw ApiException.conflict("DRAFT_FINALIZED", "选秀已锁定，无法修改个人资格赛成绩或重新生成个人种子");
            }
        }
    }

    private List<Entrant> seedingEntrants(Tournament tournament) {
        if (!isAfterQualifiersDraft(tournament)) {
            return entrantMapper.findActiveByTournament(tournament.getId());
        }
        Set<Long> approved = new HashSet<>();
        registrationMapper.findApproved(tournament.getId()).forEach(reg -> approved.add(reg.getId()));
        return entrantMapper.findByTournament(tournament.getId()).stream()
                .filter(e -> "PLAYER".equals(e.getKind()))
                .filter(e -> "ACTIVE".equals(e.getStatus()) || approved.contains(e.getRegistrationId()))
                .toList();
    }

    private static boolean isAfterQualifiersDraft(Tournament tournament) {
        return tournament.getFormat() == TournamentFormat.TEAM_DRAFT
                && tournament.getDraftTiming() == DraftTiming.AFTER_QUALIFIERS;
    }

    private static int tieBreak(Entrant a, Entrant b) {
        int c = a.getDisplayName().compareToIgnoreCase(b.getDisplayName());
        if (c != 0) return c;
        return Long.compare(a.getId(), b.getId());
    }

    private Map<Long, Long> buildUserEntrantMap(long tournamentId) {
        Map<Long, Long> map = new HashMap<>();
        for (Entrant e : entrantMapper.findActiveByTournament(tournamentId)) {
            if ("PLAYER".equals(e.getKind()) && e.getOsuUserId() != null) {
                map.put(e.getOsuUserId(), e.getId());
            } else if ("TEAM".equals(e.getKind()) && e.getTeamId() != null) {
                for (TeamMember member : teamMemberMapper.findActiveByTeamId(e.getTeamId())) {
                    map.putIfAbsent(member.getOsuUserId(), e.getId());
                }
            }
        }
        return map;
    }

    private static MappoolSlot chooseSlot(List<MappoolSlot> candidates, String mods) {
        if (candidates.size() == 1) {
            return candidates.get(0);
        }
        String upper = mods == null ? "" : mods.toUpperCase();
        List<String> priority = new ArrayList<>();
        if (upper.contains("DT") || upper.contains("NC")) priority.add("DT");
        if (upper.contains("HR")) priority.add("HR");
        if (upper.contains("HD")) priority.add("HD");
        if (upper.contains("FM") || upper.contains("FREEMOD")) priority.add("FM");
        priority.add("NM");
        for (String cat : priority) {
            for (MappoolSlot s : candidates) {
                if (s.getCategory().name().equals(cat)) {
                    return s;
                }
            }
        }
        return candidates.get(0);
    }

    private MappoolSlot requireSlotInSessionStage(QualifierSession session, long slotId) {
        MappoolSlot slot = slotMapper.findById(slotId).orElseThrow(() -> ApiException.notFound("图池槽位不存在"));
        Mappool pool = mappoolMapper.findByStageId(session.getStageId()).orElse(null);
        if (pool == null || !slot.getMappoolId().equals(pool.getId())) {
            throw ApiException.badRequest("SLOT_NOT_IN_STAGE", "该槽位不属于本场次的赛段图池");
        }
        return slot;
    }

    private Stage resolveStage(long tournamentId, Long stageId) {
        if (stageId != null) {
            Stage stage = stageMapper.findById(stageId)
                    .filter(s -> s.getTournamentId() == tournamentId)
                    .orElseThrow(() -> ApiException.notFound("资格赛赛段不存在"));
            if (stage.getType() != StageType.QUALIFIERS) {
                throw ApiException.badRequest("INVALID_STAGE", "请选择 QUALIFIERS 赛段");
            }
            return stage;
        }
        return stageMapper.findByTournament(tournamentId).stream()
                .filter(s -> s.getType() == StageType.QUALIFIERS)
                .findFirst()
                .orElseThrow(() -> ApiException.notFound("请先创建 QUALIFIERS 赛段"));
    }

    private QualifierSession requireSession(long id) {
        return sessionMapper.findById(id).orElseThrow(() -> ApiException.notFound("资格赛场次不存在"));
    }

    private Stage requireStage(long id) {
        return stageMapper.findById(id).orElseThrow(() -> ApiException.notFound("赛段不存在"));
    }

    private List<MappoolSlot> sortedSlots(long mappoolId) {
        return slotMapper.findByMappoolId(mappoolId).stream()
                .sorted(Comparator.comparingInt((MappoolSlot s) -> categoryRank(s.getCategory()))
                        .thenComparing(MappoolSlot::getOrderIndex))
                .toList();
    }

    private SessionView toSessionView(QualifierSession s) {
        Stage stage = stageMapper.findById(s.getStageId()).orElse(null);
        User creator = userMapper.findById(s.getCreatedByUserId()).orElse(null);
        return new SessionView(s.getId(), s.getTournamentId(), s.getStageId(), stage == null ? "" : stage.getName(),
                s.getName(), s.getMpLink(), s.getMpMatchId(), s.getStatus(), s.getPlayedAt(),
                creator == null ? "" : creator.getUsername(), scoreMapper.countBySession(s.getId()),
                s.getCreatedAt(), s.getUpdatedAt());
    }

    private ScoreView toScoreView(QualifierScore s, Entrant entrant, MappoolSlot slot) {
        return new ScoreView(s.getId(), s.getSessionId(), s.getEntrantId(),
                entrant == null ? "(未知选手)" : entrant.getDisplayName(), s.getSlotId(),
                slot == null ? "" : slot.getLabel(), s.getScoreValue(), s.getAccuracy(), s.getMaxCombo(), s.getMods(),
                s.getGameIndex(), s.getSource(), s.getUpdatedAt());
    }

    private MappoolService.SlotView toSlotView(MappoolSlot s) {
        return new MappoolService.SlotView(s.getId(), s.getMappoolId(), s.getCategory(), s.getOrderIndex(), s.getLabel(),
                s.getBeatmapId(), s.getBeatmapsetId(), s.getArtist(), s.getTitle(), s.getVersion(), s.getMapper(),
                s.getStarRating(), s.getMode(), s.getTotalLength(), s.getBpm(), s.getCustomNote(), s.getUpdatedAt());
    }

    private static int categoryRank(com.tourneymanager.mappool.SlotCategory category) {
        return switch (category) {
            case NM -> 0;
            case HD -> 1;
            case HR -> 2;
            case DT -> 3;
            case FM -> 4;
            case TB -> 5;
        };
    }

    private static String requireName(String raw, int max, String emptyMessage) {
        String value = raw == null ? "" : raw.trim();
        if (value.isEmpty()) {
            throw ApiException.badRequest("INVALID_NAME", emptyMessage);
        }
        if (value.length() > max) {
            throw ApiException.badRequest("INVALID_NAME", "名称不能超过 " + max + " 个字符");
        }
        return value;
    }

    private static MpLink parseMpLink(String raw, boolean allowEmpty) {
        return com.tourneymanager.osu.MpLinkParser.parse(raw, allowEmpty);
    }

    private record ScoreKey(long entrantId, long slotId) {
    }

    private record ImportedGame(GameInfo game, Agg agg) {
    }

    private static final class Agg {
        long total;
        double accuracyWeighted;
        double accuracyWeight;
        Integer maxCombo;

        void add(ScoreInfo sc) {
            total += sc.score();
            if (sc.accuracy() != null) {
                double weight = Math.max(1.0, sc.score());
                accuracyWeighted += sc.accuracy() * weight;
                accuracyWeight += weight;
            }
            if (sc.maxCombo() != null && (maxCombo == null || sc.maxCombo() > maxCombo)) {
                maxCombo = sc.maxCombo();
            }
        }

        BigDecimal accuracy() {
            if (accuracyWeight <= 0) {
                return null;
            }
            return BigDecimal.valueOf(accuracyWeighted / accuracyWeight).setScale(4, RoundingMode.HALF_UP);
        }
    }
}
