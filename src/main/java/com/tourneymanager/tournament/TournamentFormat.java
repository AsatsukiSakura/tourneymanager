package com.tourneymanager.tournament;

public enum TournamentFormat {
    SOLO_1V1,
    TEAM_PREMADE,
    /** Reserved extension for draft-style team events; not selectable yet. */
    TEAM_DRAFT;

    public boolean supported() { return this == SOLO_1V1 || this == TEAM_PREMADE; }
    public boolean teamBased() { return this != SOLO_1V1; }
}
