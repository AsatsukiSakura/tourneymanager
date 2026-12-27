package com.tourneymanager.battleroyale;

import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@NoArgsConstructor
public class BrRoomMap {
    private Long id;
    private Long tournamentId;
    private Long roomId;
    private BrMapSource source;
    private Long ownerEntrantId;
    private Long beatmapId;
    private Long beatmapsetId;
    private String artist;
    private String title;
    private String version;
    private String mapper = "";
    private BigDecimal starRating;
    private Integer totalLength;
    private BigDecimal bpm;
    private BigDecimal ar;
    private BigDecimal cs;
    private String fixedMod = "NM";
    private String bonusMod = "NM";
    private String forcedMod = "";
    private Boolean isFinale = false;
    private Boolean approved = true;
    private String reviewNote = "";
    private Boolean revealed = false;
    private Integer playedInRound;
    private Integer playedGameIndex;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
