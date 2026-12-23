<script setup>
import { computed, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { teams as teamsApi } from '@/api'
import { errorMessage, toApiError } from '@/api/client'
import { useAsync } from '@/composables/useAsync'
import { useIsMobile } from '@/composables/useMediaQuery'
import {
  REVIEW_ACTIONS,
  REVIEW_EDGES,
  reviewWindowOpen,
  useConsole,
} from '@/components/console/consoleContext'
import { formatDateTime, formatDecimal, formatNumber } from '@/utils/format'
import { TEAM_STATUS_LABELS, TOURNAMENT_STATUS_LABELS } from '@/utils/labels'
import SectionHeading from '@/components/SectionHeading.vue'
import StatusStamp from '@/components/StatusStamp.vue'
import TmButton from '@/components/TmButton.vue'
import TmIcon from '@/components/TmIcon.vue'
import EmptyState from '@/components/EmptyState.vue'
import ErrorState from '@/components/ErrorState.vue'
import LoadingSkeleton from '@/components/LoadingSkeleton.vue'
import FilterChips from '@/components/console/FilterChips.vue'
import ConsoleNotice from '@/components/console/ConsoleNotice.vue'
import ReviewDialog from '@/components/console/ReviewDialog.vue'

const c = useConsole()
const route = useRoute()
const router = useRouter()
const isMobile = useIsMobile()
const t = computed(() => c.tournament.value)
const tid = computed(() => c.id.value)

const STATUSES = ['PENDING', 'WAITLISTED', 'APPROVED', 'DRAFT', 'REJECTED', 'WITHDRAWN']
const PAGE_SIZE = 20
const status = ref(route.query.status === 'all' ? '' : STATUSES.includes(route.query.status) ? route.query.status : 'PENDING')
const page = ref(Math.max(1, Number(route.query.page) || 1))

const filterOptions = computed(() => [
  { value: '', label: '全部' },
  ...STATUSES.map((s) => ({ value: s, label: TEAM_STATUS_LABELS[s] })),
])

const allowed = computed(() => c.can('review'))
const isTeam = computed(() => c.isTeam.value)
const windowOpen = computed(() => reviewWindowOpen(t.value))
const minSize = computed(() => t.value?.teamMinSize ?? 2)
const maxSize = computed(() => t.value?.teamMaxSize ?? 4)

const list = useAsync((id, params, signal) => teamsApi.list(id, params, { signal }))
const rows = computed(() => (Array.isArray(list.data.value?.items) ? list.data.value.items : []))
const total = computed(() => list.data.value?.total ?? 0)
const expanded = ref([])
const details = reactive({}) // teamId → { loading, error, data }

function load() {
  if (!allowed.value || !isTeam.value || !tid.value) return
  list.run(tid.value, { all: true, status: status.value || undefined, page: page.value, size: PAGE_SIZE })
  // Refresh any expanded team details.
  for (const key of Object.keys(details)) {
    if (expanded.value.includes(Number(key))) loadDetail(Number(key))
    else delete details[key]
  }
}

watch([status, page], () => {
  router.replace({ query: { ...route.query, status: status.value || 'all', page: page.value > 1 ? String(page.value) : undefined } }).catch(() => {})
  load()
})
watch(tid, load, { immediate: true })

function onFilter() {
  page.value = 1
}

function sizeState(count) {
  if (count < minSize.value) return 'under'
  if (count > maxSize.value) return 'over'
  return 'ok'
}

/* --------------------------------------------------------------- details */

async function loadDetail(teamId) {
  details[teamId] = { ...(details[teamId] || {}), loading: true, error: null }
  try {
    const data = await teamsApi.get(teamId)
    details[teamId] = { loading: false, error: null, data }
  } catch (error) {
    details[teamId] = { loading: false, error: toApiError(error), data: details[teamId]?.data || null }
  }
}

function toggle(team) {
  const i = expanded.value.indexOf(team.id)
  if (i >= 0) expanded.value.splice(i, 1)
  else {
    expanded.value.push(team.id)
    if (!details[team.id]?.data) loadDetail(team.id)
  }
}

const activeMembers = (teamId) => {
  const d = details[teamId]?.data
  return d && Array.isArray(d.members) ? d.members.filter((m) => m.status !== 'REMOVED') : []
}

/* ---------------------------------------------------------------- review */
const dialog = ref({ open: false, row: null, target: '' })
const reviewing = ref(false)
const reviewError = ref('')

function actionsFor(row) {
  const edges = REVIEW_EDGES[row.status] || []
  return REVIEW_ACTIONS.filter((a) => edges.includes(a.status))
}

function openReview(row, target) {
  reviewError.value = ''
  dialog.value = { open: true, row, target }
}

const dialogWarning = computed(() => {
  const row = dialog.value.row
  if (!row || dialog.value.target !== 'APPROVED') return ''
  const s = sizeState(row.memberCount ?? 0)
  if (s === 'under') return `队伍仅 ${row.memberCount} 人，少于下限 ${minSize.value} 人，后端将拒绝通过。`
  if (s === 'over') return `队伍 ${row.memberCount} 人，超过上限 ${maxSize.value} 人，后端将拒绝通过。`
  return ''
})

async function confirmReview({ status: target, note }) {
  const row = dialog.value.row
  if (!row) return
  reviewing.value = true
  reviewError.value = ''
  try {
    await teamsApi.review(row.id, { status: target, note })
    ElMessage.success(`队伍「${row.name}」已标记为「${TEAM_STATUS_LABELS[target]}」`)
    dialog.value.open = false
    load()
    c.reload()
  } catch (error) {
    const err = toApiError(error)
    reviewError.value = errorMessage(err, '审核失败')
    if (err.status === 409) load()
  } finally {
    reviewing.value = false
  }
}
</script>

<template>
  <div class="tv">
    <SectionHeading index="03" eyebrow="队伍审核 TEAMS" title="战队审核队列" description="核对人数与成员后再通过；通过时后端会校验人数上下限并生成参赛队伍。">
      <template #actions>
        <TmButton size="sm" icon-left="refresh" :loading="list.loading.value" :disabled="!allowed || !isTeam" @click="load">刷新</TmButton>
      </template>
    </SectionHeading>

    <ConsoleNotice v-if="!isTeam" tone="info" title="本赛事为个人赛">
      个人赛通过报名审核完成参赛资格确认。
      <template #actions>
        <TmButton size="sm" variant="primary" :to="{ name: 'console-registrations', params: { id: tid } }" icon-right="arrowRight">报名审核</TmButton>
      </template>
    </ConsoleNotice>

    <ConsoleNotice v-else-if="!allowed" tone="lock" title="没有审核权限">队伍审核仅对主办（HOST）与管理员（ADMIN）开放。</ConsoleNotice>

    <template v-else>
      <ConsoleNotice v-if="t && !windowOpen" tone="warn" title="当前阶段不可审核">
        审核仅在「报名中」或「资格赛」阶段开放，赛事当前为「{{ TOURNAMENT_STATUS_LABELS[t.status] || t.status }}」。
      </ConsoleNotice>

      <div class="tv__bar">
        <FilterChips v-model="status" :options="filterOptions" label="按状态筛选" @change="onFilter" />
        <span class="tm-xs tm-muted">
          人数要求 <span class="tm-num">{{ minSize }}–{{ maxSize }}</span> 人 · 共 <span class="tm-num">{{ formatNumber(total) }}</span> 支
        </span>
      </div>

      <LoadingSkeleton v-if="list.loading.value && !list.loaded.value" variant="table" :count="5" />
      <ErrorState v-else-if="list.error.value" title="无法加载队伍列表" :error="list.error.value" @retry="load" />
      <EmptyState
        v-else-if="!rows.length"
        icon="users"
        :title="status === 'PENDING' ? '全部处理完毕' : '没有符合条件的队伍'"
        :description="status === 'PENDING' ? '暂时没有待审核的队伍。' : '切换筛选条件查看其他状态的队伍。'"
      />

      <ul v-else class="tv__list" :class="{ 'is-busy': list.loading.value }">
        <li v-for="row in rows" :key="row.id" class="tv__team panel" :class="`is-${sizeState(row.memberCount ?? 0)}`">
          <div class="tv__head">
            <button
              type="button"
              class="tv__toggle"
              :aria-expanded="expanded.includes(row.id)"
              :aria-controls="`team-${row.id}`"
              @click="toggle(row)"
            >
              <TmIcon name="chevronRight" :size="16" class="tv__chev" :class="{ 'is-open': expanded.includes(row.id) }" />
              <span v-if="row.tag" class="tv__tag tm-num">{{ row.tag }}</span>
              <span class="tv__name break-anywhere">{{ row.name }}</span>
            </button>
            <StatusStamp type="team" :status="row.status" size="sm" />
          </div>

          <div class="tv__meta">
            <span>
              队长 <strong>{{ row.captainName || '—' }}</strong>
            </span>
            <span class="tv__size" :class="`is-${sizeState(row.memberCount ?? 0)}`">
              <TmIcon name="users" :size="14" />
              <span class="tm-num">{{ row.memberCount ?? 0 }} / {{ minSize }}–{{ maxSize }}</span>
              <span v-if="sizeState(row.memberCount ?? 0) === 'under'">人数不足</span>
              <span v-else-if="sizeState(row.memberCount ?? 0) === 'over'">超员</span>
            </span>
            <span class="tm-num tm-muted">{{ formatDateTime(row.createdAt) }}</span>
          </div>
          <p v-if="row.description" class="tv__desc">{{ row.description }}</p>

          <div v-if="expanded.includes(row.id)" :id="`team-${row.id}`" class="tv__detail">
            <LoadingSkeleton v-if="details[row.id]?.loading && !details[row.id]?.data" :count="3" />
            <ErrorState
              v-else-if="details[row.id]?.error && !details[row.id]?.data"
              compact
              title="无法加载成员"
              :error="details[row.id].error"
              @retry="loadDetail(row.id)"
            />
            <template v-else-if="details[row.id]?.data">
              <table v-if="!isMobile" class="tm-table tv__members">
                <thead>
                  <tr>
                    <th>成员</th>
                    <th>角色</th>
                    <th>状态</th>
                    <th class="align-right">排名</th>
                    <th class="align-right">BWS</th>
                  </tr>
                </thead>
                <tbody>
                  <tr v-for="m in activeMembers(row.id)" :key="m.id">
                    <td>
                      <span class="tv__mname">{{ m.username }}</span>
                      <span class="tm-num tm-xs tm-muted"> #{{ m.osuUserId }}</span>
                    </td>
                    <td>{{ m.captain || m.memberRole === 'CAPTAIN' ? '队长' : '队员' }}</td>
                    <td>
                      <span class="tv__mstatus" :class="`is-${(m.status || '').toLowerCase()}`">{{ m.status === 'INVITED' ? '已邀请' : '正式' }}</span>
                    </td>
                    <td class="align-right tm-num">{{ formatNumber(m.rank) }}</td>
                    <td class="align-right tm-num">{{ formatDecimal(m.bwsScore) }}</td>
                  </tr>
                </tbody>
              </table>
              <ul v-else class="tv__mcards">
                <li v-for="m in activeMembers(row.id)" :key="m.id">
                  <span class="tv__mname">{{ m.username }}</span>
                  <span class="tm-xs tm-muted">{{ m.captain || m.memberRole === 'CAPTAIN' ? '队长' : '队员' }}{{ m.status === 'INVITED' ? ' · 已邀请' : '' }}</span>
                  <span class="tm-num tm-xs">#{{ formatNumber(m.rank) }} · BWS {{ formatDecimal(m.bwsScore) }}</span>
                </li>
              </ul>
              <p v-if="!activeMembers(row.id).length" class="tm-sm tm-muted">暂无成员数据。</p>
              <p v-if="details[row.id].data.reviewNote" class="tv__review-note">
                <span class="tm-eyebrow">审核备注</span>{{ details[row.id].data.reviewNote }}
              </p>
            </template>
          </div>

          <div v-if="actionsFor(row).length" class="tv__actions">
            <TmButton
              v-for="a in actionsFor(row)"
              :key="a.status"
              size="sm"
              :variant="a.status === 'APPROVED' ? 'primary' : a.status === 'REJECTED' ? 'danger' : 'ghost'"
              :disabled="!windowOpen || c.isArchived.value"
              @click="openReview(row, a.status)"
            >
              {{ a.label }}
            </TmButton>
          </div>
          <p v-else-if="row.status === 'DRAFT'" class="tm-xs tm-muted">草稿队伍尚未提交审核，无需处理。</p>
        </li>
      </ul>

      <div v-if="total > PAGE_SIZE" class="tv__pager">
        <el-pagination v-model:current-page="page" :page-size="PAGE_SIZE" :total="total" :pager-count="isMobile ? 5 : 7" layout="prev, pager, next" background />
      </div>
    </template>

    <ReviewDialog
      v-model="dialog.open"
      type="team"
      :subject="dialog.row ? `${dialog.row.tag ? '[' + dialog.row.tag + '] ' : ''}${dialog.row.name}` : ''"
      :current-status="dialog.row?.status || ''"
      :target-status="dialog.target"
      :loading="reviewing"
      :error="reviewError"
      :warning="dialogWarning"
      @confirm="confirmReview"
    />
  </div>
</template>

<style scoped>
.tv {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.tv__bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 12px;
}

.tv__bar > :first-child {
  flex: 1 1 auto;
  min-width: 0;
}

.is-busy {
  opacity: 0.65;
}

.tv__list {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.tv__team {
  position: relative;
  display: flex;
  flex-direction: column;
  gap: 10px;
  padding: 14px 18px;
}

.tv__team.is-under,
.tv__team.is-over {
  box-shadow: inset 3px 0 0 var(--warning);
}

.tv__head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}

.tv__toggle {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
  padding: 0;
  border: 0;
  background: none;
  text-align: left;
  color: var(--text);
}

.tv__chev {
  flex: none;
  color: var(--text-muted);
  transition: transform var(--dur-1) var(--ease-out);
}

.tv__chev.is-open {
  transform: rotate(90deg);
}

.tv__tag {
  flex: none;
  padding: 2px 6px;
  border-radius: var(--radius-stamp);
  background: var(--surface-inverse);
  color: var(--text-inverse);
  font-size: 0.75rem;
  font-weight: 700;
}

.tv__name {
  font-weight: 700;
  font-size: 1rem;
}

.tv__meta {
  display: flex;
  flex-wrap: wrap;
  gap: 6px 18px;
  font-size: 0.8125rem;
  color: var(--text-secondary);
}

.tv__size {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}

.tv__size.is-under,
.tv__size.is-over {
  color: var(--warning-text);
  font-weight: 600;
}

.tv__desc {
  font-size: 0.8125rem;
  color: var(--text-muted);
  overflow-wrap: anywhere;
}

.tv__detail {
  border-top: 1px dashed var(--border-strong);
  padding-top: 10px;
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.tv__members td,
.tv__members th {
  padding-block: 8px;
}

.tv__mname {
  font-weight: 600;
  overflow-wrap: anywhere;
}

.tv__mstatus {
  font-size: 0.75rem;
  font-family: var(--font-mono);
}

.tv__mstatus.is-invited {
  color: var(--warning-text);
}

.tv__mcards {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.tv__mcards li {
  display: flex;
  flex-direction: column;
  padding: 8px 10px;
  border-radius: var(--radius-control);
  background: var(--surface-2);
}

.tv__review-note {
  display: flex;
  flex-direction: column;
  gap: 2px;
  padding: 8px 10px;
  border-radius: var(--radius-control);
  background: var(--surface-2);
  font-size: 0.8125rem;
  color: var(--text-secondary);
}

.tv__actions {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.tv__pager {
  display: flex;
  justify-content: center;
}
</style>
