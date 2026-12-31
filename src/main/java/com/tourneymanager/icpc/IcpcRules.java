package com.tourneymanager.icpc;

import com.tourneymanager.common.ApiException;
import com.tourneymanager.icpc.IcpcService.ConfigCommand;
import com.tourneymanager.tournament.Tournament;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Objects;

final class IcpcRules {
    private IcpcRules() {}

    // The schema stores whole seconds. Never let a JDBC driver round into a later minute or freeze phase.
    static LocalDateTime contestTime(LocalDateTime time) {
        return time == null ? null : time.withNano(0);
    }

    static boolean hasLockedRuleChanges(IcpcConfig cfg, ConfigCommand cmd) {
        return (cmd.isStartProvided() && !Objects.equals(cmd.getContestStartAt(), cfg.getContestStartAt()))
                || (cmd.isEndProvided() && !Objects.equals(cmd.getContestEndAt(), cfg.getContestEndAt()))
                || (cmd.getDurationMinutes() != null && !cmd.getDurationMinutes().equals(cfg.getDurationMinutes()))
                || (cmd.getSolversRequired() != null && !cmd.getSolversRequired().equals(cfg.getSolversRequired()))
                || (cmd.getPassScoreThreshold() != null && !cmd.getPassScoreThreshold().equals(cfg.getPassScoreThreshold()))
                || (cmd.getPenaltyScoreThreshold() != null && !cmd.getPenaltyScoreThreshold().equals(cfg.getPenaltyScoreThreshold()))
                || (cmd.getWrongAttemptPenaltyMinutes() != null && !cmd.getWrongAttemptPenaltyMinutes().equals(cfg.getWrongAttemptPenaltyMinutes()))
                || (cmd.getMaxSimultaneousPlayers() != null && !cmd.getMaxSimultaneousPlayers().equals(cfg.getMaxSimultaneousPlayers()));
    }

    static void validateConfig(Tournament t, IcpcConfig cfg) {
        int maxTeamSize = t.getTeamMaxSize() == null ? 3 : t.getTeamMaxSize();
        if (cfg.getDurationMinutes() < 10 || cfg.getDurationMinutes() > 1440) {
            throw ApiException.badRequest("INVALID_CONFIG", "比赛时长须在 10–1440 分钟之间");
        }
        if (cfg.getSolversRequired() < 1 || cfg.getSolversRequired() > maxTeamSize) {
            throw ApiException.badRequest("INVALID_CONFIG", "每图需过人数须在 1–" + maxTeamSize + " 之间");
        }
        if (cfg.getPassScoreThreshold() < 1 || cfg.getPassScoreThreshold() > 10_000_000L) {
            throw ApiException.badRequest("INVALID_CONFIG", "过图分数线须在 1–10,000,000 之间");
        }
        if (cfg.getPenaltyScoreThreshold() < 0 || cfg.getPenaltyScoreThreshold() > cfg.getPassScoreThreshold()) {
            throw ApiException.badRequest("INVALID_CONFIG", "罚时阈值须满足 0 ≤ 罚时线 ≤ 过图线");
        }
        if (cfg.getWrongAttemptPenaltyMinutes() < 0 || cfg.getWrongAttemptPenaltyMinutes() > 180) {
            throw ApiException.badRequest("INVALID_CONFIG", "每次失败罚时须在 0–180 分钟之间");
        }
        if (cfg.getMaxSimultaneousPlayers() < 1 || cfg.getMaxSimultaneousPlayers() > 16) {
            throw ApiException.badRequest("INVALID_CONFIG", "同局最大上机人数须在 1–16 之间");
        }
        Duration window = cfg.getContestStartAt() != null && cfg.getContestEndAt() != null
                ? Duration.between(cfg.getContestStartAt(), cfg.getContestEndAt())
                : Duration.ofMinutes(cfg.getDurationMinutes());
        if (window.compareTo(Duration.ofMinutes(10)) < 0 || window.compareTo(Duration.ofDays(1)) > 0) {
            throw ApiException.badRequest("INVALID_CONFIG", "实际比赛窗口须在 10–1440 分钟之间");
        }
        if (cfg.getFreezeMinutesBeforeEnd() < 0 || cfg.getFreezeMinutesBeforeEnd() > window.toMinutes()) {
            throw ApiException.badRequest("INVALID_CONFIG", "封榜时长须在 0–比赛总时长之间");
        }
    }

    static void validateAttempt(IcpcService.RecordAttemptCommand cmd, LocalDateTime now) {
        if (cmd.score() == null || cmd.score() < 0) {
            throw ApiException.badRequest("INVALID_SCORE", "请填写非负分数");
        }
        if (cmd.accuracy() != null && (cmd.accuracy().signum() < 0
                || cmd.accuracy().compareTo(BigDecimal.valueOf(100)) > 0)) {
            throw ApiException.badRequest("INVALID_ACCURACY", "准确率须在 0–100 之间");
        }
        if (cmd.maxCombo() != null && cmd.maxCombo() < 0) {
            throw ApiException.badRequest("INVALID_COMBO", "最大连击不能为负数");
        }
        if (cmd.attemptedAt() != null && cmd.attemptedAt().isAfter(now)) {
            throw ApiException.badRequest("FUTURE_ATTEMPT", "不能提前录入未来成绩");
        }
    }
}
