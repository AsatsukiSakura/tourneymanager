package com.tourneymanager.prelim;

import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Data
@NoArgsConstructor
public class GroupEntry {
    private Long id;
    private Long tournamentId;
    private String groupCode;
    private Integer slotNumber;
    private Long entrantId;
    private Integer tiebreakOrder;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
