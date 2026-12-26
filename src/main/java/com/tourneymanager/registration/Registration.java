package com.tourneymanager.registration;

import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@NoArgsConstructor
public class Registration {
    private Long id;
    private Long tournamentId;
    private Long userId;
    private Long osuUserId;
    private String username;
    private Integer rankValue;
    private Integer badgeCount;
    private BigDecimal bwsScore;
    private RegistrationStatus status;
    private Boolean captainVolunteer;
    private String playerNote;
    private String reviewNote;
    private Long reviewedByUserId;
    private LocalDateTime reviewedAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
