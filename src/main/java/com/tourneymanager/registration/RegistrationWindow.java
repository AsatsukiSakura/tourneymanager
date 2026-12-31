package com.tourneymanager.registration;

import com.tourneymanager.common.ApiException;
import com.tourneymanager.tournament.Tournament;
import com.tourneymanager.tournament.TournamentStatus;

import java.time.LocalDateTime;

public final class RegistrationWindow {
    private RegistrationWindow() {}

    public static void requireOpen(Tournament tournament) {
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
    }
}
