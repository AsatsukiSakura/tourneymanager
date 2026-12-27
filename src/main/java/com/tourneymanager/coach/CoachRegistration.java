package com.tourneymanager.coach;

import com.tourneymanager.registration.RegistrationStatus;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Data
@NoArgsConstructor
public class CoachRegistration {
    private Long id;
    private Long tournamentId;
    private Long userId;
    private Long osuUserId;
    private String username;
    private Integer rankValue;
    private String coachNote;
    private RegistrationStatus status;
    private String reviewNote;
    private Long reviewedByUserId;
    private LocalDateTime reviewedAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
