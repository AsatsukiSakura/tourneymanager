package com.tourneymanager.user;

import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@NoArgsConstructor
public class User {
    private Long id;
    private Long osuUserId;
    private String username;
    private String avatarUrl;
    private String countryCode;
    private BigDecimal pp;
    private Integer globalRank;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
