<script setup>
import { computed, nextTick, reactive, ref, watch } from 'vue'
import { onBeforeRouteLeave, useRoute } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { mappools as mappoolsApi, osu as osuApi, tournaments as tournamentsApi, toApiError } from '@/api'
import { useIsMobile } from '@/composables/useMediaQuery'
import {
  SLOT_CATEGORIES,
  SLOT_NAMES,
  SLOT_NAMES_ZH,
  STAGE_TYPE_LABELS,
  OSU_BEATMAP_URL,
  slotLabel,
  sortSlots,
} from '@/utils/labels'
import { formatDateTime, formatDecimal, formatDuration } from '@/utils/format'
import SectionHeading from '@/components/SectionHeading.vue'
import SlotTicket from '@/components/SlotTicket.vue'
import StatusStamp from '@/components/StatusStamp.vue'
import TmButton from '@/components/TmButton.vue'
import TmIcon from '@/components/TmIcon.vue'
import EmptyState from '@/components/EmptyState.vue'
import ErrorState from '@/components/ErrorState.vue'
import LoadingSkeleton from '@/components/LoadingSkeleton.vue'

const route = useRoute()
const isMobile = useIsMobile()

const tid = computed(() => String(route.params.id))
const pid = computed(() => String(route.params.mappoolId))
const backTo = computed(() => ({ name: 'console-stages', params: { id: tid.value } }))
const publicTo = computed(() => ({ name: 'tournament-mappools', params: { id: tid.value } }))

const MODES = [
  { value: 'osu', label: 'osu!standard' },
  { value: 'taiko', label: 'osu!taiko' },
  { value: 'fruits', label: 'osu!catch' },
  { value: 'mania', label: 'osu!mania' },
]

/* ------------------------------------------------------------ helpers */
function intOrNull(v) {
  if (v === null || v === undefined || v === '') return null
  const n = Number(String(v).trim())
  return Number.isFinite(n) && Number.isInteger(n) ? n : NaN
}
function decOrNull(v, digits = 2) {
  if (v === null || v === undefined || v === '') return null
  const n = Number(v)
  if (!Number.isFinite(n)) return NaN
  const f = 10 ** digits
  return Math.round(n * f) / f
}
function strOrNull(v) {
  const s = v === null || v === undefined ? '' : String(v).trim()
  return s ? s : null
}
function describeError(e, fallback = '操作失败，请稍后重试') {
  const err = toApiError(e)
  if (err.code === 'ABORTED') return ''
  if (err.status === 401) return '登录状态已失效，请重新登录后再试'
  if (err.status === 403) return '你没有该赛事的图池管理权限（需要 HOST / ADMIN / MAPPOOLER）'
  if (err.status === 404) return '图池或槽位不存在，可能已被删除'
  if (err.code === 'TOURNAMENT_ARCHIVED') return '赛事已归档，图池不可再修改'
  return err.message || fallback
}

/* --------------------------------------------------------------- load */
const pool = ref(null)
const loading = ref(true)
const error = ref(null)
const myPermissions = ref(null)

const errorTitle = computed(() => {
  const s = error.value?.status
  if (s === 403) return '没有图池编辑权限'
  if (s === 404) return '图池不存在'
  return '图池加载失败'
})
const errorText = computed(() => (error.value ? describeError(error.value, '请稍后重试') : ''))

