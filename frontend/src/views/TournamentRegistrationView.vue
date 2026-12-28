<script setup lang="ts">
import { useRegistrationWindow } from '@/composables/useRegistrationWindow'
import type { ApiId } from '@/api'
import { computed, reactive, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRoute } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { registrations as registrationsApi, errorMessage, toApiError } from '@/api'
import { useAsync } from '@/composables/useAsync'
import { useTournamentContext } from '@/composables/tournamentContext'
import { useAuthStore } from '@/stores/auth'
import { formatDateTime, formatDecimal, formatNumber, previewBws } from '@/utils/format'
import SectionHeading from '@/components/SectionHeading.vue'
import StatusStamp from '@/components/StatusStamp.vue'
import TmButton from '@/components/TmButton.vue'
import TmIcon from '@/components/TmIcon.vue'
import EmptyState from '@/components/EmptyState.vue'
import ErrorState from '@/components/ErrorState.vue'
import LoadingSkeleton from '@/components/LoadingSkeleton.vue'
import Countdown from '@/components/Countdown.vue'
import UserAvatar from '@/components/UserAvatar.vue'

const { t: tr } = useI18n()
const ctx = useTournamentContext()
const auth = useAuthStore()
const route = useRoute()
const t = computed(() => ctx?.detail.value || null)
const isPremade = computed(() => t.value?.format === 'TEAM_PREMADE')
const isDraftFormat = computed(() => t.value?.format === 'TEAM_DRAFT')
const isCoachDraft = computed(() => isDraftFormat.value && t.value?.draftMode === 'COACH')
const coachEnabled = computed(() => !!t.value?.coachEnabled)

const mine = useAsync((id: ApiId, signal: AbortSignal) => registrationsApi.mine(id, { signal }))
const registration = computed(() => mine.data.value?.registration || null)

function loadMine() {
  if (t.value && auth.isAuthenticated && !isPremade.value) mine.run(t.value.id)
}

watch(
  () => `${t.value?.id ?? ""}|${auth.isAuthenticated}`,
  () => loadMine(),
  { immediate: true },
)

const windowState = useRegistrationWindow(t)
const isOpen = computed(() => t.value?.status === 'REGISTRATION' && windowState.value === 'open')
const ACTIVE = ['PENDING', 'APPROVED', 'WAITLISTED']
const hasActive = computed(() => registration.value && ACTIVE.includes(registration.value.status))
const canWithdraw = computed(
  () => hasActive.value && ['REGISTRATION', 'QUALIFIERS'].includes(t.value?.status ?? ''),
)
const showForm = computed(() => auth.isAuthenticated && isOpen.value && !hasActive.value && mine.loaded.value)

const form = reactive({ rank: null as number | null, badgeCount: 0, captainVolunteer: false, note: '' })
const fieldErrors = ref<Record<string, string>>({})
const submitError = ref('')
const submitting = ref(false)
const withdrawing = ref(false)

watch(
  () => auth.user?.globalRank,
  (r) => {
    if (form.rank === null && r) form.rank = r
  },
  { immediate: true },
)

const bws = computed(() => previewBws(form.rank, form.badgeCount))
const eligibilityIssues = computed(() => {
  const d = t.value
  const issues: string[] = []
  if (!d || !form.rank) return issues
  if (d.minRank != null && form.rank < d.minRank) {
    issues.push(tr('tournament.registration.issueMinRank', { rank: formatNumber(d.minRank), raw: d.minRank }))
  }
  if (d.maxRank != null && form.rank > d.maxRank) {
    issues.push(tr('tournament.registration.issueMaxRank', { rank: formatNumber(d.maxRank) }))
  }
  if (bws.value != null && d.minBws != null && bws.value < Number(d.minBws)) {
    issues.push(tr('tournament.registration.issueMinBws', { bws: formatDecimal(d.minBws) }))
  }
  if (bws.value != null && d.maxBws != null && bws.value > Number(d.maxBws)) {
    issues.push(tr('tournament.registration.issueMaxBws', { bws: formatDecimal(d.maxBws) }))
  }
  return issues
})

