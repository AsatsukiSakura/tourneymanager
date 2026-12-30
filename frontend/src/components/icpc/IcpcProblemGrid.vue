<script setup lang="ts">
import type { IcpcProblemView } from '@/api/types'
import { useI18n } from 'vue-i18n'
import { formatDecimal, formatDuration } from '@/utils/format'
import { modBadgeLabel, modCategory, safeBalloonColor } from './icpcUi'
import SlotTicket from '@/components/SlotTicket.vue'
import StatusStamp from '@/components/StatusStamp.vue'
import TmIcon from '@/components/TmIcon.vue'
import EmptyState from '@/components/EmptyState.vue'

defineProps<{
  problems: IcpcProblemView[]
}>()

const emit = defineEmits<{
  'select-problem': [problemId: number]
}>()

const { t: tr } = useI18n()
</script>

<template>
  <EmptyState
    v-if="!problems.length"
    icon="music"
    :title="tr('icpc.noProblems')"
    :description="tr('icpc.noProblemsDesc')"
  />

  <div v-else class="icpc-pg">
    <article v-for="p in problems" :key="p.id" class="panel icpc-pg__card">
      <button
        type="button"
        class="icpc-pg__btn"
        :style="{ '--balloon': safeBalloonColor(p.balloonColor) }"
        @click="emit('select-problem', p.id)"
      >
        <header class="icpc-pg__head">
          <span class="icpc-pg__code">{{ p.code }}</span>
          <SlotTicket
            size="sm"
            :category="modCategory(p.modSpec)"
            :label="modBadgeLabel(p.modSpec)"
          />
          <span class="icpc-pg__spacer" />
          <StatusStamp
            v-if="p.pendingFrozenCount > 0"
            kind="warning"
            size="sm"
            :label="`? ${p.pendingFrozenCount}`"
          />
          <span class="tm-num icpc-pg__ratio">
            {{ p.solvedCount }}/{{ p.attemptedTeams }}
          </span>
        </header>

        <div class="icpc-pg__body">
          <h3 class="icpc-pg__title">{{ p.title }}</h3>
          <p class="icpc-pg__sub">{{ p.artist }} · [{{ p.version }}]</p>
          <p v-if="p.mapper" class="tm-xs tm-muted icpc-pg__mapper">{{ p.mapper }}</p>
        </div>

        <p class="icpc-pg__stats tm-num">
          <span class="icpc-pg__sr">
            <TmIcon name="star" :size="12" />
            <span>{{ p.starRating != null ? formatDecimal(p.starRating, 2) : '—' }}</span>
          </span>
          <span aria-hidden="true">·</span>
          <span>{{ p.bpm != null ? `${Math.round(p.bpm)} BPM` : '— BPM' }}</span>
          <span aria-hidden="true">·</span>
          <span>{{ formatDuration(p.totalLength) }}</span>
        </p>

        <footer class="icpc-pg__fb" :class="{ 'is-claimed': p.firstBloodMinute !== null }">
          <template v-if="p.firstBloodMinute !== null">
            <span class="icpc-pg__fb-icon"><TmIcon name="flag" :size="12" /></span>
            <span class="icpc-pg__fb-team">{{ p.firstBloodTeamName }}</span>
            <span class="tm-num icpc-pg__fb-min">{{ p.firstBloodMinute }}'</span>
          </template>
          <span v-else class="tm-xs tm-muted">{{ tr('icpc.noFirstBlood') }}</span>
        </footer>
      </button>
    </article>
  </div>
</template>

<style scoped>
.icpc-pg {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(264px, 1fr));
  gap: 12px;
}

.icpc-pg__card {
  position: relative;
  overflow: hidden;
  transition: transform var(--dur-1) var(--ease-out), box-shadow var(--dur-1) var(--ease-out),
    border-color var(--dur-1) var(--ease-out);
}

.icpc-pg__btn {
  position: relative;
  width: 100%;
  height: 100%;
  padding: 16px 16px 0;
  border: 0;
  background: transparent;
  text-align: left;
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.icpc-pg__btn::before {
  content: '';
  position: absolute;
  top: 0;
  left: 0;
  right: 0;
  height: 3px;
  background: var(--balloon, var(--accent));
}

.icpc-pg__btn:focus-visible {
  outline: 2px solid var(--focus);
  outline-offset: -2px;
}

.icpc-pg__head {
  display: flex;
  align-items: center;
  gap: 8px;
}

.icpc-pg__code {
  font-family: var(--font-sans);
  font-size: 1.75rem;
  font-weight: 800;
  line-height: 1;
  color: var(--text);
}

.icpc-pg__spacer {
  flex: 1 1 auto;
}

.icpc-pg__ratio {
  font-size: 0.75rem;
  font-weight: 600;
  color: var(--text-secondary);
}

.icpc-pg__body {
  display: flex;
  flex-direction: column;
  gap: 3px;
  min-width: 0;
}

.icpc-pg__title {
  font-size: 0.9375rem;
  font-weight: 600;
  line-height: 1.3;
  color: var(--text);
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}

.icpc-pg__sub {
  font-size: 0.8125rem;
  color: var(--text-secondary);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.icpc-pg__mapper {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.icpc-pg__stats {
  margin-top: auto;
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 0.75rem;
  color: var(--text-secondary);
}

.icpc-pg__sr {
  display: inline-flex;
  align-items: center;
  gap: 3px;
}

.icpc-pg__fb {
  margin: 2px -16px 0;
  padding: 8px 16px;
  border-top: 1px solid var(--border);
  background: var(--surface-2);
  display: flex;
  align-items: center;
  gap: 6px;
  min-height: 36px;
}

.icpc-pg__fb.is-claimed {
  background: var(--signal-soft);
}

.icpc-pg__fb-icon {
  display: inline-flex;
  color: var(--signal-text);
  flex: none;
}

.icpc-pg__fb-team {
  font-size: 0.8125rem;
  font-weight: 600;
  color: var(--text);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  flex: 1 1 auto;
}

.icpc-pg__fb-min {
  font-size: 0.75rem;
  font-weight: 700;
  color: var(--signal-text);
  flex: none;
}

@media (min-width: 768px) and (pointer: fine) {
  .icpc-pg__card:hover {
    transform: translateY(-2px);
    box-shadow: var(--shadow-pop);
    border-color: var(--border-strong);
  }
}

@media (max-width: 767px) {
  .icpc-pg {
    grid-template-columns: 1fr;
  }
}

@media (prefers-reduced-motion: reduce) {
  .icpc-pg__card,
  .icpc-pg__card:hover {
    transition: none;
    transform: none;
  }
}
</style>
