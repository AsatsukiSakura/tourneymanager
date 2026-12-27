<script setup lang="ts">
import type { ApiId } from '@/api'
import type { GroupMatchItem, GroupStandingItem } from '@/api/types'
import { computed, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRoute, useRouter } from 'vue-router'
import { groups as groupsApi } from '@/api'
import { useAsync } from '@/composables/useAsync'
import { useTournamentContext } from '@/composables/tournamentContext'
import { formatDateTime, formatSeed } from '@/utils/format'
import {
  PRELIM_STATUS_KIND,
  QUAL_ZONE_KIND,
  dualMappoolModeLabel,
  qualZoneLabel,
  stageTypeLabel,
} from '@/utils/labels'
import SectionHeading from '@/components/SectionHeading.vue'
import StatusStamp from '@/components/StatusStamp.vue'
import TmButton from '@/components/TmButton.vue'
import EmptyState from '@/components/EmptyState.vue'
import ErrorState from '@/components/ErrorState.vue'
import LoadingSkeleton from '@/components/LoadingSkeleton.vue'
import FilterChips from '@/components/console/FilterChips.vue'

const { t: tr } = useI18n()
const ctx = useTournamentContext()
const route = useRoute()
const router = useRouter()

const t = computed(() => ctx?.detail.value || null)
const tid = computed(() => (t.value ? String(t.value.id) : String(route.params.id || '')))
const enabled = computed(() => t.value?.prelimFormat === 'GROUP_STAGE')

const req = useAsync((id: ApiId, signal: AbortSignal) => groupsApi.board(id, { signal }))
const board = computed(() => req.data.value)

function load() {
  if (!t.value || !enabled.value) return Promise.resolve()
  return req.run(t.value.id)
}
watch(() => `${t.value?.id ?? ''}|${enabled.value}`, load, { immediate: true })

const groupFilter = ref('')
const roundFilter = ref('')

const groupOptions = computed(() => {
  const gs = board.value?.groups || []
  return [
    { value: '', label: tr('common.all') },
    ...gs.map((g) => ({ value: g.groupCode, label: tr('groups.groupLabel', { code: g.groupCode }) })),
  ]
})

const allMatches = computed<GroupMatchItem[]>(() => {
  const list: GroupMatchItem[] = []
  for (const g of board.value?.groups || []) {
    list.push(...g.matches)
  }
  return list
})

const roundOptions = computed(() => {
  const rounds = [...new Set(allMatches.value.map((m) => m.roundNumber))].sort((a, b) => a - b)
  return [
    { value: '', label: tr('common.all') },
    ...rounds.map((r) => ({ value: String(r), label: `R${r}` })),
  ]
})

const filteredMatches = computed(() => {
  return allMatches.value
    .filter((m) => !groupFilter.value || m.groupCode === groupFilter.value)
    .filter((m) => !roundFilter.value || String(m.roundNumber) === roundFilter.value)
    .sort((a, b) => a.roundNumber - b.roundNumber || a.groupCode.localeCompare(b.groupCode) || a.matchNumber - b.matchNumber)
})

function openMatch(m: GroupMatchItem) {
  router.push({ name: 'match-detail', params: { id: tid.value, matchId: String(m.id) } })
}

function diffLabel(d: number) {
  return d > 0 ? `+${d}` : String(d)
}

function zoneClass(row: GroupStandingItem) {
  return `is-${row.zone.toLowerCase()}`
}
</script>

