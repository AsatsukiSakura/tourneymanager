<script setup lang="ts">
import type { QualifierSession, QualifierSessionStatus, SeedingMethod, SeedingRow } from '@/api/types'
import type { SessionUpdateInput } from '@/api/inputs'
import type { ApiId } from '@/api'
import type { Query } from '@/api/client'
import { computed, reactive, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { ElMessage } from 'element-plus'
import { qualifiers as qualifiersApi, seeding as seedingApi, stages as stagesApi } from '@/api'
import { errorMessage, toApiError } from '@/api/client'
import { useAsync } from '@/composables/useAsync'
import { useIsMobile } from '@/composables/useMediaQuery'
import { confirmAction, SESSION_EDGES, toastError, useConsole } from '@/components/console/consoleContext'
import { formatDateTime, formatDecimal, formatScore, formatSeed, formatSigned } from '@/utils/format'
import {
  OSU_MATCH_URL,
  SEEDING_METHODS,
  qualifierSessionStatusLabel,
  seedingMethodLabel,
  tournamentStatusLabel,
} from '@/utils/labels'
import SectionHeading from '@/components/SectionHeading.vue'
import StatusStamp from '@/components/StatusStamp.vue'
import TmButton from '@/components/TmButton.vue'
import TmIcon from '@/components/TmIcon.vue'
import EmptyState from '@/components/EmptyState.vue'
import ErrorState from '@/components/ErrorState.vue'
import LoadingSkeleton from '@/components/LoadingSkeleton.vue'
import SeedingExplainer from '@/components/SeedingExplainer.vue'
import SlotTicket from '@/components/SlotTicket.vue'
import ConsoleNotice from '@/components/console/ConsoleNotice.vue'

const { t: tr } = useI18n()
const c = useConsole()
const isMobile = useIsMobile()
const t = computed(() => c.tournament.value)
const tid = computed(() => c.id.value)
const locked = computed(() => t.value?.draftFinalized && t.value.draftTiming === 'AFTER_QUALIFIERS')
const canQualifier = computed(() => c.can('qualifier') && !c.isArchived.value && !locked.value)
const canCreateStage = computed(() => c.can('mappool') && !c.isArchived.value)

/* ---------------------------------------------------------------- stages */
const stagesReq = useAsync((id: ApiId, signal: AbortSignal) => stagesApi.list(id, { signal }))
const qualifierStages = computed(() => (Array.isArray(stagesReq.data.value) ? stagesReq.data.value.filter((s) => s.type === 'QUALIFIERS') : []))
const qStage = computed(() => qualifierStages.value[0] || null)

/* -------------------------------------------------------------- sessions */
const sessionsReq = useAsync((id: ApiId, signal: AbortSignal) => qualifiersApi.listSessions(id, { signal }))
const sessions = computed(() => {
  const list = Array.isArray(sessionsReq.data.value) ? [...sessionsReq.data.value] : []
  return list.sort((a, b) => String(a.playedAt || a.createdAt || '').localeCompare(String(b.playedAt || b.createdAt || '')) || a.id - b.id)
})

/* --------------------------------------------------------------- seeding */
const method = ref<SeedingMethod | ''>('')
const seedingReq = useAsync((id: ApiId, params: Query, signal: AbortSignal) => seedingApi.standings(id, params, { signal }))
const seedingData = computed(() => seedingReq.data.value)
const standings = computed(() => (Array.isArray(seedingData.value?.standings) ? seedingData.value.standings : []))
const seedSlots = computed(() => (Array.isArray(seedingData.value?.slots) ? seedingData.value.slots : []))

watch(
  () => t.value?.seedingMethod,
  (m) => {
    if (!method.value && m) method.value = m
  },
  { immediate: true },
)

function loadSeeding() {
  if (!tid.value || !qStage.value) return
  seedingReq.run(tid.value, { stageId: qStage.value.id, method: method.value || undefined })
}

async function loadAll() {
  if (!tid.value) return
  sessionsReq.run(tid.value)
  await stagesReq.run(tid.value)
  loadSeeding()
}

watch(tid, loadAll, { immediate: true })
watch(method, (m, prev) => {
  if (prev !== undefined && prev !== '' && m !== prev) loadSeeding()
})

/* --------------------------------------------------------- stage create */
const creatingStage = ref(false)
async function createQualifierStage() {
  creatingStage.value = true
  try {
    await stagesApi.create(tid.value, { name: 'Qualifiers', type: 'QUALIFIERS', sortOrder: 0 })
    ElMessage.success(tr('console.qualifiers.stageCreatedToast'))
  } catch (error) {
    toastError(error, tr('console.qualifiers.stageCreateFailed'))
  } finally {
    creatingStage.value = false
    loadAll()
  }
}

/* -------------------------------------------------------- session dialog */
const dlg = reactive({ open: false, mode: 'create', session: null as QualifierSession | null, saving: false, error: '', fieldErrors: {} as Record<string, string> })
const form = reactive({ stageId: null as number | null, name: '', mpLink: '', playedAt: null as string | null })

function openCreate() {
  Object.assign(form, {
    stageId: qStage.value?.id ?? null,
    name: `Lobby ${String(sessions.value.length + 1).padStart(2, '0')}`,
    mpLink: '',
    playedAt: null,
  })
  Object.assign(dlg, { open: true, mode: 'create', session: null, error: '', fieldErrors: {} as Record<string, string> })
}

function openEdit(s: QualifierSession) {
  Object.assign(form, { stageId: s.stageId, name: s.name || '', mpLink: s.mpLink || '', playedAt: s.playedAt || null })
  Object.assign(dlg, { open: true, mode: 'edit', session: s, error: '', fieldErrors: {} as Record<string, string> })
}

function normalizeDateTime(v: string | null) {
  if (!v) return null
  const s = String(v)
  return /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}$/.test(s) ? `${s}:00` : s
}

