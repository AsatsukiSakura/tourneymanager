<script setup lang="ts">
import type { ApiId } from '@/api'
import type { BrGameView, BrMapView, BrRoomSummaryView } from '@/api/types'
import { computed, reactive, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { ElMessage } from 'element-plus'
import { battleRoyale as brApi } from '@/api'
import { useBrRoom } from '@/composables/useBrRoom'
import { useAsync } from '@/composables/useAsync'
import { useTournamentContext } from '@/composables/tournamentContext'
import { toastError } from '@/components/console/consoleContext'
import { formatDateTime } from '@/utils/format'
import {
  BR_GAME_STATUS_KIND,
  BR_PLAYER_STATUS_KIND,
  BR_ROOM_STATUS_KIND,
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
import EmptyState from '@/components/EmptyState.vue'
import ErrorState from '@/components/ErrorState.vue'
import LoadingSkeleton from '@/components/LoadingSkeleton.vue'

const { t: tr } = useI18n()
const ctx = useTournamentContext()
const tournament = computed(() => ctx?.detail.value || null)
const tid = computed(() => String(tournament.value?.id || ''))
const enabled = computed(() => tournament.value?.format === 'BATTLE_ROYALE')

const overviewReq = useAsync((id: ApiId, signal: AbortSignal) => brApi.overview(id, { signal }))
const { activeRoomId, roomReq, room, selectRoom, commitRoom } = useBrRoom(tid)

const overview = computed(() => overviewReq.data.value)
const rooms = computed<BrRoomSummaryView[]>(() => overview.value?.rooms || [])

async function loadOverview() {
  if (!tid.value || !enabled.value) return
  if (!(await overviewReq.run(tid.value)).ok) return
  const list = overviewReq.data.value?.rooms || []
  if (!list.length) {
    activeRoomId.value = null
    return
  }
  const preferred = overviewReq.data.value?.myRoomId
  if (!activeRoomId.value || !list.some((r) => r.id === activeRoomId.value)) {
    activeRoomId.value = preferred && list.some((r) => r.id === preferred) ? preferred : list[0].id
  }
  await roomReq.run({ tid: tid.value, roomId: activeRoomId.value })
}

function refreshAll() {
  loadOverview()
}

watch([tid, enabled], loadOverview, { immediate: true })

/* ----------------------------------------------------- self-pick form */
const pickForm = reactive({
  beatmapId: undefined as number | undefined,
  artist: '',
  title: '',
  version: '',
  fixedMod: 'NM',
  bonusMod: 'NM',
  starRating: undefined as number | undefined,
  totalLength: undefined as number | undefined,
  ar: undefined as number | undefined,
  cs: undefined as number | undefined,
})
const savingPick = ref(false)
const emptyPick = { ...pickForm }
watch(() => pickForm.beatmapId, () => {
  Object.assign(pickForm, { artist: '', title: '', version: '', starRating: undefined, totalLength: undefined, ar: undefined, cs: undefined })
}, { flush: 'sync' })
watch(activeRoomId, () => Object.assign(pickForm, emptyPick), { flush: 'sync' })

watch(
  () => room.value?.mySelfPick,
  (p) => {
    if (!p) { Object.assign(pickForm, emptyPick); return }
    pickForm.beatmapId = p.beatmapId
    pickForm.artist = p.artist
    pickForm.title = p.title
    pickForm.version = p.version
    pickForm.fixedMod = p.fixedMod || 'NM'
    pickForm.bonusMod = p.bonusMod || 'NM'
    pickForm.starRating = p.starRating ?? undefined
    pickForm.totalLength = p.totalLength ?? undefined
    pickForm.ar = p.ar ?? undefined
    pickForm.cs = p.cs ?? undefined
  },
  { immediate: true },
)

async function saveSelfPick() {
  if (!room.value?.canEditSelfPick || savingPick.value || !activeRoomId.value || !pickForm.beatmapId) return
  savingPick.value = true
  try {
    if (!await commitRoom(brApi.submitSelfPick(tid.value, activeRoomId.value, {
      beatmapId: Math.trunc(pickForm.beatmapId),
      artist: pickForm.artist.trim() || undefined,
      title: pickForm.title.trim() || undefined,
      version: pickForm.version.trim() || undefined,
      fixedMod: pickForm.fixedMod,
      bonusMod: pickForm.bonusMod.trim() || 'NM',
      starRating: pickForm.starRating ?? null,
      totalLength: pickForm.totalLength == null ? null : Math.trunc(pickForm.totalLength),
      ar: pickForm.ar ?? null,
      cs: pickForm.cs ?? null,
    }))) return
    ElMessage.success(tr('br.selfPickSaved'))
  } catch (e) {
    toastError(e)
  } finally {
    savingPick.value = false
  }
}

/* ----------------------------------------------------------- computed */
const currentRoundPlan = computed(() => {
  const r = room.value
  if (!r || !r.summary.currentRound) return null
  return r.roundPlans.find((p) => p.roundNumber === r.summary.currentRound) || null
})

const dangerCutlineCount = computed(() => {
  const p = currentRoundPlan.value
  if (!p || room.value?.summary.status !== 'LIVE') return 0
  return p.eliminateCount
})

const aliveRows = computed(() =>
  (room.value?.standings || []).filter((s) => s.status === 'ALIVE' || s.status === 'WINNER'))

function isInDangerZone(entrantId: number) {
  const cut = dangerCutlineCount.value
  if (cut <= 0) return false
  const list = aliveRows.value
  const idx = list.findIndex((x) => x.entrantId === entrantId)
  return idx >= 0 && idx >= list.length - cut
}

const hostMaps = computed<BrMapView[]>(() => (room.value?.maps || []).filter((m) => m.source === 'HOST_FIXED'))
const revealedSelfMaps = computed<BrMapView[]>(() => (room.value?.maps || []).filter((m) => m.source === 'SELF_PICK' && (m.revealed || m.playedGameIndex != null)))

const groupedGames = computed(() => {
  const map = new Map<number, BrGameView[]>()
  for (const g of room.value?.games || []) {
    const arr = map.get(g.roundNumber) || []
    arr.push(g)
    map.set(g.roundNumber, arr)
  }
  return [...map.entries()]
    .sort((a, b) => b[0] - a[0])
    .map(([roundNumber, list]) => ({ roundNumber, games: list }))
})

function fmtPts(v: number | null | undefined) {
  return v == null ? '0.00' : Number(v).toFixed(2)
}

function fmtZ(v: number | null | undefined) {
  if (v == null) return '0.00'
  const n = Number(v)
  return n > 0 ? `+${n.toFixed(2)}` : n.toFixed(2)
}

function fmtInt(v: number | null | undefined) {
  return v == null ? '0' : Number(v).toLocaleString('en-US')
}

function modLabel(fixed: string, bonus: string, forced: string) {
  const parts = []
  if (fixed && fixed !== 'NM') parts.push(fixed)
  if (forced) parts.push(`${forced}!`)
  else if (bonus && bonus !== 'NM') parts.push(`+${bonus}`)
  return parts.length ? parts.join(' ') : 'NM'
}
</script>

<template>
  <div class="br">
    <EmptyState
      v-if="!enabled"
      icon="target"
      :title="tr('br.disabledTitle')"
      :description="tr('br.disabledDesc')"
    >
      <template #action>
        <TmButton variant="ghost" :to="{ name: 'tournament-overview', params: { id: tid } }">
          {{ tr('coach.goToOverview') }}
        </TmButton>
      </template>
    </EmptyState>

    <LoadingSkeleton v-else-if="overviewReq.loading.value && !overview" :rows="6" />
    <ErrorState v-else-if="overviewReq.error.value && !overview" :error="overviewReq.error.value" :title="tr('br.loadError')" @retry="refreshAll" />

    <template v-else-if="overview">
      <!-- Broadcast Room Selector Bar -->
      <div class="br__roombar">
        <div class="br__tabs scroll-tabs">
          <button
            v-for="r in rooms"
            :key="r.id"
            type="button"
            class="br__roomtab"
            :class="{ 'is-active ticket': r.id === activeRoomId }"
            @click="selectRoom(r.id)"
          >
            <span class="br__roomcode tm-num">{{ r.code }}</span>
            <span class="br__roomname">{{ r.name }}</span>
            <StatusStamp :kind="BR_ROOM_STATUS_KIND[r.status] || 'neutral'" :label="brRoomStatusLabel(r.status, tr)" size="sm" />
          </button>
        </div>
        <div class="cluster">
          <TmButton v-if="ctx?.canConsole.value" variant="signal" size="sm" :to="{ name: 'console-battle-royale', params: { id: tid } }" icon-left="console">
            {{ tr('console.layout.navBattleRoyale') }}
          </TmButton>
          <TmButton variant="ghost" size="sm" icon-left="refresh" :loading="roomReq.loading.value || overviewReq.loading.value" @click="refreshAll">
            {{ tr('common.refresh') }}
          </TmButton>
        </div>
      </div>

      <EmptyState v-if="!rooms.length" icon="target" :title="tr('br.noRoomsTitle')" :description="tr('br.noRoomsDesc')" />

      <ErrorState v-else-if="roomReq.error.value" :error="roomReq.error.value" :title="tr('br.loadError')" @retry="refreshAll" />
      <LoadingSkeleton v-else-if="roomReq.loading.value && !room" :rows="5" />
      <template v-else-if="room">
        <!-- Broadcast Hero Plate -->
        <section class="br__hero ticket-lg">
          <div class="br__hero-top">
            <div class="cluster">
              <StatusStamp :kind="BR_ROOM_STATUS_KIND[room.summary.status] || 'neutral'" :label="brRoomStatusLabel(room.summary.status, tr)" size="lg" />
              <span class="br__pill">{{ brFormulaLabel(room.config.scoringFormula, tr) }}</span>
              <span class="br__pill">{{ brPresetLabel(room.config.flowPreset, tr) }}</span>
              <span v-if="room.summary.ppBandLabel" class="br__pill tm-num">{{ room.summary.ppBandLabel }}</span>
            </div>
            <span v-if="room.summary.scheduledAt" class="tm-xs tm-num br__hero-time">
              {{ formatDateTime(room.summary.scheduledAt) }} UTC+8
            </span>
          </div>

          <div class="br__hero-body">
            <div>
              <p class="tm-eyebrow br__hero-eyebrow">{{ tr('br.eyebrow') }} · {{ room.summary.code }}</p>
              <h2 class="br__hero-title">{{ room.summary.name }}</h2>
              <p class="br__hero-sub">
                {{ tr('br.multiplierHint', { bonus: room.config.bonusMultiplier, ez: room.config.ezMultiplier, maxPp: room.config.maxPp }) }}
              </p>
            </div>
            <div class="br__hero-right">
              <template v-if="room.summary.status === 'COMPLETED' && room.summary.winnerDisplayName">
                <span class="tm-eyebrow br__hero-eyebrow">{{ tr('br.championLabel') }}</span>
                <span class="br__champ">{{ room.summary.winnerDisplayName }}</span>
              </template>
              <template v-else>
                <span class="tm-eyebrow br__hero-eyebrow">{{ tr('br.currentRoundLabel') }}</span>
                <span class="br__round-big tm-num">
                  R{{ room.summary.currentRound }}<span>/ {{ room.summary.totalRounds || room.roundPlans.length }}</span>
                </span>
              </template>
            </div>
          </div>

          <dl class="br__stats">
            <div><dt>{{ tr('br.statAlive') }}</dt><dd class="tm-num">{{ room.summary.aliveCount }} / {{ room.summary.playerCount }}</dd></div>
            <div><dt>{{ tr('br.statGames') }}</dt><dd class="tm-num">{{ room.summary.completedGames }} / {{ room.summary.totalPlannedGames }}</dd></div>
            <div><dt>{{ tr('br.statPool') }}</dt><dd class="tm-num">{{ room.summary.fixedMapCount }} + {{ room.summary.selfPickCount }}</dd></div>
            <div><dt>{{ tr('br.statHidden') }}</dt><dd class="tm-num">{{ room.summary.hiddenSelfPickCount }}</dd></div>
          </dl>
        </section>

        <!-- Participant Self-Pick Card (only visible to assigned players) -->
        <section v-if="room.canEditSelfPick || room.mySelfPick" class="panel panel--pad br__selfpick">
          <div class="br__sp-head">
            <div>
              <p class="tm-eyebrow">{{ tr('br.myPickEyebrow') }}</p>
              <h3 class="br__sp-title">{{ tr('br.myPickTitle') }}</h3>
              <p class="tm-xs tm-muted">{{ tr('br.myPickDesc') }}</p>
            </div>
            <StatusStamp v-if="room.mySelfPick" :kind="room.mySelfPick.revealed ? 'success' : 'accent'" :label="room.mySelfPick.revealed ? tr('br.mapRevealed') : tr('br.mapHidden')" size="sm" />
          </div>

          <form v-if="room.canEditSelfPick" class="br__sp-form" @submit.prevent="saveSelfPick">
            <label class="br__field">
              <span class="tm-eyebrow">Beatmap ID</span>
              <el-input-number v-model="pickForm.beatmapId" :controls="false" :min="1" class="br__ep-full" />
            </label>
            <label class="br__field">
              <span class="tm-eyebrow">{{ tr('br.colArtist') }}</span>
              <el-input v-model="pickForm.artist" />
            </label>
            <label class="br__field">
              <span class="tm-eyebrow">{{ tr('br.colTitle') }}</span>
              <el-input v-model="pickForm.title" />
            </label>
            <label class="br__field">
              <span class="tm-eyebrow">{{ tr('br.colDiff') }}</span>
              <el-input v-model="pickForm.version" />
            </label>
            <label class="br__field">
              <span class="tm-eyebrow">{{ tr('br.fixedMod') }}</span>
              <el-select v-model="pickForm.fixedMod" :teleported="true" class="br__ep-full">
                <el-option value="NM" label="NM" />
                <el-option value="DT" label="DT" />
                <el-option value="HT" label="HT" />
              </el-select>
            </label>
            <label class="br__field">
              <span class="tm-eyebrow">{{ tr('br.bonusMod') }}</span>
              <el-input v-model="pickForm.bonusMod" placeholder="NM / HD / HR / EZ / EZHD" />
            </label>
            <label class="br__field">
              <span class="tm-eyebrow">SR</span>
              <el-input-number v-model="pickForm.starRating" :controls="false" :precision="2" :min="0" :max="15" class="br__ep-full" />
            </label>
            <label class="br__field">
              <span class="tm-eyebrow">AR</span>
              <el-input-number v-model="pickForm.ar" :controls="false" :precision="1" :min="0" :max="12" class="br__ep-full" />
            </label>
            <label class="br__field">
              <span class="tm-eyebrow">CS</span>
              <el-input-number v-model="pickForm.cs" :controls="false" :precision="1" :min="0" :max="10" class="br__ep-full" />
            </label>
            <label class="br__field">
              <span class="tm-eyebrow">{{ tr('br.lengthSec') }}</span>
              <el-input-number v-model="pickForm.totalLength" :controls="false" :min="1" class="br__ep-full" />
            </label>
            <div class="br__sp-actions">
              <TmButton type="submit" variant="primary" size="sm" :loading="savingPick">{{ tr('br.saveSelfPick') }}</TmButton>
            </div>
          </form>

          <div v-else-if="room.mySelfPick" class="br__sp-summary">
            <strong>{{ room.mySelfPick.artist }} - {{ room.mySelfPick.title }} [{{ room.mySelfPick.version }}]</strong>
            <span class="tm-num tm-xs tm-muted">{{ modLabel(room.mySelfPick.fixedMod, room.mySelfPick.bonusMod, room.mySelfPick.forcedMod) }}</span>
          </div>
          <p v-if="room.mySelfPick?.ruleWarnings?.length" class="tm-xs br__warn">
            <TmIcon name="alert" :size="14" /> {{ tr('br.warningsPrefix') }} {{ room.mySelfPick.ruleWarnings.map(code => tr('errors.codes.' + code)).join(', ') }}
          </p>
        </section>

        <!-- Section 01: Shrink Flow Stepper -->
        <section v-if="room.roundPlans.length">
          <SectionHeading
            index="01"
            :eyebrow="tr('br.flowEyebrow')"
            :title="tr('br.flowTitle')"
            :description="tr('br.flowDesc', { n: room.summary.startingPlayerCount || room.summary.playerCount })"
          />
          <div class="br__flow">
            <div
              v-for="rp in room.roundPlans"
              :key="rp.roundNumber"
              class="panel br__step"
              :class="{
                'is-current': room.summary.status === 'LIVE' && rp.roundNumber === room.summary.currentRound,
                'is-done': room.summary.status === 'COMPLETED' || room.summary.currentRound > rp.roundNumber,
                'is-final': rp.finalRound,
              }"
            >
              <div class="br__step-head">
                <span class="tm-eyebrow tm-num">R{{ rp.roundNumber }}</span>
                <span class="tm-xs tm-num tm-muted">{{ rp.gamesCount }} {{ tr('br.gamesUnit') }}</span>
              </div>
              <div class="br__step-shrink tm-num">
                <template v-if="rp.finalRound">{{ rp.fromCount }} → <TmIcon name="trophy" :size="18" class="br__trophy" /></template>
                <template v-else>{{ rp.fromCount }} → {{ rp.toCount }}</template>
              </div>
              <p class="tm-xs tm-muted">
                {{ rp.finalRound ? tr('br.finalRoundLabel') : tr('br.elimLabel', { count: rp.eliminateCount }) }}
              </p>
            </div>
          </div>
        </section>

        <!-- Section 02: Standings & Lottery Weights -->
        <section>
          <SectionHeading
            index="02"
            :eyebrow="tr('br.standingsEyebrow')"
            :title="tr('br.standingsTitle')"
            :description="tr('br.standingsDesc', { round: room.config.lotteryMinRound })"
          />
          <div class="panel data-table-wrap">
            <table class="tm-table">
              <thead>
                <tr>
                  <th>#</th>
                  <th>{{ tr('br.colPlayer') }}</th>
                  <th class="align-right">PP</th>
                  <th>{{ tr('common.status') }}</th>
                  <th class="align-right">{{ tr('br.colPoints') }}</th>
                  <th class="align-right">{{ tr('br.colZ') }}</th>
                  <th class="align-center">{{ tr('br.colRounds') }}</th>
                  <th class="align-right">{{ tr('br.colLottery') }}</th>
                </tr>
              </thead>
              <tbody>
                <tr
                  v-for="p in room.standings"
                  :key="p.entrantId"
                  class="br__row"
                  :class="{
                    'is-winner': p.status === 'WINNER',
                    'is-danger': isInDangerZone(p.entrantId),
                    'is-elim': p.status === 'ELIMINATED' || p.status === 'NO_SHOW',
                  }"
                >
                  <td class="tm-num"><strong>{{ p.rank }}</strong></td>
                  <td>
                    <span class="br__pname">{{ p.displayName }}</span>
                    <StatusStamp v-if="isInDangerZone(p.entrantId)" kind="danger" :label="tr('br.dangerZone')" size="sm" class="br__danger-stamp" />
                  </td>
                  <td class="align-right tm-num tm-muted">{{ p.ppSnapshot != null ? Math.round(p.ppSnapshot) : '—' }}</td>
                  <td>
                    <StatusStamp :kind="BR_PLAYER_STATUS_KIND[p.status] || 'neutral'" :label="brPlayerStatusLabel(p.status, tr)" size="sm" />
                  </td>
                  <td class="align-right tm-num"><strong>{{ fmtPts(p.totalPoints) }}</strong></td>
                  <td class="align-right tm-num tm-muted">{{ fmtZ(p.totalZScore) }}</td>
                  <td class="align-center tm-num">{{ p.survivedRounds }}</td>
                  <td class="align-right tm-num">
                    <span v-if="p.lotteryEligible && room.summary.status === 'COMPLETED'" class="br__lottery">{{ Number(p.lotteryWeightPercent).toFixed(2) }}%</span>
                    <span v-else-if="p.lotteryEligible" class="tm-xs tm-muted">{{ tr('br.lotteryReady') }}</span>
                    <span v-else class="tm-muted">—</span>
                  </td>
                </tr>
              </tbody>
            </table>
          </div>
        </section>

        <!-- Section 03: Published Fixed Maps & Revealed Self-Picks -->
        <section>
          <SectionHeading
            index="03"
            :eyebrow="tr('br.poolEyebrow')"
            :title="tr('br.poolTitle')"
            :description="tr('br.poolDesc', { hidden: room.summary.hiddenSelfPickCount })"
          />
          <div class="br__pool-grid">
            <article class="panel br__pool-card">
              <header class="br__pool-head">
                <h3>{{ tr('br.hostFixedTitle') }}</h3>
                <span class="tm-xs tm-num tm-muted">{{ hostMaps.length }}</span>
              </header>
              <div v-if="!hostMaps.length" class="br__pool-empty tm-sm tm-muted">{{ tr('br.noFixedMaps') }}</div>
              <ul v-else class="br__maplist">
                <li v-for="m in hostMaps" :key="m.id" :class="{ 'is-played': m.playedGameIndex != null, 'is-finale': m.isFinale }">
                  <div class="br__mapmain">
                    <span class="br__modchip">{{ modLabel(m.fixedMod, m.bonusMod, m.forcedMod) }}</span>
                    <span class="br__mapname break-anywhere">{{ m.artist }} - {{ m.title }} [{{ m.version }}]</span>
                  </div>
                  <div class="cluster">
                    <StatusStamp v-if="m.isFinale" kind="live" :label="tr('br.finaleTag')" size="sm" />
                    <span v-if="m.playedGameIndex != null" class="tm-xs tm-num tm-muted">R{{ m.playedInRound }} G{{ m.playedGameIndex }}</span>
                  </div>
                </li>
              </ul>
            </article>

            <article class="panel br__pool-card">
              <header class="br__pool-head">
                <h3>{{ tr('br.selfPickTitle') }}</h3>
                <span class="tm-xs tm-num tm-muted">
                  {{ tr('br.revealedCount', { shown: revealedSelfMaps.length, hidden: room.summary.hiddenSelfPickCount }) }}
                </span>
              </header>
              <div v-if="!revealedSelfMaps.length && room.summary.hiddenSelfPickCount === 0" class="br__pool-empty tm-sm tm-muted">
                {{ tr('br.noSelfPicks') }}
              </div>
              <ul v-else class="br__maplist">
                <li v-for="m in revealedSelfMaps" :key="m.id" :class="{ 'is-played': m.playedGameIndex != null }">
                  <div class="br__mapmain">
                    <span class="br__modchip is-self">{{ modLabel(m.fixedMod, m.bonusMod, m.forcedMod) }}</span>
                    <span class="br__mapname break-anywhere">{{ m.artist }} - {{ m.title }} [{{ m.version }}]</span>
                  </div>
                  <div class="cluster">
                    <span class="tm-xs tm-muted">{{ m.ownerDisplayName }}</span>
                    <span v-if="m.playedGameIndex != null" class="tm-xs tm-num tm-muted">R{{ m.playedInRound }} G{{ m.playedGameIndex }}</span>
                    <StatusStamp v-else kind="accent" :label="tr('br.mapHidden')" size="sm" />
                  </div>
                </li>
                <li v-if="room.summary.hiddenSelfPickCount > 0" class="br__hidden-row">
                  <TmIcon name="lock" :size="15" />
                  <span class="tm-sm">{{ tr('br.hiddenMaskLabel', { count: room.summary.hiddenSelfPickCount }) }}</span>
                </li>
              </ul>
            </article>
          </div>
        </section>

        <!-- Section 04: Game-by-game Breakdown -->
        <section v-if="groupedGames.length">
          <SectionHeading
            index="04"
            :eyebrow="tr('br.gamesEyebrow')"
            :title="tr('br.gamesTitle')"
          />
          <div class="br__rounds">
            <div v-for="rg in groupedGames" :key="rg.roundNumber" class="br__round-block">
              <h3 class="br__round-title">{{ tr('br.roundHeading', { n: rg.roundNumber }) }}</h3>
              <div class="br__games">
                <article v-for="g in rg.games" :key="g.id" class="panel br__game" :class="{ 'is-finale': g.isFinale }">
                  <header class="br__game-head">
                    <div class="cluster">
                      <span class="br__gidx tm-num">G{{ g.gameIndex }}</span>
                      <span class="br__modchip" :class="{ 'is-self': g.mapSource === 'SELF_PICK' }">
                        {{ modLabel(g.fixedMod, g.bonusMod, g.forcedMod) }}
                      </span>
                      <strong class="break-anywhere">{{ g.mapArtist }} - {{ g.mapTitle }} [{{ g.mapVersion }}]</strong>
                      <StatusStamp v-if="g.isFinale" kind="live" :label="tr('br.finaleTag')" size="sm" />
                    </div>
                    <div class="cluster">
                      <span class="tm-xs tm-muted">{{ g.mapSource === 'SELF_PICK' ? g.mapOwnerName : tr('br.hostTag') }}</span>
                      <StatusStamp :kind="BR_GAME_STATUS_KIND[g.status] || 'neutral'" :label="brGameStatusLabel(g.status, tr)" size="sm" />
                    </div>
                  </header>
                  <div v-if="g.scores.length" class="data-table-wrap">
                    <table class="tm-table br__scoretable">
                      <thead>
                        <tr>
                          <th>#</th>
                          <th>{{ tr('br.colPlayer') }}</th>
                          <th>Mods</th>
                          <th class="align-right">{{ tr('br.colRawScore') }}</th>
                          <th class="align-right">{{ tr('br.colAdjScore') }}</th>
                          <th class="align-right">{{ tr('br.colPoints') }}</th>
                          <th class="align-right">{{ tr('br.colZ') }}</th>
                        </tr>
                      </thead>
                      <tbody>
                        <tr v-for="sc in g.scores" :key="sc.entrantId">
                          <td class="tm-num">{{ sc.rankPosition ?? '—' }}</td>
                          <td>{{ sc.displayName }}</td>
                          <td class="tm-num tm-xs">
                            {{ sc.playedMods || 'NM' }}
                            <span v-if="sc.bonusApplied" class="br__mult is-bonus">×{{ room.config.bonusMultiplier }}</span>
                            <span v-if="sc.ezApplied" class="br__mult is-ez">EZ×{{ room.config.ezMultiplier }}</span>
                          </td>
                          <td class="align-right tm-num tm-muted">{{ fmtInt(sc.rawScore) }}</td>
                          <td class="align-right tm-num"><strong>{{ fmtInt(sc.adjustedScore) }}</strong></td>
                          <td class="align-right tm-num">{{ fmtPts(sc.pointsAwarded) }}</td>
                          <td class="align-right tm-num tm-muted">{{ fmtZ(sc.zScore) }}</td>
                        </tr>
                      </tbody>
                    </table>
                  </div>
                  <div v-else class="br__pool-empty tm-sm tm-muted">{{ tr('br.awaitingScores') }}</div>
                </article>
              </div>
            </div>
          </div>
        </section>
      </template>
    </template>
  </div>
