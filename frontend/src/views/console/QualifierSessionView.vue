<script setup>
import { computed, nextTick, reactive, ref, watch } from 'vue'
import { onBeforeRouteLeave, useRoute } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { qualifiers as qualifiersApi, tournaments as tournamentsApi, toApiError } from '@/api'
import { useMediaQuery } from '@/composables/useMediaQuery'
import { OSU_MATCH_URL, QUALIFIER_SESSION_STATUS_LABELS, sortSlots } from '@/utils/labels'
import { formatDateTime, formatDecimal, formatScore } from '@/utils/format'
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
const sid = computed(() => String(route.params.sessionId))
const backTo = computed(() => ({ name: 'console-qualifiers', params: { id: tid.value } }))
const standingsTo = computed(() => ({ name: 'tournament-standings', params: { id: tid.value } }))

const MAX_SCORE = 9999999999

function describeError(e, fallback = '操作失败，请稍后重试') {
  const err = toApiError(e)
  if (err.code === 'ABORTED') return ''
  if (err.status === 401) return '登录状态已失效，请重新登录后再试'
  if (err.status === 403) return '你没有该赛事的资格赛管理权限（需要 HOST / ADMIN / REFEREE）'
  if (err.status === 404) return '资格赛场次不存在，可能已被删除'
  if (err.code === 'TOURNAMENT_ARCHIVED') return '赛事已归档，成绩不可再修改'
  if (err.code === 'OSU_API_NOT_CONFIGURED') return '服务器未配置 osu! API 凭据，mp 导入不可用；请使用手工录入。'
  if (err.status === 502 || err.status === 503) return `osu! 上游暂不可用：${err.message || '请稍后重试'}。手工录入不受影响。`
  return err.message || fallback
}

/* --------------------------------------------------------------- load */
const detail = ref(null)
const loading = ref(true)
const error = ref(null)
const lastUpdated = ref(null)
const myPermissions = ref(null)

const errorTitle = computed(() => {
  const s = error.value?.status
  if (s === 403) return '没有资格赛管理权限'
  if (s === 404) return '场次不存在'
  return '场次加载失败'
})

