<script setup>
import { computed, reactive, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { matches as matchesApi, stages as stagesApi, tournaments as tournamentsApi, toApiError } from '@/api'
import { useMediaQuery } from '@/composables/useMediaQuery'
import {
  BAN_PICK_PHASE_LABELS,
  GAME_STATUS_LABELS,
  OSU_BEATMAP_URL,
  OSU_MATCH_URL,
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

const route = useRoute()
const wide = useMediaQuery('(min-width: 900px)')

const tid = computed(() => String(route.params.id))
const mid = computed(() => String(route.params.matchId))
const backTo = computed(() => ({ name: 'console-bracket', params: { id: tid.value } }))
const publicTo = computed(() => ({ name: 'match-detail', params: { id: tid.value, matchId: mid.value } }))

const MAX_SCORE = 9999999999
const GAME_STATUSES = ['ACTIVE', 'WARMUP', 'REPLAYED', 'DISCONNECT_REVIEW', 'VOID']
const GAME_STATUS_HELP = {
  ACTIVE: '计入系列比分；需确定胜者（显式指定或按分数比较）。',
  WARMUP: '暖场局，不计入比分。',
  REPLAYED: '被重开覆盖的原局，不计入比分。',
  DISCONNECT_REVIEW: '掉线待裁定；结束比赛前必须处理。',
  VOID: '作废，不计入比分。',
}
const BEST_OF_OPTIONS = [1, 3, 5, 7, 9, 11, 13, 15]
const DEFAULT_MODS = { NM: 'NM', HD: 'HD', HR: 'HR', DT: 'DT', FM: '', TB: '' }

function describeError(e, fallback = '操作失败，请稍后重试') {
  const err = toApiError(e)
  if (err.code === 'ABORTED') return ''
  if (err.status === 401) return '登录状态已失效，请重新登录后再试'
  if (err.status === 403) return '你没有该赛事的裁判权限（需要 HOST / ADMIN / REFEREE）'
  if (err.status === 404) return '比赛或对局不存在，可能已被重建'
  if (err.code === 'TOURNAMENT_ARCHIVED') return '赛事已归档，比赛不可再修改'
  if (err.code === 'OSU_API_NOT_CONFIGURED') return '服务器未配置 osu! API 凭据，mp 导入不可用；请手动添加对局。'
  if (err.status === 502 || err.status === 503) return `osu! 上游暂不可用：${err.message || '请稍后重试'}。可改为手动添加对局。`
  return err.message || fallback
}
function firstFieldError(err) {
  return Object.values(err.fieldErrors || {})[0] || ''
}

/* --------------------------------------------------------------- load */
const match = ref(null)
const loading = ref(true)
const error = ref(null)
const lastUpdated = ref(null)
const myPermissions = ref(null)
const stagePool = ref(null)
const stagePoolFor = ref(null)

const errorTitle = computed(() => {
  const s = error.value?.status
  if (s === 403) return '没有查看权限'
  if (s === 404) return '比赛不存在'
  return '比赛加载失败'
})

async function load({ silent = false } = {}) {
  if (!silent) loading.value = true
  try {
    const m = await matchesApi.get(mid.value)
    if (m && m.tournamentId != null && String(m.tournamentId) !== tid.value) {
      error.value = { status: 404, code: 'NOT_FOUND', message: '该比赛不属于当前赛事' }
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
    else ElMessage.error(describeError(err, '刷新比赛失败'))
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
  const map = new Map()
  for (const s of poolSlots.value) map.set(s.id, s)
  return map
})

function sideOf(entrantId) {
  if (entrantId == null) return 0
  if (e1.value && entrantId === e1.value.entrantId) return 1
  if (e2.value && entrantId === e2.value.entrantId) return 2
  return 0
}
function nameOfSide(side) {
  if (side === 1) return e1.value?.displayName || 'Side A'
  if (side === 2) return e2.value?.displayName || 'Side B'
  return '—'
}
function isPending(g) {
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
  if (!isLive.value) list.push('只有进行中（LIVE）的比赛可以结束')
  if (pendingCount.value > 0) list.push(`还有 ${pendingCount.value} 局待复核（掉线复核或平分未定胜者）`)
  return list
})
const finalizeWarning = computed(() =>
  isLive.value && !pendingCount.value && !decided.value && firstTo.value
    ? `双方都还没有达到 ${firstTo.value} 胜，服务器会拒绝结束比赛。`
    : '',
)

/* ------------------------------------------------------- common runner */
const busy = ref('')
async function run(key, fn, successText, { onError } = {}) {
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
const editDialog = reactive({ open: false, scheduledAt: null, bestOf: 5, mpLink: '', notes: '', error: '' })
function openEdit() {
  editDialog.scheduledAt = m.value.scheduledAt || null
  editDialog.bestOf = m.value.bestOf || 5
  editDialog.mpLink = m.value.mpLink || ''
  editDialog.notes = m.value.notes || ''
  editDialog.error = ''
  editDialog.open = true
}
async function saveEdit() {
  const body = {}
  if (editDialog.scheduledAt && editDialog.scheduledAt !== m.value.scheduledAt) body.scheduledAt = editDialog.scheduledAt
  if (isScheduled.value && editDialog.bestOf !== m.value.bestOf) body.bestOf = editDialog.bestOf
  if (editDialog.mpLink.trim() !== (m.value.mpLink || '')) body.mpLink = editDialog.mpLink.trim()
  if (editDialog.notes.trim() !== (m.value.notes || '')) body.notes = editDialog.notes.trim()
  if (editDialog.notes.length > 500) {
    editDialog.error = '备注不能超过 500 个字符'
    return
  }
  if (!Object.keys(body).length) {
    editDialog.open = false
    return
  }
  editDialog.error = ''
  const res = await run('edit', () => matchesApi.update(mid.value, body), '比赛信息已更新', {
    onError: (err) => {
      editDialog.error = firstFieldError(err) || describeError(err, '保存失败')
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
      `开始 ${nameOfSide(1)} vs ${nameOfSide(2)}？开始后 BO 将锁定，可以导入 mp 或录入对局。`,
      '开始比赛',
      { confirmButtonText: '开始比赛', cancelButtonText: '取消', type: 'info' },
    )
  } catch {
    return
  }
  await run('start', () => matchesApi.start(mid.value), '比赛已开始（LIVE）')
}

/* ------------------------------------------------------------ import */
const importForm = reactive({ mpLink: '', touched: false, error: '', summary: null })
async function runImport() {
  const link = importForm.mpLink.trim()
  importForm.error = ''
  if (!link) {
    importForm.error = '请输入 mp link 或纯数字房间 ID'
    return
  }
  const res = await run(
    'import',
    () => matchesApi.importMp(mid.value, link),
    (s) => `导入完成：新增 ${s?.imported ?? 0} 局`,
    {
      onError: (err) => {
        importForm.error = err.status === 400 ? firstFieldError(err) || err.message || 'mp link 格式不正确' : describeError(err, '导入失败')
        return true
      },
    },
  )
  if (res.ok) importForm.summary = res.data
}
const summaryItems = computed(() => {
  const s = importForm.summary
  if (!s) return []
  const items = [
    ['gamesFetched', '读取对局'],
    ['imported', '新增对局'],
    ['overwritten', '覆盖'],
    ['skippedExisting', '已存在跳过'],
    ['warmup', '暖场'],
    ['ignoredWarmup', '暖场'],
    ['replayed', '重开'],
    ['disconnectReview', '待掉线复核'],
    ['ignoredUnmatched', '未匹配'],
  ]
  return items.filter(([k]) => s[k] !== undefined && s[k] !== null).map(([k, label]) => ({ k, label, v: s[k] }))
})

/* ---------------------------------------------------------- add game */
const gameDialog = reactive({
  open: false,
  mode: 'slot',
  slotId: null,
  beatmapId: '',
  beatmapTitle: '',
  mods: '',
  modsAuto: true,
  entrant1Score: null,
  entrant2Score: null,
  winner: 0,
  status: 'ACTIVE',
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
    entrant1Score: null,
    entrant2Score: null,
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
function scoresInvalid(a, b) {
  const bad = (v) => v === null || v === undefined || !Number.isInteger(v) || v < 0 || v > MAX_SCORE
  return bad(a) || bad(b)
}
async function submitGame() {
  const d = gameDialog
  d.error = ''
  let beatmapId = null
  if (d.mode === 'slot') {
    if (d.slotId == null) {
      d.error = '请选择图池槽位'
      return
    }
  } else {
    const n = Number(String(d.beatmapId).trim())
    if (!Number.isInteger(n) || n <= 0) {
      d.error = '请填写有效的谱面 ID'
      return
    }
    beatmapId = n
  }
  if (scoresInvalid(d.entrant1Score, d.entrant2Score)) {
    d.error = '请填写双方分数（0–9,999,999,999 的整数）'
    return
  }
  if (d.status === 'ACTIVE' && !d.winner && d.entrant1Score === d.entrant2Score) {
    d.error = '双方分数相同，请显式指定胜者'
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
  const res = await run('game', () => matchesApi.addGame(mid.value, body), '已添加对局', {
    onError: (err) => {
      d.error = firstFieldError(err) || describeError(err, '添加对局失败')
      return true
    },
  })
  if (res.ok) d.open = false
}

/* ------------------------------------------------------------ review */
const reviewDialog = reactive({
  open: false,
  game: null,
  status: 'ACTIVE',
  entrant1Score: null,
  entrant2Score: null,
  winner: 0,
  reviewNote: '',
  error: '',
})
function openReview(g) {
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
  if (d.status !== 'ACTIVE') return { counted: false, text: `${GAME_STATUS_LABELS[d.status] || d.status} — 此局不计入系列比分` }
  let side = 0
  if (d.winner) side = sideOf(d.winner)
  else if (d.entrant1Score != null && d.entrant2Score != null && d.entrant1Score !== d.entrant2Score) {
    side = d.entrant1Score > d.entrant2Score ? 1 : 2
  }
  if (!side) return { counted: false, error: true, text: '分数相同且未指定胜者，服务器会拒绝保存' }
  return { counted: true, side, text: `计入：${nameOfSide(side)}（Side ${side === 1 ? 'A' : 'B'}）赢下此局` }
})
async function submitReview() {
  const d = reviewDialog
  d.error = ''
  if (scoresInvalid(d.entrant1Score, d.entrant2Score)) {
    d.error = '请填写双方分数（0–9,999,999,999 的整数）'
    return
  }
  if (d.reviewNote.length > 500) {
    d.error = '复核备注不能超过 500 个字符'
    return
  }
  if (d.status === 'ACTIVE' && reviewOutcome.value.error) {
    d.error = '双方分数相同，请显式指定胜者'
    return
  }
  const body = {
    status: d.status,
    entrant1Score: d.entrant1Score,
    entrant2Score: d.entrant2Score,
    winnerEntrantId: d.status === 'ACTIVE' && d.winner ? d.winner : null,
    reviewNote: d.reviewNote.trim() ? d.reviewNote.trim() : null,
  }
  const res = await run('review', () => matchesApi.reviewGame(mid.value, d.game.id, body), `第 ${d.game.gameIndex} 局已裁定`, {
    onError: (err) => {
      d.error = firstFieldError(err) || describeError(err, '复核失败')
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
const bpForm = reactive({ phase: 'BAN', entrantId: null, slotId: null, actionOrder: null, error: '' })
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
    bpForm.error = '请选择执行方'
    return
  }
  if (bpForm.slotId == null) {
    bpForm.error = '请选择槽位'
    return
  }
  const order = bpForm.actionOrder
  if (order != null && (!Number.isInteger(order) || order < 1 || order > 99)) {
    bpForm.error = '行动顺序需为 1–99 的整数'
    return
  }
  const body = { phase: bpForm.phase, entrantId: bpForm.entrantId, slotId: bpForm.slotId, actionOrder: order ?? null }
  const label = slotById.value.get(bpForm.slotId)?.label || ''
  await run('bp', () => matchesApi.addBanPick(mid.value, body), `已记录 ${BAN_PICK_PHASE_LABELS[bpForm.phase]} ${label}`, {
    onError: (err) => {
      bpForm.error =
        err.code === 'SLOT_ALREADY_USED'
          ? '该槽位已被 Ban 或 Pick'
          : err.code === 'ORDER_ALREADY_USED'
            ? `行动顺序 #${order} 已存在`
            : firstFieldError(err) || describeError(err, '记录失败')
      return true
    },
  })
}
async function removeBanPick(bp) {
  try {
    await ElMessageBox.confirm(
      `删除第 ${bp.actionOrder} 步：${nameOfSide(bp.side)} ${BAN_PICK_PHASE_LABELS[bp.phase] || bp.phase} ${bp.slot?.label || ''}？`,
      '删除 B/P 记录',
      { confirmButtonText: '删除', cancelButtonText: '取消', type: 'warning', confirmButtonClass: 'el-button--danger' },
    )
  } catch {
    return
  }
  await run(`bp-del-${bp.id}`, () => matchesApi.deleteBanPick(mid.value, bp.id), '已删除 B/P 记录')
}

/* ---------------------------------------------------------- finalize */
const finalizeError = ref('')
async function finalizeMatch() {
  finalizeError.value = ''
  const winner = leaderSide.value ? nameOfSide(leaderSide.value) : '—'
  try {
    await ElMessageBox.confirm(
      `以 ${countedA.value} – ${countedB.value} 结束比赛，胜者 ${winner}。结束后将自动晋级 / 落位，且无法再修改对局。`,
      '结束比赛',
      { confirmButtonText: '确认结束', cancelButtonText: '取消', type: 'warning' },
    )
  } catch {
    return
  }
  await run('finalize', () => matchesApi.finalize(mid.value), '比赛已结束，晋级已处理', {
    onError: (err) => {
      if (err.status === 409 || err.status === 400) {
        finalizeError.value =
          err.code === 'MATCH_NOT_DECIDED'
            ? `比分尚未决出胜者：${err.message}`
            : err.code === 'MATCH_HAS_PENDING_REVIEW'
              ? `仍有待复核对局：${err.message}`
              : err.message || '当前状态不允许结束比赛'
        return true
      }
      return false
    },
  })
}

/* ----------------------------------------------------------- forfeit */
const forfeitDialog = reactive({ open: false, winner: null, reason: '', error: '' })
function openForfeit() {
  Object.assign(forfeitDialog, { open: true, winner: null, reason: '', error: '' })
}
async function submitForfeit() {
  forfeitDialog.error = ''
  if (!forfeitDialog.winner) {
    forfeitDialog.error = '请选择胜者'
    return
  }
  if (forfeitDialog.reason.length > 500) {
    forfeitDialog.error = '原因不能超过 500 个字符'
    return
  }
  const body = { winnerEntrantId: forfeitDialog.winner, reason: forfeitDialog.reason.trim() || null }
  const res = await run('forfeit', () => matchesApi.forfeit(mid.value, body), '已判定弃权，晋级已处理', {
    onError: (err) => {
      forfeitDialog.error = firstFieldError(err) || describeError(err, '判定弃权失败')
      return true
    },
  })
  if (res.ok) forfeitDialog.open = false
}

function sideLetter(side) {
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
    <nav class="ref__crumbs" aria-label="面包屑">
      <TmButton variant="link" size="sm" icon-left="arrowLeft" :to="backTo">返回对阵管理</TmButton>
      <span class="tm-eyebrow">CONSOLE / REFEREE · MATCH #{{ mid }}</span>
    </nav>

    <div v-if="loading && !match" class="stack">
      <LoadingSkeleton variant="block" :height="220" />
      <LoadingSkeleton variant="table" :count="5" />
    </div>

    <ErrorState v-else-if="error && !match" :title="errorTitle" :error="describeError(error, '请稍后重试')" @retry="load()">
      <TmButton size="sm" :to="backTo">返回对阵</TmButton>
    </ErrorState>

    <template v-else-if="m">
      <!-- Header -->
      <div class="ref-head">
        <div class="ref-head__title">
          <h1 class="tm-h1">裁判台</h1>
          <p class="tm-sm tm-muted tm-num">
            M{{ m.matchNumber }} · {{ m.stageName || '—' }}
            <template v-if="m.startedAt"> · 开始于 {{ formatDateTime(m.startedAt) }}</template>
            <template v-if="lastUpdated"> · 更新于 {{ lastUpdated.toLocaleTimeString('zh-CN', { hour12: false }) }}</template>
          </p>
        </div>
        <div class="cluster">
          <TmButton variant="ghost" size="sm" icon-left="refresh" :loading="loading" @click="load({ silent: true })">刷新</TmButton>
          <TmButton variant="secondary" size="sm" icon-left="external" :to="publicTo">公开比赛页</TmButton>
        </div>
      </div>

      <p v-if="!canAct" class="ref-note" role="note">
        <TmIcon name="info" :size="16" /> 你在该赛事没有裁判权限，以下操作会被服务器拒绝。
      </p>

      <MatchSummaryHeader :match="m" />

      <!-- Control strip -->
      <section class="ref-control panel" aria-label="比赛控制">
        <div class="ref-control__score">
          <span class="tm-eyebrow">计入比分 COUNTED</span>
          <div class="ref-control__digits tm-num" :aria-label="`计入比分 ${countedA} 比 ${countedB}`">
            <span class="side-chip side-chip--a">A</span>
            <span :class="{ 'is-lead': leaderSide === 1 }">{{ countedA }}</span>
            <span class="tm-muted">–</span>
            <span :class="{ 'is-lead': leaderSide === 2 }">{{ countedB }}</span>
            <span class="side-chip side-chip--b">B</span>
          </div>
          <span class="tm-xs tm-muted tm-num">
            BO{{ m.bestOf }} · 先到 {{ firstTo ?? '—' }} 胜 · 共 {{ games.length }} 局
          </span>
        </div>
        <div class="ref-control__flags">
          <StatusStamp v-if="pendingCount" kind="warning" :label="`待复核 ${pendingCount}`" dot />
          <StatusStamp v-else-if="isLive" kind="success" label="无待复核" />
          <StatusStamp v-if="decided && isLive" kind="signal" label="已到赛点" />
        </div>
        <div class="ref-control__actions">
          <template v-if="isScheduled">
            <TmButton variant="secondary" size="sm" icon-left="pencil" :disabled="!canAct" @click="openEdit">编辑赛程</TmButton>
            <TmButton variant="danger" size="sm" icon-left="flag" :disabled="!canAct || !bothReady" @click="openForfeit">判定弃权</TmButton>
            <TmButton variant="signal" icon-left="broadcast" :loading="busy === 'start'" :disabled="!canAct || !bothReady" @click="startMatch">开始比赛</TmButton>
          </template>
          <template v-else-if="isLive">
            <TmButton variant="secondary" size="sm" icon-left="pencil" :disabled="!canAct" @click="openEdit">编辑</TmButton>
            <TmButton variant="danger" size="sm" icon-left="flag" :disabled="!canAct" @click="openForfeit">判定弃权</TmButton>
            <TmButton
              variant="signal"
              icon-left="check"
              :loading="busy === 'finalize'"
              :disabled="!canAct || finalizeBlockers.length > 0"
              @click="finalizeMatch"
            >结束比赛</TmButton>
          </template>
          <StatusStamp v-else type="match" :status="m.status" size="lg" />
        </div>
        <ul v-if="(isLive && finalizeBlockers.length) || finalizeWarning || finalizeError || (isScheduled && !bothReady)" class="ref-control__blockers">
          <li v-if="isScheduled && !bothReady"><TmIcon name="info" :size="14" /> 双方参赛者确定后才能开始比赛或判定弃权。</li>
          <template v-if="isLive">
            <li v-for="b in finalizeBlockers" :key="b" class="is-warn"><TmIcon name="alert" :size="14" /> {{ b }}</li>
          </template>
          <li v-if="finalizeWarning" class="is-warn"><TmIcon name="alert" :size="14" /> {{ finalizeWarning }}</li>
          <li v-if="finalizeError" class="is-danger" role="alert"><TmIcon name="alert" :size="14" /> {{ finalizeError }}</li>
        </ul>
        <p v-if="isTerminal" class="ref-control__done tm-sm">
          比赛已{{ m.status === 'FORFEIT' ? '以弃权' : '' }}结束<template v-if="m.completedAt">（{{ formatDateTime(m.completedAt) }}）</template>，对局与 B/P 已锁定。
          <template v-if="m.notes"><br /><span class="tm-muted">备注：{{ m.notes }}</span></template>
        </p>
      </section>

      <div class="ref-layout">
        <div class="ref-main">
          <!-- 01 Import -->
          <section v-if="isLive" class="ref-section" aria-labelledby="ref-import-h">
            <SectionHeading id="ref-import-h" index="01" eyebrow="MP IMPORT" title="导入多人房间" :level="2"
              description="不在本赛段图池的谱面记为暖场；同槽位重开时旧局自动标记为重开；掉线或平分局需人工裁定。" />
            <div class="panel panel--pad ref-import">
              <form class="ref-import__form" @submit.prevent="runImport">
                <label class="ref-field">
                  <span class="ref-field__label">mp link 或房间 ID</span>
                  <el-input v-model="importForm.mpLink" placeholder="https://osu.ppy.sh/community/matches/12345" clearable :disabled="!canAct" @input="importForm.touched = true" />
                </label>
                <TmButton type="submit" variant="primary" icon-left="refresh" :loading="busy === 'import'" :disabled="!canAct">导入对局</TmButton>
              </form>
              <p v-if="importForm.error" class="ref-alert is-danger" role="alert"><TmIcon name="alert" :size="16" /> <span>{{ importForm.error }}</span></p>
              <div v-if="importForm.summary" class="ref-summary" role="status">
                <p class="ref-summary__head">
                  <TmIcon name="check" :size="16" /> 导入完成
                  <span v-if="importForm.summary.entrant1Score != null" class="tm-num">· 当前比分 {{ importForm.summary.entrant1Score }} – {{ importForm.summary.entrant2Score }}</span>
                </p>
                <dl class="ref-summary__grid">
                  <div v-for="it in summaryItems" :key="it.k" :class="{ 'is-warn': (it.k === 'disconnectReview' || it.k === 'ignoredUnmatched') && it.v }">
                    <dt>{{ it.label }}</dt>
                    <dd class="tm-num">{{ it.v }}</dd>
                  </div>
                </dl>
                <p v-if="importForm.summary.unmatchedOsuUserIds?.length" class="ref-alert is-warning">
                  <TmIcon name="alert" :size="16" />
                  <span>未匹配到参赛者的 osu! 用户：<span class="tm-num">{{ importForm.summary.unmatchedOsuUserIds.join('、') }}</span></span>
                </p>
              </div>
            </div>
          </section>

          <!-- 02 Games -->
          <section class="ref-section" aria-labelledby="ref-games-h">
            <SectionHeading id="ref-games-h" :index="isLive ? '02' : '01'" eyebrow="GAMES" title="对局与复核" :level="2"
              description="系列比分只统计「计入」且胜者已确定的对局。">
              <template #actions>
                <TmButton v-if="isLive" variant="primary" size="sm" icon-left="plus" :disabled="!canAct" @click="openAddGame">添加对局</TmButton>
              </template>
            </SectionHeading>

            <EmptyState
              v-if="!games.length"
              icon="music"
              title="还没有对局"
              :description="isLive ? '导入多人房间结果，或手动添加一局。' : isScheduled ? '比赛开始后即可导入或录入对局。' : '这场比赛没有记录对局。'"
            >
              <TmButton v-if="isLive" variant="primary" size="sm" icon-left="plus" :disabled="!canAct" @click="openAddGame">添加对局</TmButton>
            </EmptyState>

            <div v-else-if="wide" class="panel ref-games-wrap">
              <table class="tm-table ref-games">
                <thead>
                  <tr>
                    <th scope="col">#</th>
                    <th scope="col">谱面</th>
                    <th scope="col">Mods</th>
                    <th scope="col" class="align-right">A</th>
                    <th scope="col" class="align-right">B</th>
                    <th scope="col">胜者</th>
                    <th scope="col">裁定</th>
                    <th scope="col"><span class="sr-only">操作</span></th>
                  </tr>
                </thead>
                <tbody>
                  <tr v-for="g in games" :key="g.id" :class="{ 'is-pending': g.pending, 'is-excluded': !g.counted && !g.pending }">
                    <td class="tm-num ref-games__idx">{{ g.gameIndex }}</td>
                    <td class="ref-games__map">
                      <div class="ref-games__mapline">
                        <SlotTicket v-if="g.label" :category="g.category" :label="g.label" size="sm" />
                        <span v-else class="ref-nolabel tm-num">—</span>
                        <span class="ref-games__title" :title="g.title || ''">{{ g.title || `谱面 #${g.beatmapId}` }}</span>
                      </div>
                      <div class="tm-xs tm-muted tm-num">
                        <a v-if="OSU_BEATMAP_URL(g.beatmapId)" :href="OSU_BEATMAP_URL(g.beatmapId)" target="_blank" rel="noopener noreferrer">#{{ g.beatmapId }}</a>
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
                      <span v-else class="tm-muted">未定</span>
                    </td>
                    <td>
                      <div class="ref-games__status">
                        <StatusStamp type="game" :status="g.status" size="sm" />
                        <span v-if="g.pending" class="ref-pill is-pending">待复核</span>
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
                      >{{ g.pending ? '裁定' : '复核' }}</TmButton>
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
                    <span v-if="g.pending" class="ref-pill is-pending">待复核</span>
                  </span>
                </div>
                <p class="ref-gcard__title break-anywhere">{{ g.title || `谱面 #${g.beatmapId}` }}</p>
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
                >{{ g.pending ? '裁定此局' : '复核此局' }}</TmButton>
              </li>
            </ul>
          </section>
        </div>

        <aside class="ref-rail">
          <!-- B/P -->
          <section class="ref-section" aria-labelledby="ref-bp-h">
            <SectionHeading id="ref-bp-h" eyebrow="BAN / PICK" title="禁选记录" :level="2" />
            <div class="panel ref-bp">
              <ol v-if="banPicks.length" class="ref-bp__list">
                <li v-for="bp in banPicks" :key="bp.id" class="ref-bp__step" :class="`is-${(bp.phase || '').toLowerCase()}`">
                  <span class="ref-bp__order tm-num">{{ String(bp.actionOrder).padStart(2, '0') }}</span>
                  <span class="ref-bp__phase" :class="`is-${(bp.phase || '').toLowerCase()}`">{{ bp.phase }}</span>
                  <span class="side-chip" :class="bp.side === 1 ? 'side-chip--a' : bp.side === 2 ? 'side-chip--b' : ''">{{ sideLetter(bp.side) }}</span>
                  <span class="ref-bp__who break-anywhere">{{ nameOfSide(bp.side) }}</span>
                  <SlotTicket v-if="bp.slot" :category="bp.slot.category" :label="bp.slot.label" size="sm" />
                  <span v-else class="tm-xs tm-muted tm-num">#{{ bp.slotId }}</span>
                  <button
                    v-if="bpOpen && canAct"
                    type="button"
                    class="ref-bp__del"
                    :aria-label="`删除第 ${bp.actionOrder} 步`"
                    :disabled="busy === `bp-del-${bp.id}`"
                    @click="removeBanPick(bp)"
                  >
                    <TmIcon name="close" :size="14" />
                  </button>
                </li>
              </ol>
              <EmptyState v-else compact icon="ban" title="暂无禁选记录" description="按顺序录入双方的 BAN / PICK。" />

              <form v-if="bpOpen" class="ref-bp__form" @submit.prevent="addBanPick">
                <p class="tm-eyebrow">新增一步</p>
                <div class="ref-bp__phases" role="radiogroup" aria-label="阶段">
                  <button
                    v-for="p in ['BAN', 'PICK']"
                    :key="p"
                    type="button"
                    role="radio"
                    :aria-checked="bpForm.phase === p"
                    class="ref-bp__phasebtn"
                    :class="{ 'is-active': bpForm.phase === p, [`is-${p.toLowerCase()}`]: true }"
                    @click="bpForm.phase = p"
                  >{{ p }} · {{ BAN_PICK_PHASE_LABELS[p] }}</button>
                </div>
                <div class="ref-bp__grid">
                  <label class="ref-field">
                    <span class="ref-field__label">执行方</span>
                    <el-select v-model="bpForm.entrantId" placeholder="选择执行方" :disabled="!bothReady">
                      <el-option v-if="e1" :value="e1.entrantId" :label="`A · ${e1.displayName}`" />
                      <el-option v-if="e2" :value="e2.entrantId" :label="`B · ${e2.displayName}`" />
                    </el-select>
                  </label>
                  <label class="ref-field">
                    <span class="ref-field__label">顺序</span>
                    <el-input-number v-model="bpForm.actionOrder" :min="1" :max="99" :step="1" :precision="0" :controls="false" />
                  </label>
                </div>
                <label class="ref-field">
                  <span class="ref-field__label">槽位</span>
                  <el-select v-model="bpForm.slotId" placeholder="选择图池槽位" filterable :disabled="!poolSlots.length">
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
                        <span v-if="usedSlotIds.has(s.id)" class="tm-xs tm-muted">已使用</span>
                      </span>
                    </el-option>
                  </el-select>
                </label>
                <p v-if="!poolSlots.length" class="tm-xs tm-muted">本赛段图池未发布或你无权查看，无法选择槽位。</p>
                <p v-if="!bothReady" class="tm-xs tm-muted">双方参赛者确定后才能录入 B/P。</p>
                <p v-if="bpForm.error" class="ref-field__err" role="alert">{{ bpForm.error }}</p>
                <TmButton type="submit" variant="primary" size="sm" block icon-left="plus" :loading="busy === 'bp'" :disabled="!canAct || !bothReady || !poolSlots.length">
                  记录 {{ bpForm.phase }}
                </TmButton>
              </form>
            </div>
          </section>

          <!-- Pool -->
          <section class="ref-section" aria-labelledby="ref-pool-h">
            <SectionHeading id="ref-pool-h" eyebrow="MAPPOOL" :title="pool?.name || '本赛段图池'" :level="2" />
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
                <TmIcon name="lock" :size="13" /> 图池尚未发布，仅工作人员可见。
              </p>
            </div>
            <EmptyState v-else compact icon="lock" title="图池不可用" description="本赛段图池尚未发布，或你没有查看未发布图池的权限。" />
          </section>

          <section v-if="m.entrant1 || m.entrant2" class="ref-section ref-entrants panel panel--pad">
            <p class="tm-eyebrow">参赛方</p>
            <div v-for="side in [1, 2]" :key="side" class="ref-entrant">
              <span class="side-chip" :class="side === 1 ? 'side-chip--a' : 'side-chip--b'">{{ sideLetter(side) }}</span>
              <span class="break-anywhere">{{ nameOfSide(side) }}</span>
              <span class="tm-xs tm-muted tm-num">
                {{ formatSeed((side === 1 ? e1 : e2)?.seed) || '' }}
                <template v-if="(side === 1 ? e1 : e2)?.osuUserId"> · #{{ (side === 1 ? e1 : e2).osuUserId }}</template>
              </span>
            </div>
            <a v-if="OSU_MATCH_URL(m.mpLink)" :href="OSU_MATCH_URL(m.mpLink)" target="_blank" rel="noopener noreferrer" class="tm-sm">
              打开 osu! 多人房间 <TmIcon name="external" :size="13" />
            </a>
          </section>
        </aside>
      </div>

      <!-- Mobile sticky bar -->
      <div v-if="isLive && !wide" class="ref-sticky">
        <span class="tm-num ref-sticky__score">A {{ countedA }} – {{ countedB }} B</span>
        <span v-if="pendingCount" class="ref-pill is-pending">待复核 {{ pendingCount }}</span>
        <TmButton variant="signal" size="sm" :loading="busy === 'finalize'" :disabled="!canAct || finalizeBlockers.length > 0" @click="finalizeMatch">结束比赛</TmButton>
      </div>
    </template>

    <!-- Edit match -->
    <el-dialog v-model="editDialog.open" class="tm-dialog" title="编辑比赛" width="520px" append-to-body>
      <form class="stack" @submit.prevent="saveEdit">
        <label class="ref-field">
          <span class="ref-field__label">比赛时间（UTC+8）</span>
          <el-date-picker v-model="editDialog.scheduledAt" type="datetime" value-format="YYYY-MM-DDTHH:mm:ss" format="YYYY-MM-DD HH:mm" placeholder="选择时间" :clearable="false" />
        </label>
        <label class="ref-field">
          <span class="ref-field__label">BO（局数）</span>
          <el-select v-model="editDialog.bestOf" :disabled="!isScheduled">
            <el-option v-for="n in BEST_OF_OPTIONS" :key="n" :value="n" :label="`BO${n} · 先到 ${Math.floor(n / 2) + 1} 胜`" />
          </el-select>
          <span v-if="!isScheduled" class="tm-xs tm-muted">比赛开始后 BO 不可修改。</span>
        </label>
        <label class="ref-field">
          <span class="ref-field__label">mp link</span>
          <el-input v-model="editDialog.mpLink" placeholder="https://osu.ppy.sh/community/matches/12345" clearable />
        </label>
        <label class="ref-field">
          <span class="ref-field__label">备注</span>
          <el-input v-model="editDialog.notes" type="textarea" :autosize="{ minRows: 2, maxRows: 4 }" maxlength="500" show-word-limit />
        </label>
        <p v-if="editDialog.error" class="ref-field__err" role="alert">{{ editDialog.error }}</p>
      </form>
      <template #footer>
        <div class="dialog-foot">
          <TmButton variant="ghost" @click="editDialog.open = false">取消</TmButton>
          <TmButton variant="primary" :loading="busy === 'edit'" @click="saveEdit">保存</TmButton>
        </div>
      </template>
    </el-dialog>

    <!-- Add game -->
    <el-dialog v-model="gameDialog.open" class="tm-dialog" title="手动添加对局" width="600px" :close-on-click-modal="false" append-to-body>
      <form class="stack" @submit.prevent="submitGame">
        <div class="ref-seg" role="radiogroup" aria-label="谱面来源">
          <button type="button" role="radio" :aria-checked="gameDialog.mode === 'slot'" :class="{ 'is-active': gameDialog.mode === 'slot' }" :disabled="!poolSlots.length" @click="gameDialog.mode = 'slot'">图池槽位</button>
          <button type="button" role="radio" :aria-checked="gameDialog.mode === 'beatmap'" :class="{ 'is-active': gameDialog.mode === 'beatmap' }" @click="gameDialog.mode = 'beatmap'">谱面 ID</button>
        </div>
        <label v-if="gameDialog.mode === 'slot'" class="ref-field">
          <span class="ref-field__label">槽位</span>
          <el-select v-model="gameDialog.slotId" placeholder="选择槽位" filterable>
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
            <span class="ref-field__label">谱面 ID</span>
            <el-input v-model.trim="gameDialog.beatmapId" inputmode="numeric" placeholder="1234567" />
          </label>
          <label class="ref-field">
            <span class="ref-field__label">谱面标题（可选）</span>
            <el-input v-model="gameDialog.beatmapTitle" maxlength="255" />
          </label>
        </div>
        <div class="ref-grid2">
          <label class="ref-field">
            <span class="ref-field__label">A · {{ nameOfSide(1) }} 分数</span>
            <el-input-number v-model="gameDialog.entrant1Score" :min="0" :max="MAX_SCORE" :precision="0" :controls="false" placeholder="0" />
          </label>
          <label class="ref-field">
            <span class="ref-field__label">B · {{ nameOfSide(2) }} 分数</span>
            <el-input-number v-model="gameDialog.entrant2Score" :min="0" :max="MAX_SCORE" :precision="0" :controls="false" placeholder="0" />
          </label>
        </div>
        <div class="ref-grid2">
          <label class="ref-field">
            <span class="ref-field__label">Mods</span>
            <el-input v-model="gameDialog.mods" maxlength="64" placeholder="HD / HR / DT…" @input="gameDialog.modsAuto = false" />
          </label>
          <label class="ref-field">
            <span class="ref-field__label">状态</span>
            <el-select v-model="gameDialog.status">
              <el-option v-for="s in GAME_STATUSES" :key="s" :value="s" :label="GAME_STATUS_LABELS[s]" />
            </el-select>
          </label>
        </div>
        <label v-if="gameDialog.status === 'ACTIVE'" class="ref-field">
          <span class="ref-field__label">胜者</span>
          <el-select v-model="gameDialog.winner">
            <el-option :value="0" label="自动（按分数高者）" />
            <el-option v-if="e1" :value="e1.entrantId" :label="`A · ${e1.displayName}`" />
            <el-option v-if="e2" :value="e2.entrantId" :label="`B · ${e2.displayName}`" />
          </el-select>
        </label>
        <label class="ref-field">
          <span class="ref-field__label">备注（可选）</span>
          <el-input v-model="gameDialog.reviewNote" type="textarea" :autosize="{ minRows: 2, maxRows: 4 }" maxlength="500" show-word-limit />
        </label>
        <p v-if="gameDialog.error" class="ref-alert is-danger" role="alert"><TmIcon name="alert" :size="16" /> <span>{{ gameDialog.error }}</span></p>
      </form>
      <template #footer>
        <div class="dialog-foot">
          <TmButton variant="ghost" @click="gameDialog.open = false">取消</TmButton>
          <TmButton variant="primary" :loading="busy === 'game'" @click="submitGame">添加对局</TmButton>
        </div>
      </template>
    </el-dialog>

    <!-- Review -->
    <el-dialog
      v-model="reviewDialog.open"
      class="tm-dialog"
      :title="reviewDialog.game ? `复核第 ${reviewDialog.game.gameIndex} 局` : '复核对局'"
      width="620px"
      :close-on-click-modal="false"
      append-to-body
    >
      <form v-if="reviewDialog.game" class="stack" @submit.prevent="submitReview">
        <div class="ref-review__map">
          <SlotTicket v-if="reviewDialog.game.label" :category="reviewDialog.game.category" :label="reviewDialog.game.label" />
          <span class="break-anywhere">{{ reviewDialog.game.title || `谱面 #${reviewDialog.game.beatmapId}` }}</span>
          <span class="tm-xs tm-muted tm-num">{{ reviewDialog.game.mods || '' }}</span>
        </div>
        <fieldset class="ref-review__statuses">
          <legend class="ref-field__label">裁定状态</legend>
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
          <span class="ref-field__label">胜者</span>
          <el-select v-model="reviewDialog.winner">
            <el-option :value="0" label="自动（按分数高者）" />
            <el-option v-if="e1" :value="e1.entrantId" :label="`A · ${e1.displayName}`" />
            <el-option v-if="e2" :value="e2.entrantId" :label="`B · ${e2.displayName}`" />
          </el-select>
        </label>
        <label class="ref-field">
          <span class="ref-field__label">复核备注</span>
          <el-input v-model="reviewDialog.reviewNote" type="textarea" :autosize="{ minRows: 2, maxRows: 4 }" maxlength="500" show-word-limit placeholder="例如：掉线裁定，保留成绩" />
        </label>
        <p class="ref-outcome" :class="reviewOutcome.error ? 'is-danger' : reviewOutcome.counted ? 'is-counted' : 'is-excluded'">
          <TmIcon :name="reviewOutcome.error ? 'alert' : reviewOutcome.counted ? 'check' : 'info'" :size="15" />
          {{ reviewOutcome.text }}
        </p>
        <p v-if="reviewDialog.error" class="ref-alert is-danger" role="alert"><TmIcon name="alert" :size="16" /> <span>{{ reviewDialog.error }}</span></p>
      </form>
      <template #footer>
        <div class="dialog-foot">
          <TmButton variant="ghost" @click="reviewDialog.open = false">取消</TmButton>
          <TmButton variant="primary" :loading="busy === 'review'" @click="submitReview">保存裁定</TmButton>
        </div>
      </template>
    </el-dialog>

    <!-- Forfeit -->
    <el-dialog v-model="forfeitDialog.open" class="tm-dialog" title="判定弃权" width="520px" append-to-body>
      <form class="stack" @submit.prevent="submitForfeit">
        <p class="tm-sm tm-secondary">弃权会立即结束比赛，并为胜者执行晋级 / 败者组落位，无法撤销。</p>
        <fieldset class="ref-review__statuses">
          <legend class="ref-field__label">胜者</legend>
          <label v-for="side in [1, 2]" :key="side" class="ref-radio" :class="{ 'is-active': forfeitDialog.winner === (side === 1 ? e1 : e2)?.entrantId }">
            <input v-model="forfeitDialog.winner" type="radio" name="forfeit-winner" :value="(side === 1 ? e1 : e2)?.entrantId" :disabled="!(side === 1 ? e1 : e2)" />
            <span class="ref-radio__body ref-radio__body--row">
              <span class="side-chip" :class="side === 1 ? 'side-chip--a' : 'side-chip--b'">{{ sideLetter(side) }}</span>
              <strong>{{ nameOfSide(side) }}</strong>
            </span>
          </label>
        </fieldset>
        <label class="ref-field">
          <span class="ref-field__label">原因</span>
          <el-input v-model="forfeitDialog.reason" type="textarea" :autosize="{ minRows: 2, maxRows: 4 }" maxlength="500" show-word-limit placeholder="例如：对手未到场" />
        </label>
        <p v-if="forfeitDialog.error" class="ref-alert is-danger" role="alert"><TmIcon name="alert" :size="16" /> <span>{{ forfeitDialog.error }}</span></p>
      </form>
      <template #footer>
        <div class="dialog-foot">
          <TmButton variant="ghost" @click="forfeitDialog.open = false">取消</TmButton>
          <el-button type="danger" :loading="busy === 'forfeit'" @click="submitForfeit">确认弃权</el-button>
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
  font-size: 0.6875rem;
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
  font-size: 0.6875rem;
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
  font-size: 0.6875rem;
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
