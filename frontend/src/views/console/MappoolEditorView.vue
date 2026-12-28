<script setup lang="ts">
import type { SlotCategory, SlotView } from '@/api/types'
import type { SlotInput } from '@/api/inputs'
import { ApiError } from '@/api/client'
import type { InputInstance } from 'element-plus'
import type { MappoolView } from '@/api/types'
import { computed, nextTick, reactive, ref, watch } from 'vue'
import { onBeforeRouteLeave, onBeforeRouteUpdate, useRoute } from 'vue-router'
import { useWorkspaceAccess } from '@/composables/useWorkspaceAccess'
import { useI18n } from 'vue-i18n'
import { ElMessage, ElMessageBox } from 'element-plus'
import { mappools as mappoolsApi, osu as osuApi, toApiError } from '@/api'
import { useIsMobile } from '@/composables/useMediaQuery'
import {
  SLOT_CATEGORIES,
  SLOT_NAMES,
  OSU_BEATMAP_URL,
  slotLabel,
  slotNameLocal,
  stageTypeLabel,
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
const { t, locale } = useI18n()
const listSep = computed(() => (locale.value.startsWith('zh') || locale.value === 'ja' ? '、' : ', '))

const tid = ref(String(route.params.id))
const pid = ref(String(route.params.mappoolId))
const backTo = computed(() => ({ name: 'console-stages', params: { id: tid.value } }))
const publicTo = computed(() => ({ name: 'tournament-mappools', params: { id: tid.value } }))

const MODES = [
  { value: 'osu', label: 'osu!standard' },
  { value: 'taiko', label: 'osu!taiko' },
  { value: 'fruits', label: 'osu!catch' },
  { value: 'mania', label: 'osu!mania' },
]

/* ------------------------------------------------------------ helpers */
function intOrNull(v: string | number | null | undefined) {
  if (v === null || v === undefined || v === '') return null
  const n = Number(String(v).trim())
  return Number.isFinite(n) && Number.isInteger(n) ? n : NaN
}
function decOrNull(v: string | number | null | undefined, digits = 2) {
  if (v === null || v === undefined || v === '') return null
  const n = Number(v)
  if (!Number.isFinite(n)) return NaN
  const f = 10 ** digits
  return Math.round(n * f) / f
}
function strOrNull(v: string | null | undefined) {
  const s = v === null || v === undefined ? '' : String(v).trim()
  return s ? s : null
}
function describeError(e: unknown, fallback = t('common.operationFailed')) {
  const err = toApiError(e)
  if (err.code === 'ABORTED') return ''
  if (err.status === 401) return t('mappool.err401')
  if (err.status === 403) return t('mappool.err403')
  if (err.status === 404) return t('mappool.err404')
  if (err.code === 'TOURNAMENT_ARCHIVED') return t('mappool.errArchived')
  return err.message || fallback
}

/* --------------------------------------------------------------- load */
const pool = ref<MappoolView | null>(null)
const loading = ref(true)
const error = ref<ApiError | null>(null)
const { access, allowed } = useWorkspaceAccess(tid.value, 'mappool')

const errorTitle = computed(() => {
  const s = error.value?.status
  if (s === 403) return t('mappool.errNoPermTitle')
  if (s === 404) return t('mappool.errNotFoundTitle')
  return t('mappool.errLoadTitle')
})
const errorText = computed(() => (error.value ? describeError(error.value, t('common.retryLater')) : ''))

let loadVersion = 0
async function load({ silent = false } = {}) {
  const version = ++loadVersion
  if (!silent) loading.value = true
  try {
    const data = await mappoolsApi.get(pid.value)
    if (version !== loadVersion) return
    if (String(data.id) !== pid.value || String(data.tournamentId) !== tid.value) {
      pool.value = null
      throw new ApiError({ status: 404, code: 'NOT_FOUND' })
    }
    const preserve = silent && pool.value?.id === data.id && infoDirty.value
    pool.value = data
    error.value = null
    if (!preserve) syncInfo()
  } catch (e) {
    if (version !== loadVersion) return
    const err = toApiError(e)
    if (err.code === 'ABORTED') return
    if (!silent || !pool.value) error.value = err
    else ElMessage.error(describeError(err, t('mappool.refreshFailed')))
  } finally {
    if (version === loadVersion) loading.value = false
  }
}

const canEdit = computed(() => allowed() && !!pool.value)

const slots = computed(() => sortSlots(pool.value?.slots || []))
const groups = computed(() =>
  SLOT_CATEGORIES.map((cat) => {
    const nameLocal = slotNameLocal(cat, t)
    return {
      category: cat,
      name: SLOT_NAMES[cat],
      nameLocal,
      showLocal: Boolean(nameLocal && nameLocal !== SLOT_NAMES[cat]),
      slots: slots.value.filter((s) => s.category === cat),
    }
  }),
)
const filledGroups = computed(() => groups.value.filter((g) => g.slots.length))
const emptyGroups = computed(() => groups.value.filter((g) => !g.slots.length))
const hasTb = computed(() => slots.value.some((s) => s.category === 'TB'))

/* ------------------------------------------------------- validation */
const checks = computed(() => {
  const list = []
  const all = slots.value
  if (!all.length) {
    list.push({ level: 'danger', text: t('mappool.checkEmpty') })
    return list
  }
  list.push(
    hasTb.value
      ? { level: 'ok', text: t('mappool.checkHasTb') }
      : { level: 'warning', text: t('mappool.checkNoTb') },
  )
  const byMap = new Map()
  for (const s of all) {
    if (!byMap.has(s.beatmapId)) byMap.set(s.beatmapId, [])
    byMap.get(s.beatmapId).push(s.label || slotLabel(s.category, s.orderIndex))
  }
  const dups = [...byMap.entries()].filter(([, labels]) => labels.length > 1)
  if (dups.length) {
    for (const [id, labels] of dups) {
      list.push({ level: 'warning', text: t('mappool.checkDup', { id, labels: labels.join(listSep.value) }) })
    }
  } else {
    list.push({ level: 'ok', text: t('mappool.checkNoDup') })
  }
  const modes = new Set(all.map((s) => s.mode).filter(Boolean))
  if (modes.size > 1) list.push({ level: 'warning', text: t('mappool.checkMultiMode', { modes: [...modes].join(' / ') }) })
  const incomplete = all.filter((s) => !s.artist || !s.title || !s.version)
  if (incomplete.length) {
    list.push({
      level: 'warning',
      text: t('mappool.checkIncomplete', { labels: incomplete.map((s) => s.label).join(listSep.value) }),
    })
  }
  for (const g of groups.value) {
    if (g.category === 'TB' || g.slots.length < 2) continue
    const idx = g.slots.map((s) => s.orderIndex)
    const max = Math.max(...idx)
    if (max !== idx.length) list.push({ level: 'info', text: t('mappool.checkGap', { cat: g.category, idx: idx.join(', ') }) })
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
  if (!canEdit.value || !allowed()) return
  infoErrors.name = ''
  infoErrors.description = ''
  const name = info.name.trim()
  if (!name) {
    infoErrors.name = t('mappool.nameRequired')
    return
  }
  if (name.length > 100) {
    infoErrors.name = t('mappool.nameMax')
    return
  }
  if (info.description.length > 500) {
    infoErrors.description = t('mappool.descMax')
    return
  }
  infoSaving.value = true
  try {
    const updated = await mappoolsApi.update(pid.value, { name, description: strOrNull(info.description) })
    if (updated && typeof updated === 'object') pool.value = updated
    syncInfo()
    ElMessage.success(t('mappool.infoSaved'))
    await load({ silent: true })
  } catch (e) {
    const err = toApiError(e)
    if (err.fieldErrors.name) infoErrors.name = err.fieldErrors.name
    if (err.fieldErrors.description) infoErrors.description = err.fieldErrors.description
    ElMessage.error(describeError(err, t('mappool.infoSaveFailed')))
  } finally {
    infoSaving.value = false
  }
}

async function guardLeave() {
  if (!infoDirty.value && !slotDialog.open) return true
  try {
    await ElMessageBox.confirm(t('mappool.leaveConfirm'), t('common.discardTitle'), {
      confirmButtonText: t('common.leave'),
      cancelButtonText: t('common.keepEditing'),
      type: 'warning',
    })
    return true
  } catch {
    return false
  }
}
onBeforeRouteLeave(guardLeave)
onBeforeRouteUpdate((to, from) => to.path === from.path || guardLeave())

/* ----------------------------------------------------- publish state */
const publishDialog = ref(false)
const publishing = ref(false)

async function doPublish() {
  if (!canEdit.value || !allowed()) return
  publishing.value = true
  try {
    const updated = await mappoolsApi.publish(pid.value)
    if (updated && typeof updated === 'object') pool.value = updated
    publishDialog.value = false
    ElMessage.success(t('mappool.publishedToast'))
    await load({ silent: true })
  } catch (e) {
    ElMessage.error(describeError(e, t('mappool.publishFailed')))
  } finally {
    publishing.value = false
  }
}

async function doUnpublish() {
  if (!canEdit.value || !allowed()) return
  try {
    await ElMessageBox.confirm(
      t('mappool.unpublishConfirm'),
      t('mappool.unpublishTitle'),
      { confirmButtonText: t('mappool.unpublish'), cancelButtonText: t('common.cancel'), type: 'warning' },
    )
  } catch {
    return
  }
  if (!canEdit.value || !allowed()) return
  publishing.value = true
  try {
    const updated = await mappoolsApi.unpublish(pid.value)
    if (updated && typeof updated === 'object') pool.value = updated
    ElMessage.success(t('mappool.unpublishedToast'))
    await load({ silent: true })
  } catch (e) {
    ElMessage.error(describeError(e, t('mappool.unpublishFailed')))
  } finally {
    publishing.value = false
  }
}

/* -------------------------------------------------------- slot dialog */
const emptyForm = () => ({
  category: 'NM' as SlotCategory,
  orderIndex: 1,
  beatmapId: '',
  beatmapsetId: '',
  artist: '',
  title: '',
  version: '',
  mapper: '',
  starRating: null as number | null,
  mode: 'osu',
  totalLength: null as number | null,
  bpm: null as number | null,
  customNote: '',
})

const slotDialog = reactive({
  open: false,
  editing: null as SlotView | null,
  saving: false,
  form: emptyForm(),
  errors: {} as Record<string, string>,
  banner: null as { kind: string; title: string; text: string } | null,
  manualRequired: false,
})
const fetchState = reactive({ loading: false, kind: '', text: '' })
const artistInput = ref<InputInstance | null>(null)

function nextIndex(cat: SlotCategory) {
  if (cat === 'TB') return 1
  const used = slots.value.filter((s) => s.category === cat).map((s) => s.orderIndex)
  return used.length ? Math.min(99, Math.max(...used) + 1) : 1
}

function openAdd(cat: SlotCategory = 'NM') {
  const category = cat === 'TB' && hasTb.value ? 'NM' : cat
  slotDialog.editing = null
  slotDialog.form = { ...emptyForm(), category, orderIndex: nextIndex(category) }
  resetDialogState()
  slotDialog.open = true
}

function openEdit(slot: SlotView) {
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

function pickCategory(cat: SlotCategory) {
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

let lookupVersion = 0
watch([() => slotDialog.form, () => slotDialog.form.beatmapId, () => slotDialog.open],
  ([form, beatmapId, open], [previous, oldId]) => {
    lookupVersion++
    if (!open || form !== previous || beatmapId === oldId) return
    const { category, orderIndex, customNote } = form
    Object.assign(form, { ...emptyForm(), category, orderIndex, beatmapId, customNote })
    resetDialogState()
  }, { flush: 'sync' })

async function fetchFromOsu() {
  const version = ++lookupVersion
  const id = intOrNull(slotDialog.form.beatmapId)
  if (!id || Number.isNaN(id) || id <= 0) {
    slotDialog.errors = { ...slotDialog.errors, beatmapId: t('mappool.beatmapIdFetchInvalid') }
    return
  }
  slotDialog.errors = { ...slotDialog.errors, beatmapId: '' }
  fetchState.loading = true
  fetchState.kind = ''
  fetchState.text = ''
  try {
    const b = await osuApi.beatmap(id)
    if (version !== lookupVersion) return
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
    fetchState.text = t('mappool.fetchOk', {
      artist: b.artist || '—',
      title: b.title || '—',
      version: b.version || '—',
    })
    slotDialog.manualRequired = false
  } catch (e) {
    if (version !== lookupVersion) return
    const err = toApiError(e)
    if (err.code === 'ABORTED') return
    fetchState.kind = 'error'
    if (err.status === 503) {
      fetchState.text = t('mappool.fetch503')
      slotDialog.manualRequired = true
    } else if (err.status === 502) {
      fetchState.text = t('mappool.fetch502')
      slotDialog.manualRequired = true
    } else if (err.status === 404) {
      fetchState.text = t('mappool.fetch404', { id })
    } else {
      fetchState.text = describeError(err, t('mappool.fetchFailed'))
    }
  } finally {
    if (version === lookupVersion) fetchState.loading = false
  }
}

function validateSlot() {
  const f = slotDialog.form
  const errors: Record<string, string> = {}
  const order = intOrNull(f.orderIndex)
  if (f.category !== 'TB' && (order === null || Number.isNaN(order) || order < 1 || order > 99)) {
    errors.orderIndex = t('mappool.orderInvalid')
  }
  const bid = intOrNull(f.beatmapId)
  if (bid === null) errors.beatmapId = t('mappool.beatmapIdRequired')
  else if (Number.isNaN(bid) || bid <= 0 || bid > 2147483647) errors.beatmapId = t('mappool.beatmapIdInvalid')
  const sid = intOrNull(f.beatmapsetId)
  if (sid !== null && (Number.isNaN(sid) || sid <= 0 || sid > 2147483647)) errors.beatmapsetId = t('mappool.beatmapsetInvalid')
  if (f.starRating != null && (f.starRating < 0 || f.starRating > 99.99)) errors.starRating = t('mappool.starInvalid')
  if (f.bpm != null && (f.bpm < 0 || f.bpm > 10000)) errors.bpm = t('mappool.bpmInvalid')
  if (f.totalLength != null && (f.totalLength < 0 || f.totalLength > 86400 || !Number.isInteger(Number(f.totalLength)))) {
    errors.totalLength = t('mappool.lengthInvalid')
  }
  if (f.customNote.length > 500) errors.customNote = t('mappool.slotNoteMax')
  if (slotDialog.manualRequired) {
    if (!f.artist.trim()) errors.artist = t('mappool.manualRequired')
    if (!f.title.trim()) errors.title = t('mappool.manualRequired')
    if (!f.version.trim()) errors.version = t('mappool.manualRequired')
  }
  slotDialog.errors = errors
  return Object.keys(errors).length === 0
}

function buildSlotBody(): SlotInput | null {
  const f = slotDialog.form
  const beatmapId = intOrNull(f.beatmapId)
  if (beatmapId === null) return null
  return {
    category: f.category,
    orderIndex: f.category === 'TB' ? 1 : Number(f.orderIndex),
    beatmapId,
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
  if (!canEdit.value || !allowed()) return
  slotDialog.banner = null
  if (slotDialog.saving || fetchState.loading || !validateSlot()) return
  const body = buildSlotBody()
  if (!body) return
  slotDialog.saving = true
  try {
    if (slotDialog.editing) {
      await mappoolsApi.updateSlot(slotDialog.editing.id, body)
      ElMessage.success(t('mappool.slotUpdated', { label: previewLabel.value }))
    } else {
      await mappoolsApi.createSlot(pid.value, body)
      ElMessage.success(t('mappool.slotAdded', { label: previewLabel.value }))
    }
    slotDialog.open = false
    await load({ silent: true })
  } catch (e) {
    const err = toApiError(e)
    if (err.code === 'ABORTED') return
    const fe: Record<string, string> = {}
    for (const [k, v] of Object.entries(err.fieldErrors || {})) fe[k] = v
    slotDialog.errors = fe
    if (err.status === 502 || err.status === 503) {
      slotDialog.manualRequired = true
      slotDialog.banner = {
        kind: 'warning',
        title: t('mappool.manualBannerTitle'),
        text: t('mappool.manualBannerDesc'),
      }
      await nextTick()
      artistInput.value?.focus?.()
    } else if (err.status === 409) {
      slotDialog.banner = {
        kind: 'danger',
        title: f409Title(err),
        text: err.message || t('mappool.conflictFallback'),
      }
    } else {
      slotDialog.banner = { kind: 'danger', title: t('console.stages.saveFailed'), text: describeError(err, t('mappool.slotSaveFailed')) }
    }
  } finally {
    slotDialog.saving = false
  }
}

function f409Title(err: ApiError) {
  const code = err.code || ''
  if (code === 'TB_SLOT_EXISTS' || /TB/i.test(code)) return t('mappool.tbLimit')
  if (code === 'SLOT_EXISTS' || code === 'SLOT_LABEL_EXISTS' || /DUPLICATE|EXISTS/i.test(code)) {
    return t('mappool.conflictExists', { label: previewLabel.value })
  }
  return t('mappool.conflictTitle')
}

async function removeSlot(slot: SlotView) {
  if (!canEdit.value || !allowed()) return
  try {
    await ElMessageBox.confirm(
      t('mappool.deleteConfirm', { label: slot.label, artist: slot.artist || '—', title: slot.title || '—' }),
      t('mappool.deleteTitle'),
      { confirmButtonText: t('common.delete'), cancelButtonText: t('common.cancel'), type: 'warning', confirmButtonClass: 'el-button--danger' },
    )
  } catch {
    return
  }
  if (!canEdit.value || !allowed()) return
  try {
    await mappoolsApi.deleteSlot(slot.id)
    ElMessage.success(t('mappool.slotDeleted', { label: slot.label }))
  } catch (e) {
    const err = toApiError(e)
    if (err.status === 409) {
      ElMessage.error(t('mappool.slotDeleteConflict', { label: slot.label, msg: err.message || t('mappool.slotDeleteUsed') }))
    } else {
      ElMessage.error(describeError(err, t('mappool.slotDeleteFailed')))
    }
  } finally {
    await load({ silent: true })
  }
}

function scrollToGroup(cat: SlotCategory) {
  const el = document.getElementById(`pool-group-${cat}`)
  if (el) el.scrollIntoView({ behavior: 'smooth', block: 'start' })
}

load()
access.run()

function bpmText(v: number | string | null | undefined) {
  if (v === null || v === undefined || v === '') return '—'
  const n = Number(v)
  return formatDecimal(n, n % 1 ? 1 : 0)
}
</script>

<template>
  <div class="mpe container container--wide page-section">
    <nav class="mpe__crumbs" :aria-label="t('common.breadcrumb')">
      <TmButton variant="link" size="sm" icon-left="arrowLeft" :to="backTo">{{ t('mappool.backToStages') }}</TmButton>
      <span class="tm-eyebrow">CONSOLE / MAPPOOL EDITOR · #{{ pid }}</span>
    </nav>

    <ErrorState v-if="access.error.value" compact :error="access.error.value" @retry="access.run()" />

    <div v-if="loading && !pool" class="stack">
      <LoadingSkeleton variant="header" />
      <LoadingSkeleton variant="table" :count="6" />
    </div>

    <ErrorState v-else-if="error && !pool" :title="errorTitle" :error="errorText" @retry="load()">
      <TmButton size="sm" :to="backTo">{{ t('mappool.backToStagesShort') }}</TmButton>
    </ErrorState>

    <template v-else-if="pool">
      <!-- Hero -->
      <header class="mpe-hero panel ticket-lg">
        <div class="mpe-hero__main">
          <p class="tm-eyebrow">
            {{ pool.stageType ? stageTypeLabel(pool.stageType, t) : t('mappool.stageFallback') }} · {{ pool.stageName || '—' }}
          </p>
          <h1 class="tm-h1 mpe-hero__title break-anywhere">{{ pool.name || t('mappool.unnamedPool') }}</h1>
          <div class="cluster mpe-hero__stamps">
            <StatusStamp v-if="pool.published" kind="success" :label="t('mappool.publishedStamp')" dot />
            <StatusStamp v-else kind="warning" :label="t('mappool.draftStamp')" />
            <StatusStamp v-if="!canEdit" kind="muted" :label="t('common.readonly')" />
            <span class="tm-xs tm-muted tm-num">
              {{ t('console.stages.slotsCount', { count: slots.length }) }}
              <template v-if="pool.publishedAt"> · {{ t('common.publishedAt', { time: formatDateTime(pool.publishedAt) }) }}</template>
              <template v-if="pool.updatedAt"> · {{ t('common.updatedAt', { time: formatDateTime(pool.updatedAt) }) }}</template>
            </span>
          </div>
        </div>
        <div class="mpe-hero__actions">
          <TmButton variant="ghost" size="sm" icon-left="refresh" :loading="loading" @click="load({ silent: true }); access.run()">{{ t('common.refresh') }}</TmButton>
          <TmButton variant="secondary" size="sm" icon-left="external" :to="publicTo">{{ t('mappool.publicPoolPage') }}</TmButton>
          <TmButton
            v-if="pool.published"
            variant="danger"
            size="md"
            icon-left="lock"
            :loading="publishing"
            :disabled="!canEdit"
            @click="doUnpublish"
          >{{ t('mappool.unpublish') }}</TmButton>
          <TmButton
            v-else
            variant="signal"
            size="md"
            icon-left="broadcast"
            :disabled="!canEdit || !slots.length"
            @click="publishDialog = true"
          >{{ t('mappool.publishPool') }}</TmButton>
        </div>
      </header>

      <p v-if="!canEdit" class="mpe-note" role="note">
        <TmIcon name="info" :size="16" /> {{ t('mappool.noPermNote') }}
      </p>

      <!-- 01 Info -->
      <section class="mpe-section" aria-labelledby="pool-info-h">
        <SectionHeading id="pool-info-h" index="01" eyebrow="POOL INFO" :title="t('mappool.infoTitle')" :level="2"
          :description="t('mappool.infoDesc')" />
        <form class="mpe-info panel panel--pad" @submit.prevent="saveInfo">
          <div class="mpe-info__grid">
            <label class="mpe-field">
              <span class="mpe-field__label">{{ t('mappool.nameLabel') }} <em>*</em></span>
              <el-input v-model="info.name" maxlength="100" show-word-limit :placeholder="t('mappool.namePlaceholder')" :disabled="!canEdit" />
              <span v-if="infoErrors.name" class="mpe-field__err">{{ infoErrors.name }}</span>
            </label>
            <label class="mpe-field mpe-field--wide">
              <span class="mpe-field__label">{{ t('mappool.descLabel') }}</span>
              <el-input
                v-model="info.description"
                type="textarea"
                :autosize="{ minRows: 2, maxRows: 6 }"
                maxlength="500"
                show-word-limit
                :placeholder="t('mappool.descPlaceholder')"
                :disabled="!canEdit"
              />
              <span v-if="infoErrors.description" class="mpe-field__err">{{ infoErrors.description }}</span>
            </label>
          </div>
          <div class="mpe-info__foot">
            <span class="tm-xs" :class="infoDirty ? 'mpe-dirty' : 'tm-muted'">
              {{ infoDirty ? t('mappool.dirty') : t('common.saved') }}
            </span>
            <div class="cluster">
              <TmButton v-if="infoDirty" variant="ghost" size="sm" @click="syncInfo">{{ t('common.reset') }}</TmButton>
              <TmButton type="submit" variant="primary" size="sm" :loading="infoSaving" :disabled="!infoDirty || !canEdit">{{ t('mappool.saveInfo') }}</TmButton>
            </div>
          </div>
        </form>
      </section>

      <!-- 02 Slots -->
      <section class="mpe-section" aria-labelledby="pool-slots-h">
        <SectionHeading id="pool-slots-h" index="02" eyebrow="SLOTS" :title="t('mappool.slotsTitle')" :level="2"
          :description="t('mappool.slotsDesc')">
          <template #actions>
            <TmButton variant="primary" icon-left="plus" :disabled="!canEdit" @click="openAdd('NM')">{{ t('mappool.addSlot') }}</TmButton>
          </template>
        </SectionHeading>

        <!-- Outline -->
        <div class="mpe-outline" role="list" :aria-label="t('mappool.outlineAria')">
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
            <span class="mpe-outline__name">{{ g.nameLocal }}</span>
            <span class="mpe-outline__count tm-num">{{ g.slots.length }}</span>
          </button>
        </div>

        <!-- Validation -->
        <div class="mpe-checks panel panel--quiet" :class="{ 'has-warn': warnCount }">
          <p class="mpe-checks__title">
            <TmIcon :name="warnCount ? 'alert' : 'check'" :size="16" />
            {{ warnCount ? t('mappool.checksWarn', { count: warnCount }) : t('mappool.checksOk') }}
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
          :title="t('mappool.emptyTitle')"
          :description="t('mappool.emptyDesc')"
        >
          <TmButton variant="primary" icon-left="plus" :disabled="!canEdit" @click="openAdd('NM')">{{ t('mappool.addNm1') }}</TmButton>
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
                <span class="tm-xs tm-muted"><template v-if="g.showLocal">{{ g.nameLocal }} · </template>{{ t('mappool.countUnit', { count: g.slots.length }) }}</span>
              </div>
              <TmButton
                v-if="g.category !== 'TB'"
                variant="ghost"
                size="sm"
                icon-left="plus"
                :disabled="!canEdit"
                @click="openAdd(g.category)"
              >{{ t('mappool.addCategory', { cat: g.category }) }}</TmButton>
            </header>

            <ol class="mpe-rows">
              <li v-for="s in g.slots" :key="s.id" class="mpe-row">
                <div class="mpe-row__ticket">
                  <SlotTicket :category="s.category" :label="s.label" :order-index="s.orderIndex" size="lg" />
                </div>
                <div class="mpe-row__main">
                  <p class="mpe-row__title" :title="`${s.artist || '—'} — ${s.title || '—'}`">
                    <span class="mpe-row__artist">{{ s.artist || t('common.unknownArtist') }}</span>
                    <span aria-hidden="true"> — </span>
                    <span>{{ s.title || t('common.unnamed') }}</span>
                  </p>
                  <p class="mpe-row__meta">
                    <span class="mpe-row__ver">[{{ s.version || '—' }}]</span>
                    <span v-if="s.mapper">{{ t('common.mappedBy', { mapper: s.mapper }) }}</span>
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
                      <a v-if="OSU_BEATMAP_URL(s.beatmapId)" :href="OSU_BEATMAP_URL(s.beatmapId) ?? undefined" target="_blank" rel="noopener noreferrer">{{ s.beatmapId }}</a>
                      <template v-else>{{ s.beatmapId ?? '—' }}</template>
                    </dd>
                  </div>
                </dl>
                <div class="mpe-row__actions">
                  <TmButton variant="ghost" size="sm" icon-left="pencil" :disabled="!canEdit" :aria-label="t('mappool.editSlotAria', { label: s.label })" @click="openEdit(s)">
                    <span v-if="!isMobile">{{ t('common.edit') }}</span>
                  </TmButton>
                  <TmButton variant="danger" size="sm" icon-left="close" :disabled="!canEdit" :aria-label="t('mappool.deleteSlotAria', { label: s.label })" @click="removeSlot(s)">
                    <span v-if="!isMobile">{{ t('common.delete') }}</span>
                  </TmButton>
                </div>
              </li>
            </ol>
          </section>

          <div v-if="emptyGroups.length" class="mpe-empty-groups">
            <span class="tm-xs tm-muted">{{ t('mappool.emptyGroupsLabel') }}</span>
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
              {{ g.nameLocal }}
            </button>
          </div>
        </div>
      </section>
    </template>

    <!-- Slot dialog -->
    <el-dialog
      v-model="slotDialog.open"
      class="tm-dialog"
      :title="slotDialog.editing ? t('mappool.editSlotTitle', { label: slotDialog.editing.label }) : t('mappool.addSlot')"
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
          <legend class="mpe-field__label">{{ t('mappool.categoryLegend') }}</legend>
          <div class="slot-cats" role="radiogroup" :aria-label="t('mappool.categoryAria')">
            <button
              v-for="c in SLOT_CATEGORIES"
              :key="c"
              type="button"
              role="radio"
              class="slot-cat"
              :class="{ 'is-active': slotDialog.form.category === c }"
              :aria-checked="slotDialog.form.category === c"
              :disabled="c === 'TB' && tbBlocked"
              :title="c === 'TB' && tbBlocked ? t('mappool.tbLimit') : SLOT_NAMES[c]"
              @click="pickCategory(c)"
            >
              <SlotTicket :category="c" :show-index="false" size="md" />
              <span class="slot-cat__name">{{ slotNameLocal(c, t) }}</span>
            </button>
          </div>
          <div class="slot-form__row">
            <label v-if="slotDialog.form.category !== 'TB'" class="mpe-field slot-form__order">
              <span class="mpe-field__label">{{ t('mappool.orderLabel') }}</span>
              <el-input-number v-model="slotDialog.form.orderIndex" :min="1" :max="99" :step="1" :precision="0" step-strictly />
              <span v-if="slotDialog.errors.orderIndex" class="mpe-field__err">{{ slotDialog.errors.orderIndex }}</span>
            </label>
            <div class="slot-form__preview">
              <span class="mpe-field__label">{{ t('mappool.previewLabel') }}</span>
              <SlotTicket :category="slotDialog.form.category" :label="previewLabel" size="lg" />
            </div>
          </div>
          <p v-if="conflictSlot" class="slot-hint is-warning">
            <TmIcon name="alert" :size="14" />
            {{ slotDialog.form.category === 'TB' ? t('mappool.tbConflict') : t('mappool.slotConflict', { label: previewLabel, title: conflictSlot.title || '—' }) }}
          </p>
        </fieldset>

        <fieldset class="slot-form__block">
          <legend class="mpe-field__label">{{ t('mappool.beatmapLegend') }}</legend>
          <div class="slot-form__lookup">
            <label class="mpe-field">
              <span class="mpe-field__label">{{ t('mappool.beatmapIdLabel') }}<em>*</em></span>
              <el-input v-model.trim="slotDialog.form.beatmapId" inputmode="numeric" :placeholder="t('mappool.beatmapIdPlaceholder')" clearable @keydown.enter.prevent="fetchFromOsu" />
              <span v-if="slotDialog.errors.beatmapId" class="mpe-field__err">{{ slotDialog.errors.beatmapId }}</span>
            </label>
            <TmButton variant="secondary" icon-left="refresh" :loading="fetchState.loading" @click="fetchFromOsu">{{ t('mappool.fetchBtn') }}</TmButton>
          </div>
          <p v-if="fetchState.text" class="slot-hint" :class="fetchState.kind === 'success' ? 'is-success' : 'is-warning'" role="status">
            <TmIcon :name="fetchState.kind === 'success' ? 'check' : 'alert'" :size="14" />{{ fetchState.text }}
          </p>
          <p v-if="duplicateMap" class="slot-hint is-warning">
            <TmIcon name="alert" :size="14" />{{ t('mappool.dupMapHint', { label: duplicateMap.label }) }}
          </p>
          <p v-else-if="!fetchState.text && metaMissing && !slotDialog.manualRequired" class="slot-hint">
            <TmIcon name="info" :size="14" />{{ t('mappool.autoFetchHint') }}
          </p>

          <div class="slot-form__grid">
            <label class="mpe-field">
              <span class="mpe-field__label">{{ t('mappool.artist') }} <em v-if="slotDialog.manualRequired">*</em></span>
              <el-input ref="artistInput" v-model="slotDialog.form.artist" maxlength="255" />
              <span v-if="slotDialog.errors.artist" class="mpe-field__err">{{ slotDialog.errors.artist }}</span>
            </label>
            <label class="mpe-field">
              <span class="mpe-field__label">{{ t('mappool.title') }} <em v-if="slotDialog.manualRequired">*</em></span>
              <el-input v-model="slotDialog.form.title" maxlength="255" />
              <span v-if="slotDialog.errors.title" class="mpe-field__err">{{ slotDialog.errors.title }}</span>
            </label>
            <label class="mpe-field">
              <span class="mpe-field__label">{{ t('mappool.version') }} <em v-if="slotDialog.manualRequired">*</em></span>
              <el-input v-model="slotDialog.form.version" maxlength="255" />
              <span v-if="slotDialog.errors.version" class="mpe-field__err">{{ slotDialog.errors.version }}</span>
            </label>
            <label class="mpe-field">
              <span class="mpe-field__label">{{ t('mappool.mapper') }}</span>
              <el-input v-model="slotDialog.form.mapper" maxlength="128" />
              <span v-if="slotDialog.errors.mapper" class="mpe-field__err">{{ slotDialog.errors.mapper }}</span>
            </label>
            <label class="mpe-field">
              <span class="mpe-field__label">{{ t('mappool.beatmapsetId') }}</span>
              <el-input v-model.trim="slotDialog.form.beatmapsetId" inputmode="numeric" :placeholder="t('common.optional')" />
              <span v-if="slotDialog.errors.beatmapsetId" class="mpe-field__err">{{ slotDialog.errors.beatmapsetId }}</span>
            </label>
            <label class="mpe-field">
              <span class="mpe-field__label">{{ t('mappool.mode') }}</span>
              <el-select v-model="slotDialog.form.mode" :placeholder="t('mappool.modePlaceholder')" clearable>
                <el-option v-for="m in MODES" :key="m.value" :label="m.label" :value="m.value" />
              </el-select>
            </label>
          </div>
        </fieldset>

        <fieldset class="slot-form__block">
          <legend class="mpe-field__label">{{ t('mappool.dataLegend') }}</legend>
          <div class="slot-form__grid slot-form__grid--3">
            <label class="mpe-field">
              <span class="mpe-field__label">{{ t('mappool.starRating') }}</span>
              <el-input-number v-model="slotDialog.form.starRating" :min="0" :max="99.99" :step="0.01" :precision="2" :controls="false" placeholder="5.42" />
              <span v-if="slotDialog.errors.starRating" class="mpe-field__err">{{ slotDialog.errors.starRating }}</span>
            </label>
            <label class="mpe-field">
              <span class="mpe-field__label">BPM</span>
              <el-input-number v-model="slotDialog.form.bpm" :min="0" :max="10000" :step="1" :precision="2" :controls="false" placeholder="180" />
              <span v-if="slotDialog.errors.bpm" class="mpe-field__err">{{ slotDialog.errors.bpm }}</span>
            </label>
            <label class="mpe-field">
              <span class="mpe-field__label">{{ t('mappool.lengthLabel') }}<span class="tm-num tm-muted"> {{ slotDialog.form.totalLength != null ? formatDuration(slotDialog.form.totalLength) : '' }}</span></span>
              <el-input-number v-model="slotDialog.form.totalLength" :min="0" :max="86400" :step="1" :precision="0" :controls="false" placeholder="125" />
              <span v-if="slotDialog.errors.totalLength" class="mpe-field__err">{{ slotDialog.errors.totalLength }}</span>
            </label>
          </div>
          <label class="mpe-field">
            <span class="mpe-field__label">{{ t('mappool.slotNote') }}</span>
            <el-input v-model="slotDialog.form.customNote" type="textarea" :autosize="{ minRows: 2, maxRows: 4 }" maxlength="500" show-word-limit :placeholder="t('mappool.slotNotePlaceholder')" />
            <span v-if="slotDialog.errors.customNote" class="mpe-field__err">{{ slotDialog.errors.customNote }}</span>
          </label>
        </fieldset>
      </form>
      <template #footer>
        <div class="dialog-foot">
          <TmButton variant="ghost" @click="slotDialog.open = false">{{ t('common.cancel') }}</TmButton>
          <TmButton variant="primary" :loading="slotDialog.saving" :disabled="fetchState.loading || !canEdit" @click="submitSlot">
            {{ slotDialog.editing ? t('mappool.saveChanges') : t('mappool.addCategory', { cat: previewLabel }) }}
          </TmButton>
        </div>
      </template>
    </el-dialog>

    <!-- Publish dialog -->
    <el-dialog v-model="publishDialog" class="tm-dialog" :title="t('mappool.publishPool')" width="560px" append-to-body>
      <p class="tm-sm tm-secondary">
        {{ t('mappool.publishDesc') }}
      </p>
      <ul class="mpe-checks__list publish-list">
        <li v-for="(c, i) in checks" :key="i" :class="`is-${c.level}`">
          <span class="mpe-checks__dot" aria-hidden="true" />{{ c.text }}
        </li>
      </ul>
      <p v-if="warnCount" class="slot-hint is-warning">
        <TmIcon name="alert" :size="14" />{{ t('mappool.publishWarn', { count: warnCount }) }}
      </p>
      <template #footer>
        <div class="dialog-foot">
          <TmButton variant="ghost" @click="publishDialog = false">{{ t('mappool.publishRecheck') }}</TmButton>
          <TmButton variant="signal" icon-left="broadcast" :loading="publishing" @click="doPublish">{{ t('mappool.publishConfirm') }}</TmButton>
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
  font-size: 0.75rem;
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
