<script setup lang="ts">
import type { DraftCaptain, DraftOrderSort, DraftPlayer } from '@/api/types'
import type { ApiId } from '@/api'
import { computed, reactive, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { ElMessage } from 'element-plus'
import { draft as draftApi } from '@/api'
import { errorMessage, toApiError } from '@/api/client'
import { useAsync } from '@/composables/useAsync'
import { useIsMobile } from '@/composables/useMediaQuery'
import { confirmAction, toastError, useConsole } from '@/components/console/consoleContext'
import { formatDateTime, formatDecimal, formatNumber, formatSeed } from '@/utils/format'
import {
  DRAFT_ORDER_SORTS,
  draftModeLabel,
  draftOrderSortLabel,
  draftTimingLabel,
} from '@/utils/labels'
import SectionHeading from '@/components/SectionHeading.vue'
import StatusStamp from '@/components/StatusStamp.vue'
import TmButton from '@/components/TmButton.vue'
import TmIcon from '@/components/TmIcon.vue'
import EmptyState from '@/components/EmptyState.vue'
import ErrorState from '@/components/ErrorState.vue'
import LoadingSkeleton from '@/components/LoadingSkeleton.vue'
import ConsoleNotice from '@/components/console/ConsoleNotice.vue'
import FilterChips from '@/components/console/FilterChips.vue'

const { t: tr } = useI18n()
const c = useConsole()
const isMobile = useIsMobile()
const t = computed(() => c.tournament.value)
const tid = computed(() => c.id.value)

const isDraftFormat = computed(() => c.isDraftFormat.value)
const canManage = computed(() => c.can('manage') && !c.isArchived.value)

const req = useAsync((id: ApiId, signal: AbortSignal) => draftApi.board(id, { signal }))
const board = computed(() => req.data.value)

function load() {
  if (!tid.value || !isDraftFormat.value) return Promise.resolve()
  return req.run(tid.value)
}
watch(() => `${tid.value}|${isDraftFormat.value}`, load, { immediate: true })

const status = computed(() => board.value?.status || 'SETUP')
const isSetup = computed(() => status.value === 'SETUP')
const isLive = computed(() => status.value === 'LIVE')
const isCompleted = computed(() => status.value === 'COMPLETED')
const isFinalized = computed(() => status.value === 'FINALIZED')
const isAfterQualifiers = computed(() => board.value?.draftTiming === 'AFTER_QUALIFIERS')
const isCoachDraft = computed(() => board.value?.draftMode === 'COACH')
const stageReady = computed(() => !!board.value?.stageReady)
const canWrite = computed(() => canManage.value && stageReady.value)

const captains = computed(() => (Array.isArray(board.value?.captains) ? board.value.captains : []))
const available = computed(() => (Array.isArray(board.value?.availablePlayers) ? board.value.availablePlayers : []))
const availableCoaches = computed(() => (Array.isArray(board.value?.availableCoaches) ? board.value.availableCoaches : []))
const picks = computed(() => (Array.isArray(board.value?.picks) ? board.value.picks : []))
const currentTurn = computed(() => board.value?.currentTurn || null)
const latestPick = computed(() => (picks.value.length ? picks.value[picks.value.length - 1] : null))

/* ----------------------------------------------------------- roster size */
const rosterSize = ref(2)
const savingSize = ref(false)
const dirtySize = computed(() => rosterSize.value !== board.value?.rosterSize)
watch(
  () => board.value?.rosterSize,
  (v) => {
    if (typeof v === 'number') rosterSize.value = v
  },
  { immediate: true },
)

async function saveRosterSize() {
  savingSize.value = true
  try {
    const res = await draftApi.updateConfig(tid.value, { rosterSize: rosterSize.value })
    req.commit(res)
    ElMessage.success(tr('draft.console.rosterSizeSaved', { size: res.rosterSize }))
  } catch (error) {
    toastError(error, tr('common.operationFailed'))
  } finally {
    savingSize.value = false
  }
}

/* ------------------------------------------------------------ readiness */
const neededPicks = computed(() => {
  if (captains.value.length < 2) return 0
  return isCoachDraft.value
    ? captains.value.length * rosterSize.value
    : captains.value.length * (rosterSize.value - 1)
})
const checks = computed(() => [
  { ok: stageReady.value, label: tr('draft.console.checkStage') },
  { ok: captains.value.length >= 2, label: tr('draft.console.checkCaptains', { count: captains.value.length }) },
  { ok: captains.value.length >= 2 && (board.value?.availablePoolCount ?? 0) >= neededPicks.value, label: tr('draft.console.checkPool', { pool: board.value?.availablePoolCount ?? 0, needed: neededPicks.value }) },
])
const allReady = computed(() => checks.value.every((x) => x.ok))

/* ------------------------------------------------------- appoint captain / coach */
const appointDlg = reactive({ open: false, saving: false, error: '', fieldErrors: {} as Record<string, string> })
const appointForm = reactive({
  registrationId: null as number | null,
  coachRegistrationId: null as number | null,
  teamName: '',
  teamTag: '',
  teamDescription: '',
})
const appointFilter = ref('all')

const appointCandidates = computed(() => {
  if (appointFilter.value === 'volunteer') return available.value.filter((p) => p.captainVolunteer)
  return available.value
})

const appointFilterOptions = computed(() => [
  { value: 'all', label: tr('draft.console.allApproved'), count: available.value.length },
  { value: 'volunteer', label: tr('draft.console.volunteerOnly'), count: available.value.filter((p) => p.captainVolunteer).length },
])

function openAppoint() {
  appointFilter.value = available.value.some((p) => p.captainVolunteer) ? 'volunteer' : 'all'
  Object.assign(appointForm, { registrationId: null, coachRegistrationId: null, teamName: '', teamTag: '', teamDescription: '' })
  Object.assign(appointDlg, { open: true, saving: false, error: '', fieldErrors: {} as Record<string, string> })
}

async function submitAppoint() {
  appointDlg.error = ''
  appointDlg.fieldErrors = {}
  if (isCoachDraft.value) {
    if (!appointForm.coachRegistrationId) {
      appointDlg.fieldErrors = { coachRegistrationId: tr('draft.console.appointCoachLabel') }
      return
    }
  } else if (!appointForm.registrationId) {
    appointDlg.fieldErrors = { registrationId: tr('draft.console.appointPlayerLabel') }
    return
  }
  appointDlg.saving = true
  try {
    const payload = isCoachDraft.value
      ? {
          coachRegistrationId: appointForm.coachRegistrationId,
          teamName: appointForm.teamName.trim() || null,
          teamTag: appointForm.teamTag.trim() || null,
          teamDescription: appointForm.teamDescription.trim() || '',
        }
      : {
          registrationId: appointForm.registrationId,
          teamName: appointForm.teamName.trim() || null,
          teamTag: appointForm.teamTag.trim() || null,
          teamDescription: appointForm.teamDescription.trim() || '',
        }
    const res = await draftApi.addCaptain(tid.value, payload)
    req.commit(res)
    appointDlg.open = false
    ElMessage.success(tr('draft.console.appointSuccess'))
  } catch (error) {
    const err = toApiError(error)
    appointDlg.fieldErrors = err.fieldErrors || {}
    appointDlg.error = errorMessage(err, tr('common.operationFailed'))
  } finally {
    appointDlg.saving = false
  }
}

async function removeCaptain(cap: DraftCaptain) {
  const ok = await confirmAction(
    tr('draft.console.removeCaptainConfirm', { name: cap.username }),
    tr('draft.console.removeCaptainTitle'),
    { confirmText: tr('draft.console.removeCaptain'), type: 'warning' },
  )
  if (!ok) return
  try {
    const res = await draftApi.removeCaptain(tid.value, cap.id)
    req.commit(res)
    ElMessage.success(tr('draft.console.removeCaptainSuccess'))
  } catch (error) {
    toastError(error, tr('common.operationFailed'))
  }
}

/* ----------------------------------------------------------- edit team */
const editDlg = reactive({ open: false, captain: null as DraftCaptain | null, saving: false, error: '', fieldErrors: {} as Record<string, string> })
const editForm = reactive({ teamName: '', teamTag: '', teamDescription: '' })

function openEditTeam(cap: DraftCaptain) {
  editDlg.captain = cap
  editDlg.error = ''
  editDlg.fieldErrors = {}
  editForm.teamName = cap.teamName || ''
  editForm.teamTag = cap.teamTag || ''
  editForm.teamDescription = cap.teamDescription || ''
  editDlg.open = true
}

async function saveTeam() {
  if (!editDlg.captain) return
  editDlg.error = ''
  editDlg.fieldErrors = {}
  if (!editForm.teamName.trim()) {
    editDlg.fieldErrors = { teamName: tr('draft.teamName') }
    return
  }
  editDlg.saving = true
  try {
    const res = await draftApi.updateCaptain(tid.value, editDlg.captain.id, {
      teamName: editForm.teamName.trim(),
      teamTag: editForm.teamTag.trim() || null,
      teamDescription: editForm.teamDescription.trim() || '',
    })
    req.commit(res)
    editDlg.open = false
    ElMessage.success(tr('draft.teamSaved'))
  } catch (error) {
    const err = toApiError(error)
    editDlg.fieldErrors = err.fieldErrors || {}
    editDlg.error = errorMessage(err, tr('common.operationFailed'))
  } finally {
    editDlg.saving = false
  }
}

/* --------------------------------------------------------------- reorder */
const COACH_SORTS: readonly DraftOrderSort[] = ['RANK_ASC', 'RANK_DESC', 'REGISTERED_ASC', 'RANDOM']
const sortOption = ref<DraftOrderSort | ''>('RANK_ASC')
const reordering = ref(false)
const availableSorts = computed(() => {
  if (isCoachDraft.value) return COACH_SORTS
  return isAfterQualifiers.value
    ? DRAFT_ORDER_SORTS
    : DRAFT_ORDER_SORTS.filter((k) => !k.startsWith('QUALIFIER_SEED'))
})

watch([isAfterQualifiers, isCoachDraft], ([after, coach]) => {
  if (coach) {
    if (!sortOption.value || !COACH_SORTS.includes(sortOption.value)) sortOption.value = 'RANK_ASC'
  } else if (after) {
    sortOption.value = 'QUALIFIER_SEED_DESC'
  } else {
    sortOption.value = 'RANK_DESC'
  }
}, { immediate: true })

async function moveCaptain(index: number, delta: number) {
  const target = index + delta
  if (target < 0 || target >= captains.value.length) return
  const ids = captains.value.map((x) => x.id)
  const tmp = ids[index]
  ids[index] = ids[target]
  ids[target] = tmp
  reordering.value = true
  try {
    req.commit(await draftApi.reorder(tid.value, { captainIds: ids }))
    ElMessage.success(tr('draft.console.orderUpdated'))
  } catch (error) {
    toastError(error, tr('common.operationFailed'))
  } finally {
    reordering.value = false
  }
}

async function applyAutoSort() {
  const sortBy = sortOption.value
  if (!sortBy) return
  reordering.value = true
  try {
    req.commit(await draftApi.reorder(tid.value, { sortBy }))
    ElMessage.success(tr('draft.console.orderUpdated'))
  } catch (error) {
    toastError(error, tr('common.operationFailed'))
  } finally {
    reordering.value = false
  }
}

/* ------------------------------------------------------------ lifecycle */
const busy = ref('')

async function startDraft() {
  const ok = await confirmAction(tr('draft.console.startConfirm'), tr('draft.console.startTitle'), {
    confirmText: tr('draft.console.startBtn'),
    type: 'info',
  })
  if (!ok || dirtySize.value || savingSize.value || busy.value || !allReady.value) return
  busy.value = 'start'
  try {
    req.commit(await draftApi.start(tid.value))
    ElMessage.success(tr('draft.console.startedToast'))
  } catch (error) {
    toastError(error, tr('common.operationFailed'))
  } finally {
    busy.value = ''
  }
}

async function undoPick() {
  if (!latestPick.value || busy.value) return
  const latestPickId = latestPick.value.id
  const ok = await confirmAction(
    tr('draft.console.undoConfirm', { pick: latestPick.value.pickNumber, name: latestPick.value.pickedUsername }),
    tr('draft.console.undoTitle'),
    { confirmText: tr('draft.console.undoBtn'), type: 'warning' },
  )
  if (!ok || busy.value) return
  if (latestPick.value?.id !== latestPickId) {
    ElMessage.warning(tr('audit.changed'))
    return
  }
  busy.value = 'undo'
  try {
    req.commit(await draftApi.undo(tid.value, latestPickId))
    ElMessage.success(tr('draft.console.undoneToast'))
  } catch (error) {
    load()
    toastError(error, tr('common.operationFailed'))
  } finally {
    busy.value = ''
  }
}

async function completeEarly() {
  const ok = await confirmAction(tr('draft.console.completeConfirm'), tr('draft.console.completeTitle'), {
    confirmText: tr('draft.console.completeBtn'),
    type: 'warning',
  })
  if (!ok) return
  busy.value = 'complete'
  try {
    req.commit(await draftApi.complete(tid.value))
    ElMessage.success(tr('draft.console.completedToast'))
  } catch (error) {
    toastError(error, tr('common.operationFailed'))
  } finally {
    busy.value = ''
  }
}

async function resetDraft() {
  const ok = await confirmAction(tr('draft.console.resetConfirm'), tr('draft.console.resetTitle'), {
    confirmText: tr('draft.console.resetBtn'),
    type: 'warning',
  })
  if (!ok) return
  busy.value = 'reset'
  try {
    req.commit(await draftApi.reset(tid.value))
    ElMessage.success(tr('draft.console.resetToast'))
  } catch (error) {
    toastError(error, tr('common.operationFailed'))
  } finally {
    busy.value = ''
  }
}

async function finalizeDraft() {
  if (t.value?.seedingStale || busy.value) return
  const msg = isAfterQualifiers.value
    ? tr('draft.console.finalizeConfirmAfter')
    : tr('draft.console.finalizeConfirmBefore')
  const ok = await confirmAction(msg, tr('draft.console.finalizeTitle'), {
    confirmText: tr('draft.console.finalizeBtn'),
    type: 'warning',
  })
  if (!ok) return
  busy.value = 'finalize'
  try {
    req.commit(await draftApi.finalize(tid.value))
    ElMessage.success(tr('draft.console.finalizedToast'))
    c.reload()
  } catch (error) {
    toastError(error, tr('common.operationFailed'))
  } finally {
    busy.value = ''
  }
}

/* ----------------------------------------------------------- override pick */
const poolSearch = ref('')
const filteredPool = computed(() => {
  const q = poolSearch.value.trim().toLowerCase()
  if (!q) return available.value
  return available.value.filter((p) =>
    String(p.username || '').toLowerCase().includes(q) || String(p.osuUserId || '').includes(q),
  )
})

async function overridePick(player: DraftPlayer) {
  if (!isLive.value || !currentTurn.value || busy.value) return
  const isOverride = board.value?.myCaptainId !== currentTurn.value.captainId
  const msg = isOverride
    ? tr('draft.pickConfirmOverride', {
        team: currentTurn.value.teamName,
        captain: currentTurn.value.captainUsername,
        name: player.username,
      })
    : tr('draft.pickConfirm', { team: currentTurn.value.teamName, name: player.username })
  const sessionId = board.value?.sessionId
  if (!sessionId) return
  const { pickNumber, captainId } = currentTurn.value
  const ok = await confirmAction(
    msg,
    tr('draft.pickConfirmTitle'),
    { confirmText: tr('draft.pickBtn'), type: 'info' },
  )
  if (!ok || busy.value) return
  if (board.value?.sessionId !== sessionId || currentTurn.value?.pickNumber !== pickNumber || currentTurn.value.captainId !== captainId) {
    ElMessage.warning(tr('audit.changed'))
    return
  }
  req.invalidate()
  busy.value = `pick-${player.registrationId}`
  try {
    req.commit(await draftApi.pick(tid.value, player.registrationId, { sessionId, pickNumber, captainId }))
    ElMessage.success(tr('draft.pickedToast', { name: player.username }))
  } catch (error) {
    toastError(error, tr('common.operationFailed'))
    load()
  } finally {
    busy.value = ''
  }
}
</script>

<template>
  <div class="dv">
    <SectionHeading
      :index="c.sectionIndex('console-draft', '03')"
      :eyebrow="tr('draft.console.eyebrow')"
      :title="tr('draft.console.title')"
      :description="isCoachDraft ? tr('draft.console.descCoach') : tr('draft.console.desc')"
    >
      <template #actions>
        <TmButton size="sm" variant="secondary" :to="{ name: 'tournament-draft', params: { id: tid } }" icon-right="external">
          {{ tr('draft.console.viewPublicBoard') }}
        </TmButton>
        <TmButton size="sm" icon-left="refresh" :loading="req.loading.value" @click="load">
          {{ tr('common.refresh') }}
        </TmButton>
      </template>
    </SectionHeading>

    <ConsoleNotice v-if="!isDraftFormat" tone="info" :title="tr('draft.notDraftTitle')">
      {{ tr('draft.notDraftDesc') }}
    </ConsoleNotice>

    <template v-else>
      <ConsoleNotice v-if="!canManage" tone="lock" :title="tr('draft.console.noPermTitle')">
        {{ tr('draft.console.noPermDesc') }}
      </ConsoleNotice>

      <LoadingSkeleton v-if="req.loading.value && !board" variant="block" :height="220" />
      <ErrorState v-else-if="req.error.value && !board" :title="tr('draft.loadError')" :error="req.error.value" @retry="load" />

      <template v-else-if="board">
        <ConsoleNotice v-if="t?.seedingStale" tone="warn" :title="tr('audit.stale')" />
        <ConsoleNotice v-if="board.stageReason && !isFinalized" tone="warn" :title="tr('errors.codes.' + board.stageReason)">
          <template #actions>
            <TmButton size="sm" :to="{ name: 'console-registrations', params: { id: tid } }" icon-right="arrowRight">{{ tr('draft.console.goToRegs') }}</TmButton>
          </template>
        </ConsoleNotice>

        <!-- Summary Strip -->
        <div class="dv__summary">
          <div class="dv__fig">
            <span class="tm-eyebrow">STATUS</span>
            <StatusStamp type="draft" :status="board.status" size="sm" />
          </div>
          <div class="dv__fig">
            <span class="tm-eyebrow">MODE</span>
            <StatusStamp kind="accent" :label="draftModeLabel(board.draftMode, tr)" size="sm" />
          </div>
          <div class="dv__fig">
            <span class="tm-eyebrow">TIMING</span>
            <strong>{{ draftTimingLabel(board.draftTiming, tr) }}</strong>
          </div>
          <div class="dv__fig">
            <span class="tm-eyebrow">{{ tr('draft.progress') }}</span>
            <strong class="tm-num">{{ board.picksMade }} / {{ board.totalPicks }}</strong>
          </div>
          <div class="dv__fig">
            <span class="tm-eyebrow">{{ isCoachDraft ? tr('draft.console.coachCount') : tr('draft.captainsCount') }}</span>
            <strong class="tm-num">{{ captains.length }}</strong>
          </div>
          <div class="dv__fig">
            <span class="tm-eyebrow">{{ tr('draft.poolRemaining') }}</span>
            <strong class="tm-num">{{ board.availablePoolCount }}</strong>
          </div>
        </div>

        <!-- Finalized Banner -->
        <ConsoleNotice
          v-if="isFinalized"
          tone="success"
          :title="tr('draft.console.finalizedBannerTitle')"
        >
          {{ isAfterQualifiers ? tr('draft.console.finalizedBannerDescAfter') : tr('draft.console.finalizedBannerDescBefore') }}
          <template #actions>
            <TmButton v-if="!isAfterQualifiers" size="sm" variant="primary" :to="{ name: 'console-qualifiers', params: { id: tid } }" icon-right="arrowRight">
              {{ tr('draft.console.goToQualifiers') }}
            </TmButton>
            <TmButton size="sm" :variant="isAfterQualifiers ? 'primary' : 'secondary'" :to="{ name: 'console-bracket', params: { id: tid } }" icon-right="arrowRight">
              {{ tr('draft.console.goToBracket') }}
            </TmButton>
          </template>
        </ConsoleNotice>

        <!-- SETUP Controls -->
        <section v-if="isSetup" class="panel panel--pad dv__setup">
          <div class="dv__setup-row">
            <div class="dv__size">
              <label class="tm-eyebrow">{{ tr('draft.console.rosterSizeLabel') }}</label>
              <div class="cluster">
                <el-input-number v-model="rosterSize" :min="board.teamMinSize" :max="board.teamMaxSize" :step="1" step-strictly :value-on-clear="board.teamMinSize" :disabled="!canWrite" />
                <TmButton size="sm" variant="secondary" :disabled="!canWrite" :loading="savingSize" @click="saveRosterSize">
                  {{ tr('draft.console.saveRosterSize') }}
                </TmButton>
              </div>
              <span class="tm-xs tm-muted">{{ tr('draft.console.rosterSizeHint', { min: board.teamMinSize, max: board.teamMaxSize }) }}</span>
            </div>

            <div class="dv__sort-box">
              <label class="tm-eyebrow">{{ tr('draft.console.autoSortLabel') }}</label>
              <div class="cluster">
                <el-select v-model="sortOption" class="dv__sort-select" :disabled="!canWrite || captains.length < 2">
                  <el-option v-for="k in availableSorts" :key="k" :value="k" :label="draftOrderSortLabel(k, tr)" />
                </el-select>
                <TmButton size="sm" variant="secondary" :disabled="!canWrite || captains.length < 2" :loading="reordering" @click="applyAutoSort">
                  {{ tr('draft.console.applySort') }}
                </TmButton>
              </div>
            </div>
          </div>

          <ul class="dv__checks">
            <li v-for="ch in checks" :key="ch.label" :class="{ 'is-ok': ch.ok }">
              <TmIcon :name="ch.ok ? 'check' : 'alert'" :size="15" />
              <span>{{ ch.label }}</span>
            </li>
          </ul>

          <div class="cluster">
            <span v-if="dirtySize" role="status">{{ tr('audit.saveFirst') }}</span>
            <TmButton v-if="canWrite" variant="primary" icon-left="plus" @click="openAppoint">
              {{ isCoachDraft ? tr('draft.console.appointCoach') : tr('draft.console.appointCaptain') }}
            </TmButton>
            <TmButton
              v-if="canManage"
              variant="signal"
              icon-right="arrowRight"
              :disabled="dirtySize || savingSize || !allReady || !stageReady || !!busy"
              :loading="busy === 'start'"
              @click="startDraft"
            >
              {{ tr('draft.console.startBtn') }}
            </TmButton>
          </div>
        </section>

        <!-- LIVE / COMPLETED Action Bar -->
        <section v-if="(isLive || isCompleted) && canManage" class="panel panel--pad dv__livebar">
          <div class="dv__livebar-info">
            <p class="tm-eyebrow">{{ tr('draft.console.liveActionBar') }}</p>
            <template v-if="isLive && currentTurn">
              <p class="dv__livebar-title">
                <span class="tm-num">P{{ currentTurn.pickNumber }} / {{ board.totalPicks }}</span>
                · {{ currentTurn.teamName }} ({{ currentTurn.captainUsername }})
                <span class="tm-xs tm-muted tm-num"> · {{ currentTurn.reversedRound ? tr('draft.dirReverse') : tr('draft.dirForward') }}</span>
              </p>
            </template>
            <p v-else class="dv__livebar-title">{{ tr('draft.completedTitle') }}</p>
          </div>
          <div class="cluster">
            <TmButton
              v-if="picks.length"
              variant="secondary"
              size="sm"
              :disabled="!stageReady || !!busy"
              :loading="busy === 'undo'"
              @click="undoPick"
            >
              {{ tr('draft.console.undoBtn') }}
            </TmButton>
            <TmButton
              v-if="isLive"
              variant="secondary"
              size="sm"
              :disabled="!stageReady || !!busy"
              :loading="busy === 'complete'"
              @click="completeEarly"
            >
              {{ tr('draft.console.completeBtn') }}
            </TmButton>
            <TmButton
              variant="danger"
              size="sm"
              :disabled="!stageReady || !!busy"
              :loading="busy === 'reset'"
              @click="resetDraft"
            >
              {{ tr('draft.console.resetBtn') }}
            </TmButton>
            <TmButton
              v-if="isCompleted"
              variant="signal"
              size="sm"
              icon-left="check"
              :disabled="!stageReady || !!busy || t?.seedingStale"
              :loading="busy === 'finalize'"
              @click="finalizeDraft"
            >
              {{ tr('draft.console.finalizeBtn') }}
            </TmButton>
          </div>
        </section>

        <!-- Captains / Teams Table -->
        <section>
          <SectionHeading index="A" :eyebrow="tr('draft.sectionTeamsEyebrow')" :title="tr('draft.sectionTeams')" :level="3" />
          <EmptyState v-if="!captains.length" icon="users" :title="tr('draft.teamsEmpty')" compact>
            <TmButton v-if="isSetup && canWrite" variant="primary" size="sm" icon-left="plus" @click="openAppoint">
              {{ isCoachDraft ? tr('draft.console.appointCoach') : tr('draft.console.appointCaptain') }}
            </TmButton>
          </EmptyState>
          <div v-else class="panel data-table-wrap">
            <table class="tm-table">
              <thead>
                <tr>
                  <th>#</th>
                  <th>{{ tr('draft.colTeam') }}</th>
                  <th>{{ isCoachDraft ? tr('draft.coachBadge') : tr('draft.captainBadge') }}</th>
                  <th v-if="isCoachDraft">{{ tr('draft.console.playingCaptainCol') }}</th>
                  <th class="align-right">{{ tr('draft.colRank') }}</th>
                  <th v-if="isAfterQualifiers && !isCoachDraft" class="align-right">{{ tr('draft.colSeed') }}</th>
                  <th class="align-right">{{ tr('draft.rosterTarget') }}</th>
                  <th class="align-right">{{ tr('common.actions') }}</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="(cap, idx) in captains" :key="cap.id" :class="{ 'is-highlighted': isLive && currentTurn?.captainId === cap.id }">
                  <td class="tm-num"><strong>#{{ cap.draftOrder }}</strong></td>
                  <td>
                    <span v-if="cap.teamTag" class="dv__tag tm-num">{{ cap.teamTag }}</span>
                    <strong>{{ cap.teamName }}</strong>
                    <StatusStamp v-if="cap.teamSeed != null" kind="signal" :label="tr('draft.seedPrefix', { seed: formatSeed(cap.teamSeed)?.replace(/^S/, '') ?? '' })" size="sm" style="margin-left: 6px" />
                  </td>
                  <td>
                    <span>{{ cap.username }}</span>
                    <StatusStamp v-if="!isCoachDraft && cap.captainVolunteer" kind="accent" :label="tr('tournament.registration.captainVolunteerBadge')" size="sm" style="margin-left: 6px" />
                  </td>
                  <td v-if="isCoachDraft">
                    <span v-if="cap.playingCaptainUsername">{{ cap.playingCaptainUsername }}</span>
                    <span v-else class="tm-xs tm-muted">{{ tr('draft.noPlayingCaptainYet') }}</span>
                  </td>
                  <td class="align-right tm-num">{{ cap.rank != null ? `#${formatNumber(cap.rank)}` : '—' }}</td>
                  <td v-if="isAfterQualifiers && !isCoachDraft" class="align-right tm-num">{{ cap.qualifierSeed != null ? formatSeed(cap.qualifierSeed) : '—' }}</td>
                  <td class="align-right tm-num">
                    {{ tr('draft.console.teamSizeProgress', { current: cap.members?.length ?? 0, target: board.rosterSize }) }}
                  </td>
                  <td class="align-right">
                    <div class="dv__row-actions">
                      <template v-if="isSetup && canWrite">
                        <TmButton size="sm" variant="ghost" :disabled="idx === 0 || reordering" :aria-label="tr('draft.console.moveUpAria')" @click="moveCaptain(idx, -1)">↑</TmButton>
                        <TmButton size="sm" variant="ghost" :disabled="idx === captains.length - 1 || reordering" :aria-label="tr('draft.console.moveDownAria')" @click="moveCaptain(idx, 1)">↓</TmButton>
                      </template>
                      <TmButton v-if="!isFinalized && canManage" size="sm" variant="ghost" icon-left="pencil" @click="openEditTeam(cap)">{{ tr('common.edit') }}</TmButton>
                      <TmButton v-if="isSetup && canWrite" size="sm" variant="danger" @click="removeCaptain(cap)">{{ tr('draft.console.removeCaptain') }}</TmButton>
                    </div>
                  </td>
                </tr>
              </tbody>
            </table>
          </div>
        </section>

        <!-- Staff Override Pool while LIVE -->
        <section v-if="isLive && canWrite">
          <SectionHeading index="B" :eyebrow="tr('draft.sectionPoolEyebrow')" :title="tr('draft.sectionPool')" :level="3">
            <template #actions>
              <el-input v-model="poolSearch" clearable :placeholder="tr('draft.searchPlaceholder')" class="dv__search">
                <template #prefix><TmIcon name="search" :size="15" /></template>
              </el-input>
            </template>
          </SectionHeading>
          <EmptyState v-if="!filteredPool.length" icon="users" :title="tr('draft.poolEmpty')" compact />
          <div v-else class="panel data-table-wrap">
            <table class="tm-table">
              <thead>
                <tr>
                  <th v-if="isAfterQualifiers" class="align-right">{{ tr('draft.colSeed') }}</th>
                  <th>{{ tr('draft.colPlayer') }}</th>
                  <th class="align-right">{{ tr('draft.colRank') }}</th>
                  <th class="align-right">{{ tr('draft.colBws') }}</th>
                  <th>{{ tr('draft.colNote') }}</th>
                  <th class="align-right">{{ tr('draft.colAction') }}</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="p in filteredPool" :key="p.registrationId">
                  <td v-if="isAfterQualifiers" class="align-right tm-num">{{ p.qualifierSeed != null ? formatSeed(p.qualifierSeed) : '—' }}</td>
                  <td>
                    <strong>{{ p.username }}</strong>
                    <span class="tm-xs tm-muted tm-num"> #{{ p.osuUserId }}</span>
                  </td>
                  <td class="align-right tm-num">#{{ formatNumber(p.rank) }}</td>
                  <td class="align-right tm-num">{{ formatDecimal(p.bwsScore) }}</td>
                  <td class="tm-xs tm-secondary">{{ p.playerNote || '—' }}</td>
                  <td class="align-right">
                    <TmButton
                      size="sm"
                      variant="primary"
                      :loading="busy === `pick-${p.registrationId}`"
                      :disabled="!!busy"
                      @click="overridePick(p)"
                    >
                      {{ tr('draft.pickBtn') }}
                    </TmButton>
                  </td>
                </tr>
              </tbody>
            </table>
          </div>
        </section>

        <!-- Pick History Log -->
        <section>
          <SectionHeading index="C" :eyebrow="tr('draft.sectionLogEyebrow')" :title="tr('draft.sectionLog')" :level="3" />
          <EmptyState v-if="!picks.length" icon="clock" :title="tr('draft.logEmpty')" compact />
          <div v-else class="panel data-table-wrap">
            <table class="tm-table">
              <thead>
                <tr>
                  <th>{{ tr('draft.colPickNo') }}</th>
                  <th>{{ tr('draft.colTeam') }}</th>
                  <th>{{ tr('draft.colPicked') }}</th>
                  <th>{{ tr('draft.colSource') }}</th>
                  <th class="align-right">{{ tr('draft.colTime') }}</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="pk in picks" :key="pk.id">
                  <td class="tm-num"><strong>P{{ pk.pickNumber }}</strong> · R{{ pk.roundNumber }}.{{ pk.pickInRound }}</td>
                  <td>{{ pk.teamName }}</td>
                  <td>{{ pk.pickedUsername }}</td>
                  <td>
                    <StatusStamp :kind="pk.staffOverride ? 'warning' : 'accent'" :label="pk.staffOverride ? tr('draft.overrideBadge') : (isCoachDraft ? tr('draft.coachPick') : tr('draft.selfPick'))" size="sm" />
                  </td>
                  <td class="align-right tm-num tm-xs">{{ formatDateTime(pk.createdAt) }} UTC+8</td>
                </tr>
              </tbody>
            </table>
          </div>
        </section>
      </template>
    </template>

    <!-- Appoint Captain / Coach Dialog -->
    <el-dialog
      v-model="appointDlg.open"
      :title="isCoachDraft ? tr('draft.console.appointCoachTitle') : tr('draft.console.appointTitle')"
      :width="isMobile ? '94%' : '500px'"
      append-to-body
    >
      <div class="dv__dlg">
        <FilterChips v-if="!isCoachDraft" v-model="appointFilter" :options="appointFilterOptions" :label="tr('draft.console.appointPlayerLabel')" />
        <el-form label-position="top" @submit.prevent="submitAppoint">
          <el-form-item
            v-if="isCoachDraft"
            :label="tr('draft.console.appointCoachLabel')"
            required
            :error="appointDlg.fieldErrors.coachRegistrationId"
          >
            <el-select v-model="appointForm.coachRegistrationId" filterable :placeholder="tr('draft.console.appointCoachPlaceholder')" style="width: 100%" :teleported="true">
              <el-option
                v-for="coach in availableCoaches"
                :key="coach.coachRegistrationId"
                :value="coach.coachRegistrationId"
                :label="`${coach.username}${coach.rank != null ? ` (#${formatNumber(coach.rank)})` : ''}`"
              />
            </el-select>
            <div v-if="!availableCoaches.length" class="dv__empty-coach">
              <p class="tm-xs tm-muted">{{ tr('draft.console.appointNoCoach') }}</p>
              <TmButton size="sm" variant="link" :to="{ name: 'console-coaches', params: { id: tid } }" @click="appointDlg.open = false">
                {{ tr('draft.console.goToCoaches') }}
              </TmButton>
            </div>
          </el-form-item>
          <el-form-item v-else :label="tr('draft.console.appointPlayerLabel')" required :error="appointDlg.fieldErrors.registrationId">
            <el-select v-model="appointForm.registrationId" filterable :placeholder="tr('draft.console.appointPlayerPlaceholder')" style="width: 100%" :teleported="true">
              <el-option
                v-for="p in appointCandidates"
                :key="p.registrationId"
                :value="p.registrationId"
                :label="`${p.username} (#${formatNumber(p.rank)}${p.qualifierSeed != null ? ` · Q#${p.qualifierSeed}` : ''}${p.captainVolunteer ? ` · ★` : ''})`"
              />
            </el-select>
            <p v-if="!available.length" class="tm-xs tm-muted" style="margin-top: 4px">{{ tr('draft.console.appointNoAvailable') }}</p>
          </el-form-item>
          <el-form-item :label="tr('draft.teamName')" :error="appointDlg.fieldErrors.teamName">
            <el-input v-model="appointForm.teamName" maxlength="80" :placeholder="tr('draft.console.appointTeamPlaceholder')" />
          </el-form-item>
          <el-form-item :label="tr('draft.teamTag')" :error="appointDlg.fieldErrors.teamTag">
            <el-input v-model="appointForm.teamTag" maxlength="12" />
          </el-form-item>
          <el-form-item :label="tr('draft.teamDesc')" :error="appointDlg.fieldErrors.teamDescription">
            <el-input v-model="appointForm.teamDescription" type="textarea" :rows="2" maxlength="500" />
          </el-form-item>
          <el-alert v-if="appointDlg.error" type="error" :title="appointDlg.error" :closable="false" show-icon />
        </el-form>
      </div>
      <template #footer>
        <div class="cluster" style="justify-content: flex-end">
          <TmButton variant="ghost" @click="appointDlg.open = false">{{ tr('common.cancel') }}</TmButton>
          <TmButton variant="primary" :loading="appointDlg.saving" @click="submitAppoint">
            {{ isCoachDraft ? tr('draft.console.appointCoach') : tr('draft.console.appointCaptain') }}
          </TmButton>
        </div>
      </template>
    </el-dialog>

    <!-- Edit Team Dialog -->
    <el-dialog v-model="editDlg.open" :title="tr('draft.editTeamTitle')" :width="isMobile ? '94%' : '460px'" append-to-body>
      <el-form label-position="top" @submit.prevent="saveTeam">
        <el-form-item :label="tr('draft.teamName')" required :error="editDlg.fieldErrors.teamName">
          <el-input v-model="editForm.teamName" maxlength="80" show-word-limit />
        </el-form-item>
        <el-form-item :label="tr('draft.teamTag')" :error="editDlg.fieldErrors.teamTag">
          <el-input v-model="editForm.teamTag" maxlength="12" show-word-limit />
        </el-form-item>
        <el-form-item :label="tr('draft.teamDesc')" :error="editDlg.fieldErrors.teamDescription">
          <el-input v-model="editForm.teamDescription" type="textarea" :rows="3" maxlength="500" show-word-limit />
        </el-form-item>
        <el-alert v-if="editDlg.error" type="error" :title="editDlg.error" :closable="false" show-icon />
      </el-form>
      <template #footer>
        <div class="cluster" style="justify-content: flex-end">
          <TmButton variant="ghost" @click="editDlg.open = false">{{ tr('common.cancel') }}</TmButton>
          <TmButton variant="primary" :loading="editDlg.saving" @click="saveTeam">{{ tr('common.save') }}</TmButton>
        </div>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.dv {
  display: flex;
  flex-direction: column;
  gap: 20px;
}

.dv__summary {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
}

.dv__fig {
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding: 10px 14px;
  min-width: 112px;
  border-radius: var(--radius-control);
  background: var(--surface);
  border: 1px solid var(--border);
}

.dv__setup {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.dv__setup-row {
  display: flex;
  flex-wrap: wrap;
  gap: 18px 32px;
  align-items: flex-start;
}

.dv__size,
.dv__sort-box {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.dv__checks {
  display: flex;
  flex-wrap: wrap;
  gap: 8px 18px;
  padding: 10px 12px;
  border-radius: var(--radius-control);
  background: var(--surface-2);
  border: 1px solid var(--border);
  font-size: 0.8125rem;
}

.dv__checks li {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  color: var(--warning-text);
}

.dv__checks li.is-ok {
  color: var(--success-text);
}

.dv__livebar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 14px;
  border-left: 4px solid var(--signal-strong);
}

.dv__livebar-title {
  font-size: 1rem;
  font-weight: 700;
  margin-top: 2px;
}

.dv__tag {
  margin-right: 6px;
  padding: 1px 6px;
  border-radius: var(--radius-stamp);
  background: var(--surface-inverse);
  color: var(--text-inverse);
  font-size: 0.75rem;
  font-weight: 700;
}

.dv__row-actions {
  display: inline-flex;
  flex-wrap: wrap;
  justify-content: flex-end;
  gap: 4px;
}

.dv__dlg {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.dv__empty-coach {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
  margin-top: 4px;
}

.dv__sort-select {
  width: 220px;
  max-width: 100%;
}

.dv__search {
  width: 240px;
  max-width: 100%;
}

@media (max-width: 767px) {
  .dv__sort-select,
  .dv__search {
    width: 100%;
  }
}
</style>
