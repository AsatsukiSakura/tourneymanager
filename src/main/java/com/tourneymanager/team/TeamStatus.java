package com.tourneymanager.team;

import java.util.EnumSet;
import java.util.Set;

public enum TeamStatus {
    DRAFT, PENDING, APPROVED, WAITLISTED, REJECTED, WITHDRAWN;

    public boolean editableByCaptain() {
        return this == DRAFT || this == PENDING || this == WAITLISTED || this == REJECTED;
    }

    public Set<TeamStatus> allowedReviewTargets() {
        return switch (this) {
            case PENDING -> EnumSet.of(APPROVED, WAITLISTED, REJECTED, WITHDRAWN);
            case WAITLISTED -> EnumSet.of(APPROVED, REJECTED, WITHDRAWN);
            case APPROVED -> EnumSet.of(WITHDRAWN);
            default -> EnumSet.noneOf(TeamStatus.class);
        };
    }
}
