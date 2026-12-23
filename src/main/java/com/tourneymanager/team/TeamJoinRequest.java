package com.tourneymanager.team;

import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Data
@NoArgsConstructor
public class TeamJoinRequest {
    private Long id;
    private Long teamId;
    private Long userId;
    private Long osuUserId;
    private String username;
    private String message;
    private JoinRequestStatus status;
    private Long decidedByUserId;
    private LocalDateTime decidedAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
