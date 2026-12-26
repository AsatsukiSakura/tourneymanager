<script setup lang="ts">
import type { PropType } from 'vue'
import type { BanPick, MatchEntrant } from '@/api/types'
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'
import SlotTicket from './SlotTicket.vue'
import EmptyState from './EmptyState.vue'

/** Ordered BAN / PICK timeline (read-only). */
const props = defineProps({
  banPicks: { type: Array as PropType<BanPick[]>, default: () => [] },
  entrant1: { type: Object as PropType<MatchEntrant | null>, default: null },
  entrant2: { type: Object as PropType<MatchEntrant | null>, default: null },
})

const { t } = useI18n()

const steps = computed(() =>
  [...(props.banPicks || [])]
    .sort((a, b) => (a.actionOrder ?? 0) - (b.actionOrder ?? 0) || a.id - b.id)
    .map((bp) => {
      const side =
        props.entrant1 && bp.entrantId === props.entrant1.entrantId
          ? 1
          : props.entrant2 && bp.entrantId === props.entrant2.entrantId
            ? 2
            : 0
      const e = side === 1 ? props.entrant1 : side === 2 ? props.entrant2 : null
      return {
        ...bp,
        side,
        name: e?.displayName || '—',
        slotLabel: bp.slot?.label || null,
        category: bp.slot?.category || null,
        title: bp.slot ? [bp.slot.artist, bp.slot.title].filter(Boolean).join(' — ') : '',
      }
    }),
)
</script>

<template>
  <div class="bpl">
    <EmptyState v-if="!steps.length" compact icon="ban" :title="t('match.noBpTitle')" :description="t('match.noBpDesc')" />
    <ol v-else class="bpl__list">
      <li v-for="s in steps" :key="s.id" class="bpl__step" :class="[`is-${(s.phase || '').toLowerCase()}`]">
        <span class="bpl__order tm-num">{{ String(s.actionOrder ?? '').padStart(2, '0') || '—' }}</span>
        <span class="bpl__phase tm-num">{{ s.phase === 'BAN' ? 'BAN' : 'PICK' }}</span>
        <span class="bpl__who">
          <span class="bpl__side" :class="s.side === 1 ? 'side-a' : s.side === 2 ? 'side-b' : ''" aria-hidden="true" />
          <span class="bpl__sideletter tm-num">{{ s.side === 1 ? 'A' : s.side === 2 ? 'B' : '?' }}</span>
          <span class="bpl__name">{{ s.name }}</span>
        </span>
        <span class="bpl__slot">
          <SlotTicket v-if="s.slotLabel" :label="s.slotLabel" :category="s.category" size="sm" />
          <span v-if="s.title" class="bpl__title" :title="s.title">{{ s.title }}</span>
        </span>
      </li>
    </ol>
  </div>
</template>

<style scoped>
.bpl__list {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.bpl__step {
  display: grid;
  grid-template-columns: 28px 48px minmax(0, 0.9fr) minmax(0, 1.4fr);
  align-items: center;
  gap: 10px;
  padding: 8px 12px;
  border: 1px solid var(--border);
  border-radius: var(--radius-control);
  background: var(--surface);
  font-size: 0.8125rem;
}

.bpl__step.is-ban {
  background: var(--surface-2);
}

.bpl__order {
  font-weight: 600;
  color: var(--text-muted);
}

.bpl__phase {
  font-size: 0.75rem;
  font-weight: 700;
  letter-spacing: 0.08em;
  padding: 3px 6px;
  border-radius: var(--radius-stamp);
  text-align: center;
}

.is-ban .bpl__phase {
  color: var(--danger-text);
  background: var(--danger-bg);
}

.is-pick .bpl__phase {
  color: var(--success-text);
  background: var(--success-bg);
}

.bpl__who {
  display: flex;
  align-items: center;
  gap: 6px;
  min-width: 0;
}

.bpl__side {
  width: 4px;
  height: 18px;
  border-radius: 1px;
  background: var(--border-strong);
  flex: none;
}

.side-a { background: var(--side-a); }
.side-b { background: var(--side-b); }

.bpl__sideletter {
  font-size: 0.75rem;
  font-weight: 700;
  color: var(--text-muted);
}

.bpl__name {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-weight: 600;
}

.bpl__slot {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
}

.bpl__title {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  color: var(--text-secondary);
}

.is-ban .bpl__title {
  text-decoration: line-through;
}

@media (max-width: 560px) {
  .bpl__step {
    grid-template-columns: 24px 44px minmax(0, 1fr);
  }

  .bpl__slot {
    grid-column: 2 / -1;
  }
}
</style>
