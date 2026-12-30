package com.tourneymanager.prelim;

import com.tourneymanager.auth.TournamentAuthService;
import com.tourneymanager.bracket.BracketMatch;
import com.tourneymanager.bracket.BracketMatchMapper;
import com.tourneymanager.bracket.BracketSection;
import com.tourneymanager.bracket.MatchGame;
import com.tourneymanager.bracket.MatchGameMapper;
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
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class GroupStageService {
    private static final Set<Integer> VALID_BEST_OF = Set.of(1, 3, 5, 7, 9, 11, 13, 15);

    private final GroupStageConfigMapper configMapper;
    private final GroupEntryMapper entryMapper;
    private final BracketMatchMapper matchMapper;
    private final MatchGameMapper gameMapper;
    private final StageMapper stageMapper;
    private final MappoolMapper mappoolMapper;
    private final EntrantMapper entrantMapper;
    private final PrelimRoster roster;
    private final TournamentService tournamentService;
    private final TournamentAuthService auth;

    // ---------------------------------------------------------------- records

    public record ConfigCommand(Integer groupCount, Integer bestOf, Integer winPoints, Integer closeWinPoints,
                                Integer closeLossPoints, Integer lossPoints, Integer advanceWbPerGroup,
                                Integer advanceLbPerGroup, DualMappoolMode dualMappoolMode) {
    }

    public record ManualAssignmentItem(String groupCode, int slotNumber, long entrantId) {
    }

    public record AssignCommand(GroupAssignMode mode, List<ManualAssignmentItem> assignments) {
    }

    public record TiebreakItem(long entrantId, Integer tiebreakOrder) {
    }

    public record EntrantBrief(long entrantId, String displayName, Integer seed, String kind, Long osuUserId, Long teamId) {
    }

    public record StandingItem(long entrantId, String displayName, Integer seed, String groupCode, int slotNumber,
                               int rank, int matchesPlayed, int wins, int losses, int closeWins, int closeLosses,
                               int points, int mapsWon, int mapsLost, int mapDiff, QualificationZone zone,
                               Integer tiebreakOrder, Long tieGroup, boolean tied, String tiebreakReason) {
    }

    public record GroupMatchItem(long id, long stageId, String stageName, StageType stageType, String groupCode,
                                 int roundNumber, int matchNumber, int bestOf, EntrantBrief entrant1,
                                 EntrantBrief entrant2, Integer entrant1Score, Integer entrant2Score,
                                 Long winnerEntrantId, MatchStatus status, LocalDateTime scheduledAt, String mpLink) {
    }

    public record GroupPoolView(String groupCode, List<StandingItem> standings, List<GroupMatchItem> matches,
                                boolean hasUnresolvedTies) {
    }

    public record GroupBoardView(long tournamentId, PrelimStageStatus status, int groupCount, int bestOf,
                                 int winPoints, int closeWinPoints, int closeLossPoints, int lossPoints,
                                 int advanceWbPerGroup, int advanceLbPerGroup, DualMappoolMode dualMappoolMode,
                                 int totalMatches, int completedMatches, boolean readyForBracket,
                                 boolean bracketExists, boolean canReset, boolean hasUnresolvedTies, List<GroupPoolView> groups,
                                 List<EntrantBrief> unassignedEntrants) {
    }

    public record QualifierResult(List<Long> wbEntrants, List<Long> lbEntrants) {
    }

    // -------------------------------------------------------------- read side

    public GroupBoardView board(long tournamentId) {
        Tournament tournament = tournamentService.requireVisible(tournamentId);
        ensurePrelimEnabled(tournament);
        GroupStageConfig config = configMapper.findByTournamentId(tournamentId)
                .orElseGet(() -> defaultConfig(tournamentId));
        List<GroupEntry> entries = entryMapper.findByTournament(tournamentId);
        List<BracketMatch> matches = matchMapper.findBySection(tournamentId, BracketSection.GROUP.name());
        List<MatchGame> activeGames = gameMapper.findActiveGroupGames(tournamentId);

        Map<Long, Entrant> entrantById = entrantIndex(tournamentId);
        Map<Long, Stage> stageById = new HashMap<>();
        stageMapper.findByTournament(tournamentId).forEach(s -> stageById.put(s.getId(), s));

        Map<String, List<GroupStandingsCalculator.GroupStandingRow>> computed =
                GroupStandingsCalculator.compute(config, entries, matches, activeGames);

        Map<String, List<GroupMatchItem>> matchesByGroup = new TreeMap<>();
        int completed = 0;
        for (BracketMatch m : matches) {
            if (m.getStatus().terminal()) {
                completed++;
            }
            Stage stage = stageById.get(m.getStageId());
            String code = m.getGroupCode() == null ? "A" : m.getGroupCode();
            matchesByGroup.computeIfAbsent(code, k -> new ArrayList<>()).add(new GroupMatchItem(
                    m.getId(), m.getStageId(), stage == null ? "" : stage.getName(),
                    stage == null ? StageType.GROUP_1 : stage.getType(), code, m.getRoundNumber(),
                    m.getMatchNumber(), m.getBestOf(), brief(entrantById, m.getEntrant1Id()),
                    brief(entrantById, m.getEntrant2Id()), m.getEntrant1Score(), m.getEntrant2Score(),
                    m.getWinnerEntrantId(), m.getStatus(), m.getScheduledAt(), m.getMpLink()
            ));
        }

        Set<String> groupCodes = new TreeSet<>();
        groupCodes.addAll(computed.keySet());
        groupCodes.addAll(matchesByGroup.keySet());

        boolean anyTies = false;
        List<GroupPoolView> groups = new ArrayList<>();
        for (String code : groupCodes) {
            List<StandingItem> items = new ArrayList<>();
            boolean groupTied = false;
            for (GroupStandingsCalculator.GroupStandingRow r : computed.getOrDefault(code, List.of())) {
                Entrant e = entrantById.get(r.entrantId());
                if (r.tied()) {
                    groupTied = true;
                    anyTies = true;
                }
                items.add(new StandingItem(
                        r.entrantId(), e == null ? "#" + r.entrantId() : e.getDisplayName(),
                        e == null ? null : e.getSeedValue(), r.groupCode(), r.slotNumber(), r.rank(),
                        r.matchesPlayed(), r.wins(), r.losses(), r.closeWins(), r.closeLosses(),
                        r.points(), r.mapsWon(), r.mapsLost(), r.mapDiff(), r.zone(),
                        r.tiebreakOrder(), r.tieGroup(), r.tied(), r.tiebreakReason()
                ));
            }
            groups.add(new GroupPoolView(code, items, matchesByGroup.getOrDefault(code, List.of()), groupTied));
        }

        Set<Long> assignedIds = new HashSet<>();
        entries.forEach(e -> assignedIds.add(e.getEntrantId()));
        List<Entrant> eligible = roster.eligibleEntrants(tournament);
        List<EntrantBrief> unassigned = eligible.stream()
                .filter(e -> !assignedIds.contains(e.getId()))
                .map(GroupStageService::toBrief)
                .toList();

        PrelimStageStatus effectiveStatus = resolveStatus(matches.size(), completed);
        boolean ready = !matches.isEmpty() && completed == matches.size()
                && computed.values().stream().noneMatch(QualificationTie::crossesBoundary)
                && unassigned.isEmpty() && eligible.size() == entries.size()
                && validGroupSizes(config.getGroupCount(), entries.stream().map(GroupEntry::getGroupCode).toList());
        boolean bracketExists = matchMapper.countKnockoutByTournament(tournamentId) > 0;
        boolean canReset = !bracketExists && !tournament.isSeedingStale()
                && matchMapper.countPlayedBySection(tournamentId, BracketSection.GROUP.name()) == 0;
        return new GroupBoardView(
                tournamentId, effectiveStatus, config.getGroupCount(), config.getBestOf(),
                config.getWinPoints(), config.getCloseWinPoints(), config.getCloseLossPoints(), config.getLossPoints(),
                config.getAdvanceWbPerGroup(), config.getAdvanceLbPerGroup(), config.getDualMappoolMode(),
                matches.size(), completed, ready, bracketExists, canReset, anyTies, groups, unassigned
        );
    }

    public QualifierResult extractQualifiers(long tournamentId) {
        Tournament tournament = tournamentService.requireEntity(tournamentId);
        GroupStageConfig config = configMapper.findByTournamentId(tournamentId)
                .orElseThrow(() -> ApiException.conflict("GROUPS_NOT_READY", "小组赛尚未配置或生成赛程"));
        List<BracketMatch> matches = matchMapper.findBySection(tournamentId, BracketSection.GROUP.name());
        if (matches.isEmpty()) {
            throw ApiException.conflict("GROUPS_NOT_READY", "小组赛尚未生成对阵");
        }
        long unfinished = matches.stream().filter(m -> !m.getStatus().terminal()).count();
        if (unfinished > 0) {
            throw ApiException.conflict("GROUPS_NOT_COMPLETED", "仍有 " + unfinished + " 场小组赛未完成，无法生成淘汰赛对阵");
        }
        List<GroupEntry> entries = entryMapper.findByTournament(tournamentId);
        requireValidGroups(tournament, config, entries);
        List<MatchGame> activeGames = gameMapper.findActiveGroupGames(tournamentId);
        Map<Long, Entrant> entrantById = entrantIndex(tournamentId);
        Map<String, List<GroupStandingsCalculator.GroupStandingRow>> standings =
                GroupStandingsCalculator.compute(config, entries, matches, activeGames);

        if (standings.values().stream().anyMatch(QualificationTie::crossesBoundary)) {
            throw ApiException.conflict("UNRESOLVED_QUALIFICATION_TIE", "晋级分区之间存在未决同分，请先设置破平顺位");
        }
        List<GroupStandingsCalculator.GroupStandingRow> wbRows = new ArrayList<>();
        List<GroupStandingsCalculator.GroupStandingRow> lbRows = new ArrayList<>();
        for (List<GroupStandingsCalculator.GroupStandingRow> rows : standings.values()) {
            for (GroupStandingsCalculator.GroupStandingRow r : rows) {
                if (r.zone() == QualificationZone.WB) {
                    wbRows.add(r);
                } else if (r.zone() == QualificationZone.LB) {
                    lbRows.add(r);
                }
            }
        }
        Comparator<GroupStandingsCalculator.GroupStandingRow> crossGroupCmp = Comparator
                .comparingInt(GroupStandingsCalculator.GroupStandingRow::rank)
                .thenComparing((a, b) -> Integer.compare(b.points(), a.points()))
                .thenComparing((a, b) -> Integer.compare(b.mapDiff(), a.mapDiff()))
                .thenComparingInt(a -> {
                    Entrant e = entrantById.get(a.entrantId());
                    return e == null || e.getSeedValue() == null ? Integer.MAX_VALUE : e.getSeedValue();
                })
                .thenComparing(GroupStandingsCalculator.GroupStandingRow::groupCode);
        wbRows.sort(crossGroupCmp);
        lbRows.sort(crossGroupCmp);
        return new QualifierResult(
                wbRows.stream().map(GroupStandingsCalculator.GroupStandingRow::entrantId).toList(),
                lbRows.stream().map(GroupStandingsCalculator.GroupStandingRow::entrantId).toList()
        );
    }

    // ------------------------------------------------------------- write side

    @Transactional
    public GroupBoardView updateConfig(long tournamentId, ConfigCommand command) {
        Tournament tournament = requireWritableTournament(tournamentId);
        if (matchMapper.countBySection(tournamentId, BracketSection.GROUP.name()) > 0) {
            throw ApiException.conflict("GROUPS_LOCKED", "小组赛对阵已生成，请先重置后再修改配置");
        }
        GroupStageConfig cfg = getOrCreateConfig(tournamentId);
        applyConfig(cfg, command);
        configMapper.update(cfg);
        return board(tournament.getId());
    }

    @Transactional
    public GroupBoardView assign(long tournamentId, AssignCommand command) {
        Tournament tournament = requireWritableTournament(tournamentId);
        assignUnchecked(tournament, command);
        return board(tournamentId);
    }

    @Transactional
    public void assignUnchecked(Tournament tournament, AssignCommand command) {
        long tournamentId = tournament.getId();
        ensurePrelimEnabled(tournament);
        if (matchMapper.countBySection(tournamentId, BracketSection.GROUP.name()) > 0) {
            throw ApiException.conflict("GROUPS_LOCKED", "小组赛对阵已生成，请先重置后再重新分组");
        }
        GroupStageConfig cfg = getOrCreateConfig(tournamentId);
        List<Entrant> eligible = roster.eligibleEntrants(tournament);
        if (eligible.size() < cfg.getGroupCount() * 2) {
            throw ApiException.conflict("NOT_ENOUGH_ENTRANTS",
                    "当前参赛者 " + eligible.size() + " 人/队，不足以满足 " + cfg.getGroupCount() + " 组每组至少 2 人/队");
        }
        GroupAssignMode mode = command == null || command.mode() == null ? GroupAssignMode.SNAKE_SEED : command.mode();
        List<GroupStagePlanner.Assignment> planned;
        if (mode == GroupAssignMode.MANUAL) {
            if (command.assignments() == null || command.assignments().isEmpty()) {
                throw ApiException.badRequest("INVALID_ASSIGNMENT", "请提交手动分组名单");
            }
            Set<Long> eligibleIds = new HashSet<>();
            eligible.forEach(e -> eligibleIds.add(e.getId()));
            Set<Long> seenEntrants = new HashSet<>();
            Set<String> seenSlots = new HashSet<>();
            planned = new ArrayList<>();
            for (ManualAssignmentItem item : command.assignments()) {
                if (item == null) {
                    throw ApiException.badRequest("INVALID_ASSIGNMENT", "手动分组名单不能包含空项");
                }
                String code = normalizeGroupCode(item.groupCode());
                if (item.slotNumber() < 1) {
                    throw ApiException.badRequest("INVALID_SLOT", "签位编号必须 >= 1");
                }
                if (!eligibleIds.contains(item.entrantId())) {
                    throw ApiException.badRequest("INVALID_ENTRANT", "存在无效或非活跃的参赛者 ID：" + item.entrantId());
                }
                if (!seenEntrants.add(item.entrantId())) {
                    throw ApiException.badRequest("DUPLICATE_ENTRANT", "同一参赛者不能出现在多个分组中");
                }
                if (!seenSlots.add(code + "#" + item.slotNumber())) {
                    throw ApiException.badRequest("DUPLICATE_SLOT", "组内签位重复：" + code + " #" + item.slotNumber());
                }
                planned.add(new GroupStagePlanner.Assignment(code, item.slotNumber(), item.entrantId()));
            }
        } else {
            planned = GroupStagePlanner.assign(
                    eligible.stream().map(Entrant::getId).toList(),
                    cfg.getGroupCount(),
                    mode,
                    new Random()
            );
        }
        if (planned.size() != eligible.size()
                || !validGroupSizes(cfg.getGroupCount(), planned.stream().map(GroupStagePlanner.Assignment::groupCode).toList())) {
            throw ApiException.badRequest("INVALID_ASSIGNMENT", "须分配全部参赛者，组数与配置一致且每组至少 2 人/队");
        }
        entryMapper.deleteByTournament(tournamentId);
        for (GroupStagePlanner.Assignment a : planned) {
            GroupEntry row = new GroupEntry();
            row.setTournamentId(tournamentId);
            row.setGroupCode(a.groupCode());
            row.setSlotNumber(a.slotNumber());
            row.setEntrantId(a.entrantId());
            entryMapper.insert(row);
        }
    }

    @Transactional
    public GroupBoardView generateMatches(long tournamentId) {
        Tournament tournament = requireWritableTournament(tournamentId);
        if (tournament.getStatus() != TournamentStatus.QUALIFIERS && tournament.getStatus() != TournamentStatus.BRACKET) {
            throw ApiException.conflict("INVALID_TOURNAMENT_STATUS", "请在资格赛或淘汰赛阶段生成小组赛对阵");
        }
        generateMatchesUnchecked(tournament);
        return board(tournamentId);
    }

    @Transactional
    public void generateMatchesUnchecked(Tournament tournament) {
        long tournamentId = tournament.getId();
        ensurePrelimEnabled(tournament);
        if (matchMapper.countBySection(tournamentId, BracketSection.GROUP.name()) > 0) {
            throw ApiException.conflict("GROUPS_EXIST", "小组赛对阵已生成，如需重排请先重置");
        }
        GroupStageConfig cfg = getOrCreateConfig(tournamentId);
        List<GroupEntry> entries = entryMapper.findByTournament(tournamentId);
        if (entries.isEmpty()) {
            assignUnchecked(tournament, new AssignCommand(GroupAssignMode.SNAKE_SEED, null));
            entries = entryMapper.findByTournament(tournamentId);
        }
        requireValidGroups(tournament, cfg, entries);
        List<GroupStagePlanner.PlannedGroupMatch> planned = GroupStagePlanner.planRoundRobin(entries, cfg.getDualMappoolMode());
        if (planned.isEmpty()) {
            throw ApiException.conflict("NOT_ENOUGH_ENTRANTS", "没有足够的小组成员生成循环赛对阵");
        }
        Stage pool1 = ensureStage(tournamentId, StageType.GROUP_1, "Group Pool 1");
        Stage pool2 = cfg.getDualMappoolMode() == DualMappoolMode.NONE
                ? pool1
                : ensureStage(tournamentId, StageType.GROUP_2, "Group Pool 2");

        for (GroupStagePlanner.PlannedGroupMatch pm : planned) {
            BracketMatch match = new BracketMatch();
            match.setTournamentId(tournamentId);
            match.setStageId(pm.stageType() == StageType.GROUP_2 ? pool2.getId() : pool1.getId());
            match.setSection(BracketSection.GROUP);
            match.setGroupCode(pm.groupCode());
            match.setRoundNumber(pm.roundNumber());
            match.setRoundName("Group " + pm.groupCode() + " · R" + pm.roundNumber());
            match.setMatchNumber(pm.matchNumber());
            match.setBestOf(cfg.getBestOf());
            match.setEntrant1Id(pm.entrant1Id());
            match.setEntrant2Id(pm.entrant2Id());
            match.setSlot1Bye(false);
            match.setSlot2Bye(false);
            match.setStatus(MatchStatus.SCHEDULED);
            match.setNotes("");
            matchMapper.insert(match);
        }
        cfg.setStatus(PrelimStageStatus.LIVE);
        configMapper.update(cfg);
    }

    @Transactional
    public GroupBoardView updateTiebreak(long tournamentId, List<TiebreakItem> items) {
        requireWritableTournament(tournamentId);
        if (matchMapper.countKnockoutByTournament(tournamentId) > 0) {
            throw ApiException.conflict("BRACKET_EXISTS", "已生成淘汰赛对阵，不能修改破平顺位");
        }
        if (items == null || items.isEmpty()) {
            throw ApiException.badRequest("INVALID_TIEBREAK", "请提供同分抽签顺位");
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
    public GroupBoardView reset(long tournamentId) {
        requireWritableTournament(tournamentId);
        if (matchMapper.countKnockoutByTournament(tournamentId) > 0) {
            throw ApiException.conflict("BRACKET_EXISTS", "淘汰赛对阵已生成，不能重置小组赛");
        }
        if (matchMapper.countPlayedBySection(tournamentId, BracketSection.GROUP.name()) > 0) {
            throw ApiException.conflict("GROUPS_IN_PROGRESS", "已有小组赛开始或完成，不能重置");
        }
        matchMapper.deleteBySection(tournamentId, BracketSection.GROUP.name());
        GroupStageConfig cfg = getOrCreateConfig(tournamentId);
        cfg.setStatus(PrelimStageStatus.SETUP);
        configMapper.update(cfg);
        return board(tournamentId);
    }

    @Transactional
    public GroupStageConfig getOrCreateConfig(long tournamentId) {
        return configMapper.findByTournamentId(tournamentId).orElseGet(() -> {
            GroupStageConfig cfg = defaultConfig(tournamentId);
            configMapper.insert(cfg);
            return configMapper.findByTournamentId(tournamentId).orElseThrow();
        });
    }

    // --------------------------------------------------------------- helpers

    private static GroupStageConfig defaultConfig(long tournamentId) {
        GroupStageConfig cfg = new GroupStageConfig();
        cfg.setTournamentId(tournamentId);
        cfg.setStatus(PrelimStageStatus.SETUP);
        cfg.setGroupCount(2);
        cfg.setBestOf(9);
        cfg.setWinPoints(3);
        cfg.setCloseWinPoints(2);
        cfg.setCloseLossPoints(1);
        cfg.setLossPoints(0);
        cfg.setAdvanceWbPerGroup(2);
        cfg.setAdvanceLbPerGroup(2);
        cfg.setDualMappoolMode(DualMappoolMode.SLOT_PARITY);
        return cfg;
    }

    private void applyConfig(GroupStageConfig cfg, ConfigCommand cmd) {
        if (cmd == null) return;
        if (cmd.groupCount() != null) {
            if (cmd.groupCount() < 2 || cmd.groupCount() > 8) {
                throw ApiException.badRequest("INVALID_GROUP_COUNT", "小组数量需在 2–8 之间");
            }
            cfg.setGroupCount(cmd.groupCount());
        }
        if (cmd.bestOf() != null) {
            if (!VALID_BEST_OF.contains(cmd.bestOf())) {
                throw ApiException.badRequest("INVALID_BEST_OF", "BO 必须为 1–15 之间的奇数");
            }
            cfg.setBestOf(cmd.bestOf());
        }
        if (cmd.winPoints() != null) cfg.setWinPoints(validatePoints(cmd.winPoints()));
        if (cmd.closeWinPoints() != null) cfg.setCloseWinPoints(validatePoints(cmd.closeWinPoints()));
        if (cmd.closeLossPoints() != null) cfg.setCloseLossPoints(validatePoints(cmd.closeLossPoints()));
        if (cmd.lossPoints() != null) cfg.setLossPoints(validatePoints(cmd.lossPoints()));
        if (cmd.advanceWbPerGroup() != null) {
            if (cmd.advanceWbPerGroup() < 1 || cmd.advanceWbPerGroup() > 16) {
                throw ApiException.badRequest("INVALID_ADVANCE", "每组晋级胜者组人数需在 1–16 之间");
            }
            cfg.setAdvanceWbPerGroup(cmd.advanceWbPerGroup());
        }
        if (cmd.advanceLbPerGroup() != null) {
            if (cmd.advanceLbPerGroup() < 0 || cmd.advanceLbPerGroup() > 16) {
                throw ApiException.badRequest("INVALID_ADVANCE", "每组晋级败者组人数需在 0–16 之间");
            }
            cfg.setAdvanceLbPerGroup(cmd.advanceLbPerGroup());
        }
        if (cmd.dualMappoolMode() != null) {
            cfg.setDualMappoolMode(cmd.dualMappoolMode());
        }
    }

    private static int validatePoints(int v) {
        if (v < 0 || v > 100) {
            throw ApiException.badRequest("INVALID_POINTS", "积分需在 0–100 之间");
        }
        return v;
    }

    private static String normalizeGroupCode(String raw) {
        String code = raw == null ? "" : raw.trim().toUpperCase(Locale.ROOT);
        if (code.isEmpty() || code.length() > 16 || !code.matches("[A-Z0-9]+")) {
            throw ApiException.badRequest("INVALID_GROUP_CODE", "小组编号仅支持字母或数字（1–16 位）");
        }
        return code;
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
                            ? "ICPC 赛制不使用小组赛模块"
                            : "吃鸡缩圈赛不使用小组赛模块");
        }
        if (tournament.getPrelimFormat() != PrelimFormat.GROUP_STAGE) {
            throw ApiException.conflict("GROUPS_NOT_ENABLED", "本赛事未启用小组赛阶段");
        }
    }

    private static boolean validGroupSizes(int expectedGroups, List<String> codes) {
        Map<String, Integer> sizes = new HashMap<>();
        codes.forEach(code -> sizes.merge(code, 1, Integer::sum));
        return sizes.size() == expectedGroups && sizes.values().stream().allMatch(size -> size >= 2);
    }

    private void requireValidGroups(Tournament tournament, GroupStageConfig config, List<GroupEntry> entries) {
        if (!validGroupSizes(config.getGroupCount(), entries.stream().map(GroupEntry::getGroupCode).toList())) {
            throw ApiException.conflict("INVALID_ASSIGNMENT", "组数与配置不一致或有分组不足 2 人/队，请重新分组");
        }
        roster.requireUnchanged(tournament, entries.stream().map(GroupEntry::getEntrantId).toList());
    }


    private Map<Long, Entrant> entrantIndex(long tournamentId) {
        Map<Long, Entrant> map = new LinkedHashMap<>();
        entrantMapper.findByTournament(tournamentId).forEach(e -> map.put(e.getId(), e));
        return map;
    }

    private static PrelimStageStatus resolveStatus(int total, int completed) {
        if (total == 0) return PrelimStageStatus.SETUP;
        return completed == total ? PrelimStageStatus.COMPLETED : PrelimStageStatus.LIVE;
    }

    private static EntrantBrief brief(Map<Long, Entrant> map, Long id) {
        if (id == null) return null;
        Entrant e = map.get(id);
        return e == null ? null : toBrief(e);
    }

    private static EntrantBrief toBrief(Entrant e) {
        return new EntrantBrief(e.getId(), e.getDisplayName(), e.getSeedValue(), e.getKind(), e.getOsuUserId(), e.getTeamId());
    }
}
