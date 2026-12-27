package com.tourneymanager.battleroyale;

/** Scoring formula switch between MP5 2025 Summer and 2026 Spring/Summer editions. */
public enum BrScoringFormula {
    /** (n - r + 1) / n * 100  (5 players: 100, 80, 60, 40, 20). */
    MP5_2025,
    /** (n - r) / (n - 1) * 100 (5 players: 100, 75, 50, 25, 0). */
    MP5_2026
}
