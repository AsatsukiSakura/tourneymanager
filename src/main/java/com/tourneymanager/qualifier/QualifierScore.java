package com.tourneymanager.qualifier;

import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@NoArgsConstructor
public class QualifierScore {
    private Long id;
    private Long tournamentId;
    private Long stageId;
    private Long sessionId;
    private Long entrantId;
    private Long slotId;
    private Long scoreValue;
    private BigDecimal accuracy;
    private Integer maxCombo;
    private String mods;
    private Integer gameIndex;
    private String source;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
