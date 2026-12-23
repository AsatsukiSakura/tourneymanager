<script setup>
import { computed, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { teams as teamsApi } from '@/api'
import { useAsync } from '@/composables/useAsync'
import { useTournamentContext } from '@/composables/tournamentContext'
import { useIsMobile } from '@/composables/useMediaQuery'
import { useAuthStore } from '@/stores/auth'
import { confirmAction, toastError } from '@/components/console/consoleContext'
import { formatDateTime, formatNumber } from '@/utils/format'
import { TOURNAMENT_STATUS_LABELS } from '@/utils/labels'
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

const ctx = useTournamentContext()
const auth = useAuthStore()
const route = useRoute()
const router = useRouter()
const isMobile = useIsMobile()

const t = computed(() => ctx?.detail.value || null)
const tid = computed(() => (t.value ? String(t.value.id) : String(route.params.id || '')))
const isPremade = computed(() => t.value?.format === 'TEAM_PREMADE')
const isDraftFormat = computed(() => t.value?.format === 'TEAM_DRAFT')
const isSolo = computed(() => !!t.value && !isPremade.value && !isDraftFormat.value)
const regOpen = computed(() => t.value?.status === 'REGISTRATION')
const loginTo = computed(() => ({ name: 'login', query: { redirect: route.fullPath } }))

/* ------------------------------------------------------------- my team */
const mine = useAsync((id, signal) => teamsApi.mine(id, { signal }))
const myTeam = computed(() => mine.data.value?.team || null)
const invitations = computed(() => (Array.isArray(mine.data.value?.invitations) ? mine.data.value.invitations : []))
const myRequests = computed(() => (Array.isArray(mine.data.value?.joinRequests) ? mine.data.value.joinRequests : []))

function loadMine() {
  if (t.value && isPremade.value && auth.isAuthenticated) mine.run(t.value.id)
}

/* ------------------------------------------------------------- browser */
const PAGE_SIZE = 12
const page = ref(1)
/** 'recruiting' = public DRAFT teams looking for members; 'approved' = the published roster of teams. */
const browseView = ref('approved')
const recruitingView = computed(() => browseView.value === 'recruiting')
const browse = useAsync((id, params, signal) => teamsApi.list(id, params, { signal }))
const teamList = computed(() => (Array.isArray(browse.data.value?.items) ? browse.data.value.items : []))
const total = computed(() => browse.data.value?.total ?? 0)
const search = ref('')
const filteredTeams = computed(() => {
  const q = search.value.trim().toLowerCase()
  if (!q) return teamList.value
  return teamList.value.filter((tm) =>
    [tm.name, tm.tag, tm.captainName].some((v) => v && String(v).toLowerCase().includes(q)),
  )
})

function loadBrowse() {
  if (!t.value || !isPremade.value) return
  const params = { page: page.value, size: PAGE_SIZE }
  if (recruitingView.value) params.recruiting = true
  browse.run(t.value.id, params)
}

function setBrowseView(view) {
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
const drawerTeamId = ref(null)
const lookupId = ref(null)

function openTeam(id) {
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
  () => [route.query.team, isPremade.value],
  ([team, premade]) => {
    if (premade && typeof team === 'string' && /^\d+$/.test(team) && !(drawerOpen.value && String(drawerTeamId.value) === team)) {
      openTeam(team)
    }
  },
  { immediate: true },
)

function lookup() {
  const id = Number(lookupId.value)
  if (!Number.isInteger(id) || id <= 0) {
    ElMessage.warning('请输入正确的队伍 ID')
    return
  }
  openTeam(id)
}

/* -------------------------------------------------------- invitations */
const busy = ref('')

async function acceptInvite(inv) {
  const ok = await confirmAction(`接受「${inv.teamName}」的邀请并加入？同一赛事只能加入一支队伍。`, '接受邀请', {
    confirmText: '加入队伍',
    type: 'info',
  })
  if (!ok) return
  busy.value = `acc-${inv.memberId}`
  try {
    await teamsApi.acceptInvitation(inv.teamId, inv.memberId)
    ElMessage.success(`已加入「${inv.teamName}」`)
  } catch (error) {
    toastError(error, '接受邀请失败')
  } finally {
    busy.value = ''
    onChanged()
  }
}

async function declineInvite(inv) {
  busy.value = `dec-${inv.memberId}`
  try {
    await teamsApi.declineInvitation(inv.teamId, inv.memberId)
    ElMessage.success('已拒绝邀请')
  } catch (error) {
    toastError(error, '操作失败')
  } finally {
    busy.value = ''
    loadMine()
  }
}

function onCreated() {
  onChanged()
}

async function cancelRequest(r) {
  const ok = await confirmAction(`撤回对「${r.teamName}」的入队申请？之后仍可重新申请。`, '撤回申请', {
    confirmText: '撤回申请',
    type: 'warning',
  })
  if (!ok) return
  busy.value = `req-${r.requestId}`
  try {
    await teamsApi.cancelJoinRequest(r.teamId, r.requestId)
    ElMessage.success('已撤回入队申请')
  } catch (error) {
    toastError(error, '撤回失败')
  } finally {
    busy.value = ''
    loadMine()
  }
}

const REQUEST_LABELS = { PENDING: '等待处理', APPROVED: '已同意', REJECTED: '已拒绝', CANCELLED: '已取消' }
const REQUEST_KIND = { PENDING: 'warning', APPROVED: 'success', REJECTED: 'danger', CANCELLED: 'muted' }
const minSize = computed(() => t.value?.teamMinSize ?? 2)
const maxSize = computed(() => t.value?.teamMaxSize ?? 4)
</script>

<template>
  <div v-if="t" class="th">
    <!-- SOLO / unsupported formats -->
    <template v-if="isSolo">
      <SectionHeading index="01" eyebrow="战队 TEAMS" title="战队" />
      <EmptyState icon="user" title="本赛事为个人赛" description="个人赛无需组队，直接提交个人报名即可。">
        <TmButton variant="primary" :to="{ name: 'tournament-registration', params: { id: tid } }" icon-right="arrowRight">前往报名</TmButton>
      </EmptyState>
    </template>
    <template v-else-if="isDraftFormat">
      <SectionHeading index="01" eyebrow="战队 TEAMS" title="战队" />
      <EmptyState icon="users" title="选秀赛暂未开放组队" description="选秀制战队赛的队伍由主办分配，敬请期待。" />
    </template>

    <template v-else>
      <div class="th__top">
        <div class="th__main">
          <SectionHeading
            index="01"
            eyebrow="我的队伍 MY TEAM"
            title="组队报名"
            :description="`队长建队并邀请队员，凑齐 ${minSize}–${maxSize} 名正式成员后提交审核。`"
          >
            <template #actions>
              <TmButton v-if="auth.isAuthenticated" size="sm" icon-left="refresh" :loading="mine.loading.value" @click="loadMine">刷新</TmButton>
            </template>
          </SectionHeading>

          <div v-if="!auth.loaded" class="panel panel--pad"><LoadingSkeleton :count="3" /></div>

          <div v-else-if="!auth.isAuthenticated" class="th__gate panel panel--pad">
            <TmIcon name="lock" :size="22" />
            <div>
              <p class="th__gate-title">登录后组队</p>
              <p class="tm-sm tm-muted">使用 osu! 账号登录后即可建队、接受邀请或申请加入队伍。</p>
            </div>
            <TmButton variant="primary" :to="loginTo" icon-left="login">登录</TmButton>
          </div>

          <template v-else>
            <LoadingSkeleton v-if="mine.loading.value && !mine.loaded.value" variant="block" :height="200" />
            <ErrorState v-else-if="mine.error.value && !mine.loaded.value" title="无法读取你的队伍" :error="mine.error.value" @retry="loadMine" />
            <template v-else-if="mine.loaded.value">
              <MyTeamPanel v-if="myTeam" :team="myTeam" :tournament="t" @changed="onChanged" />
              <TeamCreateForm v-else-if="regOpen" :tournament="t" @created="onCreated" />
              <EmptyState
                v-else
                icon="clock"
                :title="t.status === 'DRAFT' ? '赛事尚在筹备' : '组队阶段已结束'"
                :description="
                  t.status === 'DRAFT'
                    ? '报名开放后即可建队。'
                    : `赛事当前为「${TOURNAMENT_STATUS_LABELS[t.status] || t.status}」，已不能新建队伍或加入队伍。`
                "
              >
                <TmButton variant="secondary" :to="{ name: 'tournament-roster', params: { id: tid } }">查看参赛名单</TmButton>
              </EmptyState>
            </template>
          </template>
        </div>

        <aside class="th__side">
          <section v-if="auth.isAuthenticated" class="panel panel--pad th__inbox">
            <p class="tm-eyebrow">我的邀请 INVITATIONS <span v-if="invitations.length" class="th__count tm-num">{{ invitations.length }}</span></p>
            <ul v-if="invitations.length" class="th__invites">
              <li v-for="inv in invitations" :key="inv.memberId" class="th__invite">
                <div>
                  <p class="th__inv-team break-anywhere">
                    <span v-if="inv.teamTag" class="th__tag tm-num">{{ inv.teamTag }}</span>{{ inv.teamName }}
                  </p>
                  <p class="tm-xs tm-muted">{{ inv.inviterName ? `${inv.inviterName} 邀请你` : '你收到邀请' }} · <span class="tm-num">{{ formatDateTime(inv.invitedAt) }}</span></p>
                </div>
                <div class="th__inv-actions">
                  <TmButton
                    size="sm"
                    variant="primary"
                    :disabled="!!myTeam || !regOpen || !!busy"
                    :loading="busy === `acc-${inv.memberId}`"
                    @click="acceptInvite(inv)"
                  >
                    接受
                  </TmButton>
                  <TmButton size="sm" variant="ghost" :disabled="!!busy" :loading="busy === `dec-${inv.memberId}`" @click="declineInvite(inv)">拒绝</TmButton>
                  <TmButton size="sm" variant="link" @click="openTeam(inv.teamId)">查看</TmButton>
                </div>
              </li>
            </ul>
            <p v-else class="tm-sm tm-muted">暂无邀请。队长可通过你的 osu! 用户 ID <span v-if="auth.user" class="tm-num">#{{ auth.user.osuUserId }}</span> 邀请你。</p>
            <p v-if="invitations.length && myTeam" class="tm-xs th__warn">你已在队伍中，需先离队才能接受其他邀请。</p>
          </section>

          <section v-if="auth.isAuthenticated && myRequests.length" class="panel panel--pad">
            <p class="tm-eyebrow">我的入队申请 REQUESTS</p>
            <ul class="th__reqs">
              <li v-for="r in myRequests" :key="r.requestId">
                <button type="button" class="th__req-team break-anywhere" @click="openTeam(r.teamId)">{{ r.teamName }}</button>
                <StatusStamp :kind="REQUEST_KIND[r.status] || 'neutral'" :label="REQUEST_LABELS[r.status] || r.status" size="sm" />
                <span class="tm-xs tm-muted tm-num">{{ formatDateTime(r.createdAt) }}</span>
                <TmButton
                  v-if="r.status === 'PENDING'"
                  size="sm"
                  variant="ghost"
                  :loading="busy === `req-${r.requestId}`"
                  :disabled="!!busy"
                  @click="cancelRequest(r)"
                >撤回</TmButton>
              </li>
            </ul>
          </section>

          <section class="panel panel--pad">
            <p class="tm-eyebrow">流程 HOW IT WORKS</p>
            <ol class="th__steps">
              <li><span class="tm-num">01</span><div><strong>建队或入队</strong><p>队长创建草稿队伍并公开招募；队员接受邀请，或在「招募中」列表申请加入。</p></div></li>
              <li><span class="tm-num">02</span><div><strong>凑齐人数</strong><p>正式成员需在 {{ minSize }}–{{ maxSize }} 人之间。</p></div></li>
              <li><span class="tm-num">03</span><div><strong>提交审核</strong><p>主办审核通过后队伍进入名单，成员锁定。</p></div></li>
            </ol>
          </section>
        </aside>
      </div>

      <!-- Team browser -->
      <section class="th__browser">
        <SectionHeading
          index="02"
          eyebrow="队伍 TEAMS"
          :title="recruitingView ? '招募中的队伍' : '已通过的队伍'"
          :description="recruitingView
            ? '尚未提交审核的草稿队伍会公开招募，可直接申请加入；提交审核后将不再显示。'
            : '审核通过的队伍会进入参赛名单，成员已锁定。'"
        >
          <template #actions>
            <TmButton size="sm" icon-left="refresh" :loading="browse.loading.value" @click="loadBrowse">刷新</TmButton>
          </template>
        </SectionHeading>

        <div class="th__seg" role="tablist" aria-label="队伍列表">
          <button
            type="button"
            role="tab"
            :aria-selected="recruitingView"
            :class="{ 'is-active': recruitingView }"
            @click="setBrowseView('recruiting')"
          >招募中</button>
          <button
            type="button"
            role="tab"
            :aria-selected="!recruitingView"
            :class="{ 'is-active': !recruitingView }"
            @click="setBrowseView('approved')"
          >已通过</button>
        </div>

        <div class="th__tools">
          <el-input v-model="search" clearable placeholder="在本页筛选队名 / 简称 / 队长" class="th__search">
            <template #prefix><TmIcon name="search" :size="15" /></template>
          </el-input>
          <form class="th__lookup" @submit.prevent="lookup">
            <el-input-number v-model="lookupId" :min="1" :step="1" step-strictly :controls="false" placeholder="队伍 ID" class="th__lookup-input" />
            <TmButton type="submit" size="md" variant="secondary" icon-right="arrowRight">查看队伍</TmButton>
          </form>
        </div>

        <LoadingSkeleton v-if="browse.loading.value && !browse.loaded.value" variant="cards" :count="isMobile ? 2 : 3" />
        <ErrorState v-else-if="browse.error.value" title="无法加载队伍列表" :error="browse.error.value" @retry="loadBrowse" />
        <EmptyState
          v-else-if="!filteredTeams.length"
          icon="users"
          :title="search ? '本页没有匹配的队伍' : (recruitingView ? '暂时没有招募中的队伍' : '还没有通过审核的队伍')"
          :description="search ? '换个关键词试试。' : (recruitingView ? '创建一支队伍，成为第一个招募的队长。' : '队伍审核通过后会出现在这里。')"
        />
        <ul v-else class="th__grid" :class="{ 'is-busy': browse.loading.value }">
          <li v-for="tm in filteredTeams" :key="tm.id">
            <button type="button" class="th__card panel" @click="openTeam(tm.id)">
              <span class="th__card-top">
                <span class="th__card-tag tm-num">{{ tm.tag || '—' }}</span>
                <span class="th__card-size tm-num" :class="{ 'is-full': recruitingView && (tm.memberCount ?? 0) >= maxSize }">
                  {{ recruitingView && (tm.memberCount ?? 0) >= maxSize ? '已满' : `${tm.memberCount ?? 0}/${maxSize}` }}
                </span>
              </span>
              <span class="th__card-name break-anywhere">{{ tm.name }}</span>
              <span class="tm-xs tm-muted">队长 {{ tm.captainName || '—' }}</span>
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
        <p v-if="total" class="tm-xs tm-muted th__total">共 <span class="tm-num">{{ formatNumber(total) }}</span> 支{{ recruitingView ? '招募中' : '已通过' }}队伍</p>
      </section>
    </template>

    <TeamDetailDrawer
      v-if="isPremade"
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
