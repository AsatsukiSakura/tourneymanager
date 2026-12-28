<script setup lang="ts">
import type { RegistrationView } from '@/api/types'
import type { ReviewTarget, ReviewDecision } from '@/components/console/consoleContext'
import type { ApiId } from '@/api'
import type { Query } from '@/api/client'
import { computed, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { registrations as registrationsApi } from '@/api'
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
import { OSU_USER_URL, registrationStatusLabel, tournamentStatusLabel } from '@/utils/labels'
import SectionHeading from '@/components/SectionHeading.vue'
import StatusStamp from '@/components/StatusStamp.vue'
import TmButton from '@/components/TmButton.vue'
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

const STATUSES = ['PENDING', 'WAITLISTED', 'APPROVED', 'REJECTED', 'WITHDRAWN']
const PAGE_SIZE = 20

const status = ref(route.query.status === 'all' ? '' : (STATUSES.find((value) => value === route.query.status) ?? 'PENDING'))
const page = ref(Math.max(1, Number(route.query.page) || 1))

const filterOptions = computed(() => [
  { value: '', label: tr('common.all') },
  ...STATUSES.map((s) => ({ value: s, label: registrationStatusLabel(s, tr) })),
])

const list = useAsync((id: ApiId, params: Query, signal: AbortSignal) => registrationsApi.list(id, params, { signal }))
const rows = computed(() => (Array.isArray(list.data.value?.items) ? list.data.value.items : []))
const total = computed(() => list.data.value?.total ?? 0)

const allowed = computed(() => c.can('review'))
const isIndividual = computed(() => !c.isPremade.value)
const isDraftFormat = computed(() => c.isDraftFormat.value)
const windowOpen = computed(() => reviewWindowOpen(t.value) && !t.value?.draftFinalized)

function load() {
  if (!allowed.value || !isIndividual.value || !tid.value) return
  list.run(tid.value, { status: status.value || undefined, page: page.value, size: PAGE_SIZE })
}

function syncQuery() {
  const query = { ...route.query, status: status.value || 'all', page: page.value > 1 ? String(page.value) : undefined }
  router.replace({ query }).catch(() => {})
}

watch(
  [status, page],
  () => {
    syncQuery()
    load()
  },
)
watch(tid, load, { immediate: true })

function onFilter() {
  page.value = 1
}


/* ---------------------------------------------------------------- review */
const dialog = ref<{ open: boolean; row: RegistrationView | null; target: ReviewTarget | '' }>({ open: false, row: null, target: '' })
const reviewing = ref(false)
const reviewError = ref('')

function actionsFor(row: RegistrationView) {
  const edges = REVIEW_EDGES[row.status] || []
  return REVIEW_ACTIONS.filter((a) => edges.includes(a.status))
}

function openReview(row: RegistrationView, target: ReviewTarget) {
  reviewError.value = ''
  dialog.value = { open: true, row, target }
}

async function confirmReview({ status: target, note }: ReviewDecision) {
  const row = dialog.value.row
  if (!row || !windowOpen.value) return
  reviewing.value = true
  reviewError.value = ''
  try {
    await registrationsApi.review(tid.value, row.id, { status: target, note })
    ElMessage.success(tr('console.registrations.reviewedToast', { name: row.username, status: registrationStatusLabel(target, tr) }))
    dialog.value.open = false
    load()
    c.reload()
  } catch (error) {
    const err = toApiError(error)
    reviewError.value = errorMessage(err, tr('console.registrations.reviewFailed'))
    if (err.status === 409) load()
  } finally {
    reviewing.value = false
  }
}

const dialogWarning = computed(() => {
  const row = dialog.value.row
  if (!row || !t.value) return ''
  const issues = []
  if (t.value.minRank != null && row.rank < t.value.minRank) issues.push(tr('console.registrations.warnRankHigh'))
  if (t.value.maxRank != null && row.rank > t.value.maxRank) issues.push(tr('console.registrations.warnRankLow'))
  if (row.bwsScore != null && t.value.maxBws != null && Number(row.bwsScore) > Number(t.value.maxBws)) issues.push(tr('console.registrations.warnBwsHigh'))
  if (row.bwsScore != null && t.value.minBws != null && Number(row.bwsScore) < Number(t.value.minBws)) issues.push(tr('console.registrations.warnBwsLow'))
  return issues.length ? tr('console.registrations.warnPrefix', { issues: issues.join('、') }) : ''
})

function outOfRange(row: RegistrationView) {
  const d = t.value
  if (!d) return false
  if (d.minRank != null && row.rank < d.minRank) return true
  if (d.maxRank != null && row.rank > d.maxRank) return true
  if (row.bwsScore != null && d.maxBws != null && Number(row.bwsScore) > Number(d.maxBws)) return true
  if (row.bwsScore != null && d.minBws != null && Number(row.bwsScore) < Number(d.minBws)) return true
  return false
}
</script>

<template>
  <div class="rv">
    <SectionHeading
      :index="c.sectionIndex('console-registrations', '02')"
      :eyebrow="tr('console.registrations.eyebrow')"
      :title="tr('console.registrations.title')"
      :description="isDraftFormat ? tr('console.registrations.draftDesc') : tr('console.registrations.desc')"
    >
      <template #actions>
        <TmButton v-if="isDraftFormat" size="sm" variant="primary" :to="{ name: 'console-draft', params: { id: tid } }" icon-right="arrowRight">{{ tr('console.registrations.goToDraft') }}</TmButton>
        <TmButton size="sm" icon-left="refresh" :loading="list.loading.value" :disabled="!allowed || !isIndividual" @click="load">{{ tr('common.refresh') }}</TmButton>
      </template>
    </SectionHeading>

    <ConsoleNotice v-if="!isIndividual" tone="info" :title="tr('console.registrations.isTeamTitle')">
      {{ tr('console.registrations.isTeamDesc') }}
      <template #actions>
        <TmButton size="sm" variant="primary" :to="{ name: 'console-teams', params: { id: tid } }" icon-right="arrowRight">{{ tr('console.registrations.goToTeams') }}</TmButton>
      </template>
    </ConsoleNotice>

    <ConsoleNotice v-else-if="!allowed" tone="lock" :title="tr('console.registrations.noPermTitle')">
      {{ tr('console.registrations.noPermDesc') }}
    </ConsoleNotice>

    <template v-else>
      <ConsoleNotice v-if="t && !windowOpen" tone="warn" :title="tr('console.registrations.windowClosedTitle')">
        {{ tr('console.registrations.windowClosedDesc', { status: tournamentStatusLabel(t.status, tr) }) }}
      </ConsoleNotice>

      <div class="rv__bar">
        <FilterChips v-model="status" :options="filterOptions" :label="tr('home.filterByStatus')" @change="onFilter" />
        <span class="tm-xs tm-muted tm-num">{{ tr('common.totalCount', { count: formatNumber(total) }) }}</span>
      </div>

      <LoadingSkeleton v-if="list.loading.value && !list.loaded.value" variant="table" :count="6" />
      <ErrorState v-else-if="list.error.value" :title="tr('console.registrations.loadError')" :error="list.error.value" @retry="load" />
      <EmptyState
        v-else-if="!rows.length"
        icon="check"
        :title="status === 'PENDING' ? tr('console.registrations.emptyPendingTitle') : tr('console.registrations.emptyOtherTitle')"
        :description="status === 'PENDING' ? tr('console.registrations.emptyPendingDesc') : tr('console.registrations.emptyOtherDesc')"
      />

      <template v-else>
        <!-- Desktop table -->
        <div v-if="!isMobile" class="panel data-table-wrap" :class="{ 'is-busy': list.loading.value }">
          <table class="tm-table">
            <thead>
              <tr>
                <th>{{ tr('common.player') }}</th>
                <th class="align-right">{{ tr('common.rank') }}</th>
                <th class="align-right">{{ tr('common.badges') }}</th>
                <th class="align-right">BWS</th>
                <th>{{ tr('common.status') }}</th>
                <th>{{ tr('common.notes') }}</th>
                <th>{{ tr('console.registrations.colSubmittedAt') }}</th>
                <th class="align-right">{{ tr('common.actions') }}</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="row in rows" :key="row.id" :class="{ 'rv__row--warn': outOfRange(row) }">
                <td>
                  <a v-if="OSU_USER_URL(row.osuUserId)" :href="OSU_USER_URL(row.osuUserId) ?? undefined" target="_blank" rel="noopener noreferrer" class="rv__name">
                    {{ row.username }}
                  </a>
                  <span class="rv__uid tm-num">#{{ row.osuUserId }}</span>
                  <StatusStamp v-if="isDraftFormat && row.captainVolunteer" kind="signal" :label="tr('console.registrations.captainVolunteerBadge')" size="sm" style="margin-top: 4px" />
                </td>
                <td class="align-right tm-num">{{ formatNumber(row.rank) }}</td>
                <td class="align-right tm-num">{{ row.badgeCount ?? 0 }}</td>
                <td class="align-right tm-num">{{ formatDecimal(row.bwsScore) }}</td>
                <td><StatusStamp type="registration" :status="row.status" size="sm" /></td>
                <td class="rv__notes">
                  <p v-if="row.playerNote" class="rv__note" :title="row.playerNote">{{ row.playerNote }}</p>
                  <p v-if="row.reviewNote" class="rv__note rv__note--review" :title="row.reviewNote">{{ tr('common.reviewNotePrefix', { note: row.reviewNote }) }}</p>
                  <span v-if="!row.playerNote && !row.reviewNote" class="tm-muted">—</span>
                </td>
                <td class="tm-num tm-xs">{{ formatDateTime(row.createdAt) }}</td>
                <td class="align-right">
                  <div class="rv__actions">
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

        <!-- Mobile cards -->
        <ul v-else class="rv__cards">
          <li v-for="row in rows" :key="row.id" class="panel rv__card" :class="{ 'rv__row--warn': outOfRange(row) }">
            <div class="rv__card-head">
              <div>
                <p class="rv__name">{{ row.username }}</p>
                <p class="rv__uid tm-num">#{{ row.osuUserId }}</p>
                <StatusStamp v-if="isDraftFormat && row.captainVolunteer" kind="signal" :label="tr('console.registrations.captainVolunteerBadge')" size="sm" style="margin-top: 4px" />
              </div>
              <StatusStamp type="registration" :status="row.status" size="sm" />
            </div>
            <dl class="rv__figs">
              <div><dt>{{ tr('common.rank') }}</dt><dd class="tm-num">{{ formatNumber(row.rank) }}</dd></div>
              <div><dt>{{ tr('common.badges') }}</dt><dd class="tm-num">{{ row.badgeCount ?? 0 }}</dd></div>
              <div><dt>BWS</dt><dd class="tm-num">{{ formatDecimal(row.bwsScore) }}</dd></div>
            </dl>
            <p v-if="row.playerNote" class="rv__note">{{ row.playerNote }}</p>
            <p v-if="row.reviewNote" class="rv__note rv__note--review">{{ tr('common.reviewNotePrefix', { note: row.reviewNote }) }}</p>
            <p class="tm-xs tm-muted tm-num">{{ formatDateTime(row.createdAt) }} UTC+8</p>
            <div v-if="actionsFor(row).length" class="rv__actions rv__actions--card">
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

        <div v-if="total > PAGE_SIZE" class="rv__pager">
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

    <ReviewDialog
      v-model="dialog.open"
      type="registration"
      :subject="dialog.row ? `${dialog.row.username} · #${formatNumber(dialog.row.rank)}` : ''"
      :current-status="dialog.row?.status || ''"
      :target-status="dialog.target"
      :loading="reviewing"
      :error="reviewError"
      :warning="dialog.target === 'APPROVED' ? dialogWarning : ''"
      @confirm="confirmReview"
    />
  </div>
</template>

<style scoped>
.rv {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.rv__bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
}

.rv__bar > :first-child {
  min-width: 0;
  flex: 1 1 auto;
}

.is-busy {
  opacity: 0.65;
  transition: opacity var(--dur-1) var(--ease-out);
}

.rv__name {
  font-weight: 600;
  color: var(--text);
  overflow-wrap: anywhere;
}

a.rv__name:hover {
  color: var(--accent-text);
}

.rv__uid {
  display: block;
  font-size: 0.75rem;
  color: var(--text-muted);
}

.rv__notes {
  max-width: 240px;
}

.rv__note {
  font-size: 0.8125rem;
  color: var(--text-secondary);
  display: -webkit-box;
  -webkit-line-clamp: 2;
  line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
  overflow-wrap: anywhere;
}

.rv__note--review {
  color: var(--text-muted);
  font-style: normal;
}

.rv__row--warn td:first-child {
  box-shadow: inset 3px 0 0 var(--warning);
}

.rv__actions {
  display: inline-flex;
  flex-wrap: wrap;
  justify-content: flex-end;
  gap: 6px;
}

.rv__cards {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.rv__card {
  display: flex;
  flex-direction: column;
  gap: 10px;
  padding: 14px 16px;
}

.rv__card.rv__row--warn {
  box-shadow: inset 3px 0 0 var(--warning);
}

.rv__card-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 10px;
}

.rv__figs {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 8px;
  margin: 0;
}

.rv__figs div {
  padding: 8px 10px;
  border-radius: var(--radius-control);
  background: var(--surface-2);
}

.rv__figs dt {
  font-family: var(--font-mono);
  font-size: 0.75rem;
  color: var(--text-muted);
}

.rv__figs dd {
  margin: 2px 0 0;
  font-weight: 700;
}

.rv__actions--card {
  justify-content: flex-start;
}

.rv__pager {
  display: flex;
  justify-content: center;
  padding-top: 4px;
}
</style>
