package com.tourneymanager.auth;

import cn.dev33.satoken.stp.StpUtil;
import com.tourneymanager.common.ApiException;
import com.tourneymanager.coach.CoachRegistrationMapper;
import com.tourneymanager.config.TourneyProperties;
import com.tourneymanager.registration.Registration;
import com.tourneymanager.registration.RegistrationMapper;
import com.tourneymanager.registration.RegistrationStatus;
import com.tourneymanager.team.TeamMapper;
import com.tourneymanager.team.TeamMemberMapper;
import com.tourneymanager.team.TeamStatus;
import com.tourneymanager.tournament.StaffRole;
import com.tourneymanager.tournament.Tournament;
import com.tourneymanager.tournament.TournamentStaffRole;
import com.tourneymanager.tournament.TournamentStaffRoleMapper;
import com.tourneymanager.tournament.TournamentStatus;
import com.tourneymanager.user.User;
import com.tourneymanager.user.UserMapper;
import com.tourneymanager.user.UserService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class TournamentAuthService {
    public static final String PERM_MANAGE = "manage";
    public static final String PERM_REVIEW = "review";
    public static final String PERM_MAPPOOL = "mappool";
    public static final String PERM_QUALIFIER = "qualifier";
    public static final String PERM_BRACKET = "bracket";
    public static final String PERM_MATCH = "match";
    public static final String PERM_STAFF = "staff";
    public static final String PERM_VIEW = "view";
    public static final String PERM_OBS = "obs";

    private static final Set<String> ALL_PERMISSIONS = Set.of(
            PERM_MANAGE, PERM_REVIEW, PERM_MAPPOOL, PERM_QUALIFIER, PERM_BRACKET, PERM_MATCH, PERM_STAFF, PERM_VIEW, PERM_OBS);

    private final TourneyProperties properties;
    private final UserMapper userMapper;
    private final UserService userService;
    private final TournamentStaffRoleMapper staffRoleMapper;
    private final RegistrationMapper registrationMapper;
    private final CoachRegistrationMapper coachRegistrationMapper;
    private final TeamMemberMapper teamMemberMapper;
    private final TeamMapper teamMapper;

    public Optional<AuthUser> currentUser() {
        if (!StpUtil.isLogin()) {
            return Optional.empty();
        }
        try {
            long osuUserId = StpUtil.getLoginIdAsLong();
            return userMapper.findByOsuUserId(osuUserId).map(userService::toAuthUser);
        } catch (Exception ignored) {
            return Optional.empty();
        }
    }

    public AuthUser requireAuthUser() {
        return currentUser().orElseThrow(() -> ApiException.unauthorized("请先登录"));
    }

    public User requireCurrentUser() {
        AuthUser auth = requireAuthUser();
        return userMapper.findByOsuUserId(auth.osuUserId()).orElseThrow(() -> ApiException.unauthorized("请先登录"));
    }

    public boolean isSuperAdmin(long osuUserId) {
        return properties.isSuperAdmin(osuUserId);
    }

    public boolean isSuperAdmin(AuthUser user) {
        return user != null && properties.isSuperAdmin(user.osuUserId());
    }

    public List<StaffRole> staffRoles(long tournamentId, long userId) {
        return staffRoleMapper.findForUser(tournamentId, userId).stream().map(TournamentStaffRole::getRoleName).toList();
    }

    public boolean isStaff(long tournamentId, long userId) {
        return !staffRoleMapper.findForUser(tournamentId, userId).isEmpty();
    }

    public Set<String> rolesFor(long tournamentId, AuthUser user) {
        Set<String> roles = new LinkedHashSet<>();
        if (user == null) {
            return roles;
        }
        if (isSuperAdmin(user)) {
            roles.add("SUPER_ADMIN");
        }
        staffRoles(tournamentId, user.id()).forEach(role -> roles.add(role.name()));
        if (isPlayerInTournament(tournamentId, user.id())) {
            roles.add("PLAYER");
        }
        if (isCoachInTournament(tournamentId, user.id())) {
            roles.add("COACH");
        }
        return roles;
    }

    public boolean isCoachInTournament(long tournamentId, long userId) {
        return coachRegistrationMapper.findByTournamentAndUserId(tournamentId, userId)
                .filter(r -> r.getStatus() == RegistrationStatus.APPROVED)
                .isPresent();
    }

    public boolean isPlayerInTournament(long tournamentId, long userId) {
        boolean approvedSolo = registrationMapper.findByTournamentAndUserId(tournamentId, userId).stream()
                .anyMatch(r -> r.getStatus() == RegistrationStatus.APPROVED);
        if (approvedSolo) {
            return true;
        }
        return teamMemberMapper.findActiveInTournament(tournamentId, userId).stream()
                .anyMatch(m -> teamMapper.findById(m.getTeamId())
                        .map(t -> t.getStatus() == TeamStatus.APPROVED).orElse(false));
    }

    public Set<String> permissionsFor(long tournamentId, AuthUser user) {
        Set<String> permissions = new LinkedHashSet<>();
        if (user == null) {
            return permissions;
        }
        if (isSuperAdmin(user)) {
            permissions.addAll(ALL_PERMISSIONS);
            return permissions;
        }
        Set<StaffRole> roles = EnumSet.noneOf(StaffRole.class);
        staffRoles(tournamentId, user.id()).forEach(roles::add);
        for (StaffRole role : roles) {
            switch (role) {
                case HOST, ADMIN -> permissions.addAll(ALL_PERMISSIONS);
                case MAPPOOLER -> {
                    permissions.add(PERM_MAPPOOL);
                    permissions.add(PERM_VIEW);
                }
                case REFEREE -> {
                    permissions.add(PERM_QUALIFIER);
                    permissions.add(PERM_MATCH);
                    permissions.add(PERM_VIEW);
                }
                case STREAMER, COMMENTATOR -> {
                    permissions.add(PERM_VIEW);
                    permissions.add(PERM_OBS);
                }
            }
        }
        return permissions;
    }

    public boolean hasPermission(long tournamentId, AuthUser user, String permission) {
        return permissionsFor(tournamentId, user).contains(permission);
    }

    public boolean canViewTournament(Tournament tournament, AuthUser user) {
        if (tournament.getStatus() != TournamentStatus.DRAFT) {
            return true;
        }
        if (user == null) {
            return false;
        }
        return isSuperAdmin(user) || isStaff(tournament.getId(), user.id())
                || (tournament.getCreatorUserId() != null && tournament.getCreatorUserId().equals(user.id()));
    }

    public void requireAnyRole(long tournamentId, StaffRole... allowed) {
        AuthUser user = requireAuthUser();
        if (isSuperAdmin(user)) {
            return;
        }
        List<StaffRole> roles = staffRoles(tournamentId, user.id());
        for (StaffRole role : allowed) {
            if (roles.contains(role)) {
                return;
            }
        }
        throw ApiException.forbidden("FORBIDDEN", "没有该赛事的操作权限");
    }

    public void requirePermission(long tournamentId, String permission) {
        AuthUser user = requireAuthUser();
        if (!hasPermission(tournamentId, user, permission)) {
            throw ApiException.forbidden("FORBIDDEN", "没有执行该操作的权限");
        }
    }

    public void requireSuperAdmin() {
        AuthUser user = requireAuthUser();
        if (!isSuperAdmin(user)) {
            throw ApiException.forbidden("FORBIDDEN", "需要系统超级管理员权限");
        }
    }

    public void requireNotArchived(Tournament tournament) {
        if (tournament.getStatus() == TournamentStatus.ARCHIVED) {
            throw ApiException.conflict("TOURNAMENT_ARCHIVED", "赛事已归档，仅可只读查看");
        }
    }

    public List<String> stpPermissions(long osuUserId) {
        if (properties.isSuperAdmin(osuUserId)) {
            return List.of("*");
        }
        Optional<User> user = userMapper.findByOsuUserId(osuUserId);
        if (user.isEmpty()) {
            return List.of();
        }
        List<String> permissions = new ArrayList<>();
        for (TournamentStaffRole role : staffRoleMapper.findByOsuUserId(osuUserId)) {
            for (String permission : permissionsForRole(role.getTournamentId(), role.getRoleName())) {
                permissions.add("tournament:" + role.getTournamentId() + ":" + permission);
            }
        }
        return permissions.stream().distinct().toList();
    }

    public List<String> stpRoles(long osuUserId) {
        List<String> roles = new ArrayList<>();
        roles.add("USER");
        if (properties.isSuperAdmin(osuUserId)) {
            roles.add("SUPER_ADMIN");
        }
        for (TournamentStaffRole role : staffRoleMapper.findByOsuUserId(osuUserId)) {
            roles.add("TOURNAMENT_" + role.getTournamentId() + "_" + role.getRoleName());
        }
        return roles;
    }

    public Set<String> permissionsForRole(long tournamentId, StaffRole role) {
        return permissionsForRole(role);
    }

    private Set<String> permissionsForRole(StaffRole role) {
        return switch (role) {
            case HOST, ADMIN -> ALL_PERMISSIONS;
            case MAPPOOLER -> Set.of(PERM_MAPPOOL, PERM_VIEW);
            case REFEREE -> Set.of(PERM_QUALIFIER, PERM_MATCH, PERM_VIEW);
            case STREAMER, COMMENTATOR -> Set.of(PERM_VIEW, PERM_OBS);
        };
    }
}