async function submit() {
  if (!t.value) return
  fieldErrors.value = {}
  submitError.value = ''
  const rank = Number(form.rank)
  if (!Number.isInteger(rank) || rank <= 0 || rank > 2147483647) {
    fieldErrors.value = { rank: tr('tournament.registration.rankInvalid') }
    return
  }
  const badgeCount = Number(form.badgeCount) || 0
  if (badgeCount < 0 || badgeCount > 20) {
    fieldErrors.value = { badgeCount: tr('tournament.registration.badgesInvalid') }
    return
  }
  if (form.note.length > 500) {
    fieldErrors.value = { note: tr('tournament.registration.noteMax') }
    return
  }
  submitting.value = true
  try {
    const res = await registrationsApi.register(t.value.id, {
      rank,
      badgeCount: Math.trunc(badgeCount),
      captainVolunteer: isDraftFormat.value && !isCoachDraft.value ? Boolean(form.captainVolunteer) : false,
      note: form.note.trim() || null,
    })
    mine.data.value = { registration: res }
    ElMessage.success(tr('tournament.registration.submittedToast'))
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
    await ElMessageBox.confirm(tr('tournament.registration.withdrawConfirm'), tr('tournament.registration.withdrawTitle'), {
      confirmButtonText: tr('tournament.registration.withdrawOk'),
      cancelButtonText: tr('tournament.registration.withdrawCancel'),
      type: 'warning',
    })
  } catch {
    return
  }
  withdrawing.value = true
  try {
    const res = await registrationsApi.withdrawMine(t.value.id)
    mine.data.value = { registration: res }
    ElMessage.success(tr('tournament.registration.withdrawnToast'))
    ctx?.reload()
  } catch (error) {
    ElMessage.error(errorMessage(error, tr('tournament.registration.withdrawFailed')))
  } finally {
    withdrawing.value = false
  }
}

const statusCopy = computed(() => ({
  PENDING: tr('tournament.registration.statusPending'),
  APPROVED: isDraftFormat.value ? tr('tournament.registration.draftStatusApproved') : tr('tournament.registration.statusApproved'),
  WAITLISTED: tr('tournament.registration.statusWaitlisted'),
  REJECTED: tr('tournament.registration.statusRejected'),
  WITHDRAWN: tr('tournament.registration.statusWithdrawn'),
}))

const closedCopy = computed(() => {
  const s = t.value?.status
  if (s === 'DRAFT') return { title: tr('tournament.registration.closedDraftTitle'), text: tr('tournament.registration.closedDraftDesc') }
  if (s === 'REGISTRATION' && windowState.value === 'upcoming') return { title: tr('tournament.registration.closedUpcomingTitle'), text: '' }
  if (s === 'REGISTRATION' && windowState.value === 'closed') return { title: tr('tournament.registration.closedCutoffTitle'), text: tr('tournament.registration.closedCutoffDesc') }
  return { title: tr('tournament.registration.closedEndedTitle'), text: tr('tournament.registration.closedEndedDesc') }
})

const loginTo = computed(() => ({ name: 'login', query: { redirect: route.fullPath } }))
</script>

