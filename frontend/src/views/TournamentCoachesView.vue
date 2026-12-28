<script setup lang="ts">
import { useRegistrationWindow } from '@/composables/useRegistrationWindow'
import type { ApiId } from '@/api'
import type { CoachProposalView, CoachRegistrationView, TeamSummary } from '@/api/types'
import { computed, reactive, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRoute } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { coaches as coachesApi, teams as teamsApi, errorMessage, toApiError } from '@/api'
import { useAsync } from '@/composables/useAsync'
import { useTournamentContext } from '@/composables/tournamentContext'
import { useIsMobile } from '@/composables/useMediaQuery'
import { useAuthStore } from '@/stores/auth'
import { confirmAction, toastError } from '@/components/console/consoleContext'
import { formatDateTime, formatNumber } from '@/utils/format'
import { JOIN_REQUEST_STATUS_KIND, OSU_USER_URL, joinRequestStatusLabel } from '@/utils/labels'
import SectionHeading from '@/components/SectionHeading.vue'
import StatusStamp from '@/components/StatusStamp.vue'
import TmButton from '@/components/TmButton.vue'
import TmIcon from '@/components/TmIcon.vue'
import UserAvatar from '@/components/UserAvatar.vue'
import EmptyState from '@/components/EmptyState.vue'
import ErrorState from '@/components/ErrorState.vue'
import LoadingSkeleton from '@/components/LoadingSkeleton.vue'
import Countdown from '@/components/Countdown.vue'

const { t: tr } = useI18n()
const ctx = useTournamentContext()
const auth = useAuthStore()
const route = useRoute()
const isMobile = useIsMobile()

const t = computed(() => ctx?.detail.value || null)
const tid = computed(() => (t.value ? String(t.value.id) : String(route.params.id || '')))
const coachEnabled = computed(() => !!t.value?.coachEnabled)
const isPremade = computed(() => t.value?.format === 'TEAM_PREMADE')
const isDraftFormat = computed(() => t.value?.format === 'TEAM_DRAFT')
const windowState = useRegistrationWindow(t)
const isOpen = computed(() => t.value?.status === 'REGISTRATION' && windowState.value === 'open')
const regStage = computed(() => t.value?.status === 'REGISTRATION')
const EDITABLE_TEAM_STATUSES = ['DRAFT', 'PENDING', 'WAITLISTED', 'REJECTED']
const ACTIVE_REG_STATUSES = ['PENDING', 'APPROVED', 'WAITLISTED']
const PAGE_SIZE = 20

const loginTo = computed(() => ({ name: 'login', query: { redirect: route.fullPath } }))

/* ------------------------------------------------------------------- mine */
const mine = useAsync((id: ApiId, signal: AbortSignal) => coachesApi.mine(id, { signal }))
const myReg = computed(() => mine.data.value?.registration || null)
const assignedTeam = computed(() => mine.data.value?.assignedTeam || null)
const incomingInvites = computed(() =>
  Array.isArray(mine.data.value?.incomingInvites) ? mine.data.value.incomingInvites : [],
)
const outgoingApps = computed(() =>
  Array.isArray(mine.data.value?.outgoingApplications) ? mine.data.value.outgoingApplications : [],
)

const hasActive = computed(() => !!myReg.value && ACTIVE_REG_STATUSES.includes(myReg.value.status))
const isApprovedCoach = computed(() => myReg.value?.status === 'APPROVED')
const canWithdraw = computed(
  () =>
    hasActive.value &&
    ['REGISTRATION', 'QUALIFIERS'].includes(t.value?.status ?? '') &&
    !assignedTeam.value,
)
const canUnbind = computed(
  () =>
    isPremade.value &&
    regStage.value &&
    !!assignedTeam.value &&
    EDITABLE_TEAM_STATUSES.includes(assignedTeam.value.status),
)
const showForm = computed(() => auth.isAuthenticated && isOpen.value && !hasActive.value && mine.loaded.value)

/* ---------------------------------------------------- captain's own team */
const myTeamReq = useAsync((id: ApiId, signal: AbortSignal) => teamsApi.mine(id, { signal }))
const myTeam = computed(() => myTeamReq.data.value?.team || null)
const canCaptainInvite = computed(() => {
  const tm = myTeam.value
  if (!isPremade.value || !regStage.value || !tm) return false
  const isCaptain = tm.myRole === 'CAPTAIN' || (auth.user?.osuUserId != null && tm.captainOsuUserId === auth.user.osuUserId)
  return isCaptain && EDITABLE_TEAM_STATUSES.includes(tm.status) && !tm.coach
})

/* ------------------------------------------- recruiting coachless teams */
const recruitingTeamsReq = useAsync((id: ApiId, signal: AbortSignal) =>
  teamsApi.list(id, { recruiting: true, page: 1, size: 50 }, { signal }),
)
const recruitingTeams = computed(() => {
  const list = Array.isArray(recruitingTeamsReq.data.value?.items) ? recruitingTeamsReq.data.value.items : []
  return list.filter((tm) => !tm.coach)
})
const pendingAppliedTeamIds = computed(() => {
  const set = new Set<number>()
  for (const p of outgoingApps.value) {
    if (p.status === 'PENDING') set.add(p.teamId)
  }
  return set
})
const showRecruitingBrowser = computed(
  () => auth.isAuthenticated && isPremade.value && isApprovedCoach.value && !assignedTeam.value && regStage.value,
)

