package com.tourneymanager.prelim;

import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Data
@NoArgsConstructor
public class SwissStageConfig {
    private Long id;
    private Long tournamentId;
    private PrelimStageStatus status;
    private SwissMode mode;
    private Integer totalRounds;
    private Integer winsToAdvance;
    private Integer lossesToEliminate;
    private Integer bestOf;
    private Integer advanceWbCount;
    private Integer advanceLbCount;
    private Integer pool1UntilRound;
    private Integer currentRound;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
