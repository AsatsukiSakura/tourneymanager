<script setup lang="ts">
import { useRegistrationWindow } from '@/composables/useRegistrationWindow'
import type { PropType } from 'vue'
import type { CoachProposalView, TournamentDetail, TeamView, TeamMember, JoinRequestView } from '@/api/types'
import type { JoinDecision } from '@/api/inputs'
import { computed, reactive, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { ElMessage } from 'element-plus'
import { coaches as coachesApi, teams as teamsApi } from '@/api'
import { errorMessage, toApiError } from '@/api/client'
import { useAuthStore } from '@/stores/auth'
import { useIsMobile } from '@/composables/useMediaQuery'
import { confirmAction, toastError } from '@/components/console/consoleContext'
import { formatDateTime, formatDecimal, formatNumber, hasCjk } from '@/utils/format'
import { JOIN_REQUEST_STATUS_KIND, OSU_USER_URL, joinRequestStatusLabel } from '@/utils/labels'
import StatusStamp from '@/components/StatusStamp.vue'
import TmButton from '@/components/TmButton.vue'
import TmIcon from '@/components/TmIcon.vue'
import CopyField from '@/components/console/CopyField.vue'

/** "My team" panel: status, roster, captain tools, join-request inbox, member leave. */
const props = defineProps({
  team: { type: Object as PropType<TeamView>, required: true },
  tournament: { type: Object as PropType<TournamentDetail>, required: true },
})
const emit = defineEmits(['changed'])

const { t: tr } = useI18n()
const auth = useAuthStore()
const isMobile = useIsMobile()
const team = computed(() => props.team)
const t = computed(() => props.tournament)

const EDITABLE = ['DRAFT', 'PENDING', 'WAITLISTED', 'REJECTED']
const isCaptain = computed(
  () => team.value.myRole === 'CAPTAIN' || (auth.user && Number(auth.user.osuUserId) === Number(team.value.captainOsuUserId)),
)
const editable = computed(() => EDITABLE.includes(team.value.status))
const windowState = useRegistrationWindow(t)
const regOpen = computed(() => windowState.value === 'open' && !t.value?.icpcRosterLocked)
const minSize = computed(() => t.value.teamMinSize ?? 2)
const maxSize = computed(() => t.value.teamMaxSize ?? 4)

const members = computed(() => (Array.isArray(team.value.members) ? team.value.members.filter((m) => m.status !== 'REMOVED') : []))
const active = computed(() => members.value.filter((m) => m.status === 'ACTIVE'))
const invited = computed(() => members.value.filter((m) => m.status === 'INVITED'))
const sortedMembers = computed(() =>
  [...members.value].sort((a, b) => {
    const w = (m: TeamMember) => (m.captain || m.memberRole === 'CAPTAIN' ? 0 : m.status === 'ACTIVE' ? 1 : 2)
    return w(a) - w(b)
  }),
)
const pendingRequests = computed(() =>
  Array.isArray(team.value.joinRequests) ? team.value.joinRequests.filter((r) => r.status === 'PENDING') : [],
)
const pastRequests = computed(() =>
  Array.isArray(team.value.joinRequests) ? team.value.joinRequests.filter((r) => r.status !== 'PENDING') : [],
)

const sizeOk = computed(() => active.value.length >= minSize.value && active.value.length <= maxSize.value)
const canSubmit = computed(() => isCaptain.value && ['DRAFT', 'REJECTED'].includes(team.value.status) && regOpen.value)
const canWithdraw = computed(
  () => isCaptain.value && team.value.status !== 'WITHDRAWN' && team.value.status !== 'DRAFT' && !t.value.icpcRosterLocked && ['REGISTRATION', 'QUALIFIERS'].includes(t.value.status),
)
const canEdit = computed(() => isCaptain.value && editable.value && regOpen.value)
const canInvite = computed(() => isCaptain.value && editable.value && regOpen.value)
const full = computed(() => active.value.length >= maxSize.value)

/* --------------------------------------------------------------- coach */
const coachProposals = ref<CoachProposalView[]>([])
const incomingCoachApps = computed(() =>
  coachProposals.value.filter((p) => p.direction === 'COACH_APPLY' && p.status === 'PENDING'),
)
const outgoingCoachInvites = computed(() =>
  coachProposals.value.filter((p) => p.direction === 'TEAM_INVITE' && p.status === 'PENDING'),
)

async function loadCoachProposals() {
  if (!t.value.coachEnabled || !isCaptain.value || !team.value.id) {
    coachProposals.value = []
    return
  }
  try {
    const data = await coachesApi.listProposals(team.value.id)
    coachProposals.value = Array.isArray(data) ? data : []
  } catch {
    coachProposals.value = []
  }
}

watch(
  () => `${team.value.id}|${t.value.coachEnabled}|${isCaptain.value}|${team.value.coach?.coachRegistrationId ?? ''}|${team.value.updatedAt ?? ''}`,
  () => {
    loadCoachProposals()
  },
  { immediate: true },
)

async function unbindCoach() {
  if (!team.value.coach) return
  const ok = await confirmAction(
    tr('coach.unbindConfirm', { name: team.value.coach.username }),
    tr('coach.unbindTitle'),
    { confirmText: tr('coach.unbindBtn'), type: 'warning' },
  )
  if (!ok) return
  await run(
    'coach-unbind',
    () => coachesApi.unbindFromTeam(team.value.id),
    tr('coach.unbindSuccess'),
    tr('common.operationFailed'),
  )
}

function decideCoachProposal(p: CoachProposalView, decision: JoinDecision) {
  run(
    `cp-${p.id}`,
    () => coachesApi.decideProposal(team.value.id, p.id, { decision }),
    decision === 'APPROVE' ? tr('coach.proposalApproved') : tr('coach.proposalRejected'),
    tr('common.operationFailed'),
  )
}

function cancelCoachProposal(p: CoachProposalView) {
  run(
    `cp-cancel-${p.id}`,
    () => coachesApi.cancelProposal(team.value.id, p.id),
    tr('coach.proposalCancelled'),
    tr('common.operationFailed'),
  )
}

const shareUrl = computed(() =>
  typeof window !== 'undefined' ? `${window.location.origin}/tournaments/${t.value.id}/teams?team=${team.value.id}` : '',
)

const STATUS_COPY = computed(() => ({
  DRAFT: tr('team.panel.statusDraft'),
  PENDING: tr('team.panel.statusPending'),
  APPROVED: tr('team.panel.statusApproved'),
  WAITLISTED: tr('team.panel.statusWaitlisted'),
  REJECTED: tr('team.panel.statusRejected'),
  WITHDRAWN: tr('team.panel.statusWithdrawn'),
}))

const busy = ref('')

async function run(key: string, fn: () => Promise<unknown>, success: string, fallback: string) {
  busy.value = key
  try {
    await fn()
    if (success) ElMessage.success(success)
  } catch (error) {
    toastError(error, fallback)
  } finally {
    busy.value = ''
    emit('changed')
    loadCoachProposals()
  }
}

async function submit() {
  const ok = await confirmAction(
    tr('team.panel.submitConfirm', { count: active.value.length, min: minSize.value, max: maxSize.value }),
    tr('team.panel.submitReview'),
    { confirmText: tr('team.panel.submitReview'), type: 'info' },
  )
  if (ok) run('submit', () => teamsApi.submit(team.value.id), tr('team.panel.submittedToast'), tr('team.panel.submitFailed'))
}

async function withdraw() {
  const ok = await confirmAction(tr('team.panel.withdrawConfirm'), tr('team.panel.withdrawTeam'), {
    confirmText: tr('team.panel.withdrawOk'),
  })
  if (ok) run('withdraw', () => teamsApi.withdraw(team.value.id), tr('team.panel.withdrawnToast'), tr('team.panel.withdrawFailed'))
}

async function leave() {
  const ok = await confirmAction(tr('team.panel.leaveConfirm', { name: team.value.name }), tr('team.panel.leaveTeam'), {
    confirmText: tr('team.panel.leaveOk'),
  })
  if (ok) run('leave', () => teamsApi.leave(team.value.id), tr('team.panel.leftToast'), tr('team.panel.leaveFailed'))
}

async function removeMember(m: TeamMember) {
  const invitedOnly = m.status === 'INVITED'
  const ok = await confirmAction(
    invitedOnly
      ? tr('team.panel.revokeInviteConfirm', { name: m.username })
      : tr('team.panel.removeMemberConfirm', { name: m.username }),
    invitedOnly ? tr('team.panel.revokeInviteTitle') : tr('team.panel.removeMemberTitle'),
    { confirmText: invitedOnly ? tr('team.panel.withdraw') : tr('team.panel.remove') },
  )
  if (ok) {
    run(
      `rm-${m.id}`,
      () => teamsApi.removeMember(team.value.id, m.id),
      invitedOnly ? tr('team.panel.revokedToast') : tr('team.panel.removedToast'),
      tr('common.operationFailed'),
    )
  }
}

function decide(r: JoinRequestView, decision: JoinDecision) {
  run(
    `jr-${r.id}`,
    () => teamsApi.reviewJoinRequest(team.value.id, r.id, { decision }),
    decision === 'APPROVE' ? tr('team.panel.approvedReqToast', { name: r.username }) : tr('team.panel.rejectedReqToast'),
    tr('team.panel.decideReqFailed'),
  )
}

/* -------------------------------------------------------------- invite */
const invite = reactive({ osuUserId: null as number | null, username: '', error: '', fieldErrors: {} as Record<string, string> })
async function sendInvite() {
  invite.error = ''
  invite.fieldErrors = {}
  const id = Number(invite.osuUserId)
  if (!Number.isInteger(id) || id <= 0) {
    invite.fieldErrors = { osuUserId: tr('team.panel.inviteIdInvalid') }
    return
  }
  busy.value = 'invite'
  try {
    await teamsApi.invite(team.value.id, { osuUserId: id, username: invite.username.trim() || null })
    ElMessage.success(tr('team.panel.inviteSent'))
    invite.osuUserId = null
    invite.username = ''
    emit('changed')
  } catch (error) {
    const err = toApiError(error)
    invite.fieldErrors = err.fieldErrors || {}
    invite.error = errorMessage(err, tr('team.panel.inviteFailed'))
  } finally {
    busy.value = ''
  }
}

/* ---------------------------------------------------------------- edit */
const edit = reactive({ open: false, name: '', tag: '', description: '', error: '', fieldErrors: {} as Record<string, string>, saving: false })
function openEdit() {
  Object.assign(edit, {
    open: true,
    name: team.value.name || '',
    tag: team.value.tag || '',
    description: team.value.description || '',
    error: '',
    fieldErrors: {} as Record<string, string>,
  })
}
async function saveEdit() {
  edit.error = ''
  edit.fieldErrors = {}
  const name = edit.name.trim()
  if (!name) {
    edit.fieldErrors = { name: tr('team.create.nameRequired') }
    return
  }
  edit.saving = true
  try {
    await teamsApi.update(team.value.id, { name, tag: edit.tag.trim() || null, description: edit.description.trim() || null })
    ElMessage.success(tr('team.panel.editSaved'))
    edit.open = false
    emit('changed')
  } catch (error) {
    const err = toApiError(error)
    edit.fieldErrors = err.fieldErrors || {}
    edit.error = errorMessage(err, tr('team.panel.editFailed'))
  } finally {
    edit.saving = false
  }
}
</script>

<template>
  <section class="mt panel" :class="`is-${(team.status || '').toLowerCase()}`">
    <header class="mt__head">
      <div class="mt__title">
        <span v-if="team.tag" class="mt__tag tm-num">{{ team.tag }}</span>
        <h3 class="mt__name break-anywhere" :class="{ 'has-cjk': hasCjk(team.name) }">{{ team.name }}</h3>
        <span v-if="isCaptain" class="mt__you">{{ tr('common.captain') }}</span>
      </div>
      <StatusStamp type="team" :status="team.status" size="lg" />
    </header>

    <p class="mt__status">{{ STATUS_COPY[team.status] || '' }}</p>
    <p v-if="team.description" class="mt__desc">{{ team.description }}</p>
    <p v-if="team.reviewNote" class="mt__review">
      <span class="tm-eyebrow">{{ tr('team.panel.reviewNoteEyebrow') }}</span>
      {{ team.reviewNote }}
    </p>

    <div class="mt__size" :class="{ 'is-bad': !sizeOk }">
      <TmIcon name="users" :size="16" />
      <span>
        {{ tr('team.panel.rosterSize', { active: active.length, min: minSize, max: maxSize }) }}
        <template v-if="invited.length"> · {{ tr('team.panel.pendingInvites', { count: invited.length }) }}</template>
      </span>
      <span v-if="active.length < minSize" class="mt__size-hint">{{ tr('team.panel.shortBy', { count: minSize - active.length }) }}</span>
      <span v-else-if="active.length > maxSize" class="mt__size-hint">{{ tr('team.panel.overBy', { count: active.length - maxSize }) }}</span>
    </div>

    <!-- Roster -->
    <ul class="mt__roster">
      <li v-for="m in sortedMembers" :key="m.id" class="mt__member" :class="{ 'is-invited': m.status === 'INVITED' }">
        <span class="mt__mono tm-num" aria-hidden="true">{{ String(m.username || '?').slice(0, 2).toUpperCase() }}</span>
        <span class="mt__mname">
          <a v-if="OSU_USER_URL(m.osuUserId)" :href="OSU_USER_URL(m.osuUserId) ?? undefined" target="_blank" rel="noopener noreferrer" class="break-anywhere">{{ m.username }}</a>
          <span class="tm-xs tm-muted">
            {{ m.captain || m.memberRole === 'CAPTAIN' ? tr('common.captain') : m.status === 'INVITED' ? tr('team.panel.invitedPending') : tr('common.member') }}
          </span>
        </span>
        <span class="mt__mfig tm-num tm-xs">
          <span>#{{ formatNumber(m.rank) }}</span>
          <span class="tm-muted">BWS {{ formatDecimal(m.bwsScore) }}</span>
        </span>
        <TmButton
          v-if="isCaptain && editable && regOpen && !(m.captain || m.memberRole === 'CAPTAIN')"
          size="sm"
          variant="ghost"
          :loading="busy === `rm-${m.id}`"
          :disabled="!!busy"
          :aria-label="m.status === 'INVITED' ? tr('team.panel.withdrawInviteAria', { name: m.username }) : tr('team.panel.removeMemberAria', { name: m.username })"
          @click="removeMember(m)"
        >
          {{ m.status === 'INVITED' ? tr('team.panel.withdraw') : tr('team.panel.remove') }}
        </TmButton>
      </li>
    </ul>

    <!-- Coach block -->
    <div v-if="t.coachEnabled" class="mt__block mt__coach">
      <p class="tm-eyebrow">{{ tr('coach.myTeamCoachEyebrow') }}</p>
      <div v-if="team.coach" class="mt__coach-card">
        <span class="mt__mono mt__coach-mono tm-num" aria-hidden="true">{{ String(team.coach.username || '?').slice(0, 2).toUpperCase() }}</span>
        <div class="mt__mname">
          <a
            v-if="OSU_USER_URL(team.coach.osuUserId)"
            :href="OSU_USER_URL(team.coach.osuUserId) ?? undefined"
            target="_blank"
            rel="noopener noreferrer"
            class="break-anywhere"
          >{{ team.coach.username }}</a>
          <span v-else class="break-anywhere">{{ team.coach.username }}</span>
          <span class="tm-xs tm-muted">
            {{ tr('common.coach') }}
            <template v-if="team.coach.rank != null"> · <span class="tm-num">#{{ formatNumber(team.coach.rank) }}</span></template>
          </span>
        </div>
        <StatusStamp kind="accent" :label="tr('coach.roleBadge')" size="sm" />
        <TmButton
          v-if="isCaptain && editable && regOpen"
          size="sm"
          variant="ghost"
          :loading="busy === 'coach-unbind'"
          :disabled="!!busy"
          @click="unbindCoach"
        >
          {{ tr('coach.unbindBtn') }}
        </TmButton>
      </div>
      <template v-else>
        <div class="mt__coach-empty">
          <span class="tm-sm tm-muted">{{ tr('coach.noCoachYet') }}</span>
          <TmButton
            v-if="isCaptain && regOpen"
            size="sm"
            variant="secondary"
            :to="{ name: 'tournament-coaches', params: { id: String(t.id) } }"
            icon-right="arrowRight"
          >
            {{ tr('coach.findCoachBtn') }}
          </TmButton>
        </div>

        <div v-if="isCaptain && incomingCoachApps.length" class="mt__coach-proposals">
          <p class="tm-eyebrow">{{ tr('coach.teamIncomingAppsEyebrow') }} <span class="mt__count tm-num">{{ incomingCoachApps.length }}</span></p>
          <ul class="mt__requests">
            <li v-for="p in incomingCoachApps" :key="p.id" class="mt__request">
              <div class="mt__req-main">
                <strong class="break-anywhere">{{ p.coachUsername }}</strong>
                <span class="tm-xs tm-muted tm-num">#{{ p.coachOsuUserId }} · {{ formatDateTime(p.createdAt) }} UTC+8</span>
                <p v-if="p.message" class="mt__req-msg">“{{ p.message }}”</p>
              </div>
              <div class="mt__req-actions">
                <TmButton
                  size="sm"
                  variant="primary"
                  :disabled="!editable || !regOpen || !!busy"
                  :loading="busy === `cp-${p.id}`"
                  @click="decideCoachProposal(p, 'APPROVE')"
                >
                  {{ tr('coach.approveBtn') }}
                </TmButton>
                <TmButton size="sm" variant="ghost" :disabled="!regOpen || !!busy" @click="decideCoachProposal(p, 'REJECT')">
                  {{ tr('coach.rejectBtn') }}
                </TmButton>
              </div>
            </li>
          </ul>
        </div>

        <div v-if="isCaptain && outgoingCoachInvites.length" class="mt__coach-proposals">
          <p class="tm-eyebrow">{{ tr('coach.teamOutgoingInvitesEyebrow') }}</p>
          <ul class="mt__requests">
            <li v-for="p in outgoingCoachInvites" :key="p.id" class="mt__request">
              <div class="mt__req-main">
                <strong class="break-anywhere">{{ p.coachUsername }}</strong>
                <span class="tm-xs tm-muted tm-num">#{{ p.coachOsuUserId }} · {{ formatDateTime(p.createdAt) }} UTC+8</span>
                <p v-if="p.message" class="mt__req-msg">“{{ p.message }}”</p>
              </div>
              <div class="mt__req-actions">
                <TmButton
                  size="sm"
                  variant="ghost"
                  :loading="busy === `cp-cancel-${p.id}`"
                  :disabled="!!busy"
                  @click="cancelCoachProposal(p)"
                >
                  {{ tr('coach.cancelBtn') }}
                </TmButton>
              </div>
            </li>
          </ul>
        </div>
      </template>
    </div>

    <!-- Captain: join requests -->
    <div v-if="isCaptain && (pendingRequests.length || pastRequests.length)" class="mt__block">
      <p class="tm-eyebrow">{{ tr('team.panel.joinRequestsEyebrow') }} <span v-if="pendingRequests.length" class="mt__count tm-num">{{ pendingRequests.length }}</span></p>
      <ul v-if="pendingRequests.length" class="mt__requests">
        <li v-for="r in pendingRequests" :key="r.id" class="mt__request">
          <div class="mt__req-main">
            <strong class="break-anywhere">{{ r.username }}</strong>
            <span class="tm-xs tm-muted tm-num">#{{ r.osuUserId }} · {{ formatDateTime(r.createdAt) }}</span>
            <p v-if="r.message" class="mt__req-msg">“{{ r.message }}”</p>
          </div>
          <div class="mt__req-actions">
            <TmButton
              size="sm"
              variant="primary"
              :disabled="!editable || !regOpen || full || !!busy"
              :loading="busy === `jr-${r.id}`"
              @click="decide(r, 'APPROVE')"
            >
              {{ tr('team.panel.approve') }}
            </TmButton>
            <TmButton size="sm" variant="ghost" :disabled="!regOpen || !!busy" @click="decide(r, 'REJECT')">{{ tr('team.panel.reject') }}</TmButton>
          </div>
        </li>
      </ul>
      <p v-else class="tm-sm tm-muted">{{ tr('team.panel.noPendingRequests') }}</p>
      <p v-if="pendingRequests.length && full" class="tm-xs mt__warn">{{ tr('team.panel.fullWarn') }}</p>
      <details v-if="pastRequests.length" class="mt__history">
        <summary class="tm-xs">{{ tr('team.panel.processedSummary', { count: pastRequests.length }) }}</summary>
        <ul>
          <li v-for="r in pastRequests" :key="r.id" class="tm-xs">
            {{ r.username }} · <StatusStamp :label="joinRequestStatusLabel(r.status, tr)" :kind="JOIN_REQUEST_STATUS_KIND[r.status] || 'muted'" size="sm" />
          </li>
        </ul>
      </details>
    </div>

    <!-- Captain: invite -->
    <div v-if="canInvite" class="mt__block">
      <p class="tm-eyebrow">{{ tr('team.panel.inviteEyebrow') }}</p>
      <el-form class="mt__invite" @submit.prevent="sendInvite">
        <el-form-item :error="invite.fieldErrors.osuUserId" class="mt__invite-id">
          <el-input-number v-model="invite.osuUserId" :min="1" :step="1" step-strictly :controls="false" :placeholder="tr('common.playerId')" style="width: 100%" />
        </el-form-item>
        <el-form-item :error="invite.fieldErrors.username" class="mt__invite-name">
          <el-input v-model="invite.username" maxlength="64" :placeholder="tr('common.usernameOptional')" />
        </el-form-item>
        <TmButton type="submit" variant="secondary" icon-left="plus" :loading="busy === 'invite'" :disabled="full">{{ tr('team.panel.inviteBtn') }}</TmButton>
      </el-form>
      <p class="tm-xs tm-muted">{{ tr('team.panel.inviteHint') }}</p>
      <p v-if="full" class="tm-xs mt__warn">{{ tr('team.panel.inviteFullWarn', { max: maxSize }) }}</p>
      <el-alert v-if="invite.error" type="error" :title="invite.error" :closable="false" show-icon />
      <CopyField :value="shareUrl" :label="tr('team.panel.shareLabel')" />
    </div>

    <p v-if="!editable && team.status !== 'WITHDRAWN'" class="mt__locked tm-xs">
      <TmIcon name="lock" :size="13" /> {{ tr('team.panel.lockedApproved') }}
    </p>
    <p v-else-if="editable && !regOpen && isCaptain" class="mt__locked tm-xs">
      <TmIcon name="lock" :size="13" /> {{ tr('team.panel.lockedRegClosed') }}
    </p>

    <!-- Actions -->
    <footer class="mt__actions">
      <template v-if="isCaptain">
        <el-tooltip v-if="canSubmit" :disabled="sizeOk" :content="tr('team.panel.needSizeTooltip', { min: minSize, max: maxSize })" placement="top">
          <span>
            <TmButton variant="primary" icon-right="arrowRight" :disabled="!sizeOk || !!busy" :loading="busy === 'submit'" @click="submit">
              {{ team.status === 'REJECTED' ? tr('team.panel.resubmitReview') : tr('team.panel.submitReview') }}
            </TmButton>
          </span>
        </el-tooltip>
        <TmButton v-if="canEdit" variant="secondary" icon-left="pencil" :disabled="!!busy" @click="openEdit">{{ tr('team.panel.editInfo') }}</TmButton>
        <TmButton v-if="canWithdraw" variant="danger" :disabled="!!busy" :loading="busy === 'withdraw'" @click="withdraw">{{ tr('team.panel.withdrawTeam') }}</TmButton>
      </template>
      <TmButton v-else-if="editable && regOpen" variant="danger" icon-left="logout" :disabled="!!busy" :loading="busy === 'leave'" @click="leave">{{ tr('team.panel.leaveTeam') }}</TmButton>
    </footer>

    <el-dialog v-model="edit.open" :title="tr('team.panel.editTitle')" :width="isMobile ? '94%' : '480px'" append-to-body>
      <el-form label-position="top" @submit.prevent="saveEdit">
        <el-form-item :label="tr('team.create.name')" required :error="edit.fieldErrors.name">
          <el-input v-model="edit.name" maxlength="80" show-word-limit />
        </el-form-item>
        <el-form-item :label="tr('team.panel.editTag')" :error="edit.fieldErrors.tag">
          <el-input v-model="edit.tag" maxlength="12" show-word-limit />
        </el-form-item>
        <el-form-item :label="tr('team.panel.editDesc')" :error="edit.fieldErrors.description">
          <el-input v-model="edit.description" type="textarea" :rows="3" maxlength="500" show-word-limit />
        </el-form-item>
        <el-alert v-if="edit.error" type="error" :title="edit.error" :closable="false" show-icon />
      </el-form>
      <template #footer>
        <div class="mt__dlg-foot">
          <TmButton variant="ghost" @click="edit.open = false">{{ tr('common.cancel') }}</TmButton>
          <TmButton variant="primary" :loading="edit.saving" @click="saveEdit">{{ tr('common.save') }}</TmButton>
        </div>
      </template>
    </el-dialog>
  </section>
</template>

<style scoped>
.mt {
  position: relative;
  display: flex;
  flex-direction: column;
  gap: 14px;
  padding: 22px 22px 20px 26px;
  overflow: hidden;
}

.mt::before {
  content: '';
  position: absolute;
  inset: 0 auto 0 0;
  width: 5px;
  background: var(--border-strong);
}

.mt.is-approved::before {
  background: var(--success);
}

.mt.is-pending::before,
.mt.is-waitlisted::before {
  background: var(--warning);
}

.mt.is-rejected::before {
  background: var(--danger);
}

.mt.is-draft::before {
  background: var(--accent);
}

.mt__head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
}

