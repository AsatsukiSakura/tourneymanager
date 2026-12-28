<script setup lang="ts">
import type { ApiId } from '@/api'
import type {
  BrFlowPreset,
  BrGameView,
  BrMapSource,
  BrOverviewView,
  BrRoomDetailView,
  BrScoringFormula,
} from '@/api/types'
import { computed, reactive, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { ElMessage, ElMessageBox } from 'element-plus'
import { battleRoyale as brApi } from '@/api'
import { useAsync } from '@/composables/useAsync'
import { confirmAction, toastError, useConsole } from '@/components/console/consoleContext'
import {
  BR_FLOW_PRESETS,
  BR_GAME_STATUS_KIND,
  BR_PLAYER_STATUS_KIND,
  BR_ROOM_STATUS_KIND,
  BR_SCORING_FORMULAS,
  brFormulaLabel,
  brGameStatusLabel,
  brPlayerStatusLabel,
  brPresetLabel,
  brRoomStatusLabel,
} from '@/utils/labels'
import SectionHeading from '@/components/SectionHeading.vue'
import StatusStamp from '@/components/StatusStamp.vue'
import TmButton from '@/components/TmButton.vue'
import TmIcon from '@/components/TmIcon.vue'
import ErrorState from '@/components/ErrorState.vue'
import LoadingSkeleton from '@/components/LoadingSkeleton.vue'
import ConsoleNotice from '@/components/console/ConsoleNotice.vue'

const { t: tr } = useI18n()
const c = useConsole()
const tid = computed(() => c.id.value)
const enabled = computed(() => c.isBattleRoyale.value)
const canWrite = computed(() => (c.can('bracket') || c.can('match')) && !c.isArchived.value)
const canConfig = computed(() => c.can('bracket') && !c.isArchived.value)

const overviewReq = useAsync((id: ApiId, signal: AbortSignal) => brApi.overview(id, { signal }))
const roomReq = useAsync((args: { tid: ApiId; roomId: ApiId }, signal: AbortSignal) =>
  brApi.roomDetail(args.tid, args.roomId, { signal }))

const overview = computed<BrOverviewView | null>(() => overviewReq.data.value)
const room = computed<BrRoomDetailView | null>(() => roomReq.data.value)
const activeRoomId = ref<number | null>(null)
const showFlowTable = ref(false)
const busy = ref('')

const cfgForm = reactive({
  scoringFormula: 'MP5_2026' as BrScoringFormula,
  flowPreset: 'SUMMER_2026' as BrFlowPreset,
  ensureFixedMapPerRound: true,
  finaleFixedMapLast: true,
  bonusMultiplier: 1.5,
  ezMultiplier: 1.5,
  maxPp: 6000,
  maxStarRating: 6.5,
  lotteryMinRound: 3,
})

const newRoom = reactive({ code: '', name: '', ppBandLabel: '' })
const newMap = reactive({
  source: 'HOST_FIXED' as BrMapSource,
  ownerEntrantId: undefined as number | undefined,
  beatmapId: undefined as number | undefined,
  artist: '',
  title: '',
  version: '',
  fixedMod: 'NM',
  bonusMod: 'HD',
  forcedMod: '',
  isFinale: false,
})
const scoreDrafts = reactive<Record<number, { rawScore: number; playedMods: string; disconnected: boolean }>>({})

async function loadOverview() {
  if (!tid.value || !enabled.value) return
  await overviewReq.run(tid.value)
  const ov = overviewReq.data.value
  if (ov) {
    Object.assign(cfgForm, {
      scoringFormula: ov.config.scoringFormula,
      flowPreset: ov.config.flowPreset,
      ensureFixedMapPerRound: ov.config.ensureFixedMapPerRound,
      finaleFixedMapLast: ov.config.finaleFixedMapLast,
      bonusMultiplier: Number(ov.config.bonusMultiplier),
      ezMultiplier: Number(ov.config.ezMultiplier),
      maxPp: ov.config.maxPp,
      maxStarRating: Number(ov.config.maxStarRating),
      lotteryMinRound: ov.config.lotteryMinRound,
    })
    if (ov.rooms.length) {
      if (!activeRoomId.value || !ov.rooms.some((r) => r.id === activeRoomId.value)) {
        activeRoomId.value = ov.rooms[0].id
      }
      await roomReq.run({ tid: tid.value, roomId: activeRoomId.value })
    } else {
      activeRoomId.value = null
    }
  }
}

async function selectRoom(roomId: number) {
  activeRoomId.value = roomId
  await roomReq.run({ tid: tid.value, roomId })
}

watch([tid, enabled], loadOverview, { immediate: true })

const pendingGame = computed<BrGameView | null>(() =>
  (room.value?.games || []).find((g) => g.status === 'PENDING') || null)

const aliveStandings = computed(() =>
  (room.value?.standings || []).filter((x) => x.status === 'ALIVE'))

watch(
  [pendingGame, () => room.value?.standings],
  ([g, standings]) => {
    if (!g || !standings) return
    for (const p of standings) {
      if (p.status !== 'ALIVE') continue
      if (!scoreDrafts[p.entrantId]) {
        scoreDrafts[p.entrantId] = { rawScore: 0, playedMods: 'NF', disconnected: false }
      }
    }
  },
  { immediate: true },
)

const flowRows = computed(() => {
  const table = overview.value?.flowTable || {}
  return Object.entries(table).sort((a, b) => Number(a[0]) - Number(b[0]))
})

async function saveConfig() {
  busy.value = 'config'
  try {
    await brApi.updateConfig(tid.value, { ...cfgForm })
    ElMessage.success(tr('br.console.configSaved'))
    await loadOverview()
  } catch (e) {
    toastError(e)
  } finally {
    busy.value = ''
  }
}

async function createRoom() {
  if (!newRoom.code.trim() || !newRoom.name.trim()) return
  busy.value = 'createRoom'
  try {
    const created = await brApi.createRoom(tid.value, {
      code: newRoom.code.trim(),
      name: newRoom.name.trim(),
      ppBandLabel: newRoom.ppBandLabel.trim(),
      fixedMapsPublished: true,
    })
    newRoom.code = ''
    newRoom.name = ''
    newRoom.ppBandLabel = ''
    activeRoomId.value = created.summary.id
    ElMessage.success(tr('br.console.roomCreated'))
    await loadOverview()
  } catch (e) {
    toastError(e)
  } finally {
    busy.value = ''
  }
}

async function autoAssign() {
  const ok = await confirmAction(tr('br.console.autoAssignConfirm'), tr('br.console.autoAssignBtn'))
  if (!ok) return
  busy.value = 'autoAssign'
  try {
    await brApi.autoAssign(tid.value, { maxPlayersPerRoom: 12 })
    ElMessage.success(tr('br.console.autoAssigned'))
    await loadOverview()
  } catch (e) {
    toastError(e)
  } finally {
    busy.value = ''
  }
}

async function toggleLockPicks() {
  if (!room.value) return
  busy.value = 'lock'
  try {
    roomReq.data.value = await brApi.updateRoom(tid.value, room.value.summary.id, {
      selfPicksLocked: !room.value.summary.selfPicksLocked,
    })
  } catch (e) {
    toastError(e)
  } finally {
    busy.value = ''
  }
}

async function togglePublishFixed() {
  if (!room.value) return
  busy.value = 'publish'
  try {
    roomReq.data.value = await brApi.updateRoom(tid.value, room.value.summary.id, {
      fixedMapsPublished: !room.value.summary.fixedMapsPublished,
    })
  } catch (e) {
    toastError(e)
  } finally {
    busy.value = ''
  }
}

async function addMap() {
  if (!room.value || !newMap.beatmapId) return
  busy.value = 'addMap'
  try {
    roomReq.data.value = await brApi.addMap(tid.value, room.value.summary.id, {
      source: newMap.source,
      ownerEntrantId: newMap.source === 'SELF_PICK' ? newMap.ownerEntrantId ?? null : null,
      beatmapId: Math.trunc(newMap.beatmapId),
      artist: newMap.artist.trim() || undefined,
      title: newMap.title.trim() || undefined,
      version: newMap.version.trim() || undefined,
      fixedMod: newMap.fixedMod,
      bonusMod: newMap.bonusMod.trim() || 'NM',
      forcedMod: newMap.forcedMod.trim(),
      isFinale: newMap.source === 'HOST_FIXED' && newMap.isFinale,
      approved: true,
    })
    newMap.beatmapId = undefined
    newMap.artist = ''
    newMap.title = ''
    newMap.version = ''
    newMap.ownerEntrantId = undefined
    newMap.isFinale = false
    ElMessage.success(tr('br.console.mapAdded'))
  } catch (e) {
    toastError(e)
  } finally {
    busy.value = ''
  }
}

async function removeMap(mapId: number) {
  if (!room.value) return
  try {
    roomReq.data.value = await brApi.deleteMap(tid.value, room.value.summary.id, mapId)
  } catch (e) {
    toastError(e)
  }
}

async function editPp(entrantId: number, current: number | null) {
  if (!room.value) return
  const roomId = room.value.summary.id
  try {
    const { value } = await ElMessageBox.prompt(tr('br.console.editPp'), 'PP', {
      inputValue: current?.toString() ?? '',
      inputPattern: /^[0-9]{1,8}(?:[.][0-9]{1,2})?$/,
      inputErrorMessage: '0 – 99999999.99',
    })
    const updated = await brApi.updatePlayer(tid.value, roomId, entrantId, { ppSnapshot: Number(value) })
    if (room.value?.summary.id === roomId) roomReq.data.value = updated
  } catch (e) {
    if (e !== 'cancel' && e !== 'close') toastError(e)
  }
}

async function toggleCheckIn(entrantId: number, checkedIn: boolean) {
  if (!room.value) return
  try {
    roomReq.data.value = await brApi.updatePlayer(tid.value, room.value.summary.id, entrantId, { checkedIn })
  } catch (e) {
    toastError(e)
  }
}

async function startRoom() {
  if (!room.value) return
  const ok = await confirmAction(tr('br.console.startConfirm'), tr('br.console.startBtn'))
  if (!ok) return
  busy.value = 'start'
  try {
    roomReq.data.value = await brApi.startRoom(tid.value, room.value.summary.id)
    ElMessage.success(tr('br.console.started'))
    await overviewReq.run(tid.value)
  } catch (e) {
    toastError(e)
  } finally {
    busy.value = ''
  }
}

async function drawNext() {
  if (!room.value) return
  busy.value = 'draw'
  try {
    roomReq.data.value = await brApi.drawNext(tid.value, room.value.summary.id)
    ElMessage.success(tr('br.console.drawn'))
  } catch (e) {
    toastError(e)
  } finally {
    busy.value = ''
  }
}

async function submitScores() {
  if (!room.value || !pendingGame.value) return
  busy.value = 'scores'
  try {
    const scores = aliveStandings.value.map((p) => ({
      entrantId: p.entrantId,
      rawScore: Number(scoreDrafts[p.entrantId]?.rawScore || 0),
      playedMods: scoreDrafts[p.entrantId]?.playedMods || 'NF',
      disconnected: Boolean(scoreDrafts[p.entrantId]?.disconnected),
    }))
    roomReq.data.value = await brApi.saveScores(tid.value, room.value.summary.id, pendingGame.value.id, { scores })
    ElMessage.success(tr('br.console.scoresSaved'))
  } catch (e) {
    toastError(e)
  } finally {
    busy.value = ''
  }
}

async function advanceRound() {
  if (!room.value) return
  const ok = await confirmAction(tr('br.console.advanceConfirm'), tr('br.console.advanceBtn'))
  if (!ok) return
  busy.value = 'advance'
  try {
    roomReq.data.value = await brApi.advanceRound(tid.value, room.value.summary.id)
    ElMessage.success(tr('br.console.advanced'))
    await overviewReq.run(tid.value)
  } catch (e) {
    toastError(e)
  } finally {
    busy.value = ''
  }
}

async function resetRoom() {
  if (!room.value) return
  const ok = await confirmAction(tr('br.console.resetConfirm'), tr('br.console.resetBtn'), { type: 'warning' })
  if (!ok) return
  busy.value = 'reset'
  try {
    roomReq.data.value = await brApi.resetRoom(tid.value, room.value.summary.id)
    ElMessage.success(tr('br.console.resetDone'))
    await overviewReq.run(tid.value)
  } catch (e) {
    toastError(e)
  } finally {
    busy.value = ''
  }
}

function fmtPts(v: number | null | undefined) {
  return v == null ? '0.00' : Number(v).toFixed(2)
}

function fmtZ(v: number | null | undefined) {
  if (v == null) return '0.00'
  const n = Number(v)
  return n > 0 ? `+${n.toFixed(2)}` : n.toFixed(2)
}
</script>

<template>
  <div class="sb">
    <SectionHeading
      :index="c.sectionIndex('console-battle-royale', '03')"
      :eyebrow="tr('br.console.eyebrow')"
      :title="tr('br.console.title')"
      :description="tr('br.console.desc')"
    >
      <template #actions>
        <TmButton size="sm" variant="secondary" :to="{ name: 'tournament-battle-royale', params: { id: tid } }" icon-right="external">
          {{ tr('br.console.viewPublic') }}
        </TmButton>
        <TmButton size="sm" icon-left="refresh" :loading="overviewReq.loading.value" @click="loadOverview">
          {{ tr('common.refresh') }}
        </TmButton>
      </template>
    </SectionHeading>

    <ConsoleNotice v-if="!enabled" tone="info" :title="tr('br.disabledTitle')">
      {{ tr('br.disabledDesc') }}
    </ConsoleNotice>

    <template v-else>
      <LoadingSkeleton v-if="overviewReq.loading.value && !overview" variant="block" :height="220" />
      <ErrorState v-else-if="overviewReq.error.value && !overview" :error="overviewReq.error.value" :title="tr('br.loadError')" @retry="loadOverview" />

      <template v-else-if="overview">
        <!-- Summary Strip -->
        <div v-if="room" class="sb__summary">
          <div class="sb__fig">
            <span class="tm-eyebrow">STATUS</span>
            <StatusStamp :kind="BR_ROOM_STATUS_KIND[room.summary.status] || 'neutral'" :label="brRoomStatusLabel(room.summary.status, tr)" size="sm" />
          </div>
          <div class="sb__fig">
            <span class="tm-eyebrow">{{ tr('br.currentRoundLabel') }}</span>
            <strong class="tm-num">R{{ room.summary.currentRound }} / {{ room.summary.totalRounds || room.roundPlans.length }}</strong>
          </div>
          <div class="sb__fig">
            <span class="tm-eyebrow">{{ tr('br.statGames') }}</span>
            <strong class="tm-num">{{ room.summary.completedGames }} / {{ room.summary.totalPlannedGames }}</strong>
          </div>
          <div class="sb__fig">
            <span class="tm-eyebrow">{{ tr('br.statHidden') }}</span>
            <strong class="tm-num">{{ room.summary.hiddenSelfPickCount }}</strong>
          </div>
        </div>

        <!-- Config Panel -->
        <section class="panel panel--pad sb__card">
          <div class="sb__card-head">
            <h2 class="tm-h3">{{ tr('br.console.configTitle') }}</h2>
            <div class="cluster">
              <TmButton variant="ghost" size="sm" @click="showFlowTable = !showFlowTable">
                {{ showFlowTable ? tr('br.console.hideFlowTable') : tr('br.console.showFlowTable') }}
              </TmButton>
              <TmButton v-if="canConfig" variant="primary" size="sm" :loading="busy === 'config'" @click="saveConfig">
                {{ tr('common.save') }}
              </TmButton>
            </div>
          </div>
          <div class="sb__cfg-grid">
            <label class="sb__field">
              <span class="tm-eyebrow">{{ tr('br.console.formula') }}</span>
              <el-select v-model="cfgForm.scoringFormula" :disabled="!canConfig" :teleported="true" class="sb__ep-full">
                <el-option v-for="f in BR_SCORING_FORMULAS" :key="f" :value="f" :label="brFormulaLabel(f, tr)" />
              </el-select>
            </label>
            <label class="sb__field">
              <span class="tm-eyebrow">{{ tr('br.console.preset') }}</span>
              <el-select v-model="cfgForm.flowPreset" :disabled="!canConfig" :teleported="true" class="sb__ep-full">
                <el-option v-for="p in BR_FLOW_PRESETS" :key="p" :value="p" :label="brPresetLabel(p, tr)" />
              </el-select>
            </label>
            <label class="sb__field">
              <span class="tm-eyebrow">{{ tr('br.console.bonusMult') }}</span>
              <el-input-number v-model="cfgForm.bonusMultiplier" :step="0.1" :precision="2" :min="1" :max="5" :disabled="!canConfig" class="sb__ep-full" />
            </label>
            <label class="sb__field">
              <span class="tm-eyebrow">{{ tr('br.console.ezMult') }}</span>
              <el-input-number v-model="cfgForm.ezMultiplier" :step="0.1" :precision="2" :min="1" :max="5" :disabled="!canConfig" class="sb__ep-full" />
            </label>
            <label class="sb__field">
              <span class="tm-eyebrow">{{ tr('br.console.maxPp') }}</span>
              <el-input-number v-model="cfgForm.maxPp" :min="100" :max="50000" :step="100" :disabled="!canConfig" class="sb__ep-full" />
            </label>
            <label class="sb__field">
              <span class="tm-eyebrow">{{ tr('br.console.lotteryMinRound') }}</span>
              <el-input-number v-model="cfgForm.lotteryMinRound" :min="1" :max="10" :disabled="!canConfig" class="sb__ep-full" />
            </label>
          </div>
          <div class="sb__toggles">
            <el-checkbox v-model="cfgForm.ensureFixedMapPerRound" :disabled="!canConfig">{{ tr('br.console.ensureFixed') }}</el-checkbox>
            <el-checkbox v-model="cfgForm.finaleFixedMapLast" :disabled="!canConfig">{{ tr('br.console.finaleLast') }}</el-checkbox>
          </div>

          <div v-if="showFlowTable" class="data-table-wrap sb__flowtable">
            <table class="tm-table">
              <thead>
                <tr>
                  <th>N</th>
                  <th>R1</th>
                  <th>R2</th>
                  <th>R3</th>
                  <th>R4</th>
                  <th>R5</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="[n, plans] in flowRows" :key="n">
                  <td class="tm-num"><strong>{{ n }}</strong></td>
                  <td v-for="i in 5" :key="i" class="tm-num tm-xs">
                    <span v-if="plans[i - 1]" class="sb__flowcell">
                      <template v-if="plans[i - 1].finalRound">{{ plans[i - 1].fromCount }}→<TmIcon name="trophy" :size="13" class="sb__trophy" /></template>
                      <template v-else>{{ plans[i - 1].fromCount }}→{{ plans[i - 1].toCount }}</template>
                      ({{ plans[i - 1].gamesCount }}g)
                    </span>
                    <span v-else class="tm-muted">—</span>
                  </td>
                </tr>
              </tbody>
            </table>
          </div>
        </section>

        <!-- Rooms Switcher + Create -->
        <section class="panel panel--pad sb__card">
          <div class="sb__card-head">
            <h2 class="tm-h3">{{ tr('br.console.roomsTitle') }}</h2>
            <div class="cluster">
              <TmButton v-if="canConfig" variant="secondary" size="sm" icon-left="shuffle" :loading="busy === 'autoAssign'" @click="autoAssign">
                {{ tr('br.console.autoAssignBtn') }}
              </TmButton>
            </div>
          </div>
          <div class="sb__roomtabs scroll-tabs">
            <button
              v-for="r in overview.rooms"
              :key="r.id"
              type="button"
              class="sb__roomtab"
              :class="{ 'is-active': r.id === activeRoomId }"
              @click="selectRoom(r.id)"
            >
              <strong class="tm-num sb__roomcode">{{ r.code }}</strong>
              <span>{{ r.name }}</span>
              <StatusStamp :kind="BR_ROOM_STATUS_KIND[r.status] || 'neutral'" :label="brRoomStatusLabel(r.status, tr)" size="sm" />
            </button>
          </div>
          <form v-if="canConfig" class="sb__inline-form" @submit.prevent="createRoom">
            <el-input v-model="newRoom.code" placeholder="Code (A/B/C)" class="sb__in-code" />
            <el-input v-model="newRoom.name" :placeholder="tr('br.console.roomNamePh')" class="sb__in-name" />
            <el-input v-model="newRoom.ppBandLabel" placeholder="5200-6000 PP" class="sb__in-band" />
            <TmButton type="submit" variant="primary" size="sm" icon-left="plus" :loading="busy === 'createRoom'">
              {{ tr('br.console.createRoomBtn') }}
            </TmButton>
          </form>
        </section>

        <!-- Active Room Console -->
        <template v-if="room">
          <section class="panel panel--pad sb__card">
            <div class="sb__card-head">
              <div class="cluster">
                <h2 class="tm-h3">{{ room.summary.code }} · {{ room.summary.name }}</h2>
                <StatusStamp :kind="BR_ROOM_STATUS_KIND[room.summary.status] || 'neutral'" :label="brRoomStatusLabel(room.summary.status, tr)" size="sm" />
                <span class="tm-xs tm-num tm-muted">
                  R{{ room.summary.currentRound }}/{{ room.summary.totalRounds || room.roundPlans.length }} · {{ room.summary.completedGames }}/{{ room.summary.totalPlannedGames }}
                </span>
              </div>
              <div class="cluster">
                <TmButton v-if="canConfig" variant="secondary" size="sm" :loading="busy === 'publish'" @click="togglePublishFixed">
                  {{ room.summary.fixedMapsPublished ? tr('br.console.fixedPublished') : tr('br.console.publishFixed') }}
                </TmButton>
                <TmButton v-if="canConfig" variant="secondary" size="sm" :loading="busy === 'lock'" @click="toggleLockPicks">
                  {{ room.summary.selfPicksLocked ? tr('br.console.picksLocked') : tr('br.console.lockPicks') }}
                </TmButton>
                <TmButton v-if="canWrite && room.summary.status === 'SETUP'" variant="signal" size="sm" icon-right="arrowRight" :loading="busy === 'start'" @click="startRoom">
                  {{ tr('br.console.startBtn') }}
                </TmButton>
                <TmButton v-if="canWrite && room.summary.status === 'LIVE' && !pendingGame" variant="signal" size="sm" icon-left="shuffle" :loading="busy === 'draw'" @click="drawNext">
                  {{ tr('br.console.drawBtn') }}
                </TmButton>
                <TmButton v-if="canWrite && room.summary.status === 'LIVE' && !pendingGame" variant="primary" size="sm" :loading="busy === 'advance'" @click="advanceRound">
                  {{ tr('br.console.advanceBtn') }}
                </TmButton>
                <TmButton v-if="canConfig && room.summary.status !== 'SETUP'" variant="danger" size="sm" :loading="busy === 'reset'" @click="resetRoom">
                  {{ tr('br.console.resetBtn') }}
                </TmButton>
              </div>
            </div>

            <!-- Pending Game Referee Scoring Form -->
            <div v-if="pendingGame && canWrite" class="sb__live-desk">
              <div class="sb__live-head">
                <div class="cluster">
                  <StatusStamp kind="live" :label="`G${pendingGame.gameIndex}`" size="sm" />
                  <strong class="break-anywhere">{{ pendingGame.mapArtist }} - {{ pendingGame.mapTitle }} [{{ pendingGame.mapVersion }}]</strong>
                  <span class="tm-num tm-xs tm-muted">{{ pendingGame.fixedMod }} / +{{ pendingGame.bonusMod }}</span>
                </div>
                <TmButton variant="primary" size="sm" :loading="busy === 'scores'" @click="submitScores">
                  {{ tr('br.console.saveScoresBtn') }}
                </TmButton>
              </div>
              <div class="data-table-wrap">
                <table class="tm-table">
                  <thead>
                    <tr>
                      <th>{{ tr('br.colPlayer') }}</th>
                      <th>Score v2</th>
                      <th>Mods</th>
                      <th>DC</th>
                    </tr>
                  </thead>
                  <tbody>
                    <tr v-for="p in aliveStandings" :key="p.entrantId">
                      <td><strong>{{ p.displayName }}</strong></td>
                      <td>
                        <el-input-number v-model="scoreDrafts[p.entrantId].rawScore" :controls="false" :min="0" class="sb__in-score" />
                      </td>
                      <td>
                        <el-input v-model="scoreDrafts[p.entrantId].playedMods" placeholder="NFHD / NFEZ" class="sb__in-mods" />
                      </td>
                      <td>
                        <el-checkbox v-model="scoreDrafts[p.entrantId].disconnected" />
                      </td>
                    </tr>
                  </tbody>
                </table>
              </div>
            </div>
          </section>

          <!-- Section A: Roster & Standings -->
          <section>
            <SectionHeading index="A" :eyebrow="tr('br.standingsEyebrow')" :title="tr('br.standingsTitle')" :level="3" />
            <div class="panel data-table-wrap">
              <table class="tm-table">
                <thead>
                  <tr>
                    <th>#</th>
                    <th>{{ tr('br.colPlayer') }}</th>
                    <th class="align-right">PP</th>
                    <th>{{ tr('br.console.checkIn') }}</th>
                    <th>{{ tr('common.status') }}</th>
                    <th class="align-right">{{ tr('br.colPoints') }}</th>
                    <th class="align-right">{{ tr('br.colZ') }}</th>
                    <th class="align-right">{{ tr('br.colLottery') }}</th>
                  </tr>
                </thead>
                <tbody>
                  <tr v-for="p in room.standings" :key="p.entrantId">
                    <td class="tm-num"><strong>{{ p.rank }}</strong></td>
                    <td>{{ p.displayName }}</td>
                    <td class="align-right tm-num tm-muted">
                      <el-button v-if="canConfig && room.summary.status === 'SETUP'" link type="primary"
                        :title="p.ppSource === 'LEGACY' ? tr('br.console.legacyPp') : tr('br.console.editPp')"
                        @click="editPp(p.entrantId, p.ppSnapshot)">
                        {{ p.ppSnapshot ?? tr('br.console.missingPp') }}
                      </el-button>
                      <span v-else>{{ p.ppSnapshot ?? '—' }}</span>
                    </td>
                    <td>
                      <el-checkbox
                        :model-value="p.checkedIn"
                        :disabled="!canConfig || room.summary.status !== 'SETUP'"
                        @change="toggleCheckIn(p.entrantId, Boolean($event))"
                      />
                    </td>
                    <td><StatusStamp :kind="BR_PLAYER_STATUS_KIND[p.status] || 'neutral'" :label="brPlayerStatusLabel(p.status, tr)" size="sm" /></td>
                    <td class="align-right tm-num"><strong>{{ fmtPts(p.totalPoints) }}</strong></td>
                    <td class="align-right tm-num tm-muted">{{ fmtZ(p.totalZScore) }}</td>
                    <td class="align-right tm-num">{{ p.lotteryEligible ? `${Number(p.lotteryWeightPercent).toFixed(2)}%` : '—' }}</td>
                  </tr>
                </tbody>
              </table>
            </div>
          </section>

          <!-- Section B: Full Staff Map Pool (includes hidden self-picks) -->
          <section>
            <SectionHeading
              index="B"
              :eyebrow="tr('br.console.mapPoolEyebrow')"
              :title="tr('br.console.mapPoolTitle')"
              :description="tr('br.console.mapPoolDesc')"
              :level="3"
            />
            <div class="panel panel--pad sb__card">
              <form v-if="canConfig" class="sb__inline-form" @submit.prevent="addMap">
                <el-select v-model="newMap.source" :teleported="true" class="sb__in-src">
                  <el-option value="HOST_FIXED" :label="tr('br.hostTag')" />
                  <el-option value="SELF_PICK" :label="tr('br.selfPickTag')" />
                </el-select>
                <el-select v-if="newMap.source === 'SELF_PICK'" v-model="newMap.ownerEntrantId" :placeholder="tr('br.colPlayer')" :teleported="true" class="sb__in-owner">
                  <el-option v-for="p in room.standings" :key="p.entrantId" :value="p.entrantId" :label="p.displayName" />
                </el-select>
                <el-input-number v-model="newMap.beatmapId" :controls="false" :min="1" placeholder="Beatmap ID" class="sb__in-bmid" />
                <el-input v-model="newMap.artist" :placeholder="tr('br.colArtist')" class="sb__in-meta" />
                <el-input v-model="newMap.title" :placeholder="tr('br.colTitle')" class="sb__in-meta" />
                <el-input v-model="newMap.version" :placeholder="tr('br.colDiff')" class="sb__in-diff" />
                <el-select v-model="newMap.fixedMod" :teleported="true" class="sb__in-fmod">
                  <el-option value="NM" label="NM" />
                  <el-option value="DT" label="DT" />
                  <el-option value="HT" label="HT" />
                </el-select>
                <el-input v-model="newMap.bonusMod" placeholder="Bonus" class="sb__in-bmod" />
                <el-checkbox v-if="newMap.source === 'HOST_FIXED'" v-model="newMap.isFinale">{{ tr('br.finaleTag') }}</el-checkbox>
                <TmButton type="submit" variant="primary" size="sm" icon-left="plus" :loading="busy === 'addMap'">{{ tr('common.add') }}</TmButton>
              </form>

              <div class="data-table-wrap">
                <table class="tm-table">
                  <thead>
                    <tr>
                      <th>{{ tr('br.console.colSource') }}</th>
                      <th>{{ tr('br.colTitle') }}</th>
                      <th>Mods</th>
                      <th>{{ tr('common.status') }}</th>
                      <th class="align-right">{{ tr('common.actions') }}</th>
                    </tr>
                  </thead>
                  <tbody>
                    <tr v-for="m in room.maps" :key="m.id">
                      <td>
                        <div class="cluster">
                          <StatusStamp :kind="m.source === 'HOST_FIXED' ? 'accent' : 'neutral'" :label="m.source === 'HOST_FIXED' ? tr('br.hostTag') : (m.ownerDisplayName || tr('br.selfPickTag'))" size="sm" />
                          <StatusStamp v-if="m.isFinale" kind="live" :label="tr('br.finaleTag')" size="sm" />
                        </div>
                      </td>
                      <td>
                        <strong class="break-anywhere">{{ m.artist }} - {{ m.title }}</strong>
                        <span class="tm-xs tm-muted"> [{{ m.version }}]</span>
                        <div v-if="m.ruleWarnings.length" class="tm-xs sb__warn">
                          <TmIcon name="alert" :size="12" /> {{ m.ruleWarnings.join(', ') }}
                        </div>
                      </td>
                      <td class="tm-num tm-xs">{{ m.fixedMod }} / {{ m.forcedMod ? `${m.forcedMod}!` : `+${m.bonusMod}` }}</td>
                      <td>
                        <StatusStamp v-if="m.playedGameIndex != null" kind="success" :label="`R${m.playedInRound} G${m.playedGameIndex}`" size="sm" />
                        <StatusStamp v-else :kind="m.revealed ? 'neutral' : 'warning'" :label="m.revealed ? tr('br.mapRevealed') : tr('br.mapHidden')" size="sm" />
                      </td>
                      <td class="align-right">
                        <TmButton v-if="canConfig && m.playedGameIndex == null" variant="ghost" size="sm" @click="removeMap(m.id)">
                          {{ tr('common.delete') }}
                        </TmButton>
                      </td>
                    </tr>
                  </tbody>
                </table>
              </div>
            </div>
          </section>

          <!-- Section C: Games History -->
          <section v-if="room.games.length">
            <SectionHeading index="C" :eyebrow="tr('br.gamesEyebrow')" :title="tr('br.gamesTitle')" :level="3" />
            <div class="panel data-table-wrap">
              <table class="tm-table">
                <thead>
                  <tr>
                    <th>R/G</th>
                    <th>{{ tr('br.colTitle') }}</th>
                    <th>Mods</th>
                    <th>{{ tr('common.status') }}</th>
                    <th class="align-right">{{ tr('br.console.colScored') }}</th>
                  </tr>
                </thead>
                <tbody>
                  <tr v-for="g in room.games" :key="g.id">
                    <td class="tm-num"><strong>R{{ g.roundNumber }} G{{ g.gameIndex }}</strong></td>
                    <td>{{ g.mapArtist }} - {{ g.mapTitle }} [{{ g.mapVersion }}]</td>
                    <td class="tm-num tm-xs">{{ g.fixedMod }} / +{{ g.bonusMod }}</td>
                    <td><StatusStamp :kind="BR_GAME_STATUS_KIND[g.status] || 'neutral'" :label="brGameStatusLabel(g.status, tr)" size="sm" /></td>
                    <td class="align-right tm-num">{{ g.scores.length }} / {{ g.aliveCount }}</td>
                  </tr>
                </tbody>
              </table>
            </div>
          </section>
        </template>
      </template>
    </template>
  </div>
</template>

<style scoped>
.sb {
  display: flex;
  flex-direction: column;
  gap: 20px;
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

.sb__card {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.sb__card-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
}

.sb__cfg-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(220px, 1fr));
  gap: 12px;
}