/* ------------------------------------------------------------ public pool */
const page = ref(1)
const pool = useAsync((id: ApiId, p: number, signal: AbortSignal) =>
  coachesApi.list(id, { page: p, size: PAGE_SIZE }, { signal }),
)
const poolRows = computed(() => (Array.isArray(pool.data.value?.items) ? pool.data.value.items : []))
const poolTotal = computed(() => pool.data.value?.total ?? 0)

function loadMine() {
  if (t.value && coachEnabled.value && auth.isAuthenticated) {
    mine.run(t.value.id)
    if (isPremade.value) myTeamReq.run(t.value.id)
  }
}

function loadPool() {
  if (t.value && coachEnabled.value) {
    pool.run(t.value.id, page.value)
  }
}

function loadRecruiting() {
  if (t.value && showRecruitingBrowser.value) {
    recruitingTeamsReq.run(t.value.id)
  }
}

function refreshAll() {
  loadMine()
  loadPool()
}

watch(
  () => `${t.value?.id ?? ''}|${coachEnabled.value}|${isPremade.value}|${auth.isAuthenticated}|${auth.user?.osuUserId ?? ''}`,
  () => refreshAll(),
  { immediate: true },
)
watch(page, loadPool)
watch(showRecruitingBrowser, (show) => {
  if (show) loadRecruiting()
}, { immediate: true })

/* ------------------------------------------------------------ registration */
const form = reactive({ note: '' })
const fieldErrors = ref<Record<string, string>>({})
const submitError = ref('')
const submitting = ref(false)
const withdrawing = ref(false)
const unbinding = ref(false)

async function submitRegister() {
  if (!t.value) return
  fieldErrors.value = {}
  submitError.value = ''
  if (form.note.length > 500) {
    fieldErrors.value = { note: tr('tournament.registration.noteMax') }
    return
  }
  submitting.value = true
  try {
    await coachesApi.register(t.value.id, { note: form.note.trim() || null })
    ElMessage.success(tr('coach.registerSuccess'))
    form.note = ''
    await Promise.all([mine.run(t.value.id), pool.run(t.value.id, page.value)])
    ctx?.reload()
  } catch (error) {
    const err = toApiError(error)
    fieldErrors.value = err.fieldErrors
    submitError.value = errorMessage(err)
    if (err.status === 409) loadMine()
  } finally {
    submitting.value = false
  }
}

async function withdraw() {
  if (!t.value) return
  try {
    await ElMessageBox.confirm(tr('coach.withdrawConfirm'), tr('coach.withdrawTitle'), {
      confirmButtonText: tr('common.confirm'),
      cancelButtonText: tr('common.cancel'),
      type: 'warning',
    })
  } catch {
    return
  }
  withdrawing.value = true
  try {
    await coachesApi.withdrawMine(t.value.id)
    ElMessage.success(tr('coach.withdrawSuccess'))
    await Promise.all([mine.run(t.value.id), pool.run(t.value.id, page.value)])
    ctx?.reload()
  } catch (error) {
    toastError(error)
  } finally {
    withdrawing.value = false
  }
}

async function unbindMine() {
  if (!assignedTeam.value) return
  const ok = await confirmAction(tr('coach.unbindConfirm'), tr('coach.unbindTitle'), {
    confirmText: tr('coach.unbindBtn'),
    type: 'warning',
  })
  if (!ok) return
  unbinding.value = true
  try {
    await coachesApi.unbindFromTeam(assignedTeam.value.teamId)
    ElMessage.success(tr('coach.unbindSuccess'))
    refreshAll()
    ctx?.reload()
  } catch (error) {
    toastError(error)
  } finally {
    unbinding.value = false
  }
}

/* --------------------------------------------------------------- proposals */
const actingProposalId = ref<number | null>(null)

async function decideInvite(p: CoachProposalView, decision: 'APPROVE' | 'REJECT') {
  actingProposalId.value = p.id
  try {
    await coachesApi.decideProposal(p.teamId, p.id, { decision })
    ElMessage.success(decision === 'APPROVE' ? tr('coach.proposalApproved') : tr('coach.proposalRejected'))
    refreshAll()
    ctx?.reload()
  } catch (error) {
    toastError(error)
  } finally {
    actingProposalId.value = null
  }
}

async function cancelApp(p: CoachProposalView) {
  actingProposalId.value = p.id
  try {
    await coachesApi.cancelProposal(p.teamId, p.id)
    ElMessage.success(tr('coach.proposalCancelled'))
    loadMine()
  } catch (error) {
    toastError(error)
  } finally {
    actingProposalId.value = null
  }
}

