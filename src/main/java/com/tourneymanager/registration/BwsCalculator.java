package com.tourneymanager.registration;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Badge Weighted Seeding score: rank / (1 + 0.15 * badges), rounded to two decimals.
 * A lower value means a stronger seeding position; badges improve (lower) the score.
 */
public final class BwsCalculator {
    private BwsCalculator() {
    }

    public static BigDecimal calculate(int rank, int badgeCount) {
        if (rank <= 0) {
            throw new IllegalArgumentException("rank must be positive");
        }
        int badges = Math.max(0, Math.min(20, badgeCount));
        BigDecimal numerator = BigDecimal.valueOf(rank).multiply(BigDecimal.valueOf(100));
        BigDecimal denominator = BigDecimal.valueOf(100 + 15L * badges);
        return numerator.divide(denominator, 2, RoundingMode.HALF_UP);
    }
}
