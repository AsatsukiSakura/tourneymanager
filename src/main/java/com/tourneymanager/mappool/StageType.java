package com.tourneymanager.mappool;

public enum StageType {
    QUALIFIERS, GROUP_1, GROUP_2, SWISS_1, SWISS_2, RO256, RO128, RO64, RO32, RO16, QF, SF, FINALS, GF;

    public boolean knockout() {
        return this != QUALIFIERS && this != GROUP_1 && this != GROUP_2 && this != SWISS_1 && this != SWISS_2;
    }
}
