<script setup lang="ts">
import type { PropType } from 'vue'
import type { MatchDetail } from '@/api/types'
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'
import StatusStamp from './StatusStamp.vue'
import TmIcon from './TmIcon.vue'
import { formatDateTime, formatSeed, hasCjk } from '@/utils/format'
import { OSU_MATCH_URL, bracketSectionLabel } from '@/utils/labels'

/** Side A (Volt) vs Side B (Cobalt) plates + centre series score. Reusable by public & referee pages. */
const props = defineProps({
  match: { type: Object as PropType<MatchDetail>, required: true },
})

const { t } = useI18n()
const m = computed(() => props.match)
const decided = computed(() => m.value.status === 'COMPLETED' || m.value.status === 'FORFEIT')

function side(n: 1 | 2) {
  const e = n === 1 ? m.value.entrant1 : m.value.entrant2
  const bye = n === 1 ? m.value.slot1Bye : m.value.slot2Bye
  const id = e ? e.entrantId : null
  return {
    n,
    letter: n === 1 ? 'A' : 'B',
    name: e ? e.displayName || '—' : bye ? 'BYE' : t('common.tbdFull'),
    seed: e ? formatSeed(e.seed) : null,
    kind: e ? (e.kind === 'TEAM' ? t('common.team') : t('common.player')) : '',
    empty: !e,
    winner: decided.value && id != null && m.value.winnerEntrantId === id,
    loser: decided.value && id != null && m.value.winnerEntrantId != null && m.value.winnerEntrantId !== id,
    score: n === 1 ? m.value.entrant1Score ?? 0 : m.value.entrant2Score ?? 0,
  }
}

const a = computed(() => side(1))
const b = computed(() => side(2))
const firstTo = computed(() => (m.value.bestOf ? Math.floor(m.value.bestOf / 2) + 1 : null))
const roundText = computed(() => {
  const parts = []
  if (m.value.section) parts.push(bracketSectionLabel(m.value.section, t) || m.value.section)
  if (m.value.roundName) parts.push(m.value.roundName)
  else if (m.value.stageName) parts.push(m.value.stageName)
  return parts.join(' · ')
})
const mpUrl = computed(() => OSU_MATCH_URL(m.value.mpLink))
</script>

<template>
  <section class="msh" :aria-label="t('match.summaryAria')">
    <div class="msh__top">
      <span class="tm-eyebrow msh__no tm-num">MATCH {{ m.matchNumber ?? m.id }}</span>
      <span v-if="roundText" class="msh__round">{{ roundText }}</span>
      <StatusStamp type="match" :status="m.status" />
    </div>

    <div class="msh__board">
      <div class="msh__plate msh__plate--a" :class="{ 'is-winner': a.winner, 'is-loser': a.loser, 'is-empty': a.empty }">
        <span class="msh__bar" aria-hidden="true" />
        <span class="msh__side tm-num">SIDE {{ a.letter }}</span>
        <span class="msh__name" :class="{ 'has-cjk': hasCjk(a.name) }" :title="a.name">{{ a.name }}</span>
        <span class="msh__meta">
          <span v-if="a.seed" class="tm-num">{{ a.seed }}</span>
          <span v-if="a.kind">{{ a.kind }}</span>
          <span v-if="a.winner" class="msh__win"><TmIcon name="check" :size="13" :stroke="2.5" /> {{ t('match.winner') }}</span>
        </span>
      </div>

      <div class="msh__score">
        <div class="msh__digits tm-num" :aria-label="t('match.scoreAria', { a: a.score, b: b.score })">
          <span :class="{ 'is-lead': a.score > b.score }">{{ a.score }}</span>
          <span class="msh__dash" aria-hidden="true">–</span>
          <span :class="{ 'is-lead': b.score > a.score }">{{ b.score }}</span>
        </div>
        <div class="msh__bo tm-num">
          BO{{ m.bestOf ?? '—' }}<template v-if="firstTo"> · FIRST TO {{ firstTo }}</template>
        </div>
      </div>

      <div class="msh__plate msh__plate--b" :class="{ 'is-winner': b.winner, 'is-loser': b.loser, 'is-empty': b.empty }">
        <span class="msh__bar" aria-hidden="true" />
        <span class="msh__side tm-num">SIDE {{ b.letter }}</span>
        <span class="msh__name" :class="{ 'has-cjk': hasCjk(b.name) }" :title="b.name">{{ b.name }}</span>
        <span class="msh__meta">
          <span v-if="b.seed" class="tm-num">{{ b.seed }}</span>
          <span v-if="b.kind">{{ b.kind }}</span>
          <span v-if="b.winner" class="msh__win"><TmIcon name="check" :size="13" :stroke="2.5" /> {{ t('match.winner') }}</span>
        </span>
      </div>
    </div>

    <dl class="msh__facts">
      <div>
        <dt>{{ t('match.schedule') }}</dt>
        <dd class="tm-num">{{ m.scheduledAt ? `${formatDateTime(m.scheduledAt)} UTC+8` : t('common.countdownUndefined') }}</dd>
      </div>
      <div v-if="m.completedAt">
        <dt>{{ t('match.completedAt') }}</dt>
        <dd class="tm-num">{{ formatDateTime(m.completedAt) }} UTC+8</dd>
      </div>
      <div>
        <dt>{{ t('match.mpRoom') }}</dt>
        <dd>
          <a v-if="mpUrl" :href="mpUrl" target="_blank" rel="noopener noreferrer" class="msh__mp">
            {{ t('common.osuMultiplayerRoom') }} <TmIcon name="external" :size="13" />
          </a>
          <span v-else class="tm-muted">{{ t('match.mpUnset') }}</span>
        </dd>
      </div>
    </dl>
  </section>
