<script setup lang="ts">
import type { PropType } from 'vue'
import type { MatchGame, MatchEntrant } from '@/api/types'
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'
import SlotTicket from './SlotTicket.vue'
import StatusStamp from './StatusStamp.vue'
import EmptyState from './EmptyState.vue'
import { formatScore } from '@/utils/format'

/** Ordered list of games with counted/excluded stamps. */
const props = defineProps({
  games: { type: Array as PropType<MatchGame[]>, default: () => [] },
  entrant1: { type: Object as PropType<MatchEntrant | null>, default: null },
  entrant2: { type: Object as PropType<MatchEntrant | null>, default: null },
  showReviewNote: { type: Boolean, default: false },
})

const { t } = useI18n()

const rows = computed(() =>
  [...(props.games || [])]
    .sort((x, y) => (x.gameIndex ?? 0) - (y.gameIndex ?? 0))
    .map((g) => {
      const winnerSide =
        g.winnerEntrantId == null
          ? 0
          : props.entrant1 && g.winnerEntrantId === props.entrant1.entrantId
            ? 1
            : props.entrant2 && g.winnerEntrantId === props.entrant2.entrantId
              ? 2
              : 0
      return { ...g, winnerSide, counted: g.status === 'ACTIVE' && winnerSide !== 0 }
    }),
)
const nameA = computed(() => props.entrant1?.displayName || 'Side A')
const nameB = computed(() => props.entrant2?.displayName || 'Side B')
</script>

<template>
  <div class="grl">
    <EmptyState
      v-if="!rows.length"
      compact
      icon="music"
      :title="t('match.noGamesTitle')"
      :description="t('match.noGamesDesc')"
    />
    <template v-else>
      <p class="grl__hint">{{ t('match.gamesHint') }}</p>
      <ol class="grl__list">
        <li v-for="g in rows" :key="g.id" class="grl__row" :class="{ 'is-excluded': !g.counted }">
          <span class="grl__idx tm-num">#{{ g.gameIndex ?? '—' }}</span>
          <span class="grl__slot">
            <SlotTicket v-if="g.slotLabel" :label="g.slotLabel" size="sm" />
            <span v-else class="grl__noslot tm-num">—</span>
          </span>
          <span class="grl__map">
            <span class="grl__title" :title="g.beatmapTitle || ''">{{ g.beatmapTitle || (g.beatmapId ? `Beatmap ${g.beatmapId}` : t('common.unknownBeatmap')) }}</span>
            <span v-if="g.mods" class="grl__mods tm-num">+{{ g.mods }}</span>
          </span>
          <span class="grl__scores tm-num">
            <span class="grl__score" :class="{ 'is-win': g.winnerSide === 1 }" :aria-label="`${nameA} ${formatScore(g.entrant1Score)}`">
              <span class="grl__dot side-a" aria-hidden="true" />{{ formatScore(g.entrant1Score) }}
            </span>
            <span class="grl__score" :class="{ 'is-win': g.winnerSide === 2 }" :aria-label="`${nameB} ${formatScore(g.entrant2Score)}`">
              <span class="grl__dot side-b" aria-hidden="true" />{{ formatScore(g.entrant2Score) }}
            </span>
          </span>
          <span class="grl__status">
            <StatusStamp type="game" :status="g.status" size="sm" />
          </span>
          <p v-if="showReviewNote && g.reviewNote" class="grl__note">{{ t('common.rulingPrefix', { note: g.reviewNote }) }}</p>
        </li>
      </ol>
    </template>
  </div>
</template>

<style scoped>
.grl__hint {
  font-size: 0.8125rem;
  color: var(--text-muted);
  margin-bottom: 10px;
}

.grl__list {
  border: 1px solid var(--border);
  border-radius: var(--radius-panel);
  background: var(--surface);
  overflow: hidden;
}

.grl__row {
  display: grid;
  grid-template-columns: 40px 52px minmax(0, 1fr) auto auto;
  align-items: center;
  gap: 12px;
  padding: 10px 14px;
  border-bottom: 1px solid var(--border);
  font-size: 0.875rem;
}

.grl__row:last-child {
  border-bottom: 0;
}

.grl__row.is-excluded {
  background: var(--surface-2);
}

.grl__row.is-excluded .grl__title,
.grl__row.is-excluded .grl__scores {
  color: var(--text-muted);
}

.grl__idx {
  font-weight: 600;
  color: var(--text-muted);
}

.grl__map {
  display: flex;
  align-items: baseline;
  gap: 8px;
  min-width: 0;
}

.grl__title {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-weight: 500;
}

.grl__mods {
  font-size: 0.75rem;
  color: var(--text-secondary);
  flex: none;
}

.grl__scores {
  display: flex;
  flex-direction: column;
  align-items: flex-end;
  gap: 2px;
  font-size: 0.8125rem;
}

.grl__score {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}

.grl__score.is-win {
  font-weight: 700;
  color: var(--text);
}

.grl__dot {
  width: 8px;
  height: 8px;
  border-radius: 2px;
}

.side-a { background: var(--side-a); }
.side-b { background: var(--side-b); }

.grl__note {
  grid-column: 2 / -1;
  font-size: 0.8125rem;
  color: var(--text-secondary);
}

@media (max-width: 640px) {
  .grl__row {
    grid-template-columns: 32px 44px minmax(0, 1fr) auto;
  }

  .grl__status {
    grid-column: 2 / -1;
  }
}
</style>
