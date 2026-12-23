<script setup>
import { computed, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { qualifiers as qualifiersApi, seeding as seedingApi, stages as stagesApi } from '@/api'
import { errorMessage, toApiError } from '@/api/client'
import { useAsync } from '@/composables/useAsync'
import { useIsMobile } from '@/composables/useMediaQuery'
import { confirmAction, SESSION_EDGES, toastError, useConsole } from '@/components/console/consoleContext'
import { formatDateTime, formatDecimal, formatScore, formatSeed, formatSigned } from '@/utils/format'
import {
  OSU_MATCH_URL,
  QUALIFIER_SESSION_STATUS_LABELS,
  SEEDING_METHODS,
  SEEDING_METHOD_LABELS,
  TOURNAMENT_STATUS_LABELS,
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

const c = useConsole()
const isMobile = useIsMobile()
const t = computed(() => c.tournament.value)
const tid = computed(() => c.id.value)
const canQualifier = computed(() => c.can('qualifier') && !c.isArchived.value)
const canCreateStage = computed(() => c.can('mappool') && !c.isArchived.value)

/* ---------------------------------------------------------------- stages */
const stagesReq = useAsync((id, signal) => stagesApi.list(id, { signal }))
const qualifierStages = computed(() => (Array.isArray(stagesReq.data.value) ? stagesReq.data.value.filter((s) => s.type === 'QUALIFIERS') : []))
const qStage = computed(() => qualifierStages.value[0] || null)

/* -------------------------------------------------------------- sessions */
const sessionsReq = useAsync((id, signal) => qualifiersApi.listSessions(id, { signal }))
const sessions = computed(() => {
  const list = Array.isArray(sessionsReq.data.value) ? [...sessionsReq.data.value] : []
  return list.sort((a, b) => String(a.playedAt || a.createdAt || '').localeCompare(String(b.playedAt || b.createdAt || '')) || a.id - b.id)
})

/* --------------------------------------------------------------- seeding */
const method = ref('')
const seedingReq = useAsync((id, params, signal) => seedingApi.standings(id, params, { signal }))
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
    ElMessage.success('已创建资格赛赛段，请在「赛段与图池」中添加图池槽位')
  } catch (error) {
    toastError(error, '创建资格赛赛段失败')
  } finally {
    creatingStage.value = false
    loadAll()
  }
}

/* -------------------------------------------------------- session dialog */
const dlg = reactive({ open: false, mode: 'create', session: null, saving: false, error: '', fieldErrors: {} })
const form = reactive({ stageId: null, name: '', mpLink: '', playedAt: null })

function openCreate() {
  Object.assign(form, {
    stageId: qStage.value?.id ?? null,
    name: `Lobby ${String(sessions.value.length + 1).padStart(2, '0')}`,
    mpLink: '',
    playedAt: null,
  })
  Object.assign(dlg, { open: true, mode: 'create', session: null, error: '', fieldErrors: {} })
}

function openEdit(s) {
  Object.assign(form, { stageId: s.stageId, name: s.name || '', mpLink: s.mpLink || '', playedAt: s.playedAt || null })
  Object.assign(dlg, { open: true, mode: 'edit', session: s, error: '', fieldErrors: {} })
}

function normalizeDateTime(v) {
  if (!v) return null
  const s = String(v)
  return /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}$/.test(s) ? `${s}:00` : s
}

async function saveSession() {
  dlg.error = ''
  dlg.fieldErrors = {}
  const name = form.name.trim()
  if (!name) {
    dlg.fieldErrors = { name: '请填写场次名称' }
    return
  }
  if (dlg.mode === 'create' && !form.stageId) {
    dlg.fieldErrors = { stageId: '请选择资格赛赛段' }
    return
  }
  const mpLink = form.mpLink.trim()
  if (mpLink && !/^\d+$/.test(mpLink) && !/^https?:\/\//i.test(mpLink)) {
    dlg.fieldErrors = { mpLink: '请输入 osu! 多人房间链接或纯数字房间 ID' }
    return
  }
  dlg.saving = true
  try {
    if (dlg.mode === 'create') {
      await qualifiersApi.createSession(tid.value, {
        stageId: form.stageId,
        name,
        mpLink: mpLink || null,
        playedAt: normalizeDateTime(form.playedAt),
      })
      ElMessage.success('场次已创建')
    } else {
      const body = { name }
      if (mpLink) body.mpLink = mpLink
      if (form.playedAt) body.playedAt = normalizeDateTime(form.playedAt)
      await qualifiersApi.updateSession(dlg.session.id, body)
      ElMessage.success('场次已更新')
    }
    dlg.open = false
    sessionsReq.run(tid.value)
  } catch (error) {
    const err = toApiError(error)
    dlg.fieldErrors = err.fieldErrors || {}
    dlg.error = errorMessage(err, '保存失败')
  } finally {
    dlg.saving = false
  }
}