async function saveSession() {
  dlg.error = ''
  dlg.fieldErrors = {}
  const name = form.name.trim()
  if (!name) {
    dlg.fieldErrors = { name: tr('console.qualifiers.sessionNameRequired') }
    return
  }
  if (dlg.mode === 'create' && !form.stageId) {
    dlg.fieldErrors = { stageId: tr('console.qualifiers.stageRequired') }
    return
  }
  const mpLink = form.mpLink.trim()
  if (mpLink && !/^\d+$/.test(mpLink) && !/^https?:\/\//i.test(mpLink)) {
    dlg.fieldErrors = { mpLink: tr('console.qualifiers.mpLinkInvalid') }
    return
  }
  dlg.saving = true
  try {
    if (dlg.mode === 'create' && form.stageId) {
      await qualifiersApi.createSession(tid.value, {
        stageId: form.stageId,
        name,
        mpLink: mpLink || null,
        playedAt: normalizeDateTime(form.playedAt),
      })
      ElMessage.success(tr('console.qualifiers.createdToast'))
    } else if (dlg.session) {
      const body: SessionUpdateInput = { name }
      if (mpLink) body.mpLink = mpLink
      if (form.playedAt) body.playedAt = normalizeDateTime(form.playedAt)
      await qualifiersApi.updateSession(dlg.session.id, body)
      ElMessage.success(tr('console.qualifiers.updatedToast'))
    }
    dlg.open = false
    sessionsReq.run(tid.value)
  } catch (error) {
    const err = toApiError(error)
    dlg.fieldErrors = err.fieldErrors || {}
    dlg.error = errorMessage(err, tr('console.qualifiers.saveFailed'))
  } finally {
    dlg.saving = false
  }
}

/* ------------------------------------------------------ status changes */
const STATUS_ACTIONS = computed(() => ({
  LIVE: { label: tr('console.qualifiers.actionStart'), icon: 'broadcast', variant: 'secondary' },
  COMPLETED: { label: tr('console.qualifiers.actionComplete'), icon: 'check', variant: 'primary' },
  VOID: { label: tr('console.qualifiers.actionVoid'), icon: 'ban', variant: 'ghost' },
}))
const busy = ref('')

function sessionActions(s: QualifierSession) {
  return (SESSION_EDGES[s.status] || []).map((st) => ({ status: st, ...STATUS_ACTIONS.value[st] }))
}

async function setStatus(s: QualifierSession, status: QualifierSessionStatus) {
  if (status === 'VOID') {
    const ok = await confirmAction(tr('console.qualifiers.voidConfirm', { name: s.name }), tr('console.qualifiers.voidTitle'), {
      confirmText: tr('console.qualifiers.voidOk'),
    })
    if (!ok) return
  }
  busy.value = `${s.id}-${status}`
  try {
    await qualifiersApi.updateSession(s.id, { status })
    ElMessage.success(tr('console.qualifiers.statusToast', { name: s.name, status: qualifierSessionStatusLabel(status, tr) }))
  } catch (error) {
    toastError(error, tr('console.qualifiers.statusFailed'))
  } finally {
    busy.value = ''
    sessionsReq.run(tid.value)
    if (status === 'VOID' || status === 'COMPLETED') {
      loadSeeding()
      c.reload()
    }
  }
}

