package com.tourneymanager.bracket;

import java.util.EnumSet;
import java.util.Set;

public enum MatchStatus {
    SCHEDULED, LIVE, COMPLETED, FORFEIT;

    public Set<MatchStatus> allowedNext() {
        return switch (this) {
            case SCHEDULED -> EnumSet.of(LIVE, FORFEIT);
            case LIVE -> EnumSet.of(COMPLETED, FORFEIT);
            case COMPLETED, FORFEIT -> EnumSet.noneOf(MatchStatus.class);
        };
    }

    public boolean terminal() { return this == COMPLETED || this == FORFEIT; }
}