/* ------------------------------------------------------------ apply dialog */
const applyDialog = reactive<{ open: boolean; team: TeamSummary | null; message: string; loading: boolean; error: string }>({
  open: false,
  team: null,
  message: '',
  loading: false,
  error: '',
})

function openApply(team: TeamSummary) {
  applyDialog.team = team
  applyDialog.message = ''
  applyDialog.error = ''
  applyDialog.open = true
}

async function submitApply() {
  if (!applyDialog.team) return
  applyDialog.loading = true
  applyDialog.error = ''
  try {
    await coachesApi.applyToTeam(applyDialog.team.id, { message: applyDialog.message.trim() || null })
    ElMessage.success(tr('coach.applySuccess'))
    applyDialog.open = false
    loadMine()
    loadRecruiting()
  } catch (error) {
    applyDialog.error = errorMessage(error)
  } finally {
    applyDialog.loading = false
  }
}

/* ----------------------------------------------------------- invite dialog */
const inviteDialog = reactive<{ open: boolean; coach: CoachRegistrationView | null; message: string; loading: boolean; error: string }>({
  open: false,
  coach: null,
  message: '',
  loading: false,
  error: '',
})

function openInvite(coach: CoachRegistrationView) {
  inviteDialog.coach = coach
  inviteDialog.message = ''
  inviteDialog.error = ''
  inviteDialog.open = true
}

async function submitInvite() {
  if (!inviteDialog.coach || !myTeam.value) return
  inviteDialog.loading = true
  inviteDialog.error = ''
  try {
    await coachesApi.inviteToTeam(myTeam.value.id, {
      coachRegistrationId: inviteDialog.coach.id,
      message: inviteDialog.message.trim() || null,
    })
    ElMessage.success(tr('coach.inviteSuccess'))
    inviteDialog.open = false
    loadPool()
  } catch (error) {
    inviteDialog.error = errorMessage(error)
  } finally {
    inviteDialog.loading = false
  }
}

const statusCopy = computed<Record<string, string>>(() => ({
  PENDING: tr('coach.statusPending'),
  APPROVED: tr('coach.statusApproved'),
  WAITLISTED: tr('coach.statusWaitlisted'),
  REJECTED: tr('coach.statusRejected'),
  WITHDRAWN: tr('coach.statusWithdrawn'),
}))

function formatTeamLabel(name: string | null | undefined, tag: string | null | undefined) {
  if (!name) return ''
  return tag ? `${name} [${tag}]` : name
}
</script>

