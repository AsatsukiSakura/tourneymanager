<script setup lang="ts">
import type {
  IcpcAttemptSource,
  IcpcAttemptStatus,
  IcpcAttemptView,
  IcpcProblemView,
  IcpcStatus,
  IcpcTeamRoomView,
} from '@/api/types'
import { computed, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useIsMobile } from '@/composables/useMediaQuery'
import {
  ICPC_ATTEMPT_STATUS_KIND,
  ICPC_OUTCOME_KIND,
  OSU_MATCH_URL,
  icpcAttemptStatusLabel,
  icpcOutcomeLabel,
} from '@/utils/labels'
import { formatDateTime, formatDecimal, formatScore } from '@/utils/format'
import FilterChips from '@/components/console/FilterChips.vue'
import StatusStamp from '@/components/StatusStamp.vue'
import TmButton from '@/components/TmButton.vue'
import TmIcon from '@/components/TmIcon.vue'
import EmptyState from '@/components/EmptyState.vue'

const props = defineProps<{
  attempts: readonly IcpcAttemptView[]
  allAttempts: readonly IcpcAttemptView[]
  rooms: readonly IcpcTeamRoomView[]
  problems: readonly IcpcProblemView[]
  status: IcpcStatus
  canMatch: boolean
  filterEntrantId: number | null
  filterProblemId: number | null
  filterStatus: IcpcAttemptStatus | ''
}>()

const emit = defineEmits<{
  'update:filterEntrantId': [value: number | null]
  'update:filterProblemId': [value: number | null]
  'update:filterStatus': [value: IcpcAttemptStatus | '']
  void: [attempt: IcpcAttemptView]
}>()

const { t: tr } = useI18n()
const isMobile = useIsMobile()

const filterSource = ref<IcpcAttemptSource | ''>('')
const visibleLimit = ref(50)

watch(
  () => [props.filterEntrantId, props.filterProblemId, props.filterStatus, filterSource.value],
  () => {
    visibleLimit.value = 50
  },
)

const problemById = computed(() => {
  const map = new Map<number, IcpcProblemView>()
  for (const p of props.problems) map.set(p.id, p)
  return map
})

const statusCounts = computed(() => {
  const counts: Record<string, number> = {
    '': 0,
    VALID: 0,
    VIOLATION_MULTI_PLAYER: 0,
    OUT_OF_WINDOW: 0,
    VOID: 0,
  }
  for (const a of props.allAttempts) {
    if (props.filterEntrantId != null && a.entrantId !== props.filterEntrantId) continue
    if (props.filterProblemId != null && a.problemId !== props.filterProblemId) continue
    if (filterSource.value && a.source !== filterSource.value) continue
    counts['']++
    if (counts[a.status] !== undefined) counts[a.status]++
  }
  return counts
})

const statusOptions = computed(() => [
  { value: '' as IcpcAttemptStatus | '', label: tr('common.all'), count: statusCounts.value[''] },
  {
    value: 'VALID' as IcpcAttemptStatus,
    label: icpcAttemptStatusLabel('VALID', tr),
    count: statusCounts.value.VALID,
  },
  {
    value: 'VIOLATION_MULTI_PLAYER' as IcpcAttemptStatus,
    label: icpcAttemptStatusLabel('VIOLATION_MULTI_PLAYER', tr),
    count: statusCounts.value.VIOLATION_MULTI_PLAYER,
  },
  {
    value: 'OUT_OF_WINDOW' as IcpcAttemptStatus,
    label: icpcAttemptStatusLabel('OUT_OF_WINDOW', tr),
    count: statusCounts.value.OUT_OF_WINDOW,
  },
  {
    value: 'VOID' as IcpcAttemptStatus,
    label: icpcAttemptStatusLabel('VOID', tr),
    count: statusCounts.value.VOID,
  },
])

const filtered = computed(() =>
  filterSource.value
    ? props.attempts.filter((a) => a.source === filterSource.value)
    : props.attempts,
)
const visibleRows = computed(() => filtered.value.slice(0, visibleLimit.value))
const hasMore = computed(() => filtered.value.length > visibleLimit.value)

