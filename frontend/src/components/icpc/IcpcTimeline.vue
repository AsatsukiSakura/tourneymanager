<script setup lang="ts">
import type { IcpcConfigView } from '@/api/types'
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { formatClock } from '@/utils/format'
import { ICPC_STATUS_KIND, icpcStatusLabel } from '@/utils/labels'
import { fmtClock, fmtHm, parseLocal } from './icpcUi'
import StatusStamp from '@/components/StatusStamp.vue'
import TmIcon from '@/components/TmIcon.vue'
import IcpcRuleChips from './IcpcRuleChips.vue'

const props = withDefaults(
  defineProps<{
    config: IcpcConfigView
    serverTime: string
    showingFrozenTruth?: boolean
    compact?: boolean
  }>(),
  {
    showingFrozenTruth: false,
    compact: false,
  },
)

const { t: tr } = useI18n()

const nowLocal = ref(Date.now())
const serverOffsetMs = ref(0)

function syncServerOffset() {
  const parsed = parseLocal(props.serverTime)
  if (parsed !== null) {
    const clientNow = Date.now()
    serverOffsetMs.value = parsed - clientNow
    nowLocal.value = clientNow
  }
}

watch(() => props.serverTime, syncServerOffset, { immediate: true })

let timer: ReturnType<typeof setInterval> | null = null
onMounted(() => {
  timer = setInterval(() => {
    nowLocal.value = Date.now()
  }, 1000)
})
onBeforeUnmount(() => {
  if (timer) clearInterval(timer)
  timer = null
})

const serverNowMs = computed(() => nowLocal.value + serverOffsetMs.value)

const startMs = computed(() => parseLocal(props.config.contestStartAt))
const durationMs = computed(() => Math.max(1, props.config.durationMinutes || 180) * 60_000)
const endMs = computed(() => {
  const explicit = parseLocal(props.config.contestEndAt)
  if (explicit !== null) return explicit
  if (startMs.value !== null) return startMs.value + durationMs.value
  return null
})
const totalSpanMs = computed(() => {
  if (startMs.value !== null && endMs.value !== null && endMs.value > startMs.value) {
    return endMs.value - startMs.value
  }
  return durationMs.value
})
const freezeMs = computed(() => parseLocal(props.config.freezeStartAt))

const hasFreezeBand = computed(() => {
  if (freezeMs.value === null || startMs.value === null || endMs.value === null) return false
  return freezeMs.value > startMs.value && freezeMs.value < endMs.value
})

const freezePct = computed(() => {
  if (!hasFreezeBand.value || startMs.value === null || freezeMs.value === null) return 100
  const raw = ((freezeMs.value - startMs.value) / totalSpanMs.value) * 100
  return Math.min(100, Math.max(0, raw))
})

const freezeBandWidthPct = computed(() => Math.max(0, 100 - freezePct.value))

const elapsedMs = computed(() => {
  const status = props.config.status
  if (status === 'COMPLETED') return totalSpanMs.value
  if (status === 'SETUP') return 0
  if (startMs.value === null) return 0
  return Math.min(totalSpanMs.value, Math.max(0, serverNowMs.value - startMs.value))
})

const remainingMs = computed(() => {
  const status = props.config.status
  if (status === 'COMPLETED') return 0
  if (status === 'SETUP') return totalSpanMs.value
  return Math.max(0, totalSpanMs.value - elapsedMs.value)
})

const startsInMs = computed(() => {
  if (props.config.status !== 'SETUP' || startMs.value === null) return null
  return Math.max(0, startMs.value - serverNowMs.value)
})

const elapsedPct = computed(() => {
  if (props.config.status === 'COMPLETED') return 100
  if (props.config.status === 'SETUP') return 0
  return Math.min(100, Math.max(0, (elapsedMs.value / totalSpanMs.value) * 100))
})

const preFreezeFillPct = computed(() => {
  if (!hasFreezeBand.value) return elapsedPct.value
  return Math.min(elapsedPct.value, freezePct.value)
})