<template>
  <div v-if="t" class="co">
    <EmptyState
      v-if="!coachEnabled"
      icon="ban"
      :title="tr('coach.disabledTitle')"
      :description="tr('coach.disabledDesc')"
    >
      <TmButton variant="primary" :to="{ name: 'tournament-overview', params: { id: tid } }" icon-left="arrowLeft">
        {{ tr('coach.goToOverview') }}
      </TmButton>
    </EmptyState>

    <template v-else>
      <!-- Section 01: My coach status & registration -->
      <div class="co__top">
      <section class="co__section co__main">
        <SectionHeading
          index="01"
          :eyebrow="tr('coach.registerEyebrow')"
          :title="tr('coach.registerTitle')"
          :description="tr('coach.desc')"
        />

        <div v-if="!auth.loaded" class="panel panel--pad"><LoadingSkeleton :count="3" /></div>

        <div v-else-if="!auth.isAuthenticated" class="co__gate panel panel--pad">
          <TmIcon name="lock" :size="22" />
          <div>
            <p class="co__gate-title">{{ tr('coach.gateTitle') }}</p>
            <p class="tm-sm tm-muted">{{ tr('coach.gateDesc') }}</p>
          </div>
          <TmButton variant="primary" :to="loginTo" icon-left="login">{{ tr('nav.login') }}</TmButton>
        </div>

        <template v-else>
          <LoadingSkeleton v-if="mine.loading.value && !mine.loaded.value" variant="block" :height="140" />
          <ErrorState v-else-if="mine.error.value" :title="tr('coach.title')" :error="mine.error.value" @retry="loadMine" />

          <template v-else>
            <!-- Existing registration status card -->
            <section v-if="myReg" class="co__status panel" :class="`is-${myReg.status.toLowerCase()}`">
              <div class="co__status-head">
                <UserAvatar :url="auth.user?.avatarUrl || ''" :name="myReg.username" :size="40" />
                <div class="co__who">
                  <p class="co__name">{{ myReg.username }}</p>
                  <p class="tm-xs tm-muted tm-num">osu! #{{ myReg.osuUserId }}</p>
                </div>
                <StatusStamp kind="accent" :label="tr('coach.roleBadge')" size="sm" />
                <StatusStamp type="registration" :status="myReg.status" size="lg" />
              </div>
              <p class="co__status-text">{{ statusCopy[myReg.status] || '' }}</p>
              <dl class="co__figs">
                <div>
                  <dt>{{ tr('common.rank') }}</dt>
                  <dd class="tm-num">{{ myReg.rank != null ? `#${formatNumber(myReg.rank)}` : '—' }}</dd>
                </div>
                <div>
                  <dt>{{ tr('coach.colTeam') }}</dt>
                  <dd>{{ assignedTeam ? formatTeamLabel(assignedTeam.teamName, assignedTeam.teamTag) : tr('coach.unbound') }}</dd>
                </div>
                <div>
                  <dt>{{ tr('tournament.registration.submittedAt') }}</dt>
                  <dd class="tm-num">{{ formatDateTime(myReg.createdAt) }} UTC+8</dd>
                </div>
              </dl>
              <p v-if="myReg.coachNote" class="co__note">
                <span class="tm-eyebrow">{{ tr('coach.colNote') }}</span>
                {{ myReg.coachNote }}
              </p>
              <p v-if="myReg.reviewNote" class="co__note co__note--review">
                <span class="tm-eyebrow">{{ tr('common.reviewNote') }}</span>
                {{ myReg.reviewNote }}
              </p>
              <div v-if="canWithdraw || (isDraftFormat && isApprovedCoach)" class="co__actions">
                <TmButton
                  v-if="isDraftFormat && isApprovedCoach"
                  variant="primary"
                  :to="{ name: 'tournament-draft', params: { id: tid } }"
                  icon-right="arrowRight"
                >
                  {{ tr('tournament.registration.goToDraft') }}
                </TmButton>
                <TmButton v-if="canWithdraw" variant="danger" :loading="withdrawing" @click="withdraw">
                  {{ tr('coach.withdrawBtn') }}
                </TmButton>
              </div>
            </section>

            <!-- Registration / re-apply form -->
            <section v-if="showForm" class="panel panel--pad co__form">
              <p class="tm-eyebrow">{{ tr('coach.eyebrow') }}</p>
              <el-form label-position="top" @submit.prevent="submitRegister">
                <el-form-item :label="tr('coach.registerNoteLabel')" :error="fieldErrors.note">
                  <el-input
                    v-model="form.note"
                    type="textarea"
                    :rows="3"
                    maxlength="500"
                    show-word-limit
                    :placeholder="tr('coach.registerNotePlaceholder')"
                  />
                </el-form-item>
                <el-alert v-if="submitError" type="error" :title="submitError" :closable="false" show-icon class="co__err" />
                <TmButton type="submit" variant="primary" size="lg" :loading="submitting" icon-right="arrowRight">
                  {{ myReg ? tr('coach.registerResubmit') : tr('coach.registerSubmit') }}
                </TmButton>
              </el-form>
            </section>

            <p v-else-if="!hasActive && mine.loaded.value && !isOpen" class="panel panel--pad tm-sm tm-muted">
              {{ tr('tournament.registration.closedCutoffTitle') }}
            </p>

            <!-- Approved coach in TEAM_PREMADE: bound team, proposals, recruiting browser -->
            <template v-if="isPremade && isApprovedCoach">
              <!-- Bound team card -->
              <section v-if="assignedTeam" class="panel panel--pad co__bound">
                <div class="co__bound-head">
                  <div>
                    <p class="tm-eyebrow">{{ tr('coach.boundTeam') }}</p>
                    <p class="co__bound-name">{{ formatTeamLabel(assignedTeam.teamName, assignedTeam.teamTag) }}</p>
                  </div>
                  <div class="co__bound-right">
                    <StatusStamp type="team" :status="assignedTeam.status" size="sm" />
                    <TmButton v-if="canUnbind" variant="danger" size="sm" :loading="unbinding" @click="unbindMine">
                      {{ tr('coach.unbindBtn') }}
                    </TmButton>
                  </div>
                </div>
              </section>

              <!-- Incoming invites & outgoing applications -->
              <div v-if="incomingInvites.length || outgoingApps.length" class="co__proposals">
                <section v-if="incomingInvites.length" class="panel panel--pad co__prop-card">
                  <p class="tm-eyebrow">{{ tr('coach.incomingInvitesEyebrow') }}</p>
                  <ul class="co__prop-list">
                    <li v-for="p in incomingInvites" :key="p.id" class="co__prop-item">
                      <div class="co__prop-main">
                        <div class="co__prop-top">
                          <strong>{{ formatTeamLabel(p.teamName, p.teamTag) }}</strong>
                          <StatusStamp
                            :kind="JOIN_REQUEST_STATUS_KIND[p.status] || 'neutral'"
                            :label="joinRequestStatusLabel(p.status, tr)"
                            size="sm"
                          />
                        </div>
                        <p v-if="p.message" class="tm-sm tm-secondary break-anywhere">{{ p.message }}</p>
                        <span class="tm-xs tm-muted tm-num">{{ formatDateTime(p.createdAt) }} UTC+8</span>
                      </div>
                      <div v-if="p.status === 'PENDING' && !assignedTeam && regStage" class="co__prop-actions">
                        <TmButton
                          variant="primary"
                          size="sm"
                          :loading="actingProposalId === p.id"
                          @click="decideInvite(p, 'APPROVE')"
                        >
                          {{ tr('coach.approveBtn') }}
                        </TmButton>
                        <TmButton
                          variant="danger"
                          size="sm"
                          :loading="actingProposalId === p.id"
                          @click="decideInvite(p, 'REJECT')"
                        >
                          {{ tr('coach.rejectBtn') }}
                        </TmButton>
                      </div>
                    </li>
                  </ul>
                </section>

                <section v-if="outgoingApps.length" class="panel panel--pad co__prop-card">
                  <p class="tm-eyebrow">{{ tr('coach.outgoingAppsEyebrow') }}</p>
                  <ul class="co__prop-list">
                    <li v-for="p in outgoingApps" :key="p.id" class="co__prop-item">
                      <div class="co__prop-main">
                        <div class="co__prop-top">
                          <strong>{{ formatTeamLabel(p.teamName, p.teamTag) }}</strong>
                          <StatusStamp
                            :kind="JOIN_REQUEST_STATUS_KIND[p.status] || 'neutral'"
                            :label="joinRequestStatusLabel(p.status, tr)"
                            size="sm"
                          />
                        </div>
                        <p v-if="p.message" class="tm-sm tm-secondary break-anywhere">{{ p.message }}</p>
                        <span class="tm-xs tm-muted tm-num">{{ formatDateTime(p.createdAt) }} UTC+8</span>
                      </div>
                      <div v-if="p.status === 'PENDING'" class="co__prop-actions">
                        <TmButton
                          variant="ghost"
                          size="sm"
                          :loading="actingProposalId === p.id"
                          @click="cancelApp(p)"
                        >
                          {{ tr('coach.cancelBtn') }}
                        </TmButton>
                      </div>
                    </li>
                  </ul>
                </section>
              </div>

              <!-- Recruiting coachless team browser -->
              <section v-if="showRecruitingBrowser" class="panel panel--pad co__browse">
                <div class="co__browse-head">
                  <div>
                    <p class="tm-eyebrow">{{ tr('coach.browseTeamsEyebrow') }}</p>
                    <h3 class="tm-h3">{{ tr('coach.browseTeamsTitle') }}</h3>
                  </div>
                  <TmButton size="sm" variant="ghost" icon-left="refresh" :loading="recruitingTeamsReq.loading.value" @click="loadRecruiting">
                    {{ tr('common.refresh') }}
                  </TmButton>
                </div>
                <LoadingSkeleton v-if="recruitingTeamsReq.loading.value && !recruitingTeamsReq.loaded.value" variant="lines" :count="3" />
                <ErrorState v-else-if="recruitingTeamsReq.error.value" compact :title="tr('coach.browseTeamsTitle')" :error="recruitingTeamsReq.error.value" @retry="loadRecruiting" />
                <EmptyState v-else-if="!recruitingTeams.length" compact icon="users" :title="tr('coach.browseTeamsEmpty')" />
                <ul v-else class="co__team-grid">
                  <li v-for="tm in recruitingTeams" :key="tm.id" class="co__team-card">
                    <div class="co__team-top">
                      <span class="co__team-name">{{ formatTeamLabel(tm.name, tm.tag) }}</span>
                      <StatusStamp type="team" :status="tm.status" size="sm" />
                    </div>
                    <p class="tm-xs tm-muted">
                      {{ tm.captainName }} · <span class="tm-num">{{ tm.memberCount }}</span> {{ tr('common.playersCount') }}
                    </p>
                    <TmButton
                      size="sm"
                      :variant="pendingAppliedTeamIds.has(tm.id) ? 'ghost' : 'secondary'"
                      :disabled="pendingAppliedTeamIds.has(tm.id)"
                      @click="openApply(tm)"
                    >
                      {{ pendingAppliedTeamIds.has(tm.id) ? joinRequestStatusLabel('PENDING', tr) : tr('coach.applyBtn') }}
                    </TmButton>
                  </li>
                </ul>
              </section>
            </template>
          </template>
        </template>
      </section>

      <aside class="co__side">
        <section class="panel panel--pad">
          <p class="tm-eyebrow">{{ tr('coach.howEyebrow') }}</p>
          <ol v-if="isDraftFormat" class="co__steps">
            <li><span class="tm-num">01</span><div><strong>{{ tr('coach.draftStep1Title') }}</strong><p>{{ tr('coach.draftStep1Desc') }}</p></div></li>
            <li><span class="tm-num">02</span><div><strong>{{ tr('coach.draftStep2Title') }}</strong><p>{{ tr('coach.draftStep2Desc') }}</p></div></li>
            <li><span class="tm-num">03</span><div><strong>{{ tr('coach.draftStep3Title') }}</strong><p>{{ tr('coach.draftStep3Desc') }}</p></div></li>
          </ol>
          <ol v-else class="co__steps">
            <li><span class="tm-num">01</span><div><strong>{{ tr('coach.premadeStep1Title') }}</strong><p>{{ tr('coach.premadeStep1Desc') }}</p></div></li>
            <li><span class="tm-num">02</span><div><strong>{{ tr('coach.premadeStep2Title') }}</strong><p>{{ tr('coach.premadeStep2Desc') }}</p></div></li>
            <li><span class="tm-num">03</span><div><strong>{{ tr('coach.premadeStep3Title') }}</strong><p>{{ tr('coach.premadeStep3Desc') }}</p></div></li>
          </ol>
        </section>

        <section class="panel panel--pad co__rules">
          <div class="co__rules-head">
            <TmIcon name="info" :size="18" class="co__rules-icon" />
            <p class="tm-eyebrow">{{ tr('coach.rulesEyebrow') }}</p>
          </div>
          <p class="tm-sm tm-secondary">{{ tr('coach.rulesDesc') }}</p>
          <TmButton
            variant="secondary"
            size="sm"
            block
            :to="{ name: isPremade ? 'tournament-teams' : 'tournament-registration', params: { id: tid } }"
            icon-right="arrowRight"
          >
            {{ isPremade ? tr('tournament.registration.goToTeams') : tr('team.hub.goToReg') }}
          </TmButton>
        </section>

        <section v-if="t.registrationOpensAt || t.registrationClosesAt" class="panel panel--pad co__window">
          <p class="tm-eyebrow">{{ tr('tournament.registration.windowEyebrow') }}</p>
          <p class="tm-num">{{ t.registrationOpensAt ? `${formatDateTime(t.registrationOpensAt)} UTC+8` : tr('tournament.registration.windowImmediate') }}</p>
          <p class="tm-num">→ {{ t.registrationClosesAt ? `${formatDateTime(t.registrationClosesAt)} UTC+8` : tr('tournament.registration.windowRegEnd') }}</p>
          <Countdown v-if="isOpen && t.registrationClosesAt" :target="t.registrationClosesAt" :label="tr('tournament.registration.countdownClose')" :show-absolute="false" />
        </section>
      </aside>
      </div>

      <!-- Section 02: Public approved coach pool -->
      <section class="co__section">
        <SectionHeading
          index="02"
          :eyebrow="tr('coach.poolEyebrow')"
          :title="tr('coach.poolTitle')"
        >
          <template #actions>
            <span class="tm-xs tm-muted tm-num">{{ tr('coach.poolCount', { count: formatNumber(poolTotal) }) }}</span>
            <TmButton size="sm" icon-left="refresh" :loading="pool.loading.value" @click="loadPool">{{ tr('common.refresh') }}</TmButton>
          </template>
        </SectionHeading>

        <LoadingSkeleton v-if="pool.loading.value && !pool.loaded.value" variant="table" :count="5" />
        <ErrorState v-else-if="pool.error.value" :title="tr('coach.poolTitle')" :error="pool.error.value" @retry="loadPool" />
        <EmptyState v-else-if="!poolRows.length" icon="users" :title="tr('coach.poolEmpty')" />

        <template v-else>
          <div v-if="!isMobile" class="panel data-table-wrap" :class="{ 'is-busy': pool.loading.value }">
            <table class="tm-table">
              <thead>
                <tr>
                  <th>{{ tr('coach.colCoach') }}</th>
                  <th class="align-right">{{ tr('common.rank') }}</th>
                  <th>{{ tr('coach.colNote') }}</th>
                  <th>{{ tr('coach.colTeam') }}</th>
                  <th v-if="canCaptainInvite" class="align-right">{{ tr('coach.colAction') }}</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="row in poolRows" :key="row.id">
                  <td>
                    <div class="co__coach-cell">
                      <UserAvatar :name="row.username" :size="30" />
                      <div class="co__coach-meta">
                        <a
                          v-if="OSU_USER_URL(row.osuUserId)"
                          :href="OSU_USER_URL(row.osuUserId) ?? undefined"
                          target="_blank"
                          rel="noopener noreferrer"
                          class="co__link"
                        >
                          {{ row.username }}
                        </a>
                        <span v-else class="co__link">{{ row.username }}</span>
                        <span class="tm-xs tm-muted tm-num">#{{ row.osuUserId }}</span>
                      </div>
                    </div>
                  </td>
                  <td class="align-right tm-num">{{ row.rank != null ? `#${formatNumber(row.rank)}` : '—' }}</td>
                  <td class="co__note-cell">
                    <p v-if="row.coachNote" class="co__clamp" :title="row.coachNote">{{ row.coachNote }}</p>
                    <span v-else class="tm-muted">—</span>
                  </td>
                  <td>
                    <StatusStamp
                      v-if="row.assignedTeamId"
                      kind="accent"
                      :label="formatTeamLabel(row.assignedTeamName, row.assignedTeamTag)"
                      size="sm"
                    />
                    <span v-else class="tm-xs tm-muted">{{ tr('coach.unbound') }}</span>
                  </td>
                  <td v-if="canCaptainInvite" class="align-right">
                    <TmButton
                      v-if="!row.assignedTeamId"
                      size="sm"
                      variant="primary"
                      @click="openInvite(row)"
                    >
                      {{ tr('coach.inviteBtn') }}
                    </TmButton>
                    <span v-else class="tm-xs tm-muted">—</span>
                  </td>
                </tr>
              </tbody>
            </table>
          </div>

          <ul v-else class="co__cards">
            <li v-for="row in poolRows" :key="row.id" class="panel co__card">
              <div class="co__card-head">
                <div class="co__coach-cell">
                  <UserAvatar :name="row.username" :size="32" />
                  <div class="co__coach-meta">
                    <span class="co__link">{{ row.username }}</span>
                    <span class="tm-xs tm-muted tm-num">#{{ row.osuUserId }} · {{ row.rank != null ? `#${formatNumber(row.rank)}` : '—' }}</span>
                  </div>
                </div>
                <StatusStamp
                  v-if="row.assignedTeamId"
                  kind="accent"
                  :label="formatTeamLabel(row.assignedTeamName, row.assignedTeamTag)"
                  size="sm"
                />
                <StatusStamp v-else kind="muted" :label="tr('coach.unbound')" size="sm" />
              </div>
              <p v-if="row.coachNote" class="tm-sm tm-secondary break-anywhere">{{ row.coachNote }}</p>
              <div v-if="canCaptainInvite && !row.assignedTeamId" class="co__card-actions">
                <TmButton size="sm" variant="primary" @click="openInvite(row)">{{ tr('coach.inviteBtn') }}</TmButton>
              </div>
            </li>
          </ul>

          <div v-if="poolTotal > PAGE_SIZE" class="co__pager">
            <el-pagination
              v-model:current-page="page"
              :page-size="PAGE_SIZE"
              :total="poolTotal"
              :pager-count="isMobile ? 5 : 7"
              layout="prev, pager, next"
              background
            />
          </div>
        </template>
      </section>
    </template>

    <!-- Apply to team dialog -->
    <el-dialog
      v-model="applyDialog.open"
      :title="tr('coach.applyTitle')"
      :width="isMobile ? '94%' : '460px'"
      append-to-body
      destroy-on-close
    >
      <div class="co__dialog">
        <p v-if="applyDialog.team" class="tm-sm">
          <strong>{{ formatTeamLabel(applyDialog.team.name, applyDialog.team.tag) }}</strong>
        </p>
        <el-form label-position="top" @submit.prevent="submitApply">
          <el-form-item :label="tr('coach.applyMessageLabel')">
            <el-input
              v-model="applyDialog.message"
              type="textarea"
              :rows="3"
              maxlength="500"
              show-word-limit
              :placeholder="tr('coach.applyMessagePlaceholder')"
            />
          </el-form-item>
        </el-form>
        <el-alert v-if="applyDialog.error" type="error" :title="applyDialog.error" :closable="false" show-icon />
      </div>
      <template #footer>
        <div class="co__dialog-footer">
          <TmButton variant="ghost" @click="applyDialog.open = false">{{ tr('common.cancel') }}</TmButton>
          <TmButton variant="primary" :loading="applyDialog.loading" @click="submitApply">{{ tr('coach.applyBtn') }}</TmButton>
        </div>
      </template>
    </el-dialog>

    <!-- Invite coach dialog -->
    <el-dialog
      v-model="inviteDialog.open"
      :title="tr('coach.inviteTitle')"
      :width="isMobile ? '94%' : '460px'"
      append-to-body
      destroy-on-close
    >
      <div class="co__dialog">
        <p v-if="inviteDialog.coach" class="tm-sm">
          <strong>{{ inviteDialog.coach.username }}</strong>
          <span class="tm-xs tm-muted tm-num"> #{{ inviteDialog.coach.osuUserId }}</span>
        </p>
        <el-form label-position="top" @submit.prevent="submitInvite">
          <el-form-item :label="tr('coach.inviteMessageLabel')">
            <el-input
              v-model="inviteDialog.message"
              type="textarea"
              :rows="3"
              maxlength="500"
              show-word-limit
              :placeholder="tr('coach.inviteMessagePlaceholder')"
            />
          </el-form-item>
        </el-form>
        <el-alert v-if="inviteDialog.error" type="error" :title="inviteDialog.error" :closable="false" show-icon />
      </div>
      <template #footer>
        <div class="co__dialog-footer">
          <TmButton variant="ghost" @click="inviteDialog.open = false">{{ tr('common.cancel') }}</TmButton>
          <TmButton variant="primary" :loading="inviteDialog.loading" @click="submitInvite">{{ tr('coach.inviteBtn') }}</TmButton>
        </div>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.co {
  display: flex;
  flex-direction: column;
  gap: 28px;
}

