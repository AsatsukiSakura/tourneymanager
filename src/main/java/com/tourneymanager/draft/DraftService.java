package com.tourneymanager.draft;

import com.tourneymanager.auth.AuthUser;
import com.tourneymanager.auth.TournamentAuthService;
import com.tourneymanager.bracket.BracketMatchMapper;
import com.tourneymanager.coach.CoachRegistration;
import com.tourneymanager.coach.CoachRegistrationMapper;
import com.tourneymanager.common.ApiException;
import com.tourneymanager.registration.BwsCalculator;
import com.tourneymanager.registration.Entrant;
import com.tourneymanager.registration.EntrantMapper;
import com.tourneymanager.registration.Registration;
import com.tourneymanager.registration.RegistrationMapper;
import com.tourneymanager.registration.RegistrationStatus;
import com.tourneymanager.team.Team;
import com.tourneymanager.team.TeamMapper;
import com.tourneymanager.team.TeamMember;
import com.tourneymanager.team.TeamMemberMapper;
import com.tourneymanager.team.TeamMemberRole;
import com.tourneymanager.team.TeamMemberStatus;
import com.tourneymanager.team.TeamStatus;
import com.tourneymanager.tournament.DraftMode;
import com.tourneymanager.tournament.DraftTiming;
import com.tourneymanager.tournament.Tournament;
import com.tourneymanager.tournament.TournamentFormat;
import com.tourneymanager.tournament.TournamentService;
import com.tourneymanager.tournament.TournamentStatus;
import com.tourneymanager.user.User;
import com.tourneymanager.user.UserMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class DraftService {
    private final DraftSessionMapper sessionMapper;
    private final DraftCaptainMapper captainMapper;
    private final DraftPickMapper pickMapper;
    private final TournamentService tournamentService;
    private final TournamentAuthService auth;
    private final RegistrationMapper registrationMapper;
    private final CoachRegistrationMapper coachRegistrationMapper;
    private final EntrantMapper entrantMapper;
    private final TeamMapper teamMapper;
    private final TeamMemberMapper memberMapper;
    private final BracketMatchMapper bracketMatchMapper;
    private final UserMapper userMapper;

    // ---------------------------------------------------------------- records

    public record AddCaptainCommand(Long registrationId, Long coachRegistrationId,
                                    String teamName, String teamTag, String teamDescription) {
    }

    public record UpdateCaptainTeamCommand(String teamName, String teamTag, String teamDescription) {
    }

    public record ReorderCommand(List<Long> captainIds, DraftOrderSort sortBy) {
    }

    public record MemberView(long osuUserId, String username, Integer rank, BigDecimal bwsScore,
                             Integer qualifierSeed, String role, Integer pickNumber, boolean staffOverride) {
    }

    public record CoachCandidateView(long coachRegistrationId, long osuUserId, String username, Integer rank,
                                     String coachNote, String status) {
    }

    public record CaptainView(long id, int draftOrder, long teamId, String teamName, String teamTag,
                              String teamDescription, String teamStatus,
                              Long registrationId, Long coachRegistrationId, boolean coachRole,
                              long osuUserId, String username, Integer rank, BigDecimal bwsScore,
                              Integer qualifierSeed, boolean captainVolunteer,
                              Long playingCaptainOsuUserId, String playingCaptainUsername,
                              Long entrantId, Integer teamSeed,
                              List<MemberView> members) {
    }

    public record PlayerView(long registrationId, long osuUserId, String username, int rank, int badgeCount,
                             BigDecimal bwsScore, boolean captainVolunteer, Integer qualifierSeed,
                             String playerNote, String status) {
    }

    public record PickView(long id, int pickNumber, int roundNumber, int pickInRound, boolean reversedRound,
                           long teamId, String teamName, String teamTag, long captainOsuUserId,
                           String captainUsername, long registrationId, long pickedOsuUserId,
                           String pickedUsername, Integer pickedRank, BigDecimal pickedBwsScore,
                           Integer pickedQualifierSeed, String pickedByUsername, boolean staffOverride,
                           LocalDateTime createdAt) {
    }

    public record ScheduleSlotView(int pickNumber, int roundNumber, int pickInRound, boolean reversedRound,
                                   int draftOrder, long captainId, long teamId, String teamName, String teamTag,
                                   String state, Long pickedRegistrationId, String pickedUsername) {
    }

    public record CurrentTurnView(int pickNumber, int roundNumber, int pickInRound, boolean reversedRound,
                                  long captainId, int draftOrder, long teamId, String teamName, String teamTag,
                                  long captainOsuUserId, String captainUsername) {
    }

    public record BoardView(long tournamentId, Long sessionId, DraftTiming draftTiming, DraftMode draftMode, DraftStatus status,
                            int teamMinSize, int teamMaxSize, int rosterSize,
                            int currentPickNumber, int totalPicks, int picksMade, int availablePoolCount,
                            boolean stageReady, String stageReason,
                            boolean canManage, boolean isCaptain, Long myCaptainId, boolean canPickNow,
                            CurrentTurnView currentTurn,
                            List<CaptainView> captains,
                            List<PlayerView> availablePlayers,
                            List<PlayerView> approvedPlayers,
                            List<CoachCandidateView> availableCoaches,
                            List<PickView> picks,
                            List<ScheduleSlotView> schedule,
                            LocalDateTime startedAt, LocalDateTime completedAt, LocalDateTime finalizedAt) {
    }

    // ------------------------------------------------------------- read side

    public BoardView board(long tournamentId) {
        Tournament tournament = tournamentService.requireVisible(tournamentId);
        requireDraftFormat(tournament);
        AuthUser viewer = auth.currentUser().orElse(null);
        return buildBoard(tournament, viewer);
    }

    // ------------------------------------------------------------ write side

    @Transactional
    public BoardView updateConfig(long tournamentId, int rosterSize) {
        Tournament tournament = requireManageReady(tournamentId);
        DraftSession session = ensureSession(tournament);
        if (session.getStatus() != DraftStatus.SETUP) {
            throw ApiException.conflict("DRAFT_NOT_IN_SETUP", "只有在选秀筹备（SETUP）阶段才能修改每队目标人数");
        }
        int min = minTeamSize(tournament);
        int max = maxTeamSize(tournament);
        if (rosterSize < min || rosterSize > max) {
            throw ApiException.badRequest("INVALID_ROSTER_SIZE",
                    "每队选秀目标人数需满足 " + min + "–" + max + " 人");
        }
        session.setRosterSize(rosterSize);
        sessionMapper.update(session);
        return buildBoard(tournament, auth.currentUser().orElse(null));
    }

    @Transactional
    public BoardView addCaptain(long tournamentId, AddCaptainCommand command) {
        Tournament tournament = requireManageReady(tournamentId);
        AuthUser current = auth.requireAuthUser();
        addCaptainInternal(tournament, command, current.id());
        return buildBoard(tournament, current);
    }

    @Transactional
    public DraftCaptain addCaptainUnchecked(Tournament tournament, AddCaptainCommand command, long operatorUserId) {
        return addCaptainInternal(tournament, command, operatorUserId);
    }

    private DraftCaptain addCaptainInternal(Tournament tournament, AddCaptainCommand command, long operatorUserId) {
        long tournamentId = tournament.getId();
        DraftMode mode = draftModeOf(tournament);
        DraftSession session = ensureSession(tournament);
        if (session.getStatus() != DraftStatus.SETUP) {
            throw ApiException.conflict("DRAFT_NOT_IN_SETUP",
                    mode == DraftMode.COACH ? "只有在选秀筹备（SETUP）阶段才能指定教练" : "只有在选秀筹备（SETUP）阶段才能指定队长");
        }
        if (mode == DraftMode.COACH) {
            return addCoachInternal(tournament, session, command);
        }
        if (command.registrationId() == null) {
            throw ApiException.badRequest("INVALID_REGISTRATION", "请选择要指定为队长的选手");
        }
        Registration reg = registrationMapper.findById(command.registrationId())
                .filter(r -> r.getTournamentId() == tournamentId)
                .orElseThrow(() -> ApiException.notFound("报名记录不存在"));
        if (reg.getStatus() != RegistrationStatus.APPROVED) {
            throw ApiException.conflict("REGISTRATION_NOT_APPROVED", "只有已审核通过的报名选手才能被指定为队长");
        }
        if (captainMapper.findBySessionAndRegistration(session.getId(), reg.getId()).isPresent()) {
            throw ApiException.conflict("CAPTAIN_EXISTS", "该选手已经是本场选秀的队长");
        }
        if (pickMapper.findBySessionAndRegistration(session.getId(), reg.getId()).isPresent()) {
            throw ApiException.conflict("PLAYER_ALREADY_PICKED", "该选手已被选中");
        }
        String rawName = command.teamName() == null ? "" : normalize(command.teamName());
        String teamName = rawName.isEmpty() ? ("Team " + reg.getUsername()) : requireTeamName(rawName);
        String tag = normalizeTag(command.teamTag());
        String description = normalizeDescription(command.teamDescription());
        String nameKey = teamName.toLowerCase(Locale.ROOT);
        if (teamMapper.findByTournamentAndNameKey(tournamentId, nameKey).isPresent()) {
            throw ApiException.conflict("TEAM_NAME_EXISTS", "该赛事已存在同名队伍");
        }

        Team team = new Team();
        team.setTournamentId(tournamentId);
        team.setName(teamName);
        team.setNameKey(nameKey);
        team.setTag(tag);
        team.setDescription(description);
        team.setCaptainUserId(reg.getUserId());
        team.setStatus(TeamStatus.DRAFT);
        teamMapper.insert(team);

        TeamMember member = new TeamMember();
        member.setTeamId(team.getId());
        member.setUserId(reg.getUserId());
        member.setOsuUserId(reg.getOsuUserId());
        member.setUsername(reg.getUsername());
        member.setRankValue(reg.getRankValue());
        member.setBadgeCount(reg.getBadgeCount());
        member.setBwsScore(reg.getBwsScore());
        member.setMemberRole(TeamMemberRole.CAPTAIN);
        member.setStatus(TeamMemberStatus.ACTIVE);
        member.setInvitedByUserId(operatorUserId);
        memberMapper.insert(member);

        DraftCaptain captain = new DraftCaptain();
        captain.setSessionId(session.getId());
        captain.setTournamentId(tournamentId);
        captain.setTeamId(team.getId());
        captain.setRegistrationId(reg.getId());
        captain.setUserId(reg.getUserId());
        captain.setOsuUserId(reg.getOsuUserId());
        captain.setUsername(reg.getUsername());
        captain.setDraftOrder(captainMapper.maxDraftOrder(session.getId()) + 1);
        captainMapper.insert(captain);
        return captain;
    }

    private DraftCaptain addCoachInternal(Tournament tournament, DraftSession session, AddCaptainCommand command) {
        long tournamentId = tournament.getId();
        if (command.coachRegistrationId() == null) {
            throw ApiException.badRequest("INVALID_COACH_REGISTRATION", "请选择要指定的教练");
        }
        CoachRegistration coachReg = coachRegistrationMapper.findById(command.coachRegistrationId())
                .filter(r -> r.getTournamentId().equals(tournamentId))
                .orElseThrow(() -> ApiException.notFound("教练报名记录不存在"));
        if (coachReg.getStatus() != RegistrationStatus.APPROVED) {
            throw ApiException.conflict("COACH_NOT_APPROVED", "只有已通过审核的教练才能参与选秀");
        }
        if (captainMapper.findBySessionAndCoachRegistration(session.getId(), coachReg.getId()).isPresent()) {
            throw ApiException.conflict("COACH_EXISTS", "该教练已经加入本场选秀");
        }
        String rawName = command.teamName() == null ? "" : normalize(command.teamName());
        String teamName = rawName.isEmpty() ? ("Team " + coachReg.getUsername()) : requireTeamName(rawName);
        String tag = normalizeTag(command.teamTag());
        String description = normalizeDescription(command.teamDescription());
        String nameKey = teamName.toLowerCase(Locale.ROOT);
        if (teamMapper.findByTournamentAndNameKey(tournamentId, nameKey).isPresent()) {
            throw ApiException.conflict("TEAM_NAME_EXISTS", "该赛事已存在同名队伍");
        }

        // In COACH mode, coach is non-playing: captainUserId holds the coach temporarily until Pick #1.
        Team team = new Team();
        team.setTournamentId(tournamentId);
        team.setName(teamName);
        team.setNameKey(nameKey);
        team.setTag(tag);
        team.setDescription(description);
        team.setCaptainUserId(coachReg.getUserId());
        team.setCoachUserId(coachReg.getUserId());
        team.setCoachRegistrationId(coachReg.getId());
        team.setStatus(TeamStatus.DRAFT);
        teamMapper.insert(team);

        DraftCaptain captain = new DraftCaptain();
        captain.setSessionId(session.getId());
        captain.setTournamentId(tournamentId);
        captain.setTeamId(team.getId());
        captain.setRegistrationId(null);
        captain.setCoachRegistrationId(coachReg.getId());
        captain.setUserId(coachReg.getUserId());
        captain.setOsuUserId(coachReg.getOsuUserId());
        captain.setUsername(coachReg.getUsername());
        captain.setDraftOrder(captainMapper.maxDraftOrder(session.getId()) + 1);
        captainMapper.insert(captain);
        return captain;
    }

    @Transactional
    public BoardView updateCaptainTeam(long tournamentId, long captainId, UpdateCaptainTeamCommand command) {
        Tournament tournament = requireDraftTournament(tournamentId);
        AuthUser current = auth.requireAuthUser();
        auth.requireNotArchived(tournament);
        DraftSession session = sessionMapper.findByTournamentId(tournamentId)
                .orElseThrow(() -> ApiException.notFound("选秀会话尚未初始化"));
        if (session.getStatus() == DraftStatus.FINALIZED) {
            throw ApiException.conflict("DRAFT_FINALIZED", "选秀已锁定成队，无法再修改队伍信息");
        }
        DraftCaptain captain = captainMapper.findById(captainId)
                .filter(c -> c.getSessionId().equals(session.getId()))
                .orElseThrow(() -> ApiException.notFound("队长记录不存在"));
        boolean isManager = auth.hasPermission(tournamentId, current, TournamentAuthService.PERM_MANAGE);
        boolean isOwnCaptain = captain.getUserId().equals(current.id());
        if (!isManager && !isOwnCaptain) {
            throw ApiException.forbidden("FORBIDDEN", "只有该队队长或赛事管理员可以修改队伍信息");
        }
        Team team = teamMapper.findById(captain.getTeamId())
                .orElseThrow(() -> ApiException.notFound("队伍不存在"));
        String teamName = requireTeamName(command.teamName());
        String tag = normalizeTag(command.teamTag());
        String description = normalizeDescription(command.teamDescription());
        String nameKey = teamName.toLowerCase(Locale.ROOT);
        Team duplicate = teamMapper.findByTournamentAndNameKey(tournamentId, nameKey).orElse(null);
        if (duplicate != null && !duplicate.getId().equals(team.getId())) {
            throw ApiException.conflict("TEAM_NAME_EXISTS", "该赛事已存在同名队伍");
        }
        team.setName(teamName);
        team.setNameKey(nameKey);
        team.setTag(tag);
        team.setDescription(description);
        teamMapper.updateDetails(team);
        return buildBoard(tournament, current);
    }

    @Transactional
    public BoardView removeCaptain(long tournamentId, long captainId) {
        Tournament tournament = requireManageReady(tournamentId);
        DraftSession session = ensureSession(tournament);
        if (session.getStatus() != DraftStatus.SETUP) {
            throw ApiException.conflict("DRAFT_NOT_IN_SETUP", "只有在选秀筹备（SETUP）阶段才能移除队长");
        }
        DraftCaptain captain = captainMapper.findById(captainId)
                .filter(c -> c.getSessionId().equals(session.getId()))
                .orElseThrow(() -> ApiException.notFound("队长记录不存在"));
        captainMapper.deleteById(captain.getId());
        teamMapper.deleteById(captain.getTeamId());
        List<DraftCaptain> remaining = captainMapper.findBySessionId(session.getId());
        int order = 1;
        for (DraftCaptain c : remaining) {
            if (!Integer.valueOf(order).equals(c.getDraftOrder())) {
                captainMapper.updateOrder(c.getId(), order);
            }
            order++;
        }
        return buildBoard(tournament, auth.currentUser().orElse(null));
    }

    @Transactional
    public BoardView reorderCaptains(long tournamentId, ReorderCommand command) {
        Tournament tournament = requireManageReady(tournamentId);
        DraftSession session = ensureSession(tournament);
        if (session.getStatus() != DraftStatus.SETUP) {
            throw ApiException.conflict("DRAFT_NOT_IN_SETUP", "只有在选秀筹备（SETUP）阶段才能调整选秀顺位");
        }
        List<DraftCaptain> captains = captainMapper.findBySessionId(session.getId());
        if (captains.isEmpty()) {
            throw ApiException.conflict("NOT_ENOUGH_CAPTAINS", "当前没有可排序的队长");
        }
        List<DraftCaptain> ordered;
        if (command.captainIds() != null && !command.captainIds().isEmpty()) {
            Map<Long, DraftCaptain> byId = new LinkedHashMap<>();
            for (DraftCaptain c : captains) {
                byId.put(c.getId(), c);
            }
            if (command.captainIds().size() != captains.size()
                    || new HashSet<>(command.captainIds()).size() != captains.size()
                    || !byId.keySet().containsAll(command.captainIds())) {
                throw ApiException.badRequest("INVALID_ORDER", "顺位列表必须包含且仅包含当前全部队长 ID");
            }
            ordered = command.captainIds().stream().map(byId::get).toList();
        } else if (command.sortBy() != null) {
            DraftMode mode = draftModeOf(tournament);
            if (mode == DraftMode.COACH && (command.sortBy() == DraftOrderSort.BWS_ASC
                    || command.sortBy() == DraftOrderSort.BWS_DESC
                    || command.sortBy() == DraftOrderSort.QUALIFIER_SEED_ASC
                    || command.sortBy() == DraftOrderSort.QUALIFIER_SEED_DESC)) {
                throw ApiException.badRequest("INVALID_SORT", "教练选秀模式仅支持按报名顺序、随机或段位排序");
            }
            ordered = new ArrayList<>(captains);
            if (command.sortBy() == DraftOrderSort.RANDOM) {
                Collections.shuffle(ordered);
            } else if (command.sortBy() == DraftOrderSort.REGISTERED_ASC) {
                ordered.sort(Comparator.comparingLong((DraftCaptain c) ->
                        mode == DraftMode.COACH
                                ? (c.getCoachRegistrationId() == null ? Long.MAX_VALUE : c.getCoachRegistrationId())
                                : (c.getRegistrationId() == null ? Long.MAX_VALUE : c.getRegistrationId()))
                        .thenComparing(DraftCaptain::getId));
            } else if (mode == DraftMode.COACH) {
                Map<Long, CoachRegistration> coachById = coachRegistrationMap(tournamentId);
                Comparator<DraftCaptain> cmp = switch (command.sortBy()) {
                    case RANK_ASC -> Comparator.comparingInt((DraftCaptain c) ->
                                    coachRankOf(coachById.get(c.getCoachRegistrationId())))
                            .thenComparing(DraftCaptain::getId);
                    case RANK_DESC -> Comparator.comparingInt((DraftCaptain c) ->
                                    coachRankOf(coachById.get(c.getCoachRegistrationId())))
                            .reversed().thenComparing(DraftCaptain::getId);
                    default -> throw ApiException.badRequest("INVALID_SORT", "不支持的排序方式");
                };
                ordered.sort(cmp);
            } else {
                Map<Long, Registration> regById = registrationMap(tournamentId);
                Map<Long, Integer> seedByReg = qualifierSeedByRegistration(tournamentId);
                Comparator<DraftCaptain> cmp = switch (command.sortBy()) {
                    case RANK_ASC -> Comparator.comparingInt((DraftCaptain c) -> rankOf(regById.get(c.getRegistrationId())))
                            .thenComparing(DraftCaptain::getId);
                    case RANK_DESC -> Comparator.comparingInt((DraftCaptain c) -> rankOf(regById.get(c.getRegistrationId())))
                            .reversed().thenComparing(DraftCaptain::getId);
                    case BWS_ASC -> Comparator.comparing((DraftCaptain c) -> bwsOf(regById.get(c.getRegistrationId())))
                            .thenComparing(DraftCaptain::getId);
                    case BWS_DESC -> Comparator.comparing((DraftCaptain c) -> bwsOf(regById.get(c.getRegistrationId())))
                            .reversed().thenComparing(DraftCaptain::getId);
                    case QUALIFIER_SEED_ASC -> Comparator.comparingInt((DraftCaptain c) ->
                                    seedByReg.getOrDefault(c.getRegistrationId(), Integer.MAX_VALUE))
                            .thenComparing(DraftCaptain::getId);
                    case QUALIFIER_SEED_DESC -> Comparator.comparingInt((DraftCaptain c) ->
                                    seedByReg.getOrDefault(c.getRegistrationId(), -1))
                            .reversed().thenComparing(DraftCaptain::getId);
                    default -> throw ApiException.badRequest("INVALID_SORT", "不支持的排序方式");
                };
                ordered.sort(cmp);
            }
        } else {
            throw ApiException.badRequest("INVALID_ORDER", "请提供 captainIds 或 sortBy");
        }
        int order = 1;
        for (DraftCaptain c : ordered) {
            captainMapper.updateOrder(c.getId(), order++);
        }
        return buildBoard(tournament, auth.currentUser().orElse(null));
    }

    @Transactional
    public BoardView start(long tournamentId) {
        Tournament tournament = requireManageReady(tournamentId);
        startInternal(tournament);
        return buildBoard(tournament, auth.currentUser().orElse(null));
    }

    @Transactional
    public void startUnchecked(Tournament tournament) {
        startInternal(tournament);
    }

    private void startInternal(Tournament tournament) {
        long tournamentId = tournament.getId();
        DraftSession session = ensureSession(tournament);
        if (session.getStatus() != DraftStatus.SETUP) {
            throw ApiException.conflict("DRAFT_NOT_IN_SETUP", "当前选秀状态不能开始：" + session.getStatus());
        }
        List<DraftCaptain> captains = captainMapper.findBySessionId(session.getId());
        if (captains.size() < 2) {
            throw ApiException.conflict("NOT_ENOUGH_CAPTAINS", "至少需要指定 2 位队长才能开始选秀");
        }
        for (int i = 0; i < captains.size(); i++) {
            if (captains.get(i).getDraftOrder() != i + 1) {
                throw ApiException.conflict("INVALID_DRAFT_ORDER", "队长顺位必须连续且不重复，请重新排序");
            }
        }
        int min = minTeamSize(tournament);
        int max = maxTeamSize(tournament);
        if (session.getRosterSize() < min || session.getRosterSize() > max) {
            throw ApiException.badRequest("INVALID_ROSTER_SIZE",
                    "每队选秀目标人数需满足 " + min + "–" + max + " 人");
        }
        DraftMode mode = draftModeOf(tournament);
        int needed = SnakeDraftPlan.totalPicks(captains.size(), session.getRosterSize(), mode);
        Set<Long> captainRegIds = new HashSet<>();
        if (mode == DraftMode.CAPTAIN) {
            captains.forEach(c -> {
                if (c.getRegistrationId() != null) {
                    captainRegIds.add(c.getRegistrationId());
                }
            });
        }
        long poolCount = registrationMapper.findApproved(tournamentId).stream()
                .filter(r -> !captainRegIds.contains(r.getId()))
                .count();
        if (poolCount < needed) {
            throw ApiException.conflict("NOT_ENOUGH_PLAYERS",
                    "可用候选池人数不足：当前 " + poolCount + " 人，需要至少 " + needed + " 人");
        }
        session.setStatus(DraftStatus.LIVE);
        session.setCurrentPickNumber(1);
        session.setStartedAt(LocalDateTime.now());
        session.setCompletedAt(null);
        sessionMapper.update(session);
    }

    @Transactional
    public BoardView makePick(long tournamentId, long registrationId, long sessionId, int pickNumber, long captainId) {
        Tournament tournament = requireDraftTournament(tournamentId);
        AuthUser current = auth.requireAuthUser();
        auth.requireNotArchived(tournament);
        requireStageReady(tournament);
        boolean isManager = auth.hasPermission(tournamentId, current, TournamentAuthService.PERM_MANAGE);
        makePickInternal(tournament, registrationId, current.id(), isManager, sessionId, pickNumber, captainId);
        return buildBoard(tournament, current);
    }

    @Transactional
    public void makePickUnchecked(Tournament tournament, long registrationId, long actorUserId, boolean staffOverride) {
        DraftSession session = requireLiveSession(tournament.getId());
        List<DraftCaptain> captains = captainMapper.findBySessionId(session.getId());
        DraftMode mode = draftModeOf(tournament);
        int totalPicks = SnakeDraftPlan.totalPicks(captains.size(), session.getRosterSize(), mode);
        SnakeDraftPlan.PickSlot slot = SnakeDraftPlan.slotAt(captains.size(), session.getRosterSize(), mode,
                session.getCurrentPickNumber());
        DraftCaptain onClock = findCaptainByOrder(captains, slot.draftOrder());
        recordPick(tournament, session, captains, totalPicks, slot, onClock, registrationId, actorUserId, staffOverride);
    }

    private void makePickInternal(Tournament tournament, long registrationId, long actorUserId, boolean isManager,
                                  long sessionId, int pickNumber, long captainId) {
        long tournamentId = tournament.getId();
        DraftSession session = requireLiveSession(tournamentId);
        List<DraftCaptain> captains = captainMapper.findBySessionId(session.getId());
        if (captains.size() < 2) {
            throw ApiException.conflict("NOT_ENOUGH_CAPTAINS", "队长数量不足 2 位");
        }
        DraftMode mode = draftModeOf(tournament);
        int totalPicks = SnakeDraftPlan.totalPicks(captains.size(), session.getRosterSize(), mode);
        if (session.getCurrentPickNumber() > totalPicks) {
            throw ApiException.conflict("DRAFT_COMPLETE", "所有选秀顺位已完成");
        }
        SnakeDraftPlan.PickSlot slot = SnakeDraftPlan.slotAt(captains.size(), session.getRosterSize(), mode,
                session.getCurrentPickNumber());
        DraftCaptain onClock = findCaptainByOrder(captains, slot.draftOrder());
        if (session.getId() != sessionId || slot.pickNumber() != pickNumber || onClock.getId() != captainId) {
            throw ApiException.conflict("DRAFT_CHANGED", "选秀顺位已变化，请刷新并重新确认");
        }
        boolean isOwnTurn = onClock.getUserId().equals(actorUserId);
        if (!isOwnTurn && !isManager) {
            throw ApiException.forbidden("NOT_YOUR_TURN",
                    "当前未轮到你选人，轮到：" + onClock.getUsername());
        }
        boolean staffOverride = !isOwnTurn;
        recordPick(tournament, session, captains, totalPicks, slot, onClock, registrationId, actorUserId, staffOverride);
    }

    private void recordPick(Tournament tournament, DraftSession session, List<DraftCaptain> captains,
                            int totalPicks, SnakeDraftPlan.PickSlot slot, DraftCaptain onClock,
                            long registrationId, long actorUserId, boolean staffOverride) {
        long tournamentId = tournament.getId();
        Registration reg = registrationMapper.findById(registrationId)
                .filter(r -> r.getTournamentId() == tournamentId)
                .orElseThrow(() -> ApiException.notFound("报名记录不存在"));
        if (reg.getStatus() != RegistrationStatus.APPROVED) {
            throw ApiException.conflict("REGISTRATION_NOT_APPROVED", "只能选择已审核通过的选手");
        }
        if (captainMapper.findBySessionAndRegistration(session.getId(), reg.getId()).isPresent()) {
            throw ApiException.conflict("PLAYER_IS_CAPTAIN", "队长不能被选为队员");
        }
        if (pickMapper.findBySessionAndRegistration(session.getId(), reg.getId()).isPresent()) {
            throw ApiException.conflict("PLAYER_ALREADY_PICKED", "该选手已被其他队伍选中");
        }

        DraftPick pick = new DraftPick();
        pick.setSessionId(session.getId());
        pick.setTournamentId(tournamentId);
        pick.setPickNumber(slot.pickNumber());
        pick.setRoundNumber(slot.roundNumber());
        pick.setPickInRound(slot.pickInRound());
        pick.setTeamId(onClock.getTeamId());
        pick.setCaptainUserId(onClock.getUserId());
        pick.setRegistrationId(reg.getId());
        pick.setPickedUserId(reg.getUserId());
        pick.setPickedOsuUserId(reg.getOsuUserId());
        pick.setPickedUsername(reg.getUsername());
        pick.setPickedByUserId(actorUserId);
        pick.setStaffOverride(staffOverride);
        pickMapper.insert(pick);

        DraftMode mode = draftModeOf(tournament);
        boolean isFirstPickForCoach = (mode == DraftMode.COACH && memberMapper.countActive(onClock.getTeamId()) == 0);
        TeamMember member = new TeamMember();
        member.setTeamId(onClock.getTeamId());
        member.setUserId(reg.getUserId());
        member.setOsuUserId(reg.getOsuUserId());
        member.setUsername(reg.getUsername());
        member.setRankValue(reg.getRankValue());
        member.setBadgeCount(reg.getBadgeCount());
        member.setBwsScore(reg.getBwsScore());
        member.setMemberRole(isFirstPickForCoach ? TeamMemberRole.CAPTAIN : TeamMemberRole.MEMBER);
        member.setStatus(TeamMemberStatus.ACTIVE);
        member.setInvitedByUserId(actorUserId);
        memberMapper.insert(member);
        if (isFirstPickForCoach) {
            teamMapper.updateCaptain(onClock.getTeamId(), reg.getUserId());
        }

        int nextPick = slot.pickNumber() + 1;
        if (nextPick > totalPicks) {
            session.setCurrentPickNumber(totalPicks + 1);
            session.setStatus(DraftStatus.COMPLETED);
            session.setCompletedAt(LocalDateTime.now());
        } else {
            session.setCurrentPickNumber(nextPick);
        }
        sessionMapper.update(session);
    }

    @Transactional
    public BoardView undoLastPick(long tournamentId, long latestPickId) {
        Tournament tournament = requireManageReady(tournamentId);
        DraftSession session = sessionMapper.findByTournamentId(tournamentId)
                .orElseThrow(() -> ApiException.notFound("选秀会话尚未初始化"));
        if (session.getStatus() != DraftStatus.LIVE && session.getStatus() != DraftStatus.COMPLETED) {
            throw ApiException.conflict("DRAFT_UNDO_BLOCKED", "当前选秀状态不能撤销选人：" + session.getStatus());
        }
        DraftPick latest = pickMapper.findLatestBySessionId(session.getId())
                .orElseThrow(() -> ApiException.conflict("NO_PICKS_TO_UNDO", "当前没有可撤销的选人记录"));
        if (latest.getId() != latestPickId) {
            throw ApiException.conflict("DRAFT_CHANGED", "最后一手已变化，请刷新并重新确认");
        }
        pickMapper.deleteById(latest.getId());
        DraftMode mode = draftModeOf(tournament);
        if (mode == DraftMode.COACH) {
            memberMapper.deleteByTeamAndUser(latest.getTeamId(), latest.getPickedUserId());
            List<TeamMember> remaining = memberMapper.findActiveByTeamId(latest.getTeamId());
            if (remaining.isEmpty()) {
                // Restore placeholder captain to coach user until a new Pick #1 happens.
                DraftCaptain coach = captainMapper.findBySessionAndTeam(session.getId(), latest.getTeamId()).orElse(null);
                if (coach != null) {
                    teamMapper.updateCaptain(latest.getTeamId(), coach.getUserId());
                }
            } else if (remaining.stream().noneMatch(m -> m.getMemberRole() == TeamMemberRole.CAPTAIN)) {
                TeamMember promoted = remaining.get(0);
                memberMapper.updateMemberRole(latest.getTeamId(), promoted.getUserId(), TeamMemberRole.CAPTAIN.name());
                teamMapper.updateCaptain(latest.getTeamId(), promoted.getUserId());
            }
        } else {
            memberMapper.deleteDraftedMember(latest.getTeamId(), latest.getPickedUserId());
        }
        session.setStatus(DraftStatus.LIVE);
        session.setCompletedAt(null);
        session.setCurrentPickNumber(latest.getPickNumber());
        sessionMapper.update(session);
        return buildBoard(tournament, auth.currentUser().orElse(null));
    }

    @Transactional
    public BoardView completeEarly(long tournamentId) {
        Tournament tournament = requireManageReady(tournamentId);
        DraftSession session = requireLiveSession(tournamentId);
        List<DraftCaptain> captains = captainMapper.findBySessionId(session.getId());
        int min = minTeamSize(tournament);
        for (DraftCaptain c : captains) {
            long active = memberMapper.countActive(c.getTeamId());
            if (active < min) {
                Team team = teamMapper.findById(c.getTeamId()).orElse(null);
                String name = team == null ? c.getUsername() : team.getName();
                throw ApiException.conflict("TEAM_SIZE_INVALID",
                        "队伍「" + name + "」当前人数为 " + active + "，不足赛事最低要求 " + min + " 人");
            }
        }
        session.setStatus(DraftStatus.COMPLETED);
        session.setCompletedAt(LocalDateTime.now());
        sessionMapper.update(session);
        return buildBoard(tournament, auth.currentUser().orElse(null));
    }

    @Transactional
    public BoardView reset(long tournamentId) {
        Tournament tournament = requireManageReady(tournamentId);
        DraftSession session = sessionMapper.findByTournamentId(tournamentId)
                .orElseThrow(() -> ApiException.notFound("选秀会话尚未初始化"));
        if (session.getStatus() != DraftStatus.LIVE && session.getStatus() != DraftStatus.COMPLETED) {
            throw ApiException.conflict("DRAFT_RESET_BLOCKED", "当前选秀状态不能重置：" + session.getStatus());
        }
        pickMapper.deleteBySessionId(session.getId());
        DraftMode mode = draftModeOf(tournament);
        for (DraftCaptain c : captainMapper.findBySessionId(session.getId())) {
            if (mode == DraftMode.COACH) {
                memberMapper.deleteAllByTeamId(c.getTeamId());
                teamMapper.updateCaptain(c.getTeamId(), c.getUserId());
            } else {
                memberMapper.deleteNonCaptains(c.getTeamId());
            }
        }
        session.setStatus(DraftStatus.SETUP);
        session.setCurrentPickNumber(1);
        session.setStartedAt(null);
        session.setCompletedAt(null);
        sessionMapper.update(session);
        return buildBoard(tournament, auth.currentUser().orElse(null));
    }

    @Transactional
    public BoardView setPlayingCaptain(long tournamentId, long captainId, long osuUserId) {
        Tournament tournament = requireDraftTournament(tournamentId);
        AuthUser current = auth.requireAuthUser();
        auth.requireNotArchived(tournament);
        DraftMode mode = draftModeOf(tournament);
        if (mode != DraftMode.COACH) {
            throw ApiException.conflict("NOT_COACH_DRAFT", "只有在教练选秀模式下才能改指定场上队长");
        }
        DraftSession session = sessionMapper.findByTournamentId(tournamentId)
                .orElseThrow(() -> ApiException.notFound("选秀会话尚未初始化"));
        if (session.getStatus() == DraftStatus.FINALIZED) {
            throw ApiException.conflict("DRAFT_FINALIZED", "选秀已锁定成队，无法再修改场上队长");
        }
        DraftCaptain coach = captainMapper.findById(captainId)
                .filter(c -> c.getSessionId().equals(session.getId()))
                .orElseThrow(() -> ApiException.notFound("教练记录不存在"));
        boolean isManager = auth.hasPermission(tournamentId, current, TournamentAuthService.PERM_MANAGE);
        boolean isOwnCoach = coach.getUserId().equals(current.id());
        if (!isManager && !isOwnCoach) {
            throw ApiException.forbidden("FORBIDDEN", "只有该队教练或赛事管理员可以指定场上队长");
        }
        List<TeamMember> active = memberMapper.findActiveByTeamId(coach.getTeamId());
        TeamMember target = active.stream()
                .filter(m -> m.getOsuUserId().equals(osuUserId))
                .findFirst()
                .orElseThrow(() -> ApiException.notFound("该队员不在当前队伍中"));
        for (TeamMember m : active) {
            String nextRole = m.getId().equals(target.getId()) ? TeamMemberRole.CAPTAIN.name() : TeamMemberRole.MEMBER.name();
            if (!nextRole.equals(m.getMemberRole().name())) {
                memberMapper.updateMemberRole(coach.getTeamId(), m.getUserId(), nextRole);
            }
        }
        teamMapper.updateCaptain(coach.getTeamId(), target.getUserId());
        return buildBoard(tournament, current);
    }

    @Transactional
    public BoardView finalizeDraft(long tournamentId) {
        Tournament tournament = requireManageReady(tournamentId);
        tournamentService.requireCurrentSeeding(tournament);
        AuthUser reviewer = auth.requireAuthUser();
        DraftSession session = sessionMapper.findByTournamentId(tournamentId)
                .orElseThrow(() -> ApiException.notFound("选秀会话尚未初始化"));
        if (session.getStatus() != DraftStatus.COMPLETED) {
            throw ApiException.conflict("DRAFT_NOT_COMPLETED", "只有已完成选人的选秀（COMPLETED）才能锁定成队");
        }
        List<DraftCaptain> captains = captainMapper.findBySessionId(session.getId());
        if (captains.size() < 2) {
            throw ApiException.conflict("NOT_ENOUGH_CAPTAINS", "至少需要 2 支队伍才能锁定成队");
        }
        int min = minTeamSize(tournament);
        int max = maxTeamSize(tournament);
        Map<Long, List<TeamMember>> membersByTeam = new LinkedHashMap<>();
        for (DraftCaptain c : captains) {
            List<TeamMember> active = memberMapper.findActiveByTeamId(c.getTeamId());
            if (active.size() < min || active.size() > max) {
                Team team = teamMapper.findById(c.getTeamId()).orElse(null);
                String name = team == null ? c.getUsername() : team.getName();
                throw ApiException.conflict("TEAM_SIZE_INVALID",
                        "队伍「" + name + "」当前人数为 " + active.size() + "，需满足 " + min + "–" + max + " 人");
            }
            membersByTeam.put(c.getTeamId(), active);
        }

        boolean afterQualifiers = tournament.getDraftTiming() == DraftTiming.AFTER_QUALIFIERS;
        Map<Long, Integer> teamSeeds = new HashMap<>();
        if (afterQualifiers) {
            Map<Long, Integer> seedByUser = qualifierSeedByUserId(tournamentId);
            int maxSeed = seedByUser.values().stream().mapToInt(Integer::intValue).max().orElse(0);
            if (maxSeed > 0) {
                int fallbackSeed = maxSeed + 1;
                List<DraftCaptain> ranked = new ArrayList<>(captains);
                ranked.sort(Comparator.comparingDouble((DraftCaptain c) -> {
                    List<TeamMember> members = membersByTeam.getOrDefault(c.getTeamId(), List.of());
                    return members.stream()
                            .mapToInt(m -> seedByUser.getOrDefault(m.getUserId(), fallbackSeed))
                            .average()
                            .orElse(fallbackSeed);
                }).thenComparingInt(DraftCaptain::getDraftOrder));
                int seed = 1;
                for (DraftCaptain c : ranked) {
                    teamSeeds.put(c.getTeamId(), seed++);
                }
            } else {
                int seed = 1;
                for (DraftCaptain c : captains) {
                    teamSeeds.put(c.getTeamId(), seed++);
                }
            }
            for (Entrant entrant : entrantMapper.findActiveByTournament(tournamentId)) {
                if ("PLAYER".equals(entrant.getKind())) {
                    entrantMapper.updateStatusAndName(entrant.getId(), entrant.getDisplayName(), "WITHDRAWN");
                }
            }
        }

        for (DraftCaptain c : captains) {
            Team team = teamMapper.findById(c.getTeamId()).orElseThrow(() -> ApiException.notFound("队伍不存在"));
            team.setStatus(TeamStatus.APPROVED);
            team.setReviewNote("选秀成队锁定");
            team.setReviewedByUserId(reviewer.id());
            teamMapper.review(team);

            Entrant entrant = entrantMapper.findByTeamId(tournamentId, team.getId()).orElse(null);
            if (entrant == null) {
                entrant = new Entrant();
                entrant.setTournamentId(tournamentId);
                entrant.setKind("TEAM");
                entrant.setTeamId(team.getId());
                entrant.setDisplayName(team.getName());
                entrant.setStatus("ACTIVE");
                if (afterQualifiers) {
                    entrant.setSeedValue(teamSeeds.get(team.getId()));
                }
                entrantMapper.insert(entrant);
            } else {
                entrantMapper.updateStatusAndName(entrant.getId(), team.getName(), "ACTIVE");
                if (afterQualifiers && teamSeeds.containsKey(team.getId())) {
                    entrantMapper.updateSeed(entrant.getId(), teamSeeds.get(team.getId()));
                }
            }
        }

        session.setStatus(DraftStatus.FINALIZED);
        session.setFinalizedAt(LocalDateTime.now());
        sessionMapper.update(session);
        return buildBoard(tournament, reviewer);
    }

    // -------------------------------------------------------------- builders

    private BoardView buildBoard(Tournament tournament, AuthUser viewer) {
        long tournamentId = tournament.getId();
        DraftMode mode = draftModeOf(tournament);
        int min = minTeamSize(tournament);
        int max = maxTeamSize(tournament);
        DraftSession session = sessionMapper.findByTournamentId(tournamentId).orElse(null);
        DraftStatus status = session == null ? DraftStatus.SETUP : session.getStatus();
        int rosterSize = session == null ? defaultRosterSize(min, max) : session.getRosterSize();
        int currentPickNumber = session == null ? 1 : session.getCurrentPickNumber();
        List<DraftCaptain> captains = session == null ? List.of() : captainMapper.findBySessionId(session.getId());
        List<DraftPick> picks = session == null ? List.of() : pickMapper.findBySessionId(session.getId());

        Map<Long, Registration> regById = registrationMap(tournamentId);
        Map<Long, CoachRegistration> coachById = mode == DraftMode.COACH ? coachRegistrationMap(tournamentId) : Map.of();
        List<Registration> approvedRegs = regById.values().stream()
                .filter(r -> r.getStatus() == RegistrationStatus.APPROVED)
                .sorted(Comparator.comparingInt(DraftService::rankOf).thenComparing(Registration::getId))
                .toList();
        Map<Long, Integer> seedByReg = new HashMap<>();
        Map<Long, Integer> seedByUser = new HashMap<>();
        Map<Long, Entrant> entrantsByTeam = new HashMap<>();
        for (Entrant entrant : entrantMapper.findByTournament(tournamentId)) {
            if (entrant.getTeamId() != null && "ACTIVE".equals(entrant.getStatus())) {
                entrantsByTeam.put(entrant.getTeamId(), entrant);
            }
            if ("PLAYER".equals(entrant.getKind()) && entrant.getRegistrationId() != null && entrant.getSeedValue() != null) {
                seedByReg.put(entrant.getRegistrationId(), entrant.getSeedValue());
                Registration registration = regById.get(entrant.getRegistrationId());
                if (registration != null) seedByUser.put(registration.getUserId(), entrant.getSeedValue());
            }
        }
        Map<Long, DraftPick> pickByReg = new HashMap<>();
        Map<Long, DraftPick> pickByUser = new HashMap<>();
        for (DraftPick p : picks) {
            pickByReg.put(p.getRegistrationId(), p);
            pickByUser.put(p.getPickedUserId(), p);
        }
        Set<Long> captainRegIds = new HashSet<>();
        Set<Long> captainCoachRegIds = new HashSet<>();
        DraftCaptain viewerCaptain = null;
        for (DraftCaptain c : captains) {
            if (c.getRegistrationId() != null) {
                captainRegIds.add(c.getRegistrationId());
            }
            if (c.getCoachRegistrationId() != null) {
                captainCoachRegIds.add(c.getCoachRegistrationId());
            }
            if (viewer != null && c.getUserId().equals(viewer.id())) {
                viewerCaptain = c;
            }
        }

        boolean canManage = viewer != null && auth.hasPermission(tournamentId, viewer, TournamentAuthService.PERM_MANAGE);
        boolean isCaptain = viewerCaptain != null;
        boolean canSeeNotes = canManage || isCaptain;

        Map<Long, DraftCaptain> captainByOrder = new HashMap<>();
        Map<Long, Team> teamById = new HashMap<>();
        teamMapper.findByTournament(tournamentId).forEach(team -> teamById.put(team.getId(), team));
        var membersByTeam = memberMapper.findActiveByTournament(tournamentId).stream()
                .collect(java.util.stream.Collectors.groupingBy(TeamMember::getTeamId));
        List<CaptainView> captainViews = new ArrayList<>();
        for (DraftCaptain c : captains) {
            captainByOrder.put((long) c.getDraftOrder(), c);
            Team team = teamById.get(c.getTeamId());
            Registration reg = c.getRegistrationId() == null ? null : regById.get(c.getRegistrationId());
            CoachRegistration coachReg = c.getCoachRegistrationId() == null ? null : coachById.get(c.getCoachRegistrationId());
            Entrant entrant = entrantsByTeam.get(c.getTeamId());
            List<TeamMember> activeMembers = membersByTeam.getOrDefault(c.getTeamId(), List.of());
            TeamMember playingCap = activeMembers.stream()
                    .filter(m -> m.getMemberRole() == TeamMemberRole.CAPTAIN)
                    .findFirst().orElse(null);
            List<MemberView> members = activeMembers.stream()
                    .map(m -> {
                        DraftPick p = pickByUser.get(m.getUserId());
                        return new MemberView(m.getOsuUserId(), m.getUsername(), m.getRankValue(),
                                m.getBwsScore(), seedByUser.get(m.getUserId()), m.getMemberRole().name(),
                                p == null ? null : p.getPickNumber(),
                                p != null && Boolean.TRUE.equals(p.getStaffOverride()));
                    })
                    .toList();
            Integer capRank = mode == DraftMode.COACH
                    ? (coachReg == null ? null : coachReg.getRankValue())
                    : (reg == null ? null : reg.getRankValue());
            captainViews.add(new CaptainView(
                    c.getId(), c.getDraftOrder(), c.getTeamId(),
                    team == null ? ("Team " + c.getUsername()) : team.getName(),
                    team == null ? null : team.getTag(),
                    team == null ? "" : team.getDescription(),
                    team == null ? TeamStatus.DRAFT.name() : team.getStatus().name(),
                    c.getRegistrationId(), c.getCoachRegistrationId(), mode == DraftMode.COACH,
                    c.getOsuUserId(), c.getUsername(),
                    capRank,
                    reg == null ? null : reg.getBwsScore(),
                    c.getRegistrationId() == null ? null : seedByReg.get(c.getRegistrationId()),
                    reg != null && Boolean.TRUE.equals(reg.getCaptainVolunteer()),
                    playingCap == null ? null : playingCap.getOsuUserId(),
                    playingCap == null ? null : playingCap.getUsername(),
                    entrant == null ? null : entrant.getId(),
                    entrant == null ? null : entrant.getSeedValue(),
                    members));
        }

        List<CoachCandidateView> availableCoaches = new ArrayList<>();
        if (mode == DraftMode.COACH) {
            for (CoachRegistration cr : coachRegistrationMapper.findApproved(tournamentId)) {
                if (!captainCoachRegIds.contains(cr.getId())) {
                    availableCoaches.add(new CoachCandidateView(
                            cr.getId(), cr.getOsuUserId(), cr.getUsername(), cr.getRankValue(),
                            canManage ? cr.getCoachNote() : null, cr.getStatus().name()));
                }
            }
        }

        List<PlayerView> approvedPlayers = new ArrayList<>();
        List<PlayerView> availablePlayers = new ArrayList<>();
        for (Registration r : approvedRegs) {
            boolean isCap = captainRegIds.contains(r.getId());
            boolean isPicked = pickByReg.containsKey(r.getId());
            PlayerView view = new PlayerView(
                    r.getId(), r.getOsuUserId(), r.getUsername(), r.getRankValue(), r.getBadgeCount(),
                    r.getBwsScore(), Boolean.TRUE.equals(r.getCaptainVolunteer()), seedByReg.get(r.getId()),
                    canSeeNotes ? r.getPlayerNote() : null, r.getStatus().name());
            approvedPlayers.add(view);
            if (!isCap && !isPicked) {
                availablePlayers.add(view);
            }
        }

        int totalPicks = captains.size() >= 2 && rosterSize >= 2
                ? SnakeDraftPlan.totalPicks(captains.size(), rosterSize, mode)
                : 0;
        Set<Long> userIds = new HashSet<>();
        for (DraftPick pick : picks) {
            userIds.add(pick.getCaptainUserId());
            userIds.add(pick.getPickedByUserId());
        }
        Map<Long, User> pickUsers = new HashMap<>();
        if (!userIds.isEmpty()) userMapper.findByIds(userIds).forEach(user -> pickUsers.put(user.getId(), user));
        List<PickView> pickViews = new ArrayList<>();
        Map<Integer, DraftPick> pickByNum = new HashMap<>();
        for (DraftPick p : picks) {
            pickByNum.put(p.getPickNumber(), p);
            Team team = teamById.get(p.getTeamId());
            User captainUser = pickUsers.get(p.getCaptainUserId());
            User pickedBy = pickUsers.get(p.getPickedByUserId());
            Registration reg = regById.get(p.getRegistrationId());
            boolean reversed = p.getRoundNumber() % 2 == 0;
            pickViews.add(new PickView(
                    p.getId(), p.getPickNumber(), p.getRoundNumber(), p.getPickInRound(), reversed,
                    p.getTeamId(),
                    team == null ? "" : team.getName(),
                    team == null ? null : team.getTag(),
                    captainUser == null ? 0 : captainUser.getOsuUserId(),
                    captainUser == null ? "" : captainUser.getUsername(),
                    p.getRegistrationId(), p.getPickedOsuUserId(), p.getPickedUsername(),
                    reg == null ? null : reg.getRankValue(),
                    reg == null ? null : reg.getBwsScore(),
                    seedByReg.get(p.getRegistrationId()),
                    pickedBy == null ? "" : pickedBy.getUsername(),
                    Boolean.TRUE.equals(p.getStaffOverride()),
                    p.getCreatedAt()));
        }

        CurrentTurnView currentTurn = null;
        List<ScheduleSlotView> schedule = new ArrayList<>();
        if (totalPicks > 0) {
            for (SnakeDraftPlan.PickSlot slot : SnakeDraftPlan.schedule(captains.size(), rosterSize, mode)) {
                DraftCaptain cap = captainByOrder.get((long) slot.draftOrder());
                Team team = cap == null ? null : teamById.get(cap.getTeamId());
                DraftPick made = pickByNum.get(slot.pickNumber());
                String state;
                if (made != null) {
                    state = "PICKED";
                } else if (status == DraftStatus.LIVE && slot.pickNumber() == currentPickNumber) {
                    state = "CURRENT";
                } else if (status == DraftStatus.COMPLETED || status == DraftStatus.FINALIZED) {
                    state = "SKIPPED";
                } else {
                    state = "UPCOMING";
                }
                schedule.add(new ScheduleSlotView(
                        slot.pickNumber(), slot.roundNumber(), slot.pickInRound(), slot.reversedRound(),
                        slot.draftOrder(),
                        cap == null ? 0 : cap.getId(),
                        cap == null ? 0 : cap.getTeamId(),
                        team == null ? "" : team.getName(),
                        team == null ? null : team.getTag(),
                        state,
                        made == null ? null : made.getRegistrationId(),
                        made == null ? null : made.getPickedUsername()));
            }
            if (status == DraftStatus.LIVE && currentPickNumber >= 1 && currentPickNumber <= totalPicks) {
                SnakeDraftPlan.PickSlot cur = SnakeDraftPlan.slotAt(captains.size(), rosterSize, mode, currentPickNumber);
                DraftCaptain onClock = captainByOrder.get((long) cur.draftOrder());
                if (onClock != null) {
                    Team team = teamById.get(onClock.getTeamId());
                    currentTurn = new CurrentTurnView(
                            cur.pickNumber(), cur.roundNumber(), cur.pickInRound(), cur.reversedRound(),
                            onClock.getId(), onClock.getDraftOrder(), onClock.getTeamId(),
                            team == null ? ("Team " + onClock.getUsername()) : team.getName(),
                            team == null ? null : team.getTag(),
                            onClock.getOsuUserId(), onClock.getUsername());
                }
            }
        }

        String stageReason = stageBlockReason(tournament);
        boolean stageReady = stageReason == null;
        boolean canPickNow = stageReady && status == DraftStatus.LIVE && currentTurn != null && viewer != null
                && (canManage || (viewerCaptain != null && viewerCaptain.getId().equals(currentTurn.captainId())));

        return new BoardView(
                tournamentId, session == null ? null : session.getId(),
                tournament.getDraftTiming() == null ? DraftTiming.BEFORE_QUALIFIERS : tournament.getDraftTiming(),
                mode,
                status, min, max, rosterSize, currentPickNumber, totalPicks, picks.size(),
                availablePlayers.size(), stageReady, stageReason,
                canManage, isCaptain, viewerCaptain == null ? null : viewerCaptain.getId(), canPickNow,
                currentTurn, captainViews, availablePlayers, approvedPlayers, availableCoaches, pickViews, schedule,
                session == null ? null : session.getStartedAt(),
                session == null ? null : session.getCompletedAt(),
                session == null ? null : session.getFinalizedAt());
    }

    // --------------------------------------------------------------- helpers

    private DraftSession ensureSession(Tournament tournament) {
        return sessionMapper.findByTournamentId(tournament.getId()).orElseGet(() -> {
            DraftSession session = new DraftSession();
            session.setTournamentId(tournament.getId());
            session.setStatus(DraftStatus.SETUP);
            session.setRosterSize(defaultRosterSize(minTeamSize(tournament), maxTeamSize(tournament)));
            session.setCurrentPickNumber(1);
            sessionMapper.insert(session);
            return session;
        });
    }

    private DraftSession requireLiveSession(long tournamentId) {
        DraftSession session = sessionMapper.findByTournamentId(tournamentId)
                .orElseThrow(() -> ApiException.conflict("DRAFT_NOT_LIVE", "选秀尚未开始"));
        if (session.getStatus() != DraftStatus.LIVE) {
            throw ApiException.conflict("DRAFT_NOT_LIVE", "选秀当前不在进行中（LIVE）状态");
        }
        return session;
    }

    private Tournament requireDraftTournament(long tournamentId) {
        Tournament tournament = tournamentService.lockTournament(tournamentId);
        requireDraftFormat(tournament);
        return tournament;
    }

    private Tournament requireManageReady(long tournamentId) {
        Tournament tournament = requireDraftTournament(tournamentId);
        auth.requirePermission(tournamentId, TournamentAuthService.PERM_MANAGE);
        auth.requireNotArchived(tournament);
        requireStageReady(tournament);
        return tournament;
    }

    private static void requireDraftFormat(Tournament tournament) {
        if (tournament.getFormat() != TournamentFormat.TEAM_DRAFT) {
            throw ApiException.conflict("FORMAT_MISMATCH", "该赛事不是选秀赛制（TEAM_DRAFT）");
        }
    }

    private void requireStageReady(Tournament tournament) {
        String reason = stageBlockReason(tournament);
        if (reason != null) {
            throw ApiException.conflict("DRAFT_STAGE_BLOCKED", "当前赛事阶段不能进行选秀");
        }
    }

    private String stageBlockReason(Tournament tournament) {
        if (tournament.getStatus() == TournamentStatus.ARCHIVED) {
            return "DRAFT_ARCHIVED";
        }
        if (tournament.getStatus() == TournamentStatus.COMPLETED) {
            return "DRAFT_FINISHED";
        }
        boolean hasBracket = bracketMatchMapper.countByTournament(tournament.getId()) > 0;
        DraftTiming timing = tournament.getDraftTiming() == null
                ? DraftTiming.BEFORE_QUALIFIERS : tournament.getDraftTiming();
        if (timing == DraftTiming.BEFORE_QUALIFIERS) {
            if (tournament.getStatus() == TournamentStatus.DRAFT) {
                return "DRAFT_NEED_REG";
            }
            if (hasBracket) {
                return "DRAFT_BRACKET";
            }
            if (tournament.getStatus() != TournamentStatus.REGISTRATION
                    && tournament.getStatus() != TournamentStatus.QUALIFIERS) {
                return "DRAFT_BEFORE_PHASE";
            }
            return null;
        }
        // AFTER_QUALIFIERS
        if (tournament.getStatus() == TournamentStatus.DRAFT
                || tournament.getStatus() == TournamentStatus.REGISTRATION) {
            return "DRAFT_NEED_QUAL";
        }
        if (hasBracket) {
            return "DRAFT_BRACKET";
        }
        if (tournament.getStatus() != TournamentStatus.QUALIFIERS
                && tournament.getStatus() != TournamentStatus.BRACKET) {
            return "DRAFT_AFTER_PHASE";
        }
        return null;
    }

    private static DraftCaptain findCaptainByOrder(List<DraftCaptain> captains, int draftOrder) {
        return captains.stream()
                .filter(c -> Integer.valueOf(draftOrder).equals(c.getDraftOrder()))
                .findFirst()
                .orElseThrow(() -> ApiException.conflict("INVALID_DRAFT_ORDER", "找不到顺位 #" + draftOrder + " 的队长"));
    }

    private Map<Long, Registration> registrationMap(long tournamentId) {
        Map<Long, Registration> map = new LinkedHashMap<>();
        for (Registration r : registrationMapper.findByTournament(tournamentId)) {
            map.put(r.getId(), r);
        }
        return map;
    }

    private Map<Long, CoachRegistration> coachRegistrationMap(long tournamentId) {
        Map<Long, CoachRegistration> map = new LinkedHashMap<>();
        for (CoachRegistration cr : coachRegistrationMapper.findApproved(tournamentId)) {
            map.put(cr.getId(), cr);
        }
        return map;
    }

    private static DraftMode draftModeOf(Tournament tournament) {
        return tournament.getDraftMode() == null ? DraftMode.CAPTAIN : tournament.getDraftMode();
    }

    private static int coachRankOf(CoachRegistration r) {
        return r == null || r.getRankValue() == null ? Integer.MAX_VALUE : r.getRankValue();
    }

    private Map<Long, Integer> qualifierSeedByRegistration(long tournamentId) {
        Map<Long, Integer> map = new HashMap<>();
        for (Entrant e : entrantMapper.findByTournament(tournamentId)) {
            if ("PLAYER".equals(e.getKind()) && e.getRegistrationId() != null && e.getSeedValue() != null) {
                map.put(e.getRegistrationId(), e.getSeedValue());
            }
        }
        return map;
    }

    private Map<Long, Integer> qualifierSeedByUserId(long tournamentId) {
        Map<Long, Registration> regById = registrationMap(tournamentId);
        Map<Long, Integer> map = new HashMap<>();
        for (Entrant e : entrantMapper.findByTournament(tournamentId)) {
            if ("PLAYER".equals(e.getKind()) && e.getRegistrationId() != null && e.getSeedValue() != null) {
                Registration reg = regById.get(e.getRegistrationId());
                if (reg != null) {
                    map.put(reg.getUserId(), e.getSeedValue());
                }
            }
        }
        return map;
    }

    private static int minTeamSize(Tournament tournament) {
        return tournament.getTeamMinSize() == null ? 2 : tournament.getTeamMinSize();
    }

    private static int maxTeamSize(Tournament tournament) {
        return tournament.getTeamMaxSize() == null ? 4 : tournament.getTeamMaxSize();
    }

    private static int defaultRosterSize(int min, int max) {
        return Math.max(min, Math.min(max, max));
    }

    private static int rankOf(Registration r) {
        return r == null || r.getRankValue() == null ? Integer.MAX_VALUE : r.getRankValue();
    }

    private static BigDecimal bwsOf(Registration r) {
        if (r == null) {
            return BigDecimal.valueOf(Long.MAX_VALUE);
        }
        if (r.getBwsScore() != null) {
            return r.getBwsScore();
        }
        return r.getRankValue() == null
                ? BigDecimal.valueOf(Long.MAX_VALUE)
                : BwsCalculator.calculate(r.getRankValue(), r.getBadgeCount() == null ? 0 : r.getBadgeCount());
    }

    private static String requireTeamName(String raw) {
        String name = normalize(raw);
        if (name == null || name.isEmpty()) {
            throw ApiException.badRequest("INVALID_TEAM_NAME", "请填写队伍名称");
        }
        if (name.length() > 80) {
            throw ApiException.badRequest("INVALID_TEAM_NAME", "队伍名称不能超过 80 个字符");
        }
        return name;
    }

    private static String normalizeTag(String raw) {
        if (raw == null) {
            return null;
        }
        String tag = normalize(raw);
        if (tag.isEmpty()) {
            return null;
        }
        if (tag.length() > 12) {
            throw ApiException.badRequest("INVALID_TEAM_TAG", "队伍简称不能超过 12 个字符");
        }
        return tag;
    }

    private static String normalizeDescription(String raw) {
        if (raw == null) {
            return "";
        }
        String desc = normalize(raw);
        if (desc.length() > 500) {
            throw ApiException.badRequest("INVALID_TEAM_DESCRIPTION", "队伍简介不能超过 500 个字符");
        }
        return desc;
    }

    private static String normalize(String value) {
        return value == null ? "" : value.replaceAll("(?U)^\\s+|\\s+$", "");
    }
}
