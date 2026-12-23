<script setup>
import { computed, onMounted, ref, watch } from 'vue'
import { RouterLink } from 'vue-router'
import { ElMessage } from 'element-plus'
import {
  bracket as bracketApi,
  qualifiers as qualifiersApi,
  registrations as registrationsApi,
  stages as stagesApi,
  teams as teamsApi,
  tournaments as tournamentsApi,
} from '@/api'
import { toApiError } from '@/api/client'
import {
  confirmAction,
  confirmTyped,
  toastError,
  TOURNAMENT_EDGES,
  useConsole,
} from '@/components/console/consoleContext'
import { formatDate, formatDateTime, formatDecimal, formatNumber } from '@/utils/format'
import {
  BRACKET_TYPE_LABELS,
  FORMAT_LABELS,
  SEEDING_METHOD_LABELS,
  TOURNAMENT_STATUSES,
  TOURNAMENT_STATUS_LABELS,
} from '@/utils/labels'
import SectionHeading from '@/components/SectionHeading.vue'
import LifecycleStepper from '@/components/LifecycleStepper.vue'
import StatusStamp from '@/components/StatusStamp.vue'
import TmButton from '@/components/TmButton.vue'
import TmIcon from '@/components/TmIcon.vue'
import TournamentFormDialog from '@/components/TournamentFormDialog.vue'
import ConsoleNotice from '@/components/console/ConsoleNotice.vue'

const c = useConsole()
const t = computed(() => c.tournament.value)
const tid = computed(() => c.id.value)

/* ----------------------------------------------------------------- stats */
const stats = ref({})
const statsLoading = ref(false)
let statSeq = 0

async function loadStats() {
  if (!t.value) return
  const seq = ++statSeq
  statsLoading.value = true
  const id = tid.value
  const jobs = {
    stages: stagesApi.list(id).then((r) => (Array.isArray(r) ? r : [])),
    sessions: qualifiersApi.listSessions(id).then((r) => (Array.isArray(r) ? r : [])),
    matches: bracketApi.matches(id).then((r) => (Array.isArray(r) ? r : [])),
  }
  if (c.can('review')) {
    if (c.isTeam.value) {
      jobs.pendingTeams = teamsApi.list(id, { all: true, status: 'PENDING', page: 1, size: 1 }).then((r) => r?.total ?? 0)
      jobs.waitTeams = teamsApi.list(id, { all: true, status: 'WAITLISTED', page: 1, size: 1 }).then((r) => r?.total ?? 0)
    } else {
      jobs.pendingSolo = registrationsApi.list(id, { status: 'PENDING', page: 1, size: 1 }).then((r) => r?.total ?? 0)
      jobs.waitSolo = registrationsApi.list(id, { status: 'WAITLISTED', page: 1, size: 1 }).then((r) => r?.total ?? 0)
    }
  }
  const keys = Object.keys(jobs)
  const settled = await Promise.allSettled(keys.map((k) => jobs[k]))
  if (seq !== statSeq) return
  const next = {}
  settled.forEach((res, i) => {
    next[keys[i]] = res.status === 'fulfilled' ? { ok: true, value: res.value } : { ok: false, error: toApiError(res.reason) }
  })
  stats.value = next
  statsLoading.value = false
}

const val = (k) => (stats.value[k] && stats.value[k].ok ? stats.value[k].value : null)
const matchesList = computed(() => val('matches') || [])
const liveMatches = computed(() => matchesList.value.filter((m) => m.status === 'LIVE'))
const reviewMatches = computed(() => matchesList.value.filter((m) => (m.pendingReviewCount || 0) > 0))
const doneMatches = computed(() => matchesList.value.filter((m) => m.status === 'COMPLETED' || m.status === 'FORFEIT'))
const stagesList = computed(() => val('stages') || [])
const unpublishedPools = computed(() => stagesList.value.filter((s) => s.mappool && !s.mappool.published).length)
const sessionsList = computed(() => val('sessions') || [])

