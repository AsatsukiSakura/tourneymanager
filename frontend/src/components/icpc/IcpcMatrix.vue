<script setup lang="ts">
import type { IcpcCellResult, IcpcProblemView, IcpcTeamStanding } from '@/api/types'
import { computed, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { useIsMobile } from '@/composables/useMediaQuery'
import { formatDecimal } from '@/utils/format'
import { icpcCellStatusLabel } from '@/utils/labels'
import { modBadgeLabel, modCategory, safeBalloonColor } from './icpcUi'
import SlotTicket from '@/components/SlotTicket.vue'
import TmIcon from '@/components/TmIcon.vue'
import EmptyState from '@/components/EmptyState.vue'
import IcpcCell from './IcpcCell.vue'

const props = withDefaults(
  defineProps<{
    problems: IcpcProblemView[]
    standings: IcpcTeamStanding[]
    solversRequired: number
    myEntrantId?: number | null
    highlightMine?: boolean
    query?: string
    mode?: 'public' | 'jury'
    changedCells?: ReadonlySet<string>
  }>(),
  {
    myEntrantId: null,
    highlightMine: true,
    query: '',
    mode: 'public',
    changedCells: undefined,
  },
)

const emit = defineEmits<{
  'select-cell': [entrantId: number, problemId: number]
  'select-problem': [problemId: number]
}>()

const { t: tr } = useI18n()
const isMobile = useIsMobile()
const scrollWrap = ref<HTMLElement | null>(null)

const normalizedQuery = computed(() => props.query.trim().toLowerCase())

const filteredStandings = computed(() => {
  const q = normalizedQuery.value
  if (!q) return props.standings
  return props.standings.filter((row) => {
    const name = row.displayName.toLowerCase()
    const tag = (row.tag || '').toLowerCase()
    return name.includes(q) || tag.includes(q)
  })
})

const totalColSpan = computed(() => (isMobile.value ? 2 : 4) + props.problems.length)
const footColSpan = computed(() => (isMobile.value ? 2 : 4))

function cellFor(row: IcpcTeamStanding, problem: IcpcProblemView): IcpcCellResult {
  const found = row.cells.find((c) => c.problemId === problem.id)
  if (found) return found
  return {
    problemId: problem.id,
    problemCode: problem.code,
    cellStatus: 'UNATTEMPTED',
    solved: false,
    firstBlood: false,
    solveMinute: null,
    penaltyMinutes: 0,
    passCount: 0,
    wrongAttempts: 0,
    nearMissAttempts: 0,
    pendingFrozenCount: 0,
    passes: [],
  }
}

function isCellInteractive(cell: IcpcCellResult): boolean {
  if (props.mode === 'jury') return true
  return cell.cellStatus !== 'UNATTEMPTED'
}

function isCellChanged(entrantId: number, problemId: number): boolean {
  return !!props.changedCells?.has(`${entrantId}:${problemId}`)
}

function problemAria(p: IcpcProblemView): string {
  return tr('icpc.problemHeaderAria', {
    code: p.code,
    artist: p.artist,
    title: p.title,
    solved: p.solvedCount,
    tried: p.attemptedTeams,
  })
}

function scrollToMine() {
  if (!props.myEntrantId || !scrollWrap.value) return
  const el = scrollWrap.value.querySelector<HTMLElement>(`tr[data-entrant-id="${props.myEntrantId}"]`)
  if (!el) return
  el.scrollIntoView({ block: 'center', inline: 'nearest' })
  el.focus({ preventScroll: true })
}

defineExpose({ scrollToMine })

const legendItems = computed(() => [
  { key: 'FIRST_BLOOD', cls: 'is-fb ticket', label: icpcCellStatusLabel('FIRST_BLOOD', tr) },
  { key: 'SOLVED', cls: 'is-solved', label: icpcCellStatusLabel('SOLVED', tr) },
  { key: 'PARTIAL', cls: 'is-partial', label: icpcCellStatusLabel('PARTIAL', tr) },
  { key: 'FROZEN_PENDING', cls: 'is-frozen', label: icpcCellStatusLabel('FROZEN_PENDING', tr) },
  { key: 'ATTEMPTED', cls: 'is-wrong', label: icpcCellStatusLabel('ATTEMPTED', tr) },
  { key: 'SAFE', cls: 'is-safe', label: tr('icpc.legendSafeMiss') },
])
</script>

<template>
  <div class="icpc-mx-wrap">
    <EmptyState
      v-if="!problems.length"
      icon="grid"
      :title="tr('icpc.noProblems')"
      :description="tr('icpc.noProblemsDesc')"
    />
    <EmptyState
      v-else-if="!standings.length"
      icon="users"
      :title="tr('icpc.noTeams')"
      :description="tr('icpc.noTeamsDesc')"
    />
    <template v-else>
      <div class="panel icpc-mx">
        <div ref="scrollWrap" class="icpc-mx__scroll">
          <table class="icpc-mx__table">
            <thead>
              <tr>
                <th scope="col" class="icpc-mx__th icpc-mx__col-rank icpc-mx__sticky icpc-mx__corner">#</th>
                <th scope="col" class="icpc-mx__th icpc-mx__col-team icpc-mx__sticky icpc-mx__corner">
                  {{ tr('icpc.colTeam') }}
                </th>
                <th scope="col" class="icpc-mx__th icpc-mx__col-solved icpc-mx__sticky icpc-mx__corner only-desktop-cell">
                  {{ tr('icpc.colSolved') }}
                </th>
                <th scope="col" class="icpc-mx__th icpc-mx__col-pen icpc-mx__sticky icpc-mx__corner icpc-mx__divider only-desktop-cell">
                  {{ tr('icpc.colPenalty') }}
                </th>
                <th v-for="p in problems" :key="p.id" scope="col" class="icpc-mx__ph">
                  <button
                    type="button"
                    class="icpc-mx__ph-btn"
                    :style="{ '--balloon': safeBalloonColor(p.balloonColor) }"
                    :aria-label="problemAria(p)"
                    :title="`${p.code} · ${p.artist} - ${p.title} [${p.version}]`"
                    @click="emit('select-problem', p.id)"
                  >
                    <span class="icpc-mx__ph-code">{{ p.code }}</span>
                    <SlotTicket
                      size="sm"
                      :category="modCategory(p.modSpec)"
                      :label="modBadgeLabel(p.modSpec)"
                    />
                    <span class="icpc-mx__ph-sr tm-num">
                      <TmIcon name="star" :size="10" />
                      <span>{{ p.starRating != null ? formatDecimal(p.starRating, 2) : '—' }}</span>
                    </span>
                    <span class="icpc-mx__ph-ratio tm-num">{{ p.solvedCount }}/{{ p.attemptedTeams }}</span>
                  </button>
                </th>
              </tr>
            </thead>

            <tbody>
              <tr v-if="!filteredStandings.length">
                <td :colspan="totalColSpan" class="icpc-mx__empty-row">
                  <EmptyState compact icon="search" :title="tr('icpc.noTeamMatch')" />
                </td>
              </tr>

              <tr
                v-for="row in filteredStandings"
                :key="row.entrantId"
                :data-entrant-id="row.entrantId"
                tabindex="-1"
                class="icpc-mx__row"
                :class="{ 'is-mine': highlightMine && myEntrantId === row.entrantId }"
              >
                <td
                  class="icpc-mx__td icpc-mx__col-rank icpc-mx__sticky tm-num"
                  :title="row.tied ? tr('icpc.tied') : undefined"
                >
                  <span class="icpc-mx__rank">{{ row.rank }}</span>
                </td>

                <td class="icpc-mx__td icpc-mx__col-team icpc-mx__sticky">
                  <div class="icpc-mx__team-line">
                    <span v-if="row.tag" class="icpc-mx__tag tm-num">[{{ row.tag }}]</span>
                    <span class="icpc-mx__tname" :title="row.displayName">{{ row.displayName }}</span>
                    <span
                      v-if="mode === 'jury' && row.violationCount > 0"
                      class="icpc-mx__viol tm-num"
                      :title="tr('icpc.violations')"
                    >
                      <TmIcon name="alert" :size="12" />{{ row.violationCount }}
                    </span>
                  </div>
                  <div class="icpc-mx__mob-meta tm-num">
                    {{ row.solvedCount }} · {{ row.totalPenaltyMinutes }}'
                  </div>
                </td>

                <td class="icpc-mx__td icpc-mx__col-solved icpc-mx__sticky tm-num only-desktop-cell">
                  <span class="icpc-mx__solved">{{ row.solvedCount }}</span>
                </td>

                <td class="icpc-mx__td icpc-mx__col-pen icpc-mx__sticky icpc-mx__divider tm-num only-desktop-cell">
                  {{ row.totalPenaltyMinutes }}
                </td>

                <td v-for="p in problems" :key="p.id" class="icpc-mx__td icpc-mx__col-prob">
                  <IcpcCell
                    :cell="cellFor(row, p)"
                    :solvers-required="solversRequired"
                    :interactive="isCellInteractive(cellFor(row, p))"
                    :team-name="row.displayName"
                    :problem-code="p.code"
                    :changed="isCellChanged(row.entrantId, p.id)"
                    @select="emit('select-cell', row.entrantId, p.id)"
                  />
                </td>
              </tr>
            </tbody>

            <tfoot class="icpc-mx__foot">
              <tr>
                <th scope="row" :colspan="footColSpan" class="icpc-mx__foot-lbl icpc-mx__sticky icpc-mx__divider">
                  <span class="tm-eyebrow">{{ tr('icpc.footSolved') }}</span>
                </th>
                <td v-for="p in problems" :key="`fs-${p.id}`" class="icpc-mx__foot-val tm-num">
                  <span :class="p.solvedCount > 0 ? 'icpc-mx__foot-ok' : 'tm-muted'">{{ p.solvedCount }}</span>
                </td>
              </tr>
              <tr>
                <th scope="row" :colspan="footColSpan" class="icpc-mx__foot-lbl icpc-mx__sticky icpc-mx__divider">
                  <span class="tm-eyebrow">{{ tr('icpc.footTried') }}</span>
                </th>
                <td v-for="p in problems" :key="`ft-${p.id}`" class="icpc-mx__foot-val tm-num">
                  <span class="tm-secondary">{{ p.attemptedTeams }}</span>
                  <span v-if="p.pendingFrozenCount > 0" class="icpc-mx__foot-frozen"> ?{{ p.pendingFrozenCount }}</span>
                </td>
              </tr>
              <tr>
                <th scope="row" :colspan="footColSpan" class="icpc-mx__foot-lbl icpc-mx__sticky icpc-mx__divider">
                  <span class="tm-eyebrow">{{ tr('icpc.footFirstBlood') }}</span>
                </th>
                <td v-for="p in problems" :key="`fb-${p.id}`" class="icpc-mx__foot-val tm-num">
                  <span
                    v-if="p.firstBloodMinute !== null"
                    class="icpc-mx__foot-fb"
                    :title="`${p.firstBloodTeamName || ''} · ${p.firstBloodMinute} min`"
                  >
                    <span class="icpc-mx__fb-sq" aria-hidden="true" />
                    <span>{{ p.firstBloodMinute }}'</span>
                  </span>
                  <span v-else class="tm-muted">—</span>
                </td>
              </tr>
            </tfoot>
          </table>
        </div>
      </div>

      <!-- Matrix Legend -->
      <div class="icpc-legend" :aria-label="tr('icpc.legendAria')">
        <ul class="cluster icpc-legend__items">
          <li v-for="item in legendItems" :key="item.key" class="icpc-legend__item tm-xs tm-secondary">
            <span class="icpc-legend__swatch" :class="item.cls" aria-hidden="true" />
            <span>{{ item.label }}</span>
          </li>
        </ul>
        <p class="tm-xs tm-num tm-muted">{{ tr('icpc.legendSigns') }}</p>
      </div>
    </template>
  </div>
</template>

<style scoped>
.icpc-mx-wrap {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.icpc-mx {
  overflow: hidden;
}

.icpc-mx__scroll {
  overflow: auto;
  max-height: calc(100dvh - 200px);
  min-height: 320px;
  overscroll-behavior: contain;
}

.icpc-mx__table {
  border-collapse: separate;
  border-spacing: 0;
  width: max-content;
  min-width: 100%;
  font-size: 0.875rem;
}

/* Header */
.icpc-mx__th {
  position: sticky;
  top: 0;
  z-index: 2;
  background: var(--surface-2);
  border-bottom: 1px solid var(--border-strong);
  font-family: var(--font-mono);
  font-size: 0.75rem;
  font-weight: 600;
  text-transform: uppercase;
  letter-spacing: 0.06em;
  color: var(--text-muted);
  vertical-align: bottom;
  padding: 10px 8px;
  white-space: nowrap;
}

.icpc-mx__corner {
  z-index: 3;
}

.icpc-mx__sticky {
  position: sticky;
  z-index: 1;
  background: var(--surface);
}

.icpc-mx__th.icpc-mx__sticky {
  background: var(--surface-2);
}

.icpc-mx__col-rank {
  width: 48px;
  min-width: 48px;
  max-width: 48px;
  left: 0;
  text-align: center;
}

.icpc-mx__col-team {
  width: 196px;
  min-width: 160px;
  max-width: 220px;
  left: 48px;
  text-align: left;
}

.icpc-mx__col-solved {
  width: 52px;
  min-width: 52px;
  max-width: 52px;
  left: 244px;
  text-align: center;
}

.icpc-mx__col-pen {
  width: 76px;
  min-width: 76px;
  max-width: 76px;
  left: 296px;
  text-align: right;
}

.icpc-mx__divider {
  box-shadow: inset -1px 0 0 var(--border-strong);
}

/* Problem header */
.icpc-mx__ph {
  position: sticky;
  top: 0;
  z-index: 2;
  width: 64px;
  min-width: 64px;
  height: 96px;
  padding: 0;
  background: var(--surface-2);
  border-bottom: 1px solid var(--border-strong);
  border-right: 1px solid var(--border);
  vertical-align: top;
}

.icpc-mx__ph:last-child {
  border-right: 0;
}

.icpc-mx__ph-btn {
  position: relative;
  width: 100%;
  height: 100%;
  padding: 0 4px 8px;
  border: 0;
  background: transparent;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: flex-start;
  gap: 4px;
  color: var(--text);
  transition: background-color var(--dur-1) var(--ease-out);
}

.icpc-mx__ph-btn::before {
  content: '';
  position: absolute;
  top: 0;
  left: 0;
  right: 0;
  height: 3px;
  background: var(--balloon, var(--accent));
}

.icpc-mx__ph-btn:hover {
  background: var(--surface-3);
}

.icpc-mx__ph-btn:focus-visible {
  outline: 2px solid var(--focus);
  outline-offset: -2px;
}

.icpc-mx__ph-code {
  margin-top: 8px;
  font-family: var(--font-sans);
  font-size: 1.125rem;
  font-weight: 800;
  line-height: 1.1;
  color: var(--text);
}

.icpc-mx__ph-sr {
  display: inline-flex;
  align-items: center;
  gap: 2px;
  font-size: 0.75rem;
  line-height: 1;
  color: var(--text-muted);
}

.icpc-mx__ph-ratio {
  font-size: 0.75rem;
  font-weight: 600;
  line-height: 1;
  color: var(--text-secondary);
}

/* Body rows — fixed 49px height (40px cell + 4px top/bottom + 1px border) */
.icpc-mx__td {
  height: 49px;
  padding: 4px 8px;
  border-bottom: 1px solid var(--border);
  vertical-align: middle;
}

.icpc-mx__col-prob {
  width: 64px;
  min-width: 64px;
  padding: 4px;
  text-align: center;
}

.icpc-mx__row:hover .icpc-mx__td {
  background: var(--surface-2);
}

.icpc-mx__row.is-mine .icpc-mx__td,
.icpc-mx__row.is-mine:hover .icpc-mx__td {
  background: var(--signal-soft);
}

.icpc-mx__row.is-mine .icpc-mx__col-rank {
  box-shadow: inset 3px 0 0 var(--signal-strong);
}

.icpc-mx__row.is-mine .icpc-mx__tname {
  font-weight: 700;
}

.icpc-mx__row:focus {
  outline: 2px solid var(--focus);
  outline-offset: -2px;
}

.icpc-mx__rank {
  font-size: 0.875rem;
  font-weight: 700;
  color: var(--text);
}

.icpc-mx__team-line {
  display: flex;
  align-items: center;
  gap: 5px;
  min-width: 0;
}

.icpc-mx__tag {
  flex: none;
  font-size: 0.75rem;
  color: var(--text-muted);
}

.icpc-mx__tname {
  font-size: 0.875rem;
  font-weight: 500;
  color: var(--text);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.icpc-mx__viol {
  flex: none;
  display: inline-flex;
  align-items: center;
  gap: 2px;
  font-size: 0.75rem;
  font-weight: 600;
  color: var(--danger-text);
}

.icpc-mx__mob-meta {
  display: none;
  font-size: 0.75rem;
  color: var(--text-secondary);
  margin-top: 2px;
}

.icpc-mx__solved {
  font-size: 1.125rem;
  font-weight: 700;
  color: var(--text);
}

.icpc-mx__col-pen {
  font-size: 0.875rem;
  font-weight: 500;
  color: var(--text-secondary);
}

.icpc-mx__empty-row {
  padding: 20px;
}

/* Summary footer (not sticky vertically; left label cell sticky horizontally) */
.icpc-mx__foot tr:first-child th,
.icpc-mx__foot tr:first-child td {
  border-top: 1px solid var(--border-strong);
}

.icpc-mx__foot-lbl {
  left: 0;
  background: var(--surface-2);
  text-align: left;
  padding: 7px 12px;
  border-bottom: 1px solid var(--border);
  white-space: nowrap;
}

.icpc-mx__foot-val {
  background: var(--surface-2);
  text-align: center;
  padding: 7px 4px;
  border-bottom: 1px solid var(--border);
  font-size: 0.8125rem;
  white-space: nowrap;
}

.icpc-mx__foot tr:last-child th,
.icpc-mx__foot tr:last-child td {
  border-bottom: 0;
}

.icpc-mx__foot-ok {
  font-size: 0.875rem;
  font-weight: 700;
  color: var(--success-text);
}

.icpc-mx__foot-frozen {
  font-size: 0.75rem;
  font-weight: 600;
  color: var(--warning-text);
}

.icpc-mx__foot-fb {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 4px;
  font-size: 0.75rem;
  font-weight: 600;
  color: var(--text);
}

.icpc-mx__fb-sq {
  width: 6px;
  height: 6px;
  border-radius: 1px;
  background: var(--signal-strong);
  flex: none;
}

/* Legend */
.icpc-legend {
  display: flex;
  flex-wrap: wrap;
  justify-content: space-between;
  align-items: center;
  gap: 10px 16px;
}

.icpc-legend__items {
  --cluster-gap: 14px;
}

.icpc-legend__item {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}

.icpc-legend__swatch {
  width: 16px;
  height: 12px;
  border-radius: var(--radius-stamp);
  border: 1px solid transparent;
  display: inline-block;
  flex: none;
}

.icpc-legend__swatch.is-fb {
  border-radius: 0;
  background: var(--signal);
  border-color: var(--signal-strong);
}

.icpc-legend__swatch.is-solved {
  background: var(--success-bg);
  border-color: var(--success-border);
}

.icpc-legend__swatch.is-partial {
  background: var(--accent-subtle);
  border-color: var(--accent-border);
  box-shadow: inset 0 -2px 0 var(--accent);
}

.icpc-legend__swatch.is-frozen {
  background: var(--warning-bg);
  border: 1px dashed var(--warning-border);
}

.icpc-legend__swatch.is-wrong {
  background: var(--danger-bg);
  border-color: var(--danger-border);
}

.icpc-legend__swatch.is-safe {
  background: var(--surface-2);
  border: 1px dashed var(--border-control);
}

@media (max-width: 767px) {
  .icpc-mx__scroll {
    max-height: none;
    min-height: 0;
    overflow-x: auto;
    overflow-y: visible;
  }

  .icpc-mx__th,
  .icpc-mx__ph {
    position: static;
  }

  .icpc-mx__th.icpc-mx__sticky {
    position: sticky;
    z-index: 2;
  }

  .only-desktop-cell {
    display: none;
  }

  .icpc-mx__col-rank {
    width: 40px;
    min-width: 40px;
    max-width: 40px;
  }

  .icpc-mx__col-team {
    width: 132px;
    min-width: 132px;
    max-width: 132px;
    left: 40px;
    box-shadow: inset -1px 0 0 var(--border-strong);
  }

  .icpc-mx__mob-meta {
    display: block;
  }

  .icpc-mx__ph,
  .icpc-mx__col-prob {
    width: 52px;
    min-width: 52px;
  }

  .icpc-mx__ph {
    height: 84px;
  }

  .icpc-mx__ph-sr {
    display: none;
  }
}
</style>
