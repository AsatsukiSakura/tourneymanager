package com.tourneymanager.prelim;

import com.tourneymanager.auth.TournamentAuthService;
import com.tourneymanager.bracket.BracketMatch;
import com.tourneymanager.bracket.BracketMatchMapper;
import com.tourneymanager.bracket.BracketSection;
import com.tourneymanager.bracket.MatchStatus;
import com.tourneymanager.common.ApiException;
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
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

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
    private final PrelimRoster roster;
    private final TournamentService tournamentService;
    private final TournamentAuthService auth;
    private final TransactionTemplate transactions;
    private final SwissRoundCalculator roundCalculator;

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
                               Integer tiebreakOrder, Long tieGroup, boolean tied) {
    }

    public record SwissMatchItem(long id, long stageId, String stageName, StageType stageType, int roundNumber,
                                 int matchNumber, String swissBucket, boolean rematch, int bestOf, EntrantBrief entrant1,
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
                                 int eligibleCount, boolean bracketExists, boolean canReset, boolean hasUnresolvedTies, List<StandingItem> standings,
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
                    r.bestOppRank(), r.zone(), r.tiebreakOrder(), r.tieGroup(), r.tied()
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
        java.util.Set<List<Long>> opponents = new java.util.HashSet<>();
        for (BracketMatch m : matches.stream().sorted(java.util.Comparator.comparingInt(BracketMatch::getRoundNumber)).toList()) {
            Long a = m.getEntrant1Id(), b = m.getEntrant2Id();
            boolean rematch = a != null && b != null && !opponents.add(List.of(Math.min(a, b), Math.max(a, b)));
            if (m.getStatus().terminal()) completed++;
            maxRound = Math.max(maxRound, m.getRoundNumber());
            Stage st = stageById.get(m.getStageId());
            byRound.computeIfAbsent(m.getRoundNumber(), k -> new ArrayList<>()).add(new SwissMatchItem(
                    m.getId(), m.getStageId(), st == null ? "" : st.getName(),
                    st == null ? StageType.SWISS_1 : st.getType(), m.getRoundNumber(),
                    m.getMatchNumber(), m.getSwissBucket(), rematch, m.getBestOf(),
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
        boolean stageDone = SwissRoundCalculator.isStageCompleted(cfg, currentRound, allMatchesDone, computed);
        List<Entrant> eligible = roster.eligibleEntrants(tournament);
        boolean rosterValid = PrelimRoster.matches(entries.stream().map(SwissEntry::getEntrantId).toList(), eligible);
        boolean canPairNext = rosterValid && !entries.isEmpty() && currentRound > 0 && allMatchesDone && !stageDone;
        PrelimStageStatus effectiveStatus = matches.isEmpty()
                ? PrelimStageStatus.SETUP
                : (stageDone ? PrelimStageStatus.COMPLETED : PrelimStageStatus.LIVE);

        boolean bracketExists = matchMapper.countKnockoutByTournament(tournamentId) > 0;
        boolean canReset = !bracketExists && !tournament.isSeedingStale()
                && matchMapper.countPlayedBySection(tournamentId, BracketSection.SWISS.name()) == 0;
        return new SwissBoardView(
                tournamentId, effectiveStatus, cfg.getMode(), cfg.getTotalRounds(),
                cfg.getWinsToAdvance(), cfg.getLossesToEliminate(), cfg.getBestOf(),
                cfg.getAdvanceWbCount(), cfg.getAdvanceLbCount(), cfg.getPool1UntilRound(),
                currentRound, matches.size(), completed, canPairNext, stageDone && rosterValid && !QualificationTie.crossesBoundary(computed), eligible.size(), bracketExists, canReset, anyTies,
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
        requireValidRoster(tournamentService.requireEntity(tournamentId), entries);
        long completed = matches.stream().filter(m -> m.getStatus().terminal()).count();
        boolean allDone = completed == matches.size();
        List<SwissStandingsCalculator.SwissStandingRow> computed = SwissStandingsCalculator.compute(cfg, entries, matches);
        int maxRound = matches.stream().mapToInt(BracketMatch::getRoundNumber).max().orElse(0);
        if (!SwissRoundCalculator.isStageCompleted(cfg, Math.max(cfg.getCurrentRound(), maxRound), allDone, computed)) {
            throw ApiException.conflict("SWISS_NOT_COMPLETED", "瑞士轮尚未结束，无法生成淘汰赛对阵");
        }
        if (QualificationTie.crossesBoundary(computed)) {
            throw ApiException.conflict("UNRESOLVED_QUALIFICATION_TIE", "晋级分区之间存在未决同分，请先设置破平顺位");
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

    @Transactional(propagation = Propagation.SUPPORTS)
    public SwissBoardView start(long tournamentId) {
        generateRound(tournamentId, RoundAction.START, Access.STAFF);
        return transactions.execute(status -> board(tournamentId));
    }

    @Transactional(propagation = Propagation.SUPPORTS)
    public SwissBoardView pairNextRound(long tournamentId) {
        generateRound(tournamentId, RoundAction.NEXT, Access.STAFF);
        return transactions.execute(status -> board(tournamentId));
    }

    /** Internal demo seeding uses the same field limits and pairing rules. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void startUnchecked(Tournament tournament) {
        generateRound(tournament.getId(), RoundAction.START, Access.DEMO);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void pairNextRoundUnchecked(Tournament tournament) {
        generateRound(tournament.getId(), RoundAction.NEXT, Access.DEMO);
    }

    private enum RoundAction { START, NEXT }
    private enum Access { STAFF, DEMO }

    private record RoundSnapshot(TournamentStatus phase, SwissStageConfig config, List<SwissEntry> entries,
                                 List<BracketMatch> history, int roundNumber) {}

    private void generateRound(long tournamentId, RoundAction action, Access access) {
        RoundSnapshot input = transactions.execute(status ->
                snapshot(tournamentService.requireEntity(tournamentId), action, access));
        List<SwissPlanner.PlannedSwissMatch> planned = roundCalculator.calculate(
                input.config(), input.roundNumber(), input.entries(), input.history());

        transactions.executeWithoutResult(status -> {
            // Take the parent lock before the first ordinary read, including permission checks.
            Tournament locked = tournamentService.lockTournament(tournamentId);
            RoundSnapshot current = snapshot(locked, action, access);
            if (!input.equals(current)) {
                throw ApiException.conflict("SWISS_PAIRING_CHANGED", "配对期间赛程、成绩或顺位已变化，请刷新后重试");
            }
            if (current.config().getId() == null) configMapper.insert(current.config());
            if (action == RoundAction.START) {
                entryMapper.deleteByTournament(tournamentId);
                current.entries().forEach(entryMapper::insert);
            }
            persistRound(tournamentId, current.config(), current.roundNumber(), planned);
        });
    }

    private RoundSnapshot snapshot(Tournament tournament, RoundAction action, Access access) {
        long id = tournament.getId();
        if (access == Access.STAFF) auth.requirePermission(id, TournamentAuthService.PERM_BRACKET);
        auth.requireNotArchived(tournament);
        tournamentService.requireCurrentSeeding(tournament);
        ensurePrelimEnabled(tournament);
        if (tournament.getStatus() != TournamentStatus.QUALIFIERS && tournament.getStatus() != TournamentStatus.BRACKET) {
            throw ApiException.conflict("INVALID_TOURNAMENT_STATUS", "请在资格赛或淘汰赛阶段进行瑞士轮配对");
        }
        SwissStageConfig config = configMapper.findByTournamentId(id).orElseGet(() -> defaultConfig(id));
        List<BracketMatch> history = matchMapper.findBySection(id, BracketSection.SWISS.name());
        if (action == RoundAction.START) {
            if (!history.isEmpty()) throw ApiException.conflict("SWISS_ALREADY_STARTED", "瑞士轮已启动");
            List<Entrant> eligible = roster.eligibleEntrants(tournament);
            requireFieldSize(eligible.size());
            List<SwissEntry> entries = new ArrayList<>();
            for (Entrant entrant : eligible) {
                SwissEntry entry = new SwissEntry();
                entry.setTournamentId(id);
                entry.setEntrantId(entrant.getId());
                entry.setInitialSeed(entries.size() + 1);
                entries.add(entry);
            }
            return new RoundSnapshot(tournament.getStatus(), config, entries, history, 1);
        }
        if (history.isEmpty()) {
            throw ApiException.conflict("SWISS_NOT_STARTED", "请先启动瑞士轮第 1 轮");
        }
        long unfinished = history.stream().filter(m -> !m.getStatus().terminal()).count();
        if (unfinished > 0) {
            throw ApiException.conflict("SWISS_ROUND_IN_PROGRESS", "当前轮次仍有 " + unfinished + " 场比赛未结束，不能生成下一轮");
        }
        List<SwissEntry> entries = entryMapper.findByTournament(id);
        requireFieldSize(entries.size());
        requireValidRoster(tournament, entries);
        int lastRound = history.stream().mapToInt(BracketMatch::getRoundNumber).max().orElseThrow();
        int nextRound = Math.max(config.getCurrentRound(), lastRound) + 1;
        return new RoundSnapshot(tournament.getStatus(), config, entries, history, nextRound);
    }

    private static void requireFieldSize(int size) {
        if (size < 4) {
            throw ApiException.conflict("NOT_ENOUGH_ENTRANTS", "瑞士轮至少需要 4 名/支已通过的参赛者");
        }
        if (size > SwissPlanner.MAX_ENTRANTS) {
            throw ApiException.conflict("TOO_MANY_ENTRANTS", "瑞士轮最多支持 " + SwissPlanner.MAX_ENTRANTS + " 个参赛席位");
        }
    }

    @Transactional
    public SwissBoardView updateTiebreak(long tournamentId, List<TiebreakItem> items) {
        requireWritableTournament(tournamentId);
        if (matchMapper.countKnockoutByTournament(tournamentId) > 0) {
            throw ApiException.conflict("BRACKET_EXISTS", "已生成淘汰赛对阵，不能修改破平顺位");
        }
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

    private void persistRound(long tournamentId, SwissStageConfig cfg, int roundNumber,
                              List<SwissPlanner.PlannedSwissMatch> planned) {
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
                match.setNotes(pm.rematch() ? "在轮空限制下无法为全轮安排新对手，本场允许重赛" : "");
            }
            matchMapper.insert(match);
        }
        cfg.setCurrentRound(roundNumber);
        cfg.setStatus(PrelimStageStatus.LIVE);
        configMapper.update(cfg);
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
        Tournament tournament = tournamentService.lockTournament(tournamentId);
        tournamentService.requireCurrentSeeding(tournament);
        auth.requirePermission(tournamentId, TournamentAuthService.PERM_BRACKET);
        auth.requireNotArchived(tournament);
        ensurePrelimEnabled(tournament);
        return tournament;
    }

    private static void ensurePrelimEnabled(Tournament tournament) {
        if (tournament.getFormat() == TournamentFormat.BATTLE_ROYALE
                || tournament.getFormat() == TournamentFormat.ICPC) {
            throw ApiException.conflict("FORMAT_MISMATCH",
                    tournament.getFormat() == TournamentFormat.ICPC
                            ? "ICPC 赛制不使用瑞士轮模块"
                            : "吃鸡缩圈赛不使用瑞士轮模块");
        }
        if (tournament.getPrelimFormat() != PrelimFormat.SWISS) {
            throw ApiException.conflict("SWISS_NOT_ENABLED", "本赛事未启用瑞士轮阶段");
        }
    }

    private void requireValidRoster(Tournament tournament, List<SwissEntry> entries) {
        roster.requireUnchanged(tournament, entries.stream().map(SwissEntry::getEntrantId).toList());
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