const cards = computed(() => {
  const d = t.value || {}
  const list = [
    {
      key: 'entrants',
      label: c.isTeam.value ? '已通过队伍' : '正式参赛者',
      en: 'ENTRANTS',
      value: c.isTeam.value ? d.approvedTeamCount ?? d.entrantCount : d.entrantCount,
      hint: c.isTeam.value ? `共 ${formatNumber(d.registrationCount ?? 0)} 支报名` : `共 ${formatNumber(d.registrationCount ?? 0)} 份报名`,
      to: 'tournament-roster',
      public: true,
    },
  ]
  if (c.can('review')) {
    const pend = c.isTeam.value ? 'pendingTeams' : 'pendingSolo'
    const wait = c.isTeam.value ? 'waitTeams' : 'waitSolo'
    list.push({
      key: pend,
      label: c.isTeam.value ? '待审核队伍' : '待审核报名',
      en: 'PENDING',
      value: val(pend),
      error: stats.value[pend] && !stats.value[pend].ok,
      hint: val(wait) != null ? `候补 ${val(wait)}` : '',
      to: c.isTeam.value ? 'console-teams' : 'console-registrations',
      attention: (val(pend) || 0) > 0,
    })
  }
  list.push(
    {
      key: 'stages',
      label: '赛段',
      en: 'STAGES',
      value: val('stages') ? stagesList.value.length : null,
      error: stats.value.stages && !stats.value.stages.ok,
      hint: val('stages') ? (unpublishedPools.value ? `${unpublishedPools.value} 个图池未发布` : '图池均已发布') : '',
      to: c.can('mappool') ? 'console-stages' : null,
    },
    {
      key: 'sessions',
      label: '资格赛场次',
      en: 'SESSIONS',
      value: val('sessions') ? sessionsList.value.length : null,
      error: stats.value.sessions && !stats.value.sessions.ok,
      hint: val('sessions') ? `${sessionsList.value.filter((s) => s.status === 'COMPLETED').length} 场已完成` : '',
      to: c.can('qualifier') ? 'console-qualifiers' : null,
    },
    {
      key: 'matches',
      label: '比赛',
      en: 'MATCHES',
      value: val('matches') ? matchesList.value.length : null,
      error: stats.value.matches && !stats.value.matches.ok,
      hint: val('matches')
        ? `${doneMatches.value.length} 已结束 · ${liveMatches.value.length} 进行中${reviewMatches.value.length ? ` · ${reviewMatches.value.length} 待复核` : ''}`
        : '',
      to: c.can('bracket') || c.can('match') ? 'console-bracket' : null,
      attention: reviewMatches.value.length > 0,
    },
  )
  return list
})

/* ------------------------------------------------------------- lifecycle */
const STEP_HINTS = {
  REGISTRATION: '开放报名：玩家可以提交个人报名或建队。请先确认报名窗口、排名/BWS 限制与队伍人数。',
  QUALIFIERS: '进入资格赛：报名将不再接受新提交，审核仍可继续；接着创建资格赛场次并录入成绩。',
  BRACKET: '进入淘汰赛：建议先生成种子；随后可在「对阵与比赛」生成对阵。',
  COMPLETED: '结束赛事：确认所有比赛已经结束、冠军已产生。',
  ARCHIVED: '归档后所有写操作都会被拒绝，且无法恢复。',
}

const transitioning = ref('')
const transitions = computed(() => {
  const cur = t.value?.status
  const allowed = TOURNAMENT_EDGES[cur] || []
  return TOURNAMENT_STATUSES.filter((s) => s !== cur && s !== 'DRAFT').map((s) => {
    const ok = allowed.includes(s)
    let reason = ''
    if (!ok) {
      if (cur === 'ARCHIVED') reason = '赛事已归档，不能再变更状态'
      else {
        const curIdx = TOURNAMENT_STATUSES.indexOf(cur)
        const idx = TOURNAMENT_STATUSES.indexOf(s)
        reason = idx < curIdx ? '生命周期不可回退' : `需先进入「${TOURNAMENT_STATUS_LABELS[allowed.find((x) => x !== 'ARCHIVED')] || '下一阶段'}」`
      }
    }
    return { status: s, label: TOURNAMENT_STATUS_LABELS[s], ok, reason, hint: STEP_HINTS[s], danger: s === 'ARCHIVED' }
  })
})
const nextStep = computed(() => transitions.value.find((x) => x.ok && !x.danger) || null)
const canManage = computed(() => c.can('manage'))