<template>
  <div v-if="t" class="gp">
    <template v-if="!enabled">
      <SectionHeading index="01" :eyebrow="tr('groups.eyebrow')" :title="tr('groups.title')" />
      <EmptyState icon="grid" :title="tr('groups.disabledTitle')" :description="tr('groups.disabledDesc')">
        <TmButton variant="primary" :to="{ name: 'tournament-overview', params: { id: tid } }">{{ tr('coach.goToOverview') }}</TmButton>
      </EmptyState>
    </template>

    <template v-else>
      <LoadingSkeleton v-if="req.loading.value && !board" variant="block" :height="220" />
      <ErrorState v-else-if="req.error.value && !board" :title="tr('groups.loadError')" :error="req.error.value" @retry="load" />

      <template v-else-if="board">
        <!-- Broadcast Header Plate -->
        <section class="gp__hero ticket-lg">
          <div class="gp__hero-top">
            <div class="cluster">
              <StatusStamp :kind="PRELIM_STATUS_KIND[board.status] || 'neutral'" :label="tr(`labels.prelimStatus.${board.status}`)" size="lg" />
              <span class="gp__pill tm-num">BO{{ board.bestOf }}</span>
              <span class="gp__pill">{{ dualMappoolModeLabel(board.dualMappoolMode, tr) }}</span>
            </div>
            <div class="cluster">
              <TmButton v-if="ctx?.canConsole.value" variant="signal" size="sm" :to="{ name: 'console-groups', params: { id: tid } }" icon-left="console">
                {{ tr('console.layout.navGroups') }}
              </TmButton>
              <TmButton variant="ghost" size="sm" icon-left="refresh" :loading="req.loading.value" class="gp__hero-btn" @click="load">
                {{ tr('common.refresh') }}
              </TmButton>
            </div>
          </div>

          <div class="gp__hero-body">
            <div>
              <p class="tm-eyebrow gp__hero-eyebrow">{{ tr('groups.eyebrow') }}</p>
              <h2 class="gp__hero-title">{{ tr('groups.heroTitle', { count: board.groupCount }) }}</h2>
              <p class="gp__hero-sub">
                {{ tr('groups.scoringSummary', { win: board.winPoints, loss: board.lossPoints, closeWin: board.closeWinPoints, closeLoss: board.closeLossPoints }) }}
              </p>
            </div>
            <div class="gp__hero-cut">
              <span class="tm-eyebrow gp__hero-eyebrow">{{ tr('groups.advanceLabel') }}</span>
              <span class="gp__cut-val tm-num">WB {{ board.advanceWbPerGroup }} · LB {{ board.advanceLbPerGroup }}</span>
            </div>
          </div>

          <dl class="gp__stats">
            <div><dt>{{ tr('groups.statGroups') }}</dt><dd class="tm-num">{{ board.groupCount }}</dd></div>
            <div><dt>{{ tr('groups.statProgress') }}</dt><dd class="tm-num">{{ board.completedMatches }} / {{ board.totalMatches }}</dd></div>
            <div><dt>{{ tr('groups.statFormat') }}</dt><dd>{{ dualMappoolModeLabel(board.dualMappoolMode, tr) }}</dd></div>
            <div><dt>{{ tr('groups.statKnockout') }}</dt><dd>{{ board.readyForBracket ? tr('groups.ready') : tr('groups.pending') }}</dd></div>
          </dl>
        </section>

        <!-- Section 01: Group Standings -->
        <section>
          <SectionHeading
            index="01"
            :eyebrow="tr('groups.standingsEyebrow')"
            :title="tr('groups.standingsTitle')"
            :description="tr('groups.tiebreakDesc')"
          />
          <EmptyState v-if="!board.groups.length" icon="grid" :title="tr('groups.emptyTitle')" :description="tr('groups.emptyDesc')" />
          <div v-else class="gp__grid">
            <article v-for="g in board.groups" :key="g.groupCode" class="panel gp__card">
              <header class="gp__card-head">
                <h3 class="gp__card-title">{{ tr('groups.groupLabel', { code: g.groupCode }) }}</h3>
                <StatusStamp v-if="g.hasUnresolvedTies" kind="warning" :label="tr('groups.unresolvedTie')" size="sm" />
              </header>
              <div class="data-table-wrap">
                <table class="tm-table gp__table">
                  <thead>
                    <tr>
                      <th>#</th>
                      <th>{{ tr('groups.colEntrant') }}</th>
                      <th class="align-right">{{ tr('groups.colPts') }}</th>
                      <th class="align-right">{{ tr('groups.colWL') }}</th>
                      <th class="align-right">{{ tr('groups.colDiff') }}</th>
                      <th class="align-right">{{ tr('groups.colZone') }}</th>
                    </tr>
                  </thead>
                  <tbody>
                    <tr v-for="row in g.standings" :key="row.entrantId" class="gp__row" :class="zoneClass(row)">
                      <td class="tm-num"><strong>{{ row.rank }}</strong></td>
                      <td>
                        <div class="gp__who">
                          <span class="gp__name break-anywhere">{{ row.displayName }}</span>
                          <span class="tm-xs tm-muted tm-num">
                            #{{ row.slotNumber }}<template v-if="row.seed != null"> · {{ formatSeed(row.seed) }}</template>
                          </span>
                        </div>
                      </td>
                      <td class="align-right tm-num"><strong class="gp__pts">{{ row.points }}</strong></td>
                      <td class="align-right tm-num">{{ row.wins }}-{{ row.losses }}</td>
                      <td class="align-right tm-num" :class="row.mapDiff > 0 ? 'is-pos' : row.mapDiff < 0 ? 'is-neg' : 'tm-muted'">
                        {{ diffLabel(row.mapDiff) }}
                      </td>
                      <td class="align-right">
                        <StatusStamp :kind="QUAL_ZONE_KIND[row.zone] || 'muted'" :label="qualZoneLabel(row.zone, tr)" size="sm" />
                      </td>
                    </tr>
                  </tbody>
                </table>
              </div>
            </article>
          </div>
        </section>

        <!-- Section 02: Match Schedule -->
        <section>
          <SectionHeading index="02" :eyebrow="tr('groups.scheduleEyebrow')" :title="tr('groups.scheduleTitle')" />
          <div v-if="allMatches.length" class="gp__filters">
            <FilterChips v-model="groupFilter" :options="groupOptions" :label="tr('groups.filterGroup')" />
            <FilterChips v-model="roundFilter" :options="roundOptions" :label="tr('groups.filterRound')" />
          </div>
          <EmptyState v-if="!filteredMatches.length" icon="calendar" :title="tr('groups.noMatches')" compact />
          <div v-else class="panel data-table-wrap">
            <table class="tm-table">
              <thead>
                <tr>
                  <th>{{ tr('groups.colGroup') }}</th>
                  <th>{{ tr('groups.colRound') }}</th>
                  <th>{{ tr('groups.colPool') }}</th>
                  <th>{{ tr('console.bracket.colMatchup') }}</th>
                  <th class="align-center">{{ tr('console.bracket.colScore') }}</th>
                  <th>{{ tr('common.status') }}</th>
                  <th class="align-right">{{ tr('console.bracket.colTime') }}</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="m in filteredMatches" :key="m.id" class="gp__mrow" @click="openMatch(m)">
                  <td><strong class="tm-num">{{ m.groupCode }}</strong></td>
                  <td class="tm-num">R{{ m.roundNumber }}</td>
                  <td>
                    <StatusStamp :kind="m.stageType === 'GROUP_2' ? 'accent' : 'neutral'" :label="stageTypeLabel(m.stageType, tr)" size="sm" />
                  </td>
                  <td>
                    <span :class="{ 'is-win': m.winnerEntrantId != null && m.winnerEntrantId === m.entrant1?.entrantId }">
                      {{ m.entrant1?.displayName || 'TBD' }}
                    </span>
                    <span class="tm-xs tm-muted"> vs </span>
                    <span :class="{ 'is-win': m.winnerEntrantId != null && m.winnerEntrantId === m.entrant2?.entrantId }">
                      {{ m.entrant2?.displayName || 'TBD' }}
                    </span>
                  </td>
                  <td class="align-center tm-num">
                    <strong>{{ m.status !== 'SCHEDULED' ? `${m.entrant1Score ?? 0} – ${m.entrant2Score ?? 0}` : '—' }}</strong>
                  </td>
                  <td><StatusStamp type="match" :status="m.status" size="sm" /></td>
                  <td class="align-right tm-num tm-xs">
                    {{ m.scheduledAt ? `${formatDateTime(m.scheduledAt)} UTC+8` : '—' }}
                  </td>
                </tr>
              </tbody>
            </table>
          </div>
        </section>
      </template>
    </template>
  </div>
