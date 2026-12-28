<script setup lang="ts">
import type { ApiId } from '@/api'
import type { SwissMatchItem } from '@/api/types'
import { computed, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRoute, useRouter } from 'vue-router'
import { swiss as swissApi } from '@/api'
import { useAsync } from '@/composables/useAsync'
import { useTournamentContext } from '@/composables/tournamentContext'
import { formatDateTime, formatSeed } from '@/utils/format'
import {
  PRELIM_STATUS_KIND,
  QUAL_ZONE_KIND,
  SWISS_STATUS_KIND,
  qualZoneLabel,
  stageTypeLabel,
  swissModeLabel,
  swissStatusLabel,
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
const enabled = computed(() => t.value?.prelimFormat === 'SWISS')

const req = useAsync((id: ApiId, signal: AbortSignal) => swissApi.board(id, { signal }))
const board = computed(() => req.data.value)

function load() {
  if (!t.value || !enabled.value) return Promise.resolve()
  return req.run(t.value.id)
}
watch(() => `${t.value?.id ?? ''}|${enabled.value}`, load, { immediate: true })

const selectedRound = ref('')
watch(
  () => board.value?.currentRound,
  (cr) => {
    if (cr && !selectedRound.value) selectedRound.value = String(cr)
  },
  { immediate: true },
)

const roundOptions = computed(() => {
  const rs = board.value?.rounds || []
  return [
    { value: '', label: tr('common.all') },
    ...rs.map((r) => ({ value: String(r.roundNumber), label: `R${r.roundNumber} (${r.completedMatches}/${r.totalMatches})` })),
  ]
})

const filteredRounds = computed(() => {
  const rs = board.value?.rounds || []
  if (!selectedRound.value) return rs
  return rs.filter((r) => String(r.roundNumber) === selectedRound.value)
})

function openMatch(m: SwissMatchItem) {
  router.push({ name: 'match-detail', params: { id: tid.value, matchId: String(m.id) } })
}

function diffLabel(d: number) {
  return d > 0 ? `+${d}` : String(d)
}

const isBucketMode = computed(() => board.value?.mode === 'WIN_LOSS_BUCKET')
</script>

<template>
  <div v-if="t" class="sw">
    <template v-if="!enabled">
      <SectionHeading index="01" :eyebrow="tr('swiss.eyebrow')" :title="tr('swiss.title')" />
      <EmptyState icon="shuffle" :title="tr('swiss.disabledTitle')" :description="tr('swiss.disabledDesc')">
        <TmButton variant="primary" :to="{ name: 'tournament-overview', params: { id: tid } }">{{ tr('coach.goToOverview') }}</TmButton>
      </EmptyState>
    </template>

    <template v-else>
      <LoadingSkeleton v-if="req.loading.value && !board" variant="block" :height="220" />
      <ErrorState v-else-if="req.error.value && !board" :title="tr('swiss.loadError')" :error="req.error.value" @retry="load" />

      <template v-else-if="board">
        <!-- Broadcast Header Plate -->
        <section class="sw__hero ticket-lg">
          <div class="sw__hero-top">
            <div class="cluster">
              <StatusStamp :kind="PRELIM_STATUS_KIND[board.status] || 'neutral'" :label="tr(`labels.prelimStatus.${board.status}`)" size="lg" />
              <span class="sw__pill">{{ swissModeLabel(board.mode, tr) }}</span>
              <span class="sw__pill tm-num">BO{{ board.bestOf }}</span>
            </div>
            <div class="cluster">
              <TmButton v-if="ctx?.canConsole.value" variant="signal" size="sm" :to="{ name: 'console-swiss', params: { id: tid } }" icon-left="console">
                {{ tr('console.layout.navSwiss') }}
              </TmButton>
              <TmButton variant="ghost" size="sm" icon-left="refresh" :loading="req.loading.value" class="sw__hero-btn" @click="load">
                {{ tr('common.refresh') }}
              </TmButton>
            </div>
          </div>

          <div class="sw__hero-body">
            <div>
              <p class="tm-eyebrow sw__hero-eyebrow">{{ tr('swiss.eyebrow') }}</p>
              <h2 class="sw__hero-title">
                {{ isBucketMode
                  ? tr('swiss.bucketRuleTitle', { w: board.winsToAdvance, l: board.lossesToEliminate })
                  : tr('swiss.fixedRuleTitle', { rounds: board.totalRounds }) }}
              </h2>
              <p class="sw__hero-sub">
                {{ tr('swiss.poolSwitchHint', { round: board.pool1UntilRound }) }}
              </p>
            </div>
            <div class="sw__hero-cut">
              <span class="tm-eyebrow sw__hero-eyebrow">{{ tr('swiss.currentRoundLabel') }}</span>
              <span class="sw__round-big tm-num">R{{ board.currentRound }}<span>/ {{ board.totalRounds }}</span></span>
            </div>
          </div>

          <dl class="sw__stats">
            <div><dt>{{ tr('swiss.statEntrants') }}</dt><dd class="tm-num">{{ board.standings.length }}</dd></div>
            <div><dt>{{ tr('swiss.statProgress') }}</dt><dd class="tm-num">{{ board.completedMatches }} / {{ board.totalMatches }}</dd></div>
            <div><dt>{{ tr('swiss.statCut') }}</dt><dd class="tm-num">WB {{ board.advanceWbCount }} · LB {{ board.advanceLbCount }}</dd></div>
            <div><dt>{{ tr('groups.statKnockout') }}</dt><dd>{{ board.readyForBracket ? tr('groups.ready') : tr('groups.pending') }}</dd></div>
          </dl>
        </section>

        <!-- Section 01: Record Buckets -->
        <section>
          <SectionHeading
            index="01"
            :eyebrow="tr('swiss.bucketsEyebrow')"
            :title="tr('swiss.bucketsTitle')"
          />
          <EmptyState v-if="!board.buckets.length" icon="shuffle" :title="tr('swiss.emptyTitle')" :description="tr('swiss.emptyDesc')" />
          <div v-else class="sw__buckets">
            <article
              v-for="b in board.buckets"
              :key="b.record"
              class="panel sw__bucket"
              :class="`is-${b.status.toLowerCase()}`"
            >
              <header class="sw__bucket-head">
                <span class="sw__rec tm-num">{{ b.record }}</span>
                <StatusStamp v-if="isBucketMode" :kind="SWISS_STATUS_KIND[b.status] || 'neutral'" :label="swissStatusLabel(b.status, tr)" size="sm" />
                <span class="tm-xs tm-muted tm-num sw__bcount">{{ b.entrants.length }}</span>
              </header>
              <ul class="sw__blist">
                <li v-for="e in b.entrants" :key="e.entrantId">
                  <span class="sw__bname break-anywhere">{{ e.displayName }}</span>
                  <span class="tm-xs tm-muted tm-num">#{{ e.initialSeed }}</span>
                </li>
              </ul>
            </article>
          </div>
        </section>

        <!-- Section 02: Standings Table -->
        <section v-if="board.standings.length">
          <SectionHeading
            index="02"
            :eyebrow="tr('swiss.standingsEyebrow')"
            :title="tr('swiss.standingsTitle')"
            :description="tr('swiss.tiebreakDesc')"
          />
          <div class="panel data-table-wrap">
            <table class="tm-table">
              <thead>
                <tr>
                  <th>#</th>
                  <th>{{ tr('groups.colEntrant') }}</th>
                  <th v-if="isBucketMode">{{ tr('common.status') }}</th>
                  <th class="align-center">{{ tr('swiss.colRecord') }}</th>
                  <th class="align-right">{{ tr('swiss.colBuchholz') }}</th>
                  <th class="align-right">{{ tr('swiss.colSb') }}</th>
                  <th class="align-right">{{ tr('groups.colDiff') }}</th>
                  <th class="align-right">{{ tr('groups.colZone') }}</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="row in board.standings" :key="row.entrantId" class="sw__row" :class="`is-${row.zone.toLowerCase()}`">
                  <td class="tm-num"><strong>{{ row.rank }}</strong></td>
                  <td>
                    <span class="sw__name">{{ row.displayName }}</span>
                    <span v-if="row.seed != null" class="tm-xs tm-muted tm-num sw__seed">{{ formatSeed(row.seed) }}</span>
                    <StatusStamp v-if="row.tied" kind="warning" :label="tr('groups.unresolvedTie')" size="sm" class="sw__tie-stamp" />
                  </td>
                  <td v-if="isBucketMode">
                    <StatusStamp :kind="SWISS_STATUS_KIND[row.status] || 'neutral'" :label="swissStatusLabel(row.status, tr)" size="sm" />
                  </td>
                  <td class="align-center tm-num"><strong>{{ row.record }}</strong></td>
                  <td class="align-right tm-num">{{ row.buchholzScore }}</td>
                  <td class="align-right tm-num">{{ row.sbScore }}</td>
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
        </section>

        <!-- Section 03: Round Pairings -->
        <section>
          <SectionHeading index="03" :eyebrow="tr('swiss.roundsEyebrow')" :title="tr('swiss.roundsTitle')" />
          <div v-if="board.rounds.length" class="sw__filters">
            <FilterChips v-model="selectedRound" :options="roundOptions" :label="tr('groups.filterRound')" />
          </div>
          <EmptyState v-if="!filteredRounds.length" icon="calendar" :title="tr('groups.noMatches')" compact />
          <div v-else class="sw__rounds">
            <section v-for="r in filteredRounds" :key="r.roundNumber" class="panel sw__round">
              <header class="sw__round-head">
                <div class="cluster">
                  <strong class="tm-num">{{ tr('swiss.roundTitle', { n: r.roundNumber }) }}</strong>
                  <StatusStamp :kind="r.stageType === 'SWISS_2' ? 'accent' : 'neutral'" :label="stageTypeLabel(r.stageType, tr)" size="sm" />
                </div>
                <span class="tm-xs tm-muted tm-num">{{ r.completedMatches }} / {{ r.totalMatches }}</span>
              </header>
              <div class="data-table-wrap">
                <table class="tm-table">
                  <thead>
                    <tr>
                      <th>{{ tr('swiss.colBucket') }}</th>
                      <th>{{ tr('console.bracket.colMatchup') }}</th>
                      <th class="align-center">{{ tr('console.bracket.colScore') }}</th>
                      <th>{{ tr('common.status') }}</th>
                      <th class="align-right">{{ tr('console.bracket.colTime') }}</th>
                    </tr>
                  </thead>
                  <tbody>
                    <tr v-for="m in r.matches" :key="m.id" class="sw__mrow" @click="openMatch(m)">
                      <td><span class="sw__bpill tm-num">{{ m.swissBucket || '—' }} {{ m.rematch ? tr('audit.rematch') : '' }}</span></td>
                      <td>
                        <span :class="{ 'is-win': m.winnerEntrantId != null && m.winnerEntrantId === m.entrant1?.entrantId }">
                          {{ m.entrant1?.displayName || 'TBD' }}
                        </span>
                        <span class="tm-xs tm-muted"> vs </span>
                        <span :class="{ 'is-win': m.winnerEntrantId != null && m.winnerEntrantId === m.entrant2?.entrantId }">
                          {{ m.slot2Bye ? 'BYE' : (m.entrant2?.displayName || 'TBD') }}
                        </span>
                      </td>
                      <td class="align-center tm-num">
                        <strong>{{ m.slot2Bye ? 'BYE' : (m.status !== 'SCHEDULED' ? `${m.entrant1Score ?? 0} – ${m.entrant2Score ?? 0}` : '—') }}</strong>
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
          </div>
        </section>
      </template>
    </template>
  </div>
</template>

<style scoped>
.sw {
  display: flex;
  flex-direction: column;
  gap: 28px;
}

.sw__hero {
  padding: 24px 28px;
  background: var(--obs-surface);
  color: var(--obs-text);
  border: 1px solid var(--obs-line);
  display: flex;
  flex-direction: column;
  gap: 18px;
}

.sw__hero-top {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}

.sw__pill {
  font-size: 0.75rem;
  font-weight: 600;
  padding: 4px 8px;
  border-radius: var(--radius-stamp);
  background: rgba(243, 241, 234, 0.08);
  border: 1px solid var(--obs-line);
  color: var(--obs-text);
}

.sw__hero-btn {
  --btn-fg: var(--obs-text);
  --btn-bg: transparent;
  --btn-bg-hover: rgba(243, 241, 234, 0.14);
  --btn-line: var(--obs-line);
}

.sw__hero-body {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-end;
  justify-content: space-between;
  gap: 16px;
}

.sw__hero-eyebrow {
  color: var(--obs-muted);
}

.sw__hero-title {
  font-family: var(--font-sans);
  font-size: clamp(1.375rem, 1rem + 1.4vw, 2rem);
  font-weight: 800;
  line-height: 1.15;
  margin-top: 4px;
}

.sw__hero-sub {
  margin-top: 6px;
  font-size: 0.875rem;
  color: var(--obs-text);
  opacity: 0.82;
}

.sw__hero-cut {
  display: flex;
  flex-direction: column;
  align-items: flex-end;
  gap: 4px;
}

.sw__round-big {
  font-size: clamp(1.75rem, 1.3rem + 1.5vw, 2.5rem);
  font-weight: 700;
  line-height: 1;
  color: var(--obs-side-a);
}

.sw__round-big span {
  font-size: 1rem;
  margin-left: 6px;
  color: var(--obs-muted);
}

.sw__stats {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 12px;
  padding-top: 14px;
  border-top: 1px solid var(--obs-line);
  margin: 0;
}

.sw__stats dt {
  font-family: var(--font-mono);
  font-size: 0.75rem;
  text-transform: uppercase;
  letter-spacing: 0.06em;
  color: var(--obs-muted);
}

.sw__stats dd {
  margin: 4px 0 0;
  font-size: 1.0625rem;
  font-weight: 700;
}

.sw__buckets {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(220px, 1fr));
  gap: 12px;
}