.sb__field {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.sb__ep-full {
  width: 100%;
}

.sb__toggles {
  display: flex;
  flex-wrap: wrap;
  gap: 16px;
}

.sb__flowtable {
  margin-top: 4px;
}

.sb__flowcell {
  display: inline-flex;
  align-items: center;
  gap: 3px;
}

.sb__trophy {
  color: var(--accent-text);
}

.sb__roomtabs {
  gap: 8px;
  padding-bottom: 2px;
}

.sb__roomtab {
  flex: none;
  display: inline-flex;
  align-items: center;
  gap: 8px;
  height: var(--h-control-md);
  padding: 0 12px;
  border: 1px solid var(--border-strong);
  border-radius: var(--radius-control);
  background: var(--surface);
  color: var(--text-secondary);
  font-size: 0.8125rem;
  font-weight: 500;
  white-space: nowrap;
  transition: border-color var(--dur-1) var(--ease-out), background-color var(--dur-1) var(--ease-out),
    color var(--dur-1) var(--ease-out);
}

.sb__roomtab:hover {
  border-color: var(--accent-border);
  color: var(--text);
}

.sb__roomtab.is-active {
  background: var(--surface-2);
  border-color: var(--border-strong);
  box-shadow: inset 0 -3px 0 var(--signal-strong);
  color: var(--text);
  font-weight: 700;
}

.sb__roomcode {
  color: var(--accent-text);
}

.sb__inline-form {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  align-items: center;
}

.sb__in-code { width: 120px; }
.sb__in-name { width: 220px; }
.sb__in-band { width: 150px; }
.sb__in-src { width: 128px; }
.sb__in-owner { width: 140px; }
.sb__in-bmid { width: 130px; }
.sb__in-meta { width: 160px; }
.sb__in-diff { width: 120px; }
.sb__in-fmod { width: 84px; }
.sb__in-bmod { width: 100px; }
.sb__in-score { width: 150px; }
.sb__in-mods { width: 128px; }

.sb__live-desk {
  padding: 16px;
  border: 1px solid var(--live-border);
  border-radius: var(--radius-panel);
  background: var(--surface-2);
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.sb__live-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
}

.sb__warn {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  color: var(--warning-text);
  margin-top: 4px;
}
</style>
