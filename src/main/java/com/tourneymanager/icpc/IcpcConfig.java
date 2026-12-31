package com.tourneymanager.icpc;

import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Data
@NoArgsConstructor
public class IcpcConfig {
    private Long id;
    private long revision;
    private long runNumber;
    private Long tournamentId;
    private IcpcStatus status = IcpcStatus.SETUP;
    private LocalDateTime contestStartAt;
    private LocalDateTime contestEndAt;
    private Integer durationMinutes = 180;
    private Integer solversRequired = 2;
    private Long passScoreThreshold = 500_000L;
    private Long penaltyScoreThreshold = 400_000L;
    private Integer wrongAttemptPenaltyMinutes = 15;
    private Integer maxSimultaneousPlayers = 1;
    private Integer freezeMinutesBeforeEnd = 60;
    private Boolean problemsPublished = false;
    private Boolean scoreboardUnfrozen = false;
    private String notes = "";
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
