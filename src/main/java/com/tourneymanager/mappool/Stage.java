package com.tourneymanager.mappool;

import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Data
@NoArgsConstructor
public class Stage {
    private Long id;
    private Long tournamentId;
    private String name;
    private StageType type;
    private Integer sortOrder;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