function canVoidRow(a: IcpcAttemptView): boolean {
  return props.canMatch && props.status === 'LIVE' && a.status !== 'VOID'
}
</script>

<template>
  <div class="at">
    <div class="panel panel--pad at__filters">
      <div class="at__selects">
        <el-select
          :model-value="filterEntrantId"
          clearable
          filterable
          :placeholder="tr('console.icpc.filterAllTeams')"
          class="at__sel"
          @update:model-value="emit('update:filterEntrantId', $event ?? null)"
        >
          <el-option
            v-for="r in rooms"
            :key="r.entrantId"
            :value="r.entrantId"
            :label="r.teamTag ? `[${r.teamTag}] ${r.teamName}` : r.teamName"
          />
        </el-select>

        <el-select
          :model-value="filterProblemId"
          clearable
          filterable
          :placeholder="tr('console.icpc.filterAllProblems')"
          class="at__sel"
          @update:model-value="emit('update:filterProblemId', $event ?? null)"
        >
          <el-option
            v-for="p in problems"
            :key="p.id"
            :value="p.id"
            :label="`${p.code} · ${p.title || `#${p.beatmapId}`}`"
          />
        </el-select>

        <el-select
          v-model="filterSource"
          clearable
          :placeholder="tr('console.icpc.filterAllSources')"
          class="at__sel-sm"
        >
          <el-option value="MP_IMPORT" label="MP" />
          <el-option value="MANUAL" label="MANUAL" />
        </el-select>
      </div>

      <FilterChips
        :model-value="filterStatus"
        :options="statusOptions"
        :label="tr('common.status')"
        @update:model-value="emit('update:filterStatus', $event)"
      />
    </div>

    <div v-if="!filtered.length" class="panel panel--pad">
      <EmptyState compact icon="list" :title="tr('console.icpc.auditEmpty')" />
    </div>

    <!-- Desktop table -->
    <div v-else-if="!isMobile" class="panel data-table-wrap">
      <table class="tm-table at__table">
        <thead>
          <tr>
            <th>#</th>
            <th>{{ tr('console.icpc.colTime') }}</th>
            <th>{{ tr('console.icpc.colTeam') }}</th>
            <th>{{ tr('console.icpc.colProblem') }}</th>
            <th>{{ tr('console.icpc.colPlayer') }}</th>
            <th class="align-right">{{ tr('console.icpc.colScore') }}</th>
            <th class="align-right">{{ tr('console.icpc.colAcc') }}</th>
            <th class="align-right">{{ tr('console.icpc.colCombo') }}</th>
            <th>{{ tr('console.icpc.colMods') }}</th>
            <th>{{ tr('console.icpc.colOutcome') }}</th>
            <th>{{ tr('common.status') }}</th>
            <th>{{ tr('console.icpc.colSource') }}</th>
            <th>{{ tr('console.icpc.colMpGame') }}</th>
            <th>{{ tr('console.icpc.fieldNotes') }}</th>
            <th class="align-right at__col-act">{{ tr('common.actions') }}</th>
          </tr>
        </thead>
        <tbody>
          <tr
            v-for="a in visibleRows"
            :key="a.id"
            :class="{
              'is-void': a.status === 'VOID',
              'is-viol': a.status === 'VIOLATION_MULTI_PLAYER',
              'is-oow': a.status === 'OUT_OF_WINDOW',
            }"
          >
            <td class="tm-num tm-xs tm-muted">#{{ a.id }}</td>
            <td class="at__time-cell">
              <div class="tm-num">+{{ a.elapsedMinutes }}'</div>
              <div class="tm-num tm-xs tm-muted">{{ formatDateTime(a.attemptedAt) }}</div>
            </td>
            <td class="at__team-cell" :title="a.teamName">
              <strong class="at__team">{{ a.teamName }}</strong>
            </td>
            <td>
              <span
                class="at__prob"
                :style="{ '--balloon': problemById.get(a.problemId)?.balloonColor || 'var(--accent)' }"
              >
                {{ a.problemCode }}
              </span>
            </td>
            <td class="at__player-cell" :title="a.playerUsername">
              <span class="at__player">{{ a.playerUsername }}</span>
            </td>
            <td class="align-right tm-num at__score">
              <span v-if="a.masked" class="at__masked">
                <TmIcon name="lock" :size="12" />
                <span>?</span>
              </span>
              <span v-else>{{ formatScore(a.score) }}</span>
            </td>
            <td class="align-right tm-num tm-xs">
              {{ a.masked || a.accuracy == null ? '—' : `${formatDecimal(a.accuracy, 2)}%` }}
            </td>
            <td class="align-right tm-num tm-xs">
              {{ a.masked || a.maxCombo == null ? '—' : a.maxCombo }}
            </td>
            <td class="tm-num tm-xs">{{ a.masked ? '—' : a.playedMods || 'NM' }}</td>
            <td>
              <StatusStamp
                :kind="ICPC_OUTCOME_KIND[a.outcome] || 'neutral'"
                :label="icpcOutcomeLabel(a.outcome, tr)"
                size="sm"
              />
            </td>
            <td>
              <StatusStamp
                :kind="ICPC_ATTEMPT_STATUS_KIND[a.status] || 'neutral'"
                :label="icpcAttemptStatusLabel(a.status, tr)"
                size="sm"
              />
            </td>
            <td class="tm-num tm-xs tm-muted">
              {{ a.source === 'MP_IMPORT' ? 'MP' : 'MANUAL' }}
            </td>
            <td class="tm-num tm-xs">
              <a
                v-if="a.mpMatchId"
                class="at__mp-link"
                :href="OSU_MATCH_URL(a.mpMatchId) || undefined"
                target="_blank"
                rel="noopener noreferrer"
              >
                #{{ a.mpGameId ?? a.mpMatchId }}
                <TmIcon name="external" :size="12" />
              </a>
              <span v-else class="tm-muted">—</span>
            </td>
            <td class="at__notes-cell tm-xs" :title="a.masked ? undefined : a.notes || undefined">
              <span v-if="!a.masked && a.notes" class="at__notes">{{ a.notes }}</span>
              <span v-else class="tm-muted">—</span>
            </td>
            <td class="align-right at__col-act">
              <TmButton
                v-if="canVoidRow(a)"
                variant="danger"
                size="sm"
                @click="emit('void', a)"
              >
                {{ tr('console.icpc.voidBtn') }}
              </TmButton>
            </td>
          </tr>
        </tbody>
      </table>
    </div>

    <!-- Mobile stacked cards -->
    <div v-else class="at__cards">
      <article
        v-for="a in visibleRows"
        :key="a.id"
        class="panel at__card"
        :class="{
          'is-void': a.status === 'VOID',
          'is-viol': a.status === 'VIOLATION_MULTI_PLAYER',
        }"
      >
        <div class="at__card-head">
          <div class="cluster">
            <span
              class="at__prob"
              :style="{ '--balloon': problemById.get(a.problemId)?.balloonColor || 'var(--accent)' }"
            >
              {{ a.problemCode }}
            </span>
            <strong class="break-anywhere">{{ a.teamName }}</strong>
          </div>
          <span class="tm-num tm-xs tm-muted">+{{ a.elapsedMinutes }}'</span>
        </div>

        <div class="at__card-mid">
          <span class="tm-sm at__player">{{ a.playerUsername }}</span>
          <span class="tm-num at__score">
            <span v-if="a.masked" class="at__masked">
              <TmIcon name="lock" :size="12" />
              <span>?</span>
            </span>
            <strong v-else>{{ formatScore(a.score) }}</strong>
          </span>
        </div>

        <div class="at__card-stamps">
          <StatusStamp
            :kind="ICPC_OUTCOME_KIND[a.outcome] || 'neutral'"
            :label="icpcOutcomeLabel(a.outcome, tr)"
            size="sm"
          />
          <StatusStamp
            :kind="ICPC_ATTEMPT_STATUS_KIND[a.status] || 'neutral'"
            :label="icpcAttemptStatusLabel(a.status, tr)"
            size="sm"
          />
          <span class="tm-num tm-xs tm-muted">
            {{ a.source === 'MP_IMPORT' ? 'MP' : 'MANUAL' }}
          </span>
        </div>

        <p v-if="!a.masked && a.notes" class="tm-xs tm-muted at__card-note break-anywhere">
          {{ a.notes }}
        </p>

        <div v-if="canVoidRow(a)" class="at__card-foot">
          <TmButton variant="danger" size="sm" @click="emit('void', a)">
            {{ tr('console.icpc.voidBtn') }}
          </TmButton>
        </div>
      </article>
    </div>

    <div v-if="hasMore" class="at__more">
      <TmButton variant="ghost" size="sm" @click="visibleLimit += 50">
        {{ tr('console.icpc.loadMore', { shown: visibleRows.length, total: filtered.length }) }}
      </TmButton>
    </div>
  </div>
