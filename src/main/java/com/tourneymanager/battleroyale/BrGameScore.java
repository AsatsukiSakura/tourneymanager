package com.tourneymanager.battleroyale;

import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@NoArgsConstructor
public class BrGameScore {
    private Long id;
    private Long gameId;
    private Long entrantId;
    private Long rawScore = 0L;
    private String playedMods = "";
    private Boolean bonusApplied = false;
    private Boolean ezApplied = false;
    private Long adjustedScore = 0L;
    private Integer rankPosition;
    private BigDecimal pointsAwarded = BigDecimal.ZERO;
    private BigDecimal zScore = BigDecimal.ZERO;
    private Boolean disconnected = false;
    private String proofNote = "";
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
