<script setup lang="ts">
import type { MatchGame } from '@/api/types'
import type { ApiError } from '@/api/client'
import type { ObsSnapshot } from '@/api/types'
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRoute } from 'vue-router'
import { obs as obsApi, toApiError } from '@/api'
import { useLocaleStore } from '@/stores/locale'
import { formatClock, formatSeed, hasCjk } from '@/utils/format'
import { bracketSectionLabel, sortSlots } from '@/utils/labels'
import SlotTicket from '@/components/SlotTicket.vue'

/**
 * Standalone broadcast overlay (always "Control room" dark). No app chrome.
 * URL: /obs/:tournamentId?match=<matchId>&bg=1&debug=1&motion=0&lang=ja
 * Polls GET /api/obs/tournaments/:id every 5s; keeps the last good snapshot on failure and
 * never renders errors (only a small chip with ?debug=1).
 */
const POLL_MS = 5000
const STAGE_W = 1920
const STAGE_H = 1080

const { t: tr, locale } = useI18n()
const localeStore = useLocaleStore()
const route = useRoute()

watch(
  () => route.query.lang,
  (lang) => {
    if (typeof lang === 'string' && lang.trim()) localeStore.setOverride(lang)
    else localeStore.clearOverride()
  },
  { immediate: true },
)
const tournamentId = computed(() => String(route.params.tournamentId))
const pinnedMatch = computed(() => {
  const v = route.query.match ?? route.query.matchId
  return typeof v === 'string' && /^\d+$/.test(v) ? v : null
})
const opaque = computed(() => route.query.bg === '1')
const debug = computed(() => route.query.debug === '1')
const noMotion = computed(() => route.query.motion === '0')

const snapshot = ref<ObsSnapshot | null>(null)
const ready = ref(false)
const lastError = ref<ApiError | null>(null)
const lastOk = ref<Date | null>(null)
const scale = ref(1)

let timer: ReturnType<typeof setTimeout> | undefined
let controller: AbortController | null = null
let disposed = false

async function poll() {
  if (disposed) return
  if (controller) controller.abort()
  const request = new AbortController()
  controller = request
  try {
    const data = await obsApi.snapshot(
      tournamentId.value,
      pinnedMatch.value ? { matchId: pinnedMatch.value } : {},
      { signal: controller.signal },
    )
    if (disposed || controller !== request) return
    snapshot.value = data
    lastOk.value = new Date()
    lastError.value = null
    ready.value = true
  } catch (e) {
    const err = toApiError(e)
    if (err.code === 'ABORTED' || disposed || controller !== request) return
    lastError.value = err
    if (debug.value) console.warn('[obs] snapshot failed:', err.status, err.code)
  } finally {
    if (!disposed && controller === request) timer = setTimeout(poll, POLL_MS)
  }
}

watch([tournamentId, pinnedMatch], () => {
  clearTimeout(timer)
  snapshot.value = null
  ready.value = false
  lastError.value = null
  lastOk.value = null
  poll()
})

function fit() {
  scale.value = Math.min(window.innerWidth / STAGE_W, window.innerHeight / STAGE_H)
}

onMounted(() => {
  document.documentElement.classList.add('obs-mode')
  fit()
  window.addEventListener('resize', fit)
  poll()
})

onBeforeUnmount(() => {
  disposed = true
  if (timer) clearTimeout(timer)
  if (controller) controller.abort()
  window.removeEventListener('resize', fit)
  document.documentElement.classList.remove('obs-mode')
  localeStore.clearOverride()
})

const t = computed(() => snapshot.value?.tournament || null)
const m = computed(() => snapshot.value?.match || null)
const pool = computed(() => {
  const p = snapshot.value?.mappool || m.value?.mappool || null
  return p && p.published !== false ? p : null
})

function side(n: 1 | 2) {
  const match = m.value
  if (!match) return null
  const e = n === 1 ? match.entrant1 : match.entrant2
  const bye = n === 1 ? match.slot1Bye : match.slot2Bye
  return {
    id: e?.entrantId ?? null,
    name: e?.displayName || (bye ? 'BYE' : 'TBD'),
    seed: e ? formatSeed(e.seed) : null,
    score: (n === 1 ? match.entrant1Score : match.entrant2Score) ?? 0,
    empty: !e,
  }
}
const a = computed(() => side(1))
const b = computed(() => side(2))

function nameSize(name: string) {
  const units = Array.from(name || '').reduce((n, ch) => n + (hasCjk(ch) ? 2 : 1), 0)
  if (units <= 12) return 32
  if (units <= 16) return 26
  return 22
}