</template>

<style scoped>
.br {
  display: flex;
  flex-direction: column;
  gap: 28px;
}

.br__roombar {
  display: flex;
  justify-content: space-between;
  align-items: center;
  flex-wrap: wrap;
  gap: 12px;
}

.br__tabs {
  gap: 8px;
  padding-bottom: 2px;
}

.br__roomtab {
  flex: none;
  display: inline-flex;
  align-items: center;
  gap: 8px;
  height: var(--h-control-md);
  padding: 0 14px;
  border: 1px solid var(--border-strong);
  border-radius: var(--radius-control);
  background: var(--surface);
  color: var(--text-secondary);
  font-size: 0.875rem;
  font-weight: 500;
  white-space: nowrap;
  transition: border-color var(--dur-1) var(--ease-out), background-color var(--dur-1) var(--ease-out),
    color var(--dur-1) var(--ease-out);
}

.br__roomtab:hover {
  border-color: var(--accent-border);
  color: var(--text);
}

.br__roomtab.is-active {
  background: var(--surface-2);
  border-color: var(--border-strong);
  box-shadow: inset 0 -3px 0 var(--signal-strong);
  color: var(--text);
  font-weight: 700;
}

.br__roomcode {
  font-weight: 700;
  color: var(--accent-text);
}

.br__hero {
  background: var(--obs-surface);
  color: var(--obs-text);
  border: 1px solid var(--obs-line);
  padding: 24px 28px;
  display: flex;
  flex-direction: column;
  gap: 18px;
}

