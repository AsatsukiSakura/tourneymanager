package com.tourneymanager.draft;

import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Data
@NoArgsConstructor
public class DraftPick {
    private Long id;
    private Long sessionId;
    private Long tournamentId;
    private Integer pickNumber;
    private Integer roundNumber;
    private Integer pickInRound;
    private Long teamId;
    private Long captainUserId;
    private Long registrationId;
    private Long pickedUserId;
    private Long pickedOsuUserId;
    private String pickedUsername;
    private Long pickedByUserId;
    private Boolean staffOverride;
    private LocalDateTime createdAt;
}
