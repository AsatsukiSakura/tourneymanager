<script setup lang="ts">
import { useRegistrationWindow } from '@/composables/useRegistrationWindow'
import type { ApiId } from '@/api'
import { computed, nextTick, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRoute } from 'vue-router'
import { tournaments as tournamentsApi } from '@/api'
import { useAsync } from '@/composables/useAsync'
import { provideTournamentContext } from '@/composables/tournamentContext'
import { useAuthStore } from '@/stores/auth'
import { formatDate, formatNumber, hasCjk, needsPlainCjk } from '@/utils/format'
import { roleLabel } from '@/utils/labels'
import CoverPattern from '@/components/CoverPattern.vue'
import RulesetChip from '@/components/RulesetChip.vue'
import StatusStamp from '@/components/StatusStamp.vue'
import TmButton from '@/components/TmButton.vue'
import TmIcon from '@/components/TmIcon.vue'
import LoadingSkeleton from '@/components/LoadingSkeleton.vue'
import ErrorState from '@/components/ErrorState.vue'
import EmptyState from '@/components/EmptyState.vue'

const { t: tr } = useI18n()
const route = useRoute()
const auth = useAuthStore()
const id = computed(() => String(route.params.id || ''))

const req = useAsync((tid: ApiId, signal: AbortSignal) => tournamentsApi.get(tid, { signal }))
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
const isPremade = computed(() => detail.value?.format === 'TEAM_PREMADE')
const isDraftFormat = computed(() => detail.value?.format === 'TEAM_DRAFT')
const isBattleRoyale = computed(() => detail.value?.format === 'BATTLE_ROYALE')
const isIcpc = computed(() => detail.value?.format === 'ICPC')
const isTeam = computed(() => isPremade.value || isDraftFormat.value || isIcpc.value)
const coachEnabled = computed(() => !!detail.value?.coachEnabled)
const hasGroups = computed(() => !isBattleRoyale.value && !isIcpc.value && detail.value?.prelimFormat === 'GROUP_STAGE')
const hasSwiss = computed(() => !isBattleRoyale.value && !isIcpc.value && detail.value?.prelimFormat === 'SWISS')

provideTournamentContext({
  detail,
  loading: req.loading,
  error: req.error,
  reload,
  canConsole,
  myRoles,
  myPermissions,
  isTeam,
  isPremade,
  isDraftFormat,
  isBattleRoyale,
  isIcpc,
  coachEnabled,
  hasGroups,
  hasSwiss,
})

const tabs = computed(() => {
  if (isIcpc.value) {
    return [
      { name: 'tournament-overview', label: tr('tournament.layout.tabOverview'), en: 'OVERVIEW' },
      { name: 'tournament-teams', label: tr('tournament.layout.tabTeams'), en: 'TEAMS' },
      { name: 'tournament-roster', label: tr('tournament.layout.tabRoster'), en: 'ROSTER' },
      { name: 'tournament-icpc', label: tr('tournament.layout.tabIcpc'), en: 'ICPC' },
    ]
  }
  if (isBattleRoyale.value) {
    return [
      { name: 'tournament-overview', label: tr('tournament.layout.tabOverview'), en: 'OVERVIEW' },
      { name: 'tournament-registration', label: tr('tournament.layout.tabEntry'), en: 'ENTRY' },
      { name: 'tournament-roster', label: tr('tournament.layout.tabRoster'), en: 'ROSTER' },
      { name: 'tournament-battle-royale', label: tr('tournament.layout.tabBattleRoyale'), en: 'ROOMS' },
    ]
  }
  const list = [{ name: 'tournament-overview', label: tr('tournament.layout.tabOverview'), en: 'OVERVIEW' }]
  if (isPremade.value) {
    list.push({ name: 'tournament-teams', label: tr('tournament.layout.tabTeams'), en: 'TEAMS' })
  } else if (isDraftFormat.value) {
    list.push(
      { name: 'tournament-registration', label: tr('tournament.layout.tabEntry'), en: 'ENTRY' },
      { name: 'tournament-draft', label: tr('tournament.layout.tabDraft'), en: 'DRAFT' },
    )
  } else {
    list.push({ name: 'tournament-registration', label: tr('tournament.layout.tabEntry'), en: 'ENTRY' })
  }
  if (coachEnabled.value) {
    list.push({ name: 'tournament-coaches', label: tr('tournament.layout.tabCoaches'), en: 'COACHES' })
  }
  list.push(
    { name: 'tournament-roster', label: tr('tournament.layout.tabRoster'), en: 'ROSTER' },
    { name: 'tournament-mappools', label: tr('tournament.layout.tabMappools'), en: 'MAPPOOLS' },
    { name: 'tournament-standings', label: tr('tournament.layout.tabStandings'), en: 'STANDINGS' },
  )
  if (hasGroups.value) {
    list.push({ name: 'tournament-groups', label: tr('tournament.layout.tabGroups'), en: 'GROUPS' })
  }
  if (hasSwiss.value) {
    list.push({ name: 'tournament-swiss', label: tr('tournament.layout.tabSwiss'), en: 'SWISS' })
  }
  list.push({ name: 'tournament-bracket', label: tr('tournament.layout.tabBracket'), en: 'BRACKET' })
  return list
})

