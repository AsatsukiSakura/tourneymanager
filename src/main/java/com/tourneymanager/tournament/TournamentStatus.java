package com.tourneymanager.tournament;

import java.util.EnumSet;
import java.util.Set;

public enum TournamentStatus {
    DRAFT, REGISTRATION, QUALIFIERS, BRACKET, COMPLETED, ARCHIVED;

    public Set<TournamentStatus> allowedNext() {
        return switch (this) {
            case DRAFT -> EnumSet.of(REGISTRATION, ARCHIVED);
            case REGISTRATION -> EnumSet.of(QUALIFIERS, ARCHIVED);
            case QUALIFIERS -> EnumSet.of(BRACKET, ARCHIVED);
            case BRACKET -> EnumSet.of(COMPLETED, ARCHIVED);
            case COMPLETED -> EnumSet.of(ARCHIVED);
            case ARCHIVED -> EnumSet.noneOf(TournamentStatus.class);
        };
    }
}
