package com.tourneymanager.qualifier;

import java.util.EnumSet;
import java.util.Set;

public enum QualifierSessionStatus {
    SCHEDULED, LIVE, COMPLETED, VOID;

    public Set<QualifierSessionStatus> allowedNext() {
        return switch (this) {
            case SCHEDULED -> EnumSet.of(LIVE, VOID);
            case LIVE -> EnumSet.of(COMPLETED, VOID);
            case COMPLETED -> EnumSet.of(VOID);
            case VOID -> EnumSet.noneOf(QualifierSessionStatus.class);
        };
    }
}
