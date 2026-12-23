<script setup>
import { computed, reactive, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { registrations as registrationsApi, errorMessage, toApiError } from '@/api'
import { useAsync } from '@/composables/useAsync'
import { useTournamentContext } from '@/composables/tournamentContext'
import { useAuthStore } from '@/stores/auth'
import { formatDateTime, formatDecimal, formatNumber, previewBws, registrationWindowState } from '@/utils/format'
import SectionHeading from '@/components/SectionHeading.vue'
import StatusStamp from '@/components/StatusStamp.vue'
import TmButton from '@/components/TmButton.vue'
import TmIcon from '@/components/TmIcon.vue'
import EmptyState from '@/components/EmptyState.vue'
import ErrorState from '@/components/ErrorState.vue'
import LoadingSkeleton from '@/components/LoadingSkeleton.vue'
import Countdown from '@/components/Countdown.vue'
import UserAvatar from '@/components/UserAvatar.vue'

const ctx = useTournamentContext()
const auth = useAuthStore()
const route = useRoute()
const t = computed(() => ctx?.detail.value || null)
const isTeam = computed(() => !!ctx?.isTeam.value)

const mine = useAsync((id, signal) => registrationsApi.mine(id, { signal }))
const registration = computed(() => mine.data.value?.registration || null)

function loadMine() {
  if (t.value && auth.isAuthenticated && !isTeam.value) mine.run(t.value.id)
}

watch(
  () => `${t.value?.id ?? ""}|${auth.isAuthenticated}`,
  () => loadMine(),
  { immediate: true },
)

const windowState = computed(() => registrationWindowState(t.value))
const isOpen = computed(() => t.value?.status === 'REGISTRATION' && windowState.value === 'open')
const ACTIVE = ['PENDING', 'APPROVED', 'WAITLISTED']
const hasActive = computed(() => registration.value && ACTIVE.includes(registration.value.status))
const canWithdraw = computed(
  () => hasActive.value && ['REGISTRATION', 'QUALIFIERS'].includes(t.value?.status),
)
const showForm = computed(() => auth.isAuthenticated && isOpen.value && !hasActive.value && mine.loaded.value)

const form = reactive({ rank: null, badgeCount: 0, note: '' })
const fieldErrors = ref({})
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
  const issues = []
  if (!d || !form.rank) return issues
  if (d.minRank != null && form.rank < d.minRank) issues.push(`排名需不高于 #${formatNumber(d.minRank)}（数值 ≥ ${d.minRank}）`)
  if (d.maxRank != null && form.rank > d.maxRank) issues.push(`排名需在 #${formatNumber(d.maxRank)} 以内`)
  if (bws.value != null && d.minBws != null && bws.value < Number(d.minBws)) issues.push(`BWS 需 ≥ ${formatDecimal(d.minBws)}`)
  if (bws.value != null && d.maxBws != null && bws.value > Number(d.maxBws)) issues.push(`BWS 需 ≤ ${formatDecimal(d.maxBws)}`)
  return issues
})

