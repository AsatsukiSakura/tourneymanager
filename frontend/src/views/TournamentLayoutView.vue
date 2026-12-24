<script setup>
import { computed, nextTick, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { tournaments as tournamentsApi } from '@/api'
import { useAsync } from '@/composables/useAsync'
import { provideTournamentContext } from '@/composables/tournamentContext'
import { useAuthStore } from '@/stores/auth'
import { formatDate, formatNumber, registrationWindowState } from '@/utils/format'
import { ROLE_LABELS } from '@/utils/labels'
import CoverPattern from '@/components/CoverPattern.vue'
import RulesetChip from '@/components/RulesetChip.vue'
import StatusStamp from '@/components/StatusStamp.vue'
import TmButton from '@/components/TmButton.vue'
import TmIcon from '@/components/TmIcon.vue'
import LoadingSkeleton from '@/components/LoadingSkeleton.vue'
import ErrorState from '@/components/ErrorState.vue'
import EmptyState from '@/components/EmptyState.vue'

const route = useRoute()
const auth = useAuthStore()
const id = computed(() => String(route.params.id || ''))

const req = useAsync((tid, signal) => tournamentsApi.get(tid, { signal }))
const detail = computed(() => req.data.value)

function reload() {
  if (!id.value) return Promise.resolve()
  return req.run(id.value)
}

watch(
  () => (route.params.id ? `${route.params.id}|${auth.isAuthenticated}|${auth.user?.osuUserId ?? ''}` : null),
  (key, prev) => {
    if (!key) return
    const idChanged = !prev || key.split('|')[0] !== prev.split('|')[0]
    if (idChanged) req.reset()
    reload()
  },
  { immediate: true },
)

const myPermissions = computed(() => (Array.isArray(detail.value?.myPermissions) ? detail.value.myPermissions : []))
const myRoles = computed(() => (Array.isArray(detail.value?.myRoles) ? detail.value.myRoles : []))
const canConsole = computed(() => myPermissions.value.length > 0 || (detail.value ? auth.canAccessConsole(detail.value.id) : false))
const isTeam = computed(() => detail.value?.format === 'TEAM_PREMADE' || detail.value?.format === 'TEAM_DRAFT')

provideTournamentContext({ detail, loading: req.loading, error: req.error, reload, canConsole, myRoles, myPermissions, isTeam })

const tabs = computed(() => {
  const list = [{ name: 'tournament-overview', label: '总览', en: 'OVERVIEW' }]
  if (isTeam.value) list.push({ name: 'tournament-teams', label: '战队', en: 'TEAMS' })
  else list.push({ name: 'tournament-registration', label: '报名', en: 'ENTRY' })
  list.push(
    { name: 'tournament-roster', label: '名单', en: 'ROSTER' },
    { name: 'tournament-mappools', label: '图池', en: 'MAPPOOLS' },
    { name: 'tournament-standings', label: '资格赛榜单', en: 'STANDINGS' },
    { name: 'tournament-bracket', label: '对阵', en: 'BRACKET' },
  )
  return list
})

const cta = computed(() => {
  const t = detail.value
  if (!t) return null
  const p = { id: id.value }
  if (t.status === 'REGISTRATION') {
    const w = registrationWindowState(t)
    if (w === 'open') {
      return isTeam.value
        ? { label: '组队报名', to: { name: 'tournament-teams', params: p } }
        : { label: '立即报名', to: { name: 'tournament-registration', params: p } }
    }
    return { label: w === 'upcoming' ? '报名即将开放' : '查看报名', to: { name: isTeam.value ? 'tournament-teams' : 'tournament-registration', params: p } }
  }
  if (t.status === 'QUALIFIERS') return { label: '资格赛榜单', to: { name: 'tournament-standings', params: p } }
  if (t.status === 'BRACKET') return { label: '查看对阵', to: { name: 'tournament-bracket', params: p } }
  if (t.status === 'COMPLETED' || t.status === 'ARCHIVED') return { label: '最终对阵', to: { name: 'tournament-bracket', params: p } }
  return null
})

const entrantLabel = computed(() => (isTeam.value ? '支队伍' : '名选手'))
const entrantCount = computed(() => {
  const t = detail.value
  if (!t) return 0
  return isTeam.value ? t.approvedTeamCount ?? t.entrantCount ?? 0 : t.entrantCount ?? 0
})
const roleChips = computed(() => myRoles.value.map((r) => ROLE_LABELS[r] || r))

const tabsEl = ref(null)
watch(
  () => route.name,
  async () => {
    await nextTick()
    const el = tabsEl.value?.querySelector('.is-active')
    if (el && typeof el.scrollIntoView === 'function') el.scrollIntoView({ block: 'nearest', inline: 'center' })
  },
)
</script>

<template>
  <div class="tl">
    <template v-if="req.loading.value && !detail">
      <div class="tl__cover tl__cover--loading" />
      <div class="container container--wide page-section">
        <LoadingSkeleton variant="header" />
      </div>
    </template>

    <div v-else-if="req.error.value && !detail" class="container page-section">
      <EmptyState
        v-if="req.error.value.status === 404"
        icon="search"
        title="赛事不存在或尚未公开"
        description="草稿状态的赛事只有主办和工作人员可见。"
      >
        <TmButton variant="primary" :to="{ name: 'home' }" icon-left="arrowLeft">返回赛事大厅</TmButton>
      </EmptyState>
      <ErrorState v-else title="无法加载赛事" :error="req.error.value" @retry="reload" />
    </div>

    <template v-else-if="detail">
      <header class="tl__head">
        <div class="tl__cover">
          <CoverPattern :seed="detail.id" />
        </div>
        <div class="tl__headinner container container--wide">
          <div class="tl__plate">
            <div class="tl__chips">
              <StatusStamp type="tournament" :status="detail.status" size="lg" />
              <RulesetChip :ruleset="detail.ruleset" :format="detail.format" />
              <span class="tl__id tm-num">#{{ String(detail.id).padStart(3, '0') }}</span>
            </div>
            <h1 class="tl__title">{{ detail.name }}</h1>
            <dl class="tl__meta">
              <div>
                <dt><TmIcon name="calendar" :size="14" /><span class="sr-only">开赛日期</span></dt>
                <dd class="tm-num">{{ detail.startDate ? formatDate(detail.startDate) : '日期待定' }}</dd>
              </div>
              <div>
                <dt><TmIcon :name="isTeam ? 'users' : 'user'" :size="14" /><span class="sr-only">参赛</span></dt>
                <dd><span class="tm-num">{{ formatNumber(entrantCount, '0') }}</span> {{ entrantLabel }}</dd>
              </div>
              <div v-if="!isTeam">
                <dt><TmIcon name="ticket" :size="14" /><span class="sr-only">报名</span></dt>
                <dd><span class="tm-num">{{ formatNumber(detail.registrationCount, '0') }}</span> 份报名</dd>
              </div>
              <div v-if="detail.creator?.username || detail.creatorName">
                <dt><TmIcon name="flag" :size="14" /><span class="sr-only">主办</span></dt>
                <dd>{{ detail.creator?.username || detail.creatorName }}</dd>
              </div>
              <div>
                <dt><TmIcon name="clock" :size="14" /><span class="sr-only">时区</span></dt>
                <dd class="tm-num">UTC+8</dd>
              </div>
            </dl>
            <div v-if="roleChips.length" class="tl__roles">
              <span class="tm-eyebrow">我的身份</span>
              <StatusStamp v-for="r in roleChips" :key="r" kind="signal" :label="r" size="sm" />
            </div>
          </div>
          <div class="tl__ctas">
            <TmButton v-if="cta" variant="primary" size="lg" :to="cta.to" icon-right="arrowRight">{{ cta.label }}</TmButton>
            <TmButton
              v-if="canConsole"
              variant="secondary"
              size="lg"
              :to="{ name: 'console-overview', params: { id } }"
              icon-left="console"
            >
              管理台
            </TmButton>
          </div>
        </div>
      </header>

      <nav ref="tabsEl" class="tl__tabs" aria-label="赛事导航">
        <div class="container container--wide tl__tabsinner scroll-tabs">
          <RouterLink
            v-for="(t, i) in tabs"
            :key="t.name"
            :to="{ name: t.name, params: { id } }"
            class="tl__tab"
            :class="{ 'is-active': route.name === t.name }"
            :aria-current="route.name === t.name ? 'page' : undefined"
          >
            <span class="tl__tabno tm-num">{{ String(i + 1).padStart(2, '0') }}</span>
            <span>{{ t.label }}</span>
          </RouterLink>
        </div>
      </nav>

      <div class="container container--wide page-section tl__body">
        <RouterView v-slot="{ Component }">
          <component :is="Component" :key="`${id}-${String(route.name)}`" />
        </RouterView>
      </div>
    </template>
  </div>
</template>

<style scoped>
.tl__head {
  position: relative;
  border-bottom: 1px solid var(--border);
}

.tl__cover {
  height: 200px;
  background: var(--cover-bg);
  overflow: hidden;
}

.tl__cover--loading {
  height: 200px;
  background: var(--surface-3);
}

.tl__headinner {
  position: relative;
  display: flex;
  flex-wrap: wrap;
  align-items: flex-end;
  justify-content: space-between;
  gap: 20px;
  margin-top: -96px;
  padding-bottom: 24px;
}

.tl__plate {
  flex: 1 1 560px;
  min-width: 0;
  max-width: 900px;
  padding: 24px 28px;
  background: var(--surface);
  border: 1px solid var(--border);
  box-shadow: var(--shadow-pop);
  clip-path: polygon(0 0, calc(100% - var(--chamfer-lg)) 0, 100% var(--chamfer-lg), 100% 100%, 0 100%);
}

.tl__chips {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
}

.tl__id {
  margin-left: auto;
  font-size: 0.75rem;
  color: var(--text-muted);
}

.tl__title {
  margin: 14px 0 12px;
  font-size: clamp(2rem, 1.3rem + 2.8vw, 3.5rem);
  line-height: 1;
  font-weight: 800;
  font-stretch: 120%;
  letter-spacing: -0.03em;
  overflow-wrap: anywhere;
}

:lang(zh) .tl__title {
  letter-spacing: normal;
}

.tl__meta {
  display: flex;
  flex-wrap: wrap;
  gap: 8px 20px;
  margin: 0;
  font-size: 0.875rem;
  color: var(--text-secondary);
}

.tl__meta div {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}

.tl__meta dt {
  display: inline-flex;
  color: var(--text-muted);
}

.tl__meta dd {
  margin: 0;
  overflow-wrap: anywhere;
}

.tl__roles {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
  margin-top: 14px;
  padding-top: 12px;
  border-top: 1px dashed var(--border);
}

.tl__ctas {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
}

.tl__tabs {
  position: sticky;
  top: var(--header-h);
  z-index: 50;
  background: var(--bg);
  border-bottom: 1px solid var(--border);
}

.tl__tabsinner {
  gap: 2px;
}

.tl__tab {
  position: relative;
  display: inline-flex;
  align-items: baseline;
  gap: 6px;
  padding: 14px 14px 13px;
  color: var(--text-secondary);
  font-weight: 600;
  font-size: 0.9375rem;
  white-space: nowrap;
  scroll-snap-align: start;
}

.tl__tab:hover {
  color: var(--text);
  text-decoration: none;
}

.tl__tabno {
  font-size: 0.6875rem;
  color: var(--text-muted);
}

.tl__tab.is-active {
  color: var(--text);
}

.tl__tab.is-active .tl__tabno {
  color: var(--accent-text);
}

.tl__tab.is-active::after {
  content: '';
  position: absolute;
  left: 10px;
  right: 10px;
  bottom: -1px;
  height: 3px;
  background: var(--signal-strong);
  box-shadow: 0 1px 0 var(--text);
}

.tl__body {
  min-width: 0;
}

@media (max-width: 1023px) {
  .tl__tabs {
    top: 56px;
  }

  .tl__cover,
  .tl__cover--loading {
    height: 160px;
  }
}

@media (max-width: 767px) {
  .tl__cover,
  .tl__cover--loading {
    height: 132px;
  }

  .tl__headinner {
    margin-top: -64px;
  }

  .tl__plate {
    padding: 18px;
  }

  .tl__ctas {
    width: 100%;
  }

  .tl__ctas > * {
    flex: 1 1 160px;
  }
}
</style>
