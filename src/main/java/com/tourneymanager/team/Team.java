package com.tourneymanager.team;

import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Data
@NoArgsConstructor
public class Team {
    private Long id;
    private Long tournamentId;
    private String name;
    private String nameKey;
    private String tag;
    private String description;
    private Long captainUserId;
    private Long coachUserId;
    private Long coachRegistrationId;
    private TeamStatus status;
    private String reviewNote;
    private Long reviewedByUserId;
    private LocalDateTime reviewedAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