<template>
  <div v-if="t" class="reg">
    <div class="reg__main">
      <SectionHeading index="01" :eyebrow="tr('tournament.registration.eyebrow')" :title="tr('tournament.registration.title')" :description="tr('tournament.registration.desc')" />

      <EmptyState
        v-if="isPremade"
        icon="users"
        :title="tr('tournament.registration.isTeamTitle')"
        :description="tr('tournament.registration.isTeamDesc')"
      >
        <TmButton variant="primary" :to="{ name: 'tournament-teams', params: { id: String(t.id) } }" icon-right="arrowRight">{{ tr('tournament.registration.goToTeams') }}</TmButton>
      </EmptyState>

      <template v-else>
        <div v-if="!auth.loaded" class="panel panel--pad"><LoadingSkeleton :count="3" /></div>

        <div v-else-if="!auth.isAuthenticated" class="reg__gate panel panel--pad">
          <TmIcon name="lock" :size="22" />
          <div>
            <p class="reg__gate-title">{{ tr('tournament.registration.gateTitle') }}</p>
            <p class="tm-sm tm-muted">{{ tr('tournament.registration.gateDesc') }}</p>
          </div>
          <TmButton variant="primary" :to="loginTo" icon-left="login">{{ tr('nav.login') }}</TmButton>
        </div>

        <template v-else>
          <LoadingSkeleton v-if="mine.loading.value && !mine.loaded.value" variant="block" :height="160" />
          <ErrorState v-else-if="mine.error.value" :title="tr('tournament.registration.loadError')" :error="mine.error.value" @retry="loadMine" />

          <section v-else-if="registration" class="reg__status panel" :class="`is-${registration.status.toLowerCase()}`">
            <div class="reg__status-head">
              <UserAvatar :url="auth.user?.avatarUrl || ''" :name="registration.username" :size="40" />
              <div class="reg__who">
                <p class="reg__name">{{ registration.username }}</p>
                <p class="tm-xs tm-muted tm-num">osu! #{{ registration.osuUserId }}</p>
              </div>
              <StatusStamp v-if="isDraftFormat && !isCoachDraft && registration.captainVolunteer" kind="signal" :label="tr('tournament.registration.captainVolunteerBadge')" size="sm" />
              <StatusStamp type="registration" :status="registration.status" size="lg" />
            </div>
            <p class="reg__status-text">{{ statusCopy[registration.status] || '' }}</p>
            <dl class="reg__figs">
              <div><dt>{{ tr('common.rank') }}</dt><dd class="tm-num">#{{ formatNumber(registration.rank) }}</dd></div>
              <div><dt>{{ tr('common.badges') }}</dt><dd class="tm-num">{{ registration.badgeCount ?? 0 }}</dd></div>
              <div><dt>BWS</dt><dd class="tm-num">{{ formatDecimal(registration.bwsScore) }}</dd></div>
              <div><dt>{{ tr('tournament.registration.submittedAt') }}</dt><dd class="tm-num">{{ formatDateTime(registration.createdAt) }}</dd></div>
            </dl>
            <p v-if="registration.playerNote" class="reg__note"><span class="tm-eyebrow">{{ tr('tournament.registration.myNote') }}</span>{{ registration.playerNote }}</p>
            <p v-if="registration.reviewNote" class="reg__note reg__note--review"><span class="tm-eyebrow">{{ tr('common.reviewNote') }}</span>{{ registration.reviewNote }}</p>
            <div v-if="canWithdraw || (isDraftFormat && registration.status === 'APPROVED')" class="reg__actions">
              <TmButton v-if="isDraftFormat && registration.status === 'APPROVED'" variant="primary" :to="{ name: 'tournament-draft', params: { id: String(t.id) } }" icon-right="arrowRight">
                {{ tr('tournament.registration.goToDraft') }}
              </TmButton>
              <TmButton v-if="canWithdraw" variant="danger" :loading="withdrawing" @click="withdraw">{{ tr('tournament.registration.withdrawBtn') }}</TmButton>
            </div>
          </section>

          <section v-if="showForm" class="reg__form panel panel--pad">
            <p class="tm-eyebrow">{{ registration ? tr('tournament.registration.reEntryEyebrow') : tr('tournament.registration.formEyebrow') }}</p>
            <el-form label-position="top" @submit.prevent="submit">
              <div class="reg__grid">
                <el-form-item :label="tr('tournament.registration.rankLabel')" :error="fieldErrors.rank" required>
                  <el-input-number v-model="form.rank" :max="2147483647" :min="1" :step="1" step-strictly controls-position="right" style="width: 100%" :placeholder="tr('tournament.registration.rankPlaceholder')" />
                </el-form-item>
                <el-form-item :label="tr('tournament.registration.badgesLabel')" :error="fieldErrors.badgeCount">
                  <el-input-number v-model="form.badgeCount" :min="0" :max="20" :step="1" step-strictly style="width: 100%" />
                </el-form-item>
              </div>
              <div class="reg__bws">
                <span class="tm-eyebrow">{{ tr('tournament.registration.bwsPreview') }}</span>
                <span class="reg__bwsv tm-num">{{ bws != null ? formatDecimal(bws) : '—' }}</span>
                <span class="tm-xs tm-muted">{{ tr('tournament.registration.bwsServerHint') }}</span>
              </div>
              <ul v-if="eligibilityIssues.length" class="reg__issues" role="status">
                <li v-for="i in eligibilityIssues" :key="i"><TmIcon name="alert" :size="14" /> {{ i }}</li>
              </ul>
              <el-form-item v-if="isDraftFormat && !isCoachDraft" :label="tr('tournament.registration.captainVolunteerLabel')">
                <div>
                  <el-checkbox v-model="form.captainVolunteer">{{ tr('tournament.registration.captainVolunteerLabel') }}</el-checkbox>
                  <p class="tm-xs tm-muted" style="margin-top: 2px">{{ tr('tournament.registration.captainVolunteerHint') }}</p>
                </div>
              </el-form-item>
              <el-form-item :label="tr('tournament.registration.noteLabel')" :error="fieldErrors.note">
                <el-input v-model="form.note" type="textarea" :rows="3" maxlength="500" show-word-limit :placeholder="tr('tournament.registration.notePlaceholder')" />
              </el-form-item>
              <el-alert v-if="submitError" type="error" :title="submitError" :closable="false" show-icon class="reg__err" />
              <TmButton type="submit" variant="primary" size="lg" :loading="submitting" icon-right="arrowRight">
                {{ registration ? tr('tournament.registration.resubmitBtn') : tr('tournament.registration.submitBtn') }}
              </TmButton>
            </el-form>
          </section>

          <EmptyState
            v-else-if="!hasActive && mine.loaded.value && !isOpen"
            icon="clock"
            :title="closedCopy.title"
            :description="closedCopy.text"
          >
            <Countdown v-if="windowState === 'upcoming' && t.registrationOpensAt" :target="t.registrationOpensAt" :label="tr('tournament.registration.countdownOpen')" />
          </EmptyState>
        </template>
      </template>
    </div>

    <aside class="reg__side">
      <section class="panel panel--pad">
        <p class="tm-eyebrow">{{ tr('tournament.registration.howEyebrow') }}</p>
        <ol v-if="isDraftFormat" class="reg__steps">
          <li><span class="tm-num">01</span><div><strong>{{ tr('tournament.registration.draftStep1Title') }}</strong><p>{{ tr('tournament.registration.draftStep1Desc') }}</p></div></li>
          <li><span class="tm-num">02</span><div><strong>{{ tr('draft.title') }}</strong><p>{{ t.draftTiming === 'AFTER_QUALIFIERS' ? tr('tournament.registration.draftStep2AfterDesc') : tr('tournament.registration.draftStep2BeforeDesc') }}</p></div></li>
          <li><span class="tm-num">03</span><div><strong>{{ tr('tournament.registration.draftStep3Title') }}</strong><p>{{ tr('tournament.registration.draftStep3Desc') }}</p></div></li>
        </ol>
        <ol v-else class="reg__steps">
          <li><span class="tm-num">01</span><div><strong>{{ tr('tournament.registration.step1Title') }}</strong><p>{{ tr('tournament.registration.step1Desc') }}</p></div></li>
          <li><span class="tm-num">02</span><div><strong>{{ tr('tournament.registration.step2Title') }}</strong><p>{{ tr('tournament.registration.step2Desc') }}</p></div></li>
          <li><span class="tm-num">03</span><div><strong>{{ tr('tournament.registration.step3Title') }}</strong><p>{{ tr('tournament.registration.step3Desc') }}</p></div></li>
        </ol>
      </section>
      <section v-if="coachEnabled" class="panel panel--pad reg__coach">
        <div class="reg__coach-head">
          <TmIcon name="flag" :size="18" class="reg__coach-icon" />
          <p class="tm-eyebrow">{{ tr('tournament.registration.coachChannelTitle') }}</p>
        </div>
        <p class="tm-sm tm-secondary">{{ tr('tournament.registration.coachChannelDesc') }}</p>
        <p class="tm-xs tm-muted">{{ tr('tournament.registration.mutualExclusionHint') }}</p>
        <TmButton variant="secondary" size="sm" block :to="{ name: 'tournament-coaches', params: { id: String(t.id) } }" icon-right="arrowRight">
          {{ tr('tournament.registration.goToCoaches') }}
        </TmButton>
      </section>
      <section v-if="t.registrationOpensAt || t.registrationClosesAt" class="panel panel--pad reg__window">
        <p class="tm-eyebrow">{{ tr('tournament.registration.windowEyebrow') }}</p>
        <p class="tm-num">{{ t.registrationOpensAt ? formatDateTime(t.registrationOpensAt) : tr('tournament.registration.windowImmediate') }}</p>
        <p class="tm-num">→ {{ t.registrationClosesAt ? formatDateTime(t.registrationClosesAt) : tr('tournament.registration.windowRegEnd') }}</p>
        <Countdown v-if="isOpen && t.registrationClosesAt" :target="t.registrationClosesAt" :label="tr('tournament.registration.countdownClose')" :show-absolute="false" />
      </section>
    </aside>
  </div>
