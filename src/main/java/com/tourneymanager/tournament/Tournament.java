package com.tourneymanager.tournament;

import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Data
@NoArgsConstructor
public class Tournament {
    private Long id;
    private String name;
    private Ruleset ruleset;
    private TournamentFormat format;
    private DraftTiming draftTiming;
    private DraftMode draftMode;
    private Boolean coachEnabled;
    private TournamentStatus status;
    private LocalDate startDate;
    private String description;
    private LocalDateTime registrationOpensAt;
    private LocalDateTime registrationClosesAt;
    private Integer minRank;
    private Integer maxRank;
    private BigDecimal minBws;
    private BigDecimal maxBws;
    private Integer teamMinSize;
    private Integer teamMaxSize;
    private SeedingMethod seedingMethod;
    private boolean seedingStale;
    private SeedingMethod seededMethod;
    private Long seededStageId;
    private PrelimFormat prelimFormat;
    private BracketType bracketType;
    private Boolean grandFinalResetEnabled;
    private Long creatorUserId;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
