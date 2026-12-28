<script setup lang="ts">
import type { ApiId } from '@/api'
import type { Query } from '@/api/client'
import type { CoachRegistrationView, TeamSummary } from '@/api/types'
import type { ReviewDecision, ReviewTarget } from '@/components/console/consoleContext'
import { computed, reactive, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { coaches as coachesApi, teams as teamsApi } from '@/api'
import { errorMessage, toApiError } from '@/api/client'
import { useAsync } from '@/composables/useAsync'
import { useIsMobile } from '@/composables/useMediaQuery'
import {
  REVIEW_ACTIONS,
  REVIEW_EDGES,
  confirmAction,
  reviewWindowOpen,
  toastError,
  useConsole,
} from '@/components/console/consoleContext'
import { formatDateTime, formatNumber } from '@/utils/format'
import { OSU_USER_URL, registrationStatusLabel, tournamentStatusLabel } from '@/utils/labels'
import SectionHeading from '@/components/SectionHeading.vue'
import StatusStamp from '@/components/StatusStamp.vue'
import TmButton from '@/components/TmButton.vue'
import UserAvatar from '@/components/UserAvatar.vue'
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
const coachEnabled = computed(() => c.coachEnabled.value)
const canReview = computed(() => c.can('review'))
const canManage = computed(() => c.can('manage'))
const showAssign = computed(() => coachEnabled.value && c.isPremade.value && canManage.value)
const windowOpen = computed(() => reviewWindowOpen(t.value))
const assignOpen = computed(() => !!t.value && !c.isArchived.value && ['REGISTRATION', 'QUALIFIERS'].includes(t.value.status))

/* ----------------------------------------------------- Section A: review */
const STATUSES = ['PENDING', 'WAITLISTED', 'APPROVED', 'REJECTED', 'WITHDRAWN']
const PAGE_SIZE = 20

const status = ref(route.query.status === 'all' ? '' : (STATUSES.find((value) => value === route.query.status) ?? 'PENDING'))
const page = ref(Math.max(1, Number(route.query.page) || 1))

const filterOptions = computed(() => [
  { value: '', label: tr('common.all') },
  ...STATUSES.map((s) => ({ value: s, label: registrationStatusLabel(s, tr) })),
])

const list = useAsync((id: ApiId, params: Query, signal: AbortSignal) => coachesApi.list(id, params, { signal }))
const rows = computed(() => (Array.isArray(list.data.value?.items) ? list.data.value.items : []))
const total = computed(() => list.data.value?.total ?? 0)

function loadQueue() {
  if (!coachEnabled.value || !canReview.value || !tid.value) return
  const params: Query = status.value
    ? { status: status.value, page: page.value, size: PAGE_SIZE }
    : { all: true, page: page.value, size: PAGE_SIZE }
  list.run(tid.value, params)
}

function syncQuery() {
  const query = { ...route.query, status: status.value || 'all', page: page.value > 1 ? String(page.value) : undefined }
  router.replace({ query }).catch(() => {})
}

watch([status, page], () => {
  syncQuery()
  loadQueue()
})

function onFilter() {
  page.value = 1
}

/* --------------------------------------------------------- review dialog */
const dialog = ref<{ open: boolean; row: CoachRegistrationView | null; target: ReviewTarget | '' }>({
  open: false,
  row: null,
  target: '',
})
const reviewing = ref(false)
const reviewError = ref('')

function actionsFor(row: CoachRegistrationView) {
  if (t.value?.draftFinalized && row.status === 'APPROVED') return []
  const edges = REVIEW_EDGES[row.status] || []
  return REVIEW_ACTIONS.filter((a) => edges.includes(a.status))
}

function openReview(row: CoachRegistrationView, target: ReviewTarget) {
  reviewError.value = ''
  dialog.value = { open: true, row, target }
}

async function confirmReview({ status: target, note }: ReviewDecision) {
  const row = dialog.value.row
  if (!row) return
  reviewing.value = true
  reviewError.value = ''
  try {
    await coachesApi.review(tid.value, row.id, { status: target, note })
    ElMessage.success(tr('coach.console.reviewedToast', { name: row.username, status: registrationStatusLabel(target, tr) }))
    dialog.value.open = false
    loadQueue()
    if (showAssign.value) loadAssignData()
    c.reload()
  } catch (error) {
    const err = toApiError(error)
    reviewError.value = errorMessage(err, tr('coach.console.reviewFailed'))
    if (err.status === 409) loadQueue()
  } finally {
    reviewing.value = false
  }
}

/* ---------------------------------------------- Section B: team mapping */
const teamsReq = useAsync((id: ApiId, signal: AbortSignal) => teamsApi.list(id, { all: true, page: 1, size: 100 }, { signal }))
// Omit status/all so manage-only staff without review perm still receive the public APPROVED pool.
const approvedCoachesReq = useAsync((id: ApiId, signal: AbortSignal) => coachesApi.list(id, { page: 1, size: 100 }, { signal }))

const assignableTeams = computed<TeamSummary[]>(() => {
  const items = Array.isArray(teamsReq.data.value?.items) ? teamsReq.data.value.items : []
  return items.filter((tm) => tm.status !== 'WITHDRAWN' && tm.status !== 'REJECTED')
})

const freeCoaches = computed<CoachRegistrationView[]>(() => {
  const items = Array.isArray(approvedCoachesReq.data.value?.items) ? approvedCoachesReq.data.value.items : []
  return items.filter((co) => !co.assignedTeamId)
})

const selectedCoachByTeam = reactive<Record<number, number | null>>({})
const actingTeamId = ref<number | null>(null)
const approvedTeamsOnly = ref(false)
const randomAssigning = ref(false)

function loadAssignData() {
  if (!showAssign.value || !tid.value) return
  teamsReq.run(tid.value)
  approvedCoachesReq.run(tid.value)
}

async function assignCoach(team: TeamSummary) {
  const coachRegistrationId = selectedCoachByTeam[team.id]
  if (!coachRegistrationId) return
  actingTeamId.value = team.id
  try {
    await coachesApi.assignToTeam(team.id, { coachRegistrationId })
    ElMessage.success(tr('coach.console.assignSuccess'))
    selectedCoachByTeam[team.id] = null
    loadAssignData()
    if (canReview.value) loadQueue()
  } catch (error) {
    toastError(error)
  } finally {
    actingTeamId.value = null
  }
}

async function unbindCoach(team: TeamSummary) {
  const ok = await confirmAction(tr('coach.unbindConfirm'), tr('coach.unbindTitle'), {
    confirmText: tr('coach.unbindBtn'),
    type: 'warning',
  })
  if (!ok) return
  actingTeamId.value = team.id
  try {
    await coachesApi.unbindFromTeam(team.id)
    ElMessage.success(tr('coach.unbindSuccess'))
    loadAssignData()
    if (canReview.value) loadQueue()
  } catch (error) {
    toastError(error)
  } finally {
    actingTeamId.value = null
  }
}

async function runRandomAssign() {
  const ok = await confirmAction(tr('coach.console.randomConfirm'), tr('coach.console.randomTitle'), {
    confirmText: tr('coach.console.randomBtn'),
    type: 'info',
  })
  if (!ok) return
  randomAssigning.value = true
  try {
    const res = await coachesApi.randomAssign(tid.value, { approvedTeamsOnly: approvedTeamsOnly.value })
    if (res.assignedCount > 0) {
      ElMessage.success(
        tr('coach.console.randomDone', {
          count: res.assignedCount,
          unmatchedTeams: res.unmatchedTeams,
          unmatchedCoaches: res.unmatchedCoaches,
        }),
      )
    } else {
      ElMessage.info(tr('coach.console.randomEmpty'))
    }
    loadAssignData()
    if (canReview.value) loadQueue()
  } catch (error) {
    toastError(error)
  } finally {
    randomAssigning.value = false
  }
}

function refreshAll() {
  loadQueue()
  loadAssignData()
}

watch([tid, coachEnabled, canReview, showAssign], refreshAll, { immediate: true })

const unboundTeamsCount = computed(() =>
  assignableTeams.value.filter((tm) => !tm.coach && (!approvedTeamsOnly.value || tm.status === 'APPROVED')).length,
)

function formatTeamLabel(name: string | null | undefined, tag: string | null | undefined) {
  if (!name) return ''
  return tag ? `${name} [${tag}]` : name
}
</script>

<template>
  <div class="sc">
    <SectionHeading
      :index="c.sectionIndex('console-coaches', '03')"
      :eyebrow="tr('coach.console.eyebrow')"
      :title="tr('coach.console.title')"
      :description="c.isDraftFormat.value ? tr('coach.console.descDraft') : tr('coach.console.desc')"
    >
      <template #actions>
        <TmButton size="sm" icon-left="refresh" :loading="list.loading.value || teamsReq.loading.value" :disabled="!coachEnabled" @click="refreshAll">
          {{ tr('common.refresh') }}
        </TmButton>
      </template>
    </SectionHeading>

    <ConsoleNotice v-if="!coachEnabled" tone="info" :title="tr('coach.disabledTitle')">
      {{ tr('coach.disabledDesc') }}
      <template #actions>
        <TmButton size="sm" variant="primary" :to="{ name: 'console-overview', params: { id: tid } }" icon-left="arrowLeft">
          {{ tr('coach.goToOverview') }}
        </TmButton>
      </template>
    </ConsoleNotice>

    <template v-else>
      <!-- Section A: Coach Registration Review Queue -->
      <section class="sc__section">
        <SectionHeading index="A" :eyebrow="tr('coach.eyebrow')" :title="tr('coach.console.reviewTab')" :level="3" />

        <ConsoleNotice v-if="!canReview" tone="lock" :title="tr('coach.console.noPermTitle')">
          {{ tr('coach.console.noPermDesc') }}
        </ConsoleNotice>

        <template v-else>
          <ConsoleNotice v-if="t && !windowOpen" tone="warn" :title="tr('console.registrations.windowClosedTitle')">
            {{ tr('console.registrations.windowClosedDesc', { status: tournamentStatusLabel(t.status, tr) }) }}
          </ConsoleNotice>

          <div class="sc__bar">
            <FilterChips v-model="status" :options="filterOptions" :label="tr('home.filterByStatus')" @change="onFilter" />
            <span class="tm-xs tm-muted tm-num">{{ tr('common.totalCount', { count: formatNumber(total) }) }}</span>
          </div>

          <LoadingSkeleton v-if="list.loading.value && !list.loaded.value" variant="table" :count="5" />
          <ErrorState v-else-if="list.error.value" :title="tr('coach.console.title')" :error="list.error.value" @retry="loadQueue" />
          <EmptyState
            v-else-if="!rows.length"
            icon="check"
            :title="status === 'PENDING' ? tr('coach.console.emptyPending') : tr('coach.console.emptyOther')"
          />

          <template v-else>
            <div v-if="!isMobile" class="panel data-table-wrap" :class="{ 'is-busy': list.loading.value }">
              <table class="tm-table">
                <thead>
                  <tr>
                    <th>{{ tr('coach.colCoach') }}</th>
                    <th class="align-right">{{ tr('common.rank') }}</th>
                    <th>{{ tr('coach.colStatus') }}</th>
                    <th>{{ tr('coach.colTeam') }}</th>
                    <th>{{ tr('coach.colNote') }}</th>
                    <th>{{ tr('console.registrations.colSubmittedAt') }}</th>
                    <th class="align-right">{{ tr('coach.colAction') }}</th>
                  </tr>
                </thead>
                <tbody>
                  <tr v-for="row in rows" :key="row.id">
                    <td>
                      <div class="sc__coach-cell">
                        <UserAvatar :name="row.username" :size="28" />
                        <div class="sc__coach-meta">
                          <a
                            v-if="OSU_USER_URL(row.osuUserId)"
                            :href="OSU_USER_URL(row.osuUserId) ?? undefined"
                            target="_blank"
                            rel="noopener noreferrer"
                            class="sc__name"
                          >
                            {{ row.username }}
                          </a>
                          <span v-else class="sc__name">{{ row.username }}</span>
                          <span class="tm-xs tm-muted tm-num">#{{ row.osuUserId }}</span>
                        </div>
                      </div>
                    </td>
                    <td class="align-right tm-num">{{ row.rank != null ? `#${formatNumber(row.rank)}` : '—' }}</td>
                    <td><StatusStamp type="registration" :status="row.status" size="sm" /></td>
                    <td>
                      <StatusStamp
                        v-if="row.assignedTeamId"
                        kind="accent"
                        :label="formatTeamLabel(row.assignedTeamName, row.assignedTeamTag)"
                        size="sm"
                      />
                      <span v-else class="tm-xs tm-muted">{{ tr('coach.unbound') }}</span>
                    </td>
                    <td class="sc__notes">
                      <p v-if="row.coachNote" class="sc__note" :title="row.coachNote">{{ row.coachNote }}</p>
                      <p v-if="row.reviewNote" class="sc__note sc__note--review" :title="row.reviewNote">
                        {{ tr('common.reviewNotePrefix', { note: row.reviewNote }) }}
                      </p>
                      <span v-if="!row.coachNote && !row.reviewNote" class="tm-muted">—</span>
                    </td>
                    <td class="tm-num tm-xs">{{ formatDateTime(row.createdAt) }} UTC+8</td>
                    <td class="align-right">
                      <div class="sc__actions">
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
                        <span v-if="!actionsFor(row).length" class="tm-xs tm-muted">{{ tr('common.noActions') }}</span>
                      </div>
                    </td>
                  </tr>
                </tbody>
              </table>
            </div>

            <ul v-else class="sc__cards">
              <li v-for="row in rows" :key="row.id" class="panel sc__card">
                <div class="sc__card-head">
                  <div class="sc__coach-cell">
                    <UserAvatar :name="row.username" :size="30" />
                    <div class="sc__coach-meta">
                      <p class="sc__name">{{ row.username }}</p>
                      <p class="tm-xs tm-muted tm-num">#{{ row.osuUserId }} · {{ row.rank != null ? `#${formatNumber(row.rank)}` : '—' }}</p>
                    </div>
                  </div>
                  <StatusStamp type="registration" :status="row.status" size="sm" />
                </div>
                <p v-if="row.assignedTeamId" class="tm-xs">
                  {{ tr('coach.colTeam') }}: <strong>{{ formatTeamLabel(row.assignedTeamName, row.assignedTeamTag) }}</strong>
                </p>
                <p v-if="row.coachNote" class="sc__note">{{ row.coachNote }}</p>
                <p v-if="row.reviewNote" class="sc__note sc__note--review">{{ tr('common.reviewNotePrefix', { note: row.reviewNote }) }}</p>
                <p class="tm-xs tm-muted tm-num">{{ formatDateTime(row.createdAt) }} UTC+8</p>
                <div v-if="actionsFor(row).length" class="sc__actions sc__actions--card">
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
              </li>
            </ul>

            <div v-if="total > PAGE_SIZE" class="sc__pager">
              <el-pagination
                v-model:current-page="page"
                :page-size="PAGE_SIZE"
                :total="total"
                :pager-count="isMobile ? 5 : 7"
                layout="prev, pager, next"
                background
              />
            </div>
          </template>
        </template>
      </section>

      <!-- Section B: Premade Team-Coach Assignment + Random Draw -->
      <section v-if="showAssign" class="sc__section">
        <SectionHeading
          index="B"
          :eyebrow="tr('coach.console.assignTab')"
          :title="tr('coach.console.assignTitle')"
          :description="tr('coach.console.assignDesc')"
          :level="3"
        />

        <!-- Random Draw Toolbar -->
        <div class="panel panel--pad sc__random-bar">
          <div class="sc__random-left">
            <el-checkbox v-model="approvedTeamsOnly" :disabled="!assignOpen || randomAssigning">
              {{ tr('coach.console.randomApprovedOnly') }}
            </el-checkbox>
            <span v-if="!freeCoaches.length" class="tm-xs tm-muted">{{ tr('coach.console.noFreeCoaches') }}</span>
            <span v-else class="tm-xs tm-muted tm-num">{{ tr('coach.console.randomSummary', { teams: unboundTeamsCount, coaches: freeCoaches.length }) }}</span>
          </div>
          <TmButton
            variant="signal"
            icon-left="shuffle"
            :disabled="!assignOpen || !freeCoaches.length || !unboundTeamsCount"
            :loading="randomAssigning"
            @click="runRandomAssign"
          >
            {{ tr('coach.console.randomBtn') }}
          </TmButton>
        </div>

        <LoadingSkeleton v-if="teamsReq.loading.value && !teamsReq.loaded.value" variant="table" :count="5" />
        <ErrorState v-else-if="teamsReq.error.value" :title="tr('coach.console.assignTitle')" :error="teamsReq.error.value" @retry="loadAssignData" />
        <EmptyState v-else-if="!assignableTeams.length" icon="users" :title="tr('console.teams.emptyOtherTitle')" />

        <template v-else>
          <div v-if="!isMobile" class="panel data-table-wrap">
            <table class="tm-table">
              <thead>
                <tr>
                  <th>{{ tr('coach.colTeam') }}</th>
                  <th>{{ tr('coach.console.colTeamStatus') }}</th>
                  <th>{{ tr('coach.console.colAssignedCoach') }}</th>
                  <th class="align-right">{{ tr('coach.colAction') }}</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="tm in assignableTeams" :key="tm.id">
                  <td>
                    <strong class="sc__name">{{ formatTeamLabel(tm.name, tm.tag) }}</strong>
                    <span class="sc__uid tm-num">{{ tm.captainName }} · {{ tm.memberCount }} {{ tr('common.playersCount') }}</span>
                  </td>
                  <td><StatusStamp type="team" :status="tm.status" size="sm" /></td>
                  <td>
                    <div v-if="tm.coach" class="sc__coach-cell">
                      <UserAvatar :name="tm.coach.username" :size="26" />
                      <div class="sc__coach-meta">
                        <span class="sc__name">{{ tm.coach.username }}</span>
                        <span class="tm-xs tm-muted tm-num">
                          #{{ tm.coach.osuUserId }}<template v-if="tm.coach.rank != null"> · #{{ formatNumber(tm.coach.rank) }}</template>
                        </span>
                      </div>
                    </div>
                    <el-select
                      v-else
                      v-model="selectedCoachByTeam[tm.id]"
                      :placeholder="tr('coach.console.assignSelectPlaceholder')"
                      clearable
                      filterable
                      :disabled="!assignOpen || !freeCoaches.length || actingTeamId === tm.id"
                      style="width: 100%; max-width: 260px"
                    >
                      <el-option
                        v-for="co in freeCoaches"
                        :key="co.id"
                        :value="co.id"
                        :label="co.rank != null ? `${co.username} (#${formatNumber(co.rank)})` : co.username"
                      />
                    </el-select>
                  </td>
                  <td class="align-right">
                    <TmButton
                      v-if="tm.coach"
                      size="sm"
                      variant="danger"
                      :disabled="!assignOpen"
                      :loading="actingTeamId === tm.id"
                      @click="unbindCoach(tm)"
                    >
                      {{ tr('coach.unbindBtn') }}
                    </TmButton>
                    <TmButton
                      v-else
                      size="sm"
                      variant="primary"
                      :disabled="!assignOpen || !selectedCoachByTeam[tm.id]"
                      :loading="actingTeamId === tm.id"
                      @click="assignCoach(tm)"
                    >
                      {{ tr('coach.console.assignBtn') }}
                    </TmButton>
                  </td>
                </tr>
              </tbody>
            </table>
          </div>

          <ul v-else class="sc__cards">
            <li v-for="tm in assignableTeams" :key="tm.id" class="panel sc__card">
              <div class="sc__card-head">
                <div>
                  <p class="sc__name">{{ formatTeamLabel(tm.name, tm.tag) }}</p>
                  <p class="tm-xs tm-muted">{{ tm.captainName }} · <span class="tm-num">{{ tm.memberCount }}</span> {{ tr('common.playersCount') }}</p>
                </div>
                <StatusStamp type="team" :status="tm.status" size="sm" />
              </div>
              <div v-if="tm.coach" class="sc__assign-row">
                <div class="sc__coach-cell">
                  <UserAvatar :name="tm.coach.username" :size="26" />
                  <span class="sc__name">{{ tm.coach.username }}</span>
                </div>
                <TmButton size="sm" variant="danger" :disabled="!assignOpen" :loading="actingTeamId === tm.id" @click="unbindCoach(tm)">
                  {{ tr('coach.unbindBtn') }}
                </TmButton>
              </div>
              <div v-else class="sc__assign-col">
                <el-select
                  v-model="selectedCoachByTeam[tm.id]"
                  :placeholder="tr('coach.console.assignSelectPlaceholder')"
                  clearable
                  filterable
                  :disabled="!assignOpen || !freeCoaches.length || actingTeamId === tm.id"
                  style="width: 100%"
                >
                  <el-option
                    v-for="co in freeCoaches"
                    :key="co.id"
                    :value="co.id"
                    :label="co.rank != null ? `${co.username} (#${formatNumber(co.rank)})` : co.username"
                  />
                </el-select>
                <TmButton
                  size="sm"
                  variant="primary"
                  :disabled="!assignOpen || !selectedCoachByTeam[tm.id]"
                  :loading="actingTeamId === tm.id"
                  @click="assignCoach(tm)"
                >
                  {{ tr('coach.console.assignBtn') }}
                </TmButton>
              </div>
            </li>
          </ul>
        </template>
      </section>
    </template>

    <ReviewDialog
      v-model="dialog.open"
      type="registration"
      :subject="dialog.row ? `${dialog.row.username}${dialog.row.rank != null ? ` · #${formatNumber(dialog.row.rank)}` : ''}` : ''"
      :current-status="dialog.row?.status || ''"
      :target-status="dialog.target"
      :loading="reviewing"
      :error="reviewError"
      @confirm="confirmReview"
    />
  </div>
</template>

<style scoped>
.sc {
  display: flex;
  flex-direction: column;
  gap: 24px;
}

.sc__section {
  display: flex;
  flex-direction: column;
  gap: 14px;
  min-width: 0;
}

.sc__bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
}

