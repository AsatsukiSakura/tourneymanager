package com.tourneymanager.prelim;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

interface QualificationTie {
    Long tieGroup();
    QualificationZone zone();

    default boolean tied() {
        return tieGroup() != null;
    }

    static boolean crossesBoundary(List<? extends QualificationTie> rows) {
        Map<Long, QualificationZone> zones = new HashMap<>();
        for (QualificationTie row : rows) {
            if (!row.tied()) continue;
            QualificationZone prior = zones.putIfAbsent(row.tieGroup(), row.zone());
            if (prior != null && prior != row.zone()) return true;
        }
        return false;
    }
}
