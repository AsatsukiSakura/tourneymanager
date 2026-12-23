<script setup>
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { teams as teamsApi } from '@/api'
import { errorMessage, toApiError } from '@/api/client'
import { useAsync } from '@/composables/useAsync'
import { useIsMobile } from '@/composables/useMediaQuery'
import { formatDecimal, formatNumber } from '@/utils/format'
import { OSU_USER_URL } from '@/utils/labels'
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
  tournament: { type: Object, required: true },
  authenticated: { type: Boolean, default: false },
  hasTeam: { type: Boolean, default: false },
  myRequests: { type: Array, default: () => [] },
  loginTo: { type: [Object, String], default: null },
})
const emit = defineEmits(['update:modelValue', 'changed'])

const isMobile = useIsMobile()
const req = useAsync((id, signal) => teamsApi.get(id, { signal }))
const team = computed(() => req.data.value)

const message = ref('')
const joining = ref(false)
const joinError = ref('')

watch(
  () => [props.modelValue, props.teamId],
  ([open, id]) => {
    if (open && id) {
      message.value = ''
      joinError.value = ''
      req.run(id)
    }
  },
  { immediate: true },
)

const members = computed(() =>
  team.value && Array.isArray(team.value.members) ? team.value.members.filter((m) => m.status === 'ACTIVE') : [],
)
const maxSize = computed(() => props.tournament.teamMaxSize ?? 4)
const minSize = computed(() => props.tournament.teamMinSize ?? 2)
const RECRUITING = ['DRAFT', 'PENDING', 'WAITLISTED', 'REJECTED']

/** Teams under review are hidden from outsiders (404); a known ID can still receive a join request. */
const limited = computed(() => !team.value && !!req.error.value && [403, 404].includes(req.error.value.status))
const targetId = computed(() => (team.value ? team.value.id : props.teamId ? Number(props.teamId) : null))

const myRequest = computed(() => {
  if (!targetId.value) return null
  return props.myRequests.find((r) => Number(r.teamId) === Number(targetId.value)) || null
})
const myRequestStatus = computed(() => team.value?.myJoinRequestStatus || myRequest.value?.status || null)
const isMember = computed(() => !!team.value?.myRole)

const block = computed(() => {
  const tm = team.value
  if (!tm && !limited.value) return ''
  if (!props.authenticated) return 'login'
  if (isMember.value) return team.value.myRole === 'INVITED' ? '你已收到该队伍的邀请，请在「我的邀请」中接受' : '你已在该队伍中'
  if (props.hasTeam) return '你已加入本赛事的其他队伍'
  if (props.tournament.status !== 'REGISTRATION') return '赛事不在报名阶段，无法申请入队'
  if (tm && !RECRUITING.includes(tm.status)) return tm.status === 'APPROVED' ? '该队伍已通过审核，成员已锁定' : '该队伍当前不接受申请'
  if (tm && members.value.length >= maxSize.value) return '队伍人数已满'
  if (myRequestStatus.value === 'PENDING') return '你的申请正在等待队长处理'
  return ''
})

async function join() {
  joinError.value = ''
  if (message.value.length > 500) {
    joinError.value = '留言不超过 500 字'
    return
  }
  const id = targetId.value
  if (!id) return
  joining.value = true
  try {
    await teamsApi.createJoinRequest(id, { message: message.value.trim() || null })
    ElMessage.success('申请已发送，等待队长处理')
    message.value = ''
    emit('changed')
    if (team.value) req.run(id)
  } catch (error) {
    const err = toApiError(error)
    joinError.value = errorMessage(err, '申请失败')
    if (err.status === 409) emit('changed')
  } finally {
    joining.value = false
  }
}

const REQUEST_LABELS = { PENDING: '等待处理', APPROVED: '已同意', REJECTED: '已拒绝', CANCELLED: '已取消' }
const REQUEST_KIND = { PENDING: 'warning', APPROVED: 'success', REJECTED: 'danger', CANCELLED: 'muted' }
</script>

<template>
  <el-drawer
    :model-value="modelValue"
    :size="isMobile ? '100%' : '440px'"
    :title="team ? team.name : '队伍详情'"
    append-to-body
    @update:model-value="emit('update:modelValue', $event)"
  >
    <LoadingSkeleton v-if="req.loading.value && !team" :count="5" />
    <ErrorState v-else-if="req.error.value && !team && !limited" title="无法加载队伍" :error="req.error.value" @retry="req.run(teamId)" />
    <div v-else-if="team || limited" class="td">
      <template v-if="team">
      <div class="td__head">
        <span v-if="team.tag" class="td__tag tm-num">{{ team.tag }}</span>
        <StatusStamp type="team" :status="team.status" size="sm" />
        <span class="tm-xs tm-muted">队长 <strong>{{ team.captainUsername || '—' }}</strong></span>
      </div>
      <p v-if="team.description" class="td__desc">{{ team.description }}</p>

      <div>
        <p class="tm-eyebrow td__eyebrow">
          成员 MEMBERS · <span class="tm-num">{{ members.length }}/{{ maxSize }}</span>
          <span class="tm-muted">（至少 {{ minSize }}）</span>
        </p>
        <ul class="td__members">
          <li v-for="m in members" :key="m.id">
            <span class="td__mono tm-num" aria-hidden="true">{{ String(m.username || '?').slice(0, 2).toUpperCase() }}</span>
            <span class="td__mname">
              <a v-if="OSU_USER_URL(m.osuUserId)" :href="OSU_USER_URL(m.osuUserId)" target="_blank" rel="noopener noreferrer" class="break-anywhere">{{ m.username }}</a>
              <span class="tm-xs tm-muted">{{ m.captain || m.memberRole === 'CAPTAIN' ? '队长' : '队员' }}</span>
            </span>
            <span class="td__fig tm-num tm-xs">
              #{{ formatNumber(m.rank) }}<br /><span class="tm-muted">BWS {{ formatDecimal(m.bwsScore) }}</span>
            </span>
          </li>
        </ul>
        <p v-if="!members.length" class="tm-sm tm-muted">暂无公开成员信息。</p>
      </div>

      </template>
      <div v-else class="td__limited">
        <TmIcon name="lock" :size="20" />
        <div>
          <p class="td__limited-title">队伍 <span class="tm-num">#{{ teamId }}</span> 尚未公开</p>
          <p class="tm-sm tm-secondary">该队伍正在审核或已退出，仅对成员与工作人员可见。草稿阶段的队伍会显示在「招募中」列表。</p>
        </div>
      </div>

      <section class="td__join">
        <p class="tm-eyebrow">申请加入 JOIN</p>
        <div v-if="myRequestStatus" class="td__mine">
          我的申请：<StatusStamp :kind="REQUEST_KIND[myRequestStatus] || 'neutral'" :label="REQUEST_LABELS[myRequestStatus] || myRequestStatus" size="sm" />
        </div>
        <template v-if="block === 'login'">
          <p class="tm-sm tm-secondary">登录后可以申请加入队伍。</p>
          <TmButton variant="primary" icon-left="login" :to="loginTo">登录</TmButton>
        </template>
        <p v-else-if="block" class="td__block tm-sm">{{ block }}</p>
        <el-form v-else label-position="top" @submit.prevent="join">
          <el-form-item label="给队长的留言（可选）">
            <el-input v-model="message" type="textarea" :rows="3" maxlength="500" show-word-limit placeholder="介绍一下自己：排名、擅长的 mod、可参赛时间…" />
          </el-form-item>
          <TmButton type="submit" variant="primary" block icon-right="arrowRight" :loading="joining">发送申请</TmButton>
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
