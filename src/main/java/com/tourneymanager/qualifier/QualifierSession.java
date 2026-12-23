package com.tourneymanager.qualifier;

import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Data
@NoArgsConstructor
public class QualifierSession {
    private Long id;
    private Long tournamentId;
    private Long stageId;
    private String name;
    private String mpLink;
    private Long mpMatchId;
    private QualifierSessionStatus status;
    private LocalDateTime playedAt;
    private Long createdByUserId;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
