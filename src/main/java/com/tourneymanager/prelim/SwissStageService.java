package com.tourneymanager.prelim;

import com.tourneymanager.auth.TournamentAuthService;
import com.tourneymanager.bracket.BracketMatch;
import com.tourneymanager.bracket.BracketMatchMapper;
import com.tourneymanager.bracket.BracketSection;
import com.tourneymanager.bracket.MatchStatus;
import com.tourneymanager.common.ApiException;
import com.tourneymanager.draft.DraftSession;
import com.tourneymanager.draft.DraftSessionMapper;
import com.tourneymanager.draft.DraftStatus;
import com.tourneymanager.mappool.Mappool;
import com.tourneymanager.mappool.MappoolMapper;
import com.tourneymanager.mappool.Stage;
import com.tourneymanager.mappool.StageMapper;
import com.tourneymanager.mappool.StageType;
import com.tourneymanager.registration.Entrant;
import com.tourneymanager.registration.EntrantMapper;
import com.tourneymanager.tournament.PrelimFormat;
import com.tourneymanager.tournament.Tournament;
import com.tourneymanager.tournament.TournamentFormat;
import com.tourneymanager.tournament.TournamentService;
import com.tourneymanager.tournament.TournamentStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class SwissStageService {
    private static final Set<Integer> VALID_BEST_OF = Set.of(1, 3, 5, 7, 9, 11, 13, 15);

    private final SwissStageConfigMapper configMapper;
    private final SwissEntryMapper entryMapper;
    private final BracketMatchMapper matchMapper;
    private final StageMapper stageMapper;
    private final MappoolMapper mappoolMapper;
    private final EntrantMapper entrantMapper;
    private final DraftSessionMapper draftSessionMapper;
    private final TournamentService tournamentService;
    private final TournamentAuthService auth;

    // ---------------------------------------------------------------- records

    public record ConfigCommand(SwissMode mode, Integer totalRounds, Integer winsToAdvance,
                                Integer lossesToEliminate, Integer bestOf, Integer advanceWbCount,
                                Integer advanceLbCount, Integer pool1UntilRound) {
    }

    public record TiebreakItem(long entrantId, Integer tiebreakOrder) {
    }

    public record EntrantBrief(long entrantId, String displayName, Integer seed, String kind, Long osuUserId, Long teamId) {
    }

    public record StandingItem(long entrantId, String displayName, Integer seed, int initialSeed, int rank,
                               SwissEntrantStatus status, String record, int wins, int losses, int byes,
                               int mapsWon, int mapsLost, int mapDiff, int buchholzScore, int sbScore,
                               Integer bestDefeatedOppRank, Integer bestOppRank, QualificationZone zone,
                               Integer tiebreakOrder, boolean tied) {
    }

    public record SwissMatchItem(long id, long stageId, String stageName, StageType stageType, int roundNumber,
                                 int matchNumber, String swissBucket, int bestOf, EntrantBrief entrant1,
                                 EntrantBrief entrant2, boolean slot2Bye, Integer entrant1Score, Integer entrant2Score,
                                 Long winnerEntrantId, MatchStatus status, LocalDateTime scheduledAt, String mpLink) {
    }

    public record SwissRoundView(int roundNumber, StageType stageType, String stageName,
                                 int completedMatches, int totalMatches, List<SwissMatchItem> matches) {
    }

    public record BucketGroupView(String record, SwissEntrantStatus status, List<StandingItem> entrants) {
    }

    public record SwissBoardView(long tournamentId, PrelimStageStatus status, SwissMode mode, int totalRounds,
                                 int winsToAdvance, int lossesToEliminate, int bestOf, int advanceWbCount,
                                 int advanceLbCount, int pool1UntilRound, int currentRound, int totalMatches,
                                 int completedMatches, boolean canPairNextRound, boolean readyForBracket,
                                 boolean hasUnresolvedTies, List<StandingItem> standings,
                                 List<BucketGroupView> buckets, List<SwissRoundView> rounds) {
    }

    public record QualifierResult(List<Long> wbEntrants, List<Long> lbEntrants) {
    }

    // -------------------------------------------------------------- read side

    public SwissBoardView board(long tournamentId) {
        Tournament tournament = tournamentService.requireVisible(tournamentId);
        ensurePrelimEnabled(tournament);
        SwissStageConfig cfg = configMapper.findByTournamentId(tournamentId)
                .orElseGet(() -> defaultConfig(tournamentId));
        List<SwissEntry> entries = entryMapper.findByTournament(tournamentId);
        List<BracketMatch> matches = matchMapper.findBySection(tournamentId, BracketSection.SWISS.name());
        Map<Long, Entrant> entrantById = entrantIndex(tournamentId);
        Map<Long, Stage> stageById = new HashMap<>();
        stageMapper.findByTournament(tournamentId).forEach(s -> stageById.put(s.getId(), s));

        List<SwissStandingsCalculator.SwissStandingRow> computed = entries.isEmpty()
                ? List.of()
                : SwissStandingsCalculator.compute(cfg, entries, matches);

        boolean anyTies = false;
        List<StandingItem> standings = new ArrayList<>();
        Map<String, List<StandingItem>> bucketMap = new LinkedHashMap<>();
        for (SwissStandingsCalculator.SwissStandingRow r : computed) {
            Entrant e = entrantById.get(r.entrantId());
            if (r.tied()) anyTies = true;
            StandingItem item = new StandingItem(
                    r.entrantId(), e == null ? "#" + r.entrantId() : e.getDisplayName(),
                    e == null ? null : e.getSeedValue(), r.initialSeed(), r.rank(), r.status(),
                    r.record(), r.wins(), r.losses(), r.byes(), r.mapsWon(), r.mapsLost(),
                    r.mapDiff(), r.buchholzScore(), r.sbScore(), r.bestDefeatedOppRank(),
                    r.bestOppRank(), r.zone(), r.tiebreakOrder(), r.tied()
            );
            standings.add(item);
            bucketMap.computeIfAbsent(r.record(), k -> new ArrayList<>()).add(item);
        }

        List<BucketGroupView> buckets = new ArrayList<>();
        for (Map.Entry<String, List<StandingItem>> be : bucketMap.entrySet()) {
            SwissEntrantStatus st = be.getValue().get(0).status();
            buckets.add(new BucketGroupView(be.getKey(), st, be.getValue()));
        }
        buckets.sort((a, b) -> {
            int sa = a.status() == SwissEntrantStatus.ADVANCED ? 0 : (a.status() == SwissEntrantStatus.ACTIVE ? 1 : 2);
            int sb = b.status() == SwissEntrantStatus.ADVANCED ? 0 : (b.status() == SwissEntrantStatus.ACTIVE ? 1 : 2);
            if (sa != sb) return Integer.compare(sa, sb);
            int[] pa = parseRecord(a.record());
            int[] pb = parseRecord(b.record());
            int cw = Integer.compare(pb[0], pa[0]);
            return cw != 0 ? cw : Integer.compare(pa[1], pb[1]);
        });

        Map<Integer, List<SwissMatchItem>> byRound = new TreeMap<>();
        int completed = 0;
        int maxRound = 0;
        for (BracketMatch m : matches) {
            if (m.getStatus().terminal()) completed++;
            maxRound = Math.max(maxRound, m.getRoundNumber());
            Stage st = stageById.get(m.getStageId());
            byRound.computeIfAbsent(m.getRoundNumber(), k -> new ArrayList<>()).add(new SwissMatchItem(
                    m.getId(), m.getStageId(), st == null ? "" : st.getName(),
                    st == null ? StageType.SWISS_1 : st.getType(), m.getRoundNumber(),
                    m.getMatchNumber(), m.getSwissBucket(), m.getBestOf(),
                    brief(entrantById, m.getEntrant1Id()), brief(entrantById, m.getEntrant2Id()),
                    Boolean.TRUE.equals(m.getSlot2Bye()), m.getEntrant1Score(), m.getEntrant2Score(),
                    m.getWinnerEntrantId(), m.getStatus(), m.getScheduledAt(), m.getMpLink()
            ));
        }

        List<SwissRoundView> roundViews = new ArrayList<>();
        for (Map.Entry<Integer, List<SwissMatchItem>> re : byRound.entrySet()) {
            List<SwissMatchItem> rm = re.getValue();
            int done = (int) rm.stream().filter(m -> m.status().terminal()).count();
            StageType stType = rm.get(0).stageType();
            String stName = rm.get(0).stageName();
            roundViews.add(new SwissRoundView(re.getKey(), stType, stName, done, rm.size(), rm));
        }

        int currentRound = Math.max(cfg.getCurrentRound(), maxRound);
        boolean allMatchesDone = !matches.isEmpty() && completed == matches.size();
        boolean stageDone = isStageCompleted(cfg, currentRound, allMatchesDone, computed);
        boolean canPairNext = !entries.isEmpty() && currentRound > 0 && allMatchesDone && !stageDone;
        PrelimStageStatus effectiveStatus = matches.isEmpty()
                ? PrelimStageStatus.SETUP
                : (stageDone ? PrelimStageStatus.COMPLETED : PrelimStageStatus.LIVE);

        return new SwissBoardView(
                tournamentId, effectiveStatus, cfg.getMode(), cfg.getTotalRounds(),
                cfg.getWinsToAdvance(), cfg.getLossesToEliminate(), cfg.getBestOf(),
                cfg.getAdvanceWbCount(), cfg.getAdvanceLbCount(), cfg.getPool1UntilRound(),
                currentRound, matches.size(), completed, canPairNext, stageDone, anyTies,
                standings, buckets, roundViews
        );
    }

    public QualifierResult extractQualifiers(long tournamentId) {
        SwissStageConfig cfg = configMapper.findByTournamentId(tournamentId)
                .orElseThrow(() -> ApiException.conflict("SWISS_NOT_READY", "瑞士轮尚未配置或启动"));
        List<SwissEntry> entries = entryMapper.findByTournament(tournamentId);
        List<BracketMatch> matches = matchMapper.findBySection(tournamentId, BracketSection.SWISS.name());
        if (entries.isEmpty() || matches.isEmpty()) {
            throw ApiException.conflict("SWISS_NOT_READY", "瑞士轮尚未开始");
        }
        long completed = matches.stream().filter(m -> m.getStatus().terminal()).count();
        boolean allDone = completed == matches.size();
        List<SwissStandingsCalculator.SwissStandingRow> computed = SwissStandingsCalculator.compute(cfg, entries, matches);
        int maxRound = matches.stream().mapToInt(BracketMatch::getRoundNumber).max().orElse(0);
        if (!isStageCompleted(cfg, Math.max(cfg.getCurrentRound(), maxRound), allDone, computed)) {
            throw ApiException.conflict("SWISS_NOT_COMPLETED", "瑞士轮尚未结束，无法生成淘汰赛对阵");
        }
        List<Long> wb = new ArrayList<>();
        List<Long> lb = new ArrayList<>();
        for (SwissStandingsCalculator.SwissStandingRow r : computed) {
            if (r.zone() == QualificationZone.WB) wb.add(r.entrantId());
            else if (r.zone() == QualificationZone.LB) lb.add(r.entrantId());
        }
        return new QualifierResult(wb, lb);
    }

    // ------------------------------------------------------------- write side

    @Transactional
    public SwissBoardView updateConfig(long tournamentId, ConfigCommand command) {
        Tournament tournament = requireWritableTournament(tournamentId);
        if (matchMapper.countBySection(tournamentId, BracketSection.SWISS.name()) > 0) {
            throw ApiException.conflict("SWISS_LOCKED", "瑞士轮已开赛，请先重置后再修改配置");
        }
        SwissStageConfig cfg = getOrCreateConfig(tournamentId);
        applyConfig(cfg, command);
        configMapper.update(cfg);
        return board(tournament.getId());
    }

    @Transactional
    public SwissBoardView start(long tournamentId) {
        Tournament tournament = requireWritableTournament(tournamentId);
        if (tournament.getStatus() != TournamentStatus.QUALIFIERS && tournament.getStatus() != TournamentStatus.BRACKET) {
            throw ApiException.conflict("INVALID_TOURNAMENT_STATUS", "请在资格赛或淘汰赛阶段启动瑞士轮");
        }
        startUnchecked(tournament);
        return board(tournamentId);
    }

    @Transactional
    public void startUnchecked(Tournament tournament) {
        long tournamentId = tournament.getId();
        ensurePrelimEnabled(tournament);
        if (matchMapper.countBySection(tournamentId, BracketSection.SWISS.name()) > 0) {
            throw ApiException.conflict("SWISS_ALREADY_STARTED", "瑞士轮已启动");
        }
        List<Entrant> eligible = eligibleEntrants(tournament);
        if (eligible.size() < 4) {
            throw ApiException.conflict("NOT_ENOUGH_ENTRANTS", "瑞士轮至少需要 4 名/支已通过的参赛者");
        }
        SwissStageConfig cfg = getOrCreateConfig(tournamentId);
        entryMapper.deleteByTournament(tournamentId);
        for (int i = 0; i < eligible.size(); i++) {
            SwissEntry e = new SwissEntry();
            e.setTournamentId(tournamentId);
            e.setEntrantId(eligible.get(i).getId());
            e.setInitialSeed(i + 1);
            entryMapper.insert(e);
        }
        pairRoundInternal(tournamentId, cfg, 1);
    }

    @Transactional
    public SwissBoardView pairNextRound(long tournamentId) {
        Tournament tournament = requireWritableTournament(tournamentId);
        pairNextRoundUnchecked(tournament);
        return board(tournamentId);
    }

    @Transactional
    public void pairNextRoundUnchecked(Tournament tournament) {
        long tournamentId = tournament.getId();
        ensurePrelimEnabled(tournament);
        SwissStageConfig cfg = getOrCreateConfig(tournamentId);
        List<BracketMatch> existing = matchMapper.findBySection(tournamentId, BracketSection.SWISS.name());
        if (existing.isEmpty()) {
            throw ApiException.conflict("SWISS_NOT_STARTED", "请先启动瑞士轮第 1 轮");
        }
        long unfinished = existing.stream().filter(m -> !m.getStatus().terminal()).count();
        if (unfinished > 0) {
            throw ApiException.conflict("SWISS_ROUND_IN_PROGRESS", "当前轮次仍有 " + unfinished + " 场比赛未结束，不能生成下一轮");
        }
        List<SwissEntry> entries = entryMapper.findByTournament(tournamentId);
        List<SwissStandingsCalculator.SwissStandingRow> computed = SwissStandingsCalculator.compute(cfg, entries, existing);
        int maxRound = existing.stream().mapToInt(BracketMatch::getRoundNumber).max().orElse(0);
        if (isStageCompleted(cfg, Math.max(cfg.getCurrentRound(), maxRound), true, computed)) {
            throw ApiException.conflict("SWISS_COMPLETED", "瑞士轮已全部结束");
        }
        int nextRound = Math.max(cfg.getCurrentRound(), maxRound) + 1;
        pairRoundInternal(tournamentId, cfg, nextRound);
    }

    @Transactional
    public SwissBoardView updateTiebreak(long tournamentId, List<TiebreakItem> items) {
        requireWritableTournament(tournamentId);
        if (items == null || items.isEmpty()) {
            throw ApiException.badRequest("INVALID_TIEBREAK", "请提供同分顺位");
        }
        for (TiebreakItem item : items) {
            if (item.tiebreakOrder() != null && item.tiebreakOrder() < 1) {
                throw ApiException.badRequest("INVALID_TIEBREAK", "抽签顺位必须 >= 1");
            }
            entryMapper.updateTiebreakOrder(tournamentId, item.entrantId(), item.tiebreakOrder());
        }
        return board(tournamentId);
    }

    @Transactional
    public SwissBoardView reset(long tournamentId) {
        requireWritableTournament(tournamentId);
        if (matchMapper.countKnockoutByTournament(tournamentId) > 0) {
            throw ApiException.conflict("BRACKET_EXISTS", "淘汰赛对阵已生成，不能重置瑞士轮");
        }
        if (matchMapper.countPlayedBySection(tournamentId, BracketSection.SWISS.name()) > 0) {
            throw ApiException.conflict("SWISS_IN_PROGRESS", "已有瑞士轮比赛开始或完成，不能重置");
        }
        matchMapper.deleteBySection(tournamentId, BracketSection.SWISS.name());
        entryMapper.deleteByTournament(tournamentId);
        SwissStageConfig cfg = getOrCreateConfig(tournamentId);
        cfg.setStatus(PrelimStageStatus.SETUP);
        cfg.setCurrentRound(0);
        configMapper.update(cfg);
        return board(tournamentId);
    }

    @Transactional
    public SwissStageConfig getOrCreateConfig(long tournamentId) {
        return configMapper.findByTournamentId(tournamentId).orElseGet(() -> {
            SwissStageConfig cfg = defaultConfig(tournamentId);
            configMapper.insert(cfg);
            return configMapper.findByTournamentId(tournamentId).orElseThrow();
        });
    }

    // --------------------------------------------------------------- helpers

    private void pairRoundInternal(long tournamentId, SwissStageConfig cfg, int roundNumber) {
        List<SwissEntry> entries = entryMapper.findByTournament(tournamentId);
        List<BracketMatch> prior = matchMapper.findBySection(tournamentId, BracketSection.SWISS.name());
        List<SwissStandingsCalculator.SwissStandingRow> standings = SwissStandingsCalculator.compute(cfg, entries, prior);
        List<SwissPlanner.PlannedSwissMatch> planned = SwissPlanner.pairRound(cfg, roundNumber, standings, prior);
        if (planned.isEmpty()) {
            throw ApiException.conflict("SWISS_COMPLETED", "没有可继续配对的参赛者");
        }
        Stage stage = roundNumber <= cfg.getPool1UntilRound()
                ? ensureStage(tournamentId, StageType.SWISS_1, "Swiss Pool 1")
                : ensureStage(tournamentId, StageType.SWISS_2, "Swiss Pool 2");
        LocalDateTime now = LocalDateTime.now();
        for (SwissPlanner.PlannedSwissMatch pm : planned) {
            BracketMatch match = new BracketMatch();
            match.setTournamentId(tournamentId);
            match.setStageId(stage.getId());
            match.setSection(BracketSection.SWISS);
            match.setSwissBucket(pm.swissBucket());
            match.setRoundNumber(pm.roundNumber());
            match.setRoundName("Swiss R" + pm.roundNumber() + (pm.swissBucket() != null ? " · " + pm.swissBucket() : ""));
            match.setMatchNumber(pm.matchNumber());
            match.setBestOf(cfg.getBestOf());
            match.setEntrant1Id(pm.entrant1Id());
            match.setEntrant2Id(pm.entrant2Id());
            match.setSlot1Bye(false);
            match.setSlot2Bye(pm.slot2Bye());
            if (pm.slot2Bye()) {
                match.setStatus(MatchStatus.COMPLETED);
                match.setWinnerEntrantId(pm.entrant1Id());
                match.setCompletedAt(now);
                match.setNotes("轮空自动获胜");
            } else {
                match.setStatus(MatchStatus.SCHEDULED);
                match.setNotes("");
            }
            matchMapper.insert(match);
        }
        cfg.setCurrentRound(roundNumber);
        cfg.setStatus(PrelimStageStatus.LIVE);
        configMapper.update(cfg);
    }

    private static boolean isStageCompleted(SwissStageConfig cfg, int currentRound, boolean allMatchesDone,
                                            List<SwissStandingsCalculator.SwissStandingRow> computed) {
        if (!allMatchesDone || computed.isEmpty() || currentRound <= 0) {
            return false;
        }
        if (cfg.getMode() == SwissMode.WIN_LOSS_BUCKET) {
            return computed.stream().noneMatch(r -> r.status() == SwissEntrantStatus.ACTIVE);
        }
        return currentRound >= cfg.getTotalRounds();
    }

    private static SwissStageConfig defaultConfig(long tournamentId) {
        SwissStageConfig cfg = new SwissStageConfig();
        cfg.setTournamentId(tournamentId);
        cfg.setStatus(PrelimStageStatus.SETUP);
        cfg.setMode(SwissMode.WIN_LOSS_BUCKET);
        cfg.setTotalRounds(5);
        cfg.setWinsToAdvance(3);
        cfg.setLossesToEliminate(3);
        cfg.setBestOf(9);
        cfg.setAdvanceWbCount(4);
        cfg.setAdvanceLbCount(4);
        cfg.setPool1UntilRound(2);
        cfg.setCurrentRound(0);
        return cfg;
    }

    private void applyConfig(SwissStageConfig cfg, ConfigCommand cmd) {
        if (cmd == null) return;
        if (cmd.mode() != null) cfg.setMode(cmd.mode());
        if (cmd.totalRounds() != null) {
            if (cmd.totalRounds() < 1 || cmd.totalRounds() > 15) {
                throw ApiException.badRequest("INVALID_ROUNDS", "总轮次需在 1–15 之间");
            }
            cfg.setTotalRounds(cmd.totalRounds());
        }
        if (cmd.winsToAdvance() != null) {
            if (cmd.winsToAdvance() < 1 || cmd.winsToAdvance() > 10) {
                throw ApiException.badRequest("INVALID_THRESHOLD", "晋级胜场门槛需在 1–10 之间");
            }
            cfg.setWinsToAdvance(cmd.winsToAdvance());
        }
        if (cmd.lossesToEliminate() != null) {
            if (cmd.lossesToEliminate() < 1 || cmd.lossesToEliminate() > 10) {
                throw ApiException.badRequest("INVALID_THRESHOLD", "淘汰负场门槛需在 1–10 之间");
            }
            cfg.setLossesToEliminate(cmd.lossesToEliminate());
        }
        if (cmd.bestOf() != null) {
            if (!VALID_BEST_OF.contains(cmd.bestOf())) {
                throw ApiException.badRequest("INVALID_BEST_OF", "BO 必须为 1–15 之间的奇数");
            }
            cfg.setBestOf(cmd.bestOf());
        }
        if (cmd.advanceWbCount() != null) {
            if (cmd.advanceWbCount() < 1 || cmd.advanceWbCount() > 64) {
                throw ApiException.badRequest("INVALID_ADVANCE", "晋级胜者组名额需在 1–64 之间");
            }
            cfg.setAdvanceWbCount(cmd.advanceWbCount());
        }
        if (cmd.advanceLbCount() != null) {
            if (cmd.advanceLbCount() < 0 || cmd.advanceLbCount() > 64) {
                throw ApiException.badRequest("INVALID_ADVANCE", "晋级败者组名额需在 0–64 之间");
            }
            cfg.setAdvanceLbCount(cmd.advanceLbCount());
        }
        if (cmd.pool1UntilRound() != null) {
            if (cmd.pool1UntilRound() < 1 || cmd.pool1UntilRound() > 15) {
                throw ApiException.badRequest("INVALID_POOL_SPLIT", "图池一切换轮次需在 1–15 之间");
            }
            cfg.setPool1UntilRound(cmd.pool1UntilRound());
        }
    }

    private Stage ensureStage(long tournamentId, StageType type, String name) {
        return stageMapper.findByTournamentAndType(tournamentId, type.name()).orElseGet(() -> {
            Stage stage = new Stage();
            stage.setTournamentId(tournamentId);
            stage.setName(name);
            stage.setType(type);
            stage.setSortOrder(stageMapper.maxSortOrder(tournamentId) + 1);
            stageMapper.insert(stage);
            Mappool pool = new Mappool();
            pool.setStageId(stage.getId());
            pool.setName(name + " Mappool");
            pool.setDescription("");
            pool.setPublished(false);
            mappoolMapper.insert(pool);
            return stage;
        });
    }

    private Tournament requireWritableTournament(long tournamentId) {
        Tournament tournament = tournamentService.requireEntity(tournamentId);
        auth.requirePermission(tournamentId, TournamentAuthService.PERM_BRACKET);
        auth.requireNotArchived(tournament);
        ensurePrelimEnabled(tournament);
        return tournament;
    }

    private static void ensurePrelimEnabled(Tournament tournament) {
        if (tournament.getFormat() == TournamentFormat.BATTLE_ROYALE) {
            throw ApiException.conflict("FORMAT_MISMATCH", "吃鸡缩圈赛不使用瑞士轮模块");
        }
        if (tournament.getPrelimFormat() != PrelimFormat.SWISS) {
            throw ApiException.conflict("SWISS_NOT_ENABLED", "本赛事未启用瑞士轮阶段");
        }
    }

    private List<Entrant> eligibleEntrants(Tournament tournament) {
        List<Entrant> entrants = new ArrayList<>(entrantMapper.findActiveByTournament(tournament.getId()));
        if (tournament.getFormat() == TournamentFormat.TEAM_DRAFT) {
            DraftSession draftSession = draftSessionMapper.findByTournamentId(tournament.getId()).orElse(null);
            if (draftSession == null || draftSession.getStatus() != DraftStatus.FINALIZED) {
                return List.of();
            }
            entrants.removeIf(e -> !"TEAM".equals(e.getKind()));
        }
        entrants.sort(Comparator.comparing((Entrant e) -> e.getSeedValue() == null ? Integer.MAX_VALUE : e.getSeedValue())
                .thenComparing(Entrant::getId));
        return entrants;
    }

    private Map<Long, Entrant> entrantIndex(long tournamentId) {
        Map<Long, Entrant> map = new LinkedHashMap<>();
        entrantMapper.findByTournament(tournamentId).forEach(e -> map.put(e.getId(), e));
        return map;
    }

    private static EntrantBrief brief(Map<Long, Entrant> map, Long id) {
        if (id == null) return null;
        Entrant e = map.get(id);
        return e == null ? null : new EntrantBrief(e.getId(), e.getDisplayName(), e.getSeedValue(), e.getKind(),
                e.getOsuUserId(), e.getTeamId());
    }

    private static int[] parseRecord(String rec) {
        try {
            String[] parts = rec.split("-");
            return new int[]{Integer.parseInt(parts[0]), Integer.parseInt(parts[1])};
        } catch (RuntimeException ex) {
            return new int[]{0, 0};
        }
    }
}
