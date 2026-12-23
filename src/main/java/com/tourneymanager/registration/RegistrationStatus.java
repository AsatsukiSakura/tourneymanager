package com.tourneymanager.registration;

import java.util.EnumSet;
import java.util.Set;

public enum RegistrationStatus {
    PENDING, APPROVED, WAITLISTED, REJECTED, WITHDRAWN;

    public Set<RegistrationStatus> allowedReviewTargets() {
        return switch (this) {
            case PENDING -> EnumSet.of(APPROVED, WAITLISTED, REJECTED, WITHDRAWN);
            case WAITLISTED -> EnumSet.of(APPROVED, REJECTED, WITHDRAWN);
            case APPROVED -> EnumSet.of(WITHDRAWN);
            case REJECTED, WITHDRAWN -> EnumSet.noneOf(RegistrationStatus.class);
        };
    }
}