/* -------------------------------------------------------------- generate */
const generating = ref(false)
const canGenerate = computed(() => canQualifier.value && t.value?.status === 'QUALIFIERS' && !!qStage.value)
const generateReason = computed(() => {
  if (locked.value) return tr('audit.locked')
  if (!c.can('qualifier')) return tr('console.qualifiers.needRole')
  if (c.isArchived.value) return tr('console.qualifiers.archived')
  if (t.value?.status !== 'QUALIFIERS') return tr('console.qualifiers.onlyQualifiersPhase', { status: tournamentStatusLabel(t.value?.status, tr) })
  if (!standings.value.length) return tr('console.qualifiers.emptyStandingsWarn')
  return ''
})

async function generate() {
  const n = standings.value.length
  const ok = await confirmAction(
    tr('console.qualifiers.generateConfirm', { method: seedingMethodLabel(method.value, tr), count: n || 'N' }),
    tr('console.qualifiers.generate'),
    { confirmText: tr('console.qualifiers.generate'), type: 'warning' },
  )
  if (!ok || !canGenerate.value || generating.value) return
  generating.value = true
  try {
    const res = await seedingApi.generate(tid.value, { stageId: qStage.value?.id ?? null, method: method.value || null })
    if (res && Array.isArray(res.standings)) seedingReq.commit(res)
    if (res?.generated) ElMessage.success(tr('console.qualifiers.generatedOk'))
    else ElMessage.warning(tr('errors.codes.SEEDING_EMPTY'))
    c.reload()
  } catch (error) {
    toastError(error, tr('console.qualifiers.generateFailed'))
  } finally {
    generating.value = false
  }
}

function metric(row: SeedingRow) {
  const m = seedingData.value?.method || method.value
  if (m === 'Z_SCORE') return formatSigned(row.averageZ, 3)
  if (m === 'AVG_RANK') return formatDecimal(row.averageRank, 2)
  return formatScore(row.totalScore)
}
const metricLabel = computed(() => {
  const m = seedingData.value?.method || method.value
  return m === 'Z_SCORE'
    ? tr('tournament.standings.metricAvgZ')
    : m === 'AVG_RANK'
      ? tr('tournament.standings.metricAvgRank')
      : tr('tournament.standings.metricTotal')
})
const showTotal = computed(() => (seedingData.value?.method || method.value) !== 'TOTAL_SCORE')

function refresh() {
  loadAll()
}
</script>