/* ------------------------------------------------------ status changes */
const STATUS_ACTIONS = {
  LIVE: { label: '开始', icon: 'broadcast', variant: 'secondary' },
  COMPLETED: { label: '完成', icon: 'check', variant: 'primary' },
  VOID: { label: '作废', icon: 'ban', variant: 'ghost' },
}
const busy = ref('')

function sessionActions(s) {
  return (SESSION_EDGES[s.status] || []).map((st) => ({ status: st, ...STATUS_ACTIONS[st] }))
}

async function setStatus(s, status) {
  if (status === 'VOID') {
    const ok = await confirmAction(`作废后「${s.name}」的成绩将不再计入种子计算，且不可恢复为其他状态。`, '作废场次', {
      confirmText: '确认作废',
    })
    if (!ok) return
  }
  busy.value = `${s.id}-${status}`
  try {
    await qualifiersApi.updateSession(s.id, { status })
    ElMessage.success(`「${s.name}」已标记为${QUALIFIER_SESSION_STATUS_LABELS[status]}`)
  } catch (error) {
    toastError(error, '状态变更失败')
  } finally {
    busy.value = ''
    sessionsReq.run(tid.value)
    if (status === 'VOID' || status === 'COMPLETED') loadSeeding()
  }
}

/* -------------------------------------------------------------- generate */
const generating = ref(false)
const canGenerate = computed(() => canQualifier.value && t.value?.status === 'QUALIFIERS' && !!qStage.value)
const generateReason = computed(() => {
  if (!c.can('qualifier')) return '需要主办、管理员或裁判角色'
  if (c.isArchived.value) return '赛事已归档'
  if (t.value?.status !== 'QUALIFIERS') return `仅「资格赛」阶段可生成种子，当前为「${TOURNAMENT_STATUS_LABELS[t.value?.status] || '—'}」`
  if (!standings.value.length) return '榜单为空，生成后所有种子将被清空'
  return ''
})

async function generate() {
  const n = standings.value.length
  const ok = await confirmAction(
    `将清空当前所有参赛者的种子，并按「${SEEDING_METHOD_LABELS[method.value] || method.value}」榜单顺序写入 1–${n || 'N'}。若对阵已生成，需要重建对阵才会生效。`,
    '生成种子',
    { confirmText: '生成种子', type: 'warning' },
  )
  if (!ok) return
  generating.value = true
  try {
    const res = await seedingApi.generate(tid.value, { stageId: qStage.value?.id ?? null, method: method.value || null })
    if (res && Array.isArray(res.standings)) seedingReq.data.value = res
    ElMessage.success(res && res.generated === false ? '榜单为空，未写入种子' : '种子已写入')
    c.reload()
  } catch (error) {
    toastError(error, '生成种子失败')
  } finally {
    generating.value = false
  }
}

function metric(row) {
  const m = seedingData.value?.method || method.value
  if (m === 'Z_SCORE') return formatSigned(row.averageZ, 3)
  if (m === 'AVG_RANK') return formatDecimal(row.averageRank, 2)
  return formatScore(row.totalScore)
}
const metricLabel = computed(() => {
  const m = seedingData.value?.method || method.value
  return m === 'Z_SCORE' ? '平均 Z' : m === 'AVG_RANK' ? '平均排名' : '总分'
})
const showTotal = computed(() => (seedingData.value?.method || method.value) !== 'TOTAL_SCORE')

function refresh() {
  loadAll()
}
</script>

