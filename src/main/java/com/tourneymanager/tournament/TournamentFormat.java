package com.tourneymanager.tournament;

public enum TournamentFormat {
    SOLO_1V1,
    TEAM_PREMADE,
    /** Snake draft team format; supports drafting before or after qualifiers. */
    TEAM_DRAFT,
    /** MP5 PUBG-style multi-room shrink-circle survival format. */
    BATTLE_ROYALE;

    public boolean supported() { return true; }
    public boolean teamBased() { return this == TEAM_PREMADE || this == TEAM_DRAFT; }
    public boolean battleRoyale() { return this == BATTLE_ROYALE; }
}
