package com.tourneymanager.mappool;

public enum StageType {
    QUALIFIERS, RO256, RO128, RO64, RO32, RO16, QF, SF, FINALS, GF;

    public boolean knockout() { return this != QUALIFIERS; }
}
