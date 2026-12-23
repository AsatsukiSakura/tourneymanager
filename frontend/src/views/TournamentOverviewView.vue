<script setup>
import { computed, onMounted } from 'vue'
import { tournaments as tournamentsApi } from '@/api'
import { useAsync } from '@/composables/useAsync'
import { useTournamentContext } from '@/composables/tournamentContext'
import { formatDate, formatDateTime, formatDecimal, formatNumber, registrationWindowState } from '@/utils/format'
import {
  BRACKET_TYPE_LABELS,
  FORMAT_LABELS,
  RULESET_LABELS,
  SEEDING_METHOD_LABELS,
  STAFF_ROLE_LABELS,
  STAFF_ROLES,
} from '@/utils/labels'
import SectionHeading from '@/components/SectionHeading.vue'
import LifecycleStepper from '@/components/LifecycleStepper.vue'
import StatusStamp from '@/components/StatusStamp.vue'
import TmButton from '@/components/TmButton.vue'
import EmptyState from '@/components/EmptyState.vue'
import ErrorState from '@/components/ErrorState.vue'
import LoadingSkeleton from '@/components/LoadingSkeleton.vue'
import UserAvatar from '@/components/UserAvatar.vue'
import Countdown from '@/components/Countdown.vue'

const ctx = useTournamentContext()
const t = computed(() => ctx?.detail.value || null)
const isTeam = computed(() => !!ctx?.isTeam.value)

const staff = useAsync((id, signal) => tournamentsApi.staff(id, { signal }))
function loadStaff() {
  if (t.value) staff.run(t.value.id)
}
onMounted(loadStaff)

const staffGroups = computed(() => {
  const list = Array.isArray(staff.data.value) ? staff.data.value : []
  return STAFF_ROLES.map((role) => ({
    role,
    label: STAFF_ROLE_LABELS[role],
    people: list.filter((s) => s.role === role),
  })).filter((g) => g.people.length)
})

function range(min, max, fmt = (v) => formatNumber(v)) {
  const hasMin = min !== null && min !== undefined
  const hasMax = max !== null && max !== undefined
  if (!hasMin && !hasMax) return '不限'
  if (hasMin && hasMax) return `${fmt(min)} – ${fmt(max)}`
  return hasMin ? `≥ ${fmt(min)}` : `≤ ${fmt(max)}`
}

const facts = computed(() => {
  const d = t.value
  if (!d) return []
  const list = [
    { k: '模式', v: RULESET_LABELS[d.ruleset] || d.ruleset || '—' },
    { k: '赛制', v: FORMAT_LABELS[d.format] || d.format || '—' },
    { k: '开赛日期', v: d.startDate ? formatDate(d.startDate) : '待定', mono: true },
    { k: '种子方法', v: SEEDING_METHOD_LABELS[d.seedingMethod] || '—' },
    { k: '淘汰赛', v: BRACKET_TYPE_LABELS[d.bracketType] || '—' },
  ]
  return list
})

const eligibility = computed(() => {
  const d = t.value
  if (!d) return []
  const list = [
    { k: '排名范围', v: range(d.minRank, d.maxRank, (v) => `#${formatNumber(v)}`), mono: true },
    { k: 'BWS 范围', v: range(d.minBws, d.maxBws, (v) => formatDecimal(v, 2)), mono: true },
  ]
  if (isTeam.value) list.push({ k: '队伍人数', v: range(d.teamMinSize, d.teamMaxSize, (v) => `${v} 人`), mono: true })
  list.push({
    k: '报名窗口',
    v:
      d.registrationOpensAt || d.registrationClosesAt
        ? `${d.registrationOpensAt ? formatDateTime(d.registrationOpensAt) : '即时'} → ${
            d.registrationClosesAt ? formatDateTime(d.registrationClosesAt) : '赛事阶段结束'
          }`
        : '随报名阶段开放',
    mono: true,
  })
  return list
})

const windowState = computed(() => registrationWindowState(t.value))
const stats = computed(() => {
  const d = t.value
  if (!d) return []
  return [
    { k: isTeam.value ? '已通过队伍' : '参赛选手', v: isTeam.value ? d.approvedTeamCount ?? 0 : d.entrantCount ?? 0 },
    { k: isTeam.value ? '活跃参赛方' : '报名总数', v: isTeam.value ? d.entrantCount ?? 0 : d.registrationCount ?? 0 },
    { k: '工作人员', v: Array.isArray(staff.data.value) ? staff.data.value.length : '—' },
  ]
})

