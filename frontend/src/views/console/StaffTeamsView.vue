<script setup lang="ts">
import type { TeamView } from '@/api/types'
import type { ApiError } from '@/api/client'
import type { TeamSummary } from '@/api/types'
import type { ReviewTarget, ReviewDecision } from '@/components/console/consoleContext'
import type { ApiId } from '@/api'
import type { Query } from '@/api/client'
import { computed, reactive, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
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
import { teamStatusLabel, tournamentStatusLabel } from '@/utils/labels'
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

const { t: tr } = useI18n()
const c = useConsole()
const route = useRoute()
const router = useRouter()
const isMobile = useIsMobile()
const t = computed(() => c.tournament.value)
const tid = computed(() => c.id.value)

const STATUSES = ['PENDING', 'WAITLISTED', 'APPROVED', 'DRAFT', 'REJECTED', 'WITHDRAWN']
const PAGE_SIZE = 20
const status = ref(route.query.status === 'all' ? '' : (STATUSES.find((value) => value === route.query.status) ?? 'PENDING'))
const page = ref(Math.max(1, Number(route.query.page) || 1))

const filterOptions = computed(() => [
  { value: '', label: tr('common.all') },
  ...STATUSES.map((s) => ({ value: s, label: teamStatusLabel(s, tr) })),
])

const allowed = computed(() => c.can('review'))
const isPremade = computed(() => c.isPremade.value)
const isIcpc = computed(() => c.isIcpc.value)
const usesTeams = computed(() => isPremade.value || isIcpc.value)
const isDraftFormat = computed(() => c.isDraftFormat.value)
const windowOpen = computed(() => !t.value?.icpcRosterLocked && reviewWindowOpen(t.value))
const minSize = computed(() => t.value?.teamMinSize ?? (isIcpc.value ? 3 : 2))
const maxSize = computed(() => t.value?.teamMaxSize ?? (isIcpc.value ? 3 : 4))

const list = useAsync((id: ApiId, params: Query, signal: AbortSignal) => teamsApi.list(id, params, { signal }))
const rows = computed(() => (Array.isArray(list.data.value?.items) ? list.data.value.items : []))
const total = computed(() => list.data.value?.total ?? 0)
const expanded = ref<number[]>([])
const details = reactive<Record<string, { loading: boolean; error: ApiError | null; data?: TeamView | null }>>({}) // teamId → { loading, error, data }

function load() {
  if (!allowed.value || !usesTeams.value || !tid.value) return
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

function sizeState(count: number) {
  if (count < minSize.value) return 'under'
  if (count > maxSize.value) return 'over'
  return 'ok'
}

/* --------------------------------------------------------------- details */

async function loadDetail(teamId: number) {
  details[teamId] = { ...(details[teamId] || {}), loading: true, error: null }
  try {
    const data = await teamsApi.get(teamId)
    details[teamId] = { loading: false, error: null, data }
  } catch (error) {
    details[teamId] = { loading: false, error: toApiError(error), data: details[teamId]?.data || null }
  }
}

function toggle(team: TeamSummary) {
  const i = expanded.value.indexOf(team.id)
  if (i >= 0) expanded.value.splice(i, 1)
  else {
    expanded.value.push(team.id)
    if (!details[team.id]?.data) loadDetail(team.id)
  }
}

const activeMembers = (teamId: number) => {
  const d = details[teamId]?.data
  return d && Array.isArray(d.members) ? d.members.filter((m) => m.status !== 'REMOVED') : []
}

/* ---------------------------------------------------------------- review */
const dialog = ref<{ open: boolean; row: TeamSummary | null; target: ReviewTarget | '' }>({ open: false, row: null, target: '' })
const reviewing = ref(false)
const reviewError = ref('')

function actionsFor(row: TeamSummary) {
  const edges = REVIEW_EDGES[row.status] || []
  return REVIEW_ACTIONS.filter((a) => edges.includes(a.status))
}

function openReview(row: TeamSummary, target: ReviewTarget) {
  reviewError.value = ''
  dialog.value = { open: true, row, target }
}

const dialogWarning = computed(() => {
  const row = dialog.value.row
  if (!row || dialog.value.target !== 'APPROVED') return ''
  const s = sizeState(row.memberCount ?? 0)
  if (s === 'under') return tr('console.teams.warnUnder', { count: row.memberCount, min: minSize.value })
  if (s === 'over') return tr('console.teams.warnOver', { count: row.memberCount, max: maxSize.value })
  return ''
})

async function confirmReview({ status: target, note }: ReviewDecision) {
  const row = dialog.value.row
  if (!row) return
  reviewing.value = true
  reviewError.value = ''
  try {
    await teamsApi.review(row.id, { status: target, note })
    ElMessage.success(tr('console.teams.reviewedToast', { name: row.name, status: teamStatusLabel(target, tr) }))
    dialog.value.open = false
    load()
    c.reload()
  } catch (error) {
    const err = toApiError(error)
    reviewError.value = errorMessage(err, tr('console.teams.reviewFailed'))
    if (err.status === 409) load()
  } finally {
    reviewing.value = false
  }
}
</script>

<template>
  <div class="tv">
    <SectionHeading :index="c.sectionIndex('console-teams', '02')" :eyebrow="tr('console.teams.eyebrow')" :title="tr('console.teams.title')" :description="tr('console.teams.desc')">
      <template #actions>
        <TmButton size="sm" icon-left="refresh" :loading="list.loading.value" :disabled="!allowed || !usesTeams" @click="load">{{ tr('common.refresh') }}</TmButton>
      </template>
    </SectionHeading>

    <ConsoleNotice v-if="isDraftFormat" tone="info" :title="tr('console.teams.isDraftTitle')">
      {{ tr('console.teams.isDraftDesc') }}
      <template #actions>
        <TmButton size="sm" variant="primary" :to="{ name: 'console-draft', params: { id: tid } }" icon-right="arrowRight">{{ tr('console.teams.goToDraft') }}</TmButton>
      </template>
    </ConsoleNotice>

    <ConsoleNotice v-else-if="!usesTeams" tone="info" :title="tr('console.teams.isSoloTitle')">
      {{ tr('console.teams.isSoloDesc') }}
      <template #actions>
        <TmButton size="sm" variant="primary" :to="{ name: 'console-registrations', params: { id: tid } }" icon-right="arrowRight">{{ tr('console.teams.goToRegs') }}</TmButton>
      </template>
    </ConsoleNotice>

    <ConsoleNotice v-else-if="!allowed" tone="lock" :title="tr('console.teams.noPermTitle')">{{ tr('console.teams.noPermDesc') }}</ConsoleNotice>

    <template v-else>
      <ConsoleNotice v-if="t && !windowOpen" tone="warn" :title="tr('console.teams.windowClosedTitle')">
        {{ tr('console.teams.windowClosedDesc', { status: tournamentStatusLabel(t.status, tr) }) }}
      </ConsoleNotice>

      <div class="tv__bar">
        <FilterChips v-model="status" :options="filterOptions" :label="tr('home.filterByStatus')" @change="onFilter" />
        <span class="tm-xs tm-muted">
          {{ tr('console.teams.sizeSummary', { min: minSize, max: maxSize, count: formatNumber(total) }) }}
        </span>
      </div>

      <LoadingSkeleton v-if="list.loading.value && !list.loaded.value" variant="table" :count="5" />
      <ErrorState v-else-if="list.error.value" :title="tr('console.teams.loadError')" :error="list.error.value" @retry="load" />
      <EmptyState
        v-else-if="!rows.length"
        icon="users"
        :title="status === 'PENDING' ? tr('console.teams.emptyPendingTitle') : tr('console.teams.emptyOtherTitle')"
        :description="status === 'PENDING' ? tr('console.teams.emptyPendingDesc') : tr('console.teams.emptyOtherDesc')"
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
              {{ tr('common.captain') }} <strong>{{ row.captainName || '—' }}</strong>
            </span>
            <span v-if="row.coach">
              {{ tr('common.coach') }} <strong>{{ row.coach.username }}</strong>
            </span>
            <span class="tv__size" :class="`is-${sizeState(row.memberCount ?? 0)}`">
              <TmIcon name="users" :size="14" />
              <span class="tm-num">{{ row.memberCount ?? 0 }} / {{ minSize }}–{{ maxSize }}</span>
              <span v-if="sizeState(row.memberCount ?? 0) === 'under'">{{ tr('console.teams.underSize') }}</span>
              <span v-else-if="sizeState(row.memberCount ?? 0) === 'over'">{{ tr('console.teams.overSize') }}</span>
            </span>
            <span class="tm-num tm-muted">{{ formatDateTime(row.createdAt) }}</span>
          </div>
          <p v-if="row.description" class="tv__desc">{{ row.description }}</p>

          <div v-if="expanded.includes(row.id)" :id="`team-${row.id}`" class="tv__detail">
            <LoadingSkeleton v-if="details[row.id]?.loading && !details[row.id]?.data" :count="3" />
            <ErrorState
              v-else-if="details[row.id]?.error && !details[row.id]?.data"
              compact
              :title="tr('console.teams.loadMembersError')"
              :error="details[row.id].error"
              @retry="loadDetail(row.id)"
            />
            <template v-else-if="details[row.id]?.data">
              <div v-if="details[row.id].data?.coach" class="tv__coach-row">
                <StatusStamp kind="accent" :label="tr('common.coach')" size="sm" />
                <span class="tv__mname">{{ details[row.id].data?.coach?.username }}</span>
                <span v-if="details[row.id].data?.coach?.rank != null" class="tm-num tm-xs tm-muted">#{{ formatNumber(details[row.id].data?.coach?.rank) }}</span>
              </div>
              <table v-if="!isMobile" class="tm-table tv__members">
                <thead>
                  <tr>
                    <th>{{ tr('console.teams.colMember') }}</th>
                    <th>{{ tr('console.teams.colRole') }}</th>
                    <th>{{ tr('common.status') }}</th>
                    <th class="align-right">{{ tr('common.rank') }}</th>
                    <th class="align-right">BWS</th>
                  </tr>
                </thead>
                <tbody>
                  <tr v-for="m in activeMembers(row.id)" :key="m.id">
                    <td>
                      <span class="tv__mname">{{ m.username }}</span>
                      <span class="tm-num tm-xs tm-muted"> #{{ m.osuUserId }}</span>
                    </td>
                    <td>{{ m.captain || m.memberRole === 'CAPTAIN' ? tr('common.captain') : tr('common.member') }}</td>
                    <td>
                      <span class="tv__mstatus" :class="`is-${(m.status || '').toLowerCase()}`">{{ m.status === 'INVITED' ? tr('console.teams.memberInvited') : tr('console.teams.memberActive') }}</span>
                    </td>
                    <td class="align-right tm-num">{{ formatNumber(m.rank) }}</td>
                    <td class="align-right tm-num">{{ formatDecimal(m.bwsScore) }}</td>
                  </tr>
                </tbody>
              </table>
              <ul v-else class="tv__mcards">
                <li v-for="m in activeMembers(row.id)" :key="m.id">
                  <span class="tv__mname">{{ m.username }}</span>
                  <span class="tm-xs tm-muted">{{ m.captain || m.memberRole === 'CAPTAIN' ? tr('common.captain') : tr('common.member') }}{{ m.status === 'INVITED' ? ` · ${tr('console.teams.memberInvited')}` : '' }}</span>
                  <span class="tm-num tm-xs">#{{ formatNumber(m.rank) }} · BWS {{ formatDecimal(m.bwsScore) }}</span>
                </li>
              </ul>
              <p v-if="!activeMembers(row.id).length" class="tm-sm tm-muted">{{ tr('console.teams.noMembers') }}</p>
              <p v-if="details[row.id].data?.reviewNote" class="tv__review-note">
                <span class="tm-eyebrow">{{ tr('common.reviewNote') }}</span>{{ details[row.id].data?.reviewNote }}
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
              {{ tr(a.labelKey) }}
            </TmButton>
          </div>
          <p v-else-if="row.status === 'DRAFT'" class="tm-xs tm-muted">{{ tr('console.teams.draftHint') }}</p>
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

.tv__coach-row {
  display: inline-flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  padding: 6px 10px;
  border-radius: var(--radius-control);
  background: var(--surface-2);
  border: 1px solid var(--border);
  align-self: flex-start;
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
