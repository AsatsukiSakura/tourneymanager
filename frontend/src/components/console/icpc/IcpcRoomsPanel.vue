<script setup lang="ts">
import type {
  IcpcAttemptView,
  IcpcProblemView,
  IcpcRoomImportSummary,
  IcpcStatus,
  IcpcTeamRoomView,
  IcpcTeamStanding,
} from '@/api/types'
import { computed, reactive, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { ElMessage } from 'element-plus'
import { icpc as icpcApi } from '@/api'
import { useIsMobile } from '@/composables/useMediaQuery'
import { confirmAction, toastError } from '@/components/console/consoleContext'
import { OSU_MATCH_URL } from '@/utils/labels'
import { formatDateTime } from '@/utils/format'
import SectionHeading from '@/components/SectionHeading.vue'
import StatusStamp from '@/components/StatusStamp.vue'
import TmButton from '@/components/TmButton.vue'
import TmIcon from '@/components/TmIcon.vue'
import EmptyState from '@/components/EmptyState.vue'
import IcpcJuryAlerts from './IcpcJuryAlerts.vue'

const props = defineProps<{
  tournamentId: string
  runNumber: number
  status: IcpcStatus
  rooms: readonly IcpcTeamRoomView[]
  standings: readonly IcpcTeamStanding[]
  problems: readonly IcpcProblemView[]
  attempts: readonly IcpcAttemptView[]
  maxSimultaneousPlayers: number
  canMatch: boolean
}>()

const emit = defineEmits<{
  changed: []
  synced: [summary: IcpcRoomImportSummary]
  void: [attempt: IcpcAttemptView]
  showAllViolations: []
}>()

const { t: tr } = useI18n()
const isMobile = useIsMobile()

const roomDrafts = reactive<Record<number, string>>({})
const editingRows = reactive<Record<number, boolean>>({})
const rowBusy = reactive<Record<number, string>>({})
const rowErrors = reactive<Record<number, string>>({})
const rowSyncSummary = reactive<Record<number, IcpcRoomImportSummary>>({})

watch(
  () => props.tournamentId,
  () => {
    for (const k of Object.keys(roomDrafts)) delete roomDrafts[Number(k)]
    for (const k of Object.keys(editingRows)) delete editingRows[Number(k)]
    for (const k of Object.keys(rowBusy)) delete rowBusy[Number(k)]
    for (const k of Object.keys(rowErrors)) delete rowErrors[Number(k)]
    for (const k of Object.keys(rowSyncSummary)) delete rowSyncSummary[Number(k)]
  },
)

const violationsByEntrant = computed(() => {
  const map = new Map<number, number>()
  for (const s of props.standings) map.set(s.entrantId, s.violationCount)
  return map
})

const canBind = computed(() => props.canMatch && props.status !== 'COMPLETED')
const canSync = computed(() => props.canMatch && props.status === 'LIVE')

function isEditingRow(room: IcpcTeamRoomView): boolean {
  if (!room.mpMatchId) return true
  return Boolean(editingRows[room.entrantId])
}

function draftOf(room: IcpcTeamRoomView): string {
  if (roomDrafts[room.entrantId] !== undefined) return roomDrafts[room.entrantId]
  return room.mpLink || ''
}

function setDraft(entrantId: number, val: string) {
  roomDrafts[entrantId] = val
  if (rowErrors[entrantId]) delete rowErrors[entrantId]
}

function startEdit(room: IcpcTeamRoomView) {
  roomDrafts[room.entrantId] = room.mpLink || ''
  editingRows[room.entrantId] = true
  delete rowErrors[room.entrantId]
}

function cancelEdit(room: IcpcTeamRoomView) {
  delete roomDrafts[room.entrantId]
  delete editingRows[room.entrantId]
  delete rowErrors[room.entrantId]
}

async function bindRow(room: IcpcTeamRoomView) {
  if (rowBusy[room.entrantId] || !canBind.value) return
  const link = draftOf(room).trim()
  if (!link) {
    rowErrors[room.entrantId] = tr('console.icpc.roomLinkRequired')
    return
  }
  rowBusy[room.entrantId] = 'bind'
  delete rowErrors[room.entrantId]
  try {
    await icpcApi.bindRoom(props.tournamentId, room.entrantId, { mpLink: link })
    delete roomDrafts[room.entrantId]
    delete editingRows[room.entrantId]
    ElMessage.success(tr('console.icpc.roomBound', { team: room.teamName }))
    emit('changed')
  } catch (e) {
    const err = toastError(e)
    if (err.code === 'MP_LINK_IN_USE' || err.code === 'INVALID_MP_LINK' || err.code === 'MP_LINK_CHANGED') {
      rowErrors[room.entrantId] = err.message
    }
  } finally {
    delete rowBusy[room.entrantId]
  }
}

async function unbindRow(room: IcpcTeamRoomView) {
  if (rowBusy[room.entrantId] || !canBind.value || !room.mpMatchId) return
  const ok = await confirmAction(
    tr('console.icpc.unbindConfirm', { team: room.teamName }),
    tr('console.icpc.unbind'),
  )
  if (!ok) return
  rowBusy[room.entrantId] = 'unbind'
  delete rowErrors[room.entrantId]
  try {
    await icpcApi.bindRoom(props.tournamentId, room.entrantId, { mpLink: '' })
    delete roomDrafts[room.entrantId]
    delete editingRows[room.entrantId]
    delete rowSyncSummary[room.entrantId]
    ElMessage.success(tr('console.icpc.roomUnbound', { team: room.teamName }))
    emit('changed')
  } catch (e) {
    toastError(e)
  } finally {
    delete rowBusy[room.entrantId]
  }
}

async function syncRow(room: IcpcTeamRoomView) {
  if (rowBusy[room.entrantId] || !canSync.value || !room.mpMatchId) return
  rowBusy[room.entrantId] = 'sync'
  delete rowErrors[room.entrantId]
  try {
    const summary = await icpcApi.importRoom(props.tournamentId, room.entrantId, {
      expectedMatchId: room.mpMatchId, expectedRunNumber: props.runNumber,
    })
    if (summary.skippedUnverifiedTime) ElMessage.warning(tr('console.icpc.timeReview', { n: summary.skippedUnverifiedTime }))
    rowSyncSummary[room.entrantId] = summary
    if (summary.error) {
      ElMessage.warning(tr('console.icpc.roomSyncWarn', { team: room.teamName, error: summary.error }))
    } else {
      ElMessage.success(
        tr('console.icpc.roomSyncSuccess', {
          team: room.teamName,
          valid: summary.importedValid,
          viol: summary.importedViolations,
          skipped: summary.skippedExisting + summary.skippedNonPool + summary.skippedUnknownPlayer,
        }),
      )
    }
    emit('synced', summary)
    emit('changed')
  } catch (e) {
    const err = toastError(e)
    rowErrors[room.entrantId] = err.message
  } finally {
    delete rowBusy[room.entrantId]
  }
}
</script>

<template>
  <section class="rp">
    <SectionHeading
      index="04"
      :eyebrow="tr('console.icpc.s04Eyebrow')"
      :title="tr('console.icpc.s04Title')"
      :description="tr('console.icpc.s04Desc')"
      :level="3"
    />

    <IcpcJuryAlerts
      :attempts="attempts"
      :problems="problems"
      :max-simultaneous-players="maxSimultaneousPlayers"
      :can-void="canMatch && status === 'LIVE'"
      @void="emit('void', $event)"
      @show-all-violations="emit('showAllViolations')"
    />

    <div v-if="!rooms.length" class="panel panel--pad">
      <EmptyState
        compact
        icon="users"
        :title="tr('console.icpc.roomsEmptyTitle')"
        :description="tr('console.icpc.roomsEmptyDesc')"
      />
    </div>

    <!-- Desktop table -->
    <div v-else-if="!isMobile" class="panel data-table-wrap">
      <table class="tm-table">
        <thead>
          <tr>
            <th>{{ tr('console.icpc.colTeam') }}</th>
            <th>{{ tr('console.icpc.colMembers') }}</th>
            <th>{{ tr('console.icpc.colMpRoom') }}</th>
            <th>{{ tr('console.icpc.colLastImport') }}</th>
            <th class="align-right">{{ tr('common.actions') }}</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="room in rooms" :key="room.entrantId">
            <td class="rp__team-cell">
              <div class="rp__team-row">
                <span v-if="room.teamTag" class="tm-num tm-xs tm-muted">[{{ room.teamTag }}]</span>
                <strong class="break-anywhere">{{ room.teamName }}</strong>
                <span
                  v-if="(violationsByEntrant.get(room.entrantId) || 0) > 0"
                  class="rp__viol-chip tm-num tm-xs"
                  :title="tr('console.icpc.teamViolationsTitle')"
                >
                  <TmIcon name="alert" :size="12" />
                  {{ violationsByEntrant.get(room.entrantId) }}
                </span>
              </div>
            </td>

            <td class="rp__members-cell">
              <div class="rp__members">
                <span v-for="m in room.members" :key="m.osuUserId" class="rp__member tm-sm">
                  <StatusStamp
                    v-if="m.role === 'CAPTAIN'"
                    kind="neutral"
                    label="C"
                    size="sm"
                    :aria-label="tr('console.icpc.captainRole')"
                  />
                  <span>{{ m.username }}</span>
                </span>
              </div>
            </td>

            <td class="rp__mp-cell">
              <template v-if="isEditingRow(room)">
                <div class="rp__bind-row">
                  <el-input
                    :model-value="draftOf(room)"
                    size="small"
                    clearable
                    :disabled="!canBind || Boolean(rowBusy[room.entrantId])"
                    :placeholder="tr('console.icpc.mpLinkPh')"
                    class="rp__mp-input"
                    @update:model-value="setDraft(room.entrantId, String($event ?? ''))"
                    @keyup.enter="bindRow(room)"
                  />
                  <TmButton
                    variant="primary"
                    size="sm"
                    :loading="rowBusy[room.entrantId] === 'bind'"
                    :disabled="!canBind || Boolean(rowBusy[room.entrantId])"
                    :title="!canBind ? tr('console.icpc.bindLockedReason') : undefined"
                    @click="bindRow(room)"
                  >
                    {{ tr('console.icpc.bind') }}
                  </TmButton>
                  <TmButton
                    v-if="room.mpMatchId"
                    variant="ghost"
                    size="sm"
                    :disabled="Boolean(rowBusy[room.entrantId])"
                    @click="cancelEdit(room)"
                  >
                    {{ tr('common.cancel') }}
                  </TmButton>
                </div>
              </template>
              <template v-else>
                <div class="rp__bound-row">
                  <a
                    class="tm-num rp__mp-link"
                    :href="OSU_MATCH_URL(room.mpLink || room.mpMatchId) || undefined"
                    target="_blank"
                    rel="noopener noreferrer"
                  >
                    #{{ room.mpMatchId }}
                    <TmIcon name="external" :size="12" />
                  </a>
                  <TmButton
                    v-if="canBind"
                    variant="ghost"
                    size="sm"
                    icon-left="pencil"
                    :disabled="Boolean(rowBusy[room.entrantId])"
                    :aria-label="tr('common.edit')"
                    @click="startEdit(room)"
                  />
                  <TmButton
                    v-if="canBind"
                    variant="ghost"
                    size="sm"
                    :loading="rowBusy[room.entrantId] === 'unbind'"
                    :disabled="Boolean(rowBusy[room.entrantId])"
                    @click="unbindRow(room)"
                  >
                    {{ tr('console.icpc.unbind') }}
                  </TmButton>
                </div>
              </template>

              <p v-if="rowErrors[room.entrantId]" class="tm-xs rp__err">
                {{ rowErrors[room.entrantId] }}
              </p>

              <div v-if="rowSyncSummary[room.entrantId]" class="tm-xs rp__sync-banner">
                <span v-if="rowSyncSummary[room.entrantId].error" class="rp__err">
                  {{ rowSyncSummary[room.entrantId].error }}
                </span>
                <span v-else class="tm-num">
                  {{
                    tr('console.icpc.roomSyncBanner', {
                      valid: rowSyncSummary[room.entrantId].importedValid,
                      viol: rowSyncSummary[room.entrantId].importedViolations,
                      skipped:
                        rowSyncSummary[room.entrantId].skippedExisting +
                        rowSyncSummary[room.entrantId].skippedNonPool +
                        rowSyncSummary[room.entrantId].skippedUnknownPlayer,
                    })
                  }}
                </span>
              </div>
            </td>

            <td class="rp__import-cell">
              <template v-if="room.lastImportedAt">
                <div class="tm-num tm-xs">{{ formatDateTime(room.lastImportedAt) }} UTC+8</div>
                <div v-if="room.lastImportNote" class="tm-xs tm-muted break-anywhere">
                  {{ room.lastImportNote }}
                </div>
              </template>
              <span v-else class="tm-muted">—</span>
            </td>

            <td class="align-right">
              <TmButton
                variant="secondary"
                size="sm"
                icon-left="refresh"
                :loading="rowBusy[room.entrantId] === 'sync'"
                :disabled="!canSync || !room.mpMatchId || Boolean(rowBusy[room.entrantId])"
                :title="
                  !canSync
                    ? tr('console.icpc.syncLiveOnly')
                    : !room.mpMatchId
                      ? tr('console.icpc.needRoomLink')
                      : undefined
                "
                @click="syncRow(room)"
              >
                {{ tr('console.icpc.syncRoom') }}
              </TmButton>
            </td>
          </tr>
        </tbody>
      </table>
    </div>

    <!-- Mobile stacked cards -->
    <div v-else class="rp__cards">
      <article v-for="room in rooms" :key="room.entrantId" class="panel rp__card">
        <div class="rp__team-row">
          <span v-if="room.teamTag" class="tm-num tm-xs tm-muted">[{{ room.teamTag }}]</span>
          <strong class="break-anywhere">{{ room.teamName }}</strong>
          <span
            v-if="(violationsByEntrant.get(room.entrantId) || 0) > 0"
            class="rp__viol-chip tm-num tm-xs"
          >
            <TmIcon name="alert" :size="12" />
            {{ violationsByEntrant.get(room.entrantId) }}
          </span>
        </div>

        <div class="rp__members">
          <span v-for="m in room.members" :key="m.osuUserId" class="rp__member tm-xs">
            <StatusStamp v-if="m.role === 'CAPTAIN'" kind="neutral" label="C" size="sm" />
            <span>{{ m.username }}</span>
          </span>
        </div>

        <div v-if="isEditingRow(room)" class="rp__bind-row">
          <el-input
            :model-value="draftOf(room)"
            size="small"
            clearable
            :disabled="!canBind || Boolean(rowBusy[room.entrantId])"
            :placeholder="tr('console.icpc.mpLinkPh')"
            @update:model-value="setDraft(room.entrantId, String($event ?? ''))"
          />
          <TmButton
            variant="primary"
            size="sm"
            :loading="rowBusy[room.entrantId] === 'bind'"
            :disabled="!canBind || Boolean(rowBusy[room.entrantId])"
            @click="bindRow(room)"
          >
            {{ tr('console.icpc.bind') }}
          </TmButton>
        </div>
        <div v-else class="rp__bound-row">
          <a
            class="tm-num rp__mp-link"
            :href="OSU_MATCH_URL(room.mpLink || room.mpMatchId) || undefined"
            target="_blank"
            rel="noopener noreferrer"
          >
            #{{ room.mpMatchId }}
            <TmIcon name="external" :size="12" />
          </a>
          <TmButton v-if="canBind" variant="ghost" size="sm" icon-left="pencil" @click="startEdit(room)" />
          <TmButton v-if="canBind" variant="ghost" size="sm" @click="unbindRow(room)">
            {{ tr('console.icpc.unbind') }}
          </TmButton>
        </div>

        <p v-if="rowErrors[room.entrantId]" class="tm-xs rp__err">
          {{ rowErrors[room.entrantId] }}
        </p>

        <div class="rp__card-foot">
          <span class="tm-xs tm-num tm-muted">
            {{ room.lastImportedAt ? `${formatDateTime(room.lastImportedAt)} UTC+8` : '—' }}
          </span>
          <TmButton
            variant="secondary"
            size="sm"
            icon-left="refresh"
            :loading="rowBusy[room.entrantId] === 'sync'"
            :disabled="!canSync || !room.mpMatchId || Boolean(rowBusy[room.entrantId])"
            @click="syncRow(room)"
          >
            {{ tr('console.icpc.syncRoom') }}
          </TmButton>
        </div>
      </article>
    </div>
  </section>
</template>

<style scoped>
.rp {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.rp__team-row {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
}

.rp__viol-chip {
  display: inline-flex;
  align-items: center;
  gap: 3px;
  color: var(--danger-text);
  font-weight: 700;
}

.rp__members {
  display: flex;
  flex-wrap: wrap;
  gap: 6px 10px;
}

.rp__member {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  color: var(--text-secondary);
}

.rp__mp-cell {
  min-width: 260px;
}

.rp__bind-row {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
}

.rp__mp-input {
  flex: 1 1 180px;
  min-width: 160px;
}

.rp__bound-row {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
}

.rp__mp-link {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  color: var(--accent-text);
  font-weight: 600;
}

.rp__err {
  color: var(--danger-text);
  margin: 4px 0 0;
}

.rp__sync-banner {
  margin-top: 4px;
  padding: 4px 8px;
  border: 1px solid var(--border);
  border-radius: var(--radius-stamp);
  background: var(--surface-2);
  color: var(--text-secondary);
}

.rp__import-cell {
  max-width: 240px;
}

.rp__cards {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.rp__card {
  padding: 12px 14px;
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.rp__card-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  padding-top: 8px;
  border-top: 1px solid var(--border);
}
</style>