.sw__bucket {
  display: flex;
  flex-direction: column;
  overflow: hidden;
  border-left: 4px solid var(--border-strong);
}

.sw__bucket.is-advanced {
  border-left-color: var(--success);
}

.sw__bucket.is-active {
  border-left-color: var(--accent);
}

.sw__bucket.is-eliminated {
  border-left-color: var(--danger);
}

.sw__bucket-head {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 10px 12px;
  background: var(--surface-2);
  border-bottom: 1px solid var(--border);
}

.sw__rec {
  font-size: 1.0625rem;
  font-weight: 800;
}

.sw__bcount {
  margin-left: auto;
}

.sw__blist {
  display: flex;
  flex-direction: column;
  padding: 6px 12px;
}

.sw__blist li {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  padding: 6px 0;
  border-bottom: 1px dashed var(--border);
  font-size: 0.875rem;
}

.sw__blist li:last-child {
  border-bottom: 0;
}

.sw__bname {
  font-weight: 600;
}

.sw__row td:first-child {
  box-shadow: inset 3px 0 0 transparent;
}

.sw__row.is-wb td:first-child {
  box-shadow: inset 3px 0 0 var(--signal-strong);
}

.sw__row.is-lb td:first-child {
  box-shadow: inset 3px 0 0 var(--accent);
}

.sw__name {
  font-weight: 600;
}

.sw__seed,
.sw__tie-stamp {
  margin-left: 6px;
}

.is-pos {
  color: var(--success-text);
  font-weight: 600;
}

.is-neg {
  color: var(--danger-text);
}

.sw__filters {
  margin-bottom: 12px;
}

.sw__rounds {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.sw__round {
  overflow: hidden;
}

.sw__round-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 12px 16px;
  border-bottom: 1px solid var(--border);
  background: var(--surface-2);
}

.sw__bpill {
  display: inline-block;
  padding: 2px 7px;
  border-radius: var(--radius-stamp);
  background: var(--surface-2);
  border: 1px solid var(--border-strong);
  font-size: 0.75rem;
  font-weight: 700;
}

.sw__mrow {
  cursor: pointer;
}

.sw__mrow:hover td {
  background: var(--surface-2);
}

.is-win {
  font-weight: 700;
}

@media (max-width: 767px) {
  .sw__hero {
    padding: 18px;
  }

  .sw__stats {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }

  .sw__hero-cut {
    align-items: flex-start;
  }
}
</style>
