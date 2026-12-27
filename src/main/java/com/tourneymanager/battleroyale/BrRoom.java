package com.tourneymanager.battleroyale;

import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Data
@NoArgsConstructor
public class BrRoom {
    private Long id;
    private Long tournamentId;
    private String code;
    private String name;
    private String ppBandLabel = "";
    private LocalDateTime scheduledAt;
    private String mpLink;
    private BrRoomStatus status = BrRoomStatus.SETUP;
    private Boolean selfPicksLocked = false;
    private Boolean fixedMapsPublished = false;
    private Integer startingPlayerCount;
    private Integer currentRound = 0;
    private Integer totalRounds = 0;
    private Long winnerEntrantId;
    private String notes = "";
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