</template>

<style scoped>
.reg {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 320px;
  gap: 24px;
  align-items: start;
}

.reg__main {
  display: flex;
  flex-direction: column;
  gap: 18px;
  min-width: 0;
}

.reg__gate {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 16px;
}

.reg__gate > div {
  flex: 1 1 200px;
}

.reg__gate-title {
  font-weight: 700;
}

.reg__status {
  position: relative;
  padding: 22px 22px 22px 26px;
  overflow: hidden;
}

.reg__status::before {
  content: '';
  position: absolute;
  inset: 0 auto 0 0;
  width: 5px;
  background: var(--border-strong);
}

.reg__status.is-approved::before { background: var(--success); }
.reg__status.is-pending::before,
.reg__status.is-waitlisted::before { background: var(--warning); }
.reg__status.is-rejected::before { background: var(--danger); }

.reg__status-head {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
}

.reg__who {
  flex: 1;
  min-width: 0;
}

.reg__name {
  font-weight: 700;
  font-size: 1.125rem;
  overflow-wrap: anywhere;
}

.reg__status-text {
  margin-top: 12px;
  color: var(--text-secondary);
}

.reg__figs {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 10px;
  margin: 16px 0 0;
}

.reg__figs div {
  padding: 10px 12px;
  border-radius: var(--radius-control);
  background: var(--surface-2);
  min-width: 0;
}

