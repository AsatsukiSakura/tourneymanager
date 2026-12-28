package com.tourneymanager.coach;

import com.tourneymanager.auth.AuthUser;
import com.tourneymanager.auth.TournamentAuthService;
import com.tourneymanager.common.ApiException;
import com.tourneymanager.common.PageResponse;
import com.tourneymanager.draft.DraftCaptainMapper;
import com.tourneymanager.draft.DraftSession;
import com.tourneymanager.draft.DraftSessionMapper;
import com.tourneymanager.draft.DraftStatus;
import com.tourneymanager.registration.Registration;
import com.tourneymanager.registration.RegistrationMapper;
import com.tourneymanager.registration.RegistrationStatus;
import com.tourneymanager.team.JoinRequestStatus;
import com.tourneymanager.team.Team;
import com.tourneymanager.team.TeamJoinRequestMapper;
import com.tourneymanager.team.TeamMapper;
import com.tourneymanager.team.TeamMemberMapper;
import com.tourneymanager.team.TeamStatus;
import com.tourneymanager.tournament.Tournament;
import com.tourneymanager.tournament.TournamentFormat;
import com.tourneymanager.tournament.TournamentService;
import com.tourneymanager.tournament.TournamentStatus;
import com.tourneymanager.user.User;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class CoachService {
    private final CoachRegistrationMapper coachRegMapper;
    private final TeamCoachProposalMapper proposalMapper;
    private final RegistrationMapper registrationMapper;
    private final TeamMapper teamMapper;
    private final TeamMemberMapper memberMapper;
    private final TeamJoinRequestMapper joinRequestMapper;
    private final DraftSessionMapper draftSessionMapper;
    private final DraftCaptainMapper draftCaptainMapper;
    private final TournamentService tournamentService;
    private final TournamentAuthService auth;

    public record CoachInfo(long coachRegistrationId, long osuUserId, String username, Integer rank) {
    }

    public record AssignedTeamSummary(long teamId, String teamName, String teamTag, String status) {
    }

    public record CoachRegistrationView(long id, long tournamentId, long osuUserId, String username, Integer rank,
                                        RegistrationStatus status, String coachNote, String reviewNote,
                                        LocalDateTime reviewedAt, Long assignedTeamId, String assignedTeamName,
                                        String assignedTeamTag, LocalDateTime createdAt, LocalDateTime updatedAt) {
    }

    public record CoachProposalView(long id, long teamId, String teamName, String teamTag,
                                    long coachRegistrationId, long coachOsuUserId, String coachUsername,
                                    CoachProposalDirection direction, String message, JoinRequestStatus status,
                                    LocalDateTime createdAt, LocalDateTime decidedAt) {
    }

    public record MyCoachView(CoachRegistrationView registration, AssignedTeamSummary assignedTeam,
                              List<CoachProposalView> incomingInvites,
                              List<CoachProposalView> outgoingApplications) {
    }

    public record RandomAssignPair(long teamId, String teamName, long coachRegistrationId,
                                   long coachOsuUserId, String coachUsername) {
    }

    public record RandomAssignResult(int assignedCount, int unmatchedTeams, int unmatchedCoaches,
                                     List<RandomAssignPair> assignments) {
    }

    // --------------------------------------------------------- registration

    @Transactional
    public CoachRegistrationView register(long tournamentId, String rawNote) {
        Tournament tournament = tournamentService.lockTournament(tournamentId);
        User user = auth.requireCurrentUser();
        auth.requireNotArchived(tournament);
        requireCoachEnabled(tournament);
        if (tournament.getStatus() != TournamentStatus.REGISTRATION) {
            throw ApiException.conflict("REGISTRATION_CLOSED", "赛事当前不在报名阶段");
        }
        LocalDateTime now = LocalDateTime.now();
        if (tournament.getRegistrationOpensAt() != null && now.isBefore(tournament.getRegistrationOpensAt())) {
            throw ApiException.conflict("REGISTRATION_NOT_OPEN", "报名尚未开始");
        }
        if (tournament.getRegistrationClosesAt() != null && now.isAfter(tournament.getRegistrationClosesAt())) {
            throw ApiException.conflict("REGISTRATION_CLOSED", "报名已截止");
        }
        ensureNotPlayerInTournament(tournamentId, user.getId());

        String note = rawNote == null ? "" : rawNote.trim();
        if (note.length() > 500) {
            throw ApiException.badRequest("INVALID_NOTE", "执教简介不能超过 500 个字符");
        }

        CoachRegistration existing = coachRegMapper
                .findByTournamentAndUserId(tournamentId, user.getId()).orElse(null);
        CoachRegistration saved;
        if (existing == null) {
            saved = new CoachRegistration();
            saved.setTournamentId(tournamentId);
            saved.setUserId(user.getId());
            saved.setOsuUserId(user.getOsuUserId());
            saved.setUsername(user.getUsername());
            saved.setRankValue(user.getGlobalRank());
            saved.setCoachNote(note);
            saved.setStatus(RegistrationStatus.PENDING);
            coachRegMapper.insert(saved);
        } else {
            if (existing.getStatus() != RegistrationStatus.REJECTED
                    && existing.getStatus() != RegistrationStatus.WITHDRAWN) {
                throw ApiException.conflict("ALREADY_REGISTERED", "你已提交教练报名，当前状态：" + existing.getStatus());
            }
            existing.setUsername(user.getUsername());
            existing.setRankValue(user.getGlobalRank());
            existing.setCoachNote(note);
            coachRegMapper.reapply(existing);
            saved = existing;
        }
        return toView(coachRegMapper.findById(saved.getId()).orElseThrow(), true);
    }

    public MyCoachView mine(long tournamentId) {
        tournamentService.requireVisible(tournamentId);
        AuthUser current = auth.requireAuthUser();
        CoachRegistration reg = coachRegMapper.findByTournamentAndUserId(tournamentId, current.id()).orElse(null);
        if (reg == null) {
            return new MyCoachView(null, null, List.of(), List.of());
        }
        Team assigned = teamMapper.findByTournamentAndCoachUser(tournamentId, current.id()).stream()
                .findFirst().orElse(null);
        AssignedTeamSummary assignedSummary = assigned == null ? null
                : new AssignedTeamSummary(assigned.getId(), assigned.getName(), assigned.getTag(), assigned.getStatus().name());
        List<TeamCoachProposal> allProposals = proposalMapper.findByTournamentAndCoach(tournamentId, current.id());
        List<CoachProposalView> incoming = new ArrayList<>();
        List<CoachProposalView> outgoing = new ArrayList<>();
        for (TeamCoachProposal p : allProposals) {
            CoachProposalView v = toProposalView(p);
            if (p.getDirection() == CoachProposalDirection.TEAM_INVITE) {
                incoming.add(v);
            } else {
                outgoing.add(v);
            }
        }
        return new MyCoachView(toView(reg, true), assignedSummary, incoming, outgoing);
    }

    @Transactional
    public CoachRegistrationView withdrawMine(long tournamentId) {
        Tournament tournament = tournamentService.lockTournament(tournamentId);
        User user = auth.requireCurrentUser();
        auth.requireNotArchived(tournament);
        if (tournament.getStatus() != TournamentStatus.REGISTRATION
                && tournament.getStatus() != TournamentStatus.QUALIFIERS) {
            throw ApiException.conflict("WITHDRAW_LOCKED", "赛事当前阶段不允许退出教练报名");
        }
        CoachRegistration reg = coachRegMapper.findByTournamentAndUserId(tournamentId, user.getId())
                .orElseThrow(() -> ApiException.notFound("教练报名记录不存在"));
        if (reg.getStatus() == RegistrationStatus.REJECTED || reg.getStatus() == RegistrationStatus.WITHDRAWN) {
            throw ApiException.conflict("INVALID_STATUS_TRANSITION", "当前状态不能退赛");
        }
        if (isCoachInActiveUse(tournamentId, reg)) {
            throw ApiException.conflict("WITHDRAW_LOCKED", "你已绑定队伍或已进入选秀阵容，无法自行退赛，请联系主办方");
        }
        if (isDraftFinalized(tournamentId)) {
            throw ApiException.conflict("WITHDRAW_LOCKED", "选秀已锁定成队，无法自行退赛");
        }
        coachRegMapper.withdraw(reg.getId());
        proposalMapper.cancelOtherPendingForCoach(tournamentId, user.getId(), null);
        return toView(coachRegMapper.findById(reg.getId()).orElseThrow(), true);
    }

    public PageResponse<CoachRegistrationView> list(long tournamentId, RegistrationStatus status,
                                                    boolean all, int page, int size) {
        tournamentService.requireVisible(tournamentId);
        AuthUser viewer = auth.currentUser().orElse(null);
        boolean reviewStaff = viewer != null && auth.hasPermission(tournamentId, viewer, TournamentAuthService.PERM_REVIEW);
        if ((all || status != null) && !reviewStaff) {
            throw ApiException.forbidden("FORBIDDEN", "只有赛事管理员可以查看未通过审核的教练报名");
        }
        int safePage = Math.max(1, page);
        int safeSize = Math.min(100, Math.max(1, size));
        String statusName;
        if (all && status == null) {
            statusName = null;
        } else {
            statusName = status == null ? RegistrationStatus.APPROVED.name() : status.name();
        }
        List<CoachRegistration> rows = coachRegMapper.findPage(tournamentId, statusName,
                (safePage - 1) * safeSize, safeSize);
        long total = coachRegMapper.countPage(tournamentId, statusName);
        List<CoachRegistrationView> items = rows.stream().map(r -> toView(r, reviewStaff)).toList();
        return PageResponse.of(items, safePage, safeSize, total);
    }

    @Transactional
    public CoachRegistrationView review(long tournamentId, long coachRegId, RegistrationStatus target, String rawNote) {
        Tournament tournament = tournamentService.lockTournament(tournamentId);
        AuthUser reviewer = auth.requireAuthUser();
        auth.requirePermission(tournamentId, TournamentAuthService.PERM_REVIEW);
        auth.requireNotArchived(tournament);
        requireCoachEnabled(tournament);
        if (tournament.getStatus() != TournamentStatus.REGISTRATION
                && tournament.getStatus() != TournamentStatus.QUALIFIERS) {
            throw ApiException.conflict("REVIEW_LOCKED", "赛事当前阶段不允许审核教练报名");
        }
        if (target == null) {
            throw ApiException.badRequest("INVALID_STATUS", "请选择审核结果");
        }
        CoachRegistration reg = coachRegMapper.findById(coachRegId)
                .filter(r -> r.getTournamentId().equals(tournamentId))
                .orElseThrow(() -> ApiException.notFound("教练报名记录不存在"));
        if (!reg.getStatus().allowedReviewTargets().contains(target)) {
            throw ApiException.conflict("INVALID_STATUS_TRANSITION",
                    "教练报名状态不能从 " + reg.getStatus() + " 变更为 " + target);
        }
        if (reg.getStatus() == RegistrationStatus.APPROVED && target != RegistrationStatus.APPROVED) {
            if (isDraftFinalized(tournamentId)) {
                throw ApiException.conflict("DRAFT_FINALIZED", "选秀已锁定成队，不能再变更教练审核状态");
            }
            if (isCoachInActiveUse(tournamentId, reg)) {
                throw ApiException.conflict("COACH_IN_USE", "该教练已绑定队伍或已进入选秀阵容，请先解绑或移出后再变更状态");
            }
        }
        String note = rawNote == null ? "" : rawNote.trim();
        if (note.length() > 500) {
            throw ApiException.badRequest("INVALID_NOTE", "审核备注不能超过 500 个字符");
        }
        reg.setStatus(target);
        reg.setReviewNote(note);
        reg.setReviewedByUserId(reviewer.id());
        coachRegMapper.review(reg);
        if (target != RegistrationStatus.APPROVED) {
            proposalMapper.cancelOtherPendingForCoach(tournamentId, reg.getUserId(), null);
        }
        return toView(coachRegMapper.findById(coachRegId).orElseThrow(), true);
    }

    // --------------------------------------------------- premade matching

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public CoachProposalView inviteCoach(long teamId, long coachRegistrationId, String rawMessage) {
        Tournament tournament = tournamentService.lockTeamTournament(teamId);
        Team team = requireTeam(teamId);
        User captain = auth.requireCurrentUser();
        auth.requireNotArchived(tournament);
        requirePremadeWithCoach(tournament);
        if (tournament.getStatus() != TournamentStatus.REGISTRATION) {
            throw ApiException.conflict("REGISTRATION_CLOSED", "只有在报名阶段才能邀请教练");
        }
        if (!team.getCaptainUserId().equals(captain.getId())) {
            throw ApiException.forbidden("FORBIDDEN", "只有队长可以邀请教练");
        }
        if (!team.getStatus().editableByCaptain()) {
            throw ApiException.conflict("TEAM_LOCKED", "队伍当前状态不能邀请教练：" + team.getStatus());
        }
        if (team.getCoachUserId() != null) {
            throw ApiException.conflict("TEAM_HAS_COACH", "队伍已绑定教练，如需更换请先解绑");
        }
        CoachRegistration coachReg = requireApprovedUnboundCoach(tournament.getId(), coachRegistrationId);
        if (proposalMapper.findPendingByTeamAndCoach(teamId, coachReg.getUserId()).isPresent()) {
            throw ApiException.conflict("PROPOSAL_EXISTS", "与该教练之间已存在待处理的绑定请求");
        }
        TeamCoachProposal proposal = new TeamCoachProposal();
        proposal.setTournamentId(tournament.getId());
        proposal.setTeamId(teamId);
        proposal.setCoachRegistrationId(coachReg.getId());
        proposal.setCoachUserId(coachReg.getUserId());
        proposal.setCoachOsuUserId(coachReg.getOsuUserId());
        proposal.setCoachUsername(coachReg.getUsername());
        proposal.setDirection(CoachProposalDirection.TEAM_INVITE);
        proposal.setInitiatedByUserId(captain.getId());
        proposal.setMessage(normalizeMessage(rawMessage));
        proposal.setStatus(JoinRequestStatus.PENDING);
        proposalMapper.insert(proposal);
        return toProposalView(proposalMapper.findById(proposal.getId()).orElseThrow());
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public CoachProposalView applyToTeam(long teamId, String rawMessage) {
        Tournament tournament = tournamentService.lockTeamTournament(teamId);
        Team team = requireTeam(teamId);
        User user = auth.requireCurrentUser();
        auth.requireNotArchived(tournament);
        requirePremadeWithCoach(tournament);
        if (tournament.getStatus() != TournamentStatus.REGISTRATION) {
            throw ApiException.conflict("REGISTRATION_CLOSED", "只有在报名阶段才能申请执教队伍");
        }
        if (!team.getStatus().editableByCaptain()) {
            throw ApiException.conflict("TEAM_NOT_RECRUITING", "该队伍当前不接受教练申请");
        }
        if (team.getCoachUserId() != null) {
            throw ApiException.conflict("TEAM_HAS_COACH", "该队伍已有教练");
        }
        CoachRegistration coachReg = coachRegMapper.findByTournamentAndUserId(tournament.getId(), user.getId())
                .filter(r -> r.getStatus() == RegistrationStatus.APPROVED)
                .orElseThrow(() -> ApiException.forbidden("COACH_NOT_APPROVED", "你尚未通过本赛事的教练报名审核"));
        if (!teamMapper.findByTournamentAndCoachUser(tournament.getId(), user.getId()).isEmpty()) {
            throw ApiException.conflict("COACH_ALREADY_ASSIGNED", "你已绑定其他队伍");
        }
        if (proposalMapper.findPendingByTeamAndCoach(teamId, user.getId()).isPresent()) {
            throw ApiException.conflict("PROPOSAL_EXISTS", "与该队伍之间已存在待处理的绑定请求");
        }
        TeamCoachProposal proposal = new TeamCoachProposal();
        proposal.setTournamentId(tournament.getId());
        proposal.setTeamId(teamId);
        proposal.setCoachRegistrationId(coachReg.getId());
        proposal.setCoachUserId(coachReg.getUserId());
        proposal.setCoachOsuUserId(coachReg.getOsuUserId());
        proposal.setCoachUsername(coachReg.getUsername());
        proposal.setDirection(CoachProposalDirection.COACH_APPLY);
        proposal.setInitiatedByUserId(user.getId());
        proposal.setMessage(normalizeMessage(rawMessage));
        proposal.setStatus(JoinRequestStatus.PENDING);
        proposalMapper.insert(proposal);
        return toProposalView(proposalMapper.findById(proposal.getId()).orElseThrow());
    }

    public List<CoachProposalView> listTeamProposals(long teamId) {
        Team team = requireTeam(teamId);
        Tournament tournament = tournamentService.requireVisible(team.getTournamentId());
        AuthUser viewer = auth.requireAuthUser();
        boolean isCaptain = team.getCaptainUserId().equals(viewer.id());
        boolean isReviewStaff = auth.hasPermission(tournament.getId(), viewer, TournamentAuthService.PERM_REVIEW);
        boolean isBoundCoach = viewer.id() == (team.getCoachUserId() == null ? -1L : team.getCoachUserId());
        if (!isCaptain && !isReviewStaff && !isBoundCoach) {
            throw ApiException.forbidden("FORBIDDEN", "没有查看教练绑定请求的权限");
        }
        return proposalMapper.findByTeamId(teamId).stream().map(this::toProposalView).toList();
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public CoachProposalView decideProposal(long teamId, long proposalId, String rawDecision) {
        Tournament tournament = tournamentService.lockTeamTournament(teamId);
        Team team = requireTeam(teamId);
        User actor = auth.requireCurrentUser();
        auth.requireNotArchived(tournament);
        requirePremadeWithCoach(tournament);
        TeamCoachProposal proposal = proposalMapper.findById(proposalId)
                .filter(p -> p.getTeamId().equals(teamId))
                .orElseThrow(() -> ApiException.notFound("教练绑定请求不存在"));
        if (proposal.getStatus() != JoinRequestStatus.PENDING) {
            throw ApiException.conflict("INVALID_STATUS_TRANSITION", "该绑定请求已处理");
        }
        if (proposal.getDirection() == CoachProposalDirection.TEAM_INVITE) {
            if (!proposal.getCoachUserId().equals(actor.getId())) {
                throw ApiException.forbidden("FORBIDDEN", "只有受邀教练可以处理该邀请");
            }
        } else {
            if (!team.getCaptainUserId().equals(actor.getId())) {
                throw ApiException.forbidden("FORBIDDEN", "只有队长可以处理教练申请");
            }
        }
        String decision = rawDecision == null ? "" : rawDecision.trim().toUpperCase(Locale.ROOT);
        if (!"APPROVE".equals(decision) && !"REJECT".equals(decision)) {
            throw ApiException.badRequest("INVALID_DECISION", "decision 仅支持 APPROVE 或 REJECT");
        }
        if ("APPROVE".equals(decision)) {
            if (tournament.getStatus() != TournamentStatus.REGISTRATION) {
                throw ApiException.conflict("REGISTRATION_CLOSED", "只有在报名阶段才能确认绑定教练");
            }
            if (!team.getStatus().editableByCaptain()) {
                throw ApiException.conflict("TEAM_LOCKED", "队伍当前状态不能绑定教练");
            }
            if (team.getCoachUserId() != null) {
                throw ApiException.conflict("TEAM_HAS_COACH", "队伍已绑定教练");
            }
            CoachRegistration coachReg = requireApprovedUnboundCoach(tournament.getId(), proposal.getCoachRegistrationId());
            teamMapper.updateCoach(team.getId(), coachReg.getUserId(), coachReg.getId());
            proposal.setStatus(JoinRequestStatus.APPROVED);
            proposal.setDecidedByUserId(actor.getId());
            proposalMapper.decide(proposal);
            proposalMapper.cancelOtherPendingForTeam(team.getId(), proposal.getId());
            proposalMapper.cancelOtherPendingForCoach(tournament.getId(), coachReg.getUserId(), proposal.getId());
        } else {
            proposal.setStatus(JoinRequestStatus.REJECTED);
            proposal.setDecidedByUserId(actor.getId());
            proposalMapper.decide(proposal);
        }
        return toProposalView(proposalMapper.findById(proposalId).orElseThrow());
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public CoachProposalView cancelProposal(long teamId, long proposalId) {
        Tournament tournament = tournamentService.lockTeamTournament(teamId);
        Team team = requireTeam(teamId);
        User actor = auth.requireCurrentUser();
        auth.requireNotArchived(tournament);
        requirePremadeWithCoach(tournament);
        TeamCoachProposal proposal = proposalMapper.findById(proposalId)
                .filter(p -> p.getTeamId().equals(teamId))
                .orElseThrow(() -> ApiException.notFound("教练绑定请求不存在"));
        if (!proposal.getInitiatedByUserId().equals(actor.getId())) {
            throw ApiException.forbidden("FORBIDDEN", "只能撤回自己发起的请求");
        }
        if (proposal.getStatus() != JoinRequestStatus.PENDING) {
            throw ApiException.conflict("INVALID_STATUS_TRANSITION", "该请求已处理，无法撤回");
        }
        proposal.setStatus(JoinRequestStatus.CANCELLED);
        proposal.setDecidedByUserId(actor.getId());
        proposalMapper.decide(proposal);
        return toProposalView(proposalMapper.findById(proposalId).orElseThrow());
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void unbindCoach(long teamId) {
        Tournament tournament = tournamentService.lockTeamTournament(teamId);
        Team team = requireTeam(teamId);
        AuthUser actor = auth.requireAuthUser();
        auth.requireNotArchived(tournament);
        requirePremadeWithCoach(tournament);
        boolean isManager = auth.hasPermission(tournament.getId(), actor, TournamentAuthService.PERM_MANAGE);
        boolean isCaptain = team.getCaptainUserId().equals(actor.id());
        boolean isBoundCoach = team.getCoachUserId() != null && team.getCoachUserId().equals(actor.id());
        if (!isManager && !isCaptain && !isBoundCoach) {
            throw ApiException.forbidden("FORBIDDEN", "只有队长、该队教练或赛事管理员可以解绑教练");
        }
        if (isManager) {
            if (tournament.getStatus() != TournamentStatus.REGISTRATION
                    && tournament.getStatus() != TournamentStatus.QUALIFIERS) {
                throw ApiException.conflict("COACH_LOCKED", "赛事当前阶段不允许修改教练绑定");
            }
        } else {
            if (tournament.getStatus() != TournamentStatus.REGISTRATION || !team.getStatus().editableByCaptain()) {
                throw ApiException.conflict("TEAM_LOCKED", "队伍当前状态不允许解绑教练，请联系主办方");
            }
        }
        teamMapper.updateCoach(team.getId(), null, null);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public CoachInfo assignCoachByStaff(long teamId, long coachRegistrationId) {
        Tournament tournament = tournamentService.lockTeamTournament(teamId);
        Team team = requireTeam(teamId);
        auth.requirePermission(tournament.getId(), TournamentAuthService.PERM_MANAGE);
        auth.requireNotArchived(tournament);
        requirePremadeWithCoach(tournament);
        if (tournament.getStatus() != TournamentStatus.REGISTRATION
                && tournament.getStatus() != TournamentStatus.QUALIFIERS) {
            throw ApiException.conflict("COACH_LOCKED", "赛事当前阶段不允许分配教练");
        }
        if (team.getStatus() == TeamStatus.WITHDRAWN || team.getStatus() == TeamStatus.REJECTED) {
            throw ApiException.conflict("TEAM_LOCKED", "已退赛或已拒绝的队伍不能分配教练");
        }
        CoachRegistration coachReg = coachRegMapper.findById(coachRegistrationId)
                .filter(r -> r.getTournamentId().equals(tournament.getId()))
                .orElseThrow(() -> ApiException.notFound("教练报名记录不存在"));
        if (coachReg.getStatus() != RegistrationStatus.APPROVED) {
            throw ApiException.conflict("COACH_NOT_APPROVED", "只能分配已通过审核的教练");
        }
        List<Team> bound = teamMapper.findByTournamentAndCoachUser(tournament.getId(), coachReg.getUserId());
        for (Team other : bound) {
            if (!other.getId().equals(team.getId())) {
                throw ApiException.conflict("COACH_ALREADY_ASSIGNED", "该教练已绑定队伍：" + other.getName());
            }
        }
        teamMapper.updateCoach(team.getId(), coachReg.getUserId(), coachReg.getId());
        proposalMapper.cancelOtherPendingForTeam(team.getId(), null);
        proposalMapper.cancelOtherPendingForCoach(tournament.getId(), coachReg.getUserId(), null);
        return new CoachInfo(coachReg.getId(), coachReg.getOsuUserId(), coachReg.getUsername(), coachReg.getRankValue());
    }

    @Transactional
    public RandomAssignResult randomAssign(long tournamentId, boolean approvedTeamsOnly) {
        Tournament tournament = tournamentService.lockTournament(tournamentId);
        auth.requirePermission(tournamentId, TournamentAuthService.PERM_MANAGE);
        auth.requireNotArchived(tournament);
        requirePremadeWithCoach(tournament);
        if (tournament.getStatus() != TournamentStatus.REGISTRATION
                && tournament.getStatus() != TournamentStatus.QUALIFIERS) {
            throw ApiException.conflict("COACH_LOCKED", "赛事当前阶段不允许抽签分配教练");
        }
        List<Team> eligibleTeams = teamMapper.findByTournament(tournamentId).stream()
                .filter(t -> t.getCoachUserId() == null)
                .filter(t -> approvedTeamsOnly
                        ? t.getStatus() == TeamStatus.APPROVED
                        : (t.getStatus() != TeamStatus.WITHDRAWN && t.getStatus() != TeamStatus.REJECTED))
                .collect(ArrayList::new, ArrayList::add, ArrayList::addAll);

        Set<Long> assignedCoachUsers = new HashSet<>();
        for (Team t : teamMapper.findByTournament(tournamentId)) {
            if (t.getStatus() != TeamStatus.WITHDRAWN && t.getCoachUserId() != null) {
                assignedCoachUsers.add(t.getCoachUserId());
            }
        }
        List<CoachRegistration> freeCoaches = coachRegMapper.findApproved(tournamentId).stream()
                .filter(c -> !assignedCoachUsers.contains(c.getUserId()))
                .collect(ArrayList::new, ArrayList::add, ArrayList::addAll);

        Collections.shuffle(eligibleTeams);
        Collections.shuffle(freeCoaches);

        int count = Math.min(eligibleTeams.size(), freeCoaches.size());
        List<RandomAssignPair> pairs = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            Team team = eligibleTeams.get(i);
            CoachRegistration coach = freeCoaches.get(i);
            teamMapper.updateCoach(team.getId(), coach.getUserId(), coach.getId());
            proposalMapper.cancelOtherPendingForTeam(team.getId(), null);
            proposalMapper.cancelOtherPendingForCoach(tournamentId, coach.getUserId(), null);
            pairs.add(new RandomAssignPair(team.getId(), team.getName(), coach.getId(),
                    coach.getOsuUserId(), coach.getUsername()));
        }
        return new RandomAssignResult(count, eligibleTeams.size() - count, freeCoaches.size() - count, pairs);
    }

    // -------------------------------------------------------------- helpers

    private void ensureNotPlayerInTournament(long tournamentId, long userId) {
        boolean hasBlockingPlayerReg = registrationMapper.findByTournamentAndUserId(tournamentId, userId).stream()
                .anyMatch(r -> r.getStatus() == RegistrationStatus.PENDING
                        || r.getStatus() == RegistrationStatus.APPROVED
                        || r.getStatus() == RegistrationStatus.WAITLISTED);
        if (hasBlockingPlayerReg) {
            throw ApiException.conflict("ROLE_CONFLICT", "你已以选手身份报名本赛事，同一赛事不能同时报名教练");
        }
        if (!memberMapper.findActiveInTournament(tournamentId, userId).isEmpty()) {
            throw ApiException.conflict("ROLE_CONFLICT", "你已加入本赛事队伍，同一赛事不能同时报名教练");
        }
        if (!memberMapper.findInvitations(tournamentId, userId).isEmpty()) {
            throw ApiException.conflict("ROLE_CONFLICT", "你有待处理的入队邀请，请先拒绝后再报名教练");
        }
        boolean hasPendingJoin = joinRequestMapper.findByTournamentAndUser(tournamentId, userId).stream()
                .anyMatch(r -> r.getStatus() == JoinRequestStatus.PENDING);
        if (hasPendingJoin) {
            throw ApiException.conflict("ROLE_CONFLICT", "你有待处理的入队申请，请先撤回后再报名教练");
        }
    }

    private CoachRegistration requireApprovedUnboundCoach(long tournamentId, long coachRegistrationId) {
        CoachRegistration coachReg = coachRegMapper.findById(coachRegistrationId)
                .filter(r -> r.getTournamentId().equals(tournamentId))
                .orElseThrow(() -> ApiException.notFound("教练报名记录不存在"));
        if (coachReg.getStatus() != RegistrationStatus.APPROVED) {
            throw ApiException.conflict("COACH_NOT_APPROVED", "只能选择已通过审核的教练");
        }
        if (!teamMapper.findByTournamentAndCoachUser(tournamentId, coachReg.getUserId()).isEmpty()) {
            throw ApiException.conflict("COACH_ALREADY_ASSIGNED", "该教练已绑定其他队伍");
        }
        return coachReg;
    }

    private boolean isCoachInActiveUse(long tournamentId, CoachRegistration reg) {
        if (!teamMapper.findByTournamentAndCoachUser(tournamentId, reg.getUserId()).isEmpty()) {
            return true;
        }
        return draftCaptainMapper.findByTournamentAndCoachRegistration(tournamentId, reg.getId()).isPresent();
    }

    private boolean isDraftFinalized(long tournamentId) {
        DraftSession session = draftSessionMapper.findByTournamentId(tournamentId).orElse(null);
        return session != null && session.getStatus() == DraftStatus.FINALIZED;
    }

    private CoachRegistrationView toView(CoachRegistration r, boolean includeReviewNote) {
        Team assigned = teamMapper.findByTournamentAndCoachUser(r.getTournamentId(), r.getUserId()).stream()
                .findFirst().orElse(null);
        return new CoachRegistrationView(
                r.getId(), r.getTournamentId(), r.getOsuUserId(), r.getUsername(), r.getRankValue(),
                r.getStatus(), r.getCoachNote(), includeReviewNote ? r.getReviewNote() : null, r.getReviewedAt(),
                assigned == null ? null : assigned.getId(),
                assigned == null ? null : assigned.getName(),
                assigned == null ? null : assigned.getTag(),
                r.getCreatedAt(), r.getUpdatedAt());
    }

    private CoachProposalView toProposalView(TeamCoachProposal p) {
        Team team = teamMapper.findById(p.getTeamId()).orElse(null);
        return new CoachProposalView(
                p.getId(), p.getTeamId(),
                team == null ? "" : team.getName(),
                team == null ? null : team.getTag(),
                p.getCoachRegistrationId(), p.getCoachOsuUserId(), p.getCoachUsername(),
                p.getDirection(), p.getMessage(), p.getStatus(), p.getCreatedAt(), p.getDecidedAt());
    }

    private Team requireTeam(long teamId) {
        return teamMapper.findById(teamId).orElseThrow(() -> ApiException.notFound("队伍不存在"));
    }

    private static void requireCoachEnabled(Tournament tournament) {
        if (!Boolean.TRUE.equals(tournament.getCoachEnabled())) {
            throw ApiException.conflict("COACH_DISABLED", "该赛事未启用教练角色");
        }
    }

    private static void requirePremadeWithCoach(Tournament tournament) {
        if (tournament.getFormat() != TournamentFormat.TEAM_PREMADE || !Boolean.TRUE.equals(tournament.getCoachEnabled())) {
            throw ApiException.conflict("FORMAT_MISMATCH", "只有启用教练的传统组队赛支持队伍教练绑定");
        }
    }

    private static String normalizeMessage(String raw) {
        String msg = raw == null ? "" : raw.trim();
        if (msg.length() > 500) {
            throw ApiException.badRequest("INVALID_MESSAGE", "留言不能超过 500 个字符");
        }
        return msg;
    }
}