.br__hero-top {
  display: flex;
  justify-content: space-between;
  align-items: center;
  flex-wrap: wrap;
  gap: 12px;
}

.br__pill {
  padding: 4px 8px;
  border-radius: var(--radius-stamp);
  font-size: 0.75rem;
  font-weight: 600;
  background: rgba(243, 241, 234, 0.08);
  border: 1px solid var(--obs-line);
  color: var(--obs-text);
  font-family: var(--font-mono);
}

.br__hero-time {
  color: var(--obs-muted);
}

.br__hero-body {
  display: flex;
  justify-content: space-between;
  align-items: flex-end;
  gap: 16px;
  flex-wrap: wrap;
}

.br__hero-eyebrow {
  color: var(--obs-muted);
  margin-bottom: 4px;
}

.br__hero-title {
  font-family: var(--font-sans);
  font-size: clamp(1.375rem, 1rem + 1.4vw, 2rem);
  font-weight: 800;
  line-height: 1.15;
  color: var(--obs-text);
}

.br__hero-sub {
  font-size: 0.875rem;
  color: var(--obs-text);
  opacity: 0.82;
  margin-top: 6px;
}

.br__hero-right {
  display: flex;
  flex-direction: column;
  align-items: flex-end;
  gap: 2px;
}

.br__round-big {
  font-size: clamp(2rem, 1.6rem + 1.2vw, 2.5rem);
  font-weight: 700;
  line-height: 1;
  color: var(--obs-side-a);
}

