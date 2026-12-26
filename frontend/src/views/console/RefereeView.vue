<script setup lang="ts">
import type { BanPick, BanPickPhase, GameStatus, MatchGame, MatchImportSummary, SlotView } from '@/api/types'
import type { MatchInput } from '@/api/inputs'
import type { ApiError } from '@/api/client'
import type { MatchDetail, MappoolView } from '@/api/types'
import { computed, reactive, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { useI18n } from 'vue-i18n'
import { ElMessage, ElMessageBox } from 'element-plus'
import { matches as matchesApi, stages as stagesApi, tournaments as tournamentsApi, toApiError } from '@/api'
import { useMediaQuery } from '@/composables/useMediaQuery'
import {
  OSU_BEATMAP_URL,
  OSU_MATCH_URL,
  banPickPhaseLabel,
  gameStatusLabel,
  groupSlotsByCategory,
  sortSlots,
} from '@/utils/labels'
import { formatDateTime, formatScore, formatSeed } from '@/utils/format'
import MatchSummaryHeader from '@/components/MatchSummaryHeader.vue'
import SectionHeading from '@/components/SectionHeading.vue'
import SlotTicket from '@/components/SlotTicket.vue'
import StatusStamp from '@/components/StatusStamp.vue'
import TmButton from '@/components/TmButton.vue'
import TmIcon from '@/components/TmIcon.vue'
import EmptyState from '@/components/EmptyState.vue'
import ErrorState from '@/components/ErrorState.vue'
import LoadingSkeleton from '@/components/LoadingSkeleton.vue'

const { t: tr, locale } = useI18n()
const route = useRoute()
const wide = useMediaQuery('(min-width: 900px)')

const isCjkLocale = computed(() => locale.value.startsWith('zh') || locale.value === 'ja')
const listSep = computed(() => (isCjkLocale.value ? '、' : ', '))
const noteColon = computed(() => (isCjkLocale.value ? '：' : ': '))

const tid = computed(() => String(route.params.id))
const mid = computed(() => String(route.params.matchId))
const backTo = computed(() => ({ name: 'console-bracket', params: { id: tid.value } }))
const publicTo = computed(() => ({ name: 'match-detail', params: { id: tid.value, matchId: mid.value } }))

const MAX_SCORE = 9999999999
const GAME_STATUSES: GameStatus[] = ['ACTIVE', 'WARMUP', 'REPLAYED', 'DISCONNECT_REVIEW', 'VOID']
const GAME_STATUS_HELP = computed(() => ({
  ACTIVE: tr('referee.helpACTIVE'),
  WARMUP: tr('referee.helpWARMUP'),
  REPLAYED: tr('referee.helpREPLAYED'),
  DISCONNECT_REVIEW: tr('referee.helpDISCONNECT_REVIEW'),
  VOID: tr('referee.helpVOID'),
}))
const BEST_OF_OPTIONS = [1, 3, 5, 7, 9, 11, 13, 15]
const DEFAULT_MODS = { NM: 'NM', HD: 'HD', HR: 'HR', DT: 'DT', FM: '', TB: '' }

function describeError(e: unknown, fallback = tr('common.operationFailed')) {
  const err = toApiError(e)
  if (err.code === 'ABORTED') return ''
  if (err.status === 401) return tr('referee.err401')
  if (err.status === 403) return tr('referee.noPerm403')
  if (err.status === 404) return tr('referee.err404')
  if (err.code === 'TOURNAMENT_ARCHIVED') return tr('referee.errArchived')
  if (err.code === 'OSU_API_NOT_CONFIGURED') return tr('referee.errNoOsu')
  if (err.status === 502 || err.status === 503) return tr('referee.errOsuDown', { msg: err.message || tr('common.operationFailed') })
  return err.message || fallback
}
function firstFieldError(err: ApiError) {
  return Object.values(err.fieldErrors || {})[0] || ''
}

/* --------------------------------------------------------------- load */
const match = ref<MatchDetail | null>(null)
const loading = ref(true)
const error = ref<Pick<ApiError, 'status' | 'code' | 'message'> | null>(null)
const lastUpdated = ref<Date | null>(null)
const myPermissions = ref<string[] | null>(null)
const stagePool = ref<MappoolView | null>(null)
const stagePoolFor = ref<number | null>(null)

const errorTitle = computed(() => {
  const s = error.value?.status
  if (s === 403) return tr('referee.errNoView')
  if (s === 404) return tr('referee.errNotFound')
  return tr('referee.errLoadFailed')
})

async function load({ silent = false } = {}) {
  if (!silent) loading.value = true
  try {
    const m = await matchesApi.get(mid.value)
    if (m && m.tournamentId != null && String(m.tournamentId) !== tid.value) {
      error.value = { status: 404, code: 'NOT_FOUND', message: tr('referee.errNotInTournament') }
      match.value = null
      return
    }
    match.value = m
    error.value = null
    lastUpdated.value = new Date()
    if (!importForm.touched) importForm.mpLink = m?.mpLink || ''
    loadStagePool()
  } catch (e) {
    const err = toApiError(e)
    if (err.code === 'ABORTED') return
    if (!silent || !match.value) error.value = err
    else ElMessage.error(describeError(err, tr('referee.refreshFailed')))
  } finally {
    loading.value = false
  }
}

async function loadStagePool() {
  const m = match.value
  if (!m || m.mappool || !m.stageId) return
  if (stagePoolFor.value === m.stageId) return
  stagePoolFor.value = m.stageId
  try {
    stagePool.value = await stagesApi.mappool(m.stageId)
  } catch {
    // 403 MAPPOOL_UNPUBLISHED / 404 — referees without pool rights simply don't get slot data.
    stagePool.value = null
  }
}

async function loadPermissions() {
  try {
    const t = await tournamentsApi.get(tid.value)
    myPermissions.value = Array.isArray(t?.myPermissions) ? t.myPermissions : null
  } catch {
    myPermissions.value = null
  }
}
const canAct = computed(
  () => !myPermissions.value || myPermissions.value.includes('match') || myPermissions.value.includes('manage'),
)

/* ------------------------------------------------------------ derived */
const m = computed(() => match.value)
const e1 = computed(() => m.value?.entrant1 || null)
const e2 = computed(() => m.value?.entrant2 || null)
const bothReady = computed(() => !!(e1.value && e2.value))
const isScheduled = computed(() => m.value?.status === 'SCHEDULED')
const isLive = computed(() => m.value?.status === 'LIVE')
const isTerminal = computed(() => m.value?.status === 'COMPLETED' || m.value?.status === 'FORFEIT')

const pool = computed(() => m.value?.mappool || stagePool.value || null)
const poolSlots = computed(() => sortSlots(pool.value?.slots || []))
const poolGroups = computed(() => groupSlotsByCategory(poolSlots.value))
const slotById = computed(() => {
  const map = new Map<number, SlotView>()
  for (const s of poolSlots.value) map.set(s.id, s)
  return map
})

function sideOf(entrantId: number | null) {
  if (entrantId == null) return 0
  if (e1.value && entrantId === e1.value.entrantId) return 1
  if (e2.value && entrantId === e2.value.entrantId) return 2
  return 0
}
function nameOfSide(side: number) {
  if (side === 1) return e1.value?.displayName || tr('common.sideA')
  if (side === 2) return e2.value?.displayName || tr('common.sideB')
  return '—'
}
function isPending(g: MatchGame) {
  return g.status === 'DISCONNECT_REVIEW' || (g.status === 'ACTIVE' && g.winnerEntrantId == null)
}

const games = computed(() =>
  [...(m.value?.games || [])]
    .sort((a, b) => (a.gameIndex ?? 0) - (b.gameIndex ?? 0) || a.id - b.id)
    .map((g) => {
      const winnerSide = sideOf(g.winnerEntrantId)
      const slot = g.slotId != null ? slotById.value.get(g.slotId) : null
      return {
        ...g,
        winnerSide,
        counted: g.status === 'ACTIVE' && winnerSide !== 0,
        pending: isPending(g),
        slot,
        label: g.slotLabel || slot?.label || null,
        category: slot?.category || null,
        title: g.beatmapTitle || (slot ? `${slot.artist || ''} — ${slot.title || ''} [${slot.version || ''}]` : null),
      }
    }),
)
const countedA = computed(() => games.value.filter((g) => g.counted && g.winnerSide === 1).length)
const countedB = computed(() => games.value.filter((g) => g.counted && g.winnerSide === 2).length)
const pendingCount = computed(() => {
  const local = games.value.filter((g) => g.pending).length
  return Math.max(local, Number(m.value?.pendingReviewCount) || 0)
})
const firstTo = computed(() => (m.value?.bestOf ? Math.floor(m.value.bestOf / 2) + 1 : null))
const decided = computed(() => firstTo.value != null && (countedA.value >= firstTo.value || countedB.value >= firstTo.value))
const leaderSide = computed(() => (countedA.value > countedB.value ? 1 : countedB.value > countedA.value ? 2 : 0))
const finalizeBlockers = computed(() => {
  const list = []
  if (!isLive.value) list.push(tr('referee.blockerNotLive'))
  if (pendingCount.value > 0) list.push(tr('referee.blockerPending', { count: pendingCount.value }))
  return list
})
const finalizeWarning = computed(() =>
  isLive.value && !pendingCount.value && !decided.value && firstTo.value
    ? tr('referee.warnNotDecided', { ft: firstTo.value })
    : '',
)

/* ------------------------------------------------------- common runner */
const busy = ref('')
async function run<T>(
  key: string,
  fn: () => Promise<T>,
  successText: string | ((result: T) => string),
  { onError }: { onError?: (error: ApiError) => boolean } = {},
): Promise<{ ok: true; data: T } | { ok: false; error?: ApiError }> {
  busy.value = key
  try {
    const res = await fn()
    if (successText) ElMessage.success(typeof successText === 'function' ? successText(res) : successText)
    return { ok: true, data: res }
  } catch (e) {
    const err = toApiError(e)
    if (err.code === 'ABORTED') return { ok: false }
    if (onError && onError(err)) return { ok: false, error: err }
    ElMessage.error(describeError(err))
    return { ok: false, error: err }
  } finally {
    busy.value = ''
    await load({ silent: true })
  }
}

/* -------------------------------------------------------- edit match */
const editDialog = reactive({ open: false, scheduledAt: null as string | null, bestOf: 5, mpLink: '', notes: '', error: '' })
function openEdit() {
  if (!m.value) return
  editDialog.scheduledAt = m.value.scheduledAt || null
  editDialog.bestOf = m.value.bestOf || 5
  editDialog.mpLink = m.value.mpLink || ''
  editDialog.notes = m.value.notes || ''
  editDialog.error = ''
  editDialog.open = true
}
async function saveEdit() {
  if (!m.value) return
  const body: MatchInput = {}
  if (editDialog.scheduledAt && editDialog.scheduledAt !== m.value.scheduledAt) body.scheduledAt = editDialog.scheduledAt
  if (isScheduled.value && editDialog.bestOf !== m.value.bestOf) body.bestOf = editDialog.bestOf
  if (editDialog.mpLink.trim() !== (m.value.mpLink || '')) body.mpLink = editDialog.mpLink.trim()
  if (editDialog.notes.trim() !== (m.value.notes || '')) body.notes = editDialog.notes.trim()
  if (editDialog.notes.length > 500) {
    editDialog.error = tr('referee.editNotesMax')
    return
  }
  if (!Object.keys(body).length) {
    editDialog.open = false
    return
  }
  editDialog.error = ''
  const res = await run('edit', () => matchesApi.update(mid.value, body), tr('referee.editUpdated'), {
    onError: (err) => {
      editDialog.error = firstFieldError(err) || describeError(err, tr('referee.editSaveFailed'))
      return true
    },
  })
  if (res.ok) {
    editDialog.open = false
    importForm.touched = false
  }
}

/* ------------------------------------------------------------- start */
async function startMatch() {
  try {
    await ElMessageBox.confirm(
      tr('referee.startConfirm', { a: nameOfSide(1), b: nameOfSide(2) }),
      tr('referee.startMatch'),
      { confirmButtonText: tr('referee.startMatch'), cancelButtonText: tr('common.cancel'), type: 'info' },
    )
  } catch {
    return
  }
  await run('start', () => matchesApi.start(mid.value), tr('referee.startedToast'))
}

/* ------------------------------------------------------------ import */
type ImportSummary = MatchImportSummary & {
  overwritten?: number
  ignoredWarmup?: number
  ignoredUnmatched?: number
}
const importForm = reactive({ mpLink: '', touched: false, error: '', summary: null as ImportSummary | null })
async function runImport() {
  const link = importForm.mpLink.trim()
  importForm.error = ''
  if (!link) {
    importForm.error = tr('referee.mpRequired')
    return
  }
  const res = await run(
    'import',
    () => matchesApi.importMp(mid.value, link),
    (s) => tr('referee.importToast', { count: s?.imported ?? 0 }),
    {
      onError: (err) => {
        importForm.error = err.status === 400 ? firstFieldError(err) || err.message || tr('referee.mpInvalid') : describeError(err, tr('referee.importFailed'))
        return true
      },
    },
  )
  if (res.ok) importForm.summary = res.data
}
const summaryItems = computed(() => {
  const s = importForm.summary
  if (!s) return []
  const items: [keyof ImportSummary, string][] = [
    ['gamesFetched', tr('referee.sumFetched')],
    ['imported', tr('referee.sumImported')],
    ['overwritten', tr('referee.sumOverwritten')],
    ['skippedExisting', tr('referee.sumSkipped')],
    ['warmup', tr('referee.sumWarmup')],
    ['ignoredWarmup', tr('referee.sumWarmup')],
    ['replayed', tr('referee.sumReplayed')],
    ['disconnectReview', tr('referee.sumDisconnect')],
    ['ignoredUnmatched', tr('referee.sumUnmatched')],
  ]
  return items.filter(([k]) => s[k] !== undefined && s[k] !== null).map(([k, label]) => ({ k, label, v: s[k] }))
})

/* ---------------------------------------------------------- add game */
const gameDialog = reactive({
  open: false,
  mode: 'slot',
  slotId: null as number | null,
  beatmapId: '',
  beatmapTitle: '',
  mods: '',
  modsAuto: true,
  entrant1Score: null as number | null,
  entrant2Score: null as number | null,
  winner: 0,
  status: 'ACTIVE' as GameStatus,
  reviewNote: '',
  error: '',
})
function openAddGame() {
  Object.assign(gameDialog, {
    open: true,
    mode: poolSlots.value.length ? 'slot' : 'beatmap',
    slotId: null,
    beatmapId: '',
    beatmapTitle: '',
    mods: '',
    modsAuto: true,
    entrant1Score: null as number | null,
    entrant2Score: null as number | null,
    winner: 0,
    status: 'ACTIVE',
    reviewNote: '',
    error: '',
  })
}
watch(
  () => gameDialog.slotId,
  (id) => {
    const s = id != null ? slotById.value.get(id) : null
    if (s && (gameDialog.modsAuto || !gameDialog.mods)) {
      gameDialog.mods = DEFAULT_MODS[s.category] ?? ''
      gameDialog.modsAuto = true
    }
  },
)
function scoresInvalid(a: number | null | undefined, b: number | null | undefined) {
  const bad = (v: number | null | undefined) => v === null || v === undefined || !Number.isInteger(v) || v < 0 || v > MAX_SCORE
  return bad(a) || bad(b)
}
async function submitGame() {
  const d = gameDialog
  d.error = ''
  let beatmapId = null
  if (d.mode === 'slot') {
    if (d.slotId == null) {
      d.error = tr('referee.errPickSlot')
      return
    }
  } else {
    const n = Number(String(d.beatmapId).trim())
    if (!Number.isInteger(n) || n <= 0) {
      d.error = tr('referee.errValidBeatmap')
      return
    }
    beatmapId = n
  }
  if (scoresInvalid(d.entrant1Score, d.entrant2Score)) {
    d.error = tr('referee.errScores')
    return
  }
  if (d.status === 'ACTIVE' && !d.winner && d.entrant1Score === d.entrant2Score) {
    d.error = tr('referee.errTieWinner')
    return
  }
  const body = {
    slotId: d.mode === 'slot' ? d.slotId : null,
    beatmapId,
    beatmapTitle: d.mode === 'beatmap' && d.beatmapTitle.trim() ? d.beatmapTitle.trim() : null,
    mods: d.mods.trim() ? d.mods.trim().toUpperCase() : null,
    entrant1Score: d.entrant1Score,
    entrant2Score: d.entrant2Score,
    winnerEntrantId: d.status === 'ACTIVE' && d.winner ? d.winner : null,
    status: d.status,
    reviewNote: d.reviewNote.trim() ? d.reviewNote.trim() : null,
  }
  const res = await run('game', () => matchesApi.addGame(mid.value, body), tr('referee.gameAdded'), {
    onError: (err) => {
      d.error = firstFieldError(err) || describeError(err, tr('referee.gameAddFailed'))
      return true
    },
  })
  if (res.ok) d.open = false
}

/* ------------------------------------------------------------ review */
type RefereeGame = typeof games.value[number]

const reviewDialog = reactive({
  open: false,
  game: null as RefereeGame | null,
  status: 'ACTIVE' as GameStatus,
  entrant1Score: null as number | null,
  entrant2Score: null as number | null,
  winner: 0,
  reviewNote: '',
  error: '',
})
function openReview(g: RefereeGame) {
  Object.assign(reviewDialog, {
    open: true,
    game: g,
    status: g.status,
    entrant1Score: Number(g.entrant1Score ?? 0),
    entrant2Score: Number(g.entrant2Score ?? 0),
    winner: g.winnerEntrantId ?? 0,
    reviewNote: g.reviewNote || '',
    error: '',
  })
}
const reviewOutcome = computed(() => {
  const d = reviewDialog
  if (d.status !== 'ACTIVE') return { counted: false, text: tr('referee.outcomeExcluded', { status: gameStatusLabel(d.status, tr) || d.status }) }
  let side = 0
  if (d.winner) side = sideOf(d.winner)
  else if (d.entrant1Score != null && d.entrant2Score != null && d.entrant1Score !== d.entrant2Score) {
    side = d.entrant1Score > d.entrant2Score ? 1 : 2
  }
  if (!side) return { counted: false, error: true, text: tr('referee.outcomeTieErr') }
  return { counted: true, side, text: tr('referee.outcomeCounted', { name: nameOfSide(side), letter: side === 1 ? 'A' : 'B' }) }
})
async function submitReview() {
  const d = reviewDialog
  const game = d.game
  if (!game) return
  d.error = ''
  if (scoresInvalid(d.entrant1Score, d.entrant2Score)) {
    d.error = tr('referee.errScores')
    return
  }
  if (d.reviewNote.length > 500) {
    d.error = tr('referee.reviewNoteMax')
    return
  }
  if (d.status === 'ACTIVE' && reviewOutcome.value.error) {
    d.error = tr('referee.errTieWinner')
    return
  }
  const body = {
    status: d.status,
    entrant1Score: d.entrant1Score,
    entrant2Score: d.entrant2Score,
    winnerEntrantId: d.status === 'ACTIVE' && d.winner ? d.winner : null,
    reviewNote: d.reviewNote.trim() ? d.reviewNote.trim() : null,
  }
  const res = await run('review', () => matchesApi.reviewGame(mid.value, game.id, body), tr('referee.reviewSaved', { idx: game.gameIndex }), {
    onError: (err) => {
      d.error = firstFieldError(err) || describeError(err, tr('referee.reviewFailed'))
      return true
    },
  })
  if (res.ok) d.open = false
}

/* --------------------------------------------------------------- B/P */
const banPicks = computed(() =>
  [...(m.value?.banPicks || [])]
    .sort((a, b) => (a.actionOrder ?? 0) - (b.actionOrder ?? 0) || a.id - b.id)
    .map((bp) => {
      const slot = bp.slot || slotById.value.get(bp.slotId) || null
      return { ...bp, side: sideOf(bp.entrantId), slot }
    }),
)
const usedSlotIds = computed(() => new Set(banPicks.value.map((bp) => bp.slotId)))
const nextOrder = computed(() => (banPicks.value.length ? Math.max(...banPicks.value.map((b) => b.actionOrder || 0)) + 1 : 1))
const bpForm = reactive({ phase: 'BAN' as BanPickPhase, entrantId: null as number | null, slotId: null as number | null, actionOrder: null as number | null, error: '' })
const bpOpen = computed(() => !isTerminal.value)
function suggestNextActor() {
  const last = banPicks.value[banPicks.value.length - 1]
  if (!last || !e1.value || !e2.value) return e1.value?.entrantId ?? null
  return last.side === 1 ? e2.value.entrantId : e1.value.entrantId
}
watch(
  () => [banPicks.value.length, e1.value?.entrantId, e2.value?.entrantId],
  () => {
    bpForm.actionOrder = nextOrder.value
    bpForm.entrantId = suggestNextActor()
    bpForm.slotId = null
  },
  { immediate: true },
)
async function addBanPick() {
  bpForm.error = ''
  if (!bpForm.entrantId) {
    bpForm.error = tr('referee.bpNeedActor')
    return
  }
  if (bpForm.slotId == null) {
    bpForm.error = tr('referee.bpNeedSlot')
    return
  }
  const order = bpForm.actionOrder
  if (order != null && (!Number.isInteger(order) || order < 1 || order > 99)) {
    bpForm.error = tr('referee.bpOrderInvalid')
    return
  }
  const body = { phase: bpForm.phase, entrantId: bpForm.entrantId, slotId: bpForm.slotId, actionOrder: order ?? null }
  const label = slotById.value.get(bpForm.slotId)?.label || ''
  await run('bp', () => matchesApi.addBanPick(mid.value, body), tr('referee.bpRecorded', { phase: banPickPhaseLabel(bpForm.phase, tr), slot: label }), {
    onError: (err) => {
      bpForm.error =
        err.code === 'SLOT_ALREADY_USED'
          ? tr('referee.bpSlotUsedErr')
          : err.code === 'ORDER_ALREADY_USED'
            ? tr('referee.bpOrderUsedErr', { order })
            : firstFieldError(err) || describeError(err, tr('referee.bpRecordFailed'))
      return true
    },
  })
}
async function removeBanPick(bp: BanPick) {
  try {
    await ElMessageBox.confirm(
      tr('referee.bpDeleteConfirm', {
        order: bp.actionOrder,
        side: nameOfSide(sideOf(bp.entrantId)),
        phase: banPickPhaseLabel(bp.phase, tr) || bp.phase,
        slot: bp.slot?.label || '',
      }),
      tr('referee.bpDeleteTitle'),
      { confirmButtonText: tr('common.delete'), cancelButtonText: tr('common.cancel'), type: 'warning', confirmButtonClass: 'el-button--danger' },
    )
  } catch {
    return
  }
  await run(`bp-del-${bp.id}`, () => matchesApi.deleteBanPick(mid.value, bp.id), tr('referee.bpDeleted'))
}

/* ---------------------------------------------------------- finalize */
const finalizeError = ref('')
async function finalizeMatch() {
  finalizeError.value = ''
  const winner = leaderSide.value ? nameOfSide(leaderSide.value) : '—'
  try {
    await ElMessageBox.confirm(
      tr('referee.finalizeConfirm', { a: countedA.value, b: countedB.value, winner }),
      tr('referee.finalize'),
      { confirmButtonText: tr('referee.finalizeOk'), cancelButtonText: tr('common.cancel'), type: 'warning' },
    )
  } catch {
    return
  }
  await run('finalize', () => matchesApi.finalize(mid.value), tr('referee.finalizeToast'), {
    onError: (err) => {
      if (err.status === 409 || err.status === 400) {
        finalizeError.value =
          err.code === 'MATCH_NOT_DECIDED'
            ? tr('referee.finalizeNotDecided', { msg: err.message })
            : err.code === 'MATCH_HAS_PENDING_REVIEW'
              ? tr('referee.finalizePending', { msg: err.message })
              : err.message || tr('referee.finalizeBlocked')
        return true
      }
      return false
    },
  })
}

/* ----------------------------------------------------------- forfeit */
const forfeitDialog = reactive({ open: false, winner: null as number | null, reason: '', error: '' })
function openForfeit() {
  Object.assign(forfeitDialog, { open: true, winner: null as number | null, reason: '', error: '' })
}
async function submitForfeit() {
  forfeitDialog.error = ''
  if (!forfeitDialog.winner) {
    forfeitDialog.error = tr('referee.forfeitNeedWinner')
    return
  }
  if (forfeitDialog.reason.length > 500) {
    forfeitDialog.error = tr('referee.forfeitReasonMax')
    return
  }
  const body = { winnerEntrantId: forfeitDialog.winner, reason: forfeitDialog.reason.trim() || null }
  const res = await run('forfeit', () => matchesApi.forfeit(mid.value, body), tr('referee.forfeitToast'), {
    onError: (err) => {
      forfeitDialog.error = firstFieldError(err) || describeError(err, tr('referee.forfeitFailed'))
      return true
    },
  })
  if (res.ok) forfeitDialog.open = false
}

function sideLetter(side?: number) {
  return side === 1 ? 'A' : side === 2 ? 'B' : '—'
}

watch(
  mid,
  () => {
    match.value = null
    stagePool.value = null
    stagePoolFor.value = null
    importForm.summary = null
    importForm.touched = false
    finalizeError.value = ''
    load()
    loadPermissions()
  },
  { immediate: true },
)
</script>

<template>
  <div class="ref container container--wide page-section">
    <nav class="ref__crumbs" :aria-label="tr('common.breadcrumb')">
      <TmButton variant="link" size="sm" icon-left="arrowLeft" :to="backTo">{{ tr('referee.backToBracket') }}</TmButton>
      <span class="tm-eyebrow">CONSOLE / REFEREE · MATCH #{{ mid }}</span>
    </nav>

    <div v-if="loading && !match" class="stack">
      <LoadingSkeleton variant="block" :height="220" />
      <LoadingSkeleton variant="table" :count="5" />
    </div>

    <ErrorState v-else-if="error && !match" :title="errorTitle" :error="describeError(error, tr('common.retryLater'))" @retry="load()">
      <TmButton size="sm" :to="backTo">{{ tr('referee.back') }}</TmButton>
    </ErrorState>

    <template v-else-if="m">
      <!-- Header -->
      <div class="ref-head">
        <div class="ref-head__title">
          <h1 class="tm-h1">{{ tr('referee.title') }}</h1>
          <p class="tm-sm tm-muted tm-num">
            M{{ m.matchNumber }} · {{ m.stageName || '—' }}
            <template v-if="m.startedAt"> · {{ tr('referee.startedAt', { time: formatDateTime(m.startedAt) }) }}</template>
            <template v-if="lastUpdated"> · {{ tr('common.updatedAt', { time: lastUpdated.toLocaleTimeString(locale, { hour12: false }) }) }}</template>
          </p>
        </div>
        <div class="cluster">
          <TmButton variant="ghost" size="sm" icon-left="refresh" :loading="loading" @click="load({ silent: true })">{{ tr('common.refresh') }}</TmButton>
          <TmButton variant="secondary" size="sm" icon-left="external" :to="publicTo">{{ tr('console.bracket.publicMatch') }}</TmButton>
        </div>
      </div>

      <p v-if="!canAct" class="ref-note" role="note">
        <TmIcon name="info" :size="16" /> {{ tr('referee.noPermNote') }}
      </p>

      <MatchSummaryHeader :match="m" />

      <!-- Control strip -->
      <section class="ref-control panel" :aria-label="tr('referee.controlAria')">
        <div class="ref-control__score">
          <span class="tm-eyebrow">{{ tr('referee.countedEyebrow') }}</span>
          <div class="ref-control__digits tm-num" :aria-label="tr('referee.countedAria', { a: countedA, b: countedB })">
            <span class="side-chip side-chip--a">A</span>
            <span :class="{ 'is-lead': leaderSide === 1 }">{{ countedA }}</span>
            <span class="tm-muted">–</span>
            <span :class="{ 'is-lead': leaderSide === 2 }">{{ countedB }}</span>
            <span class="side-chip side-chip--b">B</span>
          </div>
          <span class="tm-xs tm-muted tm-num">
            {{ tr('referee.boInfo', { bo: m.bestOf, ft: firstTo ?? '—', count: games.length }) }}
          </span>
        </div>
        <div class="ref-control__flags">
          <StatusStamp v-if="pendingCount" kind="warning" :label="tr('referee.pendingCount', { count: pendingCount })" dot />
          <StatusStamp v-else-if="isLive" kind="success" :label="tr('referee.noPending')" />
          <StatusStamp v-if="decided && isLive" kind="signal" :label="tr('referee.matchPoint')" />
        </div>
        <div class="ref-control__actions">
          <template v-if="isScheduled">
            <TmButton variant="secondary" size="sm" icon-left="pencil" :disabled="!canAct" @click="openEdit">{{ tr('referee.editSchedule') }}</TmButton>
            <TmButton variant="danger" size="sm" icon-left="flag" :disabled="!canAct || !bothReady" @click="openForfeit">{{ tr('referee.forfeit') }}</TmButton>
            <TmButton variant="signal" icon-left="broadcast" :loading="busy === 'start'" :disabled="!canAct || !bothReady" @click="startMatch">{{ tr('referee.startMatch') }}</TmButton>
          </template>
          <template v-else-if="isLive">
            <TmButton variant="secondary" size="sm" icon-left="pencil" :disabled="!canAct" @click="openEdit">{{ tr('common.edit') }}</TmButton>
            <TmButton variant="danger" size="sm" icon-left="flag" :disabled="!canAct" @click="openForfeit">{{ tr('referee.forfeit') }}</TmButton>
            <TmButton
              variant="signal"
              icon-left="check"
              :loading="busy === 'finalize'"
              :disabled="!canAct || finalizeBlockers.length > 0"
              @click="finalizeMatch"
            >{{ tr('referee.finalize') }}</TmButton>
          </template>
          <StatusStamp v-else type="match" :status="m.status" size="lg" />
        </div>
        <ul v-if="(isLive && finalizeBlockers.length) || finalizeWarning || finalizeError || (isScheduled && !bothReady)" class="ref-control__blockers">
          <li v-if="isScheduled && !bothReady"><TmIcon name="info" :size="14" /> {{ tr('referee.blockerNotReady') }}</li>
          <template v-if="isLive">
            <li v-for="b in finalizeBlockers" :key="b" class="is-warn"><TmIcon name="alert" :size="14" /> {{ b }}</li>
          </template>
          <li v-if="finalizeWarning" class="is-warn"><TmIcon name="alert" :size="14" /> {{ finalizeWarning }}</li>
          <li v-if="finalizeError" class="is-danger" role="alert"><TmIcon name="alert" :size="14" /> {{ finalizeError }}</li>
        </ul>
        <p v-if="isTerminal" class="ref-control__done tm-sm">
          {{ m.status === 'FORFEIT' ? tr('referee.doneForfeit') : tr('referee.doneNormal') }}<template v-if="m.completedAt">{{ isCjkLocale ? `（${formatDateTime(m.completedAt)}）` : ` (${formatDateTime(m.completedAt)})` }}</template>{{ tr('referee.doneLocked') }}
          <template v-if="m.notes"><br /><span class="tm-muted">{{ tr('common.notes') }}{{ noteColon }}{{ m.notes }}</span></template>
        </p>
      </section>

      <div class="ref-layout">
        <div class="ref-main">
          <!-- 01 Import -->
          <section v-if="isLive" class="ref-section" aria-labelledby="ref-import-h">
            <SectionHeading id="ref-import-h" index="01" eyebrow="MP IMPORT" :title="tr('referee.importTitle')" :level="2"
              :description="tr('referee.importDesc')" />
            <div class="panel panel--pad ref-import">
              <form class="ref-import__form" @submit.prevent="runImport">
                <label class="ref-field">
                  <span class="ref-field__label">{{ tr('referee.mpLabel') }}</span>
                  <el-input v-model="importForm.mpLink" placeholder="https://osu.ppy.sh/community/matches/12345" clearable :disabled="!canAct" @input="importForm.touched = true" />
                </label>
                <TmButton type="submit" variant="primary" icon-left="refresh" :loading="busy === 'import'" :disabled="!canAct">{{ tr('referee.importBtn') }}</TmButton>
              </form>
              <p v-if="importForm.error" class="ref-alert is-danger" role="alert"><TmIcon name="alert" :size="16" /> <span>{{ importForm.error }}</span></p>
              <div v-if="importForm.summary" class="ref-summary" role="status">
                <p class="ref-summary__head">
                  <TmIcon name="check" :size="16" /> {{ tr('referee.importDone') }}
                  <span v-if="importForm.summary.entrant1Score != null" class="tm-num">{{ tr('referee.importCurrentScore', { a: importForm.summary.entrant1Score, b: importForm.summary.entrant2Score }) }}</span>
                </p>
                <dl class="ref-summary__grid">
                  <div v-for="it in summaryItems" :key="it.k" :class="{ 'is-warn': (it.k === 'disconnectReview' || it.k === 'ignoredUnmatched') && it.v }">
                    <dt>{{ it.label }}</dt>
                    <dd class="tm-num">{{ it.v }}</dd>
                  </div>
                </dl>
                <p v-if="importForm.summary.unmatchedOsuUserIds?.length" class="ref-alert is-warning">
                  <TmIcon name="alert" :size="16" />
                  <i18n-t keypath="referee.importUnmatched" tag="span">
                    <template #ids><span class="tm-num">{{ importForm.summary.unmatchedOsuUserIds.join(listSep) }}</span></template>
                  </i18n-t>
                </p>
              </div>
            </div>
          </section>

          <!-- 02 Games -->
          <section class="ref-section" aria-labelledby="ref-games-h">
            <SectionHeading id="ref-games-h" :index="isLive ? '02' : '01'" eyebrow="GAMES" :title="tr('referee.gamesTitle')" :level="2"
              :description="tr('referee.gamesDesc')">
              <template #actions>
                <TmButton v-if="isLive" variant="primary" size="sm" icon-left="plus" :disabled="!canAct" @click="openAddGame">{{ tr('referee.addGame') }}</TmButton>
              </template>
            </SectionHeading>

            <EmptyState
              v-if="!games.length"
              icon="music"
              :title="tr('referee.noGamesTitle')"
              :description="isLive ? tr('referee.noGamesLive') : isScheduled ? tr('referee.noGamesSched') : tr('referee.noGamesDone')"
            >
              <TmButton v-if="isLive" variant="primary" size="sm" icon-left="plus" :disabled="!canAct" @click="openAddGame">{{ tr('referee.addGame') }}</TmButton>
            </EmptyState>

            <div v-else-if="wide" class="panel ref-games-wrap">
              <table class="tm-table ref-games">
                <thead>
                  <tr>
                    <th scope="col">#</th>
                    <th scope="col">{{ tr('referee.colBeatmap') }}</th>
                    <th scope="col">Mods</th>
                    <th scope="col" class="align-right">A</th>
                    <th scope="col" class="align-right">B</th>
                    <th scope="col">{{ tr('referee.colWinner') }}</th>
                    <th scope="col">{{ tr('referee.colRuling') }}</th>
                    <th scope="col"><span class="sr-only">{{ tr('common.actions') }}</span></th>
                  </tr>
                </thead>
                <tbody>
                  <tr v-for="g in games" :key="g.id" :class="{ 'is-pending': g.pending, 'is-excluded': !g.counted && !g.pending }">
                    <td class="tm-num ref-games__idx">{{ g.gameIndex }}</td>
                    <td class="ref-games__map">
                      <div class="ref-games__mapline">
                        <SlotTicket v-if="g.label" :category="g.category" :label="g.label" size="sm" />
                        <span v-else class="ref-nolabel tm-num">—</span>
                        <span class="ref-games__title" :title="g.title || ''">{{ g.title || tr('referee.beatmapFallback', { id: g.beatmapId }) }}</span>
                      </div>
                      <div class="tm-xs tm-muted tm-num">
                        <a v-if="OSU_BEATMAP_URL(g.beatmapId)" :href="OSU_BEATMAP_URL(g.beatmapId) ?? undefined" target="_blank" rel="noopener noreferrer">#{{ g.beatmapId }}</a>
                        <template v-if="g.mpGameId"> · mp game {{ g.mpGameId }}</template>
                      </div>
                      <p v-if="g.reviewNote" class="ref-games__note">{{ g.reviewNote }}</p>
                    </td>
                    <td class="tm-num">{{ g.mods || '—' }}</td>
                    <td class="align-right tm-num" :class="{ 'is-win': g.winnerSide === 1 }">{{ formatScore(g.entrant1Score) }}</td>
                    <td class="align-right tm-num" :class="{ 'is-win': g.winnerSide === 2 }">{{ formatScore(g.entrant2Score) }}</td>
                    <td>
                      <span v-if="g.winnerSide" class="ref-winner">
                        <span class="side-chip" :class="g.winnerSide === 1 ? 'side-chip--a' : 'side-chip--b'">{{ sideLetter(g.winnerSide) }}</span>
                        <span class="break-anywhere">{{ nameOfSide(g.winnerSide) }}</span>
                      </span>
                      <span v-else class="tm-muted">{{ tr('referee.undecided') }}</span>
                    </td>
                    <td>
                      <div class="ref-games__status">
                        <StatusStamp type="game" :status="g.status" size="sm" />
                        <span v-if="g.pending" class="ref-pill is-pending">{{ tr('referee.pendingBadge') }}</span>
                      </div>
                    </td>
                    <td class="align-right">
                      <TmButton
                        v-if="isLive"
                        :variant="g.pending ? 'primary' : 'ghost'"
                        size="sm"
                        icon-left="shield"
                        :disabled="!canAct"
                        @click="openReview(g)"
                      >{{ g.pending ? tr('referee.ruleBtn') : tr('referee.reviewBtn') }}</TmButton>
                    </td>
                  </tr>
                </tbody>
              </table>
            </div>

            <ul v-else class="ref-gcards">
              <li v-for="g in games" :key="g.id" class="ref-gcard panel" :class="{ 'is-pending': g.pending, 'is-excluded': !g.counted && !g.pending }">
                <div class="ref-gcard__top">
                  <span class="tm-num ref-games__idx">#{{ g.gameIndex }}</span>
                  <SlotTicket v-if="g.label" :category="g.category" :label="g.label" size="sm" />
                  <span class="tm-num tm-xs">{{ g.mods || '' }}</span>
                  <span class="ref-gcard__stamps">
                    <StatusStamp type="game" :status="g.status" size="sm" />
                    <span v-if="g.pending" class="ref-pill is-pending">{{ tr('referee.pendingBadge') }}</span>
                  </span>
                </div>
                <p class="ref-gcard__title break-anywhere">{{ g.title || tr('referee.beatmapFallback', { id: g.beatmapId }) }}</p>
                <div class="ref-gcard__scores">
                  <div :class="{ 'is-win': g.winnerSide === 1 }">
                    <span class="side-chip side-chip--a">A</span>
                    <span class="break-anywhere">{{ nameOfSide(1) }}</span>
                    <strong class="tm-num">{{ formatScore(g.entrant1Score) }}</strong>
                  </div>
                  <div :class="{ 'is-win': g.winnerSide === 2 }">
                    <span class="side-chip side-chip--b">B</span>
                    <span class="break-anywhere">{{ nameOfSide(2) }}</span>
                    <strong class="tm-num">{{ formatScore(g.entrant2Score) }}</strong>
                  </div>
                </div>
                <p v-if="g.reviewNote" class="ref-games__note">{{ g.reviewNote }}</p>
                <TmButton
                  v-if="isLive"
                  :variant="g.pending ? 'primary' : 'secondary'"
                  size="sm"
                  block
                  icon-left="shield"
                  :disabled="!canAct"
                  @click="openReview(g)"
                >{{ g.pending ? tr('referee.ruleThisBtn') : tr('referee.reviewThisBtn') }}</TmButton>
              </li>
            </ul>
          </section>
        </div>

        <aside class="ref-rail">
          <!-- B/P -->
          <section class="ref-section" aria-labelledby="ref-bp-h">
            <SectionHeading id="ref-bp-h" eyebrow="BAN / PICK" :title="tr('referee.bpTitle')" :level="2" />
            <div class="panel ref-bp">
              <ol v-if="banPicks.length" class="ref-bp__list">
                <li v-for="bp in banPicks" :key="bp.id" class="ref-bp__step" :class="`is-${(bp.phase || '').toLowerCase()}`">
                  <span class="ref-bp__order tm-num">{{ String(bp.actionOrder).padStart(2, '0') }}</span>
                  <span class="ref-bp__phase" :class="`is-${(bp.phase || '').toLowerCase()}`">{{ bp.phase }}</span>
                  <span class="side-chip" :class="bp.side === 1 ? 'side-chip--a' : bp.side === 2 ? 'side-chip--b' : ''">{{ sideLetter(bp.side) }}</span>
                  <span class="ref-bp__who break-anywhere">{{ nameOfSide(sideOf(bp.entrantId)) }}</span>
                  <SlotTicket v-if="bp.slot" :category="bp.slot.category" :label="bp.slot.label" size="sm" />
                  <span v-else class="tm-xs tm-muted tm-num">#{{ bp.slotId }}</span>
                  <button
                    v-if="bpOpen && canAct"
                    type="button"
                    class="ref-bp__del"
                    :aria-label="tr('referee.bpDeleteAria', { order: bp.actionOrder })"
                    :disabled="busy === `bp-del-${bp.id}`"
                    @click="removeBanPick(bp)"
                  >
                    <TmIcon name="close" :size="14" />
                  </button>
                </li>
              </ol>
              <EmptyState v-else compact icon="ban" :title="tr('referee.bpEmptyTitle')" :description="tr('referee.bpEmptyDesc')" />

              <form v-if="bpOpen" class="ref-bp__form" @submit.prevent="addBanPick">
                <p class="tm-eyebrow">{{ tr('referee.bpAddEyebrow') }}</p>
                <div class="ref-bp__phases" role="radiogroup" :aria-label="tr('referee.bpPhaseAria')">
                  <button
                    v-for="p in ['BAN', 'PICK']"
                    :key="p"
                    type="button"
                    role="radio"
                    :aria-checked="bpForm.phase === p"
                    class="ref-bp__phasebtn"
                    :class="{ 'is-active': bpForm.phase === p, [`is-${p.toLowerCase()}`]: true }"
                    @click="bpForm.phase = p"
                  >{{ p }} · {{ banPickPhaseLabel(p, tr) }}</button>
                </div>
                <div class="ref-bp__grid">
                  <label class="ref-field">
                    <span class="ref-field__label">{{ tr('referee.bpActor') }}</span>
                    <el-select v-model="bpForm.entrantId" :placeholder="tr('referee.bpActorPlaceholder')" :disabled="!bothReady">
                      <el-option v-if="e1" :value="e1.entrantId" :label="`A · ${e1.displayName}`" />
                      <el-option v-if="e2" :value="e2.entrantId" :label="`B · ${e2.displayName}`" />
                    </el-select>
                  </label>
                  <label class="ref-field">
                    <span class="ref-field__label">{{ tr('referee.bpOrder') }}</span>
                    <el-input-number v-model="bpForm.actionOrder" :min="1" :max="99" :step="1" :precision="0" :controls="false" />
                  </label>
                </div>
                <label class="ref-field">
                  <span class="ref-field__label">{{ tr('referee.bpSlot') }}</span>
                  <el-select v-model="bpForm.slotId" :placeholder="tr('referee.bpSlotPlaceholder')" filterable :disabled="!poolSlots.length">
                    <el-option
                      v-for="s in poolSlots"
                      :key="s.id"
                      :value="s.id"
                      :label="`${s.label} · ${s.title || '—'}`"
                      :disabled="usedSlotIds.has(s.id)"
                    >
                      <span class="ref-opt">
                        <SlotTicket :category="s.category" :label="s.label" size="sm" />
                        <span class="ref-opt__title">{{ s.title || '—' }} [{{ s.version || '—' }}]</span>
                        <span v-if="usedSlotIds.has(s.id)" class="tm-xs tm-muted">{{ tr('referee.bpUsed') }}</span>
                      </span>
                    </el-option>
                  </el-select>
                </label>
                <p v-if="!poolSlots.length" class="tm-xs tm-muted">{{ tr('referee.bpNoPool') }}</p>
                <p v-if="!bothReady" class="tm-xs tm-muted">{{ tr('referee.bpNeedBoth') }}</p>
                <p v-if="bpForm.error" class="ref-field__err" role="alert">{{ bpForm.error }}</p>
                <TmButton type="submit" variant="primary" size="sm" block icon-left="plus" :loading="busy === 'bp'" :disabled="!canAct || !bothReady || !poolSlots.length">
                  {{ tr('referee.bpRecord', { phase: bpForm.phase }) }}
                </TmButton>
              </form>
            </div>
          </section>

          <!-- Pool -->
          <section class="ref-section" aria-labelledby="ref-pool-h">
            <SectionHeading id="ref-pool-h" eyebrow="MAPPOOL" :title="pool?.name || tr('referee.poolFallback')" :level="2" />
            <div v-if="poolSlots.length" class="panel ref-pool">
              <div v-for="grp in poolGroups" :key="grp.category" class="ref-pool__grp">
                <div v-for="s in grp.slots" :key="s.id" class="ref-pool__row" :class="{ 'is-used': usedSlotIds.has(s.id) }">
                  <SlotTicket :category="s.category" :label="s.label" size="sm" />
                  <span class="ref-pool__title" :title="`${s.artist || ''} — ${s.title || ''} [${s.version || ''}]`">
                    {{ s.title || '—' }} <span class="tm-muted">[{{ s.version || '—' }}]</span>
                  </span>
                  <span v-if="usedSlotIds.has(s.id)" class="tm-xs tm-muted tm-num">
                    {{ banPicks.find((b) => b.slotId === s.id)?.phase }} {{ sideLetter(banPicks.find((b) => b.slotId === s.id)?.side) }}
                  </span>
                </div>
              </div>
              <p v-if="pool && pool.published === false" class="tm-xs tm-muted ref-pool__note">
                <TmIcon name="lock" :size="13" /> {{ tr('referee.poolDraft') }}
              </p>
            </div>
            <EmptyState v-else compact icon="lock" :title="tr('referee.poolUnavailableTitle')" :description="tr('referee.poolUnavailableDesc')" />
          </section>

          <section v-if="m.entrant1 || m.entrant2" class="ref-section ref-entrants panel panel--pad">
            <p class="tm-eyebrow">{{ tr('referee.entrantsEyebrow') }}</p>
            <div v-for="side in [1, 2]" :key="side" class="ref-entrant">
              <span class="side-chip" :class="side === 1 ? 'side-chip--a' : 'side-chip--b'">{{ sideLetter(side) }}</span>
              <span class="break-anywhere">{{ nameOfSide(side) }}</span>
              <span class="tm-xs tm-muted tm-num">
                {{ formatSeed((side === 1 ? e1 : e2)?.seed) || '' }}
                <template v-if="(side === 1 ? e1 : e2)?.osuUserId"> · #{{ (side === 1 ? e1 : e2)?.osuUserId }}</template>
              </span>
            </div>
            <a v-if="OSU_MATCH_URL(m.mpLink)" :href="OSU_MATCH_URL(m.mpLink) ?? undefined" target="_blank" rel="noopener noreferrer" class="tm-sm">
              {{ tr('common.openOsuMultiplayer') }} <TmIcon name="external" :size="13" />
            </a>
          </section>
        </aside>
      </div>

      <!-- Mobile sticky bar -->
      <div v-if="isLive && !wide" class="ref-sticky">
        <span class="tm-num ref-sticky__score">A {{ countedA }} – {{ countedB }} B</span>
        <span v-if="pendingCount" class="ref-pill is-pending">{{ tr('referee.pendingCount', { count: pendingCount }) }}</span>
        <TmButton variant="signal" size="sm" :loading="busy === 'finalize'" :disabled="!canAct || finalizeBlockers.length > 0" @click="finalizeMatch">{{ tr('referee.finalize') }}</TmButton>
      </div>
    </template>

    <!-- Edit match -->
    <el-dialog v-model="editDialog.open" class="tm-dialog" :title="tr('referee.editTitle')" width="520px" append-to-body>
      <form class="stack" @submit.prevent="saveEdit">
        <label class="ref-field">
          <span class="ref-field__label">{{ tr('referee.editTime') }}</span>
          <el-date-picker v-model="editDialog.scheduledAt" type="datetime" value-format="YYYY-MM-DDTHH:mm:ss" format="YYYY-MM-DD HH:mm" :placeholder="tr('common.pickTime')" :clearable="false" />
        </label>
        <label class="ref-field">
          <span class="ref-field__label">{{ tr('referee.editBo') }}</span>
          <el-select v-model="editDialog.bestOf" :disabled="!isScheduled">
            <el-option v-for="n in BEST_OF_OPTIONS" :key="n" :value="n" :label="tr('referee.editBoOption', { n, ft: Math.floor(n / 2) + 1 })" />
          </el-select>
          <span v-if="!isScheduled" class="tm-xs tm-muted">{{ tr('referee.editBoLocked') }}</span>
        </label>
        <label class="ref-field">
          <span class="ref-field__label">mp link</span>
          <el-input v-model="editDialog.mpLink" placeholder="https://osu.ppy.sh/community/matches/12345" clearable />
        </label>
        <label class="ref-field">
          <span class="ref-field__label">{{ tr('common.notes') }}</span>
          <el-input v-model="editDialog.notes" type="textarea" :autosize="{ minRows: 2, maxRows: 4 }" maxlength="500" show-word-limit />
        </label>
        <p v-if="editDialog.error" class="ref-field__err" role="alert">{{ editDialog.error }}</p>
      </form>
      <template #footer>
        <div class="dialog-foot">
          <TmButton variant="ghost" @click="editDialog.open = false">{{ tr('common.cancel') }}</TmButton>
          <TmButton variant="primary" :loading="busy === 'edit'" @click="saveEdit">{{ tr('common.save') }}</TmButton>
        </div>
      </template>
    </el-dialog>

    <!-- Add game -->
    <el-dialog v-model="gameDialog.open" class="tm-dialog" :title="tr('referee.addGameTitle')" width="600px" :close-on-click-modal="false" append-to-body>
      <form class="stack" @submit.prevent="submitGame">
        <div class="ref-seg" role="radiogroup" :aria-label="tr('referee.sourceAria')">
          <button type="button" role="radio" :aria-checked="gameDialog.mode === 'slot'" :class="{ 'is-active': gameDialog.mode === 'slot' }" :disabled="!poolSlots.length" @click="gameDialog.mode = 'slot'">{{ tr('referee.sourceSlot') }}</button>
          <button type="button" role="radio" :aria-checked="gameDialog.mode === 'beatmap'" :class="{ 'is-active': gameDialog.mode === 'beatmap' }" @click="gameDialog.mode = 'beatmap'">{{ tr('referee.sourceBeatmap') }}</button>
        </div>
        <label v-if="gameDialog.mode === 'slot'" class="ref-field">
          <span class="ref-field__label">{{ tr('referee.bpSlot') }}</span>
          <el-select v-model="gameDialog.slotId" :placeholder="tr('referee.slotPlaceholder')" filterable>
            <el-option v-for="s in poolSlots" :key="s.id" :value="s.id" :label="`${s.label} · ${s.title || '—'}`">
              <span class="ref-opt">
                <SlotTicket :category="s.category" :label="s.label" size="sm" />
                <span class="ref-opt__title">{{ s.title || '—' }} [{{ s.version || '—' }}]</span>
              </span>
            </el-option>
          </el-select>
        </label>
        <div v-else class="ref-grid2">
          <label class="ref-field">
            <span class="ref-field__label">{{ tr('referee.beatmapId') }}</span>
            <el-input v-model.trim="gameDialog.beatmapId" inputmode="numeric" placeholder="1234567" />
          </label>
          <label class="ref-field">
            <span class="ref-field__label">{{ tr('referee.beatmapTitleOptional') }}</span>
            <el-input v-model="gameDialog.beatmapTitle" maxlength="255" />
          </label>
        </div>
        <div class="ref-grid2">
          <label class="ref-field">
            <span class="ref-field__label">{{ tr('referee.sideScore', { side: 'A', name: nameOfSide(1) }) }}</span>
            <el-input-number v-model="gameDialog.entrant1Score" :min="0" :max="MAX_SCORE" :precision="0" :controls="false" placeholder="0" />
          </label>
          <label class="ref-field">
            <span class="ref-field__label">{{ tr('referee.sideScore', { side: 'B', name: nameOfSide(2) }) }}</span>
            <el-input-number v-model="gameDialog.entrant2Score" :min="0" :max="MAX_SCORE" :precision="0" :controls="false" placeholder="0" />
          </label>
        </div>
        <div class="ref-grid2">
          <label class="ref-field">
            <span class="ref-field__label">Mods</span>
            <el-input v-model="gameDialog.mods" maxlength="64" placeholder="HD / HR / DT…" @input="gameDialog.modsAuto = false" />
          </label>
          <label class="ref-field">
            <span class="ref-field__label">{{ tr('common.status') }}</span>
            <el-select v-model="gameDialog.status">
              <el-option v-for="s in GAME_STATUSES" :key="s" :value="s" :label="gameStatusLabel(s, tr)" />
            </el-select>
          </label>
        </div>
        <label v-if="gameDialog.status === 'ACTIVE'" class="ref-field">
          <span class="ref-field__label">{{ tr('referee.colWinner') }}</span>
          <el-select v-model="gameDialog.winner">
            <el-option :value="0" :label="tr('referee.winnerAuto')" />
            <el-option v-if="e1" :value="e1.entrantId" :label="`A · ${e1.displayName}`" />
            <el-option v-if="e2" :value="e2.entrantId" :label="`B · ${e2.displayName}`" />
          </el-select>
        </label>
        <label class="ref-field">
          <span class="ref-field__label">{{ tr('referee.noteOptional') }}</span>
          <el-input v-model="gameDialog.reviewNote" type="textarea" :autosize="{ minRows: 2, maxRows: 4 }" maxlength="500" show-word-limit />
        </label>
        <p v-if="gameDialog.error" class="ref-alert is-danger" role="alert"><TmIcon name="alert" :size="16" /> <span>{{ gameDialog.error }}</span></p>
      </form>
      <template #footer>
        <div class="dialog-foot">
          <TmButton variant="ghost" @click="gameDialog.open = false">{{ tr('common.cancel') }}</TmButton>
          <TmButton variant="primary" :loading="busy === 'game'" @click="submitGame">{{ tr('referee.addGame') }}</TmButton>
        </div>
      </template>
    </el-dialog>

    <!-- Review -->
    <el-dialog
      v-model="reviewDialog.open"
      class="tm-dialog"
      :title="reviewDialog.game ? tr('referee.reviewTitle', { idx: reviewDialog.game.gameIndex }) : tr('referee.reviewTitleDefault')"
      width="620px"
      :close-on-click-modal="false"
      append-to-body
    >
      <form v-if="reviewDialog.game" class="stack" @submit.prevent="submitReview">
        <div class="ref-review__map">
          <SlotTicket v-if="reviewDialog.game.label" :category="reviewDialog.game.category" :label="reviewDialog.game.label" />
          <span class="break-anywhere">{{ reviewDialog.game.title || tr('referee.beatmapFallback', { id: reviewDialog.game.beatmapId }) }}</span>
          <span class="tm-xs tm-muted tm-num">{{ reviewDialog.game.mods || '' }}</span>
        </div>
        <fieldset class="ref-review__statuses">
          <legend class="ref-field__label">{{ tr('referee.rulingStatus') }}</legend>
          <label v-for="s in GAME_STATUSES" :key="s" class="ref-radio" :class="{ 'is-active': reviewDialog.status === s }">
            <input v-model="reviewDialog.status" type="radio" name="game-status" :value="s" />
            <span class="ref-radio__body">
              <StatusStamp type="game" :status="s" size="sm" />
              <span class="tm-xs tm-muted">{{ GAME_STATUS_HELP[s] }}</span>
            </span>
          </label>
        </fieldset>
        <div class="ref-grid2">
          <label class="ref-field">
            <span class="ref-field__label">A · {{ nameOfSide(1) }}</span>
            <el-input-number v-model="reviewDialog.entrant1Score" :min="0" :max="MAX_SCORE" :precision="0" :controls="false" />
          </label>
          <label class="ref-field">
            <span class="ref-field__label">B · {{ nameOfSide(2) }}</span>
            <el-input-number v-model="reviewDialog.entrant2Score" :min="0" :max="MAX_SCORE" :precision="0" :controls="false" />
          </label>
        </div>
        <label v-if="reviewDialog.status === 'ACTIVE'" class="ref-field">
          <span class="ref-field__label">{{ tr('referee.colWinner') }}</span>
          <el-select v-model="reviewDialog.winner">
            <el-option :value="0" :label="tr('referee.winnerAuto')" />
            <el-option v-if="e1" :value="e1.entrantId" :label="`A · ${e1.displayName}`" />
            <el-option v-if="e2" :value="e2.entrantId" :label="`B · ${e2.displayName}`" />
          </el-select>
        </label>
        <label class="ref-field">
          <span class="ref-field__label">{{ tr('referee.reviewNote') }}</span>
          <el-input v-model="reviewDialog.reviewNote" type="textarea" :autosize="{ minRows: 2, maxRows: 4 }" maxlength="500" show-word-limit :placeholder="tr('referee.reviewNotePlaceholder')" />
        </label>
        <p class="ref-outcome" :class="reviewOutcome.error ? 'is-danger' : reviewOutcome.counted ? 'is-counted' : 'is-excluded'">
          <TmIcon :name="reviewOutcome.error ? 'alert' : reviewOutcome.counted ? 'check' : 'info'" :size="15" />
          {{ reviewOutcome.text }}
        </p>
        <p v-if="reviewDialog.error" class="ref-alert is-danger" role="alert"><TmIcon name="alert" :size="16" /> <span>{{ reviewDialog.error }}</span></p>
      </form>
      <template #footer>
        <div class="dialog-foot">
          <TmButton variant="ghost" @click="reviewDialog.open = false">{{ tr('common.cancel') }}</TmButton>
          <TmButton variant="primary" :loading="busy === 'review'" @click="submitReview">{{ tr('referee.saveRuling') }}</TmButton>
        </div>
      </template>
    </el-dialog>

    <!-- Forfeit -->
    <el-dialog v-model="forfeitDialog.open" class="tm-dialog" :title="tr('referee.forfeitTitle')" width="520px" append-to-body>
      <form class="stack" @submit.prevent="submitForfeit">
        <p class="tm-sm tm-secondary">{{ tr('referee.forfeitDesc') }}</p>
        <fieldset class="ref-review__statuses">
          <legend class="ref-field__label">{{ tr('referee.colWinner') }}</legend>
          <label v-for="side in [1, 2]" :key="side" class="ref-radio" :class="{ 'is-active': forfeitDialog.winner === (side === 1 ? e1 : e2)?.entrantId }">
            <input v-model="forfeitDialog.winner" type="radio" name="forfeit-winner" :value="(side === 1 ? e1 : e2)?.entrantId" :disabled="!(side === 1 ? e1 : e2)" />
            <span class="ref-radio__body ref-radio__body--row">
              <span class="side-chip" :class="side === 1 ? 'side-chip--a' : 'side-chip--b'">{{ sideLetter(side) }}</span>
              <strong>{{ nameOfSide(side) }}</strong>
            </span>
          </label>
        </fieldset>
        <label class="ref-field">
          <span class="ref-field__label">{{ tr('referee.forfeitReason') }}</span>
          <el-input v-model="forfeitDialog.reason" type="textarea" :autosize="{ minRows: 2, maxRows: 4 }" maxlength="500" show-word-limit :placeholder="tr('referee.forfeitReasonPlaceholder')" />
        </label>
        <p v-if="forfeitDialog.error" class="ref-alert is-danger" role="alert"><TmIcon name="alert" :size="16" /> <span>{{ forfeitDialog.error }}</span></p>
      </form>
      <template #footer>
        <div class="dialog-foot">
          <TmButton variant="ghost" @click="forfeitDialog.open = false">{{ tr('common.cancel') }}</TmButton>
          <el-button type="danger" :loading="busy === 'forfeit'" @click="submitForfeit">{{ tr('referee.forfeitOk') }}</el-button>
        </div>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.ref {
  display: flex;
  flex-direction: column;
  gap: 20px;
}

.ref__crumbs {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 8px 16px;
}

.ref-head {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-end;
  justify-content: space-between;
  gap: 12px;
}

.ref-head__title h1 {
  margin: 0;
}

.ref-note {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 10px 14px;
  border: 1px solid var(--warning-border);
  background: var(--warning-bg);
  color: var(--warning-text);
  border-radius: var(--radius-control);
  font-size: 0.875rem;
}

/* Side chips */
.side-chip {
  display: inline-grid;
  place-items: center;
  flex: none;
  width: 20px;
  height: 20px;
  border-radius: var(--radius-stamp);
  font-family: var(--font-mono);
  font-size: 0.75rem;
  font-weight: 700;
  background: var(--surface-3);
  color: var(--text-secondary);
}

.side-chip--a {
  background: var(--side-a);
  color: var(--side-a-ink);
}

.side-chip--b {
  background: var(--side-b);
  color: var(--side-b-ink);
}

/* Control */
.ref-control {
  display: grid;
  grid-template-columns: auto 1fr auto;
  align-items: center;
  gap: 14px 24px;
  padding: 16px 20px;
  border-left: 4px solid var(--signal-strong);
}

.ref-control__score {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.ref-control__digits {
  display: flex;
  align-items: center;
  gap: 10px;
  font-size: 2rem;
  font-weight: 700;
  line-height: 1;
}

.ref-control__digits .is-lead {
  color: var(--accent-text);
}

.ref-control__flags {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.ref-control__actions {
  display: flex;
  flex-wrap: wrap;
  justify-content: flex-end;
  gap: 8px;
}

.ref-control__blockers {
  grid-column: 1 / -1;
  list-style: none;
  margin: 0;
  padding: 10px 0 0;
  border-top: 1px dashed var(--border);
  display: flex;
  flex-direction: column;
  gap: 4px;
  font-size: 0.8125rem;
  color: var(--text-secondary);
}

.ref-control__blockers li {
  display: flex;
  align-items: flex-start;
  gap: 6px;
}

.ref-control__blockers li :deep(svg) {
  margin-top: 2px;
}

.ref-control__blockers .is-warn {
  color: var(--warning-text);
}

.ref-control__blockers .is-danger {
  color: var(--danger-text);
  font-weight: 600;
}

.ref-control__done {
  grid-column: 1 / -1;
  color: var(--text-secondary);
}

@media (max-width: 767px) {
  .ref-control {
    grid-template-columns: 1fr;
  }
  .ref-control__actions {
    justify-content: stretch;
  }
  .ref-control__actions > * {
    flex: 1 1 auto;
  }
}

/* Layout */
.ref-layout {
  display: grid;
  grid-template-columns: 1fr;
  gap: 24px;
  align-items: start;
}

@media (min-width: 1200px) {
  .ref-layout {
    grid-template-columns: minmax(0, 1fr) 360px;
  }
  .ref-rail {
    position: sticky;
    top: calc(var(--header-h) + 16px);
  }
}

.ref-main,
.ref-rail {
  display: flex;
  flex-direction: column;
  gap: 24px;
  min-width: 0;
}

.ref-section {
  min-width: 0;
}

/* Fields */
.ref-field {
  display: flex;
  flex-direction: column;
  gap: 6px;
  min-width: 0;
}

.ref-field__label {
  font-size: 0.8125rem;
  font-weight: 600;
  color: var(--text-secondary);
}

.ref-field__err {
  font-size: 0.8125rem;
  color: var(--danger-text);
}

.ref-field :deep(.el-input-number),
.ref-field :deep(.el-date-editor),
.ref-field :deep(.el-select) {
  width: 100%;
}

.ref-grid2 {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 12px;
}

@media (max-width: 599px) {
  .ref-grid2 {
    grid-template-columns: 1fr;
  }
}

.ref-alert {
  display: flex;
  align-items: flex-start;
  gap: 8px;
  padding: 10px 12px;
  border-radius: var(--radius-control);
  font-size: 0.875rem;
  border: 1px solid var(--warning-border);
  background: var(--warning-bg);
  color: var(--warning-text);
}

.ref-alert :deep(svg) {
  margin-top: 2px;
}

.ref-alert.is-danger {
  border-color: var(--danger-border);
  background: var(--danger-bg);
  color: var(--danger-text);
}

/* Import */
.ref-import {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.ref-import__form {
  display: grid;
  grid-template-columns: minmax(0, 1fr) auto;
  align-items: end;
  gap: 10px;
}

@media (max-width: 599px) {
  .ref-import__form {
    grid-template-columns: 1fr;
  }
}

.ref-summary {
  display: flex;
  flex-direction: column;
  gap: 10px;
  padding: 12px 14px;
  border: 1px solid var(--success-border);
  border-radius: var(--radius-control);
  background: var(--success-bg);
}

.ref-summary__head {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
  font-weight: 700;
  color: var(--success-text);
}

.ref-summary__grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(110px, 1fr));
  gap: 8px;
  margin: 0;
}

.ref-summary__grid > div {
  padding: 6px 10px;
  border: 1px solid var(--border);
  border-radius: var(--radius-stamp);
  background: var(--surface);
}

.ref-summary__grid dt {
  font-size: 0.75rem;
  color: var(--text-muted);
}

.ref-summary__grid dd {
  margin: 0;
  font-size: 1.125rem;
  font-weight: 700;
}

.ref-summary__grid .is-warn dd {
  color: var(--warning-text);
}

/* Games table */
.ref-games-wrap {
  overflow-x: auto;
}

.ref-games td {
  vertical-align: top;
}

.ref-games__idx {
  font-weight: 700;
  color: var(--text-muted);
}

.ref-games__map {
  min-width: 220px;
  max-width: 360px;
}

.ref-games__mapline {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
}

.ref-games__title {
  font-weight: 600;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
  min-width: 0;
}

.ref-nolabel {
  color: var(--text-muted);
}

.ref-games__note {
  margin-top: 4px;
  padding-left: 8px;
  border-left: 2px solid var(--warning-border);
  font-size: 0.8125rem;
  color: var(--text-secondary);
}

.ref-games .is-win {
  font-weight: 700;
  color: var(--text);
  box-shadow: inset 0 -2px 0 var(--signal-strong);
}

.ref-games__status {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 4px;
}

.ref-games tr.is-pending td {
  background: var(--warning-bg);
}

.ref-games tr.is-pending td:first-child {
  box-shadow: inset 3px 0 0 var(--warning);
}

.ref-games tr.is-excluded td {
  color: var(--text-muted);
}

.ref-winner {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-weight: 600;
}

.ref-pill {
  display: inline-flex;
  align-items: center;
  height: 20px;
  padding: 0 6px;
  border-radius: 10px;
  font-size: 0.75rem;
  font-weight: 700;
  border: 1px solid var(--border-strong);
  color: var(--text-muted);
  white-space: nowrap;
}

.ref-pill.is-counted {
  border-color: var(--success-border);
  background: var(--success-bg);
  color: var(--success-text);
}

.ref-pill.is-pending {
  border-color: var(--warning-border);
  background: var(--warning-bg);
  color: var(--warning-text);
}

/* Game cards */
.ref-gcards {
  list-style: none;
  margin: 0;
  padding: 0;
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.ref-gcard {
  display: flex;
  flex-direction: column;
  gap: 10px;
  padding: 12px 14px;
}

.ref-gcard.is-pending {
  border-color: var(--warning-border);
  box-shadow: inset 3px 0 0 var(--warning);
}

.ref-gcard.is-excluded {
  opacity: 0.8;
}

.ref-gcard__top {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
}

.ref-gcard__stamps {
  margin-left: auto;
  display: inline-flex;
  gap: 6px;
  align-items: center;
}

.ref-gcard__title {
  font-weight: 600;
  font-size: 0.875rem;
}

.ref-gcard__scores {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.ref-gcard__scores > div {
  display: grid;
  grid-template-columns: auto minmax(0, 1fr) auto;
  align-items: center;
  gap: 8px;
  padding: 6px 8px;
  border-radius: var(--radius-control);
  background: var(--surface-2);
  font-size: 0.875rem;
}

.ref-gcard__scores > div.is-win {
  background: var(--signal-soft);
  box-shadow: inset 3px 0 0 var(--signal-strong);
}

/* B/P */
.ref-bp {
  padding: 12px;
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.ref-bp__list {
  list-style: none;
  margin: 0;
  padding: 0;
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.ref-bp__step {
  display: grid;
  grid-template-columns: 24px 44px 20px minmax(0, 1fr) auto 28px;
  align-items: center;
  gap: 8px;
  padding: 6px 8px;
  border-radius: var(--radius-control);
  background: var(--surface-2);
  font-size: 0.8125rem;
}

.ref-bp__step.is-ban {
  background: var(--surface-3);
}

.ref-bp__order {
  color: var(--text-muted);
  font-weight: 700;
}

.ref-bp__phase {
  display: inline-grid;
  place-items: center;
  height: 20px;
  border-radius: var(--radius-stamp);
  font-family: var(--font-mono);
  font-size: 0.75rem;
  font-weight: 700;
  letter-spacing: 0.06em;
}

.ref-bp__phase.is-ban {
  border: 1px solid var(--danger-border);
  color: var(--danger-text);
  background: var(--danger-bg);
}

.ref-bp__phase.is-pick {
  border: 1px solid var(--accent-border);
  color: var(--accent-text);
  background: var(--accent-subtle);
}

.ref-bp__who {
  font-weight: 600;
  min-width: 0;
}

.ref-bp__del {
  display: grid;
  place-items: center;
  width: 28px;
  height: 28px;
  border: 0;
  border-radius: var(--radius-control);
  background: transparent;
  color: var(--text-muted);
  cursor: pointer;
}

.ref-bp__del:hover:not(:disabled) {
  background: var(--danger-bg);
  color: var(--danger-text);
}

.ref-bp__del:focus-visible {
  outline: 2px solid var(--focus);
  outline-offset: 1px;
}

.ref-bp__form {
  display: flex;
  flex-direction: column;
  gap: 10px;
  padding-top: 12px;
  border-top: 1px solid var(--border);
}

.ref-bp__phases {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 6px;
}

.ref-bp__phasebtn {
  height: 36px;
  border: 1px solid var(--border-control);
  border-radius: var(--radius-control);
  background: var(--surface);
  color: var(--text-secondary);
  font-family: var(--font-mono);
  font-size: 0.8125rem;
  font-weight: 700;
  cursor: pointer;
}

.ref-bp__phasebtn.is-active.is-ban {
  border-color: var(--danger);
  background: var(--danger-bg);
  color: var(--danger-text);
}

.ref-bp__phasebtn.is-active.is-pick {
  border-color: var(--accent);
  background: var(--accent-subtle);
  color: var(--accent-text);
}

.ref-bp__phasebtn:focus-visible {
  outline: 2px solid var(--focus);
  outline-offset: 2px;
}

.ref-bp__grid {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 84px;
  gap: 8px;
}

.ref-opt {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
}

.ref-opt__title {
  flex: 1;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

/* Pool */
.ref-pool {
  padding: 8px;
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.ref-pool__row {
  display: grid;
  grid-template-columns: auto minmax(0, 1fr) auto;
  align-items: center;
  gap: 8px;
  padding: 6px;
  border-radius: var(--radius-control);
  font-size: 0.8125rem;
}

.ref-pool__row.is-used {
  opacity: 0.55;
}

.ref-pool__title {
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.ref-pool__note {
  display: flex;
  align-items: center;
  gap: 4px;
  padding: 6px;
}

.ref-entrants {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.ref-entrant {
  display: grid;
  grid-template-columns: auto minmax(0, 1fr) auto;
  align-items: center;
  gap: 8px;
  font-weight: 600;
}

/* Dialog bits */
.ref-seg {
  display: inline-grid;
  grid-template-columns: 1fr 1fr;
  border: 1px solid var(--border-control);
  border-radius: var(--radius-control);
  overflow: hidden;
  align-self: flex-start;
}

.ref-seg button {
  height: 34px;
  padding: 0 16px;
  border: 0;
  background: var(--surface);
  color: var(--text-secondary);
  font-weight: 600;
  cursor: pointer;
}

.ref-seg button.is-active {
  background: var(--accent);
  color: var(--text-on-accent);
}

.ref-seg button:disabled {
  opacity: 0.45;
  cursor: not-allowed;
}

.ref-review__map {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 10px 12px;
  border-radius: var(--radius-control);
  background: var(--surface-2);
  font-weight: 600;
}

.ref-review__statuses {
  border: 0;
  margin: 0;
  padding: 0;
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.ref-review__statuses legend {
  margin-bottom: 6px;
}

.ref-radio {
  display: flex;
  align-items: flex-start;
  gap: 10px;
  padding: 8px 10px;
  border: 1px solid var(--border);
  border-radius: var(--radius-control);
  cursor: pointer;
}

.ref-radio.is-active {
  border-color: var(--accent);
  background: var(--accent-subtle);
}

.ref-radio input {
  margin-top: 4px;
  accent-color: var(--accent);
}

.ref-radio__body {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.ref-radio__body--row {
  flex-direction: row;
  align-items: center;
  gap: 8px;
}

.ref-outcome {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 10px 12px;
  border-radius: var(--radius-control);
  font-size: 0.875rem;
  font-weight: 600;
  border: 1px solid var(--border);
  background: var(--surface-2);
  color: var(--text-secondary);
}

.ref-outcome.is-counted {
  border-color: var(--success-border);
  background: var(--success-bg);
  color: var(--success-text);
}

.ref-outcome.is-danger {
  border-color: var(--danger-border);
  background: var(--danger-bg);
  color: var(--danger-text);
}

/* Sticky mobile bar */
.ref-sticky {
  position: sticky;
  bottom: 0;
  z-index: 5;
  display: flex;
  align-items: center;
  gap: 10px;
  margin: 0 -16px -28px;
  padding: 10px 16px calc(10px + env(safe-area-inset-bottom, 0px));
  border-top: 1px solid var(--border-strong);
  background: var(--surface);
}

.ref-sticky__score {
  font-weight: 700;
  font-size: 1.125rem;
  margin-right: auto;
}

.dialog-foot {
  display: flex;
  flex-wrap: wrap;
  justify-content: flex-end;
  gap: 8px;
}
</style>