.sc__bar > :first-child {
  min-width: 0;
  flex: 1 1 auto;
}

.is-busy {
  opacity: 0.65;
  transition: opacity var(--dur-1) var(--ease-out);
}

.sc__coach-cell {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
}

.sc__coach-meta {
  display: flex;
  flex-direction: column;
  min-width: 0;
}

.sc__name {
  font-weight: 600;
  color: var(--text);
  overflow-wrap: anywhere;
}

a.sc__name:hover {
  color: var(--accent-text);
}

.sc__uid {
  display: block;
  font-size: 0.75rem;
  color: var(--text-muted);
}

.sc__notes {
  max-width: 240px;
}

.sc__note {
  font-size: 0.8125rem;
  color: var(--text-secondary);
  display: -webkit-box;
  -webkit-line-clamp: 2;
  line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
  overflow-wrap: anywhere;
}

.sc__note--review {
  color: var(--text-muted);
}

.sc__actions {
  display: inline-flex;
  flex-wrap: wrap;
  justify-content: flex-end;
  gap: 6px;
}

.sc__actions--card {
  justify-content: flex-start;
}

.sc__random-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 12px 20px;
}

.sc__random-left {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px 16px;
}

.sc__cards {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.sc__card {
  display: flex;
  flex-direction: column;
  gap: 10px;
  padding: 14px 16px;
}

.sc__card-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 10px;
}

.sc__assign-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  flex-wrap: wrap;
}

.sc__assign-col {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.sc__pager {
  display: flex;
  justify-content: center;
  padding-top: 4px;
}
</style>
