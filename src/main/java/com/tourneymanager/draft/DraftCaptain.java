package com.tourneymanager.draft;

import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Data
@NoArgsConstructor
public class DraftCaptain {
    private Long id;
    private Long sessionId;
    private Long tournamentId;
    private Long teamId;
    private Long registrationId;
    private Long coachRegistrationId;
    private Long userId;
    private Long osuUserId;
    private String username;
    private Integer draftOrder;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