const roundText = computed(() => {
  const match = m.value
  if (!match) return ''
  const parts = []
  if (match.section && match.section !== 'WINNERS') parts.push(bracketSectionLabel(match.section, tr))
  parts.push(match.roundName || match.stageName || '')
  return parts.filter(Boolean).join(' · ')
})

const countedGames = computed(() =>
  (m.value?.games || [])
    .filter((g) => g.status === 'ACTIVE')
    .sort((x, y) => (x.gameIndex ?? 0) - (y.gameIndex ?? 0)),
)
const gameNo = computed(() => countedGames.value.length + (m.value?.status === 'LIVE' ? 1 : 0))

const winnerSide = (g: MatchGame) => (g.winnerEntrantId == null ? 0 : g.winnerEntrantId === a.value?.id ? 1 : g.winnerEntrantId === b.value?.id ? 2 : 0)

const banPicks = computed(() =>
  [...(m.value?.banPicks || [])].sort((x, y) => (x.actionOrder ?? 0) - (y.actionOrder ?? 0) || x.id - y.id),
)

const slotStates = computed(() => {
  const map = new Map()
  for (const bp of banPicks.value) {
    const s = bp.entrantId === a.value?.id ? 'A' : bp.entrantId === b.value?.id ? 'B' : '?'
    map.set(bp.slotId, { phase: bp.phase, side: s })
  }
  return map
})
const playedSlots = computed(() => {
  const map = new Map()
  for (const g of countedGames.value) if (g.slotId != null) map.set(g.slotId, winnerSide(g))
  return map
})
const currentSlotId = computed(() => {
  const games = [...(m.value?.games || [])].sort((x, y) => (y.gameIndex ?? 0) - (x.gameIndex ?? 0))
  return m.value?.status === 'LIVE' && games[0] ? games[0].slotId : null
})
const poolSlots = computed(() => sortSlots(pool.value?.slots || []))

const statusLabel = computed(() => {
  const s = m.value?.status
  return s === 'LIVE' ? tr('obs.statusLive') : s === 'COMPLETED' ? tr('obs.statusFinal') : s === 'FORFEIT' ? tr('obs.statusForfeit') : s === 'SCHEDULED' ? tr('obs.statusUpNext') : ''
})
const firstTo = computed(() => (m.value?.bestOf ? Math.floor(m.value.bestOf / 2) + 1 : null))
</script>

