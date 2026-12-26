package com.tourneymanager.draft;

import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Data
@NoArgsConstructor
public class DraftSession {
    private Long id;
    private Long tournamentId;
    private DraftStatus status;
    private Integer rosterSize;
    private Integer currentPickNumber;
    private LocalDateTime startedAt;
    private LocalDateTime completedAt;
    private LocalDateTime finalizedAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
