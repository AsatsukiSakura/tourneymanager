package com.tourneymanager.mappool;

import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@NoArgsConstructor
public class MappoolSlot {
    private Long id;
    private Long mappoolId;
    private SlotCategory category;
    private Integer orderIndex;
    private String label;
    private Long beatmapId;
    private Long beatmapsetId;
    private String artist;
    private String title;
    private String version;
    private String mapper;
    private BigDecimal starRating;
    private String mode;
    private Integer totalLength;
    private BigDecimal bpm;
    private String customNote;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
