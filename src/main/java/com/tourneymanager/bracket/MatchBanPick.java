package com.tourneymanager.bracket;

import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Data
@NoArgsConstructor
public class MatchBanPick {
    private Long id;
    private Long matchId;
    private BanPickPhase phase;
    private Integer actionOrder;
    private Long entrantId;
    private Long slotId;
    private LocalDateTime createdAt;
}