.br__round-big span {
  font-size: 1.125rem;
  color: var(--obs-muted);
  margin-left: 4px;
}

.br__champ {
  font-size: 1.625rem;
  font-weight: 700;
  color: var(--obs-side-a);
}

.br__stats {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 12px;
  padding-top: 14px;
  border-top: 1px solid var(--obs-line);
}

.br__stats dt {
  font-family: var(--font-mono);
  font-size: 0.75rem;
  text-transform: uppercase;
  letter-spacing: 0.06em;
  color: var(--obs-muted);
}

.br__stats dd {
  margin-top: 4px;
  font-size: 1.125rem;
  font-weight: 700;
  color: var(--obs-text);
}

.br__selfpick {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.br__sp-head {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  gap: 12px;
}

.br__sp-title {
  margin-top: 2px;
  font-size: 1.0625rem;
}

.br__sp-form {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(160px, 1fr));
  gap: 12px;
  align-items: end;
}

.br__field {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.br__ep-full {
  width: 100%;
}

.br__sp-actions {
  display: flex;
  align-items: center;
  min-height: var(--h-control-sm);
}

.br__sp-summary {
  display: flex;
  align-items: center;
  gap: 10px;
}

.br__warn {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  color: var(--warning-text);
}

.br__flow {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(156px, 1fr));
  gap: 10px;
}

