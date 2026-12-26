package com.tourneymanager.tournament;

public enum TournamentFormat {
    SOLO_1V1,
    TEAM_PREMADE,
    /** Snake draft team format; supports drafting before or after qualifiers. */
    TEAM_DRAFT;

    public boolean supported() { return true; }
    public boolean teamBased() { return this != SOLO_1V1; }
}
