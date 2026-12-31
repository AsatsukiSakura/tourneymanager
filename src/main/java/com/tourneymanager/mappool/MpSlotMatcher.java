package com.tourneymanager.mappool;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public enum MpSlotMatcher {
    QUALIFIER, BRACKET;

    /** Candidates are nonempty and in pool order. Only bracket imports prefer TB over the first slot. */
    public MappoolSlot choose(List<MappoolSlot> candidates, String mods) {
        if (candidates.size() == 1) return candidates.get(0);
        String upper = mods == null ? "" : mods.toUpperCase(Locale.ROOT);
        List<SlotCategory> priority = new ArrayList<>();
        if (upper.contains("DT") || upper.contains("NC")) priority.add(SlotCategory.DT);
        if (upper.contains("HR")) priority.add(SlotCategory.HR);
        if (upper.contains("HD")) priority.add(SlotCategory.HD);
        if (upper.contains("FM") || upper.contains("FREEMOD")) priority.add(SlotCategory.FM);
        priority.add(SlotCategory.NM);
        if (this == BRACKET) priority.add(SlotCategory.TB);
        for (SlotCategory category : priority) {
            for (MappoolSlot slot : candidates) {
                if (slot.getCategory() == category) return slot;
            }
        }
        return candidates.get(0);
    }
}
