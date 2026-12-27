package com.tourneymanager.battleroyale;

import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@NoArgsConstructor
public class BrConfig {
    private Long id;
    private Long tournamentId;
    private BrScoringFormula scoringFormula = BrScoringFormula.MP5_2026;
    private BrFlowPreset flowPreset = BrFlowPreset.SUMMER_2026;
    private Boolean ensureFixedMapPerRound = true;
    private Boolean finaleFixedMapLast = true;
    private BigDecimal bonusMultiplier = new BigDecimal("1.50");
    private BigDecimal ezMultiplier = new BigDecimal("1.50");
    private Integer maxPp = 6000;
    private BigDecimal maxStarRating = new BigDecimal("6.50");
    private Integer maxLengthSeconds = 300;
    private BigDecimal minAr = new BigDecimal("8.00");
    private BigDecimal maxAr = new BigDecimal("10.20");
    private BigDecimal maxCs = new BigDecimal("7.00");
    private Integer lotteryMinRound = 3;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