.mt__title {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px 10px;
  min-width: 0;
}

.mt__tag {
  padding: 3px 8px;
  border-radius: var(--radius-stamp);
  background: var(--surface-inverse);
  color: var(--text-inverse);
  font-weight: 700;
  font-size: 0.8125rem;
}

.mt__name {
  font-size: 1.375rem;
  font-weight: 800;
  letter-spacing: -0.01em;
}

.mt__name.has-cjk {
  letter-spacing: normal;
}

.mt__you {
  padding: 1px 6px;
  border-radius: var(--radius-stamp);
  background: var(--signal);
  color: var(--text-on-signal);
  font-size: 0.75rem;
  font-weight: 700;
}

.mt__status {
  color: var(--text-secondary);
}

.mt__desc {
  font-size: 0.875rem;
  color: var(--text-muted);
  overflow-wrap: anywhere;
}

.mt__review {
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding: 10px 12px;
  border-radius: var(--radius-control);
  background: var(--danger-bg);
  border: 1px solid var(--danger-border);
  color: var(--danger-text);
  font-size: 0.875rem;
  overflow-wrap: anywhere;
}

.mt.is-approved .mt__review,
.mt.is-waitlisted .mt__review,
.mt.is-pending .mt__review {
  background: var(--surface-2);
  border-color: var(--border);
  color: var(--text-secondary);
}

