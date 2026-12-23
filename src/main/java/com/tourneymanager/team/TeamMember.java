package com.tourneymanager.team;

import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@NoArgsConstructor
public class TeamMember {
    private Long id;
    private Long teamId;
    private Long userId;
    private Long osuUserId;
    private String username;
    private Integer rankValue;
    private Integer badgeCount;
    private BigDecimal bwsScore;
    private TeamMemberRole memberRole;
    private TeamMemberStatus status;
    private Long invitedByUserId;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