const insideFreezeFillPct = computed(() => {
  if (!hasFreezeBand.value || freezeBandWidthPct.value <= 0) return 0
  const over = Math.max(0, elapsedPct.value - freezePct.value)
  return Math.min(100, (over / freezeBandWidthPct.value) * 100)
})

const nowLabelClampPct = computed(() => Math.min(94, Math.max(6, elapsedPct.value)))

const isUnder10Min = computed(() => props.config.status === 'LIVE' && remainingMs.value > 0 && remainingMs.value < 10 * 60_000)

const remainingToneClass = computed(() => {
  if (props.config.status === 'COMPLETED') return 'is-muted'
  if (props.config.status === 'LIVE' && isUnder10Min.value) return 'is-urgent'
  if (props.config.scoreboardFrozen) return 'is-frozen'
  return ''
})

const primaryLabel = computed(() => {
  if (props.config.status === 'SETUP') return tr('icpc.startsIn')
  return tr('icpc.elapsed')
})

const primaryValue = computed(() => {
  if (props.config.status === 'SETUP') {
    if (startsInMs.value === null) return tr('icpc.notScheduled')
    return fmtClock(startsInMs.value)
  }
  return fmtClock(elapsedMs.value)
})

const secondaryLabel = computed(() => {
  if (props.config.status === 'SETUP') return tr('icpc.durationLabel')
  return tr('icpc.remaining')
})

const secondaryValue = computed(() => {
  if (props.config.status === 'SETUP') return fmtClock(totalSpanMs.value)
  if (props.config.status === 'COMPLETED') return '00:00:00'
  return `-${fmtClock(remainingMs.value)}`
})

interface TickMark {
  key: string
  pct: number
  label: string
  isHour: boolean
}

const ticks = computed<TickMark[]>(() => {
  const totalMin = Math.max(1, Math.round(totalSpanMs.value / 60_000))
  const step = totalMin <= 90 ? 15 : totalMin <= 360 ? 30 : 60
  const result: TickMark[] = []
  for (let m = 0; m <= totalMin; m += step) {
    const isHour = m % 60 === 0
    const pct = (m / totalMin) * 100
    result.push({
      key: `t-${m}`,
      pct,
      label: isHour ? `${m / 60}h` : '',
      isHour,
    })
  }
  if (result.length && result[result.length - 1].pct < 99.5) {
    const h = totalMin / 60
    result.push({
      key: 't-end',
      pct: 100,
      label: Number.isInteger(h) ? `${h}h` : `${h.toFixed(1)}h`,
      isHour: true,
    })
  }
  return result
})

const windowText = computed(() => {
  const startClock = formatClock(props.config.contestStartAt, '')
  const endClock = formatClock(props.config.contestEndAt, '')
  if (!startClock && !endClock) {
    return tr('icpc.windowUnscheduled', { min: props.config.durationMinutes })
  }
  const range = `${startClock || '—'} → ${endClock || '—'} UTC+8`
  if (props.config.freezeStartAt && props.config.freezeMinutesBeforeEnd > 0) {
    return `${range} · ${tr('icpc.freezeAt', { time: formatClock(props.config.freezeStartAt) })} (${props.config.freezeMinutesBeforeEnd} min)`
  }
  return range
})

const freezeTickLabel = computed(() => {
  if (!props.config.freezeStartAt) return ''
  return tr('icpc.freezeAt', { time: formatClock(props.config.freezeStartAt) })
})

const clockAria = computed(() => {
  const statusText = icpcStatusLabel(props.config.status, tr)
  const freezeNote = props.config.scoreboardFrozen ? `, ${tr('icpc.frozen')}` : ''
  return tr('icpc.clockAria', {
    status: statusText,
    elapsed: primaryValue.value,
    remaining: secondaryValue.value,
    freeze: freezeNote,
  })
})
</script>