<template>
  <div
    class="obs"
    data-theme="dark"
    :class="{ 'is-opaque': opaque, 'no-motion': noMotion, 'is-ready': ready }"
    aria-live="off"
  >
    <div class="obs__stage" :style="{ transform: `scale(${scale})` }">
      <template v-if="ready && t">
        <!-- Tournament lockup -->
        <div class="plate lockup">
          <svg class="lockup__tile" viewBox="0 0 32 32" aria-hidden="true">
            <path d="M0 0h24l8 8v24H0z" fill="#C9F24E" />
            <path d="M7 9.5h6.5v5M7 22.5h6.5v-5M13.5 16H21" fill="none" stroke="#0B0E13" stroke-width="2.5" stroke-linecap="round" stroke-linejoin="round" />
            <circle cx="24" cy="16" r="2.75" fill="#6E86FF" />
          </svg>
          <div class="lockup__text">
            <span class="lockup__name" :class="{ 'has-cjk': hasCjk(t.name) }">{{ t.name }}</span>
            <span class="lockup__meta mono">{{ roundText || 'TOURNEY MANAGER' }}</span>
          </div>
        </div>

        <template v-if="m && a && b">
          <!-- B/P sequence -->
          <div v-if="banPicks.length" class="plate bp">
            <span class="bp__title mono">{{ tr('obs.pickBan') }}</span>
            <ol class="bp__list">
              <li v-for="bp in banPicks" :key="bp.id" class="bp__chip" :class="[`is-${(bp.phase || '').toLowerCase()}`, bp.entrantId === a?.id ? 'side-a' : 'side-b']">
                <span class="bp__phase mono">{{ bp.phase === 'BAN' ? 'BAN' : 'PICK' }} {{ bp.entrantId === a?.id ? 'A' : 'B' }}</span>
                <SlotTicket v-if="bp.slot" :label="bp.slot.label" :category="bp.slot.category" size="md" />
                <span v-else class="mono">—</span>
              </li>
            </ol>
          </div>

          <!-- Game strip -->
          <div v-if="countedGames.length" class="strip">
            <div v-for="g in countedGames" :key="g.id" class="strip__tile" :class="`w-${winnerSide(g)}`">
              <SlotTicket v-if="g.slotLabel" :label="g.slotLabel" size="md" />
              <span v-else class="mono strip__idx">G{{ g.gameIndex }}</span>
              <span class="strip__win mono">{{ winnerSide(g) === 1 ? 'A' : winnerSide(g) === 2 ? 'B' : '—' }}</span>
            </div>
          </div>

          <!-- Scorebug -->
          <div class="plate bug">
            <div class="bug__side bug__side--a" :class="{ 'is-empty': a.empty }">
              <span class="bug__bar" />
              <div class="bug__who">
                <span class="bug__name" :class="{ 'has-cjk': hasCjk(a.name) }" :style="{ fontSize: `${nameSize(a.name)}px` }">{{ a.name }}</span>
                <span class="bug__meta mono">{{ tr('obs.sideA') }}<template v-if="a.seed"> · {{ a.seed }}</template></span>
              </div>
            </div>
            <div class="bug__center">
              <div class="bug__score mono">
                <span class="bug__digit" :class="{ 'is-lead': a.score > b.score }">{{ a.score }}</span>
                <span class="bug__dash">–</span>
                <span class="bug__digit" :class="{ 'is-lead': b.score > a.score }">{{ b.score }}</span>
              </div>
              <div class="bug__info mono">
                BO{{ m.bestOf ?? '—' }}<template v-if="m.status === 'LIVE' && gameNo"> · {{ tr('obs.gameNo', { n: gameNo }) }}</template><template v-else-if="firstTo && m.status === 'SCHEDULED'"> · FT{{ firstTo }}</template>
              </div>
              <span v-if="statusLabel" class="bug__pill mono" :class="{ 'is-live': m.status === 'LIVE' }">
                <span v-if="m.status === 'LIVE'" class="bug__dot" />{{ statusLabel }}
              </span>
            </div>
            <div class="bug__side bug__side--b" :class="{ 'is-empty': b.empty }">
              <div class="bug__who">
                <span class="bug__name" :class="{ 'has-cjk': hasCjk(b.name) }" :style="{ fontSize: `${nameSize(b.name)}px` }">{{ b.name }}</span>
                <span class="bug__meta mono"><template v-if="b.seed">{{ b.seed }} · </template>{{ tr('obs.sideB') }}</span>
              </div>
              <span class="bug__bar" />
            </div>
          </div>

          <div v-if="m.status === 'SCHEDULED' && m.scheduledAt" class="plate sched mono">
            {{ tr('obs.startsAt', { time: formatClock(m.scheduledAt) }) }}
          </div>
        </template>

        <!-- No match: standby plate -->
        <div v-else class="plate standby">
          <span class="standby__big">{{ tr('obs.brb') }}</span>
          <span class="mono standby__sub">{{ tr('obs.standbySub') }}</span>
        </div>

        <!-- Mappool rail -->
        <div v-if="pool && poolSlots.length" class="plate rail">
          <div class="rail__head mono">{{ tr('obs.mappool') }}<template v-if="snapshot?.stageName"> · {{ snapshot.stageName }}</template></div>
          <ol class="rail__list">
            <li
              v-for="s in poolSlots"
              :key="s.id"
              class="rail__row"
              :class="{
                'is-ban': slotStates.get(s.id)?.phase === 'BAN',
                'is-pick-a': slotStates.get(s.id)?.phase === 'PICK' && slotStates.get(s.id)?.side === 'A',
                'is-pick-b': slotStates.get(s.id)?.phase === 'PICK' && slotStates.get(s.id)?.side === 'B',
                'is-current': currentSlotId === s.id,
              }"
            >
              <SlotTicket :label="s.label" :category="s.category" size="lg" />
              <span class="rail__title">{{ s.title || '—' }}</span>
              <span class="rail__state mono">
                <template v-if="slotStates.get(s.id)">{{ slotStates.get(s.id).phase }} {{ slotStates.get(s.id).side }}</template>
                <template v-else-if="playedSlots.has(s.id)">{{ tr('obs.win', { side: playedSlots.get(s.id) === 1 ? 'A' : playedSlots.get(s.id) === 2 ? 'B' : '—' }) }}</template>
              </span>
            </li>
          </ol>
        </div>
      </template>

      <div v-if="debug" class="debug mono">
        <div class="debug__safe" />
        <span>OBS · T{{ tournamentId }}<template v-if="pinnedMatch"> · M{{ pinnedMatch }}</template></span>
        <span>{{ lastError ? `ERR ${lastError.status || lastError.code}` : ready ? 'OK' : 'WAITING' }}</span>
        <span v-if="lastOk">{{ lastOk.toLocaleTimeString(locale, { hour12: false }) }}</span>
      </div>
    </div>
  </div>
