<script setup lang="ts">
import type { QualifierEntrant, QualifierImportSummary, QualifierScore, QualifierSessionStatus, SlotView } from '@/api/types'
import type { SessionUpdateInput } from '@/api/inputs'
import type { ApiError } from '@/api/client'
import type { QualifierDetail } from '@/api/types'
import { computed, nextTick, reactive, ref, watch } from 'vue'
import { onBeforeRouteLeave, onBeforeRouteUpdate, useRoute } from 'vue-router'
import { useWorkspaceAccess } from '@/composables/useWorkspaceAccess'
import { useI18n } from 'vue-i18n'
import { ElMessage, ElMessageBox } from 'element-plus'
import { qualifiers as qualifiersApi, toApiError } from '@/api'
import { useMediaQuery } from '@/composables/useMediaQuery'
import { OSU_MATCH_URL, qualifierSessionStatusLabel, sortSlots } from '@/utils/labels'
import { formatDateTime, formatDecimal, formatScore } from '@/utils/format'
import SectionHeading from '@/components/SectionHeading.vue'
import SlotTicket from '@/components/SlotTicket.vue'
import StatusStamp from '@/components/StatusStamp.vue'
import TmButton from '@/components/TmButton.vue'
import TmIcon from '@/components/TmIcon.vue'
import EmptyState from '@/components/EmptyState.vue'
import ErrorState from '@/components/ErrorState.vue'
import LoadingSkeleton from '@/components/LoadingSkeleton.vue'

const { t, locale } = useI18n()
const route = useRoute()
const wide = useMediaQuery('(min-width: 900px)')

const tid = ref(String(route.params.id))
const sid = ref(String(route.params.sessionId))
const backTo = computed(() => ({ name: 'console-qualifiers', params: { id: tid.value } }))
const standingsTo = computed(() => ({ name: 'tournament-standings', params: { id: tid.value } }))

const MAX_SCORE = 9999999999

function describeError(e: unknown, fallback = t('common.operationFailed')) {
  const err = toApiError(e)
  if (err.code === 'ABORTED') return ''
  if (err.status === 401) return t('qualifier.err401')
  if (err.status === 403) return t('qualifier.err403')
  if (err.status === 404) return t('qualifier.err404')
  if (err.code === 'TOURNAMENT_ARCHIVED') return t('qualifier.errArchived')
  if (err.code === 'OSU_API_NOT_CONFIGURED') return t('qualifier.errNoOsu')
  if (err.status === 502 || err.status === 503) return t('qualifier.errOsuDown', { msg: err.message || t('qualifier.retryLater') })
  return err.message || fallback
}

/* --------------------------------------------------------------- load */
const detail = ref<QualifierDetail | null>(null)
const loading = ref(true)
const error = ref<Pick<ApiError, 'status' | 'code' | 'message'> | null>(null)
const lastUpdated = ref<Date | null>(null)
const { access, allowed } = useWorkspaceAccess(tid.value, 'qualifier')

const errorTitle = computed(() => {
  const s = error.value?.status
  if (s === 403) return t('qualifier.errNoPermTitle')
  if (s === 404) return t('qualifier.errNotFoundTitle')
  return t('qualifier.errLoadTitle')
})

let loadVersion = 0
async function load({ silent = false } = {}) {
  const version = ++loadVersion
  if (!silent) loading.value = true
  try {
    const data = await qualifiersApi.detail(sid.value)
    if (version !== loadVersion) return
    if (String(data?.session?.id) !== sid.value || String(data.session.tournamentId) !== tid.value) {
      error.value = { status: 404, code: 'NOT_FOUND', message: t('qualifier.errNotInTournament') }
      detail.value = null
      return
    }
    detail.value = data
    error.value = null
    lastUpdated.value = new Date()
    if (!importForm.touched) importForm.mpLink = data.session.mpLink ?? ''
  } catch (e) {
    if (version !== loadVersion) return
    const err = toApiError(e)
    if (err.code === 'ABORTED') return
    if (!silent || !detail.value) error.value = err
    else ElMessage.error(describeError(err, t('qualifier.refreshFailed')))
  } finally {
    if (version === loadVersion) loading.value = false
  }
}

const canManageSession = computed(() => allowed() && !!session.value && session.value.status !== 'VOID')
const locked = computed(() => access.data.value?.draftFinalized && access.data.value.draftTiming === 'AFTER_QUALIFIERS')
const canEdit = computed(() => canManageSession.value && !locked.value)

