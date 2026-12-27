package com.tourneymanager.prelim;

import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Data
@NoArgsConstructor
public class SwissEntry {
    private Long id;
    private Long tournamentId;
    private Long entrantId;
    private Integer initialSeed;
    private Integer tiebreakOrder;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
