package com.tourneymanager.team;

import com.tourneymanager.auth.AuthUser;
import com.tourneymanager.auth.TournamentAuthService;
import com.tourneymanager.coach.CoachRegistration;
import com.tourneymanager.coach.CoachRegistrationMapper;
import com.tourneymanager.coach.CoachService;
import com.tourneymanager.coach.TeamCoachProposalMapper;
import com.tourneymanager.common.ApiException;
import com.tourneymanager.icpc.IcpcConfigMapper;
import com.tourneymanager.icpc.IcpcStatus;
import com.tourneymanager.registration.RegistrationWindow;
import com.tourneymanager.common.PageResponse;
import com.tourneymanager.registration.BwsCalculator;
import com.tourneymanager.registration.Entrant;
import com.tourneymanager.registration.EntrantMapper;
import com.tourneymanager.tournament.Tournament;
import com.tourneymanager.tournament.TournamentFormat;
import com.tourneymanager.tournament.TournamentService;
import com.tourneymanager.tournament.TournamentStatus;
import com.tourneymanager.user.User;
import com.tourneymanager.user.UserMapper;
import com.tourneymanager.user.UserService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class TeamService {
    private final TeamMapper teamMapper;
    private final TeamMemberMapper memberMapper;
    private final TeamJoinRequestMapper joinRequestMapper;
    private final CoachRegistrationMapper coachRegistrationMapper;
    private final TeamCoachProposalMapper coachProposalMapper;
    private final EntrantMapper entrantMapper;
    private final IcpcConfigMapper icpcConfigMapper;
    private final TournamentService tournamentService;
    private final TournamentAuthService auth;
    private final UserService userService;
    private final UserMapper userMapper;

    public record CreateTeamCommand(String name, String tag, String description, Integer rank, Integer badgeCount) {
    }

    public record UpdateTeamCommand(String name, String tag, String description) {
    }

    public record InviteCommand(Long osuUserId, String username) {
    }

    public record JoinRequestCommand(long tournamentId, String message) {
    }

    public record JoinDecisionCommand(String decision) {
    }

    public record TeamReviewCommand(TeamStatus status, String note) {
    }

    public record MemberView(long id, long osuUserId, String username, Integer rank, BigDecimal bwsScore,
                             String memberRole, String status, boolean captain) {
    }

    public record JoinRequestView(long id, long osuUserId, String username, String message, JoinRequestStatus status,
                                  LocalDateTime createdAt, LocalDateTime decidedAt) {
    }

    public record TeamView(long id, long tournamentId, String name, String tag, String description,
                           long captainOsuUserId, String captainUsername, CoachService.CoachInfo coach,
                           TeamStatus status, String reviewNote,
                           List<MemberView> members, List<JoinRequestView> joinRequests, String myRole,
                           JoinRequestStatus myJoinRequestStatus, Long entrantId,
                           LocalDateTime createdAt, LocalDateTime updatedAt) {
    }

    public record TeamSummary(long id, long tournamentId, String name, String tag, String description,
                              String captainName, CoachService.CoachInfo coach, TeamStatus status,
                              int memberCount, LocalDateTime createdAt) {
    }

    public record InvitationView(long memberId, long teamId, long tournamentId, String teamName, String teamTag,
                                 String inviterName, LocalDateTime invitedAt) {
    }

    public record MyJoinRequestView(long requestId, long teamId, String teamName, JoinRequestStatus status,
                                    String message, LocalDateTime createdAt) {
    }

    public record MyTeams(TeamView team, List<InvitationView> invitations, List<MyJoinRequestView> joinRequests) {
    }

    /**
     * Public: approved teams (default) or recruiting DRAFT teams ({@code recruiting=true}).
     * Review staff: any status ({@code status=...}) or everything ({@code all=true}).
     */
    public PageResponse<TeamSummary> list(long tournamentId, TeamStatus status, boolean all, boolean recruiting,
                                          int page, int size) {
        tournamentService.requireVisible(tournamentId);
        AuthUser viewer = auth.currentUser().orElse(null);
        boolean reviewStaff = viewer != null && auth.hasPermission(tournamentId, viewer, TournamentAuthService.PERM_REVIEW);
        if (recruiting && (all || status != null)) {
            throw ApiException.badRequest("INVALID_FILTER", "recruiting 不能与 status / all 同时使用");
        }
        if ((all || status != null) && !reviewStaff) {
            throw ApiException.forbidden("FORBIDDEN", "只有赛事管理员可以查看非公示队伍");
        }
        int safePage = Math.max(1, page);
        int safeSize = Math.min(100, Math.max(1, size));
        String statusName;
        if (recruiting) {
            statusName = TeamStatus.DRAFT.name();
        } else if (all && status == null) {
            statusName = null;
        } else {
            statusName = status == null ? TeamStatus.APPROVED.name() : status.name();
        }
        List<Team> rows = teamMapper.findPage(tournamentId, statusName, (safePage - 1) * safeSize, safeSize);
        long total = teamMapper.countPage(tournamentId, statusName);
        List<TeamSummary> items = rows.stream().map(t -> new TeamSummary(t.getId(), t.getTournamentId(), t.getName(),
                t.getTag(), t.getDescription(), captainName(t), coachInfo(t), t.getStatus(),
                (int) memberMapper.countActive(t.getId()), t.getCreatedAt())).toList();
        return PageResponse.of(items, safePage, safeSize, total);
    }

    public TeamView get(long teamId) {
        Team team = requireTeam(teamId);
        tournamentService.requireVisible(team.getTournamentId());
        AuthUser viewer = auth.currentUser().orElse(null);
        return toView(team, viewer);
    }

    public MyTeams mine(long tournamentId) {
        tournamentService.requireVisible(tournamentId);
        AuthUser current = auth.requireAuthUser();
        TeamView myTeam = null;
        List<TeamMember> active = memberMapper.findActiveInTournament(tournamentId, current.id());
        if (!active.isEmpty()) {
            Team team = teamMapper.findById(active.get(0).getTeamId())
                    .orElseThrow(() -> ApiException.notFound("队伍不存在"));
            myTeam = toView(team, current);
        }
        List<InvitationView> invitations = new ArrayList<>();
        for (TeamMember invitation : memberMapper.findInvitations(tournamentId, current.id())) {
            Team team = teamMapper.findById(invitation.getTeamId()).orElse(null);
            if (team == null) {
                continue;
            }
            User inviter = invitation.getInvitedByUserId() == null ? null
                    : userMapper.findById(invitation.getInvitedByUserId()).orElse(null);
            invitations.add(new InvitationView(invitation.getId(), team.getId(), team.getTournamentId(),
                    team.getName(), team.getTag(), inviter == null ? null : inviter.getUsername(),
                    invitation.getCreatedAt()));
        }
        List<MyJoinRequestView> requests = new ArrayList<>();
        for (TeamJoinRequest request : joinRequestMapper.findByTournamentAndUser(tournamentId, current.id())) {
            Team team = teamMapper.findById(request.getTeamId()).orElse(null);
            if (team == null) {
                continue;
            }
            requests.add(new MyJoinRequestView(request.getId(), team.getId(), team.getName(), request.getStatus(),
                    request.getMessage(), request.getCreatedAt()));
        }
        return new MyTeams(myTeam, invitations, requests);
    }

    @Transactional
    public TeamView create(long tournamentId, CreateTeamCommand command) {
        Tournament tournament = tournamentService.lockTournament(tournamentId);
        User user = auth.requireCurrentUser();
        auth.requireNotArchived(tournament);
        requireTeamFormat(tournament);
        requireRegistrationStage(tournament);
        ensureNotCoachInTournament(tournamentId, user.getId());
        if (teamMapper.countPage(tournamentId, null) > 0
                && !memberMapper.findActiveInTournament(tournamentId, user.getId()).isEmpty()) {
            throw ApiException.conflict("ALREADY_IN_TEAM", "你已加入该赛事的其他队伍");
        }
        if (!memberMapper.findActiveInTournament(tournamentId, user.getId()).isEmpty()) {
            throw ApiException.conflict("ALREADY_IN_TEAM", "你已加入该赛事的其他队伍");
        }
        String name = requireName(command.name());
        String tag = normalizeTag(command.tag());
        String description = normalizeDescription(command.description());
        String nameKey = name.toLowerCase(Locale.ROOT);
        if (teamMapper.findByTournamentAndNameKey(tournamentId, nameKey).isPresent()) {
            throw ApiException.conflict("TEAM_NAME_EXISTS", "该赛事已存在同名队伍");
        }
        MemberStats stats = statsFor(user, command.rank(), command.badgeCount() == null ? 0 : command.badgeCount());

        Team team = new Team();
        team.setTournamentId(tournamentId);
        team.setName(name);
        team.setNameKey(nameKey);
        team.setTag(tag);
        team.setDescription(description);
        team.setCaptainUserId(user.getId());
        team.setStatus(TeamStatus.DRAFT);
        teamMapper.insert(team);

        TeamMember captain = new TeamMember();
        captain.setTeamId(team.getId());
        captain.setUserId(user.getId());
        captain.setOsuUserId(user.getOsuUserId());
        captain.setUsername(user.getUsername());
        captain.setRankValue(stats.rank());
        captain.setBadgeCount(stats.badgeCount());
        captain.setBwsScore(stats.bws());
        captain.setMemberRole(TeamMemberRole.CAPTAIN);
        captain.setStatus(TeamMemberStatus.ACTIVE);
        memberMapper.insert(captain);
        return toView(requireTeam(team.getId()), auth.currentUser().orElse(null));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public TeamView update(long teamId, UpdateTeamCommand command) {
        Tournament tournament = tournamentService.lockTeamTournament(teamId);
        Team team = requireTeam(teamId);
        User user = auth.requireCurrentUser();
        requireCaptain(team, user);
        auth.requireNotArchived(tournament);
        requireTeamFormat(tournament);
        requireRegistrationStage(tournament);
        requireEditable(team);
        String name = requireName(command.name());
        String tag = normalizeTag(command.tag());
        String description = normalizeDescription(command.description());
        String nameKey = name.toLowerCase(Locale.ROOT);
        Team duplicate = teamMapper.findByTournamentAndNameKey(team.getTournamentId(), nameKey).orElse(null);
        if (duplicate != null && !duplicate.getId().equals(team.getId())) {
            throw ApiException.conflict("TEAM_NAME_EXISTS", "该赛事已存在同名队伍");
        }
        team.setName(name);
        team.setNameKey(nameKey);
        team.setTag(tag);
        team.setDescription(description);
        teamMapper.updateDetails(team);
        return toView(requireTeam(teamId), auth.currentUser().orElse(null));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public TeamView submit(long teamId) {
        Tournament tournament = tournamentService.lockTeamTournament(teamId);
        Team team = requireTeam(teamId);
        User user = auth.requireCurrentUser();
        requireCaptain(team, user);
        auth.requireNotArchived(tournament);
        requireTeamFormat(tournament);
        requireRegistrationStage(tournament);
        if (team.getStatus() != TeamStatus.DRAFT && team.getStatus() != TeamStatus.REJECTED) {
            throw ApiException.conflict("INVALID_STATUS_TRANSITION", "当前队伍状态不能提交审核");
        }
        validateTeamSize(tournament, team);
        teamMapper.submit(team.getId());
        return toView(requireTeam(teamId), auth.currentUser().orElse(null));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public TeamView withdraw(long teamId) {
        Tournament tournament = tournamentService.lockTeamTournament(teamId);
        Team team = requireTeam(teamId);
        User user = auth.requireCurrentUser();
        requireCaptain(team, user);
        auth.requireNotArchived(tournament);
        requireTeamFormat(tournament);
        requireUnlockedRoster(tournament);
        if (tournament.getStatus() != TournamentStatus.REGISTRATION
                && tournament.getStatus() != TournamentStatus.QUALIFIERS) {
            throw ApiException.conflict("WITHDRAW_LOCKED", "赛事当前阶段不允许队伍退赛");
        }
        if (team.getStatus() == TeamStatus.WITHDRAWN) {
            throw ApiException.conflict("INVALID_STATUS_TRANSITION", "队伍已退赛");
        }
        team.setStatus(TeamStatus.WITHDRAWN);
        teamMapper.updateStatus(team);
        if (team.getCoachUserId() != null || team.getCoachRegistrationId() != null) {
            teamMapper.updateCoach(team.getId(), null, null);
        }
        coachProposalMapper.cancelOtherPendingForTeam(team.getId(), null);
        entrantMapper.findByTeamId(team.getTournamentId(), team.getId())
                .filter(e -> "ACTIVE".equals(e.getStatus()))
                .ifPresent(e -> {
                    tournamentService.invalidateSeeding(tournament);
                    entrantMapper.updateStatusAndName(e.getId(), e.getDisplayName(), "WITHDRAWN");
                });
        return toView(requireTeam(teamId), auth.currentUser().orElse(null));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public MemberView invite(long teamId, InviteCommand command) {
        Tournament tournament = tournamentService.lockTeamTournament(teamId);
        Team team = requireTeam(teamId);
        User captain = auth.requireCurrentUser();
        requireCaptain(team, captain);
        auth.requireNotArchived(tournament);
        requireTeamFormat(tournament);
        requireRegistrationStage(tournament);
        requireEditable(team);
        if (command.osuUserId() == null) {
            throw ApiException.badRequest("INVALID_USER", "请填写被邀请玩家的 osu! 用户 ID");
        }
        if (command.osuUserId().equals(captain.getOsuUserId())) {
            throw ApiException.badRequest("INVALID_USER", "不能邀请自己");
        }
        User target = userService.ensureUser(command.osuUserId(), command.username());
        ensureNotCoachInTournament(team.getTournamentId(), target.getId());
        if (!memberMapper.findActiveInTournament(team.getTournamentId(), target.getId()).isEmpty()) {
            throw ApiException.conflict("ALREADY_IN_TEAM", "该玩家已加入其他队伍");
        }
        TeamMember existing = memberMapper.findByTeamAndUser(teamId, target.getId()).orElse(null);
        if (existing != null && existing.getStatus() != TeamMemberStatus.REMOVED) {
            throw ApiException.conflict("INVITATION_EXISTS", existing.getStatus() == TeamMemberStatus.ACTIVE
                    ? "该玩家已在队伍中" : "已向该玩家发送邀请");
        }
        MemberStats stats = statsFor(target, null, 0);
        TeamMember member = existing == null ? new TeamMember() : existing;
        member.setTeamId(teamId);
        member.setUserId(target.getId());
        member.setOsuUserId(target.getOsuUserId());
        member.setUsername(target.getUsername());
        member.setRankValue(stats.rank());
        member.setBadgeCount(stats.badgeCount());
        member.setBwsScore(stats.bws());
        member.setMemberRole(TeamMemberRole.MEMBER);
        member.setStatus(TeamMemberStatus.INVITED);
        member.setInvitedByUserId(captain.getId());
        if (existing == null) {
            memberMapper.insert(member);
        } else {
            memberMapper.update(member);
        }
        return toMemberView(memberMapper.findById(member.getId()).orElseThrow());
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public TeamView acceptInvitation(long teamId, long memberId) {
        Tournament tournament = tournamentService.lockTeamTournament(teamId);
        Team team = requireTeam(teamId);
        User user = auth.requireCurrentUser();
        auth.requireNotArchived(tournament);
        requireTeamFormat(tournament);
        requireRegistrationStage(tournament);
        requireEditable(team);
        TeamMember member = requireOwnInvitation(teamId, memberId, user);
        ensureNotCoachInTournament(tournament.getId(), user.getId());
        ensureCanJoinTeam(team, tournament, user, memberId);
        MemberStats stats = statsFor(user, null, 0);
        member.setUsername(user.getUsername());
        if (stats.rank() != null) {
            member.setRankValue(stats.rank());
            member.setBadgeCount(stats.badgeCount());
            member.setBwsScore(stats.bws());
        }
        member.setMemberRole(TeamMemberRole.MEMBER);
        member.setStatus(TeamMemberStatus.ACTIVE);
        memberMapper.update(member);
        return toView(requireTeam(teamId), auth.currentUser().orElse(null));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void declineInvitation(long teamId, long memberId) {
        Tournament tournament = tournamentService.lockTeamTournament(teamId);
        Team team = requireTeam(teamId);
        User user = auth.requireCurrentUser();
        auth.requireNotArchived(tournament);
        requireTeamFormat(tournament);
        TeamMember member = requireOwnInvitation(teamId, memberId, user);
        member.setStatus(TeamMemberStatus.REMOVED);
        member.setMemberRole(TeamMemberRole.MEMBER);
        memberMapper.update(member);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void leave(long teamId) {
        Tournament tournament = tournamentService.lockTeamTournament(teamId);
        Team team = requireTeam(teamId);
        User user = auth.requireCurrentUser();
        auth.requireNotArchived(tournament);
        requireTeamFormat(tournament);
        requireRegistrationStage(tournament);
        requireEditable(team);
        TeamMember member = memberMapper.findByTeamAndUser(teamId, user.getId())
                .filter(m -> m.getStatus() == TeamMemberStatus.ACTIVE)
                .orElseThrow(() -> ApiException.notFound("你不是该队伍的成员"));
        if (member.getMemberRole() == TeamMemberRole.CAPTAIN) {
            throw ApiException.conflict("CAPTAIN_CANNOT_LEAVE", "队长不能直接退出队伍，请先退赛或转让队长");
        }
        member.setStatus(TeamMemberStatus.REMOVED);
        memberMapper.update(member);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void removeMember(long teamId, long memberId) {
        Tournament tournament = tournamentService.lockTeamTournament(teamId);
        Team team = requireTeam(teamId);
        User captain = auth.requireCurrentUser();
        requireCaptain(team, captain);
        auth.requireNotArchived(tournament);
        requireTeamFormat(tournament);
        requireRegistrationStage(tournament);
        requireEditable(team);
        TeamMember member = memberMapper.findById(memberId)
                .filter(m -> m.getTeamId().equals(teamId))
                .orElseThrow(() -> ApiException.notFound("队伍成员不存在"));
        if (member.getMemberRole() == TeamMemberRole.CAPTAIN) {
            throw ApiException.conflict("CANNOT_REMOVE_CAPTAIN", "不能移除队长");
        }
        if (member.getStatus() == TeamMemberStatus.REMOVED) {
            throw ApiException.conflict("MEMBER_REMOVED", "该成员已不在队伍中");
        }
        member.setStatus(TeamMemberStatus.REMOVED);
        memberMapper.update(member);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public JoinRequestView requestJoin(long teamId, JoinRequestCommand command) {
        Tournament tournament = tournamentService.lockTeamTournament(teamId);
        if (tournament.getId() != command.tournamentId()) throw ApiException.notFound("队伍不存在");
        Team team = requireTeam(teamId);
        User user = auth.requireCurrentUser();
        auth.requireNotArchived(tournament);
        requireRegistrationStage(tournament);
        requireTeamFormat(tournament);
        ensureNotCoachInTournament(tournament.getId(), user.getId());
        if (!team.getStatus().editableByCaptain()) {
            throw ApiException.conflict("TEAM_NOT_RECRUITING", "该队伍当前不接受入队申请");
        }
        if (!memberMapper.findActiveInTournament(team.getTournamentId(), user.getId()).isEmpty()) {
            throw ApiException.conflict("ALREADY_IN_TEAM", "你已加入该赛事的其他队伍");
        }
        TeamMember own = memberMapper.findByTeamAndUser(teamId, user.getId()).orElse(null);
        if (own != null && own.getStatus() == TeamMemberStatus.ACTIVE) {
            throw ApiException.conflict("ALREADY_IN_TEAM", "你已在该队伍中");
        }
        if (memberMapper.countActive(teamId) >= maxTeamSize(tournament)) {
            throw ApiException.conflict("TEAM_FULL", "队伍人数已达上限");
        }
        String message = command.message() == null ? "" : command.message().trim();
        if (message.length() > 500) {
            throw ApiException.badRequest("INVALID_MESSAGE", "申请留言不能超过 500 个字符");
        }
        TeamJoinRequest existing = joinRequestMapper.findByTeamAndUser(teamId, user.getId()).orElse(null);
        TeamJoinRequest request;
        if (existing == null) {
            request = new TeamJoinRequest();
            request.setTeamId(teamId);
            request.setUserId(user.getId());
            request.setOsuUserId(user.getOsuUserId());
            request.setUsername(user.getUsername());
            request.setMessage(message);
            request.setStatus(JoinRequestStatus.PENDING);
            joinRequestMapper.insert(request);
        } else {
            if (existing.getStatus() == JoinRequestStatus.PENDING) {
                throw ApiException.conflict("JOIN_REQUEST_PENDING", "你已提交过入队申请，请等待队长处理");
            }
            existing.setUsername(user.getUsername());
            existing.setMessage(message);
            joinRequestMapper.reapply(existing);
            request = existing;
        }
        return toJoinView(joinRequestMapper.findById(request.getId()).orElseThrow());
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public JoinRequestView cancelJoinRequest(long teamId, long requestId) {
        Tournament tournament = tournamentService.lockTeamTournament(teamId);
        Team team = requireTeam(teamId);
        User user = auth.requireCurrentUser();
        auth.requireNotArchived(tournament);
        requireTeamFormat(tournament);
        TeamJoinRequest request = joinRequestMapper.findById(requestId)
                .filter(r -> r.getTeamId().equals(teamId))
                .orElseThrow(() -> ApiException.notFound("入队申请不存在"));
        if (!request.getUserId().equals(user.getId())) {
            throw ApiException.forbidden("FORBIDDEN", "只能撤回自己的入队申请");
        }
        if (request.getStatus() != JoinRequestStatus.PENDING) {
            throw ApiException.conflict("INVALID_STATUS_TRANSITION", "该入队申请已处理，无法撤回");
        }
        request.setStatus(JoinRequestStatus.CANCELLED);
        request.setDecidedByUserId(user.getId());
        joinRequestMapper.review(request);
        return toJoinView(joinRequestMapper.findById(requestId).orElseThrow());
    }

    public List<JoinRequestView> listJoinRequests(long teamId) {
        Team team = requireTeam(teamId);
        Tournament tournament = tournamentService.requireVisible(team.getTournamentId());
        AuthUser viewer = auth.currentUser().orElseThrow(() -> ApiException.unauthorized("请先登录"));
        boolean captain = team.getCaptainUserId().equals(viewer.id());
        boolean reviewStaff = auth.hasPermission(tournament.getId(), viewer, TournamentAuthService.PERM_REVIEW);
        boolean teamMember = memberMapper.findByTeamAndUser(teamId, viewer.id())
                .filter(m -> m.getStatus() == TeamMemberStatus.ACTIVE).isPresent();
        if (!captain && !reviewStaff && !teamMember) {
            throw ApiException.forbidden("FORBIDDEN", "没有查看入队申请的权限");
        }
        return joinRequestMapper.findByTeamId(teamId).stream().map(this::toJoinView).toList();
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public TeamView reviewJoinRequest(long teamId, long requestId, JoinDecisionCommand command) {
        Tournament tournament = tournamentService.lockTeamTournament(teamId);
        Team team = requireTeam(teamId);
        User captain = auth.requireCurrentUser();
        requireCaptain(team, captain);
        auth.requireNotArchived(tournament);
        requireTeamFormat(tournament);
        requireRegistrationStage(tournament);
        requireEditable(team);
        String decision = command.decision() == null ? "" : command.decision().trim().toUpperCase(Locale.ROOT);
        if (!decision.equals("APPROVE") && !decision.equals("REJECT")) {
            throw ApiException.badRequest("INVALID_DECISION", "decision 仅支持 APPROVE 或 REJECT");
        }
        TeamJoinRequest request = joinRequestMapper.findById(requestId)
                .filter(r -> r.getTeamId().equals(teamId))
                .orElseThrow(() -> ApiException.notFound("入队申请不存在"));
        if (request.getStatus() != JoinRequestStatus.PENDING) {
            throw ApiException.conflict("INVALID_STATUS_TRANSITION", "该入队申请已处理");
        }
        if (decision.equals("APPROVE")) {
            User applicant = userMapper.findById(request.getUserId())
                    .orElseThrow(() -> ApiException.notFound("申请人不存在"));
            ensureNotCoachInTournament(tournament.getId(), applicant.getId());
            TeamMember existing = memberMapper.findByTeamAndUser(teamId, applicant.getId()).orElse(null);
            ensureCanJoinTeam(team, tournament, applicant, existing == null ? null : existing.getId());
            MemberStats stats = statsFor(applicant, null, 0);
            TeamMember member = existing == null ? new TeamMember() : existing;
            member.setTeamId(teamId);
            member.setUserId(applicant.getId());
            member.setOsuUserId(applicant.getOsuUserId());
            member.setUsername(applicant.getUsername());
            // badge_count is NOT NULL: always set it, and only overwrite rank/BWS when the profile has a rank.
            member.setBadgeCount(member.getBadgeCount() == null ? stats.badgeCount() : member.getBadgeCount());
            if (stats.rank() != null) {
                member.setRankValue(stats.rank());
                member.setBwsScore(stats.bws());
            }
            member.setMemberRole(TeamMemberRole.MEMBER);
            member.setStatus(TeamMemberStatus.ACTIVE);
            member.setInvitedByUserId(captain.getId());
            if (existing == null) {
                memberMapper.insert(member);
            } else {
                memberMapper.update(member);
            }
            request.setStatus(JoinRequestStatus.APPROVED);
        } else {
            request.setStatus(JoinRequestStatus.REJECTED);
        }
        request.setDecidedByUserId(captain.getId());
        joinRequestMapper.review(request);
        return toView(requireTeam(teamId), auth.currentUser().orElse(null));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public TeamView review(long teamId, TeamReviewCommand command) {
        Tournament tournament = tournamentService.lockTeamTournament(teamId);
        Team team = requireTeam(teamId);
        AuthUser reviewer = auth.requireAuthUser();
        auth.requirePermission(team.getTournamentId(), TournamentAuthService.PERM_REVIEW);
        auth.requireNotArchived(tournament);
        requireTeamFormat(tournament);
        requireUnlockedRoster(tournament);
        if (tournament.getStatus() != TournamentStatus.REGISTRATION
                && tournament.getStatus() != TournamentStatus.QUALIFIERS) {
            throw ApiException.conflict("REVIEW_LOCKED", "赛事当前阶段不允许审核队伍");
        }
        if (command.status() == null) {
            throw ApiException.badRequest("INVALID_STATUS", "请选择审核结果");
        }
        if (!team.getStatus().allowedReviewTargets().contains(command.status())) {
            throw ApiException.conflict("INVALID_STATUS_TRANSITION",
                    "队伍状态不能从 " + team.getStatus() + " 变更为 " + command.status());
        }
        String note = command.note() == null ? "" : command.note().trim();
        if (note.length() > 500) {
            throw ApiException.badRequest("INVALID_NOTE", "审核备注不能超过 500 个字符");
        }
        if (command.status() == TeamStatus.APPROVED) {
            validateTeamSize(tournament, team);
        }
        team.setStatus(command.status());
        team.setReviewNote(note);
        team.setReviewedByUserId(reviewer.id());
        teamMapper.review(team);
        syncEntrant(tournament, team);
        return toView(requireTeam(teamId), auth.currentUser().orElse(null));
    }

    private void syncEntrant(Tournament tournament, Team team) {
        Entrant entrant = entrantMapper.findByTeamId(team.getTournamentId(), team.getId()).orElse(null);
        if (team.getStatus() == TeamStatus.APPROVED) {
            if (entrant == null || !"ACTIVE".equals(entrant.getStatus())) {
                tournamentService.invalidateSeeding(tournament);
            }
            if (entrant == null) {
                entrant = new Entrant();
                entrant.setTournamentId(team.getTournamentId());
                entrant.setKind("TEAM");
                entrant.setTeamId(team.getId());
                entrant.setDisplayName(team.getName());
                entrant.setStatus("ACTIVE");
                entrantMapper.insert(entrant);
            } else {
                entrantMapper.updateStatusAndName(entrant.getId(), team.getName(), "ACTIVE");
            }
        } else if (entrant != null && "ACTIVE".equals(entrant.getStatus())) {
            tournamentService.invalidateSeeding(tournament);
            entrantMapper.updateStatusAndName(entrant.getId(), entrant.getDisplayName(), "WITHDRAWN");
        }
    }

    private TeamView toView(Team team, AuthUser viewer) {
        boolean privileged = viewer != null && (auth.isSuperAdmin(viewer)
                || auth.isStaff(team.getTournamentId(), viewer.id()));
        boolean captain = viewer != null && team.getCaptainUserId().equals(viewer.id());
        TeamMember ownMembership = viewer == null ? null : memberMapper.findByTeamAndUser(team.getId(), viewer.id()).orElse(null);
        boolean own = ownMembership != null && ownMembership.getStatus() == TeamMemberStatus.ACTIVE;
        boolean invitee = ownMembership != null && ownMembership.getStatus() == TeamMemberStatus.INVITED;
        boolean boundCoach = viewer != null && team.getCoachUserId() != null && team.getCoachUserId().equals(viewer.id());
        // APPROVED teams are on the public roster and DRAFT teams are publicly recruiting.
        // Submitted-but-undecided teams (PENDING/WAITLISTED/REJECTED/WITHDRAWN) stay private.
        boolean publiclyVisible = team.getStatus() == TeamStatus.APPROVED || team.getStatus() == TeamStatus.DRAFT;
        if (!publiclyVisible && !privileged && !own && !invitee && !boundCoach) {
            throw ApiException.notFound("队伍不存在");
        }
        boolean canSeePending = privileged || captain || own || boundCoach;
        List<MemberView> members = new ArrayList<>();
        for (TeamMember m : memberMapper.findByTeamId(team.getId())) {
            if (m.getStatus() == TeamMemberStatus.REMOVED) {
                continue;
            }
            if (m.getStatus() == TeamMemberStatus.INVITED && !canSeePending) {
                continue;
            }
            members.add(toMemberView(m));
        }
        boolean reviewStaff = viewer != null && auth.hasPermission(team.getTournamentId(), viewer, TournamentAuthService.PERM_REVIEW);
        List<JoinRequestView> joinRequests = (captain || reviewStaff)
                ? joinRequestMapper.findByTeamId(team.getId()).stream().map(this::toJoinView).toList()
                : null;
        JoinRequestStatus myJoinStatus = viewer == null ? null
                : joinRequestMapper.findByTeamAndUser(team.getId(), viewer.id()).map(TeamJoinRequest::getStatus).orElse(null);
        String myRole = null;
        if (own || invitee) {
            myRole = ownMembership.getStatus() == TeamMemberStatus.INVITED ? "INVITED" : ownMembership.getMemberRole().name();
        } else if (boundCoach) {
            myRole = "COACH";
        }
        Long entrantId = entrantMapper.findByTeamId(team.getTournamentId(), team.getId())
                .filter(e -> "ACTIVE".equals(e.getStatus())).map(Entrant::getId).orElse(null);
        User captainUser = userMapper.findById(team.getCaptainUserId()).orElse(null);
        return new TeamView(team.getId(), team.getTournamentId(), team.getName(), team.getTag(), team.getDescription(),
                captainUser == null ? 0 : captainUser.getOsuUserId(), captainName(team), coachInfo(team), team.getStatus(),
                (privileged || own || boundCoach) ? team.getReviewNote() : null, members, joinRequests, myRole, myJoinStatus, entrantId,
                team.getCreatedAt(), team.getUpdatedAt());
    }

    private CoachService.CoachInfo coachInfo(Team team) {
        if (team.getCoachRegistrationId() == null) {
            return null;
        }
        CoachRegistration cr = coachRegistrationMapper.findById(team.getCoachRegistrationId()).orElse(null);
        return cr == null ? null
                : new CoachService.CoachInfo(cr.getId(), cr.getOsuUserId(), cr.getUsername(), cr.getRankValue());
    }

    private void ensureNotCoachInTournament(long tournamentId, long userId) {
        if (coachRegistrationMapper.findBlocking(tournamentId, userId).isPresent()) {
            throw ApiException.conflict("ROLE_CONFLICT", "该用户已以教练身份报名本赛事，同一赛事不能同时担任选手和教练");
        }
    }

    private MemberView toMemberView(TeamMember m) {
        return new MemberView(m.getId(), m.getOsuUserId(), m.getUsername(), m.getRankValue(), m.getBwsScore(),
                m.getMemberRole().name(), m.getStatus().name(), m.getMemberRole() == TeamMemberRole.CAPTAIN);
    }

    private JoinRequestView toJoinView(TeamJoinRequest r) {
        return new JoinRequestView(r.getId(), r.getOsuUserId(), r.getUsername(), r.getMessage(), r.getStatus(),
                r.getCreatedAt(), r.getDecidedAt());
    }

    private String captainName(Team team) {
        return userMapper.findById(team.getCaptainUserId()).map(User::getUsername).orElse("未知队长");
    }

    private Team requireTeam(long teamId) {
        return teamMapper.findById(teamId).orElseThrow(() -> ApiException.notFound("队伍不存在"));
    }

    private void requireCaptain(Team team, User user) {
        if (!team.getCaptainUserId().equals(user.getId())) {
            throw ApiException.forbidden("FORBIDDEN", "只有队长可以执行该操作");
        }
    }

    private void requireEditable(Team team) {
        if (!team.getStatus().editableByCaptain()) {
            throw ApiException.conflict("TEAM_LOCKED", "队伍当前状态不可修改：" + team.getStatus());
        }
    }

    private TeamMember requireOwnInvitation(long teamId, long memberId, User user) {
        TeamMember member = memberMapper.findById(memberId)
                .filter(m -> m.getTeamId().equals(teamId))
                .orElseThrow(() -> ApiException.notFound("邀请不存在"));
        if (!member.getUserId().equals(user.getId())) {
            throw ApiException.forbidden("FORBIDDEN", "只能处理发给自己的邀请");
        }
        if (member.getStatus() != TeamMemberStatus.INVITED) {
            throw ApiException.conflict("INVALID_STATUS_TRANSITION", "该邀请已失效");
        }
        return member;
    }

    private void ensureCanJoinTeam(Team team, Tournament tournament, User user, Long ownMemberId) {
        if (memberMapper.countActive(team.getId()) >= maxTeamSize(tournament)) {
            throw ApiException.conflict("TEAM_FULL", "队伍人数已达上限");
        }
        for (TeamMember active : memberMapper.findActiveInTournament(tournament.getId(), user.getId())) {
            if (!active.getTeamId().equals(team.getId())) {
                throw ApiException.conflict("ALREADY_IN_TEAM", "该玩家已加入其他队伍");
            }
        }
        TeamMember existing = memberMapper.findByTeamAndUser(team.getId(), user.getId()).orElse(null);
        if (existing != null && existing.getStatus() == TeamMemberStatus.ACTIVE
                && (ownMemberId == null || !existing.getId().equals(ownMemberId))) {
            throw ApiException.conflict("ALREADY_IN_TEAM", "该玩家已在队伍中");
        }
    }

    private void validateTeamSize(Tournament tournament, Team team) {
        long count = memberMapper.countActive(team.getId());
        int min = tournament.getTeamMinSize() == null ? 2 : tournament.getTeamMinSize();
        int max = maxTeamSize(tournament);
        if (count < min || count > max) {
            throw ApiException.badRequest("TEAM_SIZE_INVALID",
                    "队伍当前有效成员数为 " + count + "，需要满足 " + min + "–" + max + " 人");
        }
    }

    private int maxTeamSize(Tournament tournament) {
        return tournament.getTeamMaxSize() == null ? 4 : tournament.getTeamMaxSize();
    }

    private static void requireTeamFormat(Tournament tournament) {
        if (tournament.getFormat() != TournamentFormat.TEAM_PREMADE
                && tournament.getFormat() != TournamentFormat.ICPC) {
            String message = tournament.getFormat() == TournamentFormat.TEAM_DRAFT
                    ? "该赛事为选秀赛，请通过选秀台管理队伍"
                    : "该赛事为个人赛，不支持战队报名";
            throw ApiException.conflict("FORMAT_MISMATCH", message);
        }
    }

    private void requireRegistrationStage(Tournament tournament) {
        requireUnlockedRoster(tournament);
        RegistrationWindow.requireOpen(tournament);
    }

    // All callers already hold the same tournament row lock as ICPC start/reset.
    private void requireUnlockedRoster(Tournament tournament) {
        if (tournament.getFormat() == TournamentFormat.ICPC && icpcConfigMapper
                .findByTournamentForUpdate(tournament.getId()).filter(c -> c.getStatus() != IcpcStatus.SETUP).isPresent()) {
            throw ApiException.conflict("ICPC_ROSTER_LOCKED", "ICPC 已开赛，参赛名单已锁定");
        }
    }

    private static String requireName(String raw) {
        String name = raw == null ? "" : raw.replaceAll("(?U)^\\s+|\\s+$", "");
        if (name.isEmpty()) {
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
        String tag = raw.replaceAll("(?U)^\\s+|\\s+$", "");
        if (tag.isEmpty()) {
            return null;
        }
        if (tag.length() > 12) {
            throw ApiException.badRequest("INVALID_TEAM_TAG", "队伍简称不能超过 12 个字符");
        }
        return tag;
    }

    private static String normalizeDescription(String raw) {
        String description = raw == null ? "" : raw.replaceAll("(?U)^\\s+|\\s+$", "");
        if (description.length() > 500) {
            throw ApiException.badRequest("INVALID_TEAM_DESCRIPTION", "队伍简介不能超过 500 个字符");
        }
        return description;
    }

    private MemberStats statsFor(User user, Integer requestedRank, int badges) {
        int rank = requestedRank != null ? requestedRank : (user.getGlobalRank() == null ? 0 : user.getGlobalRank());
        if (badges < 0 || badges > 20) {
            throw ApiException.badRequest("INVALID_BADGES", "徽章数量需在 0–20 之间");
        }
        if (rank <= 0) {
            return new MemberStats(null, badges, null);
        }
        return new MemberStats(rank, badges, BwsCalculator.calculate(rank, badges));
    }

    private record MemberStats(Integer rank, int badgeCount, BigDecimal bws) {
    }
}