<template>
  <div class="qv">
    <SectionHeading :index="c.sectionIndex('console-qualifiers', '05')" :eyebrow="tr('console.qualifiers.eyebrow')" :title="tr('console.qualifiers.title')" :description="tr('console.qualifiers.desc')">
      <template #actions>
        <TmButton size="sm" icon-left="refresh" :loading="sessionsReq.loading.value || stagesReq.loading.value" @click="refresh">{{ tr('common.refresh') }}</TmButton>
        <TmButton v-if="canQualifier && qStage" size="sm" variant="primary" icon-left="plus" @click="openCreate">{{ tr('console.qualifiers.newSession') }}</TmButton>
      </template>
    </SectionHeading>

    <ConsoleNotice v-if="!c.can('qualifier')" tone="lock" :title="tr('common.readonlyMode')">{{ tr('console.qualifiers.readonlyDesc') }}</ConsoleNotice>

    <LoadingSkeleton v-if="stagesReq.loading.value && !stagesReq.loaded.value" variant="block" :height="120" />
    <ErrorState v-else-if="stagesReq.error.value && !stagesReq.loaded.value" :title="tr('console.qualifiers.loadStagesError')" :error="stagesReq.error.value" @retry="loadAll" />

    <EmptyState
      v-else-if="stagesReq.loaded.value && !qStage"
      icon="target"
      :title="tr('console.qualifiers.noStageTitle')"
      :description="tr('console.qualifiers.noStageDesc')"
    >
      <TmButton v-if="canCreateStage" variant="primary" icon-left="plus" :loading="creatingStage" @click="createQualifierStage">{{ tr('console.qualifiers.createStageBtn') }}</TmButton>
      <TmButton variant="secondary" :to="{ name: 'console-stages', params: { id: tid } }" icon-right="arrowRight">{{ tr('console.qualifiers.goToStages') }}</TmButton>
    </EmptyState>

    <template v-else-if="qStage">
      <!-- Sessions -->
      <section class="qv__section">
        <div class="qv__subhead">
          <p class="tm-eyebrow"><span class="qv__idx">A</span> / {{ tr('console.qualifiers.sessionsEyebrow') }}</p>
          <span class="tm-xs tm-muted">
            {{ tr('console.qualifiers.stageInfo', {
              stage: qStage.name,
              slots: qStage.mappool
                ? tr('console.qualifiers.slotsStatus', {
                    count: qStage.mappool.slotCount ?? 0,
                    state: qStage.mappool.published ? tr('console.qualifiers.statePublished') : tr('console.qualifiers.stateDraft'),
                  })
                : '—',
            }) }}
          </span>
        </div>

        <ConsoleNotice v-if="qStage.mappool && !(qStage.mappool.slotCount > 0)" tone="warn" :title="tr('console.qualifiers.emptyPoolTitle')">
          {{ tr('console.qualifiers.emptyPoolDesc') }}
          <template #actions>
            <TmButton
              v-if="c.can('mappool')"
              size="sm"
              :to="{ name: 'console-mappool-editor', params: { id: tid, mappoolId: String(qStage.mappool.id) } }"
              icon-right="arrowRight"
            >
              {{ tr('console.stages.editPool') }}
            </TmButton>
          </template>
        </ConsoleNotice>

        <LoadingSkeleton v-if="sessionsReq.loading.value && !sessionsReq.loaded.value" variant="table" :count="3" />
        <ErrorState v-else-if="sessionsReq.error.value" :title="tr('console.qualifiers.loadSessionsError')" :error="sessionsReq.error.value" @retry="sessionsReq.run(tid)" />
        <EmptyState v-else-if="!sessions.length" icon="calendar" :title="tr('console.qualifiers.emptySessionsTitle')" :description="tr('console.qualifiers.emptySessionsDesc')" compact>
          <TmButton v-if="canQualifier" variant="primary" size="sm" icon-left="plus" @click="openCreate">{{ tr('console.qualifiers.newSession') }}</TmButton>
        </EmptyState>

        <ul v-else class="qv__sessions">
          <li v-for="s in sessions" :key="s.id" class="qv__session panel" :class="`is-${(s.status || '').toLowerCase()}`">
            <div class="qv__s-main">
              <div class="qv__s-title">
                <RouterLink :to="{ name: 'console-qualifier-session', params: { id: tid, sessionId: String(s.id) } }" class="qv__s-name break-anywhere">
                  {{ s.name }}
                </RouterLink>
                <StatusStamp type="session" :status="s.status" size="sm" />
              </div>
              <div class="qv__s-meta">
                <span><TmIcon name="clock" :size="13" /> <span class="tm-num">{{ s.playedAt ? formatDateTime(s.playedAt) + ' UTC+8' : tr('common.countdownUndefined') }}</span></span>
                <span><TmIcon name="list" :size="13" /> {{ tr('console.qualifiers.scoresCount', { count: s.scoreCount ?? 0 }) }}</span>
                <a v-if="OSU_MATCH_URL(s.mpLink)" :href="OSU_MATCH_URL(s.mpLink) ?? undefined" target="_blank" rel="noopener noreferrer">
                  <TmIcon name="external" :size="13" /> mp <span class="tm-num">{{ s.mpMatchId || '' }}</span>
                </a>
                <span v-if="s.createdByUsername" class="tm-muted">{{ tr('common.createdBy', { name: s.createdByUsername }) }}</span>
              </div>
            </div>
            <div class="qv__s-actions">
              <TmButton size="sm" variant="secondary" icon-left="pencil" :to="{ name: 'console-qualifier-session', params: { id: tid, sessionId: String(s.id) } }">
                {{ canQualifier && s.status !== 'VOID' ? tr('console.qualifiers.enterScores') : tr('console.qualifiers.viewScores') }}
              </TmButton>
              <template v-if="c.can('qualifier') && !c.isArchived.value">
                <TmButton
                  v-for="a in locked ? [] : sessionActions(s)"
                  :key="a.status"
                  size="sm"
                  :variant="a.variant"
                  :icon-left="a.icon"
                  :loading="busy === `${s.id}-${a.status}`"
                  :disabled="!!busy"
                  @click="setStatus(s, a.status)"
                >
                  {{ a.label }}
                </TmButton>
                <TmButton v-if="s.status !== 'VOID'" size="sm" variant="ghost" :aria-label="tr('console.qualifiers.editSession')" icon-left="menu" @click="openEdit(s)" />
              </template>
            </div>
          </li>
        </ul>
      </section>

      <!-- Seeding -->
      <section class="qv__section">
        <div class="qv__subhead">
          <p class="tm-eyebrow"><span class="qv__idx">B</span> / {{ tr('console.qualifiers.seedingEyebrow') }}</p>
          <div class="qv__seed-controls">
            <el-select v-model="method" size="default" style="width: 180px" :aria-label="tr('console.qualifiers.methodAria')" :teleported="true">
              <el-option v-for="m in SEEDING_METHODS" :key="m" :value="m" :label="seedingMethodLabel(m, tr)" />
            </el-select>
            <TmButton size="sm" icon-left="refresh" :loading="seedingReq.loading.value" @click="loadSeeding">{{ tr('console.qualifiers.preview') }}</TmButton>
            <el-tooltip :disabled="!generateReason" :content="generateReason" placement="top">
              <span>
                <TmButton variant="signal" size="sm" icon-left="star" :loading="generating" :disabled="!canGenerate" @click="generate">{{ tr('console.qualifiers.generate') }}</TmButton>
              </span>
            </el-tooltip>
          </div>
        </div>

        <div class="qv__seed-grid">
          <div class="qv__seed-table">
            <p v-if="method && t && method !== t.seedingMethod" class="tm-xs qv__method-note">
              {{ tr('console.qualifiers.diffMethodNote', { configured: seedingMethodLabel(t.seedingMethod, tr) }) }}
            </p>
            <LoadingSkeleton v-if="seedingReq.loading.value && !seedingReq.loaded.value" variant="table" :count="5" />
            <ErrorState v-else-if="seedingReq.error.value" :title="tr('tournament.standings.loadError')" :error="seedingReq.error.value" @retry="loadSeeding" />
            <EmptyState
              v-else-if="!standings.length"
              icon="star"
              :title="tr('console.qualifiers.noScoresTitle')"
              :description="tr('console.qualifiers.noScoresDesc')"
              compact
            />
            <div v-else class="panel data-table-wrap" :class="{ 'is-busy': seedingReq.loading.value }">
              <table class="tm-table qv__standings">
                <thead>
                  <tr>
                    <th class="align-right">#</th>
                    <th>{{ tr('common.entrant') }}</th>
                    <th class="align-right">{{ metricLabel }}</th>
                    <th v-if="showTotal && !isMobile" class="align-right">{{ tr('common.totalScore') }}</th>
                    <th class="align-right">{{ tr('tournament.standings.colMaps') }}</th>
                    <template v-if="!isMobile">
                      <th v-for="sl in seedSlots" :key="sl.id" class="align-right">
                        <SlotTicket :category="sl.category" :label="sl.label" size="sm" />
                      </th>
                    </template>
                  </tr>
                </thead>
                <tbody>
                  <tr v-for="(row, i) in standings" :key="row.entrantId" :class="{ 'is-highlighted': i === 0 }">
                    <td class="align-right tm-num qv__seed">{{ formatSeed(row.seed ?? i + 1) }}</td>
                    <td class="qv__ename break-anywhere">{{ row.displayName }}</td>
                    <td class="align-right tm-num"><strong>{{ metric(row) }}</strong></td>
                    <td v-if="showTotal && !isMobile" class="align-right tm-num">{{ formatScore(row.totalScore) }}</td>
                    <td class="align-right tm-num">{{ row.mapsPlayed ?? 0 }}/{{ seedSlots.length }}</td>
                    <template v-if="!isMobile">
                      <td v-for="sl in seedSlots" :key="sl.id" class="align-right tm-num tm-xs">
                        {{ row.scores && row.scores[sl.id] != null ? formatScore(row.scores[sl.id]) : '—' }}
                      </td>
                    </template>
                  </tr>
                </tbody>
              </table>
            </div>
            <p v-if="seedingData?.stale" role="alert">{{ tr('console.qualifiers.staleNote') }}</p>
            <p v-if="seedingData && seedingData.generated" class="tm-xs tm-muted">{{ tr('console.qualifiers.generatedNote') }}</p>
          </div>
          <aside class="qv__explain panel panel--pad">
            <SeedingExplainer :method="method || t?.seedingMethod || 'Z_SCORE'" />
          </aside>
        </div>
      </section>
    </template>

    <el-dialog v-model="dlg.open" :title="dlg.mode === 'create' ? tr('console.qualifiers.newSessionTitle') : tr('console.qualifiers.editSession')" :width="isMobile ? '94%' : '500px'" append-to-body>
      <el-form label-position="top" @submit.prevent="saveSession">
        <el-form-item v-if="dlg.mode === 'create'" :label="tr('console.qualifiers.stageLabel')" required :error="dlg.fieldErrors.stageId">
          <el-select v-model="form.stageId" style="width: 100%" :teleported="true">
            <el-option v-for="s in qualifierStages" :key="s.id" :value="s.id" :label="s.name" />
          </el-select>
        </el-form-item>
        <el-form-item :label="tr('console.qualifiers.sessionName')" required :error="dlg.fieldErrors.name">
          <el-input v-model="form.name" maxlength="80" show-word-limit :placeholder="tr('console.qualifiers.sessionNamePlaceholder')" />
        </el-form-item>
        <el-form-item :label="tr('console.qualifiers.mpLinkOptional')" :error="dlg.fieldErrors.mpLink">
          <el-input v-model="form.mpLink" maxlength="255" placeholder="https://osu.ppy.sh/community/matches/12345 / 12345" />
        </el-form-item>
        <el-form-item :label="tr('console.qualifiers.playedAtLabel')" :error="dlg.fieldErrors.playedAt">
          <el-date-picker
            v-model="form.playedAt"
            type="datetime"
            value-format="YYYY-MM-DDTHH:mm:ss"
            format="YYYY-MM-DD HH:mm"
            :placeholder="tr('common.pickTime')"
            style="width: 100%"
            :teleported="true"
          />
        </el-form-item>
        <p v-if="dlg.mode === 'edit'" class="tm-xs tm-muted">{{ tr('console.qualifiers.editKeepHint') }}</p>
        <el-alert v-if="dlg.error" type="error" :title="dlg.error" :closable="false" show-icon />
      </el-form>
      <template #footer>
        <div class="qv__footer">
          <TmButton variant="ghost" @click="dlg.open = false">{{ tr('common.cancel') }}</TmButton>
          <TmButton variant="primary" :loading="dlg.saving" @click="saveSession">{{ dlg.mode === 'create' ? tr('console.qualifiers.createBtn') : tr('common.save') }}</TmButton>
        </div>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.qv {
  display: flex;
  flex-direction: column;
  gap: 20px;
}

