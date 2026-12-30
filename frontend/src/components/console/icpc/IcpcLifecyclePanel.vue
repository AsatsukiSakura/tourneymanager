<script setup lang="ts">
import type {
  IcpcBatchImportSummary,
  IcpcBoardView,
  IcpcConfigView,
} from '@/api/types'
import { computed, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { ElMessage } from 'element-plus'
import { icpc as icpcApi } from '@/api'
import { useIsMobile } from '@/composables/useMediaQuery'
import { confirmAction, confirmTyped, toastError } from '@/components/console/consoleContext'
import { formatDateTime } from '@/utils/format'
import SectionHeading from '@/components/SectionHeading.vue'
import StatusStamp from '@/components/StatusStamp.vue'
import TmButton from '@/components/TmButton.vue'
import TmIcon from '@/components/TmIcon.vue'
import IcpcTimeline from '@/components/icpc/IcpcTimeline.vue'

const props = defineProps<{
  tournamentId: string
  board: IcpcBoardView
  includeFrozen: boolean
  totalAttemptsCount: number
  lastSyncSummary: IcpcBatchImportSummary | null
  canManage: boolean
  canMatch: boolean
}>()

const emit = defineEmits<{
  'update:includeFrozen': [value: boolean]
  boardUpdated: [board: IcpcBoardView]
  syncSummary: [summary: IcpcBatchImportSummary]
  openSyncSummary: []
  refresh: []
}>()

const { t: tr } = useI18n()
const isMobile = useIsMobile()

const busy = ref('')
const startDialogOpen = ref(false)
const finishDialogOpen = ref(false)
const finishUnfreeze = ref(false)

const config = computed<IcpcConfigView>(() => props.board.config)
const status = computed(() => config.value.status)
const problemsCount = computed(() => props.board.problems.length)
const roomsCount = computed(() => props.board.rooms.length)
const boundRoomsCount = computed(() => props.board.rooms.filter((r) => r.mpMatchId != null).length)

const canStart = computed(
  () => props.canManage && status.value === 'SETUP' && problemsCount.value >= 1 && roomsCount.value >= 1,
)
const startDisabledReason = computed(() => {
  if (problemsCount.value < 1) return tr('console.icpc.needProblems')
  if (roomsCount.value < 1) return tr('console.icpc.needTeams')
  return ''
})

const showUnfreeze = computed(
  () =>
    props.canManage &&
    status.value !== 'SETUP' &&
    config.value.freezeStartAt != null &&
    !config.value.scoreboardUnfrozen,
)

const windowSummary = computed(() => {
  if (config.value.contestStartAt && config.value.contestEndAt) {
    return `${formatDateTime(config.value.contestStartAt)} → ${formatDateTime(config.value.contestEndAt)} UTC+8`
  }
  return tr('console.icpc.pfWindowAuto', { duration: config.value.durationMinutes })
})

const lastSyncCounts = computed(() => {
  const s = props.lastSyncSummary
  if (!s) return null
  let valid = 0
  let viol = 0
  for (const r of s.results) {
    valid += r.importedValid
    viol += r.importedViolations
  }
  return {
    succeeded: s.roomsSucceeded,
    failed: s.roomsFailed,
    valid,
    viol,
  }
})

async function confirmStart() {
  if (busy.value || !canStart.value) return
  busy.value = 'start'
  try {
    const updated = await icpcApi.start(props.tournamentId)
    startDialogOpen.value = false
    ElMessage.success(tr('console.icpc.startSuccess'))
    emit('boardUpdated', updated)
  } catch (e) {
    toastError(e)
  } finally {
    busy.value = ''
  }
}

async function syncAllRooms() {
  if (busy.value || !props.canMatch || status.value !== 'LIVE' || boundRoomsCount.value < 1) return
  busy.value = 'syncAll'
  try {
    const summary = await icpcApi.importAll(props.tournamentId)
    emit('syncSummary', summary)
    emit('openSyncSummary')
    emit('refresh')
  } catch (e) {
    toastError(e)
  } finally {
    busy.value = ''
  }
}

async function unfreezeBoard() {
  if (busy.value || !showUnfreeze.value) return
  const ok = await confirmAction(
    tr('console.icpc.unfreezeConfirm'),
    tr('console.icpc.unfreeze'),
    { type: 'warning' },
  )
  if (!ok) return
  busy.value = 'unfreeze'
  try {
    const updated = await icpcApi.unfreeze(props.tournamentId)
    ElMessage.success(tr('console.icpc.unfreezeSuccess'))
    emit('boardUpdated', updated)
  } catch (e) {
    toastError(e)
  } finally {
    busy.value = ''
  }
}

function openFinishDialog() {
  finishUnfreeze.value = false
  finishDialogOpen.value = true
}

async function confirmFinish() {
  if (busy.value || !props.canManage || status.value !== 'LIVE') return
  busy.value = 'finish'
  try {
    const updated = await icpcApi.finish(props.tournamentId, { unfreeze: finishUnfreeze.value })
    finishDialogOpen.value = false
    ElMessage.success(tr('console.icpc.finishSuccess'))
    emit('boardUpdated', updated)
  } catch (e) {
    toastError(e)
  } finally {
    busy.value = ''
  }
}

async function resetContest() {
  if (busy.value || !props.canManage || status.value === 'SETUP') return
  const ok = await confirmTyped(
    tr('console.icpc.resetConfirm', { n: props.totalAttemptsCount }),
    'RESET',
    tr('console.icpc.reset'),
  )
  if (!ok) return
  busy.value = 'reset'
  try {
    const updated = await icpcApi.reset(props.tournamentId)
    ElMessage.success(tr('console.icpc.resetSuccess'))
    emit('boardUpdated', updated)
  } catch (e) {
    toastError(e)
  } finally {
    busy.value = ''
  }
}
</script>

<template>
  <section class="lc">
    <SectionHeading
      index="01"
      :eyebrow="tr('console.icpc.s01Eyebrow')"
      :title="tr('console.icpc.s01Title')"
      :description="tr('console.icpc.s01Desc')"
      :level="3"
    />

    <div class="panel panel--pad lc__body">
      <IcpcTimeline
        :config="config"
        :server-time="board.serverTime"
        :showing-frozen-truth="board.showingFrozenTruth"
        compact
      />

      <!-- Truth toggle row -->
      <div class="lc__truth-row">
        <div class="cluster">
          <el-switch
            :model-value="includeFrozen"
            :active-text="tr('console.icpc.truthOn')"
            :inactive-text="tr('console.icpc.truthOff')"
            @update:model-value="emit('update:includeFrozen', Boolean($event))"
          />
          <StatusStamp
            :kind="includeFrozen ? 'signal' : 'neutral'"
            :label="includeFrozen ? tr('console.icpc.truthStamp') : tr('console.icpc.previewStamp')"
            size="sm"
          />
        </div>
      </div>

      <!-- Truth warning banner when frozen & showing truth -->
      <div v-if="includeFrozen && config.scoreboardFrozen" class="lc__truth-banner" role="note">
        <TmIcon name="shield" :size="16" class="lc__truth-icon" />
        <span>{{ tr('console.icpc.truthBanner') }}</span>
      </div>

      <!-- Action bar -->
      <div class="lc__actions">
        <TmButton
          v-if="canManage && status === 'SETUP'"
          variant="signal"
          size="sm"
          icon-left="flag"
          :loading="busy === 'start'"
          :disabled="!canStart || Boolean(busy)"
          :title="startDisabledReason || undefined"
          @click="startDialogOpen = true"
        >
          {{ tr('console.icpc.start') }}
        </TmButton>

        <TmButton
          v-if="canMatch && status === 'LIVE'"
          variant="secondary"
          size="sm"
          icon-left="refresh"
          :loading="busy === 'syncAll'"
          :disabled="boundRoomsCount < 1 || Boolean(busy)"
          :title="boundRoomsCount < 1 ? tr('console.icpc.needBoundRoom') : undefined"
          @click="syncAllRooms"
        >
          {{ tr('console.icpc.syncAll') }}
        </TmButton>

        <TmButton
          v-if="showUnfreeze"
          variant="secondary"
          size="sm"
          icon-left="broadcast"
          :loading="busy === 'unfreeze'"
          :disabled="Boolean(busy)"
          @click="unfreezeBoard"
        >
          {{ tr('console.icpc.unfreeze') }}
        </TmButton>

        <TmButton
          v-if="canManage && status === 'LIVE'"
          variant="primary"
          size="sm"
          icon-left="trophy"
          :loading="busy === 'finish'"
          :disabled="Boolean(busy)"
          @click="openFinishDialog"
        >
          {{ tr('console.icpc.finish') }}
        </TmButton>

        <TmButton
          v-if="canManage && status !== 'SETUP'"
          variant="danger"
          size="sm"
          icon-left="alert"
          :loading="busy === 'reset'"
          :disabled="Boolean(busy)"
          @click="resetContest"
        >
          {{ tr('console.icpc.reset') }}
        </TmButton>
      </div>

      <!-- Inline Start preflight checklist (SETUP only) -->
      <ul v-if="status === 'SETUP'" class="lc__preflight">
        <li class="lc__pf-item tm-sm">
          <TmIcon
            :name="problemsCount >= 1 ? 'check' : 'alert'"
            :size="15"
            :class="problemsCount >= 1 ? 'lc__ok' : 'lc__warn'"
          />
          <span>{{ tr('console.icpc.pfProblems', { n: problemsCount }) }}</span>
        </li>
        <li class="lc__pf-item tm-sm">
          <TmIcon
            :name="roomsCount >= 1 ? 'check' : 'alert'"
            :size="15"
            :class="roomsCount >= 1 ? 'lc__ok' : 'lc__warn'"
          />
          <span>{{ tr('console.icpc.pfTeams', { n: roomsCount }) }}</span>
        </li>
        <li class="lc__pf-item tm-sm">
          <TmIcon name="clock" :size="15" class="lc__muted-icon" />
          <span class="tm-num">{{ windowSummary }}</span>
        </li>
        <li class="lc__pf-item tm-sm">
          <TmIcon name="info" :size="15" class="lc__muted-icon" />
          <span>{{ tr('console.icpc.pfPublish') }}</span>
        </li>
        <li class="lc__pf-item tm-sm">
          <TmIcon
            :name="boundRoomsCount >= roomsCount && roomsCount > 0 ? 'check' : 'alert'"
            :size="15"
            :class="boundRoomsCount >= roomsCount && roomsCount > 0 ? 'lc__ok' : 'lc__warn'"
          />
          <span class="tm-num">
            {{ tr('console.icpc.pfRooms', { bound: boundRoomsCount, total: roomsCount }) }}
          </span>
        </li>
      </ul>

      <!-- Last sync summary strip -->
      <div v-if="lastSyncCounts" class="lc__sync-strip tm-sm">
        <span class="tm-num">
          {{
            tr('console.icpc.lastSyncLine', {
              s: lastSyncCounts.succeeded,
              f: lastSyncCounts.failed,
              v: lastSyncCounts.valid,
              x: lastSyncCounts.viol,
            })
          }}
        </span>
        <TmButton variant="link" size="sm" @click="emit('openSyncSummary')">
          {{ tr('console.icpc.viewSummary') }}
        </TmButton>
      </div>
    </div>

    <!-- Start Preflight Dialog -->
    <el-dialog
      v-model="startDialogOpen"
      :title="tr('console.icpc.startDialogTitle')"
      :width="isMobile ? '92vw' : '480px'"
      append-to-body
      :close-on-click-modal="busy !== 'start'"
    >
      <div class="lc__dlg">
        <p class="tm-sm tm-muted lc__dlg-desc">{{ tr('console.icpc.startDialogDesc') }}</p>
        <ul class="lc__preflight">
          <li class="lc__pf-item tm-sm">
            <TmIcon
              :name="problemsCount >= 1 ? 'check' : 'alert'"
              :size="15"
              :class="problemsCount >= 1 ? 'lc__ok' : 'lc__warn'"
            />
            <span>{{ tr('console.icpc.pfProblems', { n: problemsCount }) }}</span>
          </li>
          <li class="lc__pf-item tm-sm">
            <TmIcon
              :name="roomsCount >= 1 ? 'check' : 'alert'"
              :size="15"
              :class="roomsCount >= 1 ? 'lc__ok' : 'lc__warn'"
            />
            <span>{{ tr('console.icpc.pfTeams', { n: roomsCount }) }}</span>
          </li>
          <li class="lc__pf-item tm-sm">
            <TmIcon name="clock" :size="15" class="lc__muted-icon" />
            <span class="tm-num">{{ windowSummary }}</span>
          </li>
          <li class="lc__pf-item tm-sm">
            <TmIcon name="info" :size="15" class="lc__muted-icon" />
            <span>{{ tr('console.icpc.pfPublish') }}</span>
          </li>
          <li class="lc__pf-item tm-sm">
            <TmIcon
              :name="boundRoomsCount >= roomsCount && roomsCount > 0 ? 'check' : 'alert'"
              :size="15"
              :class="boundRoomsCount >= roomsCount && roomsCount > 0 ? 'lc__ok' : 'lc__warn'"
            />
            <span class="tm-num">
              {{ tr('console.icpc.pfRooms', { bound: boundRoomsCount, total: roomsCount }) }}
            </span>
          </li>
        </ul>
      </div>
      <template #footer>
        <div class="lc__dlg-footer">
          <TmButton variant="secondary" size="sm" :disabled="busy === 'start'" @click="startDialogOpen = false">
            {{ tr('common.cancel') }}
          </TmButton>
          <TmButton
            variant="primary"
            size="sm"
            :loading="busy === 'start'"
            :disabled="!canStart"
            @click="confirmStart"
          >
            {{ tr('console.icpc.startConfirmBtn') }}
          </TmButton>
        </div>
      </template>
    </el-dialog>

    <!-- Finish Dialog -->
    <el-dialog
      v-model="finishDialogOpen"
      :title="tr('console.icpc.finishDialogTitle')"
      :width="isMobile ? '92vw' : '480px'"
      append-to-body
      :close-on-click-modal="busy !== 'finish'"
    >
      <div class="lc__dlg">
        <p class="tm-sm tm-muted lc__dlg-desc">{{ tr('console.icpc.finishDialogDesc') }}</p>
        <div class="lc__finish-opt">
          <el-switch
            v-model="finishUnfreeze"
            :disabled="busy === 'finish'"
            :active-text="tr('console.icpc.finishUnfreeze')"
          />
          <p class="tm-xs tm-muted lc__dlg-desc">{{ tr('console.icpc.finishUnfreezeHint') }}</p>
        </div>
      </div>
      <template #footer>
        <div class="lc__dlg-footer">
          <TmButton variant="secondary" size="sm" :disabled="busy === 'finish'" @click="finishDialogOpen = false">
            {{ tr('common.cancel') }}
          </TmButton>
          <TmButton variant="primary" size="sm" :loading="busy === 'finish'" @click="confirmFinish">
            {{ tr('console.icpc.finishConfirmBtn') }}
          </TmButton>
        </div>
      </template>
    </el-dialog>
  </section>
</template>

<style scoped>
.lc {
  display: flex;
  flex-direction: column;
}

.lc__body {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.lc__truth-row {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}

.lc__truth-banner {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 10px 14px;
  border: 1px solid var(--border-strong);
  border-radius: var(--radius-panel);
  background: var(--signal-soft);
  color: var(--text);
  box-shadow: inset 3px 0 0 var(--signal-strong);
  font-size: 0.875rem;
}

.lc__truth-icon {
  color: var(--signal-text);
  flex: none;
}

.lc__actions {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  align-items: center;
}

.lc__preflight {
  list-style: none;
  margin: 0;
  padding: 12px 14px;
  border: 1px solid var(--border);
  border-radius: var(--radius-control);
  background: var(--surface-2);
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.lc__pf-item {
  display: flex;
  align-items: center;
  gap: 8px;
  color: var(--text-secondary);
}

.lc__ok {
  color: var(--success-text);
}

.lc__warn {
  color: var(--warning-text);
}

.lc__muted-icon {
  color: var(--text-muted);
}

.lc__sync-strip {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 10px;
  padding: 8px 12px;
  border: 1px solid var(--border);
  border-radius: var(--radius-control);
  background: var(--surface-2);
  color: var(--text-secondary);
}

.lc__dlg {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.lc__dlg-desc {
  margin: 0;
}

.lc__finish-opt {
  display: flex;
  flex-direction: column;
  gap: 6px;
  padding: 12px;
  border: 1px solid var(--border);
  border-radius: var(--radius-control);
  background: var(--surface-2);
}

.lc__dlg-footer {
  display: flex;
  justify-content: flex-end;
  gap: 8px;
}
</style>
