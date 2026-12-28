<script setup lang="ts">
import TiebreakEditor from '@/components/console/TiebreakEditor.vue'
import type { TiebreakItemInput } from '@/api/inputs'
import type { ApiId } from '@/api'
import type { DualMappoolMode, GroupAssignMode, GroupMatchItem } from '@/api/types'
import { computed, reactive, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { ElMessage } from 'element-plus'
import { groups as groupsApi } from '@/api'
import { useAsync } from '@/composables/useAsync'
import { confirmAction, toastError, useConsole } from '@/components/console/consoleContext'
import { formatDateTime } from '@/utils/format'
import {
  DUAL_MAPPOOL_MODES,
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
import ConsoleNotice from '@/components/console/ConsoleNotice.vue'

const { t: tr } = useI18n()
const c = useConsole()
const tid = computed(() => c.id.value)
const enabled = computed(() => c.hasGroups.value)
const canWrite = computed(() => c.can('bracket') && !c.isArchived.value)
const canMatch = computed(() => c.can('match'))

const req = useAsync((id: ApiId, signal: AbortSignal) => groupsApi.board(id, { signal }))
const board = computed(() => req.data.value)

function load() {
  if (!tid.value || !enabled.value) return Promise.resolve()
  return req.run(tid.value)
}
watch(() => `${tid.value}|${enabled.value}`, load, { immediate: true })

const cfg = reactive({
  groupCount: 2,
  bestOf: 9,
  winPoints: 3,
  closeWinPoints: 2,
  closeLossPoints: 1,
  lossPoints: 0,
  advanceWbPerGroup: 2,
  advanceLbPerGroup: 2,
  dualMappoolMode: 'SLOT_PARITY' as DualMappoolMode,
})

const assignMode = ref<GroupAssignMode>('SNAKE_SEED')
const busy = ref('')

watch(board, (b) => {
  if (!b) return
  cfg.groupCount = b.groupCount
  cfg.bestOf = b.bestOf
  cfg.winPoints = b.winPoints
  cfg.closeWinPoints = b.closeWinPoints
  cfg.closeLossPoints = b.closeLossPoints
  cfg.lossPoints = b.lossPoints
  cfg.advanceWbPerGroup = b.advanceWbPerGroup
  cfg.advanceLbPerGroup = b.advanceLbPerGroup
  cfg.dualMappoolMode = b.dualMappoolMode
}, { immediate: true })

const hasMatches = computed(() => (board.value?.totalMatches ?? 0) > 0)
const dirty = computed(() => {
  const saved = board.value
  return !saved || (Object.keys(cfg) as (keyof typeof cfg)[]).some(k => cfg[k] !== saved[k])
})
const blocked = computed(() => dirty.value || !!busy.value || req.loading.value || !!c.tournament.value?.seedingStale)
async function saveTie(items: TiebreakItemInput[]) {
  if (!canWrite.value || board.value?.bracketExists || busy.value) return
  busy.value = 'tie'
  try {
    req.commit(await groupsApi.updateTiebreak(tid.value, items))
  } catch (e) {
    toastError(e)
    await load()
  } finally {
    busy.value = ''
  }
}

const isSetup = computed(() => !hasMatches.value)
const BEST_OFS = [1, 3, 5, 7, 9, 11, 13, 15]

async function saveConfig() {
  busy.value = 'config'
  try {
    req.commit(await groupsApi.updateConfig(tid.value, { ...cfg }))
    ElMessage.success(tr('groups.console.configSaved'))
  } catch (e) {
    toastError(e)
  } finally {
    busy.value = ''
  }
}

async function runAssign() {
  if (blocked.value) return
  busy.value = 'assign'
  try {
    req.commit(await groupsApi.assign(tid.value, { mode: assignMode.value }))
    ElMessage.success(tr('groups.console.assigned'))
  } catch (e) {
    toastError(e)
  } finally {
    busy.value = ''
  }
}

async function generateMatches() {
  if (blocked.value) return
  const ok = await confirmAction(tr('groups.console.genConfirm'), tr('groups.console.genBtn'), {
    confirmText: tr('groups.console.genBtn'),
    type: 'info',
  })
  if (!ok || blocked.value) return
  busy.value = 'gen'
  try {
    req.commit(await groupsApi.generateMatches(tid.value))
    ElMessage.success(tr('groups.console.generated'))
    c.reload()
  } catch (e) {
    toastError(e)
  } finally {
    busy.value = ''
  }
}

async function resetGroups() {
  const ok = await confirmAction(tr('groups.console.resetConfirm'), tr('groups.console.resetBtn'), {
    confirmText: tr('groups.console.resetBtn'),
    type: 'warning',
  })
  if (!ok) return
  busy.value = 'reset'
  try {
    req.commit(await groupsApi.reset(tid.value))
    ElMessage.success(tr('groups.console.resetDone'))
  } catch (e) {
    toastError(e)
  } finally {
    busy.value = ''
  }
}

const refereeTo = (m: GroupMatchItem) => ({ name: 'console-referee', params: { id: tid.value, matchId: String(m.id) } })
const publicTo = (m: GroupMatchItem) => ({ name: 'match-detail', params: { id: tid.value, matchId: String(m.id) } })
const allMatches = computed(() => (board.value?.groups || []).flatMap((g) => g.matches))
</script>

<template>
  <div class="sg">
    <SectionHeading
      :index="c.sectionIndex('console-groups', '05')"
      :eyebrow="tr('groups.console.eyebrow')"
      :title="tr('groups.console.title')"
      :description="tr('groups.console.desc')"
    >
      <template #actions>
        <TmButton size="sm" variant="secondary" :to="{ name: 'tournament-groups', params: { id: tid } }" icon-right="external">
          {{ tr('groups.console.viewPublic') }}
        </TmButton>
        <TmButton size="sm" icon-left="refresh" :loading="req.loading.value" @click="load">{{ tr('common.refresh') }}</TmButton>
      </template>
    </SectionHeading>

    <ConsoleNotice v-if="!enabled" tone="info" :title="tr('groups.disabledTitle')">
      {{ tr('groups.disabledDesc') }}
    </ConsoleNotice>

    <template v-else>
      <LoadingSkeleton v-if="req.loading.value && !board" variant="block" :height="200" />
      <ErrorState v-else-if="req.error.value && !board" :title="tr('groups.loadError')" :error="req.error.value" @retry="load" />

      <template v-else-if="board">
        <!-- Summary Strip -->
        <div class="sg__summary">
          <div class="sg__fig">
            <span class="tm-eyebrow">STATUS</span>
            <StatusStamp :kind="PRELIM_STATUS_KIND[board.status] || 'neutral'" :label="tr(`labels.prelimStatus.${board.status}`)" size="sm" />
          </div>
          <div class="sg__fig">
            <span class="tm-eyebrow">{{ tr('groups.statGroups') }}</span>
            <strong class="tm-num">{{ board.groupCount }}</strong>
          </div>
          <div class="sg__fig">
            <span class="tm-eyebrow">{{ tr('groups.statProgress') }}</span>
            <strong class="tm-num">{{ board.completedMatches }} / {{ board.totalMatches }}</strong>
          </div>
          <div class="sg__fig">
            <span class="tm-eyebrow">{{ tr('groups.advanceLabel') }}</span>
            <strong class="tm-num">WB {{ board.advanceWbPerGroup }} · LB {{ board.advanceLbPerGroup }}</strong>
          </div>
        </div>

        <ConsoleNotice v-if="board.readyForBracket" tone="success" :title="tr('groups.console.readyTitle')">
          {{ tr('groups.console.readyDesc') }}
          <template #actions>
            <TmButton size="sm" variant="primary" :to="{ name: 'console-bracket', params: { id: tid } }" icon-right="arrowRight">
              {{ tr('draft.console.goToBracket') }}
            </TmButton>
          </template>
        </ConsoleNotice>

        <ConsoleNotice v-if="board.hasUnresolvedTies" tone="warn" :title="tr('groups.unresolvedTie')">
          {{ tr('groups.tiebreakDesc') }}
        </ConsoleNotice>

        <template v-if="canWrite && board.status === 'COMPLETED' && !board.bracketExists">
          <TiebreakEditor v-for="pool in board.groups" :key="pool.groupCode"
            :rows="pool.standings" :disabled="blocked" @save="saveTie" />
        </template>
        <ConsoleNotice v-if="canWrite && dirty" tone="warn" :title="tr('audit.saveFirst')" />
        <ConsoleNotice v-if="c.tournament.value?.seedingStale" tone="warn" :title="tr('audit.stale')" />
        <!-- Config & Assignment Panel -->
        <section v-if="canWrite" class="panel panel--pad sg__cfg">
          <div class="sg__cfg-grid">
            <label class="sg__field">
              <span class="tm-eyebrow">{{ tr('groups.statGroups') }}</span>
              <el-input-number v-model="cfg.groupCount" :min="2" :max="8" :disabled="!isSetup" />
            </label>
            <label class="sg__field">
              <span class="tm-eyebrow">BO</span>
              <el-select v-model="cfg.bestOf" :disabled="!isSetup">
                <el-option v-for="b in BEST_OFS" :key="b" :value="b" :label="`BO${b}`" />
              </el-select>
            </label>
            <label class="sg__field">
              <span class="tm-eyebrow">{{ tr('groups.console.winPts') }}</span>
              <el-input-number v-model="cfg.winPoints" :min="0" :max="100" :disabled="!isSetup" />
            </label>
            <label class="sg__field">
              <span class="tm-eyebrow">{{ tr('groups.console.closeWinPts') }}</span>
              <el-input-number v-model="cfg.closeWinPoints" :min="0" :max="100" :disabled="!isSetup" />
            </label>
            <label class="sg__field">
              <span class="tm-eyebrow">{{ tr('groups.console.closeLossPts') }}</span>
              <el-input-number v-model="cfg.closeLossPoints" :min="0" :max="100" :disabled="!isSetup" />
            </label>
            <label class="sg__field">
              <span class="tm-eyebrow">{{ tr('groups.console.wbPerGroup') }}</span>
              <el-input-number v-model="cfg.advanceWbPerGroup" :min="1" :max="16" :disabled="!isSetup" />
            </label>
            <label class="sg__field">
              <span class="tm-eyebrow">{{ tr('groups.console.lbPerGroup') }}</span>
              <el-input-number v-model="cfg.advanceLbPerGroup" :min="0" :max="16" :disabled="!isSetup" />
            </label>
            <label class="sg__field">
              <span class="tm-eyebrow">{{ tr('groups.console.dualPool') }}</span>
              <el-select v-model="cfg.dualMappoolMode" :disabled="!isSetup">
                <el-option v-for="k in DUAL_MAPPOOL_MODES" :key="k" :value="k" :label="dualMappoolModeLabel(k, tr)" />
              </el-select>
            </label>
          </div>

          <div class="sg__actions">
            <template v-if="isSetup">
              <TmButton size="sm" variant="secondary" :loading="busy === 'config'" :disabled="!!busy" @click="saveConfig">
                {{ tr('common.save') }}
              </TmButton>
              <el-select v-model="assignMode" class="sg__assign-select">
                <el-option value="SNAKE_SEED" :label="tr('groups.console.assignSnake')" />
                <el-option value="RANDOM" :label="tr('groups.console.assignRandom')" />
              </el-select>
              <TmButton size="sm" variant="primary" icon-left="shuffle" :loading="busy === 'assign'" :disabled="blocked" @click="runAssign">
                {{ tr('groups.console.assignBtn') }}
              </TmButton>
              <TmButton size="sm" variant="signal" icon-right="arrowRight" :loading="busy === 'gen'" :disabled="blocked" @click="generateMatches">
                {{ tr('groups.console.genBtn') }}
              </TmButton>
            </template>
            <TmButton v-else size="sm" variant="danger" :loading="busy === 'reset'" :disabled="!board.canReset || !!busy" @click="resetGroups">
              {{ tr('groups.console.resetBtn') }}
            </TmButton>
          </div>
        </section>

        <!-- Groups Preview / Standings -->
        <section>
          <SectionHeading index="A" :eyebrow="tr('groups.standingsEyebrow')" :title="tr('groups.standingsTitle')" :level="3" />
          <EmptyState v-if="!board.groups.length" icon="grid" :title="tr('groups.emptyTitle')" compact />
          <div v-else class="sg__groups">
            <article v-for="g in board.groups" :key="g.groupCode" class="panel data-table-wrap">
              <header class="sg__ghead"><strong>{{ tr('groups.groupLabel', { code: g.groupCode }) }}</strong></header>
              <table class="tm-table">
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
                  <tr v-for="row in g.standings" :key="row.entrantId">
                    <td class="tm-num">{{ row.rank }}</td>
                    <td><strong>{{ row.displayName }}</strong></td>
                    <td class="align-right tm-num"><strong>{{ row.points }}</strong></td>
                    <td class="align-right tm-num">{{ row.wins }}-{{ row.losses }}</td>
                    <td class="align-right tm-num">{{ row.mapDiff > 0 ? `+${row.mapDiff}` : row.mapDiff }}</td>
                    <td class="align-right"><StatusStamp :kind="QUAL_ZONE_KIND[row.zone] || 'muted'" :label="qualZoneLabel(row.zone, tr)" size="sm" /></td>
                  </tr>
                </tbody>
              </table>
            </article>
          </div>
        </section>

        <!-- Matches Table -->
        <section v-if="allMatches.length">
          <SectionHeading index="B" :eyebrow="tr('groups.scheduleEyebrow')" :title="tr('groups.scheduleTitle')" :level="3" />
          <div class="panel data-table-wrap">
            <table class="tm-table">
              <thead>
                <tr>
                  <th>{{ tr('groups.colGroup') }}</th>
                  <th>{{ tr('groups.colRound') }}</th>
                  <th>{{ tr('groups.colPool') }}</th>
                  <th>{{ tr('console.bracket.colMatchup') }}</th>
                  <th class="align-center">{{ tr('console.bracket.colScore') }}</th>
                  <th>{{ tr('common.status') }}</th>
                  <th class="align-right">{{ tr('common.actions') }}</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="m in allMatches" :key="m.id">
                  <td class="tm-num"><strong>{{ m.groupCode }}</strong></td>
                  <td class="tm-num">R{{ m.roundNumber }}</td>
                  <td><StatusStamp :kind="m.stageType === 'GROUP_2' ? 'accent' : 'neutral'" :label="stageTypeLabel(m.stageType, tr)" size="sm" /></td>
                  <td>
                    {{ m.entrant1?.displayName || 'TBD' }} <span class="tm-xs tm-muted">vs</span> {{ m.entrant2?.displayName || 'TBD' }}
                  </td>
                  <td class="align-center tm-num"><strong>{{ m.status !== 'SCHEDULED' ? `${m.entrant1Score ?? 0} – ${m.entrant2Score ?? 0}` : '—' }}</strong></td>
                  <td><StatusStamp type="match" :status="m.status" size="sm" /></td>
                  <td class="align-right">
                    <TmButton v-if="canMatch" size="sm" variant="secondary" :to="refereeTo(m)" icon-left="flag">{{ tr('match.refereeDesk') }}</TmButton>
                    <TmButton v-else size="sm" variant="ghost" :to="publicTo(m)">{{ tr('common.view') }}</TmButton>
                  </td>
                </tr>
              </tbody>
            </table>
          </div>
          <p class="tm-xs tm-muted tm-num sg__tz-note">{{ allMatches[0]?.scheduledAt ? `UTC+8 · ${formatDateTime(allMatches[0].scheduledAt)}` : 'UTC+8' }}</p>
        </section>
      </template>
    </template>
  </div>
</template>

<style scoped>
.sg {
  display: flex;
  flex-direction: column;
  gap: 20px;
}

.sg__summary {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
}

.sg__fig {
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding: 10px 14px;
  min-width: 118px;
  border-radius: var(--radius-control);
  background: var(--surface);
  border: 1px solid var(--border);
}

.sg__cfg {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.sg__cfg-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(170px, 1fr));
  gap: 12px 16px;
}

.sg__field {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.sg__actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 10px;
}

.sg__assign-select {
  width: 170px;
}

.sg__tz-note {
  margin-top: 6px;
}

.sg__groups {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(360px, 1fr));
  gap: 14px;
}

.sg__ghead {
  padding: 10px 14px;
  background: var(--surface-2);
  border-bottom: 1px solid var(--border);
}
</style>
