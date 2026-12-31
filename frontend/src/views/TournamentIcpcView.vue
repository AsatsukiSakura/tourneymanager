<script setup lang="ts">
import type { ApiId } from '@/api'
import type { IcpcBoardView, IcpcCellResult, IcpcProblemView, IcpcTeamStanding } from '@/api/types'
import { computed, ref, shallowRef, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useI18n } from 'vue-i18n'
import { icpc as icpcApi } from '@/api'
import { useAuthStore } from '@/stores/auth'
import { useAsync } from '@/composables/useAsync'
import { usePolling } from '@/composables/usePolling'
import { useTournamentContext } from '@/composables/tournamentContext'
import { toastError } from '@/components/console/consoleContext'
import { formatClock, formatDateTime, shanghaiNowStamp } from '@/utils/format'
import EmptyState from '@/components/EmptyState.vue'
import ErrorState from '@/components/ErrorState.vue'
import LoadingSkeleton from '@/components/LoadingSkeleton.vue'
import TmButton from '@/components/TmButton.vue'
import TmIcon from '@/components/TmIcon.vue'
import IcpcTimeline from '@/components/icpc/IcpcTimeline.vue'
import IcpcRoomBindBar from '@/components/icpc/IcpcRoomBindBar.vue'
import IcpcToolbar from '@/components/icpc/IcpcToolbar.vue'
import type { IcpcPublicView } from '@/components/icpc/IcpcToolbar.vue'
import IcpcMatrix from '@/components/icpc/IcpcMatrix.vue'
import IcpcProblemGrid from '@/components/icpc/IcpcProblemGrid.vue'
import IcpcLiveFeed from '@/components/icpc/IcpcLiveFeed.vue'
import IcpcCellDrawer from '@/components/icpc/IcpcCellDrawer.vue'
import IcpcProblemDialog from '@/components/icpc/IcpcProblemDialog.vue'

const { t: tr } = useI18n()
const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const ctx = useTournamentContext()

const tournament = computed(() => ctx?.detail.value || null)
const tid = computed(() => String(tournament.value?.id || route.params.id || ''))
const enabled = computed(() => tournament.value?.format === 'ICPC')

// Public board MUST NEVER pass includeFrozen=true
const boardReq = useAsync((id: ApiId, signal: AbortSignal) => icpcApi.board(id, false, { signal }))
const board = shallowRef<IcpcBoardView | null>(null)
const updatedAt = ref('')
const refreshFailed = ref(false)
const refreshToken = ref(0)

// Change detection across silent refreshes (kept for 1 polling cycle)
const changedCells = ref<Set<string>>(new Set())
const newAttemptIds = ref<Set<number>>(new Set())

// UI state (synced with URL query without pushing history entries)
const VALID_VIEWS: readonly IcpcPublicView[] = ['matrix', 'problems', 'feed']
function readInitialView(): IcpcPublicView {
  const raw = String(route.query.view || '')
  return (VALID_VIEWS as readonly string[]).includes(raw) ? (raw as IcpcPublicView) : 'matrix'
}

const activeView = ref<IcpcPublicView>(readInitialView())
const searchQuery = ref(typeof route.query.q === 'string' ? route.query.q : '')
const highlightMine = ref(true)

// Drawer & Dialog state
const drawerOpen = ref(false)
const drawerEntrantId = ref<number | null>(null)
const drawerProblemId = ref<number | null>(null)

const problemDialogOpen = ref(false)
const dialogProblemId = ref<number | null>(null)

const matrixRef = ref<InstanceType<typeof IcpcMatrix> | null>(null)

function syncUrlQuery() {
  const next: Record<string, string> = {}
  if (activeView.value !== 'matrix') next.view = activeView.value
  const q = searchQuery.value.trim()
  if (q) next.q = q
  if (drawerOpen.value && drawerEntrantId.value != null && drawerProblemId.value != null) {
    next.team = String(drawerEntrantId.value)
    next.problem = String(drawerProblemId.value)
  }
  const cur = route.query
  const same =
    (cur.view || undefined) === next.view &&
    (cur.q || undefined) === next.q &&
    (cur.team || undefined) === next.team &&
    (cur.problem || undefined) === next.problem
  if (!same) {
    void router.replace({ query: next })
  }
}