.mt__size {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  padding: 10px 12px;
  border-radius: var(--radius-control);
  background: var(--surface-2);
  font-size: 0.875rem;
}

.mt__size.is-bad {
  background: var(--warning-bg);
  color: var(--warning-text);
}

.mt__size-hint {
  margin-left: auto;
  font-weight: 700;
}

.mt__roster {
  display: flex;
  flex-direction: column;
  border-top: 1px solid var(--border);
}

.mt__member {
  display: grid;
  grid-template-columns: 34px minmax(0, 1fr) auto auto;
  align-items: center;
  gap: 12px;
  padding: 10px 0;
  border-bottom: 1px solid var(--border);
}

.mt__member.is-invited {
  opacity: 0.75;
}

.mt__mono {
  display: grid;
  place-items: center;
  width: 34px;
  height: 34px;
  border-radius: 8px;
  background: var(--surface-3);
  color: var(--text-secondary);
  font-weight: 700;
  font-size: 0.75rem;
}

.mt__member:first-child .mt__mono {
  background: var(--signal);
  color: var(--text-on-signal);
}

.mt__mname {
  display: flex;
  flex-direction: column;
  min-width: 0;
}

.mt__mname a {
  font-weight: 600;
  color: var(--text);
}

.mt__mname a:hover {
  color: var(--accent-text);
}