async function transition(target) {
  if (!t.value || transitioning.value) return
  const label = TOURNAMENT_STATUS_LABELS[target] || target
  let ok
  if (target === 'ARCHIVED') {
    ok = await confirmTyped(`归档后赛事将变为只读，无法恢复。请输入赛事名称「${t.value.name}」以确认。`, t.value.name, '归档赛事')
  } else {
    ok = await confirmAction(`${STEP_HINTS[target] || ''} 确定将赛事状态变更为「${label}」？`, '变更赛事状态', {
      confirmText: `变更为${label}`,
      type: 'info',
    })
  }
  if (!ok) return
  transitioning.value = target
  try {
    await tournamentsApi.transitionStatus(t.value.id, target)
    ElMessage.success(`赛事已进入「${label}」`)
  } catch (error) {
    toastError(error, '状态变更失败')
  } finally {
    transitioning.value = ''
    await c.reload()
    loadStats()
  }
}

/* ------------------------------------------------------------ edit config */
const editOpen = ref(false)
async function onSaved() {
  ElMessage.success('赛事配置已保存')
  await c.reload()
}

/* --------------------------------------------------------------- shortcuts */
const shortcuts = computed(() => {
  const list = []
  if (c.can('review')) {
    list.push(
      c.isTeam.value
        ? { name: 'console-teams', label: '队伍审核', icon: 'users', text: '审核战队人数与成员，通过后生成参赛队伍。' }
        : { name: 'console-registrations', label: '报名审核', icon: 'user', text: '按排名 / BWS 审核个人报名，处理候补。' },
    )
  }
  if (c.can('mappool')) list.push({ name: 'console-stages', label: '赛段与图池', icon: 'music', text: '创建赛段、编辑并发布各阶段图池。' })
  if (c.can('qualifier')) list.push({ name: 'console-qualifiers', label: '资格赛与种子', icon: 'target', text: '管理资格赛场次、录入成绩、生成种子。' })
  if (c.can('bracket') || c.can('match'))
    list.push({ name: 'console-bracket', label: '对阵与比赛', icon: 'bracket', text: '生成对阵，进入裁判台处理比赛。' })
  list.push({ name: 'console-roles', label: '工作人员', icon: 'shield', text: '查看与分配 Staff 角色。' })
  if (c.can('obs') || c.can('view')) list.push({ name: 'console-obs', label: 'OBS 直播', icon: 'broadcast', text: '复制叠加层链接并预览。' })
  return list
})

const configRows = computed(() => {
  const d = t.value
  if (!d) return []
  const rows = [
    ['赛制', FORMAT_LABELS[d.format] || d.format],
    ['开赛日期', formatDate(d.startDate)],
    ['报名开放', d.registrationOpensAt ? `${formatDateTime(d.registrationOpensAt)} UTC+8` : '进入报名阶段即开放'],
    ['报名截止', d.registrationClosesAt ? `${formatDateTime(d.registrationClosesAt)} UTC+8` : '报名阶段结束时'],
    ['排名范围', d.minRank != null || d.maxRank != null ? `#${formatNumber(d.minRank ?? 1)} – #${d.maxRank != null ? formatNumber(d.maxRank) : '∞'}` : '不限'],
    ['BWS 范围', d.minBws != null || d.maxBws != null ? `${formatDecimal(d.minBws, 2, '0')} – ${formatDecimal(d.maxBws, 2, '∞')}` : '不限'],
  ]
  if (c.isTeam.value) rows.push(['队伍人数', `${d.teamMinSize ?? 2} – ${d.teamMaxSize ?? 4} 人`])
  rows.push(['种子方法', SEEDING_METHOD_LABELS[d.seedingMethod] || d.seedingMethod || '—'])
  rows.push(['对阵类型', BRACKET_TYPE_LABELS[d.bracketType] || d.bracketType || '—'])
  rows.push(['最后更新', formatDateTime(d.updatedAt)])
  return rows
})

async function refresh() {
  await c.reload()
  loadStats()
}

onMounted(loadStats)
watch(() => t.value?.status, (s, prev) => {
  if (prev && s !== prev) loadStats()
})
</script>