.co__top {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 320px;
  gap: 24px;
  align-items: start;
}

.co__section {
  display: flex;
  flex-direction: column;
  gap: 16px;
  min-width: 0;
}

.co__side {
  display: flex;
  flex-direction: column;
  gap: 16px;
  min-width: 0;
}

.co__steps {
  display: flex;
  flex-direction: column;
  gap: 14px;
  margin-top: 12px;
}

.co__steps li {
  display: grid;
  grid-template-columns: 28px 1fr;
  gap: 10px;
}

.co__steps .tm-num {
  font-weight: 700;
  color: var(--accent-text);
}

.co__steps p {
  font-size: 0.8125rem;
  color: var(--text-muted);
}

.co__rules {
  display: flex;
  flex-direction: column;
  gap: 10px;
  border-color: var(--accent-border);
  background: var(--accent-subtle);
}

.co__rules-head {
  display: flex;
  align-items: center;
  gap: 8px;
}

.co__rules-icon {
  color: var(--accent-text);
}

.co__window {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.co__gate {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 16px;
}

.co__gate > div {
  flex: 1 1 200px;
}

.co__gate-title {
  font-weight: 700;
}

.co__status {
  position: relative;
  padding: 22px 22px 22px 26px;
  overflow: hidden;
}

.co__status::before {
  content: '';
  position: absolute;
  inset: 0 auto 0 0;
  width: 5px;
  background: var(--border-strong);
}

.co__status.is-approved::before { background: var(--success); }
.co__status.is-pending::before,
.co__status.is-waitlisted::before { background: var(--warning); }
.co__status.is-rejected::before { background: var(--danger); }

.co__status-head {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
}

.co__who {
  flex: 1;
  min-width: 0;
}

.co__name {
  font-weight: 700;
  font-size: 1.125rem;
  overflow-wrap: anywhere;
}

.co__status-text {
  margin-top: 12px;
  color: var(--text-secondary);
}

.co__figs {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 10px;
  margin: 16px 0 0;
}

.co__figs div {
  padding: 10px 12px;
  border-radius: var(--radius-control);
  background: var(--surface-2);
  min-width: 0;
}

.co__figs dt {
  font-family: var(--font-mono);
  font-size: 0.75rem;
  letter-spacing: 0.06em;
  color: var(--text-muted);
}

.co__figs dd {
  margin: 4px 0 0;
  font-weight: 700;
  overflow-wrap: anywhere;
}

.co__note {
  display: flex;
  flex-direction: column;
  gap: 4px;
  margin-top: 14px;
  font-size: 0.875rem;
  color: var(--text-secondary);
  overflow-wrap: anywhere;
}

.co__note--review {
  padding: 10px 12px;
  border-radius: var(--radius-control);
  background: var(--surface-2);
}

.co__actions {
  margin-top: 16px;
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.co__form {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.co__err {
  margin-bottom: 14px;
}

.co__bound {
  border-color: var(--accent-border);
  background: var(--accent-subtle);
}

.co__bound-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 12px;
}

.co__bound-name {
  font-weight: 700;
  font-size: 1.0625rem;
  margin-top: 4px;
}

.co__bound-right {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}

.co__proposals {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(280px, 1fr));
  gap: 16px;
}

.co__prop-card {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.co__prop-list {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.co__prop-item {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 10px;
  padding: 12px;
  border-radius: var(--radius-control);
  background: var(--surface-2);
  border: 1px solid var(--border);
}

.co__prop-main {
  flex: 1 1 180px;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.co__prop-top {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.co__prop-actions {
  display: flex;
  gap: 6px;
  flex-wrap: wrap;
}

.co__browse {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.co__browse-head {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
}

.co__team-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(240px, 1fr));
  gap: 12px;
}

.co__team-card {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 8px;
  padding: 14px;
  border-radius: var(--radius-control);
  background: var(--surface-2);
  border: 1px solid var(--border);
}

.co__team-top {
  width: 100%;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.co__team-name {
  font-weight: 700;
  overflow-wrap: anywhere;
}

.is-busy {
  opacity: 0.65;
  transition: opacity var(--dur-1) var(--ease-out);
}

.co__coach-cell {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
}

.co__coach-meta {
  display: flex;
  flex-direction: column;
  min-width: 0;
}

.co__link {
  font-weight: 600;
  color: var(--text);
  overflow-wrap: anywhere;
}

a.co__link:hover {
  color: var(--accent-text);
}

.co__note-cell {
  max-width: 320px;
}

.co__clamp {
  font-size: 0.8125rem;
  color: var(--text-secondary);
  display: -webkit-box;
  -webkit-line-clamp: 2;
  line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
  overflow-wrap: anywhere;
}

.co__cards {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.co__card {
  display: flex;
  flex-direction: column;
  gap: 10px;
  padding: 14px 16px;
}

.co__card-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 10px;
  flex-wrap: wrap;
}

.co__card-actions {
  display: flex;
  gap: 8px;
}

.co__pager {
  display: flex;
  justify-content: center;
  padding-top: 4px;
}

.co__dialog {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.co__dialog-footer {
  display: flex;
  justify-content: flex-end;
  gap: 8px;
}

@media (max-width: 1023px) {
  .co__top {
    grid-template-columns: 1fr;
  }
}

@media (max-width: 640px) {
  .co__figs {
    grid-template-columns: 1fr;
  }
}
</style>
