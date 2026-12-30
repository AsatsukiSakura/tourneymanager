<script setup lang="ts">
import type { ApiId } from '@/api'
import type {
  IcpcAttemptStatus,
  IcpcAttemptView,
  IcpcBatchImportSummary,
  IcpcBoardView,
  IcpcProblemView,
  IcpcRoomImportSummary,
} from '@/api/types'
import { computed, nextTick, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { icpc as icpcApi } from '@/api'
import { useAsync } from '@/composables/useAsync'
import { usePolling } from '@/composables/usePolling'
import { toastError, useConsole } from '@/components/console/consoleContext'
import { ICPC_STATUS_KIND, icpcStatusLabel } from '@/utils/labels'
import { problemRangeLabel } from '@/components/console/icpc/icpcStaffHelpers'
import SectionHeading from '@/components/SectionHeading.vue'
import StatusStamp from '@/components/StatusStamp.vue'
import TmButton from '@/components/TmButton.vue'
import ErrorState from '@/components/ErrorState.vue'
import LoadingSkeleton from '@/components/LoadingSkeleton.vue'
import ConsoleNotice from '@/components/console/ConsoleNotice.vue'
import IcpcLifecyclePanel from '@/components/console/icpc/IcpcLifecyclePanel.vue'
import IcpcSyncSummaryDialog from '@/components/console/icpc/IcpcSyncSummaryDialog.vue'
import IcpcRulesForm from '@/components/console/icpc/IcpcRulesForm.vue'
import IcpcProblemManager from '@/components/console/icpc/IcpcProblemManager.vue'
import IcpcProblemDrawer from '@/components/console/icpc/IcpcProblemDrawer.vue'
import IcpcBatchProblemsDialog from '@/components/console/icpc/IcpcBatchProblemsDialog.vue'
import IcpcRoomsPanel from '@/components/console/icpc/IcpcRoomsPanel.vue'
import IcpcAttemptEntry from '@/components/console/icpc/IcpcAttemptEntry.vue'
import IcpcAuditTable from '@/components/console/icpc/IcpcAuditTable.vue'
import IcpcVoidDialog from '@/components/console/icpc/IcpcVoidDialog.vue'

const { t: tr } = useI18n()
const c = useConsole()

const tid = computed(() => c.id.value)
const enabled = computed(() => c.isIcpc.value)
const isArchived = computed(() => c.isArchived.value)
const canManage = computed(() => c.can('manage') && !isArchived.value)
const canPool = computed(() => c.can('mappool') && !isArchived.value)
const canMatch = computed(() => c.can('match') && !isArchived.value)
const teamMaxSize = computed(() => c.tournament.value?.teamMaxSize ?? 3)

const includeFrozen = ref(true)
const refreshing = ref(false)

// 05 Audit log filters
const filterEntrantId = ref<number | null>(null)
const filterProblemId = ref<number | null>(null)
const filterStatus = ref<IcpcAttemptStatus | ''>('')
const auditSectionRef = ref<HTMLElement | null>(null)

// Dialogs & drawers
const syncSummary = ref<IcpcBatchImportSummary | null>(null)
const syncSummaryOpen = ref(false)
const problemDrawerOpen = ref(false)
const editingProblem = ref<IcpcProblemView | null>(null)
const batchDialogOpen = ref(false)
const voidDialogOpen = ref(false)
const voidingAttempt = ref<IcpcAttemptView | null>(null)

const boardReq = useAsync(
  (p: { id: ApiId; truth: boolean }, signal: AbortSignal) =>
    icpcApi.board(p.id, p.truth, { signal }),
)
const allAttemptsReq = useAsync(
  (p: { id: ApiId; truth: boolean }, signal: AbortSignal) =>
    icpcApi.attempts(p.id, { includeFrozen: p.truth }, { signal }),
)
const filteredAttemptsReq = useAsync(
  (
    p: {
      id: ApiId
      truth: boolean
      entrantId: number | null
      problemId: number | null
      status: IcpcAttemptStatus | ''
    },
    signal: AbortSignal,
  ) =>
    icpcApi.attempts(
      p.id,
      {
        includeFrozen: p.truth,
        ...(p.entrantId != null ? { entrantId: p.entrantId } : {}),
        ...(p.problemId != null ? { problemId: p.problemId } : {}),
        ...(p.status ? { status: p.status } : {}),
      },
      { signal },
    ),
)

const board = computed<IcpcBoardView | null>(() => boardReq.data.value)
const allAttempts = computed<IcpcAttemptView[]>(() => allAttemptsReq.data.value ?? [])
const hasAuditFilters = computed(
  () => filterEntrantId.value != null || filterProblemId.value != null || Boolean(filterStatus.value),
)
const auditAttempts = computed<IcpcAttemptView[]>(() =>
  hasAuditFilters.value ? (filteredAttemptsReq.data.value ?? []) : allAttempts.value,
)

const initialLoading = computed(() => boardReq.loading.value && !board.value)

// KPI derivations
const problemRange = computed(() => problemRangeLabel(board.value?.problems ?? []))
const boundRoomsCount = computed(
  () => (board.value?.rooms ?? []).filter((r) => r.mpMatchId != null).length,
)
const totalRoomsCount = computed(() => board.value?.rooms.length ?? 0)
const unboundWhileLive = computed(
  () => board.value?.config.status === 'LIVE' && totalRoomsCount.value > boundRoomsCount.value,
)
const validAttemptsCount = computed(
  () => allAttempts.value.filter((a) => a.status === 'VALID').length,
)
const violationAttemptsCount = computed(
  () => allAttempts.value.filter((a) => a.status === 'VIOLATION_MULTI_PLAYER').length,
)

async function fetchAttempts() {
  if (!tid.value || !enabled.value) return
  const tasks: Promise<unknown>[] = [
    allAttemptsReq.run({ id: tid.value, truth: includeFrozen.value }),
  ]
  if (hasAuditFilters.value) {
    tasks.push(
      filteredAttemptsReq.run({
        id: tid.value,
        truth: includeFrozen.value,
        entrantId: filterEntrantId.value,
        problemId: filterProblemId.value,
        status: filterStatus.value,
      }),
    )
  }
  await Promise.all(tasks)
}

async function fetchAll(manual = false) {
  if (!tid.value || !enabled.value) return
  if (manual) refreshing.value = true
  try {
    const [boardRes] = await Promise.all([
      boardReq.run({ id: tid.value, truth: includeFrozen.value }),
      fetchAttempts(),
    ])
    if (manual && !boardRes.ok && 'error' in boardRes && boardRes.error.code !== 'ABORTED') {
      toastError(boardRes.error)
    }
  } finally {
    if (manual) refreshing.value = false
  }
}

async function silentRefresh() {
  if (!tid.value || !enabled.value) return
  await fetchAll(false)
}

const polling = usePolling(silentRefresh, 10000, { immediate: false })

watch(
  [tid, enabled],
  () => {
    filterEntrantId.value = null
    filterProblemId.value = null
    filterStatus.value = ''
    syncSummary.value = null
    if (tid.value && enabled.value) {
      fetchAll(false)
    }
  },
  { immediate: true },
)

watch(includeFrozen, () => {
  if (tid.value && enabled.value) fetchAll(false)
})

watch([filterEntrantId, filterProblemId, filterStatus], () => {
  if (!tid.value || !enabled.value) return
  if (hasAuditFilters.value) {
    filteredAttemptsReq.run({
      id: tid.value,
      truth: includeFrozen.value,
      entrantId: filterEntrantId.value,
      problemId: filterProblemId.value,
      status: filterStatus.value,
    })
  }
})

// Poll only while contest is LIVE.
watch(
  () => board.value?.config.status,
  (st) => {
    if (st === 'LIVE') polling.restart()
    else polling.stop()
  },
  { immediate: true },
)

function onBoardUpdated(updated: IcpcBoardView) {
  if (includeFrozen.value) {
    boardReq.data.value = updated
  }
  fetchAll(false)
}

function onSingleRoomSynced(summary: IcpcRoomImportSummary) {
  syncSummary.value = {
    roomsAttempted: 1,
    roomsSucceeded: summary.error ? 0 : 1,
    roomsFailed: summary.error ? 1 : 0,
    results: [summary],
  }
}

function openAddProblem() {
  editingProblem.value = null
  problemDrawerOpen.value = true
}

function openEditProblem(p: IcpcProblemView) {
  editingProblem.value = p
  problemDrawerOpen.value = true
}

function openVoidDialog(a: IcpcAttemptView) {
  voidingAttempt.value = a
  voidDialogOpen.value = true
}

async function jumpToViolations() {
  filterStatus.value = 'VIOLATION_MULTI_PLAYER'
  await nextTick()
  auditSectionRef.value?.scrollIntoView({ behavior: 'smooth', block: 'start' })
}
</script>

<template>
  <div class="sj">
    <SectionHeading
      :index="c.sectionIndex('console-icpc', '03')"
      :eyebrow="tr('console.icpc.eyebrow')"
      :title="tr('console.icpc.title')"
      :description="tr('console.icpc.desc')"
    >
      <template #actions>
        <TmButton
          v-if="enabled"
          variant="secondary"
          size="sm"
          icon-right="external"
          :to="{ name: 'tournament-icpc', params: { id: tid } }"
        >
          {{ tr('console.icpc.viewPublic') }}
        </TmButton>
        <TmButton
          v-if="enabled"
          variant="secondary"
          size="sm"
          icon-left="refresh"
          :loading="refreshing"
          @click="fetchAll(true)"
        >
          {{ tr('common.refresh') }}
        </TmButton>
      </template>
    </SectionHeading>

    <ConsoleNotice v-if="!enabled" tone="info">
      {{ tr('console.icpc.notIcpcNotice') }}
    </ConsoleNotice>

    <template v-else>
      <ConsoleNotice v-if="isArchived" tone="lock">
        {{ tr('console.icpc.archivedNotice') }}
      </ConsoleNotice>

      <LoadingSkeleton v-if="initialLoading" variant="lines" :count="8" />
      <ErrorState
        v-else-if="boardReq.error.value && !board"
        :error="boardReq.error.value"
        :title="tr('console.icpc.loadError')"
        @retry="fetchAll(true)"
      />

      <template v-else-if="board">
        <!-- 4-tile .sb__summary KPI bar -->
        <div class="sb__summary">
          <div class="sb__fig">
            <span class="tm-eyebrow">{{ tr('console.icpc.kpiStatus') }}</span>
            <div class="sj__kpi-stamps">
              <StatusStamp
                :kind="ICPC_STATUS_KIND[board.config.status] || 'neutral'"
                :label="icpcStatusLabel(board.config.status, tr)"
                :pulse="board.config.status === 'LIVE'"
                size="sm"
              />
              <StatusStamp
                v-if="board.config.scoreboardFrozen"
                kind="warning"
                :label="tr('icpc.frozen')"
                size="sm"
              />
              <StatusStamp
                v-else-if="board.config.scoreboardUnfrozen"
                kind="accent"
                :label="tr('icpc.unfrozen')"
                size="sm"
              />
              <StatusStamp
                v-if="board.showingFrozenTruth"
                kind="signal"
                :label="tr('console.icpc.truthStamp')"
                size="sm"
              />
            </div>
          </div>

          <div class="sb__fig">
            <span class="tm-eyebrow">{{ tr('console.icpc.kpiProblems') }}</span>
            <strong class="tm-num" :class="{ 'sj__warn': board.problems.length === 0 }">
              {{ board.problems.length }}
            </strong>
            <span
              class="tm-xs"
              :class="board.problems.length === 0 ? 'sj__warn' : 'tm-muted tm-num'"
            >
              {{ board.problems.length > 0 ? problemRange : tr('console.icpc.kpiNoProblems') }}
            </span>
          </div>

          <div class="sb__fig">
            <span class="tm-eyebrow">{{ tr('console.icpc.kpiRooms') }}</span>
            <strong class="tm-num" :class="{ 'sj__warn': unboundWhileLive }">
              {{ boundRoomsCount }} / {{ totalRoomsCount }}
            </strong>
            <span class="tm-xs tm-muted">{{ tr('console.icpc.kpiRoomsSub') }}</span>
          </div>

          <div class="sb__fig">
            <span class="tm-eyebrow">{{ tr('console.icpc.kpiAttempts') }}</span>
            <strong class="tm-num">
              <span>{{ validAttemptsCount }}</span>
              <span class="tm-muted"> / </span>
              <span :class="{ 'sj__danger': violationAttemptsCount > 0 }">
                {{ violationAttemptsCount }}
              </span>
            </strong>
            <span class="tm-xs tm-muted">{{ tr('console.icpc.kpiAttemptsSub') }}</span>
          </div>
        </div>

        <!-- 01 Lifecycle & Jury Controls -->
        <IcpcLifecyclePanel
          :tournament-id="tid"
          :board="board"
          :include-frozen="includeFrozen"
          :total-attempts-count="allAttempts.length"
          :last-sync-summary="syncSummary"
          :can-manage="canManage"
          :can-match="canMatch"
          @update:include-frozen="includeFrozen = $event"
          @board-updated="onBoardUpdated"
          @sync-summary="syncSummary = $event"
          @open-sync-summary="syncSummaryOpen = true"
          @refresh="fetchAll(false)"
        />

        <!-- 02 Rules Configuration -->
        <IcpcRulesForm
          :tournament-id="tid"
          :config="board.config"
          :team-max-size="teamMaxSize"
          :can-manage="canManage"
          @saved="fetchAll(false)"
          @refresh="fetchAll(false)"
        />

        <!-- 03 Problem Pool (A–M) Manager -->
        <IcpcProblemManager
          :tournament-id="tid"
          :status="board.config.status"
          :problems="board.problems"
          :can-manage-pool="canPool"
          @add="openAddProblem"
          @batch-add="batchDialogOpen = true"
          @edit="openEditProblem"
          @deleted="fetchAll(false)"
        />

        <!-- 04 Team MP Rooms & DOMjudge Violation Queue -->
        <IcpcRoomsPanel
          :tournament-id="tid"
          :status="board.config.status"
          :rooms="board.rooms"
          :standings="board.standings"
          :problems="board.problems"
          :attempts="allAttempts"
          :max-simultaneous-players="board.config.maxSimultaneousPlayers"
          :can-match="canMatch"
          @changed="fetchAll(false)"
          @synced="onSingleRoomSynced"
          @void="openVoidDialog"
          @show-all-violations="jumpToViolations"
        />

        <!-- 05 Manual Attempt Entry & Audit Log -->
        <section ref="auditSectionRef" class="sj__s05">
          <SectionHeading
            index="05"
            :eyebrow="tr('console.icpc.s05Eyebrow')"
            :title="tr('console.icpc.s05Title')"
            :description="tr('console.icpc.s05Desc')"
            :level="3"
          />

          <IcpcAttemptEntry
            :tournament-id="tid"
            :config="board.config"
            :rooms="board.rooms"
            :problems="board.problems"
            :can-match="canMatch"
            @recorded="fetchAll(false)"
          />

          <IcpcAuditTable
            :attempts="auditAttempts"
            :all-attempts="allAttempts"
            :rooms="board.rooms"
            :problems="board.problems"
            :status="board.config.status"
            :can-match="canMatch"
            :filter-entrant-id="filterEntrantId"
            :filter-problem-id="filterProblemId"
            :filter-status="filterStatus"
            @update:filter-entrant-id="filterEntrantId = $event"
            @update:filter-problem-id="filterProblemId = $event"
            @update:filter-status="filterStatus = $event"
            @void="openVoidDialog"
          />
        </section>

        <!-- Dialogs & Drawers -->
        <IcpcSyncSummaryDialog
          v-model="syncSummaryOpen"
          :summary="syncSummary"
        />

        <IcpcProblemDrawer
          v-model="problemDrawerOpen"
          :tournament-id="tid"
          :status="board.config.status"
          :problem="editingProblem"
          :existing-problems="board.problems"
          @saved="fetchAll(false)"
        />

        <IcpcBatchProblemsDialog
          v-model="batchDialogOpen"
          :tournament-id="tid"
          :existing-problems="board.problems"
          @saved="fetchAll(false)"
        />

        <IcpcVoidDialog
          v-model="voidDialogOpen"
          :tournament-id="tid"
          :attempt="voidingAttempt"
          @voided="fetchAll(false)"
          @refresh="fetchAll(false)"
        />
      </template>
    </template>
  </div>
</template>

<style scoped>
.sj {
  display: flex;
  flex-direction: column;
  gap: 28px;
}

.sb__summary {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(150px, 1fr));
  gap: 10px;
}

.sb__fig {
  padding: 12px 14px;
  border: 1px solid var(--border);
  border-radius: var(--radius-panel);
  background: var(--surface);
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 6px;
}

.sb__fig strong {
  font-size: 1.0625rem;
}

.sj__kpi-stamps {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.sj__warn {
  color: var(--warning-text);
}

.sj__danger {
  color: var(--danger-text);
}

.sj__s05 {
  display: flex;
  flex-direction: column;
  gap: 14px;
}
</style>