<template>
  <div v-if="t" class="ov">
    <SectionHeading index="01" eyebrow="概览 OVERVIEW" title="赛事运行状态" description="关键数据来自后端实时统计；数字为 “—” 表示该项暂不可读取。">
      <template #actions>
        <TmButton size="sm" icon-left="refresh" :loading="statsLoading" @click="refresh">刷新</TmButton>
      </template>
    </SectionHeading>

    <ul class="ov__stats">
      <li v-for="card in cards" :key="card.key" class="ov__stat panel" :class="{ 'is-attention': card.attention }">
        <component
          :is="card.to ? RouterLink : 'div'"
          :to="card.to ? { name: card.to, params: { id: tid } } : undefined"
          class="ov__stat-inner"
        >
          <span class="tm-eyebrow">{{ card.en }}</span>
          <span class="ov__stat-value tm-num">
            <template v-if="card.value != null">{{ formatNumber(card.value) }}</template>
            <template v-else-if="statsLoading && !card.error">…</template>
            <template v-else>—</template>
          </span>
          <span class="ov__stat-label">{{ card.label }}</span>
          <span v-if="card.hint" class="ov__stat-hint tm-xs">{{ card.hint }}</span>
          <span v-else-if="card.error" class="ov__stat-hint tm-xs">暂不可读取</span>
        </component>
      </li>
    </ul>

    <ConsoleNotice v-if="reviewMatches.length" tone="warn" title="有比赛等待裁判复核">
      {{ reviewMatches.length }} 场比赛存在待复核对局，结束比赛前需要处理。
      <template #actions>
        <TmButton size="sm" :to="{ name: 'console-bracket', params: { id: tid } }" icon-right="arrowRight">前往处理</TmButton>
      </template>
    </ConsoleNotice>

    <section class="ov__section">
      <SectionHeading index="02" eyebrow="生命周期 LIFECYCLE" title="赛事阶段" :level="3">
        <template #actions>
          <TmButton v-if="canManage && t.status !== 'ARCHIVED'" size="sm" icon-left="pencil" @click="editOpen = true">编辑赛事配置</TmButton>
        </template>
      </SectionHeading>
      <div class="panel panel--pad ov__life">
        <LifecycleStepper :status="t.status" />

        <ConsoleNotice v-if="!canManage" tone="lock" title="仅主办 / 管理员可以变更赛事状态">
          你可以查看当前阶段，但状态流转需要 HOST 或 ADMIN 角色。
        </ConsoleNotice>

        <div v-if="nextStep && canManage" class="ov__next">
          <div>
            <p class="tm-eyebrow">下一步 NEXT</p>
            <p class="ov__next-title">进入「{{ nextStep.label }}」</p>
            <p class="tm-sm tm-secondary">{{ nextStep.hint }}</p>
          </div>
          <TmButton
            variant="primary"
            icon-right="arrowRight"
            :loading="transitioning === nextStep.status"
            :disabled="!!transitioning"
            @click="transition(nextStep.status)"
          >
            变更为{{ nextStep.label }}
          </TmButton>
        </div>

        <div class="ov__transitions">
          <p class="tm-eyebrow">所有状态 STATES</p>
          <ul>
            <li v-for="x in transitions" :key="x.status" :class="{ 'is-ok': x.ok, 'is-danger': x.danger }">
              <StatusStamp type="tournament" :status="x.status" size="sm" />
              <span class="ov__tr-text">
                <template v-if="x.ok">{{ x.danger ? '可归档（不可恢复）' : '可直接流转' }}</template>
                <template v-else>{{ x.reason }}</template>
              </span>
              <TmButton
                v-if="canManage"
                size="sm"
                :variant="x.danger ? 'danger' : 'secondary'"
                :disabled="!x.ok || !!transitioning"
                :loading="transitioning === x.status"
                @click="transition(x.status)"
              >
                {{ x.danger ? '归档' : '变更' }}
              </TmButton>
            </li>
          </ul>
        </div>
      </div>
    </section>

    <div class="ov__grid">
      <section class="ov__section">
        <SectionHeading index="03" eyebrow="配置 CONFIG" title="赛事配置" :level="3" />
        <dl class="panel panel--pad ov__config">
          <div v-for="[k, v] in configRows" :key="k">
            <dt>{{ k }}</dt>
            <dd class="break-anywhere">{{ v }}</dd>
          </div>
        </dl>
      </section>

      <section class="ov__section">
        <SectionHeading index="04" eyebrow="工作区 SECTIONS" title="快速入口" :level="3" />
        <ul class="ov__shortcuts">
          <li v-for="s in shortcuts" :key="s.name">
            <RouterLink :to="{ name: s.name, params: { id: tid } }" class="ov__shortcut panel">
              <TmIcon :name="s.icon" :size="20" />
              <span>
                <strong>{{ s.label }}</strong>
                <span class="tm-xs tm-muted">{{ s.text }}</span>
              </span>
              <TmIcon name="chevronRight" :size="16" class="ov__chev" />
            </RouterLink>
          </li>
        </ul>
      </section>
    </div>

    <TournamentFormDialog v-if="canManage" v-model="editOpen" mode="edit" :tournament="t" @saved="onSaved" />
  </div>