watch([activeView, searchQuery, drawerOpen, drawerEntrantId, drawerProblemId], syncUrlQuery)

function computeDiff(prev: IcpcBoardView | null, next: IcpcBoardView) {
  if (!prev || prev.tournamentId !== next.tournamentId) {
    changedCells.value = new Set()
    newAttemptIds.value = new Set()
    return
  }
  const prevCellMap = new Map<string, string>()
  for (const row of prev.standings) {
    for (const c of row.cells) {
      prevCellMap.set(
        `${row.entrantId}:${c.problemId}`,
        `${c.cellStatus}|${c.passCount}|${c.wrongAttempts}|${c.nearMissAttempts}|${c.pendingFrozenCount}|${c.solveMinute ?? ''}`,
      )
    }
  }
  const nextChanged = new Set<string>()
  for (const row of next.standings) {
    for (const c of row.cells) {
      const key = `${row.entrantId}:${c.problemId}`
      const sig = `${c.cellStatus}|${c.passCount}|${c.wrongAttempts}|${c.nearMissAttempts}|${c.pendingFrozenCount}|${c.solveMinute ?? ''}`
      if (prevCellMap.get(key) !== sig) nextChanged.add(key)
    }
  }
  changedCells.value = nextChanged

  const prevIds = new Set(prev.recentAttempts.map((a) => a.id))
  const added = new Set<number>()
  for (const a of next.recentAttempts) {
    if (!prevIds.has(a.id)) added.add(a.id)
  }
  newAttemptIds.value = added
}

function applyDeepLinkIfNeeded(data: IcpcBoardView) {
  if (!data.canViewProblems) return
  const qTeam = Number(route.query.team)
  const qProb = Number(route.query.problem)
  if (Number.isFinite(qTeam) && qTeam > 0 && Number.isFinite(qProb) && qProb > 0) {
    const teamExists = data.standings.some((s) => s.entrantId === qTeam)
    const probExists = data.problems.some((p) => p.id === qProb)
    if (teamExists && probExists && !drawerOpen.value) {
      drawerEntrantId.value = qTeam
      drawerProblemId.value = qProb
      drawerOpen.value = true
    }
  }
}

async function fetchBoard(mode: 'initial' | 'manual' | 'silent') {
  if (!tid.value || !enabled.value) return
  const res = await boardReq.run(tid.value)
  if (res.ok) {
    computeDiff(board.value, res.data)
    board.value = res.data
    refreshFailed.value = false
    updatedAt.value = shanghaiNowStamp().slice(11, 19)
    if (mode !== 'initial') refreshToken.value++
    if (!res.data.canViewProblems && activeView.value !== 'matrix') {
      activeView.value = 'matrix'
    }
    if (mode === 'initial') applyDeepLinkIfNeeded(res.data)
  } else if ('error' in res) {
    if (mode === 'silent') {
      refreshFailed.value = true
    } else if (mode === 'manual') {
      refreshFailed.value = true
      toastError(res.error)
    }
  }
}

function manualRefresh() {
  void fetchBoard(board.value ? 'manual' : 'initial')
}

// Reset and fetch on tournament switch
watch(
  [tid, enabled],
  ([id, isIcpc], [prevId]) => {
    if (id !== prevId) {
      board.value = null
      refreshFailed.value = false
      changedCells.value = new Set()
      newAttemptIds.value = new Set()
      drawerOpen.value = false
      problemDialogOpen.value = false
    }
    if (id && isIcpc) void fetchBoard('initial')
  },
  { immediate: true },
)

const isLive = computed(() => board.value?.config.status === 'LIVE')

// Follow the start and post-contest unfreeze as well as live submissions.
const polling = usePolling(() => fetchBoard('silent'), 10000, { immediate: false })

