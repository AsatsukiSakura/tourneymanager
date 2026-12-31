package com.tourneymanager.tournament;

import com.tourneymanager.auth.AuthUser;
import com.tourneymanager.auth.TournamentAuthService;
import com.tourneymanager.common.ApiException;
import com.tourneymanager.common.PageResponse;
import com.tourneymanager.draft.DraftSessionMapper;
import com.tourneymanager.draft.DraftStatus;
import com.tourneymanager.registration.EntrantMapper;
import com.tourneymanager.registration.RegistrationMapper;
import com.tourneymanager.team.TeamMapper;
import com.tourneymanager.user.User;
import com.tourneymanager.user.UserMapper;
import com.tourneymanager.user.UserService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class TournamentService {
    private static final Map<String, String> SORTS = Map.of(
            "createdAt", "created_at",
            "startDate", "start_date",
            "name", "name"
    );

    private final TournamentMapper tournamentMapper;
    private final DraftSessionMapper draftSessionMapper;
    private final TournamentStaffRoleMapper staffRoleMapper;
    private final UserMapper userMapper;
    private final UserService userService;
    private final RegistrationMapper registrationMapper;
    private final TeamMapper teamMapper;
    private final EntrantMapper entrantMapper;
    private final com.tourneymanager.icpc.IcpcConfigMapper icpcConfigMapper;
    private final TournamentAuthService auth;
    private final com.tourneymanager.bracket.BracketMatchMapper bracketMatchMapper;

    @Transactional(propagation = Propagation.MANDATORY)
    public Tournament lockQualifierTournament(long sessionId) {
        return tournamentMapper.lockBySessionId(sessionId).orElseThrow(() -> ApiException.notFound("资格赛场次不存在"));
    }

    /** Call under the tournament lock, in the same transaction as the input change. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void invalidateSeeding(Tournament tournament) {
        long id = tournament.getId();
        if (tournament.isSeedingStale() || entrantMapper.countSeeded(id) == 0) return;
        if (tournament.getStatus() != TournamentStatus.QUALIFIERS
                || (tournament.getDraftTiming() == DraftTiming.AFTER_QUALIFIERS
                    && draftSessionMapper.findByTournamentId(id).filter(s -> s.getStatus() == DraftStatus.FINALIZED).isPresent())) {
            throw ApiException.conflict("SEEDING_LOCKED", "种子已锁定，不能再变更资格赛计分输入");
        }
        entrantMapper.clearSeeds(id);
        tournamentMapper.markSeedsStale(id);
    }

    public void requireCurrentSeeding(Tournament tournament) {
        if (tournament.isSeedingStale()) {
            throw ApiException.conflict("SEEDING_STALE", "资格赛计分输入已变化，请重新生成种子");
        }
    }

    public PageResponse<TournamentSummary> list(int page, int size, TournamentStatus status, Ruleset ruleset,
                                                TournamentFormat format, String q, boolean mine, String sort) {
        int safePage = Math.max(1, page);
        int safeSize = Math.min(50, Math.max(1, size));
        AuthUser user = auth.currentUser().orElse(null);
        boolean publicOnly;
        Long mineUserId;
        if (mine) {
            AuthUser required = auth.requireAuthUser();
            user = required;
            publicOnly = false;
            mineUserId = auth.isSuperAdmin(required) ? null : required.id();
        } else {
            publicOnly = true;
            mineUserId = null;
        }
        String orderBy = resolveSort(sort);
        int offset = (safePage - 1) * safeSize;
        String query = q == null ? null : q.trim();
        String statusName = status == null ? null : status.name();
        String rulesetName = ruleset == null ? null : ruleset.name();
        String formatName = format == null ? null : format.name();
        List<Tournament> rows = tournamentMapper.findPage(publicOnly, mineUserId, statusName, rulesetName,
                formatName, query, orderBy, offset, safeSize);
        long total = tournamentMapper.countPage(publicOnly, mineUserId, statusName, rulesetName, formatName, query);
        Map<Long, TournamentMapper.PageStats> stats = rows.isEmpty() ? Map.of()
                : tournamentMapper.pageStats(rows.stream().map(Tournament::getId).toList());
        List<TournamentSummary> items = rows.stream().map(t -> toSummary(t, stats.get(t.getId()))).toList();
        return PageResponse.of(items, safePage, safeSize, total);
    }

    public Tournament requireEntity(long id) {
        return tournamentMapper.findById(id).orElseThrow(() -> ApiException.notFound("赛事不存在"));
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Tournament lockTournament(long id) {
        return tournamentMapper.findByIdForUpdate(id).orElseThrow(() -> ApiException.notFound("赛事不存在"));
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Tournament lockTeamTournament(long teamId) {
        return tournamentMapper.lockByTeamId(teamId).orElseThrow(() -> ApiException.notFound("队伍不存在"));
    }

    public TournamentDetail getDetail(long id) {
        Tournament tournament = requireEntity(id);
        AuthUser user = auth.currentUser().orElse(null);
        if (!auth.canViewTournament(tournament, user)) {
            throw ApiException.notFound("赛事不存在");
        }
        return toDetail(tournament, user);
    }

    /** Internal lookup that also enforces draft visibility for a viewer. */
    public Tournament requireVisible(long id) {
        Tournament tournament = requireEntity(id);
        AuthUser user = auth.currentUser().orElse(null);
        if (!auth.canViewTournament(tournament, user)) {
            throw ApiException.notFound("赛事不存在");
        }
        return tournament;
    }

    @Transactional
    public TournamentDetail create(CreateCommand command) {
        AuthUser current = auth.requireAuthUser();
        User creator = userMapper.findById(current.id()).orElseThrow(() -> ApiException.unauthorized("请先登录"));
        Tournament tournament = new Tournament();
        applyConfig(tournament, command, true);
        tournament.setStatus(TournamentStatus.DRAFT);
        tournament.setCreatorUserId(creator.getId());
        tournamentMapper.insert(tournament);

        TournamentStaffRole host = new TournamentStaffRole();
        host.setTournamentId(tournament.getId());
        host.setUserId(creator.getId());
        host.setRoleName(StaffRole.HOST);
        host.setAssignedByUserId(creator.getId());
        staffRoleMapper.insert(host);
        return toDetail(requireEntity(tournament.getId()), current);
    }

    @Transactional
    public TournamentDetail update(long id, CreateCommand command) {
        Tournament existing = lockTournament(id);
        auth.requirePermission(id, TournamentAuthService.PERM_MANAGE);
        auth.requireNotArchived(existing);
        Tournament candidate = new Tournament();
        candidate.setId(existing.getId());
        candidate.setCreatorUserId(existing.getCreatorUserId());
        candidate.setStatus(existing.getStatus());
        candidate.setCreatedAt(existing.getCreatedAt());
        applyConfig(candidate, command, false);

        if (candidate.getFormat() != existing.getFormat()) {
            if (existing.getStatus() != TournamentStatus.DRAFT) {
                throw ApiException.conflict("FORMAT_LOCKED", "赛事已开始，不能修改赛制类型");
            }
            if (registrationMapper.countByTournament(id) > 0 || teamMapper.countPage(id, null) > 0) {
                throw ApiException.conflict("FORMAT_LOCKED", "已存在报名或队伍，不能修改赛制类型");
            }
        }
        if (existing.getFormat() == TournamentFormat.TEAM_DRAFT
                && candidate.getFormat() == TournamentFormat.TEAM_DRAFT
                && candidate.getDraftTiming() != existing.getDraftTiming()
                && existing.getStatus() != TournamentStatus.DRAFT) {
            throw ApiException.conflict("DRAFT_TIMING_LOCKED", "赛事已开始，不能修改选秀时机");
        }
        if (existing.getFormat() == TournamentFormat.TEAM_DRAFT
                && candidate.getFormat() == TournamentFormat.TEAM_DRAFT
                && candidate.getDraftMode() != existing.getDraftMode()
                && existing.getStatus() != TournamentStatus.DRAFT) {
            throw ApiException.conflict("DRAFT_MODE_LOCKED", "赛事已开始，不能修改选秀模式");
        }
        if (existing.getFormat() == candidate.getFormat()
                && Boolean.TRUE.equals(existing.getCoachEnabled()) != Boolean.TRUE.equals(candidate.getCoachEnabled())
                && existing.getStatus() != TournamentStatus.DRAFT) {
            throw ApiException.conflict("COACH_CONFIG_LOCKED", "赛事已开始，不能修改教练启用状态");
        }
        if (candidate.getRuleset() != existing.getRuleset() && existing.getStatus() != TournamentStatus.DRAFT) {
            throw ApiException.conflict("RULESET_LOCKED", "赛事已开始，不能修改游戏模式");
        }
        if (candidate.getPrelimFormat() != existing.getPrelimFormat()) {
            if (existing.getStatus() != TournamentStatus.DRAFT || bracketMatchMapper.countByTournament(id) > 0) {
                throw ApiException.conflict("PRELIM_FORMAT_LOCKED", "赛事已开始或已有赛程，不能修改前置赛制");
            }
        }
        if (candidate.getBracketType() != existing.getBracketType()) {
            if (bracketMatchMapper.countKnockoutByTournament(id) > 0) {
                throw ApiException.conflict("BRACKET_LOCKED", "对阵已生成，不能修改淘汰赛类型");
            }
        }
        if (!Boolean.valueOf(Boolean.TRUE.equals(candidate.getGrandFinalResetEnabled()))
                .equals(Boolean.TRUE.equals(existing.getGrandFinalResetEnabled()))) {
            if (bracketMatchMapper.countKnockoutPlayed(id) > 0) {
                throw ApiException.conflict("BRACKET_IN_PROGRESS", "淘汰赛已开赛，不能修改总决赛重置规则");
            }
        }
        if (candidate.getSeedingMethod() != existing.getSeedingMethod()) {
            invalidateSeeding(existing);
        }
        tournamentMapper.update(candidate);
        return toDetail(requireEntity(id), auth.currentUser().orElse(null));
    }

    @Transactional
    public TournamentDetail transition(long id, TournamentStatus target) {
        Tournament existing = lockTournament(id);
        auth.requirePermission(id, TournamentAuthService.PERM_MANAGE);
        if (target == null) {
            throw ApiException.badRequest("INVALID_STATUS", "请选择目标状态");
        }
        if (!existing.getStatus().allowedNext().contains(target)) {
            throw ApiException.conflict("INVALID_STATUS_TRANSITION",
                    "赛事状态不能从 " + existing.getStatus() + " 变更为 " + target);
        }
        if (target == TournamentStatus.BRACKET) requireCurrentSeeding(existing);
        if (target == TournamentStatus.BRACKET && existing.getFormat() == TournamentFormat.TEAM_DRAFT
                && existing.getDraftTiming() != DraftTiming.AFTER_QUALIFIERS
                && draftSessionMapper.findByTournamentId(id)
                        .filter(session -> session.getStatus() == DraftStatus.FINALIZED).isEmpty()) {
            throw ApiException.conflict("DRAFT_NOT_FINALIZED", "请先锁定选秀队伍，再进入淘汰赛阶段");
        }
        if (tournamentMapper.updateStatus(id, existing.getStatus(), target) != 1) {
            throw ApiException.conflict("INVALID_STATUS_TRANSITION", "赛事状态已变更，请刷新后重试");
        }
        return toDetail(requireEntity(id), auth.currentUser().orElse(null));
    }

    public List<StaffView> staff(long id) {
        Tournament tournament = requireVisible(id);
        return staffRoleMapper.findByTournamentId(tournament.getId()).stream()
                .map(role -> {
                    User user = userMapper.findById(role.getUserId()).orElse(null);
                    return new StaffView(role.getId(), role.getRoleName(), user == null ? null : user.getOsuUserId(),
                            user == null ? "(未知用户)" : user.getUsername(), role.getCreatedAt());
                })
                .sorted(Comparator.comparingInt((StaffView s) -> roleRank(s.role())))
                .toList();
    }

    @Transactional
    public StaffView addStaff(long id, long osuUserId, String username, StaffRole role) {
        Tournament tournament = requireEntity(id);
        AuthUser current = auth.requireAuthUser();
        auth.requirePermission(id, TournamentAuthService.PERM_STAFF);
        auth.requireNotArchived(tournament);
        if (role == null) {
            throw ApiException.badRequest("INVALID_ROLE", "请选择 Staff 角色");
        }
        if (role == StaffRole.HOST && !canManageHost(id, current)) {
            throw ApiException.forbidden("FORBIDDEN", "只有 HOST 或超级管理员可以授予 HOST 角色");
        }
        User target = userService.ensureUser(osuUserId, username);
        boolean duplicate = staffRoleMapper.findForUser(id, target.getId()).stream()
                .anyMatch(r -> r.getRoleName() == role);
        if (duplicate) {
            throw ApiException.conflict("STAFF_ROLE_EXISTS", "该用户已拥有此角色");
        }
        TournamentStaffRole staffRole = new TournamentStaffRole();
        staffRole.setTournamentId(id);
        staffRole.setUserId(target.getId());
        staffRole.setRoleName(role);
        staffRole.setAssignedByUserId(current.id());
        staffRoleMapper.insert(staffRole);
        return findStaffView(id, staffRole.getId());
    }

    @Transactional
    public void removeStaff(long id, long staffRoleId) {
        Tournament tournament = requireEntity(id);
        AuthUser current = auth.requireAuthUser();
        auth.requirePermission(id, TournamentAuthService.PERM_STAFF);
        auth.requireNotArchived(tournament);
        TournamentStaffRole role = staffRoleMapper.findById(staffRoleId)
                .filter(r -> r.getTournamentId() == id)
                .orElseThrow(() -> ApiException.notFound("Staff 角色不存在"));
        if (role.getRoleName() == StaffRole.HOST) {
            if (!canManageHost(id, current)) {
                throw ApiException.forbidden("FORBIDDEN", "只有 HOST 或超级管理员可以移除 HOST 角色");
            }
            if (staffRoleMapper.countByRole(id, StaffRole.HOST.name()) <= 1) {
                throw ApiException.conflict("LAST_HOST", "不能移除赛事的最后一位 HOST");
            }
        }
        staffRoleMapper.delete(staffRoleId, id);
    }

    public TournamentDetail toDetail(Tournament t, AuthUser user) {
        User creator = t.getCreatorUserId() == null ? null : userMapper.findById(t.getCreatorUserId()).orElse(null);
        long entrantCount = entrantMapper.countActive(t.getId());
        long registrationCount = registrationMapper.countByTournament(t.getId());
        long approvedTeamCount = teamMapper.countPage(t.getId(), "APPROVED");
        Set<String> roles = auth.rolesFor(t.getId(), user);
        Set<String> permissions = auth.permissionsFor(t.getId(), user);
        CreatorView creatorView = creator == null ? null
                : new CreatorView(creator.getOsuUserId(), creator.getUsername(), creator.getAvatarUrl());
        return new TournamentDetail(t.getId(), t.getName(), t.getRuleset(), t.getFormat(), t.getDraftTiming(),
                t.getDraftMode(), Boolean.TRUE.equals(t.getCoachEnabled()),
                t.getStatus(), t.getStartDate(), t.getDescription(), t.getRegistrationOpensAt(), t.getRegistrationClosesAt(),
                t.getMinRank(), t.getMaxRank(), t.getMinBws(), t.getMaxBws(), t.getTeamMinSize(), t.getTeamMaxSize(),
                t.getSeedingMethod(), t.getPrelimFormat() == null ? PrelimFormat.NONE : t.getPrelimFormat(),
                t.getBracketType(), Boolean.TRUE.equals(t.getGrandFinalResetEnabled()), creatorView, entrantCount, registrationCount,
                approvedTeamCount, List.copyOf(roles), List.copyOf(permissions), t.isSeedingStale(),
                t.getFormat() == TournamentFormat.TEAM_DRAFT && draftSessionMapper.findByTournamentId(t.getId())
                        .filter(s -> s.getStatus() == DraftStatus.FINALIZED).isPresent(),
                t.getFormat() == TournamentFormat.ICPC && icpcConfigMapper.findByTournament(t.getId())
                        .filter(cfg -> cfg.getStatus() != com.tourneymanager.icpc.IcpcStatus.SETUP).isPresent(),
                t.getCreatedAt(), t.getUpdatedAt());
    }

    private TournamentSummary toSummary(Tournament t, TournamentMapper.PageStats stats) {
        return new TournamentSummary(t.getId(), t.getName(), t.getRuleset(), t.getFormat(), t.getDraftTiming(),
                t.getDraftMode(), Boolean.TRUE.equals(t.getCoachEnabled()),
                t.getStatus(), t.getStartDate(), t.getDescription(), stats.creator(),
                t.getPrelimFormat() == null ? PrelimFormat.NONE : t.getPrelimFormat(), t.getBracketType(),
                stats.entrants(), stats.registrations(), stats.teams(), t.getCreatedAt());
    }

    private StaffView findStaffView(long tournamentId, long staffRoleId) {
        return staff(tournamentId).stream().filter(s -> s.id() == staffRoleId).findFirst()
                .orElseThrow(() -> ApiException.notFound("Staff 角色不存在"));
    }

    private boolean canManageHost(long tournamentId, AuthUser current) {
        if (auth.isSuperAdmin(current)) {
            return true;
        }
        return auth.staffRoles(tournamentId, current.id()).contains(StaffRole.HOST);
    }

    private static int roleRank(StaffRole role) {
        return switch (role) {
            case HOST -> 0;
            case ADMIN -> 1;
            case MAPPOOLER -> 2;
            case REFEREE -> 3;
            case STREAMER -> 4;
            case COMMENTATOR -> 5;
        };
    }



    private void applyConfig(Tournament t, CreateCommand command, boolean creating) {
        String name = normalize(command.name());
        if (name == null || name.isEmpty()) {
            throw ApiException.badRequest("INVALID_NAME", "请填写赛事名称");
        }
        if (name.length() > 120) {
            throw ApiException.badRequest("INVALID_NAME", "赛事名称不能超过 120 个字符");
        }
        TournamentFormat format = command.format() == null ? TournamentFormat.SOLO_1V1 : command.format();
        if (!format.supported()) {
            throw ApiException.badRequest("UNSUPPORTED_FORMAT", "不支持的赛制类型");
        }
        if (command.ruleset() == null) {
            throw ApiException.badRequest("INVALID_RULESET", "请选择游戏模式");
        }
        String description = command.description() == null ? "" : normalize(command.description());
        if (description.length() > 2000) {
            throw ApiException.badRequest("INVALID_DESCRIPTION", "赛事简介不能超过 2000 个字符");
        }
        validateRanges(command.minRank(), command.maxRank(), command.minBws(), command.maxBws());
        Integer teamMin = null;
        Integer teamMax = null;
        if (format.teamBased()) {
            if (format == TournamentFormat.ICPC) {
                teamMin = command.teamMinSize() == null ? 3 : command.teamMinSize();
                teamMax = command.teamMaxSize() == null ? 3 : command.teamMaxSize();
                if (teamMin < 1 || teamMax < 1 || teamMin > teamMax || teamMax > 16) {
                    throw ApiException.badRequest("INVALID_TEAM_SIZE", "队伍人数需满足 1 ≤ 下限 ≤ 上限 ≤ 16");
                }
            } else {
                teamMin = command.teamMinSize() == null ? 2 : command.teamMinSize();
                teamMax = command.teamMaxSize() == null ? 4 : command.teamMaxSize();
                if (teamMin < 2 || teamMax < 2 || teamMin > teamMax || teamMax > 16) {
                    throw ApiException.badRequest("INVALID_TEAM_SIZE", "队伍人数需满足 2 ≤ 下限 ≤ 上限 ≤ 16");
                }
            }
        }
        DraftTiming draftTiming = format == TournamentFormat.TEAM_DRAFT
                ? (command.draftTiming() == null ? DraftTiming.BEFORE_QUALIFIERS : command.draftTiming())
                : null;
        DraftMode draftMode = format == TournamentFormat.TEAM_DRAFT
                ? (command.draftMode() == null ? DraftMode.CAPTAIN : command.draftMode())
                : null;
        boolean coachEnabled = switch (format) {
            case SOLO_1V1, BATTLE_ROYALE, ICPC -> false;
            case TEAM_PREMADE -> Boolean.TRUE.equals(command.coachEnabled());
            case TEAM_DRAFT -> draftMode == DraftMode.COACH;
        };
        if (command.registrationOpensAt() != null && command.registrationClosesAt() != null
                && !command.registrationOpensAt().isBefore(command.registrationClosesAt())) {
            throw ApiException.badRequest("INVALID_REGISTRATION_WINDOW", "报名开始时间必须早于报名截止时间");
        }
        t.setName(name);
        t.setRuleset(command.ruleset());
        t.setFormat(format);
        t.setDraftTiming(draftTiming);
        t.setDraftMode(draftMode);
        t.setCoachEnabled(coachEnabled);
        t.setStartDate(command.startDate());
        t.setDescription(description);
        t.setRegistrationOpensAt(command.registrationOpensAt());
        t.setRegistrationClosesAt(command.registrationClosesAt());
        t.setMinRank(command.minRank());
        t.setMaxRank(command.maxRank());
        t.setMinBws(command.minBws());
        t.setMaxBws(command.maxBws());
        t.setTeamMinSize(teamMin);
        t.setTeamMaxSize(teamMax);
        PrelimFormat prelimFormat = (format == TournamentFormat.BATTLE_ROYALE || format == TournamentFormat.ICPC)
                ? PrelimFormat.NONE
                : (command.prelimFormat() == null ? PrelimFormat.NONE : command.prelimFormat());
        BracketType bracketType = command.bracketType() == null ? BracketType.SINGLE_ELIMINATION : command.bracketType();
        boolean resetEnabled = command.grandFinalResetEnabled() != null
                ? command.grandFinalResetEnabled()
                : bracketType != BracketType.SPLIT_DOUBLE_ELIMINATION;
        t.setSeedingMethod(command.seedingMethod() == null ? SeedingMethod.Z_SCORE : command.seedingMethod());
        t.setPrelimFormat(prelimFormat);
        t.setBracketType(bracketType);
        t.setGrandFinalResetEnabled(resetEnabled);
    }

    private static void validateRanges(Integer minRank, Integer maxRank, BigDecimal minBws, BigDecimal maxBws) {
        if ((minRank != null && minRank <= 0) || (maxRank != null && maxRank <= 0)) {
            throw ApiException.badRequest("INVALID_RANK_RANGE", "Rank 区间必须为正整数");
        }
        if (minRank != null && maxRank != null && minRank > maxRank) {
            throw ApiException.badRequest("INVALID_RANK_RANGE", "Rank 区间下限不能大于上限");
        }
        if ((minBws != null && minBws.signum() < 0) || (maxBws != null && maxBws.signum() < 0)) {
            throw ApiException.badRequest("INVALID_BWS_RANGE", "BWS 区间不能为负数");
        }
        if (minBws != null && maxBws != null && minBws.compareTo(maxBws) > 0) {
            throw ApiException.badRequest("INVALID_BWS_RANGE", "BWS 区间下限不能大于上限");
        }
    }

    private static String resolveSort(String sort) {
        String raw = sort == null || sort.isBlank() ? "createdAt,desc" : sort.trim();
        String[] parts = raw.split(",", -1);
        if (parts.length > 2 || !SORTS.containsKey(parts[0].trim())
                || (parts.length == 2 && !Set.of("asc", "desc").contains(parts[1].trim().toLowerCase(java.util.Locale.ROOT)))) {
            return "created_at DESC, id DESC";
        }
        String field = SORTS.getOrDefault(parts[0].trim(), "created_at");
        String dir = parts.length > 1 && parts[1].trim().equalsIgnoreCase("asc") ? "ASC" : "DESC";
        return field + " " + dir + ", id DESC";
    }

    private static String normalize(String value) {
        return value == null ? null : value.replaceAll("(?U)^\\s+|\\s+$", "");
    }

    public record CreateCommand(String name, Ruleset ruleset, TournamentFormat format, DraftTiming draftTiming,
                                DraftMode draftMode, Boolean coachEnabled,
                                LocalDate startDate, String description, LocalDateTime registrationOpensAt,
                                LocalDateTime registrationClosesAt, Integer minRank, Integer maxRank,
                                BigDecimal minBws, BigDecimal maxBws, Integer teamMinSize, Integer teamMaxSize,
                                SeedingMethod seedingMethod, PrelimFormat prelimFormat, BracketType bracketType,
                                Boolean grandFinalResetEnabled) {
    }

    public record CreatorView(long osuUserId, String username, String avatarUrl) {
    }

    public record TournamentSummary(long id, String name, Ruleset ruleset, TournamentFormat format,
                                    DraftTiming draftTiming, DraftMode draftMode, boolean coachEnabled,
                                    TournamentStatus status, LocalDate startDate,
                                    String description, String creatorName,
                                    PrelimFormat prelimFormat, BracketType bracketType,
                                    long entrantCount,
                                    long registrationCount, long approvedTeamCount, LocalDateTime createdAt) {
    }

    public record TournamentDetail(long id, String name, Ruleset ruleset, TournamentFormat format,
                                   DraftTiming draftTiming, DraftMode draftMode, boolean coachEnabled,
                                   TournamentStatus status, LocalDate startDate,
                                   String description, LocalDateTime registrationOpensAt,
                                   LocalDateTime registrationClosesAt, Integer minRank, Integer maxRank,
                                   BigDecimal minBws, BigDecimal maxBws, Integer teamMinSize, Integer teamMaxSize,
                                   SeedingMethod seedingMethod, PrelimFormat prelimFormat, BracketType bracketType,
                                   boolean grandFinalResetEnabled, CreatorView creator,
                                   long entrantCount, long registrationCount, long approvedTeamCount,
                                   List<String> myRoles, List<String> myPermissions, boolean seedingStale, boolean draftFinalized, boolean icpcRosterLocked,
                                   LocalDateTime createdAt, LocalDateTime updatedAt) {
    }

    public record StaffView(long id, StaffRole role, Long osuUserId, String username, LocalDateTime createdAt) {
    }
}
