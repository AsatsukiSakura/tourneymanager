package com.tourneymanager.bracket;

import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
public class GameCounts {
    private Long matchId;
    private Integer totalCount;
    private Integer pendingCount;
}