watch(
  [() => !!board.value && (board.value.config.status !== 'COMPLETED' || board.value.config.scoreboardFrozen), enabled],
  ([live, isIcpc]) => {
    if (live && isIcpc) polling.restart()
    else polling.stop()
  },
  { immediate: true },
)

/* ----------------------------------------------------------- computed */
const problemRange = computed(() => {
  const list = board.value?.problems || []
  if (!list.length) return ''
  if (list.length === 1) return list[0].code
  return `${list[0].code}–${list[list.length - 1].code}`
})

const myRoomInfo = computed(() => {
  const b = board.value
  const uid = auth.user?.osuUserId
  if (!b || b.myEntrantId == null || !uid) return null
  if (b.config.status === 'COMPLETED') return null
  const room = b.rooms.find((r) => r.entrantId === b.myEntrantId)
  if (!room) return null
  const member = room.members.find((m) => m.osuUserId === uid)
  if (!member) return null
  return {
    room,
    isCaptain: member.role === 'CAPTAIN',
  }
})

const lockedStartText = computed(() => {
  const start = board.value?.config.contestStartAt
  return start ? formatDateTime(start) : tr('icpc.notScheduled')
})

const frozenTimeText = computed(() => {
  const freezeAt = board.value?.config.freezeStartAt
  return formatClock(freezeAt, '—')
})

const selectedTeam = computed<IcpcTeamStanding | null>(() => {
  if (!board.value || drawerEntrantId.value == null) return null
  return board.value.standings.find((s) => s.entrantId === drawerEntrantId.value) ?? null
})

const selectedProblemForDrawer = computed<IcpcProblemView | null>(() => {
  if (!board.value || drawerProblemId.value == null) return null
  return board.value.problems.find((p) => p.id === drawerProblemId.value) ?? null
})

