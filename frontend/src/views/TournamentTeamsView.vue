<script setup lang="ts">
import { useRegistrationWindow } from '@/composables/useRegistrationWindow'
import type { InvitationView, MyJoinRequestView } from '@/api/types'
import type { ApiId } from '@/api'
import type { Query } from '@/api/client'
import { computed, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { teams as teamsApi } from '@/api'
import { useAsync } from '@/composables/useAsync'
import { useTournamentContext } from '@/composables/tournamentContext'
import { useIsMobile } from '@/composables/useMediaQuery'
import { useAuthStore } from '@/stores/auth'
import { confirmAction, toastError } from '@/components/console/consoleContext'
import { formatDateTime, formatNumber } from '@/utils/format'
import { JOIN_REQUEST_STATUS_KIND, joinRequestStatusLabel, tournamentStatusLabel } from '@/utils/labels'
import SectionHeading from '@/components/SectionHeading.vue'
import StatusStamp from '@/components/StatusStamp.vue'
import TmButton from '@/components/TmButton.vue'
import TmIcon from '@/components/TmIcon.vue'
import EmptyState from '@/components/EmptyState.vue'
import ErrorState from '@/components/ErrorState.vue'
import LoadingSkeleton from '@/components/LoadingSkeleton.vue'
import MyTeamPanel from '@/components/console/team-hub/MyTeamPanel.vue'
import TeamCreateForm from '@/components/console/team-hub/TeamCreateForm.vue'
import TeamDetailDrawer from '@/components/console/team-hub/TeamDetailDrawer.vue'

const { t: tr } = useI18n()
const ctx = useTournamentContext()
const auth = useAuthStore()
const route = useRoute()
const router = useRouter()
const isMobile = useIsMobile()

const t = computed(() => ctx?.detail.value || null)
const tid = computed(() => (t.value ? String(t.value.id) : String(route.params.id || '')))
const isPremade = computed(() => t.value?.format === 'TEAM_PREMADE')
const isIcpc = computed(() => t.value?.format === 'ICPC')
const usesTeams = computed(() => isPremade.value || isIcpc.value)
const isDraftFormat = computed(() => t.value?.format === 'TEAM_DRAFT')
const isSolo = computed(() => !!t.value && !usesTeams.value && !isDraftFormat.value)
const windowState = useRegistrationWindow(t)
const regOpen = computed(() => windowState.value === 'open' && !t.value?.icpcRosterLocked)
const loginTo = computed(() => ({ name: 'login', query: { redirect: route.fullPath } }))

/* ------------------------------------------------------------- my team */
const mine = useAsync((id: ApiId, signal: AbortSignal) => teamsApi.mine(id, { signal }))
const myTeam = computed(() => mine.data.value?.team || null)
const invitations = computed(() => (Array.isArray(mine.data.value?.invitations) ? mine.data.value.invitations : []))
const myRequests = computed(() => (Array.isArray(mine.data.value?.joinRequests) ? mine.data.value.joinRequests : []))

function loadMine() {
  if (t.value && usesTeams.value && auth.isAuthenticated) mine.run(t.value.id)
}

/* ------------------------------------------------------------- browser */
const PAGE_SIZE = 12
const page = ref(1)
/** 'recruiting' = public DRAFT teams looking for members; 'approved' = the published roster of teams. */
const browseView = ref('approved')
const recruitingView = computed(() => browseView.value === 'recruiting')
const browse = useAsync((id: ApiId, params: Query, signal: AbortSignal) => teamsApi.list(id, params, { signal }))
const teamList = computed(() => (Array.isArray(browse.data.value?.items) ? browse.data.value.items : []))
const total = computed(() => browse.data.value?.total ?? 0)
const search = ref('')
const filteredTeams = computed(() => {
  const q = search.value.trim().toLowerCase()
  if (!q) return teamList.value
  return teamList.value.filter((tm) =>
    [tm.name, tm.tag, tm.captainName, tm.coach?.username].some((v) => v && String(v).toLowerCase().includes(q)),
  )
})

function loadBrowse() {
  if (!t.value || !usesTeams.value) return
  const params: Query = { page: page.value, size: PAGE_SIZE }
  if (recruitingView.value) params.recruiting = true
  browse.run(t.value.id, params)
}

function setBrowseView(view: string) {
  if (browseView.value === view) return
  browseView.value = view
  search.value = ''
  if (page.value !== 1) page.value = 1 // the page watcher reloads
  else loadBrowse()
}

// Default to the recruiting list while registration is open.
watch(regOpen, (open) => { browseView.value = open ? 'recruiting' : 'approved' }, { immediate: true })

function refreshAll() {
  loadMine()
  loadBrowse()
}

watch(
  () => `${t.value?.id ?? ''}|${t.value?.format ?? ''}|${auth.isAuthenticated}|${auth.user?.osuUserId ?? ''}`,
  () => refreshAll(),
  { immediate: true },
)
watch(page, loadBrowse)

function onChanged() {
  loadMine()
  loadBrowse()
  ctx?.reload()
}

/* ------------------------------------------------------------- drawer */
const drawerOpen = ref(false)
const drawerTeamId = ref<number | null>(null)
const lookupId = ref<number | null>(null)

function openTeam(id: number) {
  if (!id) return
  drawerTeamId.value = Number(id)
  drawerOpen.value = true
  if (String(route.query.team || '') !== String(id)) {
    router.replace({ query: { ...route.query, team: String(id) } }).catch(() => {})
  }
}

watch(drawerOpen, (open) => {
  if (!open && route.query.team) {
    const q = { ...route.query }
    delete q.team
    router.replace({ query: q }).catch(() => {})
  }
})

watch(
  () => [route.query.team, usesTeams.value],
  ([team, enabled]) => {
    if (enabled && typeof team === 'string' && /^\d+$/.test(team) && !(drawerOpen.value && String(drawerTeamId.value) === team)) {
      openTeam(Number(team))
    }
  },
  { immediate: true },
)

function lookup() {
  const id = Number(lookupId.value)
  if (!Number.isInteger(id) || id <= 0) {
    ElMessage.warning(tr('team.hub.lookupInvalid'))
    return
  }
  openTeam(id)
}

/* -------------------------------------------------------- invitations */
const busy = ref('')

async function acceptInvite(inv: InvitationView) {
  const ok = await confirmAction(tr('team.hub.acceptConfirm', { name: inv.teamName }), tr('team.hub.acceptTitle'), {
    confirmText: tr('team.hub.acceptOk'),
    type: 'info',
  })
  if (!ok) return
  busy.value = `acc-${inv.memberId}`
  try {
    await teamsApi.acceptInvitation(inv.teamId, inv.memberId)
    ElMessage.success(tr('team.hub.acceptedToast', { name: inv.teamName }))
  } catch (error) {
    toastError(error, tr('team.hub.acceptFailed'))
  } finally {
    busy.value = ''
    onChanged()
  }
}

async function declineInvite(inv: InvitationView) {
  busy.value = `dec-${inv.memberId}`
  try {
    await teamsApi.declineInvitation(inv.teamId, inv.memberId)
    ElMessage.success(tr('team.hub.declinedToast'))
  } catch (error) {
    toastError(error, tr('common.operationFailed'))
  } finally {
    busy.value = ''
    loadMine()
  }
}

function onCreated() {
  onChanged()
}

async function cancelRequest(r: MyJoinRequestView) {
  const ok = await confirmAction(tr('team.hub.withdrawReqConfirm', { name: r.teamName }), tr('team.hub.withdrawReqTitle'), {
    confirmText: tr('team.hub.withdrawReqOk'),
    type: 'warning',
  })
  if (!ok) return
  busy.value = `req-${r.requestId}`
  try {
    await teamsApi.cancelJoinRequest(r.teamId, r.requestId)
    ElMessage.success(tr('team.hub.withdrawReqToast'))
  } catch (error) {
    toastError(error, tr('team.hub.withdrawReqFailed'))
  } finally {
    busy.value = ''
    loadMine()
  }
}

const minSize = computed(() => t.value?.teamMinSize ?? (isIcpc.value ? 3 : 2))
const maxSize = computed(() => t.value?.teamMaxSize ?? (isIcpc.value ? 3 : 4))
</script>

<template>
  <div v-if="t" class="th">
    <!-- SOLO / unsupported formats -->
    <template v-if="isSolo">
      <SectionHeading index="01" :eyebrow="tr('team.hub.eyebrow')" :title="tr('team.hub.title')" />
      <EmptyState icon="user" :title="tr('team.hub.soloTitle')" :description="tr('team.hub.soloDesc')">
        <TmButton variant="primary" :to="{ name: 'tournament-registration', params: { id: tid } }" icon-right="arrowRight">{{ tr('team.hub.goToReg') }}</TmButton>
      </EmptyState>
    </template>
    <template v-else-if="isDraftFormat">
      <SectionHeading index="01" :eyebrow="tr('team.hub.eyebrow')" :title="tr('team.hub.title')" />
      <EmptyState icon="users" :title="tr('team.hub.draftTitle')" :description="tr('team.hub.draftDesc')">
        <TmButton variant="primary" :to="{ name: 'tournament-draft', params: { id: tid } }" icon-right="arrowRight">{{ tr('team.hub.goToDraft') }}</TmButton>
        <TmButton variant="secondary" :to="{ name: 'tournament-registration', params: { id: tid } }">{{ tr('team.hub.goToReg') }}</TmButton>
      </EmptyState>
    </template>

    <template v-else>
      <div class="th__top">
        <div class="th__main">
          <SectionHeading
            index="01"
            :eyebrow="tr('team.hub.myTeamEyebrow')"
            :title="tr('team.hub.myTeamTitle')"
            :description="tr('team.hub.myTeamDesc', { min: minSize, max: maxSize })"
          >
            <template #actions>
              <TmButton v-if="auth.isAuthenticated" size="sm" icon-left="refresh" :loading="mine.loading.value" @click="loadMine">{{ tr('common.refresh') }}</TmButton>
            </template>
          </SectionHeading>

          <div v-if="!auth.loaded" class="panel panel--pad"><LoadingSkeleton :count="3" /></div>

          <div v-else-if="!auth.isAuthenticated" class="th__gate panel panel--pad">
            <TmIcon name="lock" :size="22" />
            <div>
              <p class="th__gate-title">{{ tr('team.hub.gateTitle') }}</p>
              <p class="tm-sm tm-muted">{{ tr('team.hub.gateDesc') }}</p>
            </div>
            <TmButton variant="primary" :to="loginTo" icon-left="login">{{ tr('nav.login') }}</TmButton>
          </div>

          <template v-else>
            <LoadingSkeleton v-if="mine.loading.value && !mine.loaded.value" variant="block" :height="200" />
            <ErrorState v-else-if="mine.error.value && !mine.loaded.value" :title="tr('team.hub.loadMineError')" :error="mine.error.value" @retry="loadMine" />
            <template v-else-if="mine.loaded.value">
              <MyTeamPanel v-if="myTeam" :team="myTeam" :tournament="t" @changed="onChanged" />
              <TeamCreateForm v-else-if="regOpen" :tournament="t" @created="onCreated" />
              <EmptyState
                v-else
                icon="clock"
                :title="t.status === 'DRAFT' ? tr('team.hub.draftPhaseTitle') : tr('team.hub.endedPhaseTitle')"
                :description="
                  t.status === 'DRAFT'
                    ? tr('team.hub.draftPhaseDesc')
                    : tr('team.hub.endedPhaseDesc', { status: tournamentStatusLabel(t.status, tr) })
                "
              >
                <TmButton variant="secondary" :to="{ name: 'tournament-roster', params: { id: tid } }">{{ tr('team.hub.viewRoster') }}</TmButton>
              </EmptyState>
            </template>
          </template>
        </div>

        <aside class="th__side">
          <section v-if="auth.isAuthenticated" class="panel panel--pad th__inbox">
            <p class="tm-eyebrow">{{ tr('team.hub.invitationsEyebrow') }} <span v-if="invitations.length" class="th__count tm-num">{{ invitations.length }}</span></p>
            <ul v-if="invitations.length" class="th__invites">
              <li v-for="inv in invitations" :key="inv.memberId" class="th__invite">
                <div>
                  <p class="th__inv-team break-anywhere">
                    <span v-if="inv.teamTag" class="th__tag tm-num">{{ inv.teamTag }}</span>{{ inv.teamName }}
                  </p>
                  <p class="tm-xs tm-muted">{{ inv.inviterName ? tr('team.hub.invitedBy', { name: inv.inviterName }) : tr('team.hub.invitedGeneric') }} · <span class="tm-num">{{ formatDateTime(inv.invitedAt) }}</span></p>
                </div>
                <div class="th__inv-actions">
                  <TmButton
                    size="sm"
                    variant="primary"
                    :disabled="!!myTeam || !regOpen || !!busy"
                    :loading="busy === `acc-${inv.memberId}`"
                    @click="acceptInvite(inv)"
                  >
                    {{ tr('team.hub.accept') }}
                  </TmButton>
                  <TmButton size="sm" variant="ghost" :disabled="!!busy" :loading="busy === `dec-${inv.memberId}`" @click="declineInvite(inv)">{{ tr('team.hub.reject') }}</TmButton>
                  <TmButton size="sm" variant="link" @click="openTeam(inv.teamId)">{{ tr('common.view') }}</TmButton>
                </div>
              </li>
            </ul>
            <p v-else class="tm-sm tm-muted">{{ tr('team.hub.noInvitesPrefix') }}<span v-if="auth.user" class="tm-num">#{{ auth.user.osuUserId }}</span>{{ tr('team.hub.noInvitesSuffix') }}</p>
            <p v-if="invitations.length && myTeam" class="tm-xs th__warn">{{ tr('team.hub.alreadyInTeamWarn') }}</p>
          </section>

          <section v-if="auth.isAuthenticated && myRequests.length" class="panel panel--pad">
            <p class="tm-eyebrow">{{ tr('team.hub.myRequestsEyebrow') }}</p>
            <ul class="th__reqs">
              <li v-for="r in myRequests" :key="r.requestId">
                <button type="button" class="th__req-team break-anywhere" @click="openTeam(r.teamId)">{{ r.teamName }}</button>
                <StatusStamp :kind="JOIN_REQUEST_STATUS_KIND[r.status] || 'neutral'" :label="joinRequestStatusLabel(r.status, tr)" size="sm" />
                <span class="tm-xs tm-muted tm-num">{{ formatDateTime(r.createdAt) }}</span>
                <TmButton
                  v-if="r.status === 'PENDING'"
                  size="sm"
                  variant="ghost"
                  :loading="busy === `req-${r.requestId}`"
                  :disabled="!!busy"
                  @click="cancelRequest(r)"
                >{{ tr('team.hub.withdraw') }}</TmButton>
              </li>
            </ul>
          </section>

          <section class="panel panel--pad">
            <p class="tm-eyebrow">{{ tr('tournament.registration.howEyebrow') }}</p>
            <ol class="th__steps">
              <li><span class="tm-num">01</span><div><strong>{{ tr('team.hub.step1Title') }}</strong><p>{{ tr('team.hub.step1Desc') }}</p></div></li>
              <li><span class="tm-num">02</span><div><strong>{{ tr('team.hub.step2Title') }}</strong><p>{{ tr('team.hub.step2Desc', { min: minSize, max: maxSize }) }}</p></div></li>
              <li><span class="tm-num">03</span><div><strong>{{ tr('team.hub.step3Title') }}</strong><p>{{ tr('team.hub.step3Desc') }}</p></div></li>
            </ol>
          </section>
        </aside>
      </div>

      <!-- Team browser -->
      <section class="th__browser">
        <SectionHeading
          index="02"
          :eyebrow="tr('team.hub.browserEyebrow')"
          :title="recruitingView ? tr('team.hub.browserRecruitingTitle') : tr('team.hub.browserApprovedTitle')"
          :description="recruitingView
            ? tr('team.hub.browserRecruitingDesc')
            : tr('team.hub.browserApprovedDesc')"
        >
          <template #actions>
            <TmButton size="sm" icon-left="refresh" :loading="browse.loading.value" @click="loadBrowse">{{ tr('common.refresh') }}</TmButton>
          </template>
        </SectionHeading>

        <div class="th__seg" role="tablist" :aria-label="tr('team.hub.browserTabsAria')">
          <button
            type="button"
            role="tab"
            :aria-selected="recruitingView"
            :class="{ 'is-active': recruitingView }"
            @click="setBrowseView('recruiting')"
          >{{ tr('team.hub.tabRecruiting') }}</button>
          <button
            type="button"
            role="tab"
            :aria-selected="!recruitingView"
            :class="{ 'is-active': !recruitingView }"
            @click="setBrowseView('approved')"
          >{{ tr('team.hub.tabApproved') }}</button>
        </div>

        <div class="th__tools">
          <el-input v-model="search" clearable :placeholder="tr('team.hub.searchPlaceholder')" class="th__search">
            <template #prefix><TmIcon name="search" :size="15" /></template>
          </el-input>
          <form class="th__lookup" @submit.prevent="lookup">
            <el-input-number v-model="lookupId" :min="1" :step="1" step-strictly :controls="false" :placeholder="tr('team.hub.teamIdPlaceholder')" class="th__lookup-input" />
            <TmButton type="submit" size="md" variant="secondary" icon-right="arrowRight">{{ tr('team.hub.viewTeam') }}</TmButton>
          </form>
        </div>

        <LoadingSkeleton v-if="browse.loading.value && !browse.loaded.value" variant="cards" :count="isMobile ? 2 : 3" />
        <ErrorState v-else-if="browse.error.value" :title="tr('team.hub.loadBrowseError')" :error="browse.error.value" @retry="loadBrowse" />
        <EmptyState
          v-else-if="!filteredTeams.length"
          icon="users"
          :title="search ? tr('team.hub.emptySearchTitle') : (recruitingView ? tr('team.hub.emptyRecruitingTitle') : tr('team.hub.emptyApprovedTitle'))"
          :description="search ? tr('team.hub.emptySearchDesc') : (recruitingView ? tr('team.hub.emptyRecruitingDesc') : tr('team.hub.emptyApprovedDesc'))"
        />
        <ul v-else class="th__grid" :class="{ 'is-busy': browse.loading.value }">
          <li v-for="tm in filteredTeams" :key="tm.id">
            <button type="button" class="th__card panel" @click="openTeam(tm.id)">
              <span class="th__card-top">
                <span class="th__card-tag tm-num">{{ tm.tag || '—' }}</span>
                <span class="th__card-size tm-num" :class="{ 'is-full': recruitingView && (tm.memberCount ?? 0) >= maxSize }">
                  {{ recruitingView && (tm.memberCount ?? 0) >= maxSize ? tr('team.hub.full') : `${tm.memberCount ?? 0}/${maxSize}` }}
                </span>
              </span>
              <span class="th__card-name break-anywhere">{{ tm.name }}</span>
              <span class="tm-xs tm-muted">{{ tr('team.hub.captainName', { name: tm.captainName || '—' }) }}</span>
              <span v-if="tm.coach" class="tm-xs tm-muted th__card-coach">
                {{ tr('common.coach') }}: <strong>{{ tm.coach.username }}</strong>
              </span>
              <span v-if="tm.description" class="th__card-desc">{{ tm.description }}</span>
              <span class="th__card-foot">
                <StatusStamp type="team" :status="tm.status" size="sm" />
                <TmIcon name="arrowRight" :size="15" />
              </span>
            </button>
          </li>
        </ul>
        <div v-if="total > PAGE_SIZE" class="th__pager">
          <el-pagination v-model:current-page="page" :page-size="PAGE_SIZE" :total="total" layout="prev, pager, next" background :pager-count="isMobile ? 5 : 7" />
        </div>
        <p v-if="total" class="tm-xs tm-muted th__total">
          {{ recruitingView ? tr('team.hub.totalRecruiting', { count: formatNumber(total) }) : tr('team.hub.totalApproved', { count: formatNumber(total) }) }}
        </p>
      </section>
    </template>

    <TeamDetailDrawer
      v-if="usesTeams"
      v-model="drawerOpen"
      :team-id="drawerTeamId"
      :tournament="t"
      :authenticated="auth.isAuthenticated"
      :has-team="!!myTeam"
      :my-requests="myRequests"
      :login-to="loginTo"
      @changed="onChanged"
    />
  </div>
</template>

<style scoped>
.th {
  display: flex;
  flex-direction: column;
  gap: 36px;
}

.th__top {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 340px;
  gap: 24px;
  align-items: start;
}

.th__main {
  display: flex;
  flex-direction: column;
  gap: 16px;
  min-width: 0;
}

.th__gate {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 16px;
}

.th__gate > div {
  flex: 1 1 200px;
}

.th__gate-title {
  font-weight: 700;
}

.th__side {
  display: flex;
  flex-direction: column;
  gap: 16px;
  min-width: 0;
}

.th__count {
  display: inline-grid;
  place-items: center;
  min-width: 18px;
  height: 18px;
  margin-left: 6px;
  padding: 0 4px;
  border-radius: 9px;
  background: var(--signal);
  color: var(--text-on-signal);
}

.th__invites {
  display: flex;
  flex-direction: column;
  gap: 10px;
  margin-top: 10px;
}

.th__invite {
  display: flex;
  flex-direction: column;
  gap: 8px;
  padding: 10px 12px;
  border-radius: var(--radius-control);
  background: var(--surface-2);
  border: 1px solid var(--border);
}

.th__inv-team {
  font-weight: 700;
}

.th__tag {
  margin-right: 6px;
  padding: 1px 6px;
  border-radius: var(--radius-stamp);
  background: var(--surface-inverse);
  color: var(--text-inverse);
  font-size: 0.75rem;
}

.th__inv-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.th__inbox > p.tm-sm {
  margin-top: 8px;
}

.th__warn {
  margin-top: 8px;
  color: var(--warning-text);
}

.th__reqs {
  display: flex;
  flex-direction: column;
  gap: 8px;
  margin-top: 10px;
}

.th__reqs li {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px 10px;
}

.th__req-team {
  padding: 0;
  border: 0;
  background: none;
  color: var(--accent-text);
  font-weight: 600;
  text-align: left;
}

.th__req-team:hover {
  text-decoration: underline;
}

.th__steps {
  display: flex;
  flex-direction: column;
  gap: 14px;
  margin-top: 12px;
}

.th__steps li {
  display: grid;
  grid-template-columns: 28px 1fr;
  gap: 10px;
}

.th__steps .tm-num {
  font-weight: 700;
  color: var(--accent-text);
}

.th__steps p {
  font-size: 0.8125rem;
  color: var(--text-muted);
}

.th__seg {
  display: inline-flex;
  align-self: flex-start;
  padding: 3px;
  gap: 2px;
  border: 1px solid var(--border-strong);
  border-radius: var(--radius-control, 6px);
  background: var(--surface);
}

.th__seg button {
  min-height: 32px;
  padding: 0 14px;
  border: 0;
  border-radius: 4px;
  background: transparent;
  color: var(--text-secondary);
  font: inherit;
  font-size: 0.875rem;
  font-weight: 600;
  cursor: pointer;
}

.th__seg button.is-active {
  background: var(--surface-inverse);
  color: var(--text-inverse);
}

.th__seg button:focus-visible {
  outline: 2px solid var(--focus);
  outline-offset: 2px;
}

.th__card-size.is-full {
  color: var(--warning-text, var(--text-muted));
}

.th__browser {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.th__tools {
  display: flex;
  flex-wrap: wrap;
  gap: 10px 16px;
  justify-content: space-between;
}

.th__search {
  flex: 1 1 260px;
  max-width: 420px;
}

.th__lookup {
  display: flex;
  gap: 8px;
}

.th__lookup-input {
  width: 140px;
}

.th__grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(240px, 1fr));
  gap: 12px;
}