const windowState = useRegistrationWindow(detail)
const cta = computed(() => {
  const t = detail.value
  if (!t) return null
  const p = { id: id.value }
  if (t.status === 'REGISTRATION') {
    const w = windowState.value
    const usesTeams = isPremade.value || isIcpc.value
    if (w === 'open') {
      if (usesTeams) return { label: tr('tournament.layout.ctaTeamReg'), to: { name: 'tournament-teams', params: p } }
      if (isDraftFormat.value) return { label: tr('tournament.layout.ctaDraftReg'), to: { name: 'tournament-registration', params: p } }
      return { label: tr('tournament.layout.ctaSoloReg'), to: { name: 'tournament-registration', params: p } }
    }
    return {
      label: w === 'upcoming' ? tr('tournament.layout.ctaUpcoming') : tr('tournament.layout.ctaViewReg'),
      to: { name: usesTeams ? 'tournament-teams' : 'tournament-registration', params: p },
    }
  }
  if (isIcpc.value && (t.status === 'QUALIFIERS' || t.status === 'BRACKET' || t.status === 'COMPLETED' || t.status === 'ARCHIVED')) {
    return { label: tr('tournament.layout.ctaIcpc'), to: { name: 'tournament-icpc', params: p } }
  }
  if (isBattleRoyale.value && (t.status === 'QUALIFIERS' || t.status === 'BRACKET' || t.status === 'COMPLETED' || t.status === 'ARCHIVED')) {
    return { label: tr('tournament.layout.ctaBattleRoyale'), to: { name: 'tournament-battle-royale', params: p } }
  }
  if (t.status === 'QUALIFIERS') {
    if (isDraftFormat.value && !(t.approvedTeamCount > 0)) {
      return { label: tr('tournament.layout.ctaDraftBoard'), to: { name: 'tournament-draft', params: p } }
    }
    return { label: tr('tournament.layout.ctaStandings'), to: { name: 'tournament-standings', params: p } }
  }
  if (t.status === 'BRACKET') return { label: tr('tournament.layout.ctaBracket'), to: { name: 'tournament-bracket', params: p } }
  if (t.status === 'COMPLETED' || t.status === 'ARCHIVED') return { label: tr('tournament.layout.ctaFinalBracket'), to: { name: 'tournament-bracket', params: p } }
  return null
})

