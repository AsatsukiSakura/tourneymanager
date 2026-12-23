package com.tourneymanager.registration;

import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Data
@NoArgsConstructor
public class Entrant {
    private Long id;
    private Long tournamentId;
    private String kind;
    private Long registrationId;
    private Long teamId;
    private Long osuUserId;
    private String displayName;
    private Integer seedValue;
    private String status;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