<template>
  <section
    class="icpc-tl"
    :class="compact ? 'icpc-tl--compact' : 'panel ticket-lg'"
    :aria-label="clockAria"
  >
    <!-- Row 1: Stamps + Clock Readout -->
    <div class="icpc-tl__top">
      <div class="icpc-tl__meta">
        <div class="cluster icpc-tl__stamps">
          <template v-if="config.status === 'SETUP'">
            <StatusStamp :kind="ICPC_STATUS_KIND.SETUP" :label="icpcStatusLabel('SETUP', tr)" />
          </template>
          <template v-else-if="config.status === 'LIVE'">
            <StatusStamp :kind="ICPC_STATUS_KIND.LIVE" :label="icpcStatusLabel('LIVE', tr)" pulse />
            <template v-if="config.scoreboardFrozen">
              <span class="icpc-tl__lock-icon" aria-hidden="true"><TmIcon name="lock" :size="14" /></span>
              <StatusStamp kind="warning" :label="tr('icpc.frozen')" />
            </template>
            <StatusStamp v-else-if="config.scoreboardUnfrozen" kind="accent" :label="tr('icpc.unfrozen')" />
          </template>
          <template v-else>
            <StatusStamp
              v-if="config.scoreboardFrozen"
              :kind="ICPC_STATUS_KIND.COMPLETED"
              :label="icpcStatusLabel('COMPLETED', tr)"
            />
            <StatusStamp v-if="config.scoreboardFrozen" kind="warning" :label="tr('icpc.frozen')" />
            <StatusStamp v-else kind="success" :label="tr('icpc.final')" />
            <span v-if="config.scoreboardFrozen" class="tm-xs tm-secondary">
              {{ tr('icpc.awaitingReveal') }}
            </span>
          </template>
          <StatusStamp v-if="showingFrozenTruth" kind="signal" :label="tr('icpc.juryTruth')" />
        </div>
        <p class="tm-eyebrow icpc-tl__eyebrow">{{ tr('icpc.clockEyebrow') }}</p>
      </div>

      <div class="icpc-tl__readouts" aria-live="off">
        <div class="icpc-tl__fig">
          <span class="tm-eyebrow">{{ primaryLabel }}</span>
          <span class="icpc-tl__clock tm-num">{{ primaryValue }}</span>
        </div>
        <div class="icpc-tl__fig icpc-tl__fig--rem">
          <span class="tm-eyebrow">{{ secondaryLabel }}</span>
          <span class="icpc-tl__rem tm-num" :class="remainingToneClass">{{ secondaryValue }}</span>
        </div>
      </div>
    </div>

    <!-- Row 2: Timeline Progress Bar & Freeze Band -->
    <div class="icpc-tl__bar-wrap">
      <div class="icpc-tl__bar" role="presentation">
        <div class="icpc-tl__track" :class="{ 'is-done': config.status === 'COMPLETED' }">
          <!-- Pre-freeze elapsed fill A -->
          <div
            class="icpc-tl__fill-a"
            :class="{ 'is-done': config.status === 'COMPLETED' }"
            :style="{ '--pct': preFreezeFillPct }"
          />
          <!-- Freeze band + inside-freeze fill B -->
          <div
            v-if="hasFreezeBand"
            class="icpc-tl__freeze-band"
            :class="{ 'is-unfrozen': config.status === 'COMPLETED' && config.scoreboardUnfrozen }"
            :style="{ '--pct': freezeBandWidthPct }"
          >
            <div
              class="icpc-tl__fill-b"
              :class="{ 'is-done': config.status === 'COMPLETED' }"
              :style="{ '--pct': insideFreezeFillPct }"
            />
          </div>
        </div>

        <!-- LIVE now-marker -->
        <template v-if="config.status === 'LIVE'">
          <span class="icpc-tl__now-line" :style="{ '--pct': elapsedPct }" aria-hidden="true" />
          <span class="icpc-tl__now-label tm-num" :style="{ '--pct': nowLabelClampPct }">
            {{ fmtHm(elapsedMs) }}
          </span>
        </template>
      </div>

      <!-- Tick marks & hour labels -->
      <div class="icpc-tl__ticks" aria-hidden="true">
        <span
          v-for="tk in ticks"
          :key="tk.key"
          class="icpc-tl__tick"
          :class="{ 'is-half': !tk.isHour, 'is-end': tk.pct >= 99.5, 'is-start': tk.pct <= 0.5 }"
          :style="{ '--pct': tk.pct }"
        >
          <span class="icpc-tl__tick-stem" />
          <span v-if="tk.label" class="icpc-tl__tick-lbl tm-num">{{ tk.label }}</span>
        </span>

        <span
          v-if="hasFreezeBand && freezeTickLabel"
          class="icpc-tl__freeze-lbl tm-num"
          :style="{ '--pct': Math.min(86, Math.max(12, freezePct)) }"
        >
          <span class="icpc-tl__freeze-sq" />
          <span>{{ freezeTickLabel }}</span>
        </span>
      </div>
    </div>

    <!-- Window summary line -->
    <p class="icpc-tl__window tm-xs tm-num tm-secondary">{{ windowText }}</p>

    <!-- Row 3: Rule Chips (omitted in compact mode where Staff 02 shows live preview) -->
    <IcpcRuleChips
      v-if="!compact"
      :pass="config.passScoreThreshold"
      :penalty="config.penaltyScoreThreshold"
      :penalty-minutes="config.wrongAttemptPenaltyMinutes"
      :solvers="config.solversRequired"
      :max-per-room="config.maxSimultaneousPlayers"
    />
  </section>