</template>

<style scoped>
.at {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.at__filters {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.at__selects {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.at__sel {
  width: 210px;
}

.at__sel-sm {
  width: 140px;
}

.at__table {
  width: max-content;
  min-width: 100%;
  border-collapse: separate;
  border-spacing: 0;
}

.at__table th,
.at__table td {
  padding: 8px 10px;
}

.at__table th {
  white-space: nowrap;
}

.at__time-cell {
  white-space: nowrap;
}

.at__team-cell,
.at__player-cell {
  white-space: nowrap;
}

.at__team {
  display: block;
  min-width: 132px;
  max-width: 190px;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.at__table .at__player {
  display: block;
  min-width: 96px;
  max-width: 150px;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.at__col-act {
  position: sticky;
  right: 0;
  white-space: nowrap;
  box-shadow: inset 1px 0 0 var(--border);
}

.at__table thead th.at__col-act {
  z-index: 2;
  background: var(--surface-2);
}

.at__table tbody td.at__col-act {
  z-index: 1;
  background: var(--surface);
}

.at__table tbody tr:hover td.at__col-act {
  background: var(--surface-2);
}

.at__prob {
  display: inline-grid;
  place-items: center;
  min-width: 30px;
  height: 22px;
  padding: 0 5px;
  border: 1px solid var(--border);
  border-radius: var(--radius-stamp);
  background: var(--surface-2);
  box-shadow: inset 0 3px 0 var(--balloon);
  font-weight: 800;
  font-size: 0.75rem;
  color: var(--text);
}

.at__masked {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  color: var(--warning-text);
  font-weight: 700;
}

.at__mp-link {
  display: inline-flex;
  align-items: center;
  gap: 3px;
  color: var(--accent-text);
}

.at__notes-cell {
  max-width: 180px;
}

.at__notes {
  display: block;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  color: var(--text-secondary);
}

tr.is-void td {
  color: var(--text-muted);
}

tr.is-void .at__score,
tr.is-void .at__player {
  text-decoration: line-through;
}

tr.is-oow td {
  color: var(--text-muted);
}

tr.is-viol td:first-child {
  box-shadow: inset 3px 0 0 var(--danger);
}

.at__cards {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.at__card {
  padding: 12px 14px;
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.at__card.is-void {
  color: var(--text-muted);
}

.at__card.is-void .at__score,
.at__card.is-void .at__player {
  text-decoration: line-through;
}

.at__card.is-viol {
  box-shadow: inset 3px 0 0 var(--danger);
}

.at__card-head,
.at__card-mid {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.at__card-stamps {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
}

.at__card-note {
  margin: 0;
}

.at__card-foot {
  display: flex;
  justify-content: flex-end;
  padding-top: 6px;
  border-top: 1px solid var(--border);
}

.at__more {
  display: flex;
  justify-content: center;
}
</style>