async function load({ silent = false } = {}) {
  if (!silent) loading.value = true
  try {
    const data = await mappoolsApi.get(pid.value)
    pool.value = data
    error.value = null
    if (!infoDirty.value) syncInfo()
  } catch (e) {
    const err = toApiError(e)
    if (err.code === 'ABORTED') return
    if (!silent || !pool.value) error.value = err
    else ElMessage.error(describeError(err, '刷新图池失败'))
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

const canEdit = computed(() => !myPermissions.value || myPermissions.value.includes('mappool') || myPermissions.value.includes('manage'))

const slots = computed(() => sortSlots(pool.value?.slots || []))
const groups = computed(() =>
  SLOT_CATEGORIES.map((cat) => ({
    category: cat,
    name: SLOT_NAMES[cat],
    nameZh: SLOT_NAMES_ZH[cat],
    slots: slots.value.filter((s) => s.category === cat),
  })),
)
const filledGroups = computed(() => groups.value.filter((g) => g.slots.length))
const emptyGroups = computed(() => groups.value.filter((g) => !g.slots.length))
const hasTb = computed(() => slots.value.some((s) => s.category === 'TB'))

/* ------------------------------------------------------- validation */
const checks = computed(() => {
  const list = []
  const all = slots.value
  if (!all.length) {
    list.push({ level: 'danger', text: '图池中还没有任何槽位。' })
    return list
  }
  list.push(
    hasTb.value
      ? { level: 'ok', text: '已设置 TB 决胜图。' }
      : { level: 'warning', text: '尚未设置 TB 决胜图（淘汰赛图池通常需要 1 张）。' },
  )
  const byMap = new Map()
  for (const s of all) {
    if (!byMap.has(s.beatmapId)) byMap.set(s.beatmapId, [])
    byMap.get(s.beatmapId).push(s.label || slotLabel(s.category, s.orderIndex))
  }
  const dups = [...byMap.entries()].filter(([, labels]) => labels.length > 1)
  if (dups.length) {
    for (const [id, labels] of dups) list.push({ level: 'warning', text: `谱面 #${id} 在多个槽位重复出现：${labels.join('、')}` })
  } else {
    list.push({ level: 'ok', text: '没有重复的谱面。' })
  }
  const modes = new Set(all.map((s) => s.mode).filter(Boolean))
  if (modes.size > 1) list.push({ level: 'warning', text: `槽位包含多种游戏模式：${[...modes].join(' / ')}` })
  const incomplete = all.filter((s) => !s.artist || !s.title || !s.version)
  if (incomplete.length) {
    list.push({
      level: 'warning',
      text: `${incomplete.map((s) => s.label).join('、')} 缺少艺术家 / 标题 / 难度信息。`,
    })
  }
  for (const g of groups.value) {
    if (g.category === 'TB' || g.slots.length < 2) continue
    const idx = g.slots.map((s) => s.orderIndex)
    const max = Math.max(...idx)
    if (max !== idx.length) list.push({ level: 'info', text: `${g.category} 序号不连续（${idx.join(', ')}）。` })
  }
  return list
})
const warnCount = computed(() => checks.value.filter((c) => c.level === 'warning' || c.level === 'danger').length)

/* ---------------------------------------------------------- pool info */
const info = reactive({ name: '', description: '' })
const infoErrors = reactive({ name: '', description: '' })
const infoSaving = ref(false)
function syncInfo() {
  info.name = pool.value?.name || ''
  info.description = pool.value?.description || ''
  infoErrors.name = ''
  infoErrors.description = ''
}
const infoDirty = computed(
  () => !!pool.value && (info.name !== (pool.value.name || '') || info.description !== (pool.value.description || '')),
)

async function saveInfo() {
  infoErrors.name = ''
  infoErrors.description = ''
  const name = info.name.trim()
  if (!name) {
    infoErrors.name = '请填写图池名称'
    return
  }
  if (name.length > 100) {
    infoErrors.name = '图池名称不能超过 100 个字符'
    return
  }
  if (info.description.length > 500) {
    infoErrors.description = '图池说明不能超过 500 个字符'
    return
  }
  infoSaving.value = true
  try {
    const updated = await mappoolsApi.update(pid.value, { name, description: strOrNull(info.description) })
    if (updated && typeof updated === 'object') pool.value = updated
    syncInfo()
    ElMessage.success('图池信息已保存')
    await load({ silent: true })
  } catch (e) {
    const err = toApiError(e)
    if (err.fieldErrors.name) infoErrors.name = err.fieldErrors.name
    if (err.fieldErrors.description) infoErrors.description = err.fieldErrors.description
    ElMessage.error(describeError(err, '保存图池信息失败'))
  } finally {
    infoSaving.value = false
  }
}

onBeforeRouteLeave(async () => {
  if (!infoDirty.value && !slotDialog.open) return true
  try {
    await ElMessageBox.confirm('有尚未保存的修改，离开后将丢失。确定离开吗？', '放弃未保存的修改', {
      confirmButtonText: '离开',
      cancelButtonText: '继续编辑',
      type: 'warning',
    })
    return true
  } catch {
    return false
  }
})

/* ----------------------------------------------------- publish state */
const publishDialog = ref(false)
const publishing = ref(false)

async function doPublish() {
  publishing.value = true
  try {
    const updated = await mappoolsApi.publish(pid.value)
    if (updated && typeof updated === 'object') pool.value = updated
    publishDialog.value = false
    ElMessage.success('图池已发布，选手与直播叠加现在可见')
    await load({ silent: true })
  } catch (e) {
    ElMessage.error(describeError(e, '发布失败'))
  } finally {
    publishing.value = false
  }
}

async function doUnpublish() {
  try {
    await ElMessageBox.confirm(
      '撤回后，公开图池页、选手端与直播叠加将不再显示该图池，比赛页的槽位标签也会隐藏。确定撤回发布吗？',
      '撤回图池发布',
      { confirmButtonText: '撤回发布', cancelButtonText: '取消', type: 'warning' },
    )
  } catch {
    return
  }
  publishing.value = true
  try {
    const updated = await mappoolsApi.unpublish(pid.value)
    if (updated && typeof updated === 'object') pool.value = updated
    ElMessage.success('已撤回发布，图池回到草稿状态')
    await load({ silent: true })
  } catch (e) {
    ElMessage.error(describeError(e, '撤回发布失败'))
  } finally {
    publishing.value = false
  }
}

/* -------------------------------------------------------- slot dialog */
const emptyForm = () => ({
  category: 'NM',
  orderIndex: 1,
  beatmapId: '',
  beatmapsetId: '',
  artist: '',
  title: '',
  version: '',
  mapper: '',
  starRating: null,
  mode: 'osu',
  totalLength: null,
  bpm: null,
  customNote: '',
})

const slotDialog = reactive({
  open: false,
  editing: null,
  saving: false,
  form: emptyForm(),
  errors: {},
  banner: null,
  manualRequired: false,
})
const fetchState = reactive({ loading: false, kind: '', text: '' })
const artistInput = ref(null)

function nextIndex(cat) {
  if (cat === 'TB') return 1
  const used = slots.value.filter((s) => s.category === cat).map((s) => s.orderIndex)
  return used.length ? Math.min(99, Math.max(...used) + 1) : 1
}

function openAdd(cat = 'NM') {
  const category = cat === 'TB' && hasTb.value ? 'NM' : cat
  slotDialog.editing = null
  slotDialog.form = { ...emptyForm(), category, orderIndex: nextIndex(category) }
  resetDialogState()
  slotDialog.open = true
}

function openEdit(slot) {
  slotDialog.editing = slot
  slotDialog.form = {
    category: slot.category,
    orderIndex: slot.orderIndex,
    beatmapId: slot.beatmapId != null ? String(slot.beatmapId) : '',
    beatmapsetId: slot.beatmapsetId != null ? String(slot.beatmapsetId) : '',
    artist: slot.artist || '',
    title: slot.title || '',
    version: slot.version || '',
    mapper: slot.mapper || '',
    starRating: slot.starRating != null ? Number(slot.starRating) : null,
    mode: slot.mode || 'osu',
    totalLength: slot.totalLength ?? null,
    bpm: slot.bpm != null ? Number(slot.bpm) : null,
    customNote: slot.customNote || '',
  }
  resetDialogState()
  slotDialog.open = true
}

function resetDialogState() {
  slotDialog.errors = {}
  slotDialog.banner = null
  slotDialog.manualRequired = false
  fetchState.loading = false
  fetchState.kind = ''
  fetchState.text = ''
}

function pickCategory(cat) {
  if (tbBlocked.value && cat === 'TB') return
  const prev = slotDialog.form.category
  slotDialog.form.category = cat
  if (!slotDialog.editing || slotDialog.editing.category !== cat) {
    if (prev !== cat) slotDialog.form.orderIndex = nextIndex(cat)
  } else {
    slotDialog.form.orderIndex = slotDialog.editing.orderIndex
  }
}

const tbBlocked = computed(() => hasTb.value && !(slotDialog.editing && slotDialog.editing.category === 'TB'))
const previewLabel = computed(() => slotLabel(slotDialog.form.category, slotDialog.form.orderIndex))
const conflictSlot = computed(() => {
  const f = slotDialog.form
  return slots.value.find(
    (s) =>
      s.id !== slotDialog.editing?.id &&
      s.category === f.category &&
      (f.category === 'TB' || s.orderIndex === Number(f.orderIndex)),
  )
})
const duplicateMap = computed(() => {
  const id = intOrNull(slotDialog.form.beatmapId)
  if (!id) return null
  return slots.value.find((s) => s.id !== slotDialog.editing?.id && Number(s.beatmapId) === id) || null
})
const metaMissing = computed(() => {
  const f = slotDialog.form
  return !f.artist.trim() || !f.title.trim() || !f.version.trim()
})

async function fetchFromOsu() {
  const id = intOrNull(slotDialog.form.beatmapId)
  if (!id || Number.isNaN(id) || id <= 0) {
    slotDialog.errors = { ...slotDialog.errors, beatmapId: '请先填写有效的谱面 ID（纯数字）' }
    return
  }
  slotDialog.errors = { ...slotDialog.errors, beatmapId: '' }
  fetchState.loading = true
  fetchState.kind = ''
  fetchState.text = ''
  try {
    const b = await osuApi.beatmap(id)
    const f = slotDialog.form
    if (b.beatmapsetId) f.beatmapsetId = String(b.beatmapsetId)
    if (b.artist) f.artist = b.artist
    if (b.title) f.title = b.title
    if (b.version) f.version = b.version
    if (b.mapper) f.mapper = b.mapper
    if (b.starRating != null) f.starRating = Number(b.starRating)
    if (b.mode) f.mode = b.mode
    if (b.totalLength != null) f.totalLength = Number(b.totalLength)
    if (b.bpm != null) f.bpm = Number(b.bpm)
    fetchState.kind = 'success'
    fetchState.text = `已拉取：${b.artist || '—'} — ${b.title || '—'} [${b.version || '—'}]`
    slotDialog.manualRequired = false
  } catch (e) {
    const err = toApiError(e)
    if (err.code === 'ABORTED') return
    fetchState.kind = 'error'
    if (err.status === 503) {
      fetchState.text = 'osu! API 暂不可用（可能未配置 Client 凭据）。请在下方手动填写艺术家、标题和难度名，手填齐全即可保存。'
      slotDialog.manualRequired = true
    } else if (err.status === 502) {
      fetchState.text = 'osu! 上游请求失败，请稍后重试，或直接手动填写谱面信息。'
      slotDialog.manualRequired = true
    } else if (err.status === 404) {
      fetchState.text = `osu! 上没有找到谱面 #${id}，请确认填写的是难度 ID（beatmap id）而不是谱面集 ID。`
    } else {
      fetchState.text = describeError(err, '拉取谱面失败，请手动填写')
    }
  } finally {
    fetchState.loading = false
  }
}

function validateSlot() {
  const f = slotDialog.form
  const errors = {}
  const order = intOrNull(f.orderIndex)
  if (f.category !== 'TB' && (order === null || Number.isNaN(order) || order < 1 || order > 99)) {
    errors.orderIndex = '序号需为 1–99 的整数'
  }
  const bid = intOrNull(f.beatmapId)
  if (bid === null) errors.beatmapId = '请填写谱面 ID'
  else if (Number.isNaN(bid) || bid <= 0 || bid > 2147483647) errors.beatmapId = '谱面 ID 必须为正整数'
  const sid = intOrNull(f.beatmapsetId)
  if (sid !== null && (Number.isNaN(sid) || sid <= 0 || sid > 2147483647)) errors.beatmapsetId = '谱面集 ID 必须为正整数'
  if (f.starRating != null && (f.starRating < 0 || f.starRating > 99.99)) errors.starRating = '星数需在 0–99.99 之间'
  if (f.bpm != null && (f.bpm < 0 || f.bpm > 10000)) errors.bpm = 'BPM 需在 0–10000 之间'
  if (f.totalLength != null && (f.totalLength < 0 || f.totalLength > 86400 || !Number.isInteger(Number(f.totalLength)))) {
    errors.totalLength = '时长需为 0–86400 的整数秒'
  }
  if (f.customNote.length > 500) errors.customNote = '备注不能超过 500 个字符'
  if (slotDialog.manualRequired) {
    if (!f.artist.trim()) errors.artist = 'osu! 不可用时请手动填写'
    if (!f.title.trim()) errors.title = 'osu! 不可用时请手动填写'
    if (!f.version.trim()) errors.version = 'osu! 不可用时请手动填写'
  }
  slotDialog.errors = errors
  return Object.keys(errors).length === 0
}

function buildSlotBody() {
  const f = slotDialog.form
  return {
    category: f.category,
    orderIndex: f.category === 'TB' ? intOrNull(f.orderIndex) || 1 : intOrNull(f.orderIndex),
    beatmapId: intOrNull(f.beatmapId),
    beatmapsetId: intOrNull(f.beatmapsetId),
    artist: strOrNull(f.artist),
    title: strOrNull(f.title),
    version: strOrNull(f.version),
    mapper: strOrNull(f.mapper),
    starRating: decOrNull(f.starRating, 2),
    mode: strOrNull(f.mode),
    totalLength: intOrNull(f.totalLength),
    bpm: decOrNull(f.bpm, 2),
    customNote: strOrNull(f.customNote),
  }
}

async function submitSlot() {
  slotDialog.banner = null
  if (!validateSlot()) return
  slotDialog.saving = true
  const body = buildSlotBody()
  try {
    if (slotDialog.editing) {
      await mappoolsApi.updateSlot(slotDialog.editing.id, body)
      ElMessage.success(`已更新槽位 ${previewLabel.value}`)
    } else {
      await mappoolsApi.createSlot(pid.value, body)
      ElMessage.success(`已添加槽位 ${previewLabel.value}`)
    }
    slotDialog.open = false
    await load({ silent: true })
  } catch (e) {
    const err = toApiError(e)
    if (err.code === 'ABORTED') return
    const fe = {}
    for (const [k, v] of Object.entries(err.fieldErrors || {})) fe[k] = v
    slotDialog.errors = fe
    if (err.status === 502 || err.status === 503) {
      slotDialog.manualRequired = true
      slotDialog.banner = {
        kind: 'warning',
        title: '服务器无法从 osu! 自动拉取谱面信息',
        text: '艺术家 / 标题 / 难度名任一留空时，服务器会尝试请求 osu! API，但当前 osu! 不可用。请手动填写这三项（以及可选的星数、BPM、时长）后再次保存——手填齐全时不会请求 osu!。',
      }
      await nextTick()
      artistInput.value?.focus?.()
    } else if (err.status === 409) {
      slotDialog.banner = {
        kind: 'danger',
        title: f409Title(err),
        text: err.message || '该槽位与现有槽位冲突',
      }
    } else {
      slotDialog.banner = { kind: 'danger', title: '保存失败', text: describeError(err, '保存槽位失败') }
    }
  } finally {
    slotDialog.saving = false
  }
}

function f409Title(err) {
  const msg = `${err.code} ${err.message}`
  if (/TB/i.test(msg)) return '每个图池只能有 1 个 TB'
  if (/DUPLICATE|已存在|重复/.test(msg)) return `槽位 ${previewLabel.value} 已存在`
  return '槽位冲突'
}

async function removeSlot(slot) {
  try {
    await ElMessageBox.confirm(
      `确定删除槽位 ${slot.label}（${slot.artist || '—'} — ${slot.title || '—'}）吗？此操作不可撤销。`,
      '删除槽位',
      { confirmButtonText: '删除', cancelButtonText: '取消', type: 'warning', confirmButtonClass: 'el-button--danger' },
    )
  } catch {
    return
  }
  try {
    await mappoolsApi.deleteSlot(slot.id)
    ElMessage.success(`已删除槽位 ${slot.label}`)
  } catch (e) {
    const err = toApiError(e)
    if (err.status === 409) {
      ElMessage.error(`无法删除 ${slot.label}：${err.message || '已被资格赛成绩或比赛对局引用'}`)
    } else {
      ElMessage.error(describeError(err, '删除槽位失败'))
    }
  } finally {
    await load({ silent: true })
  }
}

function scrollToGroup(cat) {
  const el = document.getElementById(`pool-group-${cat}`)
  if (el) el.scrollIntoView({ behavior: 'smooth', block: 'start' })
}

watch(
  pid,
  () => {
    pool.value = null
    load()
    loadPermissions()
  },
  { immediate: true },
)

function bpmText(v) {
  if (v === null || v === undefined || v === '') return '—'
  const n = Number(v)
  return formatDecimal(n, n % 1 ? 1 : 0)
}
</script>

<template>
  <div class="mpe container container--wide page-section">
    <nav class="mpe__crumbs" aria-label="面包屑">
      <TmButton variant="link" size="sm" icon-left="arrowLeft" :to="backTo">返回赛段与图池</TmButton>
      <span class="tm-eyebrow">CONSOLE / MAPPOOL EDITOR · #{{ pid }}</span>
    </nav>

    <div v-if="loading && !pool" class="stack">
      <LoadingSkeleton variant="header" />
      <LoadingSkeleton variant="table" :count="6" />
    </div>

    <ErrorState v-else-if="error && !pool" :title="errorTitle" :error="errorText" @retry="load()">
      <TmButton size="sm" :to="backTo">返回赛段</TmButton>
    </ErrorState>

    <template v-else-if="pool">
      <!-- Hero -->
      <header class="mpe-hero panel ticket-lg">
        <div class="mpe-hero__main">
          <p class="tm-eyebrow">
            {{ STAGE_TYPE_LABELS[pool.stageType] || pool.stageType || '赛段' }} · {{ pool.stageName || '—' }}
          </p>
          <h1 class="tm-h1 mpe-hero__title break-anywhere">{{ pool.name || '未命名图池' }}</h1>
          <div class="cluster mpe-hero__stamps">
            <StatusStamp v-if="pool.published" kind="success" label="已发布 PUBLISHED" dot />
            <StatusStamp v-else kind="warning" label="草稿 DRAFT" />
            <StatusStamp v-if="!canEdit" kind="muted" label="只读" />
            <span class="tm-xs tm-muted tm-num">
              {{ slots.length }} 个槽位
              <template v-if="pool.publishedAt"> · 发布于 {{ formatDateTime(pool.publishedAt) }}</template>
              <template v-if="pool.updatedAt"> · 更新于 {{ formatDateTime(pool.updatedAt) }}</template>
            </span>
          </div>
        </div>
        <div class="mpe-hero__actions">
          <TmButton variant="ghost" size="sm" icon-left="refresh" :loading="loading" @click="load({ silent: true })">刷新</TmButton>
          <TmButton variant="secondary" size="sm" icon-left="external" :to="publicTo">公开图池页</TmButton>
          <TmButton
            v-if="pool.published"
            variant="danger"
            size="md"
            icon-left="lock"
            :loading="publishing"
            :disabled="!canEdit"
            @click="doUnpublish"
          >撤回发布</TmButton>
          <TmButton
            v-else
            variant="signal"
            size="md"
            icon-left="broadcast"
            :disabled="!canEdit || !slots.length"
            @click="publishDialog = true"
          >发布图池</TmButton>
        </div>
      </header>

      <p v-if="!canEdit" class="mpe-note" role="note">
        <TmIcon name="info" :size="16" /> 你在该赛事没有图池编辑权限，修改操作会被服务器拒绝。
      </p>

      <!-- 01 Info -->
      <section class="mpe-section" aria-labelledby="pool-info-h">
        <SectionHeading id="pool-info-h" index="01" eyebrow="POOL INFO" title="图池信息" :level="2"
          description="名称与说明会显示在公开图池页与直播叠加上。" />
        <form class="mpe-info panel panel--pad" @submit.prevent="saveInfo">
          <div class="mpe-info__grid">
            <label class="mpe-field">
              <span class="mpe-field__label">图池名称 <em>*</em></span>
              <el-input v-model="info.name" maxlength="100" show-word-limit placeholder="例如 Quarterfinals Mappool" :disabled="!canEdit" />
              <span v-if="infoErrors.name" class="mpe-field__err">{{ infoErrors.name }}</span>
            </label>
            <label class="mpe-field mpe-field--wide">
              <span class="mpe-field__label">图池说明</span>
              <el-input
                v-model="info.description"
                type="textarea"
                :autosize="{ minRows: 2, maxRows: 6 }"
                maxlength="500"
                show-word-limit
                placeholder="给选手与解说的补充说明（可选）"
                :disabled="!canEdit"
              />
              <span v-if="infoErrors.description" class="mpe-field__err">{{ infoErrors.description }}</span>
            </label>
          </div>
          <div class="mpe-info__foot">
            <span class="tm-xs" :class="infoDirty ? 'mpe-dirty' : 'tm-muted'">
              {{ infoDirty ? '● 有未保存的修改' : '已保存' }}
            </span>
            <div class="cluster">
              <TmButton v-if="infoDirty" variant="ghost" size="sm" @click="syncInfo">还原</TmButton>
              <TmButton type="submit" variant="primary" size="sm" :loading="infoSaving" :disabled="!infoDirty || !canEdit">保存信息</TmButton>
            </div>
          </div>
        </form>
      </section>

      <!-- 02 Slots -->
      <section class="mpe-section" aria-labelledby="pool-slots-h">
        <SectionHeading id="pool-slots-h" index="02" eyebrow="SLOTS" title="槽位编排" :level="2"
          description="按 NM → HD → HR → DT → FM → TB 排列；标签由服务器根据类别与序号生成。">
          <template #actions>
            <TmButton variant="primary" icon-left="plus" :disabled="!canEdit" @click="openAdd('NM')">添加槽位</TmButton>
          </template>
        </SectionHeading>

        <!-- Outline -->
        <div class="mpe-outline" role="list" aria-label="类别概览">
          <button
            v-for="g in groups"
            :key="g.category"
            type="button"
            role="listitem"
            class="mpe-outline__item"
            :class="[`is-${g.category.toLowerCase()}`, { 'is-empty': !g.slots.length }]"
            @click="g.slots.length ? scrollToGroup(g.category) : canEdit && openAdd(g.category)"
          >
            <SlotTicket :category="g.category" :show-index="false" size="sm" />
            <span class="mpe-outline__name">{{ g.nameZh }}</span>
            <span class="mpe-outline__count tm-num">{{ g.slots.length }}</span>
          </button>
        </div>

        <!-- Validation -->
        <div class="mpe-checks panel panel--quiet" :class="{ 'has-warn': warnCount }">
          <p class="mpe-checks__title">
            <TmIcon :name="warnCount ? 'alert' : 'check'" :size="16" />
            {{ warnCount ? `发布前检查 · ${warnCount} 项需要注意` : '发布前检查 · 全部通过' }}
          </p>
          <ul class="mpe-checks__list">
            <li v-for="(c, i) in checks" :key="i" :class="`is-${c.level}`">
              <span class="mpe-checks__dot" aria-hidden="true" />{{ c.text }}
            </li>
          </ul>
        </div>

        <EmptyState
          v-if="!slots.length"
          icon="music"
          title="图池还没有槽位"
          description="添加第一个槽位：填写谱面 ID 后可以一键从 osu! 拉取谱面信息。"
        >
          <TmButton variant="primary" icon-left="plus" :disabled="!canEdit" @click="openAdd('NM')">添加 NM1</TmButton>
        </EmptyState>

        <div v-else class="mpe-groups">
          <section
            v-for="g in filledGroups"
            :id="`pool-group-${g.category}`"
            :key="g.category"
            class="mpe-group"
            :class="`is-${g.category.toLowerCase()}`"
          >
            <header class="mpe-group__head">
              <SlotTicket :category="g.category" :show-index="false" size="lg" />
              <div class="mpe-group__title">
                <h3 class="tm-h3">{{ g.name }}</h3>
                <span class="tm-xs tm-muted">{{ g.nameZh }} · {{ g.slots.length }} 张</span>
              </div>
              <TmButton
                v-if="g.category !== 'TB'"
                variant="ghost"
                size="sm"
                icon-left="plus"
                :disabled="!canEdit"
                @click="openAdd(g.category)"
              >添加 {{ g.category }}</TmButton>
            </header>

            <ol class="mpe-rows">
              <li v-for="s in g.slots" :key="s.id" class="mpe-row">
                <div class="mpe-row__ticket">
                  <SlotTicket :category="s.category" :label="s.label" :order-index="s.orderIndex" size="lg" />
                </div>
                <div class="mpe-row__main">
                  <p class="mpe-row__title" :title="`${s.artist || '—'} — ${s.title || '—'}`">
                    <span class="mpe-row__artist">{{ s.artist || '未知艺术家' }}</span>
                    <span aria-hidden="true"> — </span>
                    <span>{{ s.title || '未命名' }}</span>
                  </p>
                  <p class="mpe-row__meta">
                    <span class="mpe-row__ver">[{{ s.version || '—' }}]</span>
                    <span v-if="s.mapper">mapped by {{ s.mapper }}</span>
                    <span v-if="s.mode" class="tm-num">{{ s.mode }}</span>
                  </p>
                  <p v-if="s.customNote" class="mpe-row__note">{{ s.customNote }}</p>
                </div>
                <dl class="mpe-row__stats">
                  <div><dt>SR</dt><dd class="tm-num">{{ s.starRating != null ? `${formatDecimal(s.starRating, 2)}★` : '—' }}</dd></div>
                  <div><dt>BPM</dt><dd class="tm-num">{{ bpmText(s.bpm) }}</dd></div>
                  <div><dt>LEN</dt><dd class="tm-num">{{ formatDuration(s.totalLength) }}</dd></div>
                  <div>
                    <dt>ID</dt>
                    <dd class="tm-num">
                      <a v-if="OSU_BEATMAP_URL(s.beatmapId)" :href="OSU_BEATMAP_URL(s.beatmapId)" target="_blank" rel="noopener noreferrer">{{ s.beatmapId }}</a>
                      <template v-else>{{ s.beatmapId ?? '—' }}</template>
                    </dd>
                  </div>
                </dl>
                <div class="mpe-row__actions">
                  <TmButton variant="ghost" size="sm" icon-left="pencil" :disabled="!canEdit" :aria-label="`编辑 ${s.label}`" @click="openEdit(s)">
                    <span v-if="!isMobile">编辑</span>
                  </TmButton>
                  <TmButton variant="danger" size="sm" icon-left="close" :disabled="!canEdit" :aria-label="`删除 ${s.label}`" @click="removeSlot(s)">
                    <span v-if="!isMobile">删除</span>
                  </TmButton>
                </div>
              </li>
            </ol>
          </section>

          <div v-if="emptyGroups.length" class="mpe-empty-groups">
            <span class="tm-xs tm-muted">尚无槽位的类别：</span>
            <button
              v-for="g in emptyGroups"
              :key="g.category"
              type="button"
              class="mpe-empty-groups__btn"
              :disabled="!canEdit"
              @click="openAdd(g.category)"
            >
              <TmIcon name="plus" :size="14" />
              <SlotTicket :category="g.category" :show-index="false" size="sm" />
              {{ g.nameZh }}
            </button>
          </div>
        </div>
      </section>
    </template>

    <!-- Slot dialog -->
    <el-dialog
      v-model="slotDialog.open"
      class="tm-dialog"
      :title="slotDialog.editing ? `编辑槽位 ${slotDialog.editing.label}` : '添加槽位'"
      width="720px"
      :close-on-click-modal="false"
      append-to-body
    >
      <form class="slot-form" @submit.prevent="submitSlot">
        <div v-if="slotDialog.banner" class="slot-banner" :class="`is-${slotDialog.banner.kind}`" role="alert">
          <TmIcon name="alert" :size="18" />
          <div>
            <p class="slot-banner__title">{{ slotDialog.banner.title }}</p>
            <p class="slot-banner__text">{{ slotDialog.banner.text }}</p>
          </div>
        </div>

        <fieldset class="slot-form__block">
          <legend class="mpe-field__label">类别与序号</legend>
          <div class="slot-cats" role="radiogroup" aria-label="槽位类别">
            <button
              v-for="c in SLOT_CATEGORIES"
              :key="c"
              type="button"
              role="radio"
              class="slot-cat"
              :class="{ 'is-active': slotDialog.form.category === c }"
              :aria-checked="slotDialog.form.category === c"
              :disabled="c === 'TB' && tbBlocked"
              :title="c === 'TB' && tbBlocked ? '每个图池只能有 1 个 TB' : SLOT_NAMES[c]"
              @click="pickCategory(c)"
            >
              <SlotTicket :category="c" :show-index="false" size="md" />
              <span class="slot-cat__name">{{ SLOT_NAMES_ZH[c] }}</span>
            </button>
          </div>
          <div class="slot-form__row">
            <label v-if="slotDialog.form.category !== 'TB'" class="mpe-field slot-form__order">
              <span class="mpe-field__label">序号 (1–99)</span>
              <el-input-number v-model="slotDialog.form.orderIndex" :min="1" :max="99" :step="1" :precision="0" step-strictly />
              <span v-if="slotDialog.errors.orderIndex" class="mpe-field__err">{{ slotDialog.errors.orderIndex }}</span>
            </label>
            <div class="slot-form__preview">
              <span class="mpe-field__label">生成标签</span>
              <SlotTicket :category="slotDialog.form.category" :label="previewLabel" size="lg" />
            </div>
          </div>
          <p v-if="conflictSlot" class="slot-hint is-warning">
            <TmIcon name="alert" :size="14" />
            {{ slotDialog.form.category === 'TB' ? '图池已经有 TB，每个图池最多 1 个。' : `${previewLabel} 已被占用（${conflictSlot.title || '—'}），保存时服务器会拒绝。` }}
          </p>
        </fieldset>

        <fieldset class="slot-form__block">
          <legend class="mpe-field__label">谱面</legend>
          <div class="slot-form__lookup">
            <label class="mpe-field">
              <span class="mpe-field__label">谱面 ID（beatmap id）<em>*</em></span>
              <el-input v-model.trim="slotDialog.form.beatmapId" inputmode="numeric" placeholder="例如 1234567" clearable @keydown.enter.prevent="fetchFromOsu" />
              <span v-if="slotDialog.errors.beatmapId" class="mpe-field__err">{{ slotDialog.errors.beatmapId }}</span>
            </label>
            <TmButton variant="secondary" icon-left="refresh" :loading="fetchState.loading" @click="fetchFromOsu">从 osu! 拉取谱面</TmButton>
          </div>
          <p v-if="fetchState.text" class="slot-hint" :class="fetchState.kind === 'success' ? 'is-success' : 'is-warning'" role="status">
            <TmIcon :name="fetchState.kind === 'success' ? 'check' : 'alert'" :size="14" />{{ fetchState.text }}
          </p>
          <p v-if="duplicateMap" class="slot-hint is-warning">
            <TmIcon name="alert" :size="14" />该谱面已在 {{ duplicateMap.label }} 中使用。
          </p>
          <p v-else-if="!fetchState.text && metaMissing && !slotDialog.manualRequired" class="slot-hint">
            <TmIcon name="info" :size="14" />艺术家 / 标题 / 难度名任一留空时，服务器保存时会自动向 osu! 拉取；osu! 不可用时请手动填写。
          </p>

          <div class="slot-form__grid">
            <label class="mpe-field">
              <span class="mpe-field__label">艺术家 <em v-if="slotDialog.manualRequired">*</em></span>
              <el-input ref="artistInput" v-model="slotDialog.form.artist" maxlength="255" />
              <span v-if="slotDialog.errors.artist" class="mpe-field__err">{{ slotDialog.errors.artist }}</span>
            </label>
            <label class="mpe-field">
              <span class="mpe-field__label">标题 <em v-if="slotDialog.manualRequired">*</em></span>
              <el-input v-model="slotDialog.form.title" maxlength="255" />
              <span v-if="slotDialog.errors.title" class="mpe-field__err">{{ slotDialog.errors.title }}</span>
            </label>
            <label class="mpe-field">
              <span class="mpe-field__label">难度名 <em v-if="slotDialog.manualRequired">*</em></span>
              <el-input v-model="slotDialog.form.version" maxlength="255" />
              <span v-if="slotDialog.errors.version" class="mpe-field__err">{{ slotDialog.errors.version }}</span>
            </label>
            <label class="mpe-field">
              <span class="mpe-field__label">谱师</span>
              <el-input v-model="slotDialog.form.mapper" maxlength="128" />
              <span v-if="slotDialog.errors.mapper" class="mpe-field__err">{{ slotDialog.errors.mapper }}</span>
            </label>
            <label class="mpe-field">
              <span class="mpe-field__label">谱面集 ID</span>
              <el-input v-model.trim="slotDialog.form.beatmapsetId" inputmode="numeric" placeholder="可选" />
              <span v-if="slotDialog.errors.beatmapsetId" class="mpe-field__err">{{ slotDialog.errors.beatmapsetId }}</span>
            </label>
            <label class="mpe-field">
              <span class="mpe-field__label">模式</span>
              <el-select v-model="slotDialog.form.mode" placeholder="选择模式" clearable>
                <el-option v-for="m in MODES" :key="m.value" :label="m.label" :value="m.value" />
              </el-select>
            </label>
          </div>
        </fieldset>

        <fieldset class="slot-form__block">
          <legend class="mpe-field__label">数据</legend>
          <div class="slot-form__grid slot-form__grid--3">
            <label class="mpe-field">
              <span class="mpe-field__label">星数 ★</span>
              <el-input-number v-model="slotDialog.form.starRating" :min="0" :max="99.99" :step="0.01" :precision="2" :controls="false" placeholder="5.42" />
              <span v-if="slotDialog.errors.starRating" class="mpe-field__err">{{ slotDialog.errors.starRating }}</span>
            </label>
            <label class="mpe-field">
              <span class="mpe-field__label">BPM</span>
              <el-input-number v-model="slotDialog.form.bpm" :min="0" :max="10000" :step="1" :precision="2" :controls="false" placeholder="180" />
              <span v-if="slotDialog.errors.bpm" class="mpe-field__err">{{ slotDialog.errors.bpm }}</span>
            </label>
            <label class="mpe-field">
              <span class="mpe-field__label">时长（秒）<span class="tm-num tm-muted"> {{ slotDialog.form.totalLength != null ? formatDuration(slotDialog.form.totalLength) : '' }}</span></span>
              <el-input-number v-model="slotDialog.form.totalLength" :min="0" :max="86400" :step="1" :precision="0" :controls="false" placeholder="125" />
              <span v-if="slotDialog.errors.totalLength" class="mpe-field__err">{{ slotDialog.errors.totalLength }}</span>
            </label>
          </div>
          <label class="mpe-field">
            <span class="mpe-field__label">槽位备注</span>
            <el-input v-model="slotDialog.form.customNote" type="textarea" :autosize="{ minRows: 2, maxRows: 4 }" maxlength="500" show-word-limit placeholder="例如：自定义谱面 / 需要 Fail 计分" />
            <span v-if="slotDialog.errors.customNote" class="mpe-field__err">{{ slotDialog.errors.customNote }}</span>
          </label>
        </fieldset>
      </form>
      <template #footer>
        <div class="dialog-foot">
          <TmButton variant="ghost" @click="slotDialog.open = false">取消</TmButton>
          <TmButton variant="primary" :loading="slotDialog.saving" @click="submitSlot">
            {{ slotDialog.editing ? '保存修改' : `添加 ${previewLabel}` }}
          </TmButton>
        </div>
      </template>
    </el-dialog>

    <!-- Publish dialog -->
    <el-dialog v-model="publishDialog" class="tm-dialog" title="发布图池" width="560px" append-to-body>
      <p class="tm-sm tm-secondary">
        发布后，<strong>公开图池页、选手端、比赛页与直播叠加</strong>都会显示此图池。之后仍可修改槽位，修改会立即对外可见。
      </p>
      <ul class="mpe-checks__list publish-list">
        <li v-for="(c, i) in checks" :key="i" :class="`is-${c.level}`">
          <span class="mpe-checks__dot" aria-hidden="true" />{{ c.text }}
        </li>
      </ul>
      <p v-if="warnCount" class="slot-hint is-warning">
        <TmIcon name="alert" :size="14" />存在 {{ warnCount }} 项提示，仍可发布，但建议先处理。
      </p>
      <template #footer>
        <div class="dialog-foot">
          <TmButton variant="ghost" @click="publishDialog = false">再检查一下</TmButton>
          <TmButton variant="signal" icon-left="broadcast" :loading="publishing" @click="doPublish">确认发布</TmButton>
        </div>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.mpe {
  display: flex;
  flex-direction: column;
  gap: 24px;
}

.mpe__crumbs {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 8px 16px;
}

/* Hero */
.mpe-hero {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-end;
  justify-content: space-between;
  gap: 20px;
  padding: 22px 24px;
  border-top: 4px solid var(--accent);
}

.mpe-hero__main {
  min-width: 0;
  flex: 1 1 360px;
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.mpe-hero__title {
  margin: 0;
}

.mpe-hero__stamps {
  --cluster-gap: 8px 12px;
}

.mpe-hero__actions {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  align-items: center;
}

.mpe-note {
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

.mpe-section {
  min-width: 0;
}

/* Fields */
.mpe-field {
  display: flex;
  flex-direction: column;
  gap: 6px;
  min-width: 0;
}

.mpe-field__label {
  font-size: 0.8125rem;
  font-weight: 600;
  color: var(--text-secondary);
}

.mpe-field__label em {
  color: var(--danger-text);
  font-style: normal;
}

.mpe-field__err {
  font-size: 0.75rem;
  color: var(--danger-text);
}

.mpe-field :deep(.el-input-number) {
  width: 100%;
}

/* Info */
.mpe-info__grid {
  display: grid;
  grid-template-columns: 1fr;
  gap: 16px;
}

@media (min-width: 900px) {
  .mpe-info__grid {
    grid-template-columns: minmax(240px, 1fr) 2fr;
  }
}

.mpe-info__foot {
  display: flex;
  flex-wrap: wrap;
  justify-content: space-between;
  align-items: center;
  gap: 8px;
  margin-top: 16px;
  padding-top: 14px;
  border-top: 1px solid var(--border);
}

.mpe-dirty {
  color: var(--warning-text);
  font-weight: 600;
}

/* Outline */
.mpe-outline {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(140px, 1fr));
  gap: 8px;
  margin-bottom: 14px;
}

.mpe-outline__item {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 8px 10px;
  border: 1px solid var(--line, var(--border));
  border-radius: var(--radius-control);
  background: var(--soft, var(--surface));
  color: var(--text);
  cursor: pointer;
  text-align: left;
  transition: border-color var(--dur-1) var(--ease-out), transform var(--dur-1) var(--ease-out);
}

.mpe-outline__item:hover {
  border-color: var(--border-control);
}

.mpe-outline__item:focus-visible {
  outline: 2px solid var(--focus);
  outline-offset: 2px;
}

.mpe-outline__item.is-empty {
  background: transparent;
  border-style: dashed;
  color: var(--text-muted);
}

.mpe-outline__name {
  flex: 1;
  font-size: 0.8125rem;
  font-weight: 600;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.mpe-outline__count {
  font-weight: 700;
  font-size: 0.875rem;
}

.is-nm { --soft: var(--slot-nm-soft); --line: var(--slot-nm-soft-line); --solid: var(--slot-nm); }
.is-hd { --soft: var(--slot-hd-soft); --line: var(--slot-hd-soft-line); --solid: var(--slot-hd); }
.is-hr { --soft: var(--slot-hr-soft); --line: var(--slot-hr-soft-line); --solid: var(--slot-hr); }
.is-dt { --soft: var(--slot-dt-soft); --line: var(--slot-dt-soft-line); --solid: var(--slot-dt); }
.is-fm { --soft: var(--slot-fm-soft); --line: var(--slot-fm-soft-line); --solid: var(--slot-fm); }
.is-tb { --soft: var(--slot-tb-soft); --line: var(--slot-tb-soft-line); --solid: var(--slot-tb-ring); }

/* Checks */
.mpe-checks {
  padding: 12px 16px;
  margin-bottom: 18px;
}

.mpe-checks.has-warn {
  border-color: var(--warning-border);
}

.mpe-checks__title {
  display: flex;
  align-items: center;
  gap: 8px;
  font-weight: 700;
  font-size: 0.875rem;
  margin-bottom: 8px;
}

.mpe-checks__list {
  list-style: none;
  margin: 0;
  padding: 0;
  display: flex;
  flex-direction: column;
  gap: 4px;
  font-size: 0.8125rem;
  color: var(--text-secondary);
}

.mpe-checks__list li {
  display: flex;
  align-items: baseline;
  gap: 8px;
}

.mpe-checks__dot {
  flex: none;
  width: 8px;
  height: 8px;
  border-radius: 2px;
  background: var(--text-muted);
  transform: translateY(1px);
}

.mpe-checks__list .is-ok .mpe-checks__dot { background: var(--success); }
.mpe-checks__list .is-warning .mpe-checks__dot { background: var(--warning); }
.mpe-checks__list .is-danger .mpe-checks__dot { background: var(--danger); }
.mpe-checks__list .is-warning,
.mpe-checks__list .is-danger { color: var(--text); }

.publish-list {
  margin: 14px 0;
  padding: 12px 14px;
  border: 1px solid var(--border);
  border-radius: var(--radius-control);
  background: var(--surface-2);
}

/* Groups */
.mpe-groups {
  display: flex;
  flex-direction: column;
  gap: 18px;
}

.mpe-group {
  border: 1px solid var(--line);
  border-radius: var(--radius-panel);
  background: var(--surface);
  overflow: hidden;
  scroll-margin-top: calc(var(--header-h) + 16px);
}

.mpe-group__head {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 12px 16px;
  background: var(--soft);
  border-bottom: 1px solid var(--line);
}

.mpe-group__title {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
}

.mpe-group__title h3 {
  margin: 0;
}

.mpe-rows {
  list-style: none;
  margin: 0;
  padding: 0;
}

.mpe-row {
  position: relative;
  display: grid;
  grid-template-columns: auto minmax(0, 1fr) auto auto;
  align-items: center;
  gap: 16px;
  padding: 14px 16px 14px 20px;
  border-bottom: 1px solid var(--border);
}

.mpe-row:last-child {
  border-bottom: 0;
}

.mpe-row::before {
  content: '';
  position: absolute;
  inset: 0 auto 0 0;
  width: 4px;
  background: var(--solid);
}

.mpe-row__main {
  min-width: 0;
}

.mpe-row__title {
  font-weight: 600;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.mpe-row__artist {
  color: var(--text-secondary);
  font-weight: 500;
}

.mpe-row__meta {
  display: flex;
  flex-wrap: wrap;
  gap: 2px 10px;
  margin-top: 2px;
  font-size: 0.8125rem;
  color: var(--text-muted);
}

.mpe-row__ver {
  color: var(--text);
  font-weight: 500;
}

.mpe-row__note {
  margin-top: 6px;
  padding-left: 8px;
  border-left: 2px solid var(--line);
  font-size: 0.8125rem;
  color: var(--text-secondary);
}

.mpe-row__stats {
  display: grid;
  grid-template-columns: repeat(4, auto);
  gap: 4px 14px;
  margin: 0;
}

.mpe-row__stats div {
  display: flex;
  flex-direction: column;
  align-items: flex-end;
}

.mpe-row__stats dt {
  font-family: var(--font-mono);
  font-size: 0.6875rem;
  letter-spacing: 0.06em;
  color: var(--text-muted);
}

.mpe-row__stats dd {
  margin: 0;
  font-weight: 600;
  font-size: 0.875rem;
}

.mpe-row__actions {
  display: flex;
  gap: 6px;
}

@media (max-width: 1023px) {
  .mpe-row {
    grid-template-columns: auto minmax(0, 1fr) auto;
  }
  .mpe-row__stats {
    grid-column: 2 / -1;
    grid-row: 2;
    justify-content: start;
  }
  .mpe-row__stats div {
    align-items: flex-start;
  }
}

@media (max-width: 599px) {
  .mpe-row {
    grid-template-columns: auto minmax(0, 1fr);
    gap: 10px 12px;
    padding: 12px 12px 12px 16px;
  }
  .mpe-row__title {
    white-space: normal;
  }
  .mpe-row__stats {
    grid-column: 1 / -1;
    grid-template-columns: repeat(4, 1fr);
  }
  .mpe-row__actions {
    grid-column: 1 / -1;
    justify-content: flex-end;
  }
}

.mpe-empty-groups {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
  padding: 12px 14px;
  border: 1px dashed var(--border-strong);
  border-radius: var(--radius-panel);
}

.mpe-empty-groups__btn {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 32px;
  padding: 0 10px;
  border: 1px solid var(--border-control);
  border-radius: var(--radius-control);
  background: var(--surface);
  color: var(--text);
  font-size: 0.8125rem;
  font-weight: 600;
  cursor: pointer;
}

.mpe-empty-groups__btn:hover:not(:disabled) {
  background: var(--surface-2);
}

.mpe-empty-groups__btn:disabled {
  opacity: 0.5;
  cursor: not-allowed;
}

/* Slot dialog */
.slot-form {
  display: flex;
  flex-direction: column;
  gap: 18px;
}

.slot-form__block {
  border: 0;
  margin: 0;
  padding: 0;
  display: flex;
  flex-direction: column;
  gap: 10px;
  min-width: 0;
}

.slot-form__block > legend {
  padding: 0;
  margin-bottom: 8px;
  font-family: var(--font-mono);
  text-transform: uppercase;
  letter-spacing: 0.08em;
  font-size: 0.75rem;
  color: var(--text-muted);
}

.slot-cats {
  display: grid;
  grid-template-columns: repeat(6, minmax(0, 1fr));
  gap: 6px;
}

@media (max-width: 599px) {
  .slot-cats {
    grid-template-columns: repeat(3, minmax(0, 1fr));
  }
}

.slot-cat {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 4px;
  padding: 8px 4px;
  border: 1px solid var(--border);
  border-radius: var(--radius-control);
  background: var(--surface);
  color: var(--text-secondary);
  cursor: pointer;
}

.slot-cat:hover:not(:disabled) {
  border-color: var(--border-control);
}

.slot-cat.is-active {
  border-color: var(--accent);
  background: var(--accent-subtle);
  color: var(--text);
  box-shadow: inset 0 -3px 0 var(--accent);
}

.slot-cat:disabled {
  opacity: 0.4;
  cursor: not-allowed;
}

.slot-cat:focus-visible {
  outline: 2px solid var(--focus);
  outline-offset: 2px;
}

.slot-cat__name {
  font-size: 0.75rem;
  font-weight: 600;
}

.slot-form__row {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-end;
  gap: 16px;
}

.slot-form__order {
  width: 180px;
}

.slot-form__preview {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.slot-form__lookup {
  display: grid;
  grid-template-columns: minmax(0, 1fr) auto;
  align-items: end;
  gap: 10px;
}

@media (max-width: 599px) {
  .slot-form__lookup {
    grid-template-columns: 1fr;
  }
}

.slot-form__grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 12px 14px;
}

.slot-form__grid--3 {
  grid-template-columns: repeat(3, minmax(0, 1fr));
}

@media (max-width: 599px) {
  .slot-form__grid,
  .slot-form__grid--3 {
    grid-template-columns: 1fr;
  }
}

.slot-hint {
  display: flex;
  align-items: flex-start;
  gap: 6px;
  font-size: 0.8125rem;
  color: var(--text-secondary);
  line-height: 1.45;
}

.slot-hint :deep(svg) {
  margin-top: 2px;
}

.slot-hint.is-warning {
  color: var(--warning-text);
}

.slot-hint.is-success {
  color: var(--success-text);
}

.slot-banner {
  display: flex;
  gap: 10px;
  padding: 12px 14px;
  border-radius: var(--radius-control);
  border: 1px solid var(--warning-border);
  background: var(--warning-bg);
  color: var(--warning-text);
}

.slot-banner.is-danger {
  border-color: var(--danger-border);
  background: var(--danger-bg);
  color: var(--danger-text);
}

.slot-banner__title {
  font-weight: 700;
}

.slot-banner__text {
  font-size: 0.8125rem;
  color: var(--text-secondary);
  margin-top: 2px;
}

.dialog-foot {
  display: flex;
  flex-wrap: wrap;
  justify-content: flex-end;
  gap: 8px;
}
</style>
