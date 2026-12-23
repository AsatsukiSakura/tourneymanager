package com.tourneymanager.bracket;

import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Data
@NoArgsConstructor
public class MatchGame {
    private Long id;
    private Long matchId;
    private Integer gameIndex;
    private Long slotId;
    private Long beatmapId;
    private String beatmapTitle;
    private String mods;
    private Long entrant1Score;
    private Long entrant2Score;
    private Long winnerEntrantId;
    private GameStatus status;
    private String reviewNote;
    private Long mpGameId;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
