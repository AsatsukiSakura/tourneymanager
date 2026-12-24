<script setup>
import { computed, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { teams as teamsApi } from '@/api'
import { errorMessage, toApiError } from '@/api/client'
import { useAuthStore } from '@/stores/auth'
import { useIsMobile } from '@/composables/useMediaQuery'
import { confirmAction, toastError } from '@/components/console/consoleContext'
import { formatDateTime, formatDecimal, formatNumber } from '@/utils/format'
import { OSU_USER_URL } from '@/utils/labels'
import StatusStamp from '@/components/StatusStamp.vue'
import TmButton from '@/components/TmButton.vue'
import TmIcon from '@/components/TmIcon.vue'
import CopyField from '@/components/console/CopyField.vue'

/** "My team" panel: status, roster, captain tools, join-request inbox, member leave. */
const props = defineProps({
  team: { type: Object, required: true },
  tournament: { type: Object, required: true },
})
const emit = defineEmits(['changed'])

const auth = useAuthStore()
const isMobile = useIsMobile()
const team = computed(() => props.team)
const t = computed(() => props.tournament)

const EDITABLE = ['DRAFT', 'PENDING', 'WAITLISTED', 'REJECTED']
const isCaptain = computed(
  () => team.value.myRole === 'CAPTAIN' || (auth.user && Number(auth.user.osuUserId) === Number(team.value.captainOsuUserId)),
)
const editable = computed(() => EDITABLE.includes(team.value.status))
const regOpen = computed(() => t.value.status === 'REGISTRATION')
const archived = computed(() => t.value.status === 'ARCHIVED')
const minSize = computed(() => t.value.teamMinSize ?? 2)
const maxSize = computed(() => t.value.teamMaxSize ?? 4)

const members = computed(() => (Array.isArray(team.value.members) ? team.value.members.filter((m) => m.status !== 'REMOVED') : []))
const active = computed(() => members.value.filter((m) => m.status === 'ACTIVE'))
const invited = computed(() => members.value.filter((m) => m.status === 'INVITED'))
const sortedMembers = computed(() =>
  [...members.value].sort((a, b) => {
    const w = (m) => (m.captain || m.memberRole === 'CAPTAIN' ? 0 : m.status === 'ACTIVE' ? 1 : 2)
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
const canSubmit = computed(() => isCaptain.value && ['DRAFT', 'REJECTED'].includes(team.value.status) && !archived.value)
const canWithdraw = computed(
  () => isCaptain.value && team.value.status !== 'WITHDRAWN' && team.value.status !== 'DRAFT' && ['REGISTRATION', 'QUALIFIERS'].includes(t.value.status),
)
const canEdit = computed(() => isCaptain.value && editable.value && !archived.value)
const canInvite = computed(() => isCaptain.value && editable.value && regOpen.value)
const full = computed(() => active.value.length >= maxSize.value)

const shareUrl = computed(() =>
  typeof window !== 'undefined' ? `${window.location.origin}/tournaments/${t.value.id}/teams?team=${team.value.id}` : '',
)

const STATUS_COPY = {
  DRAFT: '草稿：邀请队员凑齐人数后提交审核。',
  PENDING: '已提交审核，等待主办处理。期间仍可调整成员。',
  APPROVED: '审核通过！队伍已进入正式名单，成员已锁定。',
  WAITLISTED: '已进入候补，如有空位将递补。',
  REJECTED: '审核未通过，可根据备注调整后重新提交。',
  WITHDRAWN: '队伍已退赛。',
}

const busy = ref('')

async function run(key, fn, success, fallback) {
  busy.value = key
  try {
    await fn()
    if (success) ElMessage.success(success)
  } catch (error) {
    toastError(error, fallback)
  } finally {
    busy.value = ''
    emit('changed')
  }
}

async function submit() {
  const ok = await confirmAction(`提交后由主办审核。当前 ${active.value.length} 名正式成员（要求 ${minSize.value}–${maxSize.value}）。`, '提交审核', {
    confirmText: '提交审核',
    type: 'info',
  })
  if (ok) run('submit', () => teamsApi.submit(team.value.id), '已提交审核', '提交失败')
}

async function withdraw() {
  const ok = await confirmAction('退赛后队伍将从名单中移除且无法撤销。确定退赛？', '队伍退赛', { confirmText: '确认退赛' })
  if (ok) run('withdraw', () => teamsApi.withdraw(team.value.id), '队伍已退赛', '退赛失败')
}

async function leave() {
  const ok = await confirmAction(`确定离开「${team.value.name}」？离队后需要重新申请或被邀请才能加入。`, '离开队伍', { confirmText: '离开' })
  if (ok) run('leave', () => teamsApi.leave(team.value.id), '已离开队伍', '离队失败')
}

async function removeMember(m) {
  const invitedOnly = m.status === 'INVITED'
  const ok = await confirmAction(
    invitedOnly ? `撤回对 ${m.username} 的邀请？` : `将 ${m.username} 移出队伍？`,
    invitedOnly ? '撤回邀请' : '移除成员',
    { confirmText: invitedOnly ? '撤回' : '移除' },
  )
  if (ok) run(`rm-${m.id}`, () => teamsApi.removeMember(team.value.id, m.id), invitedOnly ? '已撤回邀请' : '成员已移除', '操作失败')
}

function decide(r, decision) {
  run(
    `jr-${r.id}`,
    () => teamsApi.reviewJoinRequest(team.value.id, r.id, { decision }),
    decision === 'APPROVE' ? `${r.username} 已加入队伍` : '已拒绝申请',
    '处理申请失败',
  )
}

/* -------------------------------------------------------------- invite */
const invite = reactive({ osuUserId: null, username: '', error: '', fieldErrors: {} })
async function sendInvite() {
  invite.error = ''
  invite.fieldErrors = {}
  const id = Number(invite.osuUserId)
  if (!Number.isInteger(id) || id <= 0) {
    invite.fieldErrors = { osuUserId: '请填写对方的 osu! 用户 ID' }
    return
  }
  busy.value = 'invite'
  try {
    await teamsApi.invite(team.value.id, { osuUserId: id, username: invite.username.trim() || null })
    ElMessage.success('邀请已发送，对方登录后可在本页接受')
    invite.osuUserId = null
    invite.username = ''
    emit('changed')
  } catch (error) {
    const err = toApiError(error)
    invite.fieldErrors = err.fieldErrors || {}
    invite.error = errorMessage(err, '邀请失败')
  } finally {
    busy.value = ''
  }
}

/* ---------------------------------------------------------------- edit */
const edit = reactive({ open: false, name: '', tag: '', description: '', error: '', fieldErrors: {}, saving: false })
function openEdit() {
  Object.assign(edit, {
    open: true,
    name: team.value.name || '',
    tag: team.value.tag || '',
    description: team.value.description || '',
    error: '',
    fieldErrors: {},
  })
}
async function saveEdit() {
  edit.error = ''
  edit.fieldErrors = {}
  const name = edit.name.trim()
  if (!name) {
    edit.fieldErrors = { name: '请填写队伍名称' }
    return
  }
  edit.saving = true
  try {
    await teamsApi.update(team.value.id, { name, tag: edit.tag.trim() || null, description: edit.description.trim() || null })
    ElMessage.success('队伍信息已更新')
    edit.open = false
    emit('changed')
  } catch (error) {
    const err = toApiError(error)
    edit.fieldErrors = err.fieldErrors || {}
    edit.error = errorMessage(err, '保存失败')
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
        <h3 class="mt__name break-anywhere">{{ team.name }}</h3>
        <span v-if="isCaptain" class="mt__you">队长</span>
      </div>
      <StatusStamp type="team" :status="team.status" size="lg" />
    </header>

    <p class="mt__status">{{ STATUS_COPY[team.status] || '' }}</p>
    <p v-if="team.description" class="mt__desc">{{ team.description }}</p>
    <p v-if="team.reviewNote" class="mt__review">
      <span class="tm-eyebrow">审核备注 REVIEW NOTE</span>
      {{ team.reviewNote }}
    </p>

    <div class="mt__size" :class="{ 'is-bad': !sizeOk }">
      <TmIcon name="users" :size="16" />
      <span>
        正式成员 <strong class="tm-num">{{ active.length }}</strong> / 要求
        <span class="tm-num">{{ minSize }}–{{ maxSize }}</span>
        <template v-if="invited.length"> · 待接受邀请 <span class="tm-num">{{ invited.length }}</span></template>
      </span>
      <span v-if="active.length < minSize" class="mt__size-hint">还差 {{ minSize - active.length }} 人</span>
      <span v-else-if="active.length > maxSize" class="mt__size-hint">超员 {{ active.length - maxSize }} 人</span>
    </div>

    <!-- Roster -->
    <ul class="mt__roster">
      <li v-for="m in sortedMembers" :key="m.id" class="mt__member" :class="{ 'is-invited': m.status === 'INVITED' }">
        <span class="mt__mono tm-num" aria-hidden="true">{{ String(m.username || '?').slice(0, 2).toUpperCase() }}</span>
        <span class="mt__mname">
          <a v-if="OSU_USER_URL(m.osuUserId)" :href="OSU_USER_URL(m.osuUserId)" target="_blank" rel="noopener noreferrer" class="break-anywhere">{{ m.username }}</a>
          <span class="tm-xs tm-muted">
            {{ m.captain || m.memberRole === 'CAPTAIN' ? '队长' : m.status === 'INVITED' ? '已邀请 · 待接受' : '队员' }}
          </span>
        </span>
        <span class="mt__mfig tm-num tm-xs">
          <span>#{{ formatNumber(m.rank) }}</span>
          <span class="tm-muted">BWS {{ formatDecimal(m.bwsScore) }}</span>
        </span>
        <TmButton
          v-if="isCaptain && editable && !(m.captain || m.memberRole === 'CAPTAIN')"
          size="sm"
          variant="ghost"
          :loading="busy === `rm-${m.id}`"
          :disabled="!!busy"
          :aria-label="m.status === 'INVITED' ? `撤回对 ${m.username} 的邀请` : `移除 ${m.username}`"
          @click="removeMember(m)"
        >
          {{ m.status === 'INVITED' ? '撤回' : '移除' }}
        </TmButton>
      </li>
    </ul>

    <!-- Captain: join requests -->
    <div v-if="isCaptain && (pendingRequests.length || pastRequests.length)" class="mt__block">
      <p class="tm-eyebrow">入队申请 JOIN REQUESTS <span v-if="pendingRequests.length" class="mt__count tm-num">{{ pendingRequests.length }}</span></p>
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
              :disabled="!editable || full || !!busy"
              :loading="busy === `jr-${r.id}`"
              @click="decide(r, 'APPROVE')"
            >
              同意
            </TmButton>
            <TmButton size="sm" variant="ghost" :disabled="!!busy" @click="decide(r, 'REJECT')">拒绝</TmButton>
          </div>
        </li>
      </ul>
      <p v-else class="tm-sm tm-muted">没有待处理的申请。</p>
      <p v-if="pendingRequests.length && full" class="tm-xs mt__warn">队伍已满员，需先移除成员才能同意新申请。</p>
      <details v-if="pastRequests.length" class="mt__history">
        <summary class="tm-xs">已处理 {{ pastRequests.length }} 条</summary>
        <ul>
          <li v-for="r in pastRequests" :key="r.id" class="tm-xs">
            {{ r.username }} · <StatusStamp :label="{ APPROVED: '已同意', REJECTED: '已拒绝', CANCELLED: '已取消' }[r.status] || r.status" :kind="r.status === 'APPROVED' ? 'success' : 'muted'" size="sm" />
          </li>
        </ul>
      </details>
    </div>

    <!-- Captain: invite -->
    <div v-if="canInvite" class="mt__block">
      <p class="tm-eyebrow">邀请队员 INVITE</p>
      <el-form class="mt__invite" @submit.prevent="sendInvite">
        <el-form-item :error="invite.fieldErrors.osuUserId" class="mt__invite-id">
          <el-input-number v-model="invite.osuUserId" :min="1" :step="1" step-strictly :controls="false" placeholder="osu! 用户 ID" style="width: 100%" />
        </el-form-item>
        <el-form-item :error="invite.fieldErrors.username" class="mt__invite-name">
          <el-input v-model="invite.username" maxlength="64" placeholder="用户名（可选）" />
        </el-form-item>
        <TmButton type="submit" variant="secondary" icon-left="plus" :loading="busy === 'invite'" :disabled="full">邀请</TmButton>
      </el-form>
      <p v-if="full" class="tm-xs mt__warn">已达人数上限 {{ maxSize }} 人。</p>
      <el-alert v-if="invite.error" type="error" :title="invite.error" :closable="false" show-icon />
      <CopyField :value="shareUrl" label="入队链接 · 分享给队友后对方可直接申请" />
    </div>

    <p v-if="!editable && team.status !== 'WITHDRAWN'" class="mt__locked tm-xs">
      <TmIcon name="lock" :size="13" /> 队伍状态为「已通过」时成员已锁定，如需调整请联系主办。
    </p>
    <p v-else-if="editable && !regOpen && isCaptain" class="mt__locked tm-xs">
      <TmIcon name="lock" :size="13" /> 报名阶段已结束，无法再邀请或接收新队员。
    </p>

    <!-- Actions -->
    <footer class="mt__actions">
      <template v-if="isCaptain">
        <el-tooltip v-if="canSubmit" :disabled="sizeOk" :content="`需要 ${minSize}–${maxSize} 名正式成员`" placement="top">
          <span>
            <TmButton variant="primary" icon-right="arrowRight" :disabled="!sizeOk || !!busy" :loading="busy === 'submit'" @click="submit">
              {{ team.status === 'REJECTED' ? '重新提交审核' : '提交审核' }}
            </TmButton>
          </span>
        </el-tooltip>
        <TmButton v-if="canEdit" variant="secondary" icon-left="pencil" :disabled="!!busy" @click="openEdit">编辑信息</TmButton>
        <TmButton v-if="canWithdraw" variant="danger" :disabled="!!busy" :loading="busy === 'withdraw'" @click="withdraw">队伍退赛</TmButton>
      </template>
      <TmButton v-else-if="editable" variant="danger" icon-left="logout" :disabled="!!busy" :loading="busy === 'leave'" @click="leave">离开队伍</TmButton>
    </footer>

    <el-dialog v-model="edit.open" title="编辑队伍信息" :width="isMobile ? '94%' : '480px'" append-to-body>
      <el-form label-position="top" @submit.prevent="saveEdit">
        <el-form-item label="队伍名称" required :error="edit.fieldErrors.name">
          <el-input v-model="edit.name" maxlength="80" show-word-limit />
        </el-form-item>
        <el-form-item label="简称 Tag" :error="edit.fieldErrors.tag">
          <el-input v-model="edit.tag" maxlength="12" show-word-limit />
        </el-form-item>
        <el-form-item label="简介" :error="edit.fieldErrors.description">
          <el-input v-model="edit.description" type="textarea" :rows="3" maxlength="500" show-word-limit />
        </el-form-item>
        <el-alert v-if="edit.error" type="error" :title="edit.error" :closable="false" show-icon />
      </el-form>
      <template #footer>
        <div class="mt__dlg-foot">
          <TmButton variant="ghost" @click="edit.open = false">取消</TmButton>
          <TmButton variant="primary" :loading="edit.saving" @click="saveEdit">保存</TmButton>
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

:lang(zh) .mt__name {
  letter-spacing: normal;
}

.mt__you {
  padding: 1px 6px;
  border-radius: var(--radius-stamp);
  background: var(--signal);
  color: var(--text-on-signal);
  font-size: 0.6875rem;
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