</template>

<style scoped>
.gp {
  display: flex;
  flex-direction: column;
  gap: 28px;
}

.gp__hero {
  padding: 24px 28px;
  background: var(--obs-surface);
  color: var(--obs-text);
  border: 1px solid var(--obs-line);
  display: flex;
  flex-direction: column;
  gap: 18px;
}

.gp__hero-top {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}

.gp__pill {
  font-size: 0.75rem;
  font-weight: 600;
  padding: 4px 8px;
  border-radius: var(--radius-stamp);
  background: rgba(243, 241, 234, 0.08);
  border: 1px solid var(--obs-line);
  color: var(--obs-text);
}

.gp__hero-btn {
  --btn-fg: var(--obs-text);
  --btn-bg: transparent;
  --btn-bg-hover: rgba(243, 241, 234, 0.14);
  --btn-line: var(--obs-line);
}

.gp__hero-body {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-end;
  justify-content: space-between;
  gap: 16px;
}

.gp__hero-eyebrow {
  color: var(--obs-muted);
}

.gp__hero-title {
  font-family: var(--font-sans);
  font-size: clamp(1.375rem, 1rem + 1.4vw, 2rem);
  font-weight: 800;
  line-height: 1.15;
  margin-top: 4px;
}

.gp__hero-sub {
  margin-top: 6px;
  font-size: 0.875rem;
  color: var(--obs-text);
  opacity: 0.82;
}