</template>

<style>
html.obs-mode,
html.obs-mode body {
  background: transparent !important;
  overflow: hidden !important;
  min-height: 0;
}

html.obs-mode body {
  cursor: none;
}
</style>

<style scoped>
.obs {
  --plate: var(--obs-plate);
  --line: var(--obs-line);
  position: fixed;
  inset: 0;
  overflow: hidden;
  background: transparent;
  color: var(--obs-text);
  font-family: var(--font-sans);
}

.obs.is-opaque {
  background-color: #0B0E13;
  background-image: linear-gradient(rgba(243, 241, 234, 0.04) 1px, transparent 1px),
    linear-gradient(90deg, rgba(243, 241, 234, 0.04) 1px, transparent 1px);
  background-size: 48px 48px;
}

.obs__stage {
  position: absolute;
  top: 0;
  left: 0;
  width: 1920px;
  height: 1080px;
  transform-origin: 0 0;
}

.mono {
  font-family: var(--font-mono);
  font-variant-numeric: tabular-nums;
  letter-spacing: 0.08em;
  text-transform: uppercase;
}

.plate {
  position: absolute;
  background: var(--plate);
  border: 1px solid var(--line);
  clip-path: polygon(0 0, calc(100% - 12px) 0, 100% 12px, 100% 100%, 0 100%);
  animation: obs-in 200ms cubic-bezier(0.2, 0.7, 0.2, 1) both;
}

.no-motion .plate,
.no-motion * {
  animation: none !important;
  transition: none !important;
}

@keyframes obs-in {
  from {
    opacity: 0;
    transform: translateY(8px);
  }
  to {
    opacity: 1;
    transform: none;
  }
}

/* Lockup */
.lockup {
  left: 48px;
  top: 48px;
  display: flex;
  align-items: center;
  gap: 16px;
  padding: 14px 28px 14px 16px;
  max-width: 760px;
}

.lockup__tile {
  width: 44px;
  height: 44px;
  flex: none;
}

.lockup__text {
  display: flex;
  flex-direction: column;
  gap: 4px;
  min-width: 0;
}

