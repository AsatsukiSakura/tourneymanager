package com.tourneymanager.bracket;

import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Data
@NoArgsConstructor
public class BracketMatch {
    private Long id;
    private Long tournamentId;
    private Long stageId;
    private BracketSection section;
    private String groupCode;
    private String swissBucket;
    private Integer roundNumber;
    private String roundName;
    private Integer matchNumber;
    private Integer bestOf;
    private Long entrant1Id;
    private Long entrant2Id;
    private Boolean slot1Bye;
    private Boolean slot2Bye;
    private Integer entrant1Score;
    private Integer entrant2Score;
    private Long winnerEntrantId;
    private MatchStatus status;
    private LocalDateTime scheduledAt;
    private LocalDateTime startedAt;
    private LocalDateTime completedAt;
    private String mpLink;
    private String notes;
    private Long nextMatchId;
    private Integer nextMatchSlot;
    private Long loserNextMatchId;
    private Integer loserNextMatchSlot;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
