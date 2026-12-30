package com.tourneymanager.icpc;

import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@NoArgsConstructor
public class IcpcProblem {
    private Long id;
    private Long tournamentId;
    private String code;
    private Integer sortOrder;
    private String balloonColor = "";
    private Long beatmapId;
    private Long beatmapsetId;
    private String artist = "";
    private String title = "";
    private String version = "";
    private String mapper = "";
    private BigDecimal starRating;
    private Integer totalLength;
    private BigDecimal bpm;
    private String modSpec = "NM";
    private String mapStatus = "";
    private String notes = "";
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
