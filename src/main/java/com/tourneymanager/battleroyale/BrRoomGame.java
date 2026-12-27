package com.tourneymanager.battleroyale;

import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Data
@NoArgsConstructor
public class BrRoomGame {
    private Long id;
    private Long roomId;
    private Integer roundNumber;
    private Integer gameIndex;
    private Integer roundGameIndex;
    private Long mapId;
    private Integer aliveCount;
    private BrGameStatus status = BrGameStatus.PENDING;
    private Long mpGameId;
    private String notes = "";
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
