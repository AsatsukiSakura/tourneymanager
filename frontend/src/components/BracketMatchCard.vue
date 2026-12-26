<script setup lang="ts">
import type { PropType } from 'vue'
import type { MatchSummary } from '@/api/types'
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'
import StatusStamp from './StatusStamp.vue'
import TmIcon from './TmIcon.vue'
import { formatSeed } from '@/utils/format'
import { matchStatusLabel } from '@/utils/labels'

/** Chamfer-ticket match card used by BracketCanvas and stacked round lists. */
const props = defineProps({
  match: { type: Object as PropType<MatchSummary>, required: true },
  active: { type: Boolean, default: false },
  highlightEntrantId: { type: [Number, String, null], default: null },
  interactive: { type: Boolean, default: true },
  roundLabel: { type: String, default: '' },
})
const emit = defineEmits<{ select: [match: MatchSummary] }>()

const { t } = useI18n()
const m = computed(() => props.match)
const decided = computed(() => m.value.status === 'COMPLETED' || m.value.status === 'FORFEIT')

function row(side: 1 | 2) {
  const e = side === 1 ? m.value.entrant1 : m.value.entrant2
  const bye = side === 1 ? m.value.slot1Bye : m.value.slot2Bye
  const score = side === 1 ? m.value.entrant1Score : m.value.entrant2Score
  const id = e ? e.entrantId : null
  const winner = decided.value && id != null && m.value.winnerEntrantId === id
  const loser = decided.value && id != null && m.value.winnerEntrantId != null && m.value.winnerEntrantId !== id
  return {
    side,
    name: e ? e.displayName || '—' : bye ? 'BYE' : 'TBD',
    seed: e ? formatSeed(e.seed) : null,
    empty: !e,
    bye: !e && bye,
    score: e && (m.value.status !== 'SCHEDULED' || score) ? (score ?? 0) : null,
    winner,
    loser,
    mine: props.highlightEntrantId != null && id != null && String(id) === String(props.highlightEntrantId),
  }
}

const rows = computed(() => [row(1), row(2)])
const ghost = computed(() => rows.value.every((r) => r.empty))
const header = computed(() => `M${m.value.matchNumber ?? m.value.id}`)
const aria = computed(() => {
  const [a, b] = rows.value
  const status = matchStatusLabel(m.value.status, t)
  const score = a.score != null || b.score != null ? t('tournament.bracket.matchCardScoreAria', { a: a.score ?? 0, b: b.score ?? 0 }) : ''
  return t('tournament.bracket.matchCardAria', {
    header: header.value,
    round: props.roundLabel ? ` ${props.roundLabel}` : '',
    a: a.name,
    b: b.name,
    score,
    status: status === '—' ? '' : status,
  })
})

function onClick() {
  if (props.interactive) emit('select', m.value)
}
</script>

<template>
  <component
    :is="interactive ? 'button' : 'div'"
    :type="interactive ? 'button' : undefined"
    class="bmc ticket-lg"
    :class="{
      'is-active': active,
      'is-ghost': ghost,
      'is-live': m.status === 'LIVE',
      'is-interactive': interactive,
    }"
    :aria-label="aria"
    @click="onClick"
  >
    <span class="bmc__head">
      <span class="bmc__no tm-num">{{ header }}</span>
      <span v-if="roundLabel" class="bmc__round">{{ roundLabel }}</span>
      <span class="bmc__bo tm-num">BO{{ m.bestOf ?? '—' }}</span>
      <StatusStamp v-if="m.status === 'LIVE'" kind="live" label="LIVE" size="sm" pulse />
      <StatusStamp v-else-if="m.status === 'FORFEIT'" kind="danger" label="FF" size="sm" />
    </span>
    <span
      v-for="r in rows"
      :key="r.side"
      class="bmc__row"
      :class="{ 'is-winner': r.winner, 'is-loser': r.loser, 'is-empty': r.empty, 'is-mine': r.mine }"
    >
      <span class="bmc__side" :class="r.side === 1 ? 'side-a' : 'side-b'" aria-hidden="true" />
      <span class="bmc__seed tm-num">{{ r.seed || '' }}</span>
      <span class="bmc__name" :title="r.name">{{ r.name }}</span>
      <TmIcon v-if="r.winner" class="bmc__check" name="check" :size="13" :stroke="2.5" />
      <span class="bmc__score tm-num">{{ r.score ?? '' }}</span>
    </span>
  </component>
</template>

<style scoped>
.bmc {
  display: flex;
  flex-direction: column;
  width: 100%;
  padding: 0;
  border: 0;
  text-align: left;
  background: var(--border-strong);
  color: var(--text);
  font: inherit;
  cursor: default;
  --chamfer-lg: 12px;
  --frame: 1px;
}

.bmc:focus-visible {
  outline: none;
  box-shadow: none;
  background: var(--focus);
  --frame: 2px;
}

.bmc.is-interactive {
  cursor: pointer;
}

.bmc.is-interactive:hover .bmc__head,
.bmc.is-interactive:hover .bmc__row {
  background: var(--surface-2);
}

.bmc.is-active {
  background: var(--accent);
  --frame: 2px;
}

.bmc.is-live {
  background: var(--live);
}

.bmc.is-ghost {
  opacity: 0.72;
}

.bmc__head {
  display: flex;
  align-items: center;
  gap: 6px;
  height: 22px;
  margin: var(--frame) var(--frame) 0;
  padding: 0 14px 0 8px;
  background: var(--surface-2);
  font-family: var(--font-mono);
  font-size: 0.75rem;
  font-weight: 600;
  letter-spacing: 0.04em;
  color: var(--text-muted);
}

.bmc__no {
  color: var(--text);
}

.bmc__round {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  min-width: 0;
}

.bmc__bo {
  margin-left: auto;
}

.bmc__row {
  display: grid;
  grid-template-columns: 4px 28px minmax(0, 1fr) auto 2.6ch;
  align-items: center;
  gap: 6px;
  height: 30px;
  margin: var(--frame) var(--frame) 0;
  padding-right: 8px;
  background: var(--surface);
  font-size: 0.8125rem;
}

.bmc__row:last-child {
  margin-bottom: var(--frame);
}

.bmc__side {
  align-self: stretch;
  opacity: 0;
}

.side-a { background: var(--side-a); }
.side-b { background: var(--side-b); }

.bmc__row.is-winner .bmc__side,
.bmc__row.is-mine .bmc__side {
  opacity: 1;
}

.bmc__seed {
  font-size: 0.75rem;
  font-weight: 600;
  color: var(--text-muted);
  text-align: right;
}

.bmc__name {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-weight: 500;
}

.bmc__row.is-winner .bmc__name {
  font-weight: 700;
}

.bmc__row.is-loser .bmc__name,
.bmc__row.is-loser .bmc__score {
  color: var(--text-muted);
}

.bmc__row.is-empty .bmc__name {
  color: var(--text-muted);
  font-family: var(--font-mono);
  font-size: 0.75rem;
  letter-spacing: 0.06em;
}

.bmc__row.is-mine {
  background: var(--signal-soft);
}

.bmc__check {
  color: var(--success);
}

.bmc__score {
  font-weight: 700;
  font-size: 0.9375rem;
  text-align: right;
  min-width: 2.6ch;
}
</style>