const session = computed(() => detail.value?.session || null)
const slots = computed(() => sortSlots(detail.value?.slots || []))
const entrants = computed(() => detail.value?.entrants || [])
const scoreMap = computed(() => {
  const map = new Map<string, QualifierScore>()
  for (const s of detail.value?.scores || []) map.set(`${s.entrantId}:${s.slotId}`, s)
  return map
})
const cell = (entrantId: number, slotId: number) => scoreMap.value.get(`${entrantId}:${slotId}`) || null

const historical = computed(() => detail.value?.historicalEntrants ?? [])
const rows = computed(() =>
  [...entrants.value, ...historical.value].map((e) => {
    let total = 0
    let filled = 0
    for (const s of slots.value) {
      const c = cell(e.entrantId, s.id)
      if (c) {
        total += Number(c.score) || 0
        filled += 1
      }
    }
    return { ...e, total, filled, historical: historical.value.includes(e) }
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
  for (const r of rows.value) if (!r.historical) n += r.filled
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
type SessionTransition = Exclude<QualifierSessionStatus, 'SCHEDULED'>
const NEXT: Record<QualifierSessionStatus, SessionTransition[]> = { SCHEDULED: ['LIVE', 'VOID'], LIVE: ['COMPLETED', 'VOID'], COMPLETED: ['VOID'], VOID: [] }
const TRANSITION_TEXT = {
  LIVE: 'qualifier.startSession',
  COMPLETED: 'qualifier.completeSession',
  VOID: 'qualifier.voidSession',
}
const transitions = computed(() => (session.value ? NEXT[session.value.status] || [] : []))
const statusBusy = ref('')

async function changeStatus(status: SessionTransition) {
  if (status === 'VOID') {
    try {
      await ElMessageBox.confirm(
        t('qualifier.voidConfirm'),
        t('qualifier.voidTitle'),
        {
          confirmButtonText: t('console.qualifiers.actionVoid'),
          cancelButtonText: t('common.cancel'),
          type: 'warning',
          confirmButtonClass: 'el-button--danger',
        },
      )
    } catch {
      return
    }
  }
  if (!allowed() || !canEdit.value || statusBusy.value) return
  statusBusy.value = status
  try {
    await qualifiersApi.updateSession(sid.value, { status })
    ElMessage.success(t('qualifier.statusUpdated', { status: qualifierSessionStatusLabel(status, t) }))
  } catch (e) {
    const err = toApiError(e)
    if (err.status === 409) ElMessage.error(t('qualifier.statusBlocked', { msg: err.message || t('errors.status.409') }))
    else ElMessage.error(describeError(err, t('console.qualifiers.statusFailed')))
  } finally {
    statusBusy.value = ''
    await load({ silent: true })
  }
}

/* ------------------------------------------------------ edit session */
const sessionDialog = reactive({ open: false, saving: false, name: '', mpLink: '', playedAt: null as string | null, errors: {} as Record<string, string> })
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
  if (!s || !canManageSession.value || sessionDialog.saving) return
  const errors: Record<string, string> = {}
  const name = sessionDialog.name.trim()
  if (!name) errors.name = t('qualifier.sessionNameRequired')
  else if (name.length > 80) errors.name = t('qualifier.sessionNameMax')
  if (sessionDialog.mpLink.length > 255) errors.mpLink = t('qualifier.mpLinkTooLong')
  sessionDialog.errors = errors
  if (Object.keys(errors).length) return
  const body: SessionUpdateInput = {}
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
    ElMessage.success(t('qualifier.sessionSaved'))
    sessionDialog.open = false
    importForm.touched = false
    await load({ silent: true })
  } catch (e) {
    const err = toApiError(e)
    sessionDialog.errors = { ...err.fieldErrors }
    if (!Object.keys(err.fieldErrors).length) ElMessage.error(describeError(err, t('qualifier.sessionSaveFailed')))
  } finally {
    sessionDialog.saving = false
  }
}

/* ------------------------------------------------------------ import */
const importForm = reactive({ mpLink: '', touched: false, loading: false, error: '', summary: null as QualifierImportSummary | null })
watch(() => importForm.mpLink, () => {
  importForm.error = ''
  importForm.summary = null
}, { flush: 'sync' })
async function runImport() {
  if (!canEdit.value || importForm.loading) return
  const link = importForm.mpLink.trim()
  importForm.error = ''
  if (!link) {
    importForm.error = t('qualifier.mpRequired')
    return
  }
  if (filledCount.value) {
    try {
      await ElMessageBox.confirm(t('audit.importOverwrite'), t('qualifier.importTitle'), { type: 'warning' })
    } catch { return }
    if (!allowed() || !canEdit.value || importForm.loading || link !== importForm.mpLink.trim()) return
  }
  importForm.loading = true
  try {
    importForm.summary = await qualifiersApi.importSession(sid.value, link)
    ElMessage.success(t('qualifier.importToast', { count: importForm.summary?.imported ?? 0 }))
  } catch (e) {
    const err = toApiError(e)
    if (err.code === 'ABORTED') return
    importForm.error =
      err.status === 400 ? err.fieldErrors.mpLink || err.message || t('qualifier.mpInvalid') : describeError(err, t('qualifier.importFailed'))
  } finally {
    importForm.loading = false
    await load({ silent: true })
  }
}

/* ---------------------------------------------------- score editor */
const editor = reactive({ open: false, entrant: null as QualifierEntrant | null, focusSlotId: null as number | null, rows: [] as ScoreFormRow[], savingAll: false })

type ScoreFormRow = ReturnType<typeof toFormRow>

function toFormRow(slot: SlotView, entrantId: number) {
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

async function openEditor(entrant: QualifierEntrant, focusSlotId: number | null = null) {
  if (!canEdit.value || editor.open || editorBusy.value || !entrants.value.some(e => e.entrantId === entrant.entrantId)) return
  editor.entrant = entrant
  editor.focusSlotId = focusSlotId
  editor.rows = slots.value.map((s) => toFormRow(s, entrant.entrantId))
  editor.open = true
  if (focusSlotId) {
    await nextTick()
    setTimeout(() => {
      if (!allowed() || !editor.open || editor.entrant?.entrantId !== entrant.entrantId) return
      const el = document.getElementById(`qs-edit-${focusSlotId}`)
      if (el) {
        el.scrollIntoView({ block: 'center', behavior: 'smooth' })
        const input = el.querySelector('input')
        if (input) input.focus()
      }
    }, 220)
  }
}

const isDirty = (r: ScoreFormRow) =>
  r.score !== r.original.score ||
  r.accuracy !== r.original.accuracy ||
  r.maxCombo !== r.original.maxCombo ||
  (r.mods || '').trim().toUpperCase() !== (r.original.mods || '').trim().toUpperCase()
const dirtyRows = computed(() => editor.rows.filter((r) => isDirty(r) && r.score !== null && r.score !== undefined))
const anyDirty = computed(() => editor.rows.some(isDirty))

function validateRow(r: ScoreFormRow) {
  if (r.score === null || r.score === undefined) return t('qualifier.scoreRequired')
  if (!Number.isInteger(r.score) || r.score < 0 || r.score > MAX_SCORE) return t('qualifier.scoreInvalid')
  if (r.accuracy != null && (r.accuracy < 0 || r.accuracy > 100)) return t('qualifier.accInvalid')
  if (r.maxCombo != null && (!Number.isInteger(r.maxCombo) || r.maxCombo < 0 || r.maxCombo > 100000)) return t('qualifier.comboInvalid')
  if ((r.mods || '').trim().length > 64) return t('qualifier.modsMax')
  return ''
}

const editorBusy = computed(() => editor.savingAll || editor.rows.some(r => r.saving || r.deleting))

function snapshot(r: ScoreFormRow) {
  const { score, accuracy, maxCombo, mods } = r
  return { r, sessionId: sid.value, entrantId: editor.entrant!.entrantId, slotId: r.slot.id,
    values: { score, accuracy, maxCombo, mods }, validation: validateRow(r) }
}

async function saveRow(r: ScoreFormRow) {
  if (!canEdit.value || editorBusy.value || !editor.entrant || !editor.rows.includes(r)) return
  await submitRow(snapshot(r), true)
}

async function submitRow(job: ReturnType<typeof snapshot>, reload = false) {
  const { r, sessionId, entrantId, slotId, values, validation } = job
  r.error = validation
  r.saved = false
  if (!allowed() || !canEdit.value || validation || values.score == null) return false
  r.saving = true
  const body = {
    score: values.score,
    accuracy: values.accuracy != null ? Math.round(values.accuracy * 10000) / 10000 : null,
    maxCombo: values.maxCombo ?? null,
    mods: values.mods.trim().toUpperCase() || null,
  }
  try {
    const saved = await qualifiersApi.upsertScore(sessionId, entrantId, slotId, body)
    if (r.mods === values.mods) r.mods = body.mods || ''
    if (r.accuracy === values.accuracy) r.accuracy = body.accuracy
    r.original = { ...body, mods: body.mods || '' }
    r.exists = true
    r.source = saved?.source || 'MANUAL'
    r.saved = !isDirty(r)
    if (reload) await load({ silent: true })
    return true
  } catch (e) {
    const err = toApiError(e)
    r.error = Object.values(err.fieldErrors || {})[0] || describeError(err, t('console.qualifiers.saveFailed'))
    return false
  } finally {
    r.saving = false
  }
}

async function saveAll() {
  if (!canEdit.value || editorBusy.value || !editor.entrant) return
  const list = dirtyRows.value.map(snapshot)
  if (!list.length) return
  editor.savingAll = true
  let ok = 0
  try {
    for (const job of list) {
      if (await submitRow(job)) ok += 1
    }
    await load({ silent: true })
  } finally {
    editor.savingAll = false
  }
  if (ok === list.length) ElMessage.success(t('qualifier.savedAll', { count: ok }))
  else ElMessage.warning(t('qualifier.savedPartial', { ok, total: list.length }))
}

function resetRow(r: ScoreFormRow) {
  if (editorBusy.value) return
  Object.assign(r, { ...r.original, error: '', saved: false })
}

async function deleteRow(r: ScoreFormRow) {
  const entrant = editor.entrant
  if (!entrant || !canEdit.value || editorBusy.value) return
  if (!r.exists) {
    resetRow(r)
    return
  }
  try {
    await ElMessageBox.confirm(
      t('qualifier.deleteScoreConfirm', {
        name: entrant.displayName,
        slot: r.slot.label,
        score: formatScore(r.original.score),
      }),
      t('qualifier.deleteScoreTitle'),
      {
        confirmButtonText: t('common.delete'),
        cancelButtonText: t('common.cancel'),
        type: 'warning',
        confirmButtonClass: 'el-button--danger',
      },
    )
  } catch {
    return
  }
  if (!allowed() || !canEdit.value || editorBusy.value || !editor.open || !editor.rows.includes(r)) return
  r.deleting = true
  r.error = ''
  try {
    await qualifiersApi.deleteScore(sid.value, entrant.entrantId, r.slot.id)
    const empty = { score: null, accuracy: null, maxCombo: null, mods: '' }
    Object.assign(r, empty, { original: { ...empty }, exists: false, source: null, saved: false })
    ElMessage.success(t('qualifier.deletedScoreToast', { slot: r.slot.label }))
    await load({ silent: true })
  } catch (e) {
    r.error = describeError(e, t('qualifier.deleteFailed'))
  } finally {
    r.deleting = false
  }
}

async function closeEditor(done?: () => void) {
  if (editorBusy.value) return
  if (anyDirty.value) {
    try {
      await ElMessageBox.confirm(t('qualifier.closeDirtyConfirm'), t('common.discardChanges'), {
        confirmButtonText: t('common.discardChanges'),
        cancelButtonText: t('common.keepEditing'),
        type: 'warning',
      })
    } catch {
      return
    }
  }
  if (typeof done === 'function') done()
  else editor.open = false
}

async function guardLeave() {
  if (editorBusy.value) return false
  if (!editor.open || !anyDirty.value) return true
  try {
    await ElMessageBox.confirm(t('qualifier.leaveDirtyConfirm'), t('common.discardChanges'), {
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

/* ------------------------------------------------------------- misc */
const expandedCards = ref(new Set<number>())
function toggleCard(id: number) {
  const next = new Set(expandedCards.value)
  if (next.has(id)) next.delete(id)
  else next.add(id)
  expandedCards.value = next
}

function accText(v: number | null | undefined) {
  return v === null || v === undefined ? '' : `${formatDecimal(v, 2)}%`
}

load()
access.run()
</script>

<template>
  <div class="qs container container--wide page-section">
    <nav class="qs__crumbs" :aria-label="t('common.breadcrumb')">
      <TmButton variant="link" size="sm" icon-left="arrowLeft" :to="backTo">{{ t('qualifier.backToQualifiers') }}</TmButton>
      <span class="tm-eyebrow">CONSOLE / QUALIFIER SESSION · #{{ sid }}</span>
    </nav>

    <ErrorState v-if="access.error.value" compact :error="access.error.value" @retry="access.run()" />

    <div v-if="loading && !detail" class="stack">
      <LoadingSkeleton variant="header" />
      <LoadingSkeleton variant="table" :count="6" />
    </div>

    <ErrorState v-else-if="error && !detail" :title="errorTitle" :error="describeError(error, t('qualifier.retryLater'))" @retry="load()">
      <TmButton size="sm" :to="backTo">{{ t('qualifier.backToQualifiers') }}</TmButton>
    </ErrorState>

    <template v-else-if="session">
      <!-- Hero -->
      <header class="qs-hero panel ticket-lg">
        <div class="qs-hero__main">
          <p class="tm-eyebrow">{{ t('qualifier.eyebrow', { stage: session.stageName || '—' }) }}</p>
          <h1 class="tm-h1 qs-hero__title break-anywhere">{{ session.name }}</h1>
          <div class="cluster qs-hero__meta">
            <StatusStamp type="session" :status="session.status" size="lg" />
            <span class="tm-sm tm-num">
              <TmIcon name="clock" :size="14" /> {{ session.playedAt ? `${formatDateTime(session.playedAt)} ${t('common.timezoneUtc8')}` : t('qualifier.timeTbd') }}
            </span>
            <a v-if="OSU_MATCH_URL(session.mpLink)" class="tm-sm qs-hero__mp" :href="OSU_MATCH_URL(session.mpLink) ?? undefined" target="_blank" rel="noopener noreferrer">
              mp #{{ session.mpMatchId || session.mpLink }} <TmIcon name="external" :size="13" />
            </a>
            <span v-if="session.createdByUsername" class="tm-xs tm-muted">{{ t('common.createdBy', { name: session.createdByUsername }) }}</span>
          </div>
        </div>
        <div class="qs-hero__actions">
          <TmButton variant="ghost" size="sm" icon-left="refresh" :loading="loading" @click="load({ silent: true }); access.run()">{{ t('common.refresh') }}</TmButton>
          <TmButton variant="secondary" size="sm" icon-left="pencil" :disabled="!canManageSession" @click="openSessionEdit">{{ t('qualifier.editSession') }}</TmButton>
          <TmButton
            v-for="tr in transitions"
            :key="tr"
            :variant="tr === 'VOID' ? 'danger' : tr === 'LIVE' ? 'signal' : 'primary'"
            size="sm"
            :icon-left="tr === 'VOID' ? 'ban' : tr === 'LIVE' ? 'broadcast' : 'check'"
            :loading="statusBusy === tr"
            :disabled="!canEdit || (!!statusBusy && statusBusy !== tr)"
            @click="changeStatus(tr)"
          >{{ t(TRANSITION_TEXT[tr]) }}</TmButton>
        </div>
      </header>

      <p v-if="locked" class="qs-note" role="note">{{ t('audit.locked') }}</p>
      <p v-else-if="!allowed() && !access.loading.value" class="qs-note" role="note">
        <TmIcon name="info" :size="16" /> {{ t('qualifier.noPermNote') }}
      </p>
      <p v-if="session.status === 'VOID'" class="qs-note" role="note">
        <TmIcon name="ban" :size="16" /> {{ t('qualifier.voidedNote') }}
      </p>

      <!-- Stats strip -->
      <dl class="qs-stats">
        <div>
          <dt>{{ t('qualifier.statEntrants') }}</dt>
          <dd class="tm-num">{{ entrants.length }}</dd>
        </div>
        <div>
          <dt>{{ t('qualifier.statSlots') }}</dt>
          <dd class="tm-num">{{ slots.length }}</dd>
        </div>
        <div>
          <dt>{{ t('qualifier.statFilled') }}</dt>
          <dd class="tm-num">{{ filledCount }}<span class="tm-muted"> / {{ expected }}</span></dd>
        </div>
        <div class="qs-stats__progress">
          <dt>{{ t('qualifier.statCompletion') }}</dt>
          <dd class="tm-num">{{ completion }}%</dd>
          <span class="qs-bar" aria-hidden="true"><span :style="{ width: `${completion}%` }" /></span>
        </div>
        <div>
          <dt>{{ t('qualifier.statSource') }}</dt>
          <dd class="tm-num qs-stats__src">{{ t('qualifier.sourceMix', { mp: sourceMix.mp, manual: sourceMix.manual }) }}</dd>
        </div>
      </dl>

      <!-- 01 Import -->
      <section class="qs-section" aria-labelledby="qs-import-h">
        <SectionHeading id="qs-import-h" index="01" eyebrow="MP IMPORT" :title="t('qualifier.importTitle')" :level="2"
          :description="t('qualifier.importDesc')" />
        <div class="panel panel--pad qs-import">
          <form class="qs-import__form" @submit.prevent="runImport">
            <label class="qs-field qs-import__input">
              <span class="qs-field__label">{{ t('qualifier.mpLabel') }}</span>
              <el-input
                v-model="importForm.mpLink"
                :placeholder="t('qualifier.mpPlaceholder')"
                clearable
                :disabled="!canEdit || importForm.loading"
                @input="importForm.touched = true"
              />
            </label>
            <TmButton type="submit" variant="primary" icon-left="refresh" :loading="importForm.loading" :disabled="!canEdit">{{ t('qualifier.importBtn') }}</TmButton>
          </form>
          <p v-if="importForm.error" class="qs-alert is-danger" role="alert">
            <TmIcon name="alert" :size="16" /> <span>{{ importForm.error }}</span>
          </p>
          <div v-if="importForm.summary" class="qs-summary" role="status">
            <p class="qs-summary__head">
              <TmIcon name="check" :size="16" /> {{ t('qualifier.importDone') }}
              <a v-if="OSU_MATCH_URL(importForm.summary.mpLink)" :href="OSU_MATCH_URL(importForm.summary.mpLink) ?? undefined" target="_blank" rel="noopener noreferrer" class="tm-num">
                mp #{{ importForm.summary.matchId }}
              </a>
            </p>
            <dl class="qs-summary__grid">
              <div v-if="importForm.summary.gamesFetched != null"><dt>{{ t('qualifier.sumFetched') }}</dt><dd class="tm-num">{{ importForm.summary.gamesFetched }}</dd></div>
              <div class="is-good"><dt>{{ t('qualifier.sumImported') }}</dt><dd class="tm-num">{{ importForm.summary.imported ?? 0 }}</dd></div>
              <div><dt>{{ t('qualifier.sumOverwritten') }}</dt><dd class="tm-num">{{ importForm.summary.overwritten ?? 0 }}</dd></div>
              <div><dt>{{ t('qualifier.sumWarmup') }}</dt><dd class="tm-num">{{ importForm.summary.ignoredWarmup ?? 0 }}</dd></div>
              <div :class="{ 'is-warn': importForm.summary.ignoredUnmatched }"><dt>{{ t('qualifier.sumUnmatched') }}</dt><dd class="tm-num">{{ importForm.summary.ignoredUnmatched ?? 0 }}</dd></div>
            </dl>
            <p v-if="importForm.summary.unmatchedOsuUserIds?.length" class="qs-alert is-warning">
              <TmIcon name="alert" :size="16" />
              <i18n-t keypath="qualifier.unmatchedUsers" tag="span">
                <template #ids>
                  <span class="tm-num">{{ importForm.summary.unmatchedOsuUserIds.join(locale === 'en' ? ', ' : '、') }}</span>
                </template>
              </i18n-t>
            </p>
          </div>
        </div>
      </section>

      <!-- 02 Score grid -->
      <section class="qs-section" aria-labelledby="qs-grid-h">
        <SectionHeading id="qs-grid-h" index="02" eyebrow="SCORE ENTRY" :title="t('qualifier.gridTitle')" :level="2"
          :description="t('qualifier.gridDesc')" />

        <EmptyState v-if="!slots.length" icon="music" :title="t('qualifier.emptySlotsTitle')" :description="t('qualifier.emptySlotsDesc')">
          <TmButton size="sm" :to="{ name: 'console-stages', params: { id: tid } }">{{ t('console.qualifiers.goToStages') }}</TmButton>
        </EmptyState>
        <EmptyState v-else-if="!rows.length" icon="users" :title="t('qualifier.emptyEntrantsTitle')" :description="t('qualifier.emptyEntrantsDesc')" />

        <template v-else>
          <div class="qs-toolbar">
            <el-input v-model="search" class="qs-toolbar__search" :placeholder="t('qualifier.searchPlaceholder')" clearable>
              <template #prefix><TmIcon name="search" :size="15" /></template>
            </el-input>
            <el-select v-model="sortBy" class="qs-toolbar__sort" :aria-label="t('common.sort')">
              <el-option :label="t('qualifier.sortTotal')" value="total" />
              <el-option :label="t('qualifier.sortMissing')" value="missing" />
              <el-option :label="t('qualifier.sortName')" value="name" />
            </el-select>
            <span v-if="lastUpdated" class="tm-xs tm-muted tm-num">{{ t('common.updatedAt', { time: lastUpdated.toLocaleTimeString(locale, { hour12: false }) }) }}</span>
          </div>

          <EmptyState v-if="!visibleRows.length" compact icon="search" :title="t('qualifier.noMatchTitle')" :description="t('qualifier.noMatchDesc')">
            <TmButton size="sm" @click="search = ''">{{ t('qualifier.clearSearch') }}</TmButton>
          </EmptyState>

          <!-- Desktop matrix -->
          <div v-else-if="wide" class="qs-grid-wrap panel">
            <table class="qs-grid">
              <thead>
                <tr>
                  <th scope="col" class="qs-grid__name">{{ t('common.entrant') }}</th>
                  <th v-for="s in slots" :key="s.id" scope="col" class="qs-grid__slot" :title="`${s.artist || ''} — ${s.title || ''} [${s.version || ''}]`">
                    <SlotTicket :category="s.category" :label="s.label" size="sm" />
                  </th>
                  <th scope="col" class="qs-grid__total">{{ t('common.totalScore') }}</th>
                  <th scope="col" class="qs-grid__act"><span class="sr-only">{{ t('common.actions') }}</span></th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="r in visibleRows" :key="r.entrantId">
                  <th scope="row" class="qs-grid__name">
                    <span class="qs-grid__entrant break-anywhere">{{ r.displayName }}{{ r.historical ? ' · ' + t('common.readonly') : '' }}</span>
                    <span class="tm-xs tm-muted tm-num">{{ r.kind === 'TEAM' ? t('common.team') : r.osuUserId ? `#${r.osuUserId}` : '' }}</span>
                  </th>
                  <td v-for="s in slots" :key="s.id" class="qs-grid__cell">
                    <button
                      type="button"
                      class="qs-cell"
                      :class="{ 'is-empty': !cell(r.entrantId, s.id), 'is-mp': cell(r.entrantId, s.id)?.source === 'MP_IMPORT' }"
                      :disabled="!canEdit || r.historical"
                      :aria-label="t('qualifier.cellAria', { name: r.displayName, slot: s.label, score: cell(r.entrantId, s.id) ? formatScore(cell(r.entrantId, s.id)?.score) : t('qualifier.notEntered') })"
                      @click="openEditor(r, s.id)"
                    >
                      <template v-if="cell(r.entrantId, s.id)">
                        <span class="qs-cell__score tm-num">{{ formatScore(cell(r.entrantId, s.id)?.score) }}</span>
                        <span class="qs-cell__sub tm-num">
                          {{ accText(cell(r.entrantId, s.id)?.accuracy) }}
                          <span class="qs-src">{{ cell(r.entrantId, s.id)?.source === 'MP_IMPORT' ? 'MP' : t('qualifier.sourceManual') }}</span>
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
                    <TmButton variant="ghost" size="sm" icon-left="pencil" :disabled="!canEdit || r.historical" :aria-label="t('qualifier.editRowAria', { name: r.displayName })" @click="openEditor(r)">{{ t('qualifier.editRow') }}</TmButton>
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
                  <strong class="break-anywhere">{{ r.displayName }}{{ r.historical ? ' · ' + t('common.readonly') : '' }}</strong>
                  <span class="tm-xs tm-muted tm-num" :class="{ 'qs-missing': r.filled < slots.length }">{{ t('qualifier.filledRatio', { filled: r.filled, total: slots.length }) }}</span>
                </span>
                <span class="tm-num qs-total">{{ formatScore(r.total) }}</span>
                <TmIcon name="chevronDown" :size="18" class="qs-card__chev" :class="{ 'is-open': expandedCards.has(r.entrantId) }" />
              </button>
              <div v-if="expandedCards.has(r.entrantId)" class="qs-card__body">
                <ul class="qs-card__slots">
                  <li v-for="s in slots" :key="s.id">
                    <SlotTicket :category="s.category" :label="s.label" size="sm" />
                    <span class="tm-num qs-card__score" :class="{ 'tm-muted': !cell(r.entrantId, s.id) }">
                      {{ cell(r.entrantId, s.id) ? formatScore(cell(r.entrantId, s.id)?.score) : t('qualifier.notEntered') }}
                    </span>
                    <span class="tm-xs tm-muted tm-num">
                      {{ cell(r.entrantId, s.id) ? accText(cell(r.entrantId, s.id)?.accuracy) : '' }}
                      <span v-if="cell(r.entrantId, s.id)" class="qs-src">{{ cell(r.entrantId, s.id)?.source === 'MP_IMPORT' ? 'MP' : t('qualifier.sourceManual') }}</span>
                    </span>
                  </li>
                </ul>
                <TmButton variant="primary" size="sm" block icon-left="pencil" :disabled="!canEdit || r.historical" @click="openEditor(r)">{{ t('qualifier.editScoresBtn') }}</TmButton>
              </div>
            </li>
          </ul>
        </template>
      </section>

      <p class="qs-foot tm-xs tm-muted">
        {{ t('qualifier.footPrefix') }}
        <RouterLink :to="standingsTo">{{ t('qualifier.footLink') }}</RouterLink>
        {{ t('qualifier.footSuffix') }}
      </p>
    </template>

    <!-- Entrant score editor -->
    <el-dialog
      v-model="editor.open"
      class="tm-dialog"
      :title="editor.entrant ? t('qualifier.editorTitle', { name: editor.entrant.displayName }) : t('qualifier.editorTitleDefault')"
      width="760px"
      :before-close="closeEditor"
      :close-on-click-modal="false"
      append-to-body
    >
      <p class="tm-xs tm-muted qs-ed__hint">{{ t('qualifier.editorHint') }}</p>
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
            <span v-if="r.exists" class="qs-src">{{ r.source === 'MP_IMPORT' ? `MP${r.gameIndex != null ? ` #${r.gameIndex}` : ''}` : t('qualifier.sourceManual') }}</span>
          </div>
          <div class="qs-ed__fields">
            <label class="qs-field">
              <span class="qs-field__label">{{ t('common.score') }}</span>
              <el-input-number v-model="r.score" :min="0" :max="MAX_SCORE" :step="1" :precision="0" :controls="false" placeholder="1000000" />
            </label>
            <label class="qs-field">
              <span class="qs-field__label">{{ t('qualifier.accuracy') }}</span>
              <el-input-number v-model="r.accuracy" :min="0" :max="100" :step="0.01" :precision="2" :controls="false" placeholder="98.50" />
            </label>
            <label class="qs-field">
              <span class="qs-field__label">{{ t('qualifier.maxCombo') }}</span>
              <el-input-number v-model="r.maxCombo" :min="0" :max="100000" :step="1" :precision="0" :controls="false" placeholder="—" />
            </label>
            <label class="qs-field">
              <span class="qs-field__label">Mods</span>
              <el-input v-model="r.mods" maxlength="64" placeholder="NM" />
            </label>
          </div>
          <div class="qs-ed__actions">
            <span v-if="r.error" class="qs-ed__err" role="alert">{{ r.error }}</span>
            <span v-else-if="r.saved && !isDirty(r)" class="qs-ed__ok"><TmIcon name="check" :size="14" /> {{ t('common.saved') }}</span>
            <span v-else-if="isDirty(r)" class="qs-ed__dirty">{{ t('qualifier.unsaved') }}</span>
            <TmButton v-if="isDirty(r) && r.exists" variant="ghost" size="sm" :disabled="editorBusy" @click="resetRow(r)">{{ t('common.reset') }}</TmButton>
            <TmButton
              v-if="r.exists"
              variant="danger"
              size="sm"
              icon-left="close"
              :loading="r.deleting"
              :aria-label="t('qualifier.deleteScoreAria', { slot: r.slot.label })"
              :disabled="!canEdit || editorBusy" @click="deleteRow(r)"
            >{{ t('common.delete') }}</TmButton>
            <TmButton variant="secondary" size="sm" :loading="r.saving" :disabled="!canEdit || !isDirty(r) || editorBusy" @click="saveRow(r)">{{ t('common.save') }}</TmButton>
          </div>
        </li>
      </ul>
      <template #footer>
        <div class="dialog-foot">
          <span class="tm-xs tm-muted">{{ dirtyRows.length ? t('qualifier.pendingSave', { count: dirtyRows.length }) : t('qualifier.noUnsaved') }}</span>
          <TmButton variant="ghost" :disabled="editorBusy" @click="closeEditor()">{{ t('common.close') }}</TmButton>
          <TmButton variant="primary" :loading="editor.savingAll" :disabled="!canEdit || editorBusy || !dirtyRows.length" @click="saveAll">{{ t('qualifier.saveAll') }}</TmButton>
        </div>
      </template>
    </el-dialog>

    <!-- Session edit -->
    <el-dialog v-model="sessionDialog.open" class="tm-dialog" :title="t('qualifier.editSession')" width="520px" append-to-body>
      <form class="stack" @submit.prevent="saveSession">
        <label class="qs-field">
          <span class="qs-field__label">{{ t('qualifier.sessionName') }}</span>
          <el-input v-model="sessionDialog.name" maxlength="80" show-word-limit />
          <span v-if="sessionDialog.errors.name" class="qs-field__err">{{ sessionDialog.errors.name }}</span>
        </label>
        <label class="qs-field">
          <span class="qs-field__label">{{ t('qualifier.mpLinkOptional') }}</span>
          <el-input v-model="sessionDialog.mpLink" placeholder="https://osu.ppy.sh/community/matches/12345" clearable />
          <span v-if="sessionDialog.errors.mpLink" class="qs-field__err">{{ sessionDialog.errors.mpLink }}</span>
        </label>
        <label class="qs-field">
          <span class="qs-field__label">{{ t('qualifier.playedAt') }}</span>
          <el-date-picker
            v-model="sessionDialog.playedAt"
            type="datetime"
            value-format="YYYY-MM-DDTHH:mm:ss"
            format="YYYY-MM-DD HH:mm"
            :placeholder="t('common.pickTime')"
            :clearable="false"
          />
          <span v-if="sessionDialog.errors.playedAt" class="qs-field__err">{{ sessionDialog.errors.playedAt }}</span>
        </label>
      </form>
      <template #footer>
        <div class="dialog-foot">
          <TmButton variant="ghost" @click="sessionDialog.open = false">{{ t('common.cancel') }}</TmButton>
          <TmButton variant="primary" :loading="sessionDialog.saving" @click="saveSession">{{ t('common.save') }}</TmButton>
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
  font-size: 0.75rem;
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
  font-size: 0.75rem;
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
  font-size: 0.75rem;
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
