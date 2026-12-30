package com.tourneymanager.icpc;

import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Data
@NoArgsConstructor
public class IcpcTeamRoom {
    private Long id;
    private Long tournamentId;
    private Long entrantId;
    private String mpLink;
    private Long mpMatchId;
    private LocalDateTime lastImportedAt;
    private String lastImportNote = "";
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