.br__step {
  padding: 14px 16px;
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.br__step.is-current {
  border-color: var(--accent-border);
  box-shadow: inset 3px 0 0 var(--accent);
}

.br__step.is-done {
  opacity: 0.72;
}

.br__step.is-final {
  border-color: var(--danger-border);
}

.br__step-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
}

.br__step-shrink {
  font-size: 1.25rem;
  font-weight: 700;
  display: inline-flex;
  align-items: center;
  gap: 6px;
}

.br__trophy {
  color: var(--accent-text);
}

.br__row.is-winner td:first-child {
  box-shadow: inset 3px 0 0 var(--success);
}

.br__row.is-danger td:first-child {
  box-shadow: inset 3px 0 0 var(--danger);
}

.br__row.is-elim {
  opacity: 0.62;
}

.br__pname {
  font-weight: 600;
}

.br__danger-stamp {
  margin-left: 8px;
}

.br__lottery {
  font-weight: 700;
  color: var(--accent-text);
}

.br__pool-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(380px, 1fr));
  gap: 18px;
}

.br__pool-card {
  overflow: hidden;
}

.br__pool-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 12px 16px;
  border-bottom: 1px solid var(--border);
  background: var(--surface-2);
}

.br__pool-head h3 {
  font-size: 0.875rem;
  font-weight: 700;
}

