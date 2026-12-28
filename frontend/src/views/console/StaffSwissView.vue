<script setup lang="ts">
import TiebreakEditor from '@/components/console/TiebreakEditor.vue'
import type { TiebreakItemInput } from '@/api/inputs'
import type { ApiId } from '@/api'
import type { SwissMatchItem, SwissMode } from '@/api/types'
import { computed, reactive, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { ElMessage } from 'element-plus'
import { swiss as swissApi } from '@/api'
import { useAsync } from '@/composables/useAsync'
import { confirmAction, toastError, useConsole } from '@/components/console/consoleContext'
import {
  PRELIM_STATUS_KIND,
  QUAL_ZONE_KIND,
  SWISS_MODES,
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
import ConsoleNotice from '@/components/console/ConsoleNotice.vue'

const { t: tr } = useI18n()
const c = useConsole()
const tid = computed(() => c.id.value)
const enabled = computed(() => c.hasSwiss.value)
const canWrite = computed(() => c.can('bracket') && !c.isArchived.value)
const canMatch = computed(() => c.can('match'))

const req = useAsync((id: ApiId, signal: AbortSignal) => swissApi.board(id, { signal }))
const board = computed(() => req.data.value)

function load() {
  if (!tid.value || !enabled.value) return Promise.resolve()
  return req.run(tid.value)
}
watch(() => `${tid.value}|${enabled.value}`, load, { immediate: true })

const cfg = reactive({
  mode: 'WIN_LOSS_BUCKET' as SwissMode,
  totalRounds: 5,
  winsToAdvance: 3,
  lossesToEliminate: 3,
  bestOf: 9,
  advanceWbCount: 4,
  advanceLbCount: 4,
  pool1UntilRound: 2,
})
const busy = ref('')

watch(board, (b) => {
  if (!b) return
  cfg.mode = b.mode
  cfg.totalRounds = b.totalRounds
  cfg.winsToAdvance = b.winsToAdvance
  cfg.lossesToEliminate = b.lossesToEliminate
  cfg.bestOf = b.bestOf
  cfg.advanceWbCount = b.advanceWbCount
  cfg.advanceLbCount = b.advanceLbCount
  cfg.pool1UntilRound = b.pool1UntilRound
}, { immediate: true })

const dirty = computed(() => {
  const saved = board.value
  return !saved || (Object.keys(cfg) as (keyof typeof cfg)[]).some(k => cfg[k] !== saved[k])
})
const blocked = computed(() => dirty.value || !!busy.value || req.loading.value || !!c.tournament.value?.seedingStale)
async function saveTie(items: TiebreakItemInput[]) {
  if (!canWrite.value || board.value?.bracketExists || busy.value) return
  busy.value = 'tie'
  try {
    req.commit(await swissApi.updateTiebreak(tid.value, items))
  } catch (e) {
    toastError(e)
    await load()
  } finally {
    busy.value = ''
  }
}

const isSetup = computed(() => (board.value?.totalMatches ?? 0) === 0)
const startBlocked = computed(() => blocked.value || !board.value || board.value.eligibleCount < 4 ||
  board.value.eligibleCount > 256 || !['QUALIFIERS', 'BRACKET'].includes(c.tournament.value?.status ?? ''))
const isBucketMode = computed(() => cfg.mode === 'WIN_LOSS_BUCKET')
const BEST_OFS = [1, 3, 5, 7, 9, 11, 13, 15]

async function saveConfig() {
  busy.value = 'config'
  try {
    req.commit(await swissApi.updateConfig(tid.value, { ...cfg }))
    ElMessage.success(tr('swiss.console.configSaved'))
  } catch (e) {
    toastError(e)
  } finally {
    busy.value = ''
  }
}

async function startSwiss() {
  if (startBlocked.value) return
  const ok = await confirmAction(tr('swiss.console.startConfirm'), tr('swiss.console.startBtn'), {
    confirmText: tr('swiss.console.startBtn'),
    type: 'info',
  })
  if (!ok || startBlocked.value) return
  busy.value = 'start'
  try {
    req.commit(await swissApi.start(tid.value))
    ElMessage.success(tr('swiss.console.started'))
    c.reload()
  } catch (e) {
    toastError(e)
  } finally {
    busy.value = ''
  }
}

async function pairNext() {
  if (blocked.value || !board.value?.canPairNextRound) return
  busy.value = 'next'
  try {
    req.commit(await swissApi.nextRound(tid.value))
    ElMessage.success(tr('swiss.console.pairedNext'))
  } catch (e) {
    toastError(e)
  } finally {
    busy.value = ''
  }
}

async function resetSwiss() {
  const ok = await confirmAction(tr('swiss.console.resetConfirm'), tr('groups.console.resetBtn'), {
    confirmText: tr('groups.console.resetBtn'),
    type: 'warning',
  })
  if (!ok) return
  busy.value = 'reset'
  try {
    req.commit(await swissApi.reset(tid.value))
    ElMessage.success(tr('groups.console.resetDone'))
  } catch (e) {
    toastError(e)
  } finally {
    busy.value = ''
  }
}

const refereeTo = (m: SwissMatchItem) => ({ name: 'console-referee', params: { id: tid.value, matchId: String(m.id) } })
const publicTo = (m: SwissMatchItem) => ({ name: 'match-detail', params: { id: tid.value, matchId: String(m.id) } })
</script>

<template>
  <div class="ss">
    <SectionHeading
      :index="c.sectionIndex('console-swiss', '05')"
      :eyebrow="tr('swiss.console.eyebrow')"
      :title="tr('swiss.console.title')"
      :description="tr('swiss.console.desc')"
    >
      <template #actions>
        <TmButton size="sm" variant="secondary" :to="{ name: 'tournament-swiss', params: { id: tid } }" icon-right="external">
          {{ tr('swiss.console.viewPublic') }}
        </TmButton>
        <TmButton size="sm" icon-left="refresh" :loading="req.loading.value" @click="load">{{ tr('common.refresh') }}</TmButton>
      </template>
    </SectionHeading>

    <ConsoleNotice v-if="!enabled" tone="info" :title="tr('swiss.disabledTitle')">
      {{ tr('swiss.disabledDesc') }}
    </ConsoleNotice>

    <template v-else>
      <LoadingSkeleton v-if="req.loading.value && !board" variant="block" :height="200" />
      <ErrorState v-else-if="req.error.value && !board" :title="tr('swiss.loadError')" :error="req.error.value" @retry="load" />

      <template v-else-if="board">
        <div class="ss__summary">
          <div class="ss__fig">
            <span class="tm-eyebrow">STATUS</span>
            <StatusStamp :kind="PRELIM_STATUS_KIND[board.status] || 'neutral'" :label="tr(`labels.prelimStatus.${board.status}`)" size="sm" />
          </div>
          <div class="ss__fig">
            <span class="tm-eyebrow">MODE</span>
            <StatusStamp kind="accent" :label="swissModeLabel(board.mode, tr)" size="sm" />
          </div>
          <div class="ss__fig">
            <span class="tm-eyebrow">{{ tr('swiss.currentRoundLabel') }}</span>
            <strong class="tm-num">R{{ board.currentRound }} / {{ board.totalRounds }}</strong>
          </div>
          <div class="ss__fig">
            <span class="tm-eyebrow">{{ tr('swiss.statProgress') }}</span>
            <strong class="tm-num">{{ board.completedMatches }} / {{ board.totalMatches }}</strong>
          </div>
        </div>

        <ConsoleNotice v-if="board.readyForBracket" tone="success" :title="tr('swiss.console.readyTitle')">
          {{ tr('swiss.console.readyDesc') }}
          <template #actions>
            <TmButton size="sm" variant="primary" :to="{ name: 'console-bracket', params: { id: tid } }" icon-right="arrowRight">
              {{ tr('draft.console.goToBracket') }}
            </TmButton>
          </template>
        </ConsoleNotice>

        <ConsoleNotice v-if="canWrite && isSetup && (board.eligibleCount < 4 || board.eligibleCount > 256)"
          tone="warn" :title="tr('audit.fieldSize', { count: board.eligibleCount })" />
        <TiebreakEditor v-if="canWrite && board.status === 'COMPLETED' && !board.bracketExists"
          :rows="board.standings" :disabled="blocked" @save="saveTie" />
        <ConsoleNotice v-if="canWrite && dirty" tone="warn" :title="tr('audit.saveFirst')" />
        <ConsoleNotice v-if="c.tournament.value?.seedingStale" tone="warn" :title="tr('audit.stale')" />
        <!-- Config & Controls -->
        <section v-if="canWrite" class="panel panel--pad ss__cfg">
          <div class="ss__cfg-grid">
            <label class="ss__field">
              <span class="tm-eyebrow">MODE</span>
              <el-select v-model="cfg.mode" :disabled="!isSetup">
                <el-option v-for="k in SWISS_MODES" :key="k" :value="k" :label="swissModeLabel(k, tr)" />
              </el-select>
            </label>
            <label class="ss__field">
              <span class="tm-eyebrow">{{ tr('swiss.console.totalRounds') }}</span>
              <el-input-number v-model="cfg.totalRounds" :min="1" :max="15" :disabled="!isSetup" />
            </label>
            <template v-if="isBucketMode">
              <label class="ss__field">
                <span class="tm-eyebrow">{{ tr('swiss.console.winsAdvance') }}</span>
                <el-input-number v-model="cfg.winsToAdvance" :min="1" :max="10" :disabled="!isSetup" />
              </label>
              <label class="ss__field">
                <span class="tm-eyebrow">{{ tr('swiss.console.lossesElim') }}</span>
                <el-input-number v-model="cfg.lossesToEliminate" :min="1" :max="10" :disabled="!isSetup" />
              </label>
            </template>
            <label class="ss__field">
              <span class="tm-eyebrow">BO</span>
              <el-select v-model="cfg.bestOf" :disabled="!isSetup">
                <el-option v-for="b in BEST_OFS" :key="b" :value="b" :label="`BO${b}`" />
              </el-select>
            </label>
            <label class="ss__field">
              <span class="tm-eyebrow">{{ tr('swiss.console.wbCut') }}</span>
              <el-input-number v-model="cfg.advanceWbCount" :min="1" :max="64" :disabled="!isSetup" />
            </label>
            <label class="ss__field">
              <span class="tm-eyebrow">{{ tr('swiss.console.lbCut') }}</span>
              <el-input-number v-model="cfg.advanceLbCount" :min="0" :max="64" :disabled="!isSetup" />
            </label>
            <label class="ss__field">
              <span class="tm-eyebrow">{{ tr('swiss.console.pool1Until') }}</span>
              <el-input-number v-model="cfg.pool1UntilRound" :min="1" :max="15" :disabled="!isSetup" />
            </label>
          </div>

          <div class="ss__actions">
            <template v-if="isSetup">
              <TmButton size="sm" variant="secondary" :loading="busy === 'config'" :disabled="!!busy" @click="saveConfig">
                {{ tr('common.save') }}
              </TmButton>
              <TmButton size="sm" variant="signal" icon-right="arrowRight" :loading="busy === 'start'" :disabled="startBlocked" @click="startSwiss">
                {{ tr('swiss.console.startBtn') }}
              </TmButton>
            </template>
            <template v-else>
              <TmButton
                v-if="board.canPairNextRound"
                size="sm"
                variant="signal"
                icon-left="shuffle"
                :loading="busy === 'next'"
                :disabled="blocked"
                @click="pairNext"
              >
                {{ tr('swiss.console.pairNextBtn') }}
              </TmButton>
              <TmButton size="sm" variant="danger" :loading="busy === 'reset'" :disabled="!board.canReset || !!busy" @click="resetSwiss">
                {{ tr('groups.console.resetBtn') }}
              </TmButton>
            </template>
          </div>
        </section>

        <!-- Standings -->
        <section v-if="board.standings.length">
          <SectionHeading index="A" :eyebrow="tr('swiss.standingsEyebrow')" :title="tr('swiss.standingsTitle')" :level="3" />
          <div class="panel data-table-wrap">
            <table class="tm-table">
              <thead>
                <tr>
                  <th>#</th>
                  <th>{{ tr('groups.colEntrant') }}</th>
                  <th v-if="board.mode === 'WIN_LOSS_BUCKET'">{{ tr('common.status') }}</th>
                  <th class="align-center">{{ tr('swiss.colRecord') }}</th>
                  <th class="align-right">{{ tr('swiss.colBuchholz') }}</th>
                  <th class="align-right">{{ tr('swiss.colSb') }}</th>
                  <th class="align-right">{{ tr('groups.colDiff') }}</th>
                  <th class="align-right">{{ tr('groups.colZone') }}</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="row in board.standings" :key="row.entrantId">
                  <td class="tm-num"><strong>{{ row.rank }}</strong></td>
                  <td><strong>{{ row.displayName }}</strong></td>
                  <td v-if="board.mode === 'WIN_LOSS_BUCKET'">
                    <StatusStamp :kind="SWISS_STATUS_KIND[row.status] || 'neutral'" :label="swissStatusLabel(row.status, tr)" size="sm" />
                  </td>
                  <td class="align-center tm-num"><strong>{{ row.record }}</strong></td>
                  <td class="align-right tm-num">{{ row.buchholzScore }}</td>
                  <td class="align-right tm-num">{{ row.sbScore }}</td>
                  <td class="align-right tm-num">{{ row.mapDiff > 0 ? `+${row.mapDiff}` : row.mapDiff }}</td>
                  <td class="align-right"><StatusStamp :kind="QUAL_ZONE_KIND[row.zone] || 'muted'" :label="qualZoneLabel(row.zone, tr)" size="sm" /></td>
                </tr>
              </tbody>
            </table>
          </div>
        </section>

        <!-- Rounds & Pairings -->
        <section v-if="board.rounds.length">
          <SectionHeading index="B" :eyebrow="tr('swiss.roundsEyebrow')" :title="tr('swiss.roundsTitle')" :level="3" />
          <div class="ss__rounds">
            <section v-for="r in board.rounds" :key="r.roundNumber" class="panel data-table-wrap">
              <header class="ss__rhead">
                <div class="cluster">
                  <strong class="tm-num">{{ tr('swiss.roundTitle', { n: r.roundNumber }) }}</strong>
                  <StatusStamp :kind="r.stageType === 'SWISS_2' ? 'accent' : 'neutral'" :label="stageTypeLabel(r.stageType, tr)" size="sm" />
                </div>
                <span class="tm-xs tm-muted tm-num">{{ r.completedMatches }} / {{ r.totalMatches }}</span>
              </header>
              <table class="tm-table">
                <thead>
                  <tr>
                    <th>{{ tr('swiss.colBucket') }}</th>
                    <th>{{ tr('console.bracket.colMatchup') }}</th>
                    <th class="align-center">{{ tr('console.bracket.colScore') }}</th>
                    <th>{{ tr('common.status') }}</th>
                    <th class="align-right">{{ tr('common.actions') }}</th>
                  </tr>
                </thead>
                <tbody>
                  <tr v-for="m in r.matches" :key="m.id">
                    <td><span class="ss__bpill tm-num">{{ m.swissBucket || '—' }} {{ m.rematch ? tr('audit.rematch') : '' }}</span></td>
                    <td>
                      {{ m.entrant1?.displayName || 'TBD' }} <span class="tm-xs tm-muted">vs</span>
                      {{ m.slot2Bye ? 'BYE' : (m.entrant2?.displayName || 'TBD') }}
                    </td>
                    <td class="align-center tm-num"><strong>{{ m.slot2Bye ? 'BYE' : (m.status !== 'SCHEDULED' ? `${m.entrant1Score ?? 0} – ${m.entrant2Score ?? 0}` : '—') }}</strong></td>
                    <td><StatusStamp type="match" :status="m.status" size="sm" /></td>
                    <td class="align-right">
                      <TmButton v-if="canMatch && !m.slot2Bye" size="sm" variant="secondary" :to="refereeTo(m)" icon-left="flag">{{ tr('match.refereeDesk') }}</TmButton>
                      <TmButton v-else size="sm" variant="ghost" :to="publicTo(m)">{{ tr('common.view') }}</TmButton>
                    </td>
                  </tr>
                </tbody>
              </table>
            </section>
          </div>
        </section>
      </template>
    </template>
  </div>
</template>

<style scoped>
.ss {
  display: flex;
  flex-direction: column;
  gap: 20px;
}

.ss__summary {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
}

.ss__fig {
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding: 10px 14px;
  min-width: 118px;
  border-radius: var(--radius-control);
  background: var(--surface);
  border: 1px solid var(--border);
}

.ss__cfg {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.ss__cfg-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(170px, 1fr));
  gap: 12px 16px;
}

.ss__field {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.ss__actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 10px;
}

.ss__rounds {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.ss__rhead {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 10px 14px;
  background: var(--surface-2);
  border-bottom: 1px solid var(--border);
}

.ss__bpill {
  display: inline-block;
  padding: 2px 7px;
  border-radius: var(--radius-stamp);
  background: var(--surface-2);
  border: 1px solid var(--border-strong);
  font-size: 0.75rem;
  font-weight: 700;
}
</style>
