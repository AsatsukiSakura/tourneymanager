package com.tourneymanager.icpc;

import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@NoArgsConstructor
public class IcpcAttempt {
    private Long id;
    private Long tournamentId;
    private Long entrantId;
    private Long problemId;
    private Long playerOsuUserId;
    private String playerUsername;
    private Long score;
    private BigDecimal accuracy;
    private Integer maxCombo;
    private String playedMods = "";
    private Boolean passedMap = true;
    private LocalDateTime attemptedAt;
    private Long mpMatchId;
    private Long mpGameId;
    private Integer simultaneousPlayerCount = 1;
    private IcpcAttemptStatus status = IcpcAttemptStatus.VALID;
    private IcpcAttemptSource source = IcpcAttemptSource.MANUAL;
    private String notes = "";
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