.br__pool-empty {
  padding: 20px 16px;
  text-align: center;
}

.br__maplist li {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 10px;
  padding: 10px 16px;
  border-bottom: 1px solid var(--border);
  font-size: 0.875rem;
}

.br__maplist li:last-child {
  border-bottom: 0;
}

.br__maplist li.is-played {
  opacity: 0.72;
}

.br__maplist li.is-finale {
  box-shadow: inset 3px 0 0 var(--danger);
}

.br__mapmain {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
}

.br__modchip {
  flex: none;
  padding: 2px 7px;
  border-radius: var(--radius-stamp);
  font-family: var(--font-mono);
  font-size: 0.75rem;
  font-weight: 700;
  background: var(--accent-subtle);
  color: var(--accent-text);
  border: 1px solid var(--accent-border);
}

.br__modchip.is-self {
  background: var(--surface-2);
  color: var(--text-secondary);
  border-color: var(--border-strong);
}

.br__hidden-row {
  justify-content: center;
  color: var(--text-muted);
  gap: 8px;
}

.br__rounds {
  display: flex;
  flex-direction: column;
  gap: 20px;
}

.br__round-title {
  margin-bottom: 10px;
  font-family: var(--font-mono);
  font-size: 0.8125rem;
  color: var(--text-muted);
  letter-spacing: 0.06em;
  text-transform: uppercase;
}

.br__games {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.br__game {
  overflow: hidden;
}

.br__game.is-finale {
  border-color: var(--danger-border);
}

.br__game-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
  padding: 10px 14px;
  border-bottom: 1px solid var(--border);
  background: var(--surface-2);
  font-size: 0.875rem;
}

.br__gidx {
  font-weight: 700;
  color: var(--accent-text);
}

.br__scoretable td,
.br__scoretable th {
  padding: 8px 12px;
  font-size: 0.8125rem;
}

.br__mult {
  display: inline-block;
  margin-left: 6px;
  padding: 1px 6px;
  border-radius: var(--radius-stamp);
  font-size: 0.75rem;
  font-weight: 700;
  line-height: 1.3;
}

.br__mult.is-bonus {
  background: var(--signal);
  color: var(--text-on-signal);
}

.br__mult.is-ez {
  background: var(--accent);
  color: var(--text-on-accent);
}

@media (max-width: 720px) {
  .br__stats {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }

  .br__pool-grid {
    grid-template-columns: 1fr;
  }
}
</style>