.mt__mfig {
  display: flex;
  flex-direction: column;
  align-items: flex-end;
}

.mt__block {
  display: flex;
  flex-direction: column;
  gap: 10px;
  padding-top: 4px;
}

.mt__coach {
  border-top: 1px dashed var(--border-strong);
  padding-top: 12px;
}

.mt__coach-card {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 10px 12px;
  padding: 10px 12px;
  border-radius: var(--radius-control);
  background: var(--surface-2);
  border: 1px solid var(--border);
}

.mt__coach-card .mt__mname {
  flex: 1 1 140px;
}

.mt__coach-mono {
  background: var(--surface-inverse);
  color: var(--text-inverse);
}

.mt__coach-empty {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 8px 12px;
  padding: 10px 12px;
  border-radius: var(--radius-control);
  border: 1px dashed var(--border-strong);
  background: var(--surface-2);
}

.mt__coach-proposals {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.mt__count {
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

.mt__requests {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.mt__request {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  padding: 10px 12px;
  border-radius: var(--radius-control);
  border: 1px solid var(--border);
  background: var(--surface-2);
}

.mt__req-main {
  display: flex;
  flex-direction: column;
  min-width: 0;
  flex: 1 1 200px;
}

.mt__req-msg {
  margin-top: 4px;
  font-size: 0.8125rem;
  color: var(--text-secondary);
  overflow-wrap: anywhere;
}

.mt__req-actions {
  display: flex;
  gap: 6px;
}

.mt__history summary {
  cursor: pointer;
  color: var(--text-muted);
}

.mt__history ul {
  display: flex;
  flex-direction: column;
  gap: 4px;
  margin-top: 6px;
}

.mt__invite {
  display: grid;
  grid-template-columns: minmax(0, 1fr) minmax(0, 1fr) auto;
  gap: 8px;
  align-items: start;
}

.mt__invite :deep(.el-form-item) {
  margin-bottom: 0;
}

.mt__warn {
  color: var(--warning-text);
}

.mt__locked {
  display: flex;
  align-items: center;
  gap: 6px;
  color: var(--text-muted);
}

.mt__actions {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  padding-top: 6px;
}

.mt__actions:empty {
  display: none;
}

.mt__dlg-foot {
  display: flex;
  justify-content: flex-end;
  gap: 8px;
}

@media (max-width: 560px) {
  .mt {
    padding: 18px 16px 16px 20px;
  }

  .mt__member {
    grid-template-columns: 34px minmax(0, 1fr) auto;
  }

  .mt__member > :last-child:not(.mt__mfig) {
    grid-column: 2 / -1;
    justify-self: start;
  }

  .mt__invite {
    grid-template-columns: minmax(0, 1fr);
  }
}
</style>
