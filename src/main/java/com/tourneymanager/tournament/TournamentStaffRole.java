package com.tourneymanager.tournament;

import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Data
@NoArgsConstructor
public class TournamentStaffRole {
    private Long id;
    private Long tournamentId;
    private Long userId;
    private StaffRole roleName;
    private Long assignedByUserId;
    private LocalDateTime createdAt;
}