const showEntrantMeta = computed(
  () => !isDraftFormat.value || (detail.value?.approvedTeamCount ?? 0) > 0 || (detail.value?.entrantCount ?? 0) > 0,
)
const entrantIcon = computed(() =>
  isTeam.value && (!isDraftFormat.value || (detail.value?.approvedTeamCount ?? 0) > 0) ? 'users' : 'user',
)
const entrantLabel = computed(() => {
  const t = detail.value
  if (isDraftFormat.value && !((t?.approvedTeamCount ?? 0) > 0)) {
    return (t?.entrantCount ?? 0) > 0 ? tr('common.playersCount') : tr('common.entriesCount')
  }
  return isTeam.value ? tr('common.teamsCount') : tr('common.playersCount')
})
const entrantCount = computed(() => {
  const t = detail.value
  if (!t) return 0
  if (isDraftFormat.value && !(t.approvedTeamCount > 0)) {
    return t.entrantCount > 0 ? t.entrantCount : t.registrationCount ?? 0
  }
  return isTeam.value ? t.approvedTeamCount ?? t.entrantCount ?? 0 : t.entrantCount ?? 0
})
const roleChips = computed(() => myRoles.value.map((r) => roleLabel(r, tr)))

const tabsEl = ref<HTMLElement | null>(null)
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
        :title="tr('tournament.layout.notFoundTitle')"
        :description="tr('tournament.layout.notFoundDesc')"
      >
        <TmButton variant="primary" :to="{ name: 'home' }" icon-left="arrowLeft">{{ tr('tournament.layout.backToLobby') }}</TmButton>
      </EmptyState>
      <ErrorState v-else :title="tr('tournament.layout.loadError')" :error="req.error.value" @retry="reload" />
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
            <h1
              class="tl__title"
              :class="{ 'has-cjk': hasCjk(detail.name), 'is-plain-cjk': needsPlainCjk(detail.name) }"
            >
              {{ detail.name }}
            </h1>
            <dl class="tl__meta">
              <div>
                <dt><TmIcon name="calendar" :size="14" /><span class="sr-only">{{ tr('tournament.layout.startDate') }}</span></dt>
                <dd class="tm-num">{{ detail.startDate ? formatDate(detail.startDate) : tr('home.dateTbd') }}</dd>
              </div>
              <div v-if="showEntrantMeta">
                <dt><TmIcon :name="entrantIcon" :size="14" /><span class="sr-only">{{ tr('tournament.layout.entrants') }}</span></dt>
                <dd><span class="tm-num">{{ formatNumber(entrantCount, '0') }}</span> {{ entrantLabel }}</dd>
              </div>
              <div v-if="!isPremade && !isIcpc">
                <dt><TmIcon name="ticket" :size="14" /><span class="sr-only">{{ tr('tournament.layout.registrations') }}</span></dt>
                <dd><span class="tm-num">{{ formatNumber(detail.registrationCount, '0') }}</span> {{ tr('common.entriesCount') }}</dd>
              </div>
              <div v-if="detail.creator?.username || detail.creatorName">
                <dt><TmIcon name="flag" :size="14" /><span class="sr-only">{{ tr('tournament.layout.host') }}</span></dt>
                <dd>{{ detail.creator?.username || detail.creatorName }}</dd>
              </div>
              <div>
                <dt><TmIcon name="clock" :size="14" /><span class="sr-only">{{ tr('tournament.layout.timezone') }}</span></dt>
                <dd class="tm-num">UTC+8</dd>
              </div>
            </dl>
            <div v-if="roleChips.length" class="tl__roles">
              <span class="tm-eyebrow">{{ tr('tournament.layout.myRoles') }}</span>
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
              {{ tr('nav.staffConsole') }}
            </TmButton>
          </div>
        </div>
      </header>

      <nav ref="tabsEl" class="tl__tabs" :aria-label="tr('a11y.tournamentNav')">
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
  font-family: var(--font-display);
  font-size: clamp(2rem, 1.3rem + 2.8vw, 3.5rem);
  line-height: 1;
  font-weight: 800;
  font-stretch: 120%;
  letter-spacing: -0.03em;
  overflow-wrap: anywhere;
}

.tl__title.has-cjk {
  letter-spacing: normal;
}

.tl__title.is-plain-cjk {
  font-family: var(--font-sans);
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
  font-size: 0.75rem;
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