const selectedCell = computed<IcpcCellResult | null>(() => {
  if (!selectedTeam.value || !selectedProblemForDrawer.value) return null
  const found = selectedTeam.value.cells.find((c) => c.problemId === selectedProblemForDrawer.value!.id)
  if (found) return found
  return {
    problemId: selectedProblemForDrawer.value.id,
    problemCode: selectedProblemForDrawer.value.code,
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
})

const selectedProblemForDialog = computed<IcpcProblemView | null>(() => {
  if (!board.value || dialogProblemId.value == null) return null
  return board.value.problems.find((p) => p.id === dialogProblemId.value) ?? null
})

function onSelectCell(entrantId: number, problemId: number) {
  drawerEntrantId.value = entrantId
  drawerProblemId.value = problemId
  drawerOpen.value = true
}

function onSelectProblem(problemId: number) {
  dialogProblemId.value = problemId
  problemDialogOpen.value = true
}

function onJumpToMine() {
  matrixRef.value?.scrollToMine()
}

function onRoomBound() {
  void fetchBoard('silent')
}
</script>

<template>
  <div class="icpc">
    <!-- Format mismatch -->
    <EmptyState
      v-if="tournament && !enabled"
      icon="grid"
      :title="tr('icpc.disabledTitle')"
      :description="tr('icpc.disabledDesc')"
    >
      <TmButton variant="ghost" :to="{ name: 'tournament-overview', params: { id: tid } }">
        {{ tr('coach.goToOverview') }}
      </TmButton>
    </EmptyState>

    <!-- Initial loading skeleton (never shown during background refreshes) -->
    <div v-else-if="boardReq.loading.value && !board" class="icpc__skeleton">
      <LoadingSkeleton variant="block" :height="176" />
      <LoadingSkeleton variant="block" :height="40" />
      <LoadingSkeleton variant="lines" :count="8" />
    </div>

    <!-- Initial error -->
    <ErrorState
      v-else-if="boardReq.error.value && !board"
      :error="boardReq.error.value"
      :title="tr('icpc.loadError')"
      @retry="manualRefresh"
    />

    <!-- Loaded ICPC board -->
    <template v-else-if="board">
      <!-- 1. Contest Timeline & Freeze-Zone Progress Hero -->
      <IcpcTimeline
        :config="board.config"
        :server-time="board.serverTime"
      />

      <!-- 2. Captain Quick MP Room Bind Bar (active member only, before COMPLETED) -->
      <IcpcRoomBindBar
        v-if="myRoomInfo"
        :tournament-id="tid"
        :room="myRoomInfo.room"
        :is-captain="myRoomInfo.isCaptain"
        @bound="onRoomBound"
      />

      <!-- 3. Locked state when problems are not yet published -->
      <section v-if="!board.canViewProblems" class="icpc__locked">
        <EmptyState
          icon="lock"
          :title="tr('icpc.lockedTitle')"
          :description="tr('icpc.lockedDesc', { time: lockedStartText })"
        >
          <p class="tm-xs tm-num tm-muted">
            {{ tr('icpc.teamsRegistered', { n: board.standings.length }) }}
          </p>
        </EmptyState>
      </section>

      <!-- 4. Published board views -->
      <template v-else>
        <IcpcToolbar
          v-model:view="activeView"
          v-model:query="searchQuery"
          v-model:highlight-mine="highlightMine"
          :can-view-problems="board.canViewProblems"
          :problem-range="problemRange"
          :my-entrant-id="board.myEntrantId"
          :is-live="isLive"
          :updated-at="updatedAt"
          :refresh-failed="refreshFailed"
          :loading="boardReq.loading.value"
          :can-console="!!ctx?.canConsole.value"
          :tournament-id="tid"
          @jump-mine="onJumpToMine"
          @refresh="manualRefresh"
        />

        <!-- Public Frozen Banner -->
        <div v-if="board.config.scoreboardFrozen" class="icpc-banner icpc-banner--frozen" role="status">
          <TmIcon name="lock" :size="16" />
          <span>{{ tr('icpc.frozenBanner', { time: frozenTimeText }) }}</span>
        </div>

        <!-- Active View -->
        <IcpcMatrix
          v-if="activeView === 'matrix'"
          ref="matrixRef"
          :problems="board.problems"
          :standings="board.standings"
          :solvers-required="board.config.solversRequired"
          :my-entrant-id="board.myEntrantId"
          :highlight-mine="highlightMine"
          :query="searchQuery"
          :changed-cells="changedCells"
          @select-cell="onSelectCell"
          @select-problem="onSelectProblem"
        />

        <IcpcProblemGrid
          v-else-if="activeView === 'problems'"
          :problems="board.problems"
          @select-problem="onSelectProblem"
        />

        <IcpcLiveFeed
          v-else
          :attempts="board.recentAttempts"
          :problems="board.problems"
          :query="searchQuery"
          :new-attempt-ids="newAttemptIds"
          @select-cell="onSelectCell"
        />
      </template>

      <!-- 5. Cell Detail Drawer (teleported) -->
      <IcpcCellDrawer
        v-model="drawerOpen"
        :tournament-id="tid"
        :team="selectedTeam"
        :problem="selectedProblemForDrawer"
        :cell="selectedCell"
        :solvers-required="board.config.solversRequired"
        :wrong-attempt-penalty-minutes="board.config.wrongAttemptPenaltyMinutes"
        :max-simultaneous-players="board.config.maxSimultaneousPlayers"
        :refresh-token="refreshToken"
        @open-problem="onSelectProblem"
      />

      <!-- 6. Problem Detail Dialog (teleported) -->
      <IcpcProblemDialog
        v-model="problemDialogOpen"
        :problem="selectedProblemForDialog"
      />
    </template>
  </div>
</template>

<style scoped>
.icpc {
  display: flex;
  flex-direction: column;
  gap: 20px;
}

@media (min-width: 1024px) {
  .icpc {
    gap: 24px;
  }
}

.icpc__skeleton {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.icpc__locked {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.icpc-banner {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 10px 14px;
  border-radius: var(--radius-panel);
  font-size: 0.875rem;
}

.icpc-banner--frozen {
  border: 1px solid var(--warning-border);
  background: var(--warning-bg);
  color: var(--warning-text);
}
</style>