</template>

<style scoped>
.msh {
  border: 1px solid var(--border);
  border-radius: var(--radius-panel);
  background: var(--surface);
  overflow: hidden;
}

.msh__top {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px 14px;
  padding: 12px 18px;
  border-bottom: 1px solid var(--border);
  background: var(--surface-2);
}

.msh__no {
  color: var(--accent-text);
}

.msh__round {
  font-size: 0.875rem;
  font-weight: 600;
  margin-right: auto;
}

.msh__board {
  display: grid;
  grid-template-columns: minmax(0, 1fr) auto minmax(0, 1fr);
  align-items: stretch;
}

.msh__plate {
  position: relative;
  display: flex;
  flex-direction: column;
  gap: 6px;
  padding: 22px 22px 22px 28px;
  min-width: 0;
}

.msh__plate--b {
  align-items: flex-end;
  text-align: right;
  padding: 22px 28px 22px 22px;
}

.msh__bar {
  position: absolute;
  top: 0;
  bottom: 0;
  width: 6px;
}

.msh__plate--a .msh__bar {
  left: 0;
  background: var(--side-a);
}

.msh__plate--b .msh__bar {
  right: 0;
  background: var(--side-b);
}

.msh__side {
  font-size: 0.75rem;
  font-weight: 700;
  letter-spacing: 0.1em;
  color: var(--text-muted);
}

.msh__plate--a .msh__side {
  color: var(--side-a-text);
}

.msh__plate--b .msh__side {
  color: var(--side-b-text);
}

.msh__name {
  font-size: clamp(1.25rem, 0.9rem + 1.6vw, 2rem);
  font-weight: 800;
  font-stretch: 115%;
  letter-spacing: -0.02em;
  line-height: 1.1;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  max-width: 100%;
}

.msh__name.has-cjk {
  letter-spacing: normal;
}

.is-empty .msh__name {
  color: var(--text-muted);
  font-weight: 600;
}

.is-loser .msh__name {
  color: var(--text-muted);
}

.msh__meta {
  display: flex;
  flex-wrap: wrap;
  gap: 4px 10px;
  font-size: 0.8125rem;
  color: var(--text-secondary);
}

.msh__win {
  display: inline-flex;
  align-items: center;
  gap: 3px;
  color: var(--success-text);
  font-weight: 600;
}

.msh__score {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 8px;
  padding: 16px 20px;
  background: var(--surface-inverse);
  color: var(--text-inverse);
  min-width: 150px;
}

.msh__digits {
  display: flex;
  align-items: center;
  gap: 10px;
  font-size: var(--text-score-xl, clamp(1.75rem, 1.2rem + 2vw, 2.75rem));
  font-weight: 700;
  line-height: 1;
}

.msh__digits span {
  min-width: 1.2ch;
  text-align: center;
}

.msh__digits .is-lead {
  color: var(--signal);
}

html.dark .msh__digits .is-lead {
  color: var(--cobalt-700);
}

.msh__dash {
  opacity: 0.5;
}

.msh__bo {
  font-size: 0.75rem;
  letter-spacing: 0.08em;
  opacity: 0.8;
  white-space: nowrap;
}

.msh__facts {
  display: flex;
  flex-wrap: wrap;
  gap: 10px 32px;
  margin: 0;
  padding: 12px 18px;
  border-top: 1px solid var(--border);
  font-size: 0.8125rem;
}

.msh__facts div {
  display: flex;
  gap: 8px;
  align-items: baseline;
}

.msh__facts dt {
  font-family: var(--font-mono);
  font-size: 0.75rem;
  letter-spacing: 0.06em;
  color: var(--text-muted);
}

.msh__facts dd {
  margin: 0;
}

.msh__mp {
  display: inline-flex;
  align-items: center;
  gap: 4px;
}

@media (max-width: 640px) {
  .msh__board {
    grid-template-columns: 1fr;
  }

  .msh__plate,
  .msh__plate--b {
    align-items: flex-start;
    text-align: left;
    padding: 16px 18px 16px 24px;
  }

  .msh__plate--b .msh__bar {
    left: 0;
    right: auto;
  }

  .msh__score {
    order: 3;
    flex-direction: row;
    justify-content: space-between;
    padding: 12px 18px;
  }

  .msh__plate--b {
    order: 2;
  }
}
</style>
