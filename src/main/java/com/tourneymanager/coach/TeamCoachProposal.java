package com.tourneymanager.coach;

import com.tourneymanager.team.JoinRequestStatus;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Data
@NoArgsConstructor
public class TeamCoachProposal {
    private Long id;
    private Long tournamentId;
    private Long teamId;
    private Long coachRegistrationId;
    private Long coachUserId;
    private Long coachOsuUserId;
    private String coachUsername;
    private CoachProposalDirection direction;
    private Long initiatedByUserId;
    private String message;
    private JoinRequestStatus status;
    private Long decidedByUserId;
    private LocalDateTime decidedAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