.reg__figs dt {
  font-family: var(--font-mono);
  font-size: 0.75rem;
  letter-spacing: 0.06em;
  color: var(--text-muted);
}

.reg__figs dd {
  margin: 4px 0 0;
  font-weight: 700;
  overflow-wrap: anywhere;
}

.reg__note {
  display: flex;
  flex-direction: column;
  gap: 4px;
  margin-top: 14px;
  font-size: 0.875rem;
  color: var(--text-secondary);
  overflow-wrap: anywhere;
}

.reg__note--review {
  padding: 10px 12px;
  border-radius: var(--radius-control);
  background: var(--surface-2);
}

.reg__actions {
  margin-top: 16px;
  display: flex;
  gap: 8px;
}

.reg__grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 0 16px;
  margin-top: 8px;
}

.reg__bws {
  display: flex;
  align-items: baseline;
  flex-wrap: wrap;
  gap: 10px;
  padding: 12px 14px;
  margin-bottom: 16px;
  border-radius: var(--radius-control);
  background: var(--signal-soft);
  border: 1px solid var(--border);
}

.reg__bwsv {
  font-size: 1.5rem;
  font-weight: 700;
}

.reg__issues {
  display: flex;
  flex-direction: column;
  gap: 4px;
  margin-bottom: 16px;
  color: var(--warning-text);
  font-size: 0.8125rem;
}

.reg__issues li {
  display: flex;
  align-items: center;
  gap: 6px;
}

.reg__err {
  margin-bottom: 14px;
}

.reg__side {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.reg__steps {
  display: flex;
  flex-direction: column;
  gap: 14px;
  margin-top: 12px;
}

.reg__steps li {
  display: grid;
  grid-template-columns: 28px 1fr;
  gap: 10px;
}

.reg__steps .tm-num {
  font-weight: 700;
  color: var(--accent-text);
}

.reg__steps p {
  font-size: 0.8125rem;
  color: var(--text-muted);
}

.reg__window {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.reg__coach {
  display: flex;
  flex-direction: column;
  gap: 10px;
  border-color: var(--accent-border);
  background: var(--accent-subtle);
}

.reg__coach-head {
  display: flex;
  align-items: center;
  gap: 8px;
}

.reg__coach-icon {
  color: var(--accent-text);
}

@media (max-width: 1023px) {
  .reg {
    grid-template-columns: 1fr;
  }
}

@media (max-width: 560px) {
  .reg__grid {
    grid-template-columns: 1fr;
  }

  .reg__figs {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}
</style>