async function load({ silent = false } = {}) {
  if (!silent) loading.value = true
  try {
    const data = await qualifiersApi.detail(sid.value)
    if (data?.session && data.session.tournamentId != null && String(data.session.tournamentId) !== tid.value) {
      error.value = { status: 404, code: 'NOT_FOUND', message: '该场次不属于当前赛事' }
      detail.value = null
      return
    }
    detail.value = data
    error.value = null
    lastUpdated.value = new Date()
    if (!importForm.touched && data?.session?.mpLink) importForm.mpLink = data.session.mpLink
  } catch (e) {
    const err = toApiError(e)
    if (err.code === 'ABORTED') return
    if (!silent || !detail.value) error.value = err
    else ElMessage.error(describeError(err, '刷新场次失败'))
  } finally {
    loading.value = false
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
const canEdit = computed(
  () => !myPermissions.value || myPermissions.value.includes('qualifier') || myPermissions.value.includes('manage'),
)

const session = computed(() => detail.value?.session || null)
const slots = computed(() => sortSlots(detail.value?.slots || []))
const entrants = computed(() => detail.value?.entrants || [])
const scoreMap = computed(() => {
  const map = new Map()
  for (const s of detail.value?.scores || []) map.set(`${s.entrantId}:${s.slotId}`, s)
  return map
})
const cell = (entrantId, slotId) => scoreMap.value.get(`${entrantId}:${slotId}`) || null

const rows = computed(() =>
  entrants.value.map((e) => {
    let total = 0
    let filled = 0
    for (const s of slots.value) {
      const c = cell(e.entrantId, s.id)
      if (c) {
        total += Number(c.score) || 0
        filled += 1
      }
    }
    return { ...e, total, filled }
  }),
)

const search = ref('')
const sortBy = ref('total')
const visibleRows = computed(() => {
  const q = search.value.trim().toLowerCase()
  let list = rows.value
  if (q) list = list.filter((r) => String(r.displayName || '').toLowerCase().includes(q) || String(r.osuUserId || '').includes(q))
  const sorted = [...list]
  if (sortBy.value === 'total') sorted.sort((a, b) => b.total - a.total || String(a.displayName).localeCompare(String(b.displayName)))
  else if (sortBy.value === 'missing') sorted.sort((a, b) => a.filled - b.filled || String(a.displayName).localeCompare(String(b.displayName)))
  else sorted.sort((a, b) => String(a.displayName).localeCompare(String(b.displayName)))
  return sorted
})

const expected = computed(() => entrants.value.length * slots.value.length)
const filledCount = computed(() => {
  let n = 0
  for (const r of rows.value) n += r.filled
  return n
})
const completion = computed(() => (expected.value ? Math.round((filledCount.value / expected.value) * 100) : 0))
const sourceMix = computed(() => {
  let manual = 0
  let mp = 0
  for (const s of detail.value?.scores || []) {
    if (s.source === 'MP_IMPORT') mp += 1
    else manual += 1
  }
  return { manual, mp }
})

/* ----------------------------------------------------- status changes */
const NEXT = { SCHEDULED: ['LIVE', 'VOID'], LIVE: ['COMPLETED', 'VOID'], COMPLETED: ['VOID'], VOID: [] }
const TRANSITION_TEXT = { LIVE: '开始场次', COMPLETED: '标记完成', VOID: '作废场次' }
const transitions = computed(() => (session.value ? NEXT[session.value.status] || [] : []))
const statusBusy = ref('')

async function changeStatus(status) {
  if (status === 'VOID') {
    try {
      await ElMessageBox.confirm(
        '作废后，该场次的全部成绩不再参与种子计算，且无法恢复为其他状态。确定作废吗？',
        '作废资格赛场次',
        { confirmButtonText: '作废', cancelButtonText: '取消', type: 'warning', confirmButtonClass: 'el-button--danger' },
      )
    } catch {
      return
    }
  }
  statusBusy.value = status
  try {
    await qualifiersApi.updateSession(sid.value, { status })
    ElMessage.success(`场次状态已更新为「${QUALIFIER_SESSION_STATUS_LABELS[status] || status}」`)
  } catch (e) {
    const err = toApiError(e)
    if (err.status === 409) ElMessage.error(`无法变更状态：${err.message || '当前状态不允许此操作'}`)
    else ElMessage.error(describeError(err, '状态变更失败'))
  } finally {
    statusBusy.value = ''
    await load({ silent: true })
  }
}

/* ------------------------------------------------------ edit session */
const sessionDialog = reactive({ open: false, saving: false, name: '', mpLink: '', playedAt: null, errors: {} })
function openSessionEdit() {
  const s = session.value
  sessionDialog.name = s?.name || ''
  sessionDialog.mpLink = s?.mpLink || ''
  sessionDialog.playedAt = s?.playedAt || null
  sessionDialog.errors = {}
  sessionDialog.open = true
}
async function saveSession() {
  const s = session.value
  const errors = {}
  const name = sessionDialog.name.trim()
  if (!name) errors.name = '请填写场次名称'
  else if (name.length > 80) errors.name = '场次名称不能超过 80 个字符'
  if (sessionDialog.mpLink.length > 255) errors.mpLink = 'mp link 过长'
  sessionDialog.errors = errors
  if (Object.keys(errors).length) return
  const body = {}
  if (name !== (s.name || '')) body.name = name
  if (sessionDialog.mpLink.trim() !== (s.mpLink || '')) body.mpLink = sessionDialog.mpLink.trim()
  if (sessionDialog.playedAt && sessionDialog.playedAt !== s.playedAt) body.playedAt = sessionDialog.playedAt
  if (!Object.keys(body).length) {
    sessionDialog.open = false
    return
  }
  sessionDialog.saving = true
  try {
    await qualifiersApi.updateSession(sid.value, body)
    ElMessage.success('场次信息已更新')
    sessionDialog.open = false
    importForm.touched = false
    await load({ silent: true })
  } catch (e) {
    const err = toApiError(e)
    sessionDialog.errors = { ...err.fieldErrors }
    if (!Object.keys(err.fieldErrors).length) ElMessage.error(describeError(err, '保存场次失败'))
  } finally {
    sessionDialog.saving = false
  }
}

/* ------------------------------------------------------------ import */
const importForm = reactive({ mpLink: '', touched: false, loading: false, error: '', summary: null })
async function runImport() {
  const link = importForm.mpLink.trim()
  importForm.error = ''
  if (!link) {
    importForm.error = '请输入 mp link 或纯数字房间 ID'
    return
  }
  importForm.loading = true
  try {
    importForm.summary = await qualifiersApi.importSession(sid.value, link)
    ElMessage.success(`导入完成：写入 ${importForm.summary?.imported ?? 0} 条成绩`)
  } catch (e) {
    const err = toApiError(e)
    if (err.code === 'ABORTED') return
    importForm.error =
      err.status === 400 ? err.fieldErrors.mpLink || err.message || 'mp link 格式不正确' : describeError(err, '导入失败')
  } finally {
    importForm.loading = false
    await load({ silent: true })
  }
}

/* ---------------------------------------------------- score editor */
const editor = reactive({ open: false, entrant: null, focusSlotId: null, rows: [], savingAll: false })

function toFormRow(slot, entrantId) {
  const c = cell(entrantId, slot.id)
  const values = {
    score: c ? Number(c.score) : null,
    accuracy: c && c.accuracy != null ? Number(c.accuracy) : null,
    maxCombo: c && c.maxCombo != null ? Number(c.maxCombo) : null,
    mods: c?.mods || '',
  }
  return reactive({
    slot,
    ...values,
    original: { ...values },
    exists: !!c,
    source: c?.source || null,
    gameIndex: c?.gameIndex ?? null,
    saving: false,
    deleting: false,
    error: '',
    saved: false,
  })
}

async function openEditor(entrant, focusSlotId = null) {
  editor.entrant = entrant
  editor.focusSlotId = focusSlotId
  editor.rows = slots.value.map((s) => toFormRow(s, entrant.entrantId))
  editor.open = true
  if (focusSlotId) {
    await nextTick()
    setTimeout(() => {
      const el = document.getElementById(`qs-edit-${focusSlotId}`)
      if (el) {
        el.scrollIntoView({ block: 'center', behavior: 'smooth' })
        const input = el.querySelector('input')
        if (input) input.focus()
      }
    }, 220)
  }
}

const isDirty = (r) =>
  r.score !== r.original.score ||
  r.accuracy !== r.original.accuracy ||
  r.maxCombo !== r.original.maxCombo ||
  (r.mods || '').trim().toUpperCase() !== (r.original.mods || '').trim().toUpperCase()
const dirtyRows = computed(() => editor.rows.filter((r) => isDirty(r) && r.score !== null && r.score !== undefined))
const anyDirty = computed(() => editor.rows.some(isDirty))

function validateRow(r) {
  if (r.score === null || r.score === undefined) return '请填写分数'
  if (!Number.isInteger(r.score) || r.score < 0 || r.score > MAX_SCORE) return '分数需为 0–9,999,999,999 的整数'
  if (r.accuracy != null && (r.accuracy < 0 || r.accuracy > 100)) return '准确率需在 0–100 之间'
  if (r.maxCombo != null && (!Number.isInteger(r.maxCombo) || r.maxCombo < 0 || r.maxCombo > 100000)) return '最大连击需为 0–100000 的整数'
  if ((r.mods || '').trim().length > 64) return 'mods 不能超过 64 个字符'
  return ''
}

async function saveRow(r, { reload = true } = {}) {
  r.error = validateRow(r)
  r.saved = false
  if (r.error) return false
  r.saving = true
  const body = {
    score: r.score,
    accuracy: r.accuracy != null ? Math.round(r.accuracy * 10000) / 10000 : null,
    maxCombo: r.maxCombo != null ? r.maxCombo : null,
    mods: (r.mods || '').trim() ? r.mods.trim().toUpperCase() : null,
  }
  try {
    const saved = await qualifiersApi.upsertScore(sid.value, editor.entrant.entrantId, r.slot.id, body)
    r.mods = body.mods || ''
    r.accuracy = body.accuracy
    r.original = { score: r.score, accuracy: r.accuracy, maxCombo: r.maxCombo, mods: r.mods }
    r.exists = true
    r.source = saved?.source || 'MANUAL'
    r.saved = true
    if (reload) await load({ silent: true })
    return true
  } catch (e) {
    const err = toApiError(e)
    r.error = Object.values(err.fieldErrors || {})[0] || describeError(err, '保存失败')
    return false
  } finally {
    r.saving = false
  }
}

async function saveAll() {
  const list = dirtyRows.value
  if (!list.length) return
  editor.savingAll = true
  let ok = 0
  for (const r of list) {
    if (await saveRow(r, { reload: false })) ok += 1
  }
  editor.savingAll = false
  await load({ silent: true })
  if (ok === list.length) ElMessage.success(`已保存 ${ok} 条成绩`)
  else ElMessage.warning(`已保存 ${ok} / ${list.length} 条，失败项已在对应槽位标出`)
}

function resetRow(r) {
  Object.assign(r, { ...r.original, error: '', saved: false })
}

async function deleteRow(r) {
  if (!r.exists) {
    resetRow(r)
    return
  }
  try {
    await ElMessageBox.confirm(
      `确定删除 ${editor.entrant.displayName} 在 ${r.slot.label} 的成绩（${formatScore(r.original.score)}）吗？`,
      '删除成绩',
      { confirmButtonText: '删除', cancelButtonText: '取消', type: 'warning', confirmButtonClass: 'el-button--danger' },
    )
  } catch {
    return
  }
  r.deleting = true
  r.error = ''
  try {
    await qualifiersApi.deleteScore(sid.value, editor.entrant.entrantId, r.slot.id)
    const empty = { score: null, accuracy: null, maxCombo: null, mods: '' }
    Object.assign(r, empty, { original: { ...empty }, exists: false, source: null, saved: false })
    ElMessage.success(`已删除 ${r.slot.label} 成绩`)
    await load({ silent: true })
  } catch (e) {
    r.error = describeError(e, '删除失败')
  } finally {
    r.deleting = false
  }
}

async function closeEditor(done) {
  if (anyDirty.value && !editor.savingAll) {
    try {
      await ElMessageBox.confirm('有尚未保存的成绩修改，关闭后将丢失。', '放弃修改', {
        confirmButtonText: '放弃修改',
        cancelButtonText: '继续编辑',
        type: 'warning',
      })
    } catch {
      return
    }
  }
  if (typeof done === 'function') done()
  else editor.open = false
}

onBeforeRouteLeave(async () => {
  if (!editor.open || !anyDirty.value) return true
  try {
    await ElMessageBox.confirm('有尚未保存的成绩修改，离开后将丢失。', '放弃修改', {
      confirmButtonText: '离开',
      cancelButtonText: '继续编辑',
      type: 'warning',
    })
    return true
  } catch {
    return false
  }
})

/* ------------------------------------------------------------- misc */
const expandedCards = ref(new Set())
function toggleCard(id) {
  const next = new Set(expandedCards.value)
  if (next.has(id)) next.delete(id)
  else next.add(id)
  expandedCards.value = next
}

function accText(v) {
  return v === null || v === undefined ? '' : `${formatDecimal(v, 2)}%`
}

watch(
  sid,
  () => {
    detail.value = null
    importForm.summary = null
    importForm.touched = false
    importForm.mpLink = ''
    load()
    loadPermissions()
  },
  { immediate: true },
)
</script>

<template>
  <div class="qs container container--wide page-section">
    <nav class="qs__crumbs" aria-label="面包屑">
      <TmButton variant="link" size="sm" icon-left="arrowLeft" :to="backTo">返回资格赛</TmButton>
      <span class="tm-eyebrow">CONSOLE / QUALIFIER SESSION · #{{ sid }}</span>
    </nav>

    <div v-if="loading && !detail" class="stack">
      <LoadingSkeleton variant="header" />
      <LoadingSkeleton variant="table" :count="6" />
    </div>

    <ErrorState v-else-if="error && !detail" :title="errorTitle" :error="describeError(error, '请稍后重试')" @retry="load()">
      <TmButton size="sm" :to="backTo">返回资格赛</TmButton>
    </ErrorState>

    <template v-else-if="session">
      <!-- Hero -->
      <header class="qs-hero panel ticket-lg">
        <div class="qs-hero__main">
          <p class="tm-eyebrow">资格赛 QUALIFIERS · {{ session.stageName || '—' }}</p>
          <h1 class="tm-h1 qs-hero__title break-anywhere">{{ session.name }}</h1>
          <div class="cluster qs-hero__meta">
            <StatusStamp type="session" :status="session.status" size="lg" />
            <span class="tm-sm tm-num">
              <TmIcon name="clock" :size="14" /> {{ session.playedAt ? `${formatDateTime(session.playedAt)} UTC+8` : '时间待定' }}
            </span>
            <a v-if="OSU_MATCH_URL(session.mpLink)" class="tm-sm qs-hero__mp" :href="OSU_MATCH_URL(session.mpLink)" target="_blank" rel="noopener noreferrer">
              mp #{{ session.mpMatchId || session.mpLink }} <TmIcon name="external" :size="13" />
            </a>
            <span v-if="session.createdByUsername" class="tm-xs tm-muted">由 {{ session.createdByUsername }} 创建</span>
          </div>
        </div>
        <div class="qs-hero__actions">
          <TmButton variant="ghost" size="sm" icon-left="refresh" :loading="loading" @click="load({ silent: true })">刷新</TmButton>
          <TmButton variant="secondary" size="sm" icon-left="pencil" :disabled="!canEdit || session.status === 'VOID'" @click="openSessionEdit">编辑场次</TmButton>
          <TmButton
            v-for="t in transitions"
            :key="t"
            :variant="t === 'VOID' ? 'danger' : t === 'LIVE' ? 'signal' : 'primary'"
            size="sm"
            :icon-left="t === 'VOID' ? 'ban' : t === 'LIVE' ? 'broadcast' : 'check'"
            :loading="statusBusy === t"
            :disabled="!canEdit || (!!statusBusy && statusBusy !== t)"
            @click="changeStatus(t)"
          >{{ TRANSITION_TEXT[t] }}</TmButton>
        </div>
      </header>

      <p v-if="!canEdit" class="qs-note" role="note">
        <TmIcon name="info" :size="16" /> 你在该赛事没有资格赛管理权限，修改操作会被服务器拒绝。
      </p>
      <p v-if="session.status === 'VOID'" class="qs-note" role="note">
        <TmIcon name="ban" :size="16" /> 该场次已作废，其成绩不参与种子计算。
      </p>

      <!-- Stats strip -->
      <dl class="qs-stats">
        <div>
          <dt>参赛者</dt>
          <dd class="tm-num">{{ entrants.length }}</dd>
        </div>
        <div>
          <dt>计分槽位</dt>
          <dd class="tm-num">{{ slots.length }}</dd>
        </div>
        <div>
          <dt>已录入</dt>
          <dd class="tm-num">{{ filledCount }}<span class="tm-muted"> / {{ expected }}</span></dd>
        </div>
        <div class="qs-stats__progress">
          <dt>完成度</dt>
          <dd class="tm-num">{{ completion }}%</dd>
          <span class="qs-bar" aria-hidden="true"><span :style="{ width: `${completion}%` }" /></span>
        </div>
        <div>
          <dt>来源</dt>
          <dd class="tm-num qs-stats__src">MP {{ sourceMix.mp }} · 手工 {{ sourceMix.manual }}</dd>
        </div>
      </dl>

      <!-- 01 Import -->
      <section class="qs-section" aria-labelledby="qs-import-h">
        <SectionHeading id="qs-import-h" index="01" eyebrow="MP IMPORT" title="导入 osu! 多人房间" :level="2"
          description="按 beatmap_id 匹配本赛段图池槽位、按 osu! 用户 ID 匹配参赛者；同一槽位重复局以最后一局覆盖，不在图池的局视为暖场忽略。" />
        <div class="panel panel--pad qs-import">
          <form class="qs-import__form" @submit.prevent="runImport">
            <label class="qs-field qs-import__input">
              <span class="qs-field__label">mp link 或房间 ID</span>
              <el-input
                v-model="importForm.mpLink"
                placeholder="https://osu.ppy.sh/community/matches/12345 或 12345"
                clearable
                :disabled="!canEdit"
                @input="importForm.touched = true"
              />
            </label>
            <TmButton type="submit" variant="primary" icon-left="refresh" :loading="importForm.loading" :disabled="!canEdit">导入成绩</TmButton>
          </form>
          <p v-if="importForm.error" class="qs-alert is-danger" role="alert">
            <TmIcon name="alert" :size="16" /> <span>{{ importForm.error }}</span>
          </p>
          <div v-if="importForm.summary" class="qs-summary" role="status">
            <p class="qs-summary__head">
              <TmIcon name="check" :size="16" /> 导入完成
              <a v-if="OSU_MATCH_URL(importForm.summary.mpLink)" :href="OSU_MATCH_URL(importForm.summary.mpLink)" target="_blank" rel="noopener noreferrer" class="tm-num">
                mp #{{ importForm.summary.matchId }}
              </a>
            </p>
            <dl class="qs-summary__grid">
              <div v-if="importForm.summary.gamesFetched != null"><dt>读取对局</dt><dd class="tm-num">{{ importForm.summary.gamesFetched }}</dd></div>
              <div class="is-good"><dt>写入成绩</dt><dd class="tm-num">{{ importForm.summary.imported ?? 0 }}</dd></div>
              <div><dt>覆盖旧成绩</dt><dd class="tm-num">{{ importForm.summary.overwritten ?? 0 }}</dd></div>
              <div><dt>暖场忽略</dt><dd class="tm-num">{{ importForm.summary.ignoredWarmup ?? 0 }}</dd></div>
              <div :class="{ 'is-warn': importForm.summary.ignoredUnmatched }"><dt>未匹配成绩</dt><dd class="tm-num">{{ importForm.summary.ignoredUnmatched ?? 0 }}</dd></div>
            </dl>
            <p v-if="importForm.summary.unmatchedOsuUserIds?.length" class="qs-alert is-warning">
              <TmIcon name="alert" :size="16" />
              <span>
                以下 osu! 用户不在本赛事参赛名单中，成绩未计入：
                <span class="tm-num">{{ importForm.summary.unmatchedOsuUserIds.join('、') }}</span>
              </span>
            </p>
          </div>
        </div>
      </section>

      <!-- 02 Score grid -->
      <section class="qs-section" aria-labelledby="qs-grid-h">
        <SectionHeading id="qs-grid-h" index="02" eyebrow="SCORE ENTRY" title="成绩录入" :level="2"
          description="点击单元格或「录入」按钮，按参赛者逐行编辑分数、准确率、最大连击与 mods。" />

        <EmptyState v-if="!slots.length" icon="music" title="资格赛图池还没有槽位" description="先在赛段与图池中为资格赛赛段添加槽位，才能录入成绩。">
          <TmButton size="sm" :to="{ name: 'console-stages', params: { id: tid } }">前往赛段与图池</TmButton>
        </EmptyState>
        <EmptyState v-else-if="!entrants.length" icon="users" title="还没有可录入的参赛者" description="报名或战队审核通过后，参赛者会出现在这里。" />

        <template v-else>
          <div class="qs-toolbar">
            <el-input v-model="search" class="qs-toolbar__search" placeholder="搜索参赛者 / osu! ID" clearable>
              <template #prefix><TmIcon name="search" :size="15" /></template>
            </el-input>
            <el-select v-model="sortBy" class="qs-toolbar__sort" aria-label="排序">
              <el-option label="按总分" value="total" />
              <el-option label="按缺失成绩" value="missing" />
              <el-option label="按名称" value="name" />
            </el-select>
            <span v-if="lastUpdated" class="tm-xs tm-muted tm-num">更新于 {{ lastUpdated.toLocaleTimeString('zh-CN', { hour12: false }) }}</span>
          </div>

          <EmptyState v-if="!visibleRows.length" compact icon="search" title="没有匹配的参赛者" description="换个关键词试试。">
            <TmButton size="sm" @click="search = ''">清除搜索</TmButton>
          </EmptyState>

          <!-- Desktop matrix -->
          <div v-else-if="wide" class="qs-grid-wrap panel">
            <table class="qs-grid">
              <thead>
                <tr>
                  <th scope="col" class="qs-grid__name">参赛者</th>
                  <th v-for="s in slots" :key="s.id" scope="col" class="qs-grid__slot" :title="`${s.artist || ''} — ${s.title || ''} [${s.version || ''}]`">
                    <SlotTicket :category="s.category" :label="s.label" size="sm" />
                  </th>
                  <th scope="col" class="qs-grid__total">总分</th>
                  <th scope="col" class="qs-grid__act"><span class="sr-only">操作</span></th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="r in visibleRows" :key="r.entrantId">
                  <th scope="row" class="qs-grid__name">
                    <span class="qs-grid__entrant break-anywhere">{{ r.displayName }}</span>
                    <span class="tm-xs tm-muted tm-num">{{ r.kind === 'TEAM' ? '战队' : r.osuUserId ? `#${r.osuUserId}` : '' }}</span>
                  </th>
                  <td v-for="s in slots" :key="s.id" class="qs-grid__cell">
                    <button
                      type="button"
                      class="qs-cell"
                      :class="{ 'is-empty': !cell(r.entrantId, s.id), 'is-mp': cell(r.entrantId, s.id)?.source === 'MP_IMPORT' }"
                      :disabled="!canEdit"
                      :aria-label="`${r.displayName} ${s.label}：${cell(r.entrantId, s.id) ? formatScore(cell(r.entrantId, s.id).score) : '未录入'}，点击编辑`"
                      @click="openEditor(r, s.id)"
                    >
                      <template v-if="cell(r.entrantId, s.id)">
                        <span class="qs-cell__score tm-num">{{ formatScore(cell(r.entrantId, s.id).score) }}</span>
                        <span class="qs-cell__sub tm-num">
                          {{ accText(cell(r.entrantId, s.id).accuracy) }}
                          <span class="qs-src">{{ cell(r.entrantId, s.id).source === 'MP_IMPORT' ? 'MP' : '手工' }}</span>
                        </span>
                      </template>
                      <span v-else class="qs-cell__empty">—</span>
                    </button>
                  </td>
                  <td class="qs-grid__total">
                    <span class="tm-num qs-total">{{ formatScore(r.total) }}</span>
                    <span class="tm-xs tm-muted tm-num" :class="{ 'qs-missing': r.filled < slots.length }">{{ r.filled }}/{{ slots.length }}</span>
                  </td>
                  <td class="qs-grid__act">
                    <TmButton variant="ghost" size="sm" icon-left="pencil" :disabled="!canEdit" :aria-label="`编辑 ${r.displayName} 整行成绩`" @click="openEditor(r)">整行</TmButton>
                  </td>
                </tr>
              </tbody>
            </table>
          </div>

          <!-- Mobile cards -->
          <ul v-else class="qs-cards">
            <li v-for="r in visibleRows" :key="r.entrantId" class="qs-card panel">
              <button
                type="button"
                class="qs-card__head"
                :aria-expanded="expandedCards.has(r.entrantId)"
                @click="toggleCard(r.entrantId)"
              >
                <span class="qs-card__name">
                  <strong class="break-anywhere">{{ r.displayName }}</strong>
                  <span class="tm-xs tm-muted tm-num" :class="{ 'qs-missing': r.filled < slots.length }">{{ r.filled }}/{{ slots.length }} 已录入</span>
                </span>
                <span class="tm-num qs-total">{{ formatScore(r.total) }}</span>
                <TmIcon name="chevronDown" :size="18" class="qs-card__chev" :class="{ 'is-open': expandedCards.has(r.entrantId) }" />
              </button>
              <div v-if="expandedCards.has(r.entrantId)" class="qs-card__body">
                <ul class="qs-card__slots">
                  <li v-for="s in slots" :key="s.id">
                    <SlotTicket :category="s.category" :label="s.label" size="sm" />
                    <span class="tm-num qs-card__score" :class="{ 'tm-muted': !cell(r.entrantId, s.id) }">
                      {{ cell(r.entrantId, s.id) ? formatScore(cell(r.entrantId, s.id).score) : '未录入' }}
                    </span>
                    <span class="tm-xs tm-muted tm-num">
                      {{ cell(r.entrantId, s.id) ? accText(cell(r.entrantId, s.id).accuracy) : '' }}
                      <span v-if="cell(r.entrantId, s.id)" class="qs-src">{{ cell(r.entrantId, s.id).source === 'MP_IMPORT' ? 'MP' : '手工' }}</span>
                    </span>
                  </li>
                </ul>
                <TmButton variant="primary" size="sm" block icon-left="pencil" :disabled="!canEdit" @click="openEditor(r)">录入 / 修改成绩</TmButton>
              </div>
            </li>
          </ul>
        </template>
      </section>

      <p class="qs-foot tm-xs tm-muted">
        成绩会实时影响
        <RouterLink :to="standingsTo">资格赛榜单</RouterLink>
        的临时排名；正式种子需在资格赛页面生成。
      </p>
    </template>

    <!-- Entrant score editor -->
    <el-dialog
      v-model="editor.open"
      class="tm-dialog"
      :title="editor.entrant ? `录入成绩 · ${editor.entrant.displayName}` : '录入成绩'"
      width="760px"
      :before-close="closeEditor"
      :close-on-click-modal="false"
      append-to-body
    >
      <p class="tm-xs tm-muted qs-ed__hint">分数必填；准确率 0–100（%），mods 如 HD、HDHR、NF。每个槽位可单独保存，也可「保存全部修改」。</p>
      <ul class="qs-ed">
        <li
          v-for="r in editor.rows"
          :id="`qs-edit-${r.slot.id}`"
          :key="r.slot.id"
          class="qs-ed__row"
          :class="{ 'is-focus': editor.focusSlotId === r.slot.id, 'is-dirty': isDirty(r), 'has-error': r.error }"
        >
          <div class="qs-ed__slot">
            <SlotTicket :category="r.slot.category" :label="r.slot.label" size="md" />
            <span class="qs-ed__map" :title="`${r.slot.artist || ''} — ${r.slot.title || ''}`">{{ r.slot.title || '—' }} <span class="tm-muted">[{{ r.slot.version || '—' }}]</span></span>
            <span v-if="r.exists" class="qs-src">{{ r.source === 'MP_IMPORT' ? `MP${r.gameIndex != null ? ` #${r.gameIndex}` : ''}` : '手工' }}</span>
          </div>
          <div class="qs-ed__fields">
            <label class="qs-field">
              <span class="qs-field__label">分数</span>
              <el-input-number v-model="r.score" :min="0" :max="MAX_SCORE" :step="1" :precision="0" :controls="false" placeholder="1000000" />
            </label>
            <label class="qs-field">
              <span class="qs-field__label">准确率 %</span>
              <el-input-number v-model="r.accuracy" :min="0" :max="100" :step="0.01" :precision="2" :controls="false" placeholder="98.50" />
            </label>
            <label class="qs-field">
              <span class="qs-field__label">最大连击</span>
              <el-input-number v-model="r.maxCombo" :min="0" :max="100000" :step="1" :precision="0" :controls="false" placeholder="—" />
            </label>
            <label class="qs-field">
              <span class="qs-field__label">Mods</span>
              <el-input v-model="r.mods" maxlength="64" placeholder="NM" />
            </label>
          </div>
          <div class="qs-ed__actions">
            <span v-if="r.error" class="qs-ed__err" role="alert">{{ r.error }}</span>
            <span v-else-if="r.saved && !isDirty(r)" class="qs-ed__ok"><TmIcon name="check" :size="14" /> 已保存</span>
            <span v-else-if="isDirty(r)" class="qs-ed__dirty">● 未保存</span>
            <TmButton v-if="isDirty(r) && r.exists" variant="ghost" size="sm" @click="resetRow(r)">还原</TmButton>
            <TmButton
              v-if="r.exists"
              variant="danger"
              size="sm"
              icon-left="close"
              :loading="r.deleting"
              :aria-label="`删除 ${r.slot.label} 成绩`"
              @click="deleteRow(r)"
            >删除</TmButton>
            <TmButton variant="secondary" size="sm" :loading="r.saving" :disabled="!isDirty(r) || editor.savingAll" @click="saveRow(r)">保存</TmButton>
          </div>
        </li>
      </ul>
      <template #footer>
        <div class="dialog-foot">
          <span class="tm-xs tm-muted">{{ dirtyRows.length ? `${dirtyRows.length} 个槽位待保存` : '没有未保存的修改' }}</span>
          <TmButton variant="ghost" @click="closeEditor()">关闭</TmButton>
          <TmButton variant="primary" :loading="editor.savingAll" :disabled="!dirtyRows.length" @click="saveAll">保存全部修改</TmButton>
        </div>
      </template>
    </el-dialog>

    <!-- Session edit -->
    <el-dialog v-model="sessionDialog.open" class="tm-dialog" title="编辑场次" width="520px" append-to-body>
      <form class="stack" @submit.prevent="saveSession">
        <label class="qs-field">
          <span class="qs-field__label">场次名称</span>
          <el-input v-model="sessionDialog.name" maxlength="80" show-word-limit />
          <span v-if="sessionDialog.errors.name" class="qs-field__err">{{ sessionDialog.errors.name }}</span>
        </label>
        <label class="qs-field">
          <span class="qs-field__label">mp link（可选）</span>
          <el-input v-model="sessionDialog.mpLink" placeholder="https://osu.ppy.sh/community/matches/12345" clearable />
          <span v-if="sessionDialog.errors.mpLink" class="qs-field__err">{{ sessionDialog.errors.mpLink }}</span>
        </label>
        <label class="qs-field">
          <span class="qs-field__label">进行时间（UTC+8）</span>
          <el-date-picker
            v-model="sessionDialog.playedAt"
            type="datetime"
            value-format="YYYY-MM-DDTHH:mm:ss"
            format="YYYY-MM-DD HH:mm"
            placeholder="选择时间"
            :clearable="false"
          />
          <span v-if="sessionDialog.errors.playedAt" class="qs-field__err">{{ sessionDialog.errors.playedAt }}</span>
        </label>
      </form>
      <template #footer>
        <div class="dialog-foot">
          <TmButton variant="ghost" @click="sessionDialog.open = false">取消</TmButton>
          <TmButton variant="primary" :loading="sessionDialog.saving" @click="saveSession">保存</TmButton>
        </div>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.qs {
  display: flex;
  flex-direction: column;
  gap: 24px;
}

.qs__crumbs {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 8px 16px;
}

.qs-hero {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-end;
  justify-content: space-between;
  gap: 20px;
  padding: 22px 24px;
  border-top: 4px solid var(--signal-strong);
}

.qs-hero__main {
  flex: 1 1 360px;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.qs-hero__title {
  margin: 0;
}

.qs-hero__meta {
  --cluster-gap: 8px 14px;
}

.qs-hero__meta .tm-sm {
  display: inline-flex;
  align-items: center;
  gap: 4px;
}

.qs-hero__mp {
  font-family: var(--font-mono);
}

.qs-hero__actions {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.qs-note {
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

/* Stats */
.qs-stats {
  display: grid;
  grid-template-columns: repeat(5, minmax(0, 1fr));
  margin: 0;
  border: 1px solid var(--border);
  border-radius: var(--radius-panel);
  background: var(--surface);
  overflow: hidden;
}

.qs-stats > div {
  position: relative;
  padding: 12px 16px;
  border-right: 1px solid var(--border);
  min-width: 0;
}

.qs-stats > div:last-child {
  border-right: 0;
}

.qs-stats dt {
  font-family: var(--font-mono);
  font-size: 0.6875rem;
  letter-spacing: 0.08em;
  text-transform: uppercase;
  color: var(--text-muted);
}

.qs-stats dd {
  margin: 2px 0 0;
  font-size: 1.375rem;
  font-weight: 700;
}

.qs-stats__src {
  font-size: 0.9375rem !important;
  padding-top: 5px;
}

.qs-bar {
  display: block;
  height: 4px;
  margin-top: 6px;
  background: var(--surface-3);
  border-radius: 2px;
  overflow: hidden;
}

.qs-bar span {
  display: block;
  height: 100%;
  background: var(--accent);
  transition: width var(--dur-3) var(--ease-out);
}

@media (max-width: 767px) {
  .qs-stats {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
  .qs-stats > div {
    border-bottom: 1px solid var(--border);
  }
  .qs-stats > div:nth-child(2n) {
    border-right: 0;
  }
  .qs-stats > div:last-child {
    grid-column: 1 / -1;
    border-bottom: 0;
  }
}

/* Fields */
.qs-field {
  display: flex;
  flex-direction: column;
  gap: 6px;
  min-width: 0;
}

.qs-field__label {
  font-size: 0.8125rem;
  font-weight: 600;
  color: var(--text-secondary);
}

.qs-field__err {
  font-size: 0.75rem;
  color: var(--danger-text);
}

.qs-field :deep(.el-input-number),
.qs-field :deep(.el-date-editor) {
  width: 100%;
}

/* Import */
.qs-import {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.qs-import__form {
  display: grid;
  grid-template-columns: minmax(0, 1fr) auto;
  align-items: end;
  gap: 10px;
}

@media (max-width: 599px) {
  .qs-import__form {
    grid-template-columns: 1fr;
  }
}

.qs-alert {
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

.qs-alert :deep(svg) {
  margin-top: 2px;
}

.qs-alert.is-danger {
  border-color: var(--danger-border);
  background: var(--danger-bg);
  color: var(--danger-text);
}

.qs-summary {
  display: flex;
  flex-direction: column;
  gap: 10px;
  padding: 14px;
  border: 1px solid var(--success-border);
  border-radius: var(--radius-control);
  background: var(--success-bg);
}

.qs-summary__head {
  display: flex;
  align-items: center;
  gap: 8px;
  font-weight: 700;
  color: var(--success-text);
}

.qs-summary__grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(120px, 1fr));
  gap: 8px;
  margin: 0;
}

.qs-summary__grid > div {
  padding: 8px 10px;
  background: var(--surface);
  border: 1px solid var(--border);
  border-radius: var(--radius-stamp);
}

.qs-summary__grid dt {
  font-size: 0.75rem;
  color: var(--text-muted);
}

.qs-summary__grid dd {
  margin: 0;
  font-size: 1.25rem;
  font-weight: 700;
}

.qs-summary__grid .is-good dd {
  color: var(--success-text);
}

.qs-summary__grid .is-warn dd {
  color: var(--warning-text);
}

/* Toolbar */
.qs-toolbar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 10px;
  margin-bottom: 12px;
}

.qs-toolbar__search {
  flex: 1 1 240px;
  max-width: 360px;
}

.qs-toolbar__sort {
  width: 150px;
}

/* Grid */
.qs-grid-wrap {
  overflow: auto;
  max-height: 72vh;
}

.qs-grid {
  border-collapse: separate;
  border-spacing: 0;
  width: 100%;
  font-size: 0.875rem;
}

.qs-grid thead th {
  position: sticky;
  top: 0;
  z-index: 2;
  background: var(--surface-2);
  padding: 10px 8px;
  border-bottom: 1px solid var(--border);
  font-family: var(--font-mono);
  font-size: 0.75rem;
  font-weight: 600;
  color: var(--text-muted);
  text-transform: uppercase;
  letter-spacing: 0.06em;
  white-space: nowrap;
}

.qs-grid td,
.qs-grid tbody th {
  border-bottom: 1px solid var(--border);
  padding: 4px;
  vertical-align: middle;
}

.qs-grid tbody tr:last-child > * {
  border-bottom: 0;
}

.qs-grid__name {
  position: sticky;
  left: 0;
  z-index: 1;
  min-width: 180px;
  max-width: 240px;
  text-align: left;
  background: var(--surface);
  box-shadow: inset -1px 0 0 var(--border);
  padding: 8px 12px !important;
}

.qs-grid thead .qs-grid__name {
  z-index: 3;
  background: var(--surface-2);
}

.qs-grid tbody th.qs-grid__name {
  display: table-cell;
  font-weight: 600;
}

.qs-grid__entrant {
  display: block;
  color: var(--text);
}

.qs-grid__slot {
  text-align: center;
  min-width: 104px;
}

.qs-grid__total {
  text-align: right;
  white-space: nowrap;
  padding: 8px 12px !important;
}

.qs-grid__total .tm-xs {
  display: block;
}

.qs-grid__act {
  text-align: right;
  padding-right: 10px !important;
}

.qs-grid tbody tr:hover td,
.qs-grid tbody tr:hover th {
  background: var(--surface-2);
}

.qs-cell {
  display: flex;
  flex-direction: column;
  align-items: flex-end;
  justify-content: center;
  width: 100%;
  min-height: 46px;
  padding: 4px 8px;
  border: 1px solid transparent;
  border-radius: var(--radius-control);
  background: transparent;
  color: var(--text);
  cursor: pointer;
  text-align: right;
}

.qs-cell:hover:not(:disabled) {
  border-color: var(--accent-border);
  background: var(--accent-subtle);
}

.qs-cell:focus-visible {
  outline: 2px solid var(--focus);
  outline-offset: 1px;
}

.qs-cell:disabled {
  cursor: default;
}

.qs-cell.is-empty {
  align-items: center;
}

.qs-cell__score {
  font-weight: 600;
}

.qs-cell__sub {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  font-size: 0.6875rem;
  color: var(--text-muted);
}

.qs-cell__empty {
  color: var(--text-disabled);
}

.qs-src {
  display: inline-block;
  padding: 0 4px;
  border: 1px solid var(--border-strong);
  border-radius: 2px;
  font-family: var(--font-mono);
  font-size: 0.625rem;
  line-height: 1.5;
  color: var(--text-muted);
  letter-spacing: 0.04em;
}

.qs-cell.is-mp .qs-src {
  border-color: var(--accent-border);
  color: var(--accent-text);
}

.qs-total {
  font-weight: 700;
}

.qs-missing {
  color: var(--warning-text) !important;
}

/* Cards */
.qs-cards {
  list-style: none;
  margin: 0;
  padding: 0;
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.qs-card {
  overflow: hidden;
}

.qs-card__head {
  display: grid;
  grid-template-columns: minmax(0, 1fr) auto auto;
  align-items: center;
  gap: 10px;
  width: 100%;
  min-height: 56px;
  padding: 10px 14px;
  border: 0;
  background: transparent;
  color: var(--text);
  text-align: left;
  cursor: pointer;
}

.qs-card__head:focus-visible {
  outline: 2px solid var(--focus);
  outline-offset: -2px;
}

.qs-card__name {
  display: flex;
  flex-direction: column;
  min-width: 0;
}

.qs-card__chev {
  color: var(--text-muted);
  transition: transform var(--dur-2) var(--ease-out);
}

.qs-card__chev.is-open {
  transform: rotate(180deg);
}

.qs-card__body {
  padding: 4px 14px 14px;
  border-top: 1px solid var(--border);
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.qs-card__slots {
  list-style: none;
  margin: 0;
  padding: 0;
}

.qs-card__slots li {
  display: grid;
  grid-template-columns: 48px minmax(0, 1fr) auto;
  align-items: center;
  gap: 10px;
  padding: 8px 0;
  border-bottom: 1px dashed var(--border);
}

.qs-card__score {
  font-weight: 600;
}

/* Editor */
.qs-ed__hint {
  margin-bottom: 10px;
}

.qs-ed {
  list-style: none;
  margin: 0;
  padding: 0;
  display: flex;
  flex-direction: column;
  gap: 8px;
  max-height: 60vh;
  overflow-y: auto;
  padding-right: 2px;
}

@media (max-width: 767px) {
  .qs-ed {
    max-height: none;
  }
}

.qs-ed__row {
  display: flex;
  flex-direction: column;
  gap: 10px;
  padding: 12px;
  border: 1px solid var(--border);
  border-radius: var(--radius-control);
  background: var(--surface);
  transition: border-color var(--dur-1) var(--ease-out);
}

.qs-ed__row.is-focus {
  border-color: var(--accent);
  box-shadow: inset 3px 0 0 var(--accent);
}

.qs-ed__row.is-dirty {
  border-color: var(--warning-border);
  background: var(--warning-bg);
}

.qs-ed__row.has-error {
  border-color: var(--danger-border);
}

.qs-ed__slot {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
}

.qs-ed__map {
  flex: 1;
  min-width: 0;
  font-size: 0.8125rem;
  font-weight: 600;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.qs-ed__fields {
  display: grid;
  grid-template-columns: 1.4fr 1fr 1fr 1fr;
  gap: 8px;
}

@media (max-width: 599px) {
  .qs-ed__fields {
    grid-template-columns: 1fr 1fr;
  }
}

.qs-ed__actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: flex-end;
  gap: 6px;
}

.qs-ed__err {
  margin-right: auto;
  font-size: 0.8125rem;
  color: var(--danger-text);
}

.qs-ed__ok {
  margin-right: auto;
  display: inline-flex;
  align-items: center;
  gap: 4px;
  font-size: 0.8125rem;
  color: var(--success-text);
}

.qs-ed__dirty {
  margin-right: auto;
  font-size: 0.8125rem;
  font-weight: 600;
  color: var(--warning-text);
}

.qs-foot {
  text-align: center;
}

.dialog-foot {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: flex-end;
  gap: 8px;
}

.dialog-foot > .tm-xs {
  margin-right: auto;
}
</style>