</template>

<style scoped>
.ov {
  display: flex;
  flex-direction: column;
  gap: 28px;
}

.ov__section {
  min-width: 0;
}

.ov__stats {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(170px, 1fr));
  gap: 12px;
  margin-top: -6px;
}

.ov__stat {
  position: relative;
  overflow: hidden;
  transition: transform var(--dur-1) var(--ease-out), box-shadow var(--dur-1) var(--ease-out);
}

.ov__stat:hover {
  transform: translateY(-2px);
  box-shadow: var(--shadow-pop);
}

.ov__stat.is-attention::before {
  content: '';
  position: absolute;
  inset: 0 0 auto 0;
  height: 3px;
  background: var(--signal-strong);
}

.ov__stat-inner {
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding: 16px 18px;
  color: inherit;
  text-decoration: none;
  height: 100%;
}

.ov__stat-inner:hover {
  text-decoration: none;
}

.ov__stat-value {
  font-size: 2rem;
  font-weight: 700;
  line-height: 1.1;
}

.ov__stat-label {
  font-weight: 600;
  font-size: 0.875rem;
}

.ov__stat-hint {
  color: var(--text-muted);
}

.ov__life {
  display: flex;
  flex-direction: column;
  gap: 20px;
}

.ov__next {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 14px 20px;
  padding: 16px 18px;
  border-radius: var(--radius-control);
  background: var(--accent-subtle);
  border: 1px solid var(--accent-border);
}

.ov__next > div {
  flex: 1 1 280px;
  min-width: 0;
}

.ov__next-title {
  font-weight: 700;
  font-size: 1.0625rem;
  margin: 2px 0 4px;
}

.ov__transitions ul {
  display: flex;
  flex-direction: column;
  margin-top: 8px;
  border-top: 1px solid var(--border);
}

.ov__transitions li {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 10px 0;
  border-bottom: 1px solid var(--border);
}

.ov__tr-text {
  flex: 1;
  min-width: 0;
  font-size: 0.8125rem;
  color: var(--text-muted);
}

.ov__transitions li.is-ok .ov__tr-text {
  color: var(--text-secondary);
}

.ov__grid {
  display: grid;
  grid-template-columns: minmax(0, 1.1fr) minmax(0, 1fr);
  gap: 28px;
  align-items: start;
}

.ov__config {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 14px 20px;
  margin: 0;
}

.ov__config dt {
  font-family: var(--font-mono);
  font-size: 0.6875rem;
  letter-spacing: 0.06em;
  color: var(--text-muted);
  text-transform: uppercase;
}

.ov__config dd {
  margin: 2px 0 0;
  font-weight: 600;
  font-size: 0.875rem;
}

.ov__shortcuts {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.ov__shortcut {
  display: flex;
  align-items: center;
  gap: 14px;
  padding: 14px 16px;
  color: var(--text);
  text-decoration: none;
  transition: border-color var(--dur-1) var(--ease-out), transform var(--dur-1) var(--ease-out);
}

.ov__shortcut:hover {
  text-decoration: none;
  border-color: var(--accent-border);
  transform: translateX(2px);
}

.ov__shortcut > .tm-icon:first-child {
  color: var(--accent-text);
  flex: none;
}

.ov__shortcut > span {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.ov__chev {
  color: var(--text-muted);
  flex: none;
}

@media (max-width: 1100px) {
  .ov__grid {
    grid-template-columns: minmax(0, 1fr);
  }
}

@media (max-width: 560px) {
  .ov__stats {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }

  .ov__stat-value {
    font-size: 1.5rem;
  }

  .ov__config {
    grid-template-columns: minmax(0, 1fr);
  }

  .ov__transitions li {
    flex-wrap: wrap;
  }
}
</style>