.lockup__name {
  font-size: 26px;
  font-weight: 800;
  font-stretch: 115%;
  letter-spacing: -0.01em;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.lockup__name.has-cjk {
  letter-spacing: normal;
}

.lockup__meta {
  font-size: 16px;
  color: var(--obs-muted);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

/* Scorebug */
.bug {
  left: 400px;
  bottom: 48px;
  width: 1120px;
  height: 120px;
  display: grid;
  grid-template-columns: minmax(0, 1fr) 260px minmax(0, 1fr);
  align-items: stretch;
}

.bug__side {
  display: flex;
  align-items: center;
  gap: 18px;
  min-width: 0;
}

.bug__side--b {
  justify-content: flex-end;
  text-align: right;
}

.bug__bar {
  align-self: stretch;
  width: 10px;
  flex: none;
}

.bug__side--a .bug__bar {
  background: var(--obs-side-a);
}

.bug__side--b .bug__bar {
  background: var(--obs-side-b);
}

.bug__who {
  display: flex;
  flex-direction: column;
  gap: 6px;
  min-width: 0;
  padding: 0 6px;
}

.bug__name {
  font-weight: 800;
  font-stretch: 115%;
  letter-spacing: -0.01em;
  line-height: 1.05;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.bug__name.has-cjk {
  letter-spacing: normal;
}

.is-empty .bug__name {
  color: var(--obs-muted);
}

.bug__meta {
  font-size: 16px;
  color: var(--obs-muted);
}

.bug__side--a .bug__meta {
  color: var(--obs-side-a);
}

.bug__side--b .bug__meta {
  color: var(--obs-side-b);
}

.bug__center {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 4px;
  border-left: 1px solid var(--line);
  border-right: 1px solid var(--line);
  background: rgba(18, 22, 29, 0.9);
}

.bug__score {
  display: flex;
  align-items: center;
  gap: 14px;
  font-size: 56px;
  font-weight: 700;
  line-height: 1;
  letter-spacing: 0;
}

.bug__digit {
  min-width: 1.2ch;
  text-align: center;
  transition: color 200ms;
}

.bug__digit.is-lead {
  color: var(--obs-side-a);
}

.bug__dash {
  color: var(--obs-muted);
}

.bug__info {
  font-size: 15px;
  color: var(--obs-muted);
}

.bug__pill {
  /* In-flow above the score: the plate's chamfer clip-path would cut off anything outside its box. */
  order: -1;
  display: inline-flex;
  align-items: center;
  gap: 8px;
  height: 24px;
  padding: 0 12px;
  font-size: 14px;
  font-weight: 700;
  background: #252C38;
  color: var(--obs-text);
}

.bug__pill.is-live {
  background: var(--obs-live);
  color: var(--obs-live-on);
}

.bug__dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  background: var(--obs-live-on);
  animation: tm-pulse 1.6s ease-in-out infinite;
}

.sched {
  left: 860px;
  bottom: 176px;
  width: 200px;
  padding: 8px 0;
  text-align: center;
  font-size: 15px;
  color: var(--obs-muted);
}

/* Game strip */
.strip {
  position: absolute;
  left: 400px;
  bottom: 180px;
  width: 1120px;
  display: flex;
  justify-content: center;
  gap: 8px;
}

.strip__tile {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 6px 10px;
  background: var(--plate);
  border: 1px solid var(--line);
  border-top-width: 3px;
}

.strip__tile.w-1 {
  border-top-color: var(--obs-side-a);
}

.strip__tile.w-2 {
  border-top-color: var(--obs-side-b);
}

.strip__win {
  font-size: 15px;
  font-weight: 700;
}

.w-1 .strip__win {
  color: var(--obs-side-a);
}

.w-2 .strip__win {
  color: var(--obs-side-b);
}

.strip__idx {
  font-size: 14px;
}

/* B/P board */
.bp {
  left: 48px;
  top: 150px;
  width: 300px;
  padding: 14px 16px 16px;
}

.bp__title {
  display: block;
  font-size: 15px;
  color: var(--obs-muted);
  margin-bottom: 10px;
}

.bp__list {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.bp__chip {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  padding: 6px 10px;
  border-left: 4px solid var(--obs-side-b);
  background: rgba(243, 241, 234, 0.04);
}

.bp__chip.side-a {
  border-left-color: var(--obs-side-a);
}

.bp__chip.is-ban {
  opacity: 0.6;
}

.bp__phase {
  font-size: 14px;
  font-weight: 700;
}

.is-ban .bp__phase {
  color: #FF9BA5;
}

/* Mappool rail */
.rail {
  right: 48px;
  top: 150px;
  width: 420px;
  padding: 14px 0 10px;
}

.rail__head {
  padding: 0 16px 10px;
  font-size: 16px;
  color: var(--obs-muted);
  border-bottom: 1px solid var(--line);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.rail__list {
  display: flex;
  flex-direction: column;
}

.rail__row {
  position: relative;
  display: grid;
  grid-template-columns: 52px minmax(0, 1fr) auto;
  align-items: center;
  gap: 12px;
  height: 46px;
  padding: 0 16px;
  border-bottom: 1px solid rgba(243, 241, 234, 0.06);
  transition: opacity 180ms;
}

.rail__row::after {
  content: '';
  position: absolute;
  right: 0;
  top: 6px;
  bottom: 6px;
  width: 6px;
  background: transparent;
  transition: background-color 180ms;
}

.rail__title {
  font-size: 19px;
  font-weight: 600;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.rail__state {
  font-size: 13px;
  font-weight: 700;
  color: var(--obs-muted);
}

.rail__row.is-ban {
  opacity: 0.4;
}

.rail__row.is-ban .rail__title {
  text-decoration: line-through;
}

.rail__row.is-pick-a::after {
  background: var(--obs-side-a);
}

.rail__row.is-pick-a .rail__state {
  color: var(--obs-side-a);
}

.rail__row.is-pick-b::after {
  background: var(--obs-side-b);
}

.rail__row.is-pick-b .rail__state {
  color: var(--obs-side-b);
}

.rail__row.is-current {
  background: rgba(201, 242, 78, 0.1);
}

/* Standby */
.standby {
  left: 560px;
  bottom: 48px;
  width: 800px;
  padding: 26px 32px;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 10px;
}

.standby__big {
  font-size: 56px;
  font-weight: 800;
  font-stretch: 120%;
  letter-spacing: -0.02em;
  line-height: 1;
}

.standby__sub {
  font-size: 16px;
  color: var(--obs-muted);
}

/* Debug */
.debug {
  position: absolute;
  top: 8px;
  right: 8px;
  display: flex;
  gap: 10px;
  padding: 4px 10px;
  font-size: 13px;
  background: rgba(0, 0, 0, 0.6);
  color: #C9F24E;
}

.debug__safe {
  position: fixed;
  inset: 48px;
  border: 1px dashed rgba(201, 242, 78, 0.5);
  pointer-events: none;
}

@media (prefers-reduced-motion: reduce) {
  .plate,
  .bug__dot {
    animation: none;
  }
}
</style>