.qv__section {
  display: flex;
  flex-direction: column;
  gap: 12px;
  min-width: 0;
}

.qv__subhead {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 10px 16px;
  padding-bottom: 8px;
  border-bottom: 1px solid var(--border);
}

.qv__idx {
  color: var(--accent-text);
}

.qv__sessions {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.qv__session {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 12px 16px;
  padding: 12px 16px;
}

.qv__session.is-live {
  box-shadow: inset 3px 0 0 var(--live);
}

.qv__session.is-void {
  opacity: 0.7;
}

.qv__s-main {
  flex: 1 1 280px;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.qv__s-title {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px 10px;
}

.qv__s-name {
  font-weight: 700;
  color: var(--text);
}

.qv__s-name:hover {
  color: var(--accent-text);
}

.qv__s-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 4px 16px;
  font-size: 0.8125rem;
  color: var(--text-secondary);
}

.qv__s-meta > * {
  display: inline-flex;
  align-items: center;
  gap: 4px;
}

.qv__s-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.qv__seed-controls {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
}

.qv__seed-grid {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 300px;
  gap: 16px;
  align-items: start;
}

.qv__seed-table {
  display: flex;
  flex-direction: column;
  gap: 10px;
  min-width: 0;
}

.qv__method-note {
  color: var(--warning-text);
}

.qv__standings th,
.qv__standings td {
  white-space: nowrap;
}

.qv__ename {
  white-space: normal !important;
  font-weight: 600;
  min-width: 120px;
}

.qv__seed {
  font-weight: 700;
  color: var(--accent-text);
}

.is-busy {
  opacity: 0.65;
}

.qv__footer {
  display: flex;
  justify-content: flex-end;
  gap: 8px;
}

@media (max-width: 1180px) {
  .qv__seed-grid {
    grid-template-columns: minmax(0, 1fr);
  }
}
</style>