async function submit() {
  fieldErrors.value = {}
  submitError.value = ''
  const rank = Number(form.rank)
  if (!Number.isInteger(rank) || rank <= 0) {
    fieldErrors.value = { rank: '请填写有效的全球排名（正整数）' }
    return
  }
  const badgeCount = Number(form.badgeCount) || 0
  if (badgeCount < 0 || badgeCount > 20) {
    fieldErrors.value = { badgeCount: '徽章数需在 0–20 之间' }
    return
  }
  if (form.note.length > 500) {
    fieldErrors.value = { note: '备注不超过 500 字' }
    return
  }
  submitting.value = true
  try {
    const res = await registrationsApi.register(t.value.id, {
      rank,
      badgeCount: Math.trunc(badgeCount),
      note: form.note.trim() || null,
    })
    mine.data.value = { registration: res }
    ElMessage.success('报名已提交，等待审核')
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
  try {
    await ElMessageBox.confirm('撤回后可在报名开放期间重新提交，但需要重新审核。确定撤回？', '撤回报名', {
      confirmButtonText: '确认撤回',
      cancelButtonText: '再想想',
      type: 'warning',
    })
  } catch {
    return
  }
  withdrawing.value = true
  try {
    const res = await registrationsApi.withdrawMine(t.value.id)
    mine.data.value = { registration: res }
    ElMessage.success('已撤回报名')
    ctx?.reload()
  } catch (error) {
    ElMessage.error(errorMessage(error, '撤回失败'))
  } finally {
    withdrawing.value = false
  }
}

const statusCopy = {
  PENDING: '报名已提交，工作人员审核中。',
  APPROVED: '恭喜！你已入选正式名单。',
  WAITLISTED: '你已进入候补名单，如有空位将自动递补。',
  REJECTED: '本次报名未通过审核。',
  WITHDRAWN: '你已撤回报名。',
}

const closedCopy = computed(() => {
  const s = t.value?.status
  if (s === 'DRAFT') return { title: '赛事尚在筹备', text: '报名开放后即可提交。' }
  if (s === 'REGISTRATION' && windowState.value === 'upcoming') return { title: '报名即将开放', text: '' }
  if (s === 'REGISTRATION' && windowState.value === 'closed') return { title: '报名已截止', text: '审核结果将在名单页公示。' }
  return { title: '报名阶段已结束', text: '赛事已进入后续阶段，名单页展示正式参赛者。' }
})

const loginTo = computed(() => ({ name: 'login', query: { redirect: route.fullPath } }))
</script>

<template>
  <div v-if="t" class="reg">
    <div class="reg__main">
      <SectionHeading index="01" eyebrow="报名 ENTRY" title="个人赛报名" description="提交你的 osu! 全球排名与徽章数，审核通过后即进入正式名单。" />

      <EmptyState
        v-if="isTeam"
        icon="users"
        title="本赛事为战队赛"
        description="战队赛由队长建队并提交审核，队员通过邀请或申请加入。"
      >
        <TmButton variant="primary" :to="{ name: 'tournament-teams', params: { id: String(t.id) } }" icon-right="arrowRight">前往战队页面</TmButton>
      </EmptyState>

      <template v-else>
        <div v-if="!auth.loaded" class="panel panel--pad"><LoadingSkeleton :count="3" /></div>

        <div v-else-if="!auth.isAuthenticated" class="reg__gate panel panel--pad">
          <TmIcon name="lock" :size="22" />
          <div>
            <p class="reg__gate-title">登录后报名</p>
            <p class="tm-sm tm-muted">使用 osu! 账号登录，系统会自动带入你的排名。</p>
          </div>
          <TmButton variant="primary" :to="loginTo" icon-left="login">登录</TmButton>
        </div>

        <template v-else>
          <LoadingSkeleton v-if="mine.loading.value && !mine.loaded.value" variant="block" :height="160" />
          <ErrorState v-else-if="mine.error.value" title="无法读取你的报名状态" :error="mine.error.value" @retry="loadMine" />

          <section v-else-if="registration" class="reg__status panel" :class="`is-${registration.status.toLowerCase()}`">
            <div class="reg__status-head">
              <UserAvatar :url="auth.user?.avatarUrl || ''" :name="registration.username" :size="40" />
              <div class="reg__who">
                <p class="reg__name">{{ registration.username }}</p>
                <p class="tm-xs tm-muted tm-num">osu! #{{ registration.osuUserId }}</p>
              </div>
              <StatusStamp type="registration" :status="registration.status" size="lg" />
            </div>
            <p class="reg__status-text">{{ statusCopy[registration.status] || '' }}</p>
            <dl class="reg__figs">
              <div><dt>排名</dt><dd class="tm-num">#{{ formatNumber(registration.rank) }}</dd></div>
              <div><dt>徽章</dt><dd class="tm-num">{{ registration.badgeCount ?? 0 }}</dd></div>
              <div><dt>BWS</dt><dd class="tm-num">{{ formatDecimal(registration.bwsScore) }}</dd></div>
              <div><dt>提交于</dt><dd class="tm-num">{{ formatDateTime(registration.createdAt) }}</dd></div>
            </dl>
            <p v-if="registration.playerNote" class="reg__note"><span class="tm-eyebrow">我的备注</span>{{ registration.playerNote }}</p>
            <p v-if="registration.reviewNote" class="reg__note reg__note--review"><span class="tm-eyebrow">审核备注</span>{{ registration.reviewNote }}</p>
            <div v-if="canWithdraw" class="reg__actions">
              <TmButton variant="danger" :loading="withdrawing" @click="withdraw">撤回报名</TmButton>
            </div>
          </section>

          <section v-if="showForm" class="reg__form panel panel--pad">
            <p class="tm-eyebrow">{{ registration ? '重新报名 RE-ENTRY' : '报名表 FORM' }}</p>
            <el-form label-position="top" @submit.prevent="submit">
              <div class="reg__grid">
                <el-form-item label="全球排名 Rank" :error="fieldErrors.rank" required>
                  <el-input-number v-model="form.rank" :min="1" :step="1" step-strictly controls-position="right" style="width: 100%" placeholder="例如 12345" />
                </el-form-item>
                <el-form-item label="徽章数 Badges（0–20）" :error="fieldErrors.badgeCount">
                  <el-input-number v-model="form.badgeCount" :min="0" :max="20" :step="1" step-strictly style="width: 100%" />
                </el-form-item>
              </div>
              <div class="reg__bws">
                <span class="tm-eyebrow">BWS 预览</span>
                <span class="reg__bwsv tm-num">{{ bws != null ? formatDecimal(bws) : '—' }}</span>
                <span class="tm-xs tm-muted">最终以服务端计算为准</span>
              </div>
              <ul v-if="eligibilityIssues.length" class="reg__issues" role="status">
                <li v-for="i in eligibilityIssues" :key="i"><TmIcon name="alert" :size="14" /> {{ i }}</li>
              </ul>
              <el-form-item label="备注（可选）" :error="fieldErrors.note">
                <el-input v-model="form.note" type="textarea" :rows="3" maxlength="500" show-word-limit placeholder="可参赛时间、联系方式等" />
              </el-form-item>
              <el-alert v-if="submitError" type="error" :title="submitError" :closable="false" show-icon class="reg__err" />
              <TmButton type="submit" variant="primary" size="lg" :loading="submitting" icon-right="arrowRight">
                {{ registration ? '重新提交报名' : '提交报名' }}
              </TmButton>
            </el-form>
          </section>

          <EmptyState
            v-else-if="!hasActive && mine.loaded.value && !isOpen"
            icon="clock"
            :title="closedCopy.title"
            :description="closedCopy.text"
          >
            <Countdown v-if="windowState === 'upcoming' && t.registrationOpensAt" :target="t.registrationOpensAt" label="距开放" />
          </EmptyState>
        </template>
      </template>
    </div>

    <aside class="reg__side">
      <section class="panel panel--pad">
        <p class="tm-eyebrow">流程 HOW IT WORKS</p>
        <ol class="reg__steps">
          <li><span class="tm-num">01</span><div><strong>提交报名</strong><p>填写排名与徽章数，系统计算 BWS。</p></div></li>
          <li><span class="tm-num">02</span><div><strong>等待审核</strong><p>结果为通过、候补或未通过。</p></div></li>
          <li><span class="tm-num">03</span><div><strong>进入名单</strong><p>通过后在名单页公示，参加资格赛。</p></div></li>
        </ol>
      </section>
      <section v-if="t.registrationOpensAt || t.registrationClosesAt" class="panel panel--pad reg__window">
        <p class="tm-eyebrow">报名窗口 · UTC+8</p>
        <p class="tm-num">{{ t.registrationOpensAt ? formatDateTime(t.registrationOpensAt) : '即时' }}</p>
        <p class="tm-num">→ {{ t.registrationClosesAt ? formatDateTime(t.registrationClosesAt) : '报名阶段结束' }}</p>
        <Countdown v-if="isOpen && t.registrationClosesAt" :target="t.registrationClosesAt" label="距截止" :show-absolute="false" />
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
  font-size: 0.6875rem;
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