const next = computed(() => {
  const d = t.value
  if (!d) return null
  const p = { id: String(d.id) }
  switch (d.status) {
    case 'DRAFT':
      return { title: '赛事仍在筹备中', text: '主办完成配置后会开放报名。', to: null }
    case 'REGISTRATION':
      if (windowState.value === 'upcoming') return { title: '报名即将开放', text: '设置提醒，开放后第一时间提交报名。', countdown: d.registrationOpensAt, to: { name: isTeam.value ? 'tournament-teams' : 'tournament-registration', params: p }, label: '查看报名须知' }
      if (windowState.value === 'closed') return { title: '报名已截止', text: '审核结果会在名单页公示。', to: { name: 'tournament-roster', params: p }, label: '查看名单' }
      return { title: '报名进行中', text: isTeam.value ? '组建或加入一支战队，由队长提交审核。' : '填写排名与徽章数即可报名，提交后等待审核。', countdown: d.registrationClosesAt, countdownLabel: '截止', to: { name: isTeam.value ? 'tournament-teams' : 'tournament-registration', params: p }, label: isTeam.value ? '前往组队' : '立即报名' }
    case 'QUALIFIERS':
      return { title: '资格赛进行中', text: '图池发布后即可练习，实时榜单决定种子。', to: { name: 'tournament-standings', params: p }, label: '资格赛榜单' }
    case 'BRACKET':
      return { title: '淘汰赛进行中', text: '跟踪每一场对阵与系列比分。', to: { name: 'tournament-bracket', params: p }, label: '查看对阵' }
    case 'COMPLETED':
      return { title: '赛事已完赛', text: '回顾完整对阵与每场比赛的结果。', to: { name: 'tournament-bracket', params: p }, label: '最终对阵' }
    default:
      return { title: '赛事已归档', text: '所有记录仅供查阅。', to: { name: 'tournament-bracket', params: p }, label: '对阵记录' }
  }
})
</script>

<template>
  <div v-if="t" class="ov">
    <div class="ov__main">
      <section class="panel panel--pad">
        <SectionHeading index="01" eyebrow="进程 LIFECYCLE" title="赛事进程" />
        <LifecycleStepper :status="t.status" />
      </section>

      <section class="panel panel--pad">
        <SectionHeading index="02" eyebrow="简介 ABOUT" title="关于本赛事" />
        <p v-if="t.description" class="ov__desc">{{ t.description }}</p>
        <p v-else class="tm-muted">主办尚未填写赛事简介。</p>
      </section>

      <section class="panel panel--pad">
        <SectionHeading index="03" eyebrow="规则 RULES" title="赛制与参赛资格" />
        <div class="ov__dl-grid">
          <dl class="ov__dl">
            <div v-for="f in facts" :key="f.k">
              <dt>{{ f.k }}</dt>
              <dd :class="{ 'tm-num': f.mono }">{{ f.v }}</dd>
            </div>
          </dl>
          <dl class="ov__dl">
            <div v-for="f in eligibility" :key="f.k">
              <dt>{{ f.k }}</dt>
              <dd :class="{ 'tm-num': f.mono }">{{ f.v }}</dd>
            </div>
          </dl>
        </div>
        <p class="ov__note tm-sm tm-muted">
          BWS = 排名 × 100 / (100 + 15 × 徽章数)，数值越低越强；时间均为 UTC+8（Asia/Shanghai）。
        </p>
      </section>

      <section class="panel panel--pad">
        <SectionHeading index="04" eyebrow="工作人员 STAFF" title="赛事团队" />
        <LoadingSkeleton v-if="staff.loading.value && !staff.loaded.value" variant="lines" :count="3" />
        <ErrorState v-else-if="staff.error.value" compact title="无法加载工作人员" :error="staff.error.value" @retry="loadStaff" />
        <EmptyState v-else-if="!staffGroups.length" compact icon="users" title="暂无公开的工作人员" />
        <div v-else class="ov__staff">
          <div v-for="g in staffGroups" :key="g.role" class="ov__staffgroup">
            <p class="tm-eyebrow">{{ g.label }} · {{ g.role }}</p>
            <ul>
              <li v-for="p in g.people" :key="p.id" class="ov__person">
                <UserAvatar :name="p.username || String(p.osuUserId || '')" :size="28" />
                <span class="ov__pname">{{ p.username || (p.osuUserId ? `osu! #${p.osuUserId}` : '—') }}</span>
              </li>
            </ul>
          </div>
        </div>
      </section>
    </div>

    <aside class="ov__side">
      <section v-if="next" class="ov__next ticket-lg">
        <p class="tm-eyebrow ov__next-eyebrow">下一步 NEXT</p>
        <h2 class="tm-h2">{{ next.title }}</h2>
        <p class="ov__next-text">{{ next.text }}</p>
        <Countdown v-if="next.countdown" :target="next.countdown" :label="next.countdownLabel || '开放'" />
        <TmButton v-if="next.to" variant="signal" size="lg" block :to="next.to" icon-right="arrowRight">{{ next.label }}</TmButton>
      </section>

      <section class="ov__stats">
        <div v-for="s in stats" :key="s.k" class="ov__stat">
          <span class="ov__statv tm-num">{{ s.v }}</span>
          <span class="ov__statk">{{ s.k }}</span>
        </div>
      </section>

      <section class="panel panel--pad ov__status">
        <p class="tm-eyebrow">当前状态</p>
        <StatusStamp type="tournament" :status="t.status" size="lg" />
        <p v-if="t.updatedAt" class="tm-xs tm-muted tm-num">更新于 {{ formatDateTime(t.updatedAt) }} UTC+8</p>
      </section>
    </aside>
  </div>
