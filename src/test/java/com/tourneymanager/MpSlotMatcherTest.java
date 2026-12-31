package com.tourneymanager;

import com.tourneymanager.mappool.MappoolSlot;
import com.tourneymanager.mappool.MpSlotMatcher;
import com.tourneymanager.mappool.SlotCategory;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class MpSlotMatcherTest {
    @Test
    void usesModPriorityThenNormalThenFormatSpecificFallback() {
        var hd = slot(SlotCategory.HD);
        var dt = slot(SlotCategory.DT);
        var tb = slot(SlotCategory.TB);
        var nm = slot(SlotCategory.NM);
        for (var matcher : MpSlotMatcher.values()) {
            assertThat(matcher.choose(List.of(hd, dt, nm), "hdnc")).isSameAs(dt);
            assertThat(matcher.choose(List.of(hd, tb, nm), "")).isSameAs(nm);
        }
        assertThat(MpSlotMatcher.BRACKET.choose(List.of(hd, tb), null)).isSameAs(tb);
        assertThat(MpSlotMatcher.QUALIFIER.choose(List.of(hd, tb), null)).isSameAs(hd);
    }

    private static MappoolSlot slot(SlotCategory category) {
        var slot = new MappoolSlot();
        slot.setCategory(category);
        return slot;
    }
}
