package com.tourneymanager.tournament;

/**
 * Who drafts players onto teams in a TEAM_DRAFT tournament.
 *
 * <ul>
 *   <li>{@link #CAPTAIN}: Playing captains draft (rosterSize - 1) teammates.</li>
 *   <li>{@link #COACH}: Non-playing coaches draft all rosterSize players; pick #1 defaults to playing captain.</li>
 * </ul>
 */
public enum DraftMode {
    CAPTAIN,
    COACH
}