</template>

<style scoped>
.icpc-tl {
  padding: 20px 24px;
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.icpc-tl:not(.icpc-tl--compact) {
  border-radius: 0;
  border-color: var(--border-strong);
}

.icpc-tl--compact {
  padding: 14px 16px;
  border: 1px solid var(--border);
  border-radius: var(--radius-panel);
  background: var(--surface-2);
}

.icpc-tl__top {
  display: grid;
  grid-template-columns: 1fr auto;
  gap: 16px 24px;
  align-items: end;
}

.icpc-tl__meta {
  display: flex;
  flex-direction: column;
  gap: 8px;
  min-width: 0;
}

.icpc-tl__stamps {
  --cluster-gap: 6px;
}

.icpc-tl__lock-icon {
  display: inline-flex;
  align-items: center;
  color: var(--warning-text);
}

.icpc-tl__eyebrow {
  margin: 0;
}

.icpc-tl__readouts {
  display: flex;
  align-items: flex-end;
  gap: 24px;
}

.icpc-tl__fig {
  display: flex;
  flex-direction: column;
  align-items: flex-end;
  gap: 4px;
}

.icpc-tl__clock {
  font-size: clamp(1.5rem, 1.1rem + 1.6vw, 2.25rem);
  font-weight: 700;
  line-height: 1;
  color: var(--text);
}

.icpc-tl--compact .icpc-tl__clock {
  font-size: clamp(1.375rem, 1rem + 1.1vw, 1.75rem);
}

.icpc-tl__rem {
  font-size: 1.125rem;
  font-weight: 600;
  line-height: 1;
  color: var(--text-secondary);
}

.icpc-tl__rem.is-frozen {
  color: var(--warning-text);
}

.icpc-tl__rem.is-urgent {
  color: var(--live-text);
}

.icpc-tl__rem.is-muted {
  color: var(--text-muted);
}

/* Progress bar + freeze band */
.icpc-tl__bar-wrap {
  display: flex;
  flex-direction: column;
  gap: 6px;
  padding-top: 16px;
}

.icpc-tl__bar {
  position: relative;
  height: 12px;
}

.icpc-tl__track {
  position: relative;
  width: 100%;
  height: 100%;
  background: var(--surface-3);
  border: 1px solid var(--border-strong);
  border-radius: var(--radius-stamp);
  overflow: hidden;
}

.icpc-tl__fill-a {
  position: absolute;
  left: 0;
  top: 0;
  bottom: 0;
  width: calc(var(--pct, 0) * 1%);
  background: var(--accent);
  transition: width var(--dur-2) var(--ease-out);
}

.icpc-tl__fill-a.is-done {
  background: var(--border-control);
}

.icpc-tl__freeze-band {
  position: absolute;
  right: 0;
  top: 0;
  bottom: 0;
  width: calc(var(--pct, 0) * 1%);
  background: var(--warning-bg);
  border-left: 2px solid var(--warning);
  overflow: hidden;
}

.icpc-tl__freeze-band.is-unfrozen {
  background: var(--surface-3);
  border-left: 2px dashed var(--border-control);
}

.icpc-tl__fill-b {
  position: absolute;
  left: 0;
  top: 0;
  bottom: 0;
  width: calc(var(--pct, 0) * 1%);
  background: var(--warning);
  transition: width var(--dur-2) var(--ease-out);
}

.icpc-tl__fill-b.is-done {
  background: var(--border-control);
}

.icpc-tl__now-line {
  position: absolute;
  top: -5px;
  bottom: -5px;
  left: calc(var(--pct, 0) * 1%);
  width: 2px;
  transform: translateX(-50%);
  background: var(--text);
  pointer-events: none;
}

.icpc-tl__now-label {
  position: absolute;
  bottom: calc(100% + 4px);
  left: calc(var(--pct, 0) * 1%);
  transform: translateX(-50%);
  font-size: 0.75rem;
  font-weight: 600;
  line-height: 1;
  color: var(--text);
  white-space: nowrap;
  pointer-events: none;
}

/* Ticks */
.icpc-tl__ticks {
  position: relative;
  height: 22px;
}

.icpc-tl__tick {
  position: absolute;
  top: 0;
  left: calc(var(--pct, 0) * 1%);
  transform: translateX(-50%);
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 2px;
}

.icpc-tl__tick.is-start {
  transform: none;
  align-items: flex-start;
}

.icpc-tl__tick.is-end {
  transform: translateX(-100%);
  align-items: flex-end;
}

.icpc-tl__tick-stem {
  width: 1px;
  height: 4px;
  background: var(--border-control);
}

.icpc-tl__tick-lbl {
  font-size: 0.75rem;
  line-height: 1;
  color: var(--text-muted);
}

.icpc-tl__freeze-lbl {
  position: absolute;
  top: 4px;
  left: calc(var(--pct, 0) * 1%);
  transform: translateX(-50%);
  display: inline-flex;
  align-items: center;
  gap: 5px;
  font-size: 0.75rem;
  font-weight: 600;
  line-height: 1;
  color: var(--warning-text);
  background: var(--surface);
  padding: 1px 4px;
  border-radius: var(--radius-stamp);
  white-space: nowrap;
}

.icpc-tl--compact .icpc-tl__freeze-lbl {
  background: var(--surface-2);
}

.icpc-tl__freeze-sq {
  width: 6px;
  height: 6px;
  border-radius: 1px;
  background: var(--warning);
  flex: none;
}

.icpc-tl__window {
  margin: 0;
}

@media (max-width: 767px) {
  .icpc-tl {
    padding: 16px;
  }

  .icpc-tl__top {
    grid-template-columns: 1fr;
    gap: 12px;
  }

  .icpc-tl__readouts {
    justify-content: space-between;
    width: 100%;
  }

  .icpc-tl__fig {
    align-items: flex-start;
  }

  .icpc-tl__fig--rem {
    align-items: flex-end;
  }

  .icpc-tl__clock {
    font-size: 1.5rem;
  }

  .icpc-tl__tick.is-half {
    display: none;
  }
}

@media (prefers-reduced-motion: reduce) {
  .icpc-tl__fill-a,
  .icpc-tl__fill-b {
    transition: none;
  }
}
</style>
