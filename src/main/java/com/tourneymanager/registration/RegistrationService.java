package com.tourneymanager.registration;

import com.tourneymanager.auth.AuthUser;
import com.tourneymanager.auth.TournamentAuthService;
import com.tourneymanager.coach.CoachRegistrationMapper;
import com.tourneymanager.common.ApiException;
import com.tourneymanager.battleroyale.BrRoomMapMapper;
import com.tourneymanager.battleroyale.BrRoomMapper;
import com.tourneymanager.battleroyale.BrRoomPlayerMapper;
import com.tourneymanager.battleroyale.BrRoomStatus;
import com.tourneymanager.common.PageResponse;
import com.tourneymanager.draft.DraftCaptainMapper;
import com.tourneymanager.draft.DraftPickMapper;
import com.tourneymanager.draft.DraftSession;
import com.tourneymanager.draft.DraftSessionMapper;
import com.tourneymanager.draft.DraftStatus;
import com.tourneymanager.tournament.DraftMode;
import com.tourneymanager.tournament.DraftTiming;
import com.tourneymanager.tournament.Tournament;
import com.tourneymanager.tournament.TournamentFormat;
import com.tourneymanager.tournament.TournamentMapper;
import com.tourneymanager.tournament.TournamentService;
import com.tourneymanager.tournament.TournamentStatus;
import com.tourneymanager.user.User;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class RegistrationService {
    private final RegistrationMapper registrationMapper;
    private final EntrantMapper entrantMapper;
    private final BrRoomMapper rooms;
    private final BrRoomPlayerMapper players;
    private final BrRoomMapMapper maps;
    private final TournamentMapper tournamentMapper;
    private final TournamentService tournamentService;
    private final TournamentAuthService auth;
    private final com.tourneymanager.user.UserMapper userMapper;
    private final DraftSessionMapper draftSessionMapper;
    private final DraftCaptainMapper draftCaptainMapper;
    private final DraftPickMapper draftPickMapper;
    private final CoachRegistrationMapper coachRegistrationMapper;

    public record RegisterCommand(Integer rank, Integer badgeCount, String note, Boolean captainVolunteer) {
    }

    public record ReviewCommand(RegistrationStatus status, String note) {
    }

    public record RegistrationView(long id, long tournamentId, long osuUserId, String username, int rank,
                                   int badgeCount, BigDecimal bwsScore, RegistrationStatus status,
                                   boolean captainVolunteer, String playerNote, String reviewNote,
                                   LocalDateTime reviewedAt, Long entrantId, LocalDateTime createdAt,
                                   LocalDateTime updatedAt) {
    }

    public record MyRegistration(RegistrationView registration) {
    }

    @Transactional
    public RegistrationView register(long tournamentId, RegisterCommand command) {
        Tournament tournament = tournamentService.lockTournament(tournamentId);
        User user = auth.requireCurrentUser();
        auth.requireNotArchived(tournament);
        requireIndividualFormat(tournament);
        RegistrationWindow.requireOpen(tournament);
        if (coachRegistrationMapper.findBlocking(tournamentId, user.getId()).isPresent()) {
            throw ApiException.conflict("ROLE_CONFLICT", "你已提交教练报名，同一赛事不能同时报名选手");
        }
        int rank = command.rank() != null ? command.rank()
                : (user.getGlobalRank() != null ? user.getGlobalRank()
                : throwBadRequest("RANK_REQUIRED", "请填写当前 Rank（或先同步 osu! 档案）"));
        if (rank <= 0) {
            throw ApiException.badRequest("INVALID_RANK", "Rank 必须为正整数");
        }
        int badges = command.badgeCount() == null ? 0 : command.badgeCount();
        if (badges < 0 || badges > 20) {
            throw ApiException.badRequest("INVALID_BADGES", "徽章数量需在 0–20 之间");
        }
        String note = command.note() == null ? "" : command.note().trim();
        if (note.length() > 500) {
            throw ApiException.badRequest("INVALID_NOTE", "备注不能超过 500 个字符");
        }
        BigDecimal bws = BwsCalculator.calculate(rank, badges);
        validateRanges(tournament, rank, bws);
        boolean volunteer = tournament.getFormat() == TournamentFormat.TEAM_DRAFT
                && tournament.getDraftMode() != DraftMode.COACH
                && Boolean.TRUE.equals(command.captainVolunteer());

        Registration existing = registrationMapper
                .findByTournamentAndOsuUserId(tournamentId, user.getOsuUserId()).orElse(null);
        Registration saved;
        if (existing == null) {
            saved = new Registration();
            saved.setTournamentId(tournamentId);
            saved.setUserId(user.getId());
            saved.setOsuUserId(user.getOsuUserId());
            saved.setUsername(user.getUsername());
            saved.setRankValue(rank);
            saved.setBadgeCount(badges);
            saved.setBwsScore(bws);
            saved.setStatus(RegistrationStatus.PENDING);
            saved.setCaptainVolunteer(volunteer);
            saved.setPlayerNote(note);
            registrationMapper.insert(saved);
        } else {
            if (existing.getStatus() != RegistrationStatus.REJECTED
                    && existing.getStatus() != RegistrationStatus.WITHDRAWN) {
                throw ApiException.conflict("ALREADY_REGISTERED", "你已提交报名，当前状态：" + existing.getStatus());
            }
            existing.setUsername(user.getUsername());
            existing.setRankValue(rank);
            existing.setBadgeCount(badges);
            existing.setBwsScore(bws);
            existing.setCaptainVolunteer(volunteer);
            existing.setPlayerNote(note);
            requireUpdated(registrationMapper.reapply(existing));
            entrantMapper.findByRegistrationId(tournamentId, existing.getId())
                    .filter(e -> "ACTIVE".equals(e.getStatus()))
                    .ifPresent(e -> deactivate(tournament, e));
            saved = existing;
        }
        return toView(registrationMapper.findById(saved.getId()).orElseThrow(), null);
    }

    public MyRegistration mine(long tournamentId) {
        AuthUser current = auth.requireAuthUser();
        tournamentService.requireVisible(tournamentId);
        return registrationMapper.findByTournamentAndUserId(tournamentId, current.id()).stream()
                .findFirst()
                .map(r -> new MyRegistration(toView(r, findEntrantId(r))))
                .orElse(new MyRegistration(null));
    }

    public PageResponse<RegistrationView> list(long tournamentId, RegistrationStatus status, int page, int size) {
        tournamentService.requireEntity(tournamentId);
        auth.requirePermission(tournamentId, TournamentAuthService.PERM_REVIEW);
        int safePage = Math.max(1, page);
        int safeSize = Math.min(100, Math.max(1, size));
        String statusName = status == null ? null : status.name();
        List<Registration> rows = registrationMapper.findPage(tournamentId, statusName,
                (safePage - 1) * safeSize, safeSize);
        long total = registrationMapper.countPage(tournamentId, statusName);
        return PageResponse.of(rows.stream().map(r -> toView(r, findEntrantId(r))).toList(), safePage, safeSize, total);
    }

    @Transactional
    public RegistrationView review(long tournamentId, long registrationId, ReviewCommand command) {
        Tournament tournament = tournamentService.lockTournament(tournamentId);
        AuthUser reviewer = auth.requireAuthUser();
        auth.requirePermission(tournamentId, TournamentAuthService.PERM_REVIEW);
        auth.requireNotArchived(tournament);
        requireIndividualFormat(tournament);
        if (tournament.getStatus() != TournamentStatus.REGISTRATION
                && tournament.getStatus() != TournamentStatus.QUALIFIERS) {
            throw ApiException.conflict("REVIEW_LOCKED", "赛事当前阶段不允许审核报名");
        }
        if (command.status() == null) {
            throw ApiException.badRequest("INVALID_STATUS", "请选择审核结果");
        }
        Registration reg = registrationMapper.findById(registrationId)
                .filter(r -> r.getTournamentId() == tournamentId)
                .orElseThrow(() -> ApiException.notFound("报名记录不存在"));
        if (!reg.getStatus().allowedReviewTargets().contains(command.status())) {
            throw ApiException.conflict("INVALID_STATUS_TRANSITION",
                    "报名状态不能从 " + reg.getStatus() + " 变更为 " + command.status());
        }
        if (tournament.getFormat() == TournamentFormat.TEAM_DRAFT) {
            DraftSession session = draftSessionMapper.findByTournamentId(tournamentId).orElse(null);
            if (session != null && session.getStatus() == DraftStatus.FINALIZED) {
                throw ApiException.conflict("DRAFT_FINALIZED", "选秀已锁定成队，不能再变更报名状态");
            }
            if (reg.getStatus() == RegistrationStatus.APPROVED && command.status() != RegistrationStatus.APPROVED
                    && isInDraft(tournamentId, reg.getId())) {
                throw ApiException.conflict("PLAYER_IN_DRAFT", "该选手已进入选秀阵容，请先在选秀台移除或撤销后再操作");
            }
        }
        String note = command.note() == null ? "" : command.note().trim();
        if (note.length() > 500) {
            throw ApiException.badRequest("INVALID_NOTE", "审核备注不能超过 500 个字符");
        }
        RegistrationStatus previous = reg.getStatus();
        reg.setStatus(command.status());
        reg.setReviewNote(note);
        reg.setReviewedByUserId(reviewer.id());
        requireUpdated(registrationMapper.review(reg, previous));
        syncEntrant(tournament, reg);
        return toView(registrationMapper.findById(registrationId).orElseThrow(), findEntrantId(reg));
    }

    @Transactional
    public RegistrationView withdrawMine(long tournamentId) {
        Tournament tournament = tournamentService.lockTournament(tournamentId);
        User user = auth.requireCurrentUser();
        auth.requireNotArchived(tournament);
        if (tournament.getStatus() != TournamentStatus.REGISTRATION
                && tournament.getStatus() != TournamentStatus.QUALIFIERS) {
            throw ApiException.conflict("WITHDRAW_LOCKED", "赛事当前阶段不允许退赛");
        }
        Registration reg = registrationMapper.findByTournamentAndOsuUserId(tournamentId, user.getOsuUserId())
                .orElseThrow(() -> ApiException.notFound("报名记录不存在"));
        if (reg.getStatus() == RegistrationStatus.REJECTED || reg.getStatus() == RegistrationStatus.WITHDRAWN) {
            throw ApiException.conflict("INVALID_STATUS_TRANSITION", "当前报名状态不能退赛");
        }
        if (tournament.getFormat() == TournamentFormat.TEAM_DRAFT) {
            DraftSession session = draftSessionMapper.findByTournamentId(tournamentId).orElse(null);
            if ((session != null && session.getStatus() == DraftStatus.FINALIZED)
                    || isInDraft(tournamentId, reg.getId())) {
                throw ApiException.conflict("WITHDRAW_LOCKED", "你已进入选秀阵容或选秀已锁定，无法自行退赛，请联系主办方");
            }
        }
        requireUpdated(registrationMapper.withdraw(reg.getId(), reg.getStatus()));
        entrantMapper.findByRegistrationId(tournamentId, reg.getId())
                .filter(e -> "ACTIVE".equals(e.getStatus()))
                .ifPresent(e -> deactivate(tournament, e));
        return toView(registrationMapper.findById(reg.getId()).orElseThrow(), findEntrantId(reg));
    }

    private static void requireUpdated(int affected) {
        if (affected != 1) {
            throw ApiException.conflict("REGISTRATION_CHANGED", "报名状态已变更，请刷新后重试");
        }
    }

    private boolean isInDraft(long tournamentId, long registrationId) {
        return draftCaptainMapper.findByTournamentAndRegistration(tournamentId, registrationId).isPresent()
                || draftPickMapper.findByTournamentAndRegistration(tournamentId, registrationId).isPresent();
    }

    private void syncEntrant(Tournament tournament, Registration reg) {
        boolean shouldCreatePlayerEntrant = tournament.getFormat() == TournamentFormat.SOLO_1V1
                || tournament.getFormat() == TournamentFormat.BATTLE_ROYALE
                || (tournament.getFormat() == TournamentFormat.TEAM_DRAFT
                && tournament.getDraftTiming() == DraftTiming.AFTER_QUALIFIERS);
        Entrant entrant = entrantMapper.findByRegistrationId(reg.getTournamentId(), reg.getId()).orElse(null);
        if (reg.getStatus() == RegistrationStatus.APPROVED) {
            if (!shouldCreatePlayerEntrant) {
                return;
            }
            if (entrant == null || !"ACTIVE".equals(entrant.getStatus())) {
                tournamentService.invalidateSeeding(tournament);
            }
            if (entrant == null) {
                entrant = new Entrant();
                entrant.setTournamentId(reg.getTournamentId());
                entrant.setKind("PLAYER");
                entrant.setRegistrationId(reg.getId());
                entrant.setOsuUserId(reg.getOsuUserId());
                entrant.setDisplayName(reg.getUsername());
                entrant.setStatus("ACTIVE");
                entrantMapper.insert(entrant);
            } else {
                entrantMapper.updateStatusAndName(entrant.getId(), reg.getUsername(), "ACTIVE");
            }
        } else if (entrant != null && "ACTIVE".equals(entrant.getStatus())) {
            deactivate(tournament, entrant);
        }
    }

    private void deactivate(Tournament tournament, Entrant entrant) {
        if (tournament.getFormat() == TournamentFormat.BATTLE_ROYALE) {
            players.findByTournamentAndEntrant(tournament.getId(), entrant.getId()).ifPresent(player -> {
                var room = rooms.findByIdForUpdate(player.getRoomId()).orElseThrow();
                if (room.getStatus() != BrRoomStatus.SETUP) {
                    throw ApiException.conflict("ROOM_IN_PROGRESS", "房间已开赛，不能撤销参赛资格");
                }
                maps.withdrawPick(room.getId(), entrant.getId());
                players.delete(room.getId(), entrant.getId());
            });
        }
        tournamentService.invalidateSeeding(tournament);
        entrantMapper.updateStatusAndName(entrant.getId(), entrant.getDisplayName(), "WITHDRAWN");
    }

    private Long findEntrantId(Registration reg) {
        return entrantMapper.findByRegistrationId(reg.getTournamentId(), reg.getId())
                .map(Entrant::getId).orElse(null);
    }

    public RegistrationView toView(Registration r, Long entrantId) {
        return new RegistrationView(r.getId(), r.getTournamentId(), r.getOsuUserId(), r.getUsername(),
                r.getRankValue(), r.getBadgeCount(), r.getBwsScore(), r.getStatus(),
                Boolean.TRUE.equals(r.getCaptainVolunteer()), r.getPlayerNote(),
                r.getReviewNote(), r.getReviewedAt(), entrantId, r.getCreatedAt(), r.getUpdatedAt());
    }

    private static void requireIndividualFormat(Tournament tournament) {
        if (tournament.getFormat() == TournamentFormat.TEAM_PREMADE
                || tournament.getFormat() == TournamentFormat.ICPC) {
            throw ApiException.conflict("FORMAT_MISMATCH", "该赛事为自由组队战队赛，请通过队伍报名");
        }
    }

    private static void validateRanges(Tournament tournament, int rank, BigDecimal bws) {
        if (tournament.getMinRank() != null && rank < tournament.getMinRank()
                || tournament.getMaxRank() != null && rank > tournament.getMaxRank()) {
            throw ApiException.badRequest("RANK_OUT_OF_RANGE", "当前 Rank 不在赛事要求的区间内");
        }
        if (tournament.getMinBws() != null && bws.compareTo(tournament.getMinBws()) < 0
                || tournament.getMaxBws() != null && bws.compareTo(tournament.getMaxBws()) > 0) {
            throw ApiException.badRequest("BWS_OUT_OF_RANGE", "当前 BWS 不在赛事要求的区间内");
        }
    }

    private static <T> T throwBadRequest(String code, String message) {
        throw ApiException.badRequest(code, message);
    }
}
