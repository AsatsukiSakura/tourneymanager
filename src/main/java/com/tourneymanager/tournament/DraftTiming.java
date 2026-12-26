package com.tourneymanager.tournament;

/**
 * Controls when the snake draft happens relative to the qualifiers stage for TEAM_DRAFT events.
 */
public enum DraftTiming {
    /** Registration -> Snake Draft -> Team Qualifiers -> Bracket */
    BEFORE_QUALIFIERS,
    /** Registration -> Individual Qualifiers -> Snake Draft -> Bracket */
    AFTER_QUALIFIERS
}