.is-busy {
  opacity: 0.65;
}

.th__card {
  width: 100%;
  height: 100%;
  display: flex;
  flex-direction: column;
  gap: 6px;
  padding: 16px;
  text-align: left;
  color: var(--text);
  font: inherit;
  cursor: pointer;
  clip-path: polygon(0 0, calc(100% - var(--chamfer)) 0, 100% var(--chamfer), 100% 100%, 0 100%);
  transition: transform var(--dur-1) var(--ease-out), border-color var(--dur-1) var(--ease-out);
}

.th__card:hover {
  transform: translateY(-2px);
  border-color: var(--accent-border);
}

.th__card:focus-visible {
  outline: none;
  box-shadow: inset 0 0 0 2px var(--focus);
}

.th__card-top {
  display: flex;
  justify-content: space-between;
  align-items: center;
}

.th__card-tag {
  padding: 2px 8px;
  border-radius: var(--radius-stamp);
  background: var(--surface-inverse);
  color: var(--text-inverse);
  font-size: 0.75rem;
  font-weight: 700;
}

.th__card-size {
  font-size: 0.8125rem;
  color: var(--text-muted);
}

.th__card-name {
  font-size: 1.0625rem;
  font-weight: 700;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}

.th__card-desc {
  font-size: 0.8125rem;
  color: var(--text-secondary);
  display: -webkit-box;
  -webkit-line-clamp: 2;
  line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
  overflow-wrap: anywhere;
}

.th__card-foot {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-top: auto;
  padding-top: 8px;
  color: var(--accent-text);
}

.th__pager {
  display: flex;
  justify-content: center;
}

.th__total {
  text-align: center;
}

@media (max-width: 1023px) {
  .th__top {
    grid-template-columns: minmax(0, 1fr);
  }
}

@media (max-width: 560px) {
  .th__lookup {
    width: 100%;
  }

  .th__lookup-input {
    flex: 1;
    width: auto;
  }

  .th__search {
    max-width: none;
  }
}
</style>
