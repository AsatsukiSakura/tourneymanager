package com.tourneymanager.tournament;

public enum BracketType {
    SINGLE_ELIMINATION,
    DOUBLE_ELIMINATION,
    SPLIT_DOUBLE_ELIMINATION;

    public boolean doubleElim() {
        return this != SINGLE_ELIMINATION;
    }
}