<template>
  <div class="qv">
    <SectionHeading index="05" eyebrow="资格赛 QUALIFIERS" title="资格赛与种子" description="管理资格赛场次（多人房间），录入或导入成绩，最后按榜单生成种子。">
      <template #actions>
        <TmButton size="sm" icon-left="refresh" :loading="sessionsReq.loading.value || stagesReq.loading.value" @click="refresh">刷新</TmButton>
        <TmButton v-if="canQualifier && qStage" size="sm" variant="primary" icon-left="plus" @click="openCreate">新建场次</TmButton>
      </template>
    </SectionHeading>

    <ConsoleNotice v-if="!c.can('qualifier')" tone="lock" title="只读模式">资格赛场次与种子生成需要主办、管理员或裁判角色。</ConsoleNotice>

    <LoadingSkeleton v-if="stagesReq.loading.value && !stagesReq.loaded.value" variant="block" :height="120" />
    <ErrorState v-else-if="stagesReq.error.value && !stagesReq.loaded.value" title="无法加载赛段" :error="stagesReq.error.value" @retry="loadAll" />

    <EmptyState
      v-else-if="stagesReq.loaded.value && !qStage"
      icon="target"
      title="还没有资格赛赛段"
      description="资格赛场次必须挂在 QUALIFIERS 类型的赛段下，其图池槽位决定计入种子的谱面。"
    >
      <TmButton v-if="canCreateStage" variant="primary" icon-left="plus" :loading="creatingStage" @click="createQualifierStage">创建资格赛赛段</TmButton>
      <TmButton variant="secondary" :to="{ name: 'console-stages', params: { id: tid } }" icon-right="arrowRight">前往赛段与图池</TmButton>
    </EmptyState>

    <template v-else-if="qStage">
      <!-- Sessions -->
      <section class="qv__section">
        <div class="qv__subhead">
          <p class="tm-eyebrow"><span class="qv__idx">A</span> / 场次 SESSIONS</p>
          <span class="tm-xs tm-muted">
            赛段 <strong>{{ qStage.name }}</strong> ·
            图池
            <template v-if="qStage.mappool">
              <span class="tm-num">{{ qStage.mappool.slotCount ?? 0 }}</span> 个槽位{{ qStage.mappool.published ? '（已发布）' : '（未发布）' }}
            </template>
            <template v-else>—</template>
          </span>
        </div>

        <ConsoleNotice v-if="qStage.mappool && !(qStage.mappool.slotCount > 0)" tone="warn" title="资格赛图池为空">
          没有槽位时无法录入成绩，也无法计算种子。
          <template #actions>
            <TmButton
              v-if="c.can('mappool')"
              size="sm"
              :to="{ name: 'console-mappool-editor', params: { id: tid, mappoolId: String(qStage.mappool.id) } }"
              icon-right="arrowRight"
            >
              编辑图池
            </TmButton>
          </template>
        </ConsoleNotice>

        <LoadingSkeleton v-if="sessionsReq.loading.value && !sessionsReq.loaded.value" variant="table" :count="3" />
        <ErrorState v-else-if="sessionsReq.error.value" title="无法加载场次" :error="sessionsReq.error.value" @retry="sessionsReq.run(tid)" />
        <EmptyState v-else-if="!sessions.length" icon="calendar" title="还没有资格赛场次" description="为每个多人房间创建一个场次，然后录入或导入成绩。" compact>
          <TmButton v-if="canQualifier" variant="primary" size="sm" icon-left="plus" @click="openCreate">新建场次</TmButton>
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
                <span><TmIcon name="clock" :size="13" /> <span class="tm-num">{{ s.playedAt ? formatDateTime(s.playedAt) + ' UTC+8' : '时间未定' }}</span></span>
                <span><TmIcon name="list" :size="13" /> <span class="tm-num">{{ s.scoreCount ?? 0 }}</span> 条成绩</span>
                <a v-if="OSU_MATCH_URL(s.mpLink)" :href="OSU_MATCH_URL(s.mpLink)" target="_blank" rel="noopener noreferrer">
                  <TmIcon name="external" :size="13" /> mp <span class="tm-num">{{ s.mpMatchId || '' }}</span>
                </a>
                <span v-if="s.createdByUsername" class="tm-muted">由 {{ s.createdByUsername }} 创建</span>
              </div>
            </div>
            <div class="qv__s-actions">
              <TmButton size="sm" variant="secondary" icon-left="pencil" :to="{ name: 'console-qualifier-session', params: { id: tid, sessionId: String(s.id) } }">
                {{ canQualifier && s.status !== 'VOID' ? '录入成绩' : '查看成绩' }}
              </TmButton>
              <template v-if="canQualifier">
                <TmButton
                  v-for="a in sessionActions(s)"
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
                <TmButton v-if="s.status !== 'VOID'" size="sm" variant="ghost" aria-label="编辑场次" icon-left="menu" @click="openEdit(s)" />
              </template>
            </div>
          </li>
        </ul>
      </section>

      <!-- Seeding -->
      <section class="qv__section">
        <div class="qv__subhead">
          <p class="tm-eyebrow"><span class="qv__idx">B</span> / 种子 SEEDING</p>
          <div class="qv__seed-controls">
            <el-select v-model="method" size="default" style="width: 180px" aria-label="种子方法" :teleported="true">
              <el-option v-for="m in SEEDING_METHODS" :key="m" :value="m" :label="SEEDING_METHOD_LABELS[m]" />
            </el-select>
            <TmButton size="sm" icon-left="refresh" :loading="seedingReq.loading.value" @click="loadSeeding">预览</TmButton>
            <el-tooltip :disabled="!generateReason" :content="generateReason" placement="top">
              <span>
                <TmButton variant="signal" size="sm" icon-left="star" :loading="generating" :disabled="!canGenerate" @click="generate">生成种子</TmButton>
              </span>
            </el-tooltip>
          </div>
        </div>

        <div class="qv__seed-grid">
          <div class="qv__seed-table">
            <p v-if="method && t && method !== t.seedingMethod" class="tm-xs qv__method-note">
              当前预览方法与赛事配置（{{ SEEDING_METHOD_LABELS[t.seedingMethod] || t.seedingMethod }}）不同；生成种子将使用所选方法。
            </p>
            <LoadingSkeleton v-if="seedingReq.loading.value && !seedingReq.loaded.value" variant="table" :count="5" />
            <ErrorState v-else-if="seedingReq.error.value" title="无法计算榜单" :error="seedingReq.error.value" @retry="loadSeeding" />
            <EmptyState
              v-else-if="!standings.length"
              icon="star"
              title="暂无可计算的成绩"
              description="录入资格赛成绩后，这里会实时显示榜单预览（不写库）。"
              compact
            />
            <div v-else class="panel data-table-wrap" :class="{ 'is-busy': seedingReq.loading.value }">
              <table class="tm-table qv__standings">
                <thead>
                  <tr>
                    <th class="align-right">#</th>
                    <th>参赛者</th>
                    <th class="align-right">{{ metricLabel }}</th>
                    <th v-if="showTotal && !isMobile" class="align-right">总分</th>
                    <th class="align-right">图数</th>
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
                        {{ row.scores && row.scores[String(sl.id)] != null ? formatScore(row.scores[String(sl.id)]) : '—' }}
                      </td>
                    </template>
                  </tr>
                </tbody>
              </table>
            </div>
            <p v-if="seedingData && seedingData.generated" class="tm-xs tm-muted">榜单顺序已写入参赛者种子。</p>
          </div>
          <aside class="qv__explain panel panel--pad">
            <SeedingExplainer :method="method || t?.seedingMethod || 'Z_SCORE'" />
          </aside>
        </div>
      </section>
    </template>

    <el-dialog v-model="dlg.open" :title="dlg.mode === 'create' ? '新建资格赛场次' : '编辑场次'" :width="isMobile ? '94%' : '500px'" append-to-body>
      <el-form label-position="top" @submit.prevent="saveSession">
        <el-form-item v-if="dlg.mode === 'create'" label="资格赛赛段" required :error="dlg.fieldErrors.stageId">
          <el-select v-model="form.stageId" style="width: 100%" :teleported="true">
            <el-option v-for="s in qualifierStages" :key="s.id" :value="s.id" :label="s.name" />
          </el-select>
        </el-form-item>
        <el-form-item label="场次名称" required :error="dlg.fieldErrors.name">
          <el-input v-model="form.name" maxlength="80" show-word-limit placeholder="例如 Lobby 01" />
        </el-form-item>
        <el-form-item label="mp 链接（可选）" :error="dlg.fieldErrors.mpLink">
          <el-input v-model="form.mpLink" maxlength="255" placeholder="https://osu.ppy.sh/community/matches/12345 或 12345" />
        </el-form-item>
        <el-form-item label="比赛时间（UTC+8，可选）" :error="dlg.fieldErrors.playedAt">
          <el-date-picker
            v-model="form.playedAt"
            type="datetime"
            value-format="YYYY-MM-DDTHH:mm:ss"
            format="YYYY-MM-DD HH:mm"
            placeholder="选择时间"
            style="width: 100%"
            :teleported="true"
          />
        </el-form-item>
        <p v-if="dlg.mode === 'edit'" class="tm-xs tm-muted">留空的 mp 链接与时间保持不变。</p>
        <el-alert v-if="dlg.error" type="error" :title="dlg.error" :closable="false" show-icon />
      </el-form>
      <template #footer>
        <div class="qv__footer">
          <TmButton variant="ghost" @click="dlg.open = false">取消</TmButton>
          <TmButton variant="primary" :loading="dlg.saving" @click="saveSession">{{ dlg.mode === 'create' ? '创建场次' : '保存' }}</TmButton>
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