</template>

<style scoped>
.ov {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 340px;
  gap: 24px;
  align-items: start;
}

.ov__main {
  display: flex;
  flex-direction: column;
  gap: 20px;
  min-width: 0;
}

.ov__desc {
  white-space: pre-line;
  line-height: 1.75;
  color: var(--text-secondary);
  max-width: 72ch;
  overflow-wrap: anywhere;
}

.ov__dl-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 0 32px;
}

.ov__dl {
  margin: 0;
}

.ov__dl div {
  display: flex;
  justify-content: space-between;
  gap: 16px;
  padding: 10px 0;
  border-bottom: 1px solid var(--border);
}

.ov__dl dt {
  color: var(--text-muted);
  font-size: 0.875rem;
  flex: none;
}

.ov__dl dd {
  margin: 0;
  font-weight: 600;
  font-size: 0.875rem;
  text-align: right;
  overflow-wrap: anywhere;
}

.ov__note {
  margin-top: 14px;
}

.ov__staff {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(200px, 1fr));
  gap: 18px;
}

.ov__staffgroup ul {
  display: flex;
  flex-direction: column;
  gap: 8px;
  margin-top: 8px;
}

.ov__person {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
}

.ov__pname {
  font-weight: 600;
  font-size: 0.875rem;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.ov__side {
  position: sticky;
  top: calc(var(--header-h) + 64px);
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.ov__next {
  display: flex;
  flex-direction: column;
  gap: 12px;
  padding: 22px;
  background: var(--surface-inverse);
  color: var(--text-inverse);
}

.ov__next :deep(.cd__value) {
  color: var(--text-inverse);
}

.ov__next :deep(.cd__abs),
.ov__next :deep(.tm-eyebrow) {
  color: color-mix(in srgb, var(--text-inverse) 70%, transparent);
}

.ov__next-eyebrow {
  color: color-mix(in srgb, var(--text-inverse) 70%, transparent);
}

.ov__next-text {
  font-size: 0.875rem;
  opacity: 0.85;
}

.ov__stats {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  border: 1px solid var(--border);
  border-radius: var(--radius-panel);
  background: var(--surface);
  overflow: hidden;
}

.ov__stat {
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding: 14px 12px;
  border-right: 1px solid var(--border);
  min-width: 0;
}

.ov__stat:last-child {
  border-right: 0;
}

.ov__statv {
  font-size: 1.75rem;
  font-weight: 700;
  line-height: 1;
}

.ov__statk {
  font-size: 0.75rem;
  color: var(--text-muted);
}

.ov__status {
  display: flex;
  flex-direction: column;
  gap: 10px;
  align-items: flex-start;
}

@media (max-width: 1023px) {
  .ov {
    grid-template-columns: 1fr;
  }

  .ov__side {
    position: static;
    order: -1;
  }
}

@media (max-width: 640px) {
  .ov__dl-grid {
    grid-template-columns: 1fr;
  }
}
</style>
