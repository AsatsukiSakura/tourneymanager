package com.tourneymanager.prelim;

import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Data
@NoArgsConstructor
public class GroupStageConfig {
    private Long id;
    private Long tournamentId;
    private PrelimStageStatus status;
    private Integer groupCount;
    private Integer bestOf;
    private Integer winPoints;
    private Integer closeWinPoints;
    private Integer closeLossPoints;
    private Integer lossPoints;
    private Integer advanceWbPerGroup;
    private Integer advanceLbPerGroup;
    private DualMappoolMode dualMappoolMode;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
