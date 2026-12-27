package com.tourneymanager.bracket;

public enum BracketSection {
    GROUP, SWISS, WINNERS, LOSERS, GRAND_FINAL, GRAND_FINAL_RESET;

    public boolean knockout() {
        return this != GROUP && this != SWISS;
    }
}