.gp__hero-cut {
  display: flex;
  flex-direction: column;
  align-items: flex-end;
  gap: 4px;
}

.gp__cut-val {
  font-size: 1.5rem;
  font-weight: 700;
  color: var(--obs-side-a);
}

.gp__stats {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 12px;
  padding-top: 14px;
  border-top: 1px solid var(--obs-line);
  margin: 0;
}

.gp__stats dt {
  font-family: var(--font-mono);
  font-size: 0.75rem;
  text-transform: uppercase;
  letter-spacing: 0.06em;
  color: var(--obs-muted);
}

.gp__stats dd {
  margin: 4px 0 0;
  font-size: 1.0625rem;
  font-weight: 700;
}

.gp__grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(460px, 1fr));
  gap: 18px;
}

.gp__card {
  overflow: hidden;
}

.gp__card-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 14px 18px;
  border-bottom: 1px solid var(--border);
  background: var(--surface-2);
}

.gp__card-title {
  font-size: 1rem;
  font-weight: 800;
}

.gp__row {
  position: relative;
}

.gp__row td:first-child {
  box-shadow: inset 3px 0 0 transparent;
}

.gp__row.is-wb td:first-child {
  box-shadow: inset 3px 0 0 var(--signal-strong);
}

.gp__row.is-lb td:first-child {
  box-shadow: inset 3px 0 0 var(--accent);
}

.gp__who {
  display: flex;
  flex-direction: column;
  min-width: 0;
}

.gp__name {
  font-weight: 600;
}

.gp__pts {
  font-size: 1rem;
}

.is-pos {
  color: var(--success-text);
  font-weight: 600;
}

.is-neg {
  color: var(--danger-text);
}

.gp__filters {
  display: flex;
  flex-wrap: wrap;
  gap: 10px 18px;
  margin-bottom: 12px;
}

.gp__mrow {
  cursor: pointer;
}

.gp__mrow:hover td {
  background: var(--surface-2);
}

.is-win {
  font-weight: 700;
}

@media (max-width: 767px) {
  .gp__hero {
    padding: 18px;
  }

  .gp__stats {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }

  .gp__grid {
    grid-template-columns: 1fr;
  }

  .gp__hero-cut {
    align-items: flex-start;
  }
}
</style>
