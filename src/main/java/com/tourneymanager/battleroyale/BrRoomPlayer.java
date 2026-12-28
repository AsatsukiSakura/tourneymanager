package com.tourneymanager.battleroyale;

import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@NoArgsConstructor
public class BrRoomPlayer {
    private Long id;
    private Long tournamentId;
    private Long roomId;
    private Long entrantId;
    private BigDecimal ppSnapshot;
    private String ppSource;
    private String ppRuleset;
    private LocalDateTime ppCapturedAt;
    private Boolean checkedIn = true;
    private BrPlayerStatus status = BrPlayerStatus.ALIVE;
    private Integer eliminatedInRound;
    private Integer survivedRounds = 0;
    private Integer manualTiebreakOrder;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
