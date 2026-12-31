<script setup lang="ts">
import { useRegistrationWindow } from '@/composables/useRegistrationWindow'
import type { PropType } from 'vue'
import type { TournamentDetail, MyJoinRequestView } from '@/api/types'
import type { RouteLocationRaw } from 'vue-router'
import type { ApiId } from '@/api'
import { computed, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { ElMessage } from 'element-plus'
import { teams as teamsApi } from '@/api'
import { errorMessage, toApiError } from '@/api/client'
import { useAsync } from '@/composables/useAsync'
import { useIsMobile } from '@/composables/useMediaQuery'
import { formatDecimal, formatNumber } from '@/utils/format'
import { JOIN_REQUEST_STATUS_KIND, OSU_USER_URL, joinRequestStatusLabel } from '@/utils/labels'
import StatusStamp from '@/components/StatusStamp.vue'
import TmButton from '@/components/TmButton.vue'
import TmIcon from '@/components/TmIcon.vue'
import ErrorState from '@/components/ErrorState.vue'
import LoadingSkeleton from '@/components/LoadingSkeleton.vue'

/**
 * Team detail drawer with members and the join-request action.
 * Join eligibility is advisory only; the backend (403/409) is authoritative.
 */
const props = defineProps({
  modelValue: { type: Boolean, default: false },
  teamId: { type: [Number, String, null], default: null },
  tournament: { type: Object as PropType<TournamentDetail>, required: true },
  authenticated: { type: Boolean, default: false },
  hasTeam: { type: Boolean, default: false },
  myRequests: { type: Array as PropType<MyJoinRequestView[]>, default: () => [] },
  loginTo: { type: [Object, String] as PropType<RouteLocationRaw | null>, default: null },
})
const emit = defineEmits(['update:modelValue', 'changed'])

const { t } = useI18n()
const isMobile = useIsMobile()
const req = useAsync((id: ApiId, signal: AbortSignal) => teamsApi.get(id, { signal }))
const team = computed(() => {
  const result = req.data.value
  return result && result.id === Number(props.teamId) && result.tournamentId === props.tournament.id ? result : null
})
let generation = 0

const message = ref('')
const joining = ref(false)
const joinError = ref('')

watch(
  [() => props.modelValue, () => props.teamId, () => props.tournament.id],
  ([open, id]) => {
    generation++
    req.reset()
    joining.value = false
    if (open && id) {
      message.value = ''
      joinError.value = ''
      req.run(id)
    }
  },
  { immediate: true, flush: 'sync' },
)

const members = computed(() =>
  team.value && Array.isArray(team.value.members) ? team.value.members.filter((m) => m.status === 'ACTIVE') : [],
)
const maxSize = computed(() => props.tournament.teamMaxSize ?? 4)
const minSize = computed(() => props.tournament.teamMinSize ?? 2)
const RECRUITING = ['DRAFT', 'PENDING', 'WAITLISTED', 'REJECTED']

/** Teams under review are hidden from outsiders (404); a known ID can still receive a join request. */
const limited = computed(() => !team.value && !!req.error.value && [403, 404].includes(req.error.value.status))
const targetId = computed(() => (props.teamId ? Number(props.teamId) : null))

const myRequest = computed(() => {
  if (!targetId.value) return null
  return props.myRequests.find((r) => Number(r.teamId) === Number(targetId.value)) || null
})
const myRequestStatus = computed(() => team.value?.myJoinRequestStatus || myRequest.value?.status || null)
const isMember = computed(() => !!team.value?.myRole)

const windowState = useRegistrationWindow(computed(() => props.tournament))
const block = computed(() => {
  const tm = team.value
  if (!tm && !limited.value) return ''
  if (!props.authenticated) return 'login'
  if (isMember.value) return tm?.myRole === 'INVITED' ? t('team.drawer.blockInvited') : t('team.drawer.blockAlreadyIn')
  if (props.hasTeam) return t('team.drawer.blockOtherTeam')
  if (props.tournament.icpcRosterLocked) return t('errors.codes.ICPC_ROSTER_LOCKED')
  if (windowState.value !== 'open') return t('team.drawer.blockNotReg')
  if (tm && !RECRUITING.includes(tm.status)) return tm.status === 'APPROVED' ? t('team.drawer.blockApproved') : t('team.drawer.blockClosed')
  if (tm && members.value.length >= maxSize.value) return t('team.drawer.blockFull')
  if (myRequestStatus.value === 'PENDING') return t('team.drawer.blockPending')
  return ''
})

async function join() {
  joinError.value = ''
  if (message.value.length > 500) {
    joinError.value = t('team.drawer.msgMax')
    return
  }
  const id = targetId.value
  if (!id || joining.value || block.value || !props.modelValue || (!team.value && !limited.value)) return
  const version = generation
  joining.value = true
  try {
    await teamsApi.createJoinRequest(id, { tournamentId: props.tournament.id, message: message.value.trim() || null })
    if (version !== generation) return
    ElMessage.success(t('team.drawer.requestSent'))
    message.value = ''
    emit('changed')
    if (team.value) req.run(id)
  } catch (error) {
    if (version !== generation) return
    const err = toApiError(error)
    joinError.value = errorMessage(err, t('team.drawer.requestFailed'))
    if (err.status === 409) emit('changed')
  } finally {
    if (version === generation) joining.value = false
  }
}
</script>

<template>
  <el-drawer
    :model-value="modelValue"
    :size="isMobile ? '100%' : '440px'"
    :title="team ? team.name : t('team.drawer.title')"
    append-to-body
    @update:model-value="emit('update:modelValue', $event)"
  >
    <LoadingSkeleton v-if="req.loading.value && !team" :count="5" />
    <ErrorState v-else-if="req.error.value && !team && !limited" :title="t('team.drawer.loadError')" :error="req.error.value" @retry="teamId != null && req.run(teamId)" />
    <div v-else-if="team || limited" class="td">
      <template v-if="team">
      <div class="td__head">
        <span v-if="team.tag" class="td__tag tm-num">{{ team.tag }}</span>
        <StatusStamp type="team" :status="team.status" size="sm" />
        <span class="tm-xs tm-muted">{{ t('team.drawer.captainLabel') }} <strong>{{ team.captainUsername || '—' }}</strong></span>
        <span v-if="team.coach" class="td__coach tm-xs tm-muted">
          <StatusStamp kind="accent" :label="t('common.coach')" size="sm" />
          <a
            v-if="OSU_USER_URL(team.coach.osuUserId)"
            :href="OSU_USER_URL(team.coach.osuUserId) ?? undefined"
            target="_blank"
            rel="noopener noreferrer"
          ><strong>{{ team.coach.username }}</strong></a>
          <strong v-else>{{ team.coach.username }}</strong>
        </span>
      </div>
      <p v-if="team.description" class="td__desc">{{ team.description }}</p>

      <div>
        <p class="tm-eyebrow td__eyebrow">
          {{ t('team.drawer.membersEyebrow', { count: members.length, max: maxSize }) }}
          <span class="tm-muted">{{ t('team.drawer.minSize', { min: minSize }) }}</span>
        </p>
        <ul class="td__members">
          <li v-for="m in members" :key="m.id">
            <span class="td__mono tm-num" aria-hidden="true">{{ String(m.username || '?').slice(0, 2).toUpperCase() }}</span>
            <span class="td__mname">
              <a v-if="OSU_USER_URL(m.osuUserId)" :href="OSU_USER_URL(m.osuUserId) ?? undefined" target="_blank" rel="noopener noreferrer" class="break-anywhere">{{ m.username }}</a>
              <span class="tm-xs tm-muted">{{ m.captain || m.memberRole === 'CAPTAIN' ? t('common.captain') : t('common.member') }}</span>
            </span>
            <span class="td__fig tm-num tm-xs">
              #{{ formatNumber(m.rank) }}<br /><span class="tm-muted">BWS {{ formatDecimal(m.bwsScore) }}</span>
            </span>
          </li>
        </ul>
        <p v-if="!members.length" class="tm-sm tm-muted">{{ t('team.drawer.noMembers') }}</p>
      </div>

      </template>
      <div v-else class="td__limited">
        <TmIcon name="lock" :size="20" />
        <div>
          <p class="td__limited-title">{{ t('team.drawer.limitedTitle', { id: teamId }) }}</p>
          <p class="tm-sm tm-secondary">{{ t('team.drawer.limitedDesc') }}</p>
        </div>
      </div>

      <section class="td__join">
        <p class="tm-eyebrow">{{ t('team.drawer.joinEyebrow') }}</p>
        <div v-if="myRequestStatus" class="td__mine">
          {{ t('team.drawer.myRequest') }}<StatusStamp :kind="JOIN_REQUEST_STATUS_KIND[myRequestStatus] || 'neutral'" :label="joinRequestStatusLabel(myRequestStatus, t)" size="sm" />
        </div>
        <template v-if="block === 'login'">
          <p class="tm-sm tm-secondary">{{ t('team.drawer.loginPrompt') }}</p>
          <TmButton variant="primary" icon-left="login" :to="loginTo">{{ t('nav.login') }}</TmButton>
        </template>
        <p v-else-if="block" class="td__block tm-sm">{{ block }}</p>
        <el-form v-else label-position="top" @submit.prevent="join">
          <el-form-item :label="t('team.drawer.msgLabel')">
            <el-input v-model="message" type="textarea" :rows="3" maxlength="500" show-word-limit :placeholder="t('team.drawer.msgPlaceholder')" />
          </el-form-item>
          <TmButton type="submit" variant="primary" block icon-right="arrowRight" :loading="joining">{{ t('team.drawer.sendRequest') }}</TmButton>
        </el-form>
        <el-alert v-if="joinError" type="error" :title="joinError" :closable="false" show-icon class="td__err" />
      </section>
    </div>
  </el-drawer>
</template>

<style scoped>
.td {
  display: flex;
  flex-direction: column;
  gap: 18px;
}

.td__head {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px 10px;
}

.td__coach {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}

.td__coach a {
  color: var(--text);
}

.td__coach a:hover {
  color: var(--accent-text);
}

.td__tag {
  padding: 2px 8px;
  border-radius: var(--radius-stamp);
  background: var(--surface-inverse);
  color: var(--text-inverse);
  font-weight: 700;
  font-size: 0.8125rem;
}

.td__desc {
  color: var(--text-secondary);
  font-size: 0.875rem;
  overflow-wrap: anywhere;
}

.td__eyebrow {
  margin-bottom: 8px;
}

.td__members {
  display: flex;
  flex-direction: column;
  border-top: 1px solid var(--border);
}

.td__members li {
  display: grid;
  grid-template-columns: 32px minmax(0, 1fr) auto;
  gap: 10px;
  align-items: center;
  padding: 9px 0;
  border-bottom: 1px solid var(--border);
}

.td__mono {
  display: grid;
  place-items: center;
  width: 32px;
  height: 32px;
  border-radius: 8px;
  background: var(--surface-3);
  font-weight: 700;
  font-size: 0.75rem;
  color: var(--text-secondary);
}

.td__mname {
  display: flex;
  flex-direction: column;
  min-width: 0;
}

.td__mname a {
  font-weight: 600;
  color: var(--text);
}

.td__fig {
  text-align: right;
}

.td__join {
  display: flex;
  flex-direction: column;
  gap: 10px;
  padding: 14px;
  border-radius: var(--radius-panel);
  background: var(--surface-2);
  border: 1px solid var(--border);
}

.td__mine {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 0.875rem;
}

.td__block {
  color: var(--text-secondary);
}

.td__limited {
  display: flex;
  gap: 12px;
  padding: 14px;
  border-radius: var(--radius-panel);
  border: 1px dashed var(--border-strong);
  color: var(--text-muted);
}

.td__limited-title {
  font-weight: 700;
  color: var(--text);
  margin-bottom: 4px;
}

.td__err {
  margin-top: 4px;
}
</style>
