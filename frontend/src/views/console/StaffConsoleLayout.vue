<script setup lang="ts">
import type { ApiId } from '@/api'
import { computed, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRoute, useRouter } from 'vue-router'
import { tournaments as tournamentsApi } from '@/api'
import { useAsync } from '@/composables/useAsync'
import { useAuthStore } from '@/stores/auth'
import { roleLabel } from '@/utils/labels'
import { provideConsoleContext } from '@/components/console/consoleContext'
import StatusStamp from '@/components/StatusStamp.vue'
import RulesetChip from '@/components/RulesetChip.vue'
import TmButton from '@/components/TmButton.vue'
import TmIcon from '@/components/TmIcon.vue'
import LoadingSkeleton from '@/components/LoadingSkeleton.vue'
import ErrorState from '@/components/ErrorState.vue'

const { t } = useI18n()
const route = useRoute()
const router = useRouter()
const auth = useAuthStore()

const id = computed(() => String(route.params.id || ''))
const req = useAsync((tid: ApiId, signal: AbortSignal) => tournamentsApi.get(tid, { signal }))
const tournament = computed(() => req.data.value)

function reload() {
  if (!id.value) return Promise.resolve()
  return req.run(id.value)
}

watch(
  () => (route.params.id ? `${route.params.id}|${auth.isAuthenticated}|${auth.user?.osuUserId ?? ''}` : null),
  (key, prev) => {
    if (!key) return
    if (!prev || key.split('|')[0] !== prev.split('|')[0]) req.reset()
    reload()
  },
  { immediate: true },
)

const permissions = computed(() => (Array.isArray(tournament.value?.myPermissions) ? tournament.value.myPermissions : []))
const roles = computed(() => (Array.isArray(tournament.value?.myRoles) ? tournament.value.myRoles : []))
const can = (perm: string) => permissions.value.includes(perm)
const canGrantHost = computed(() => roles.value.includes('HOST') || roles.value.includes('SUPER_ADMIN') || auth.superAdmin)
const isPremade = computed(() => tournament.value?.format === 'TEAM_PREMADE')
const isDraftFormat = computed(() => tournament.value?.format === 'TEAM_DRAFT')
const isBattleRoyale = computed(() => tournament.value?.format === 'BATTLE_ROYALE')
const isIcpc = computed(() => tournament.value?.format === 'ICPC')
const isTeam = computed(() => isPremade.value || isDraftFormat.value || isIcpc.value)
const coachEnabled = computed(() => !!tournament.value?.coachEnabled)
const hasGroups = computed(() => !isBattleRoyale.value && !isIcpc.value && tournament.value?.prelimFormat === 'GROUP_STAGE')
const hasSwiss = computed(() => !isBattleRoyale.value && !isIcpc.value && tournament.value?.prelimFormat === 'SWISS')
const isArchived = computed(() => tournament.value?.status === 'ARCHIVED')

const ITEMS = computed(() => [
  { name: 'console-overview', label: t('console.layout.navOverview'), en: 'OVERVIEW', icon: 'grid', perm: 'view' },
  { name: 'console-registrations', label: t('console.layout.navRegistrations'), en: 'ENTRIES', icon: 'user', perm: 'review', individual: true },
  { name: 'console-draft', label: t('console.layout.navDraft'), en: 'DRAFT', icon: 'users', perm: ['manage', 'view'], draft: true },
  { name: 'console-teams', label: t('console.layout.navTeams'), en: 'TEAMS', icon: 'users', perm: 'review', premade: true },
  { name: 'console-coaches', label: t('console.layout.navCoaches'), en: 'COACHES', icon: 'flag', perm: ['review', 'manage'], coach: true },
  { name: 'console-battle-royale', label: t('console.layout.navBattleRoyale'), en: 'ROOMS', icon: 'target', perm: ['bracket', 'match', 'view'], br: true },
  { name: 'console-icpc', label: t('console.layout.navIcpc'), en: 'SCOREBOARD', icon: 'grid', perm: ['bracket', 'match', 'mappool', 'view'], icpc: true },
  { name: 'console-stages', label: t('console.layout.navStages'), en: 'STAGES', icon: 'music', perm: 'mappool', standardOnly: true },
  { name: 'console-qualifiers', label: t('console.layout.navQualifiers'), en: 'QUALIFIERS', icon: 'target', perm: 'qualifier', standardOnly: true },
  { name: 'console-groups', label: t('console.layout.navGroups'), en: 'GROUPS', icon: 'grid', perm: ['bracket', 'match'], groups: true },
  { name: 'console-swiss', label: t('console.layout.navSwiss'), en: 'SWISS', icon: 'shuffle', perm: ['bracket', 'match'], swiss: true },
  { name: 'console-bracket', label: t('console.layout.navBracket'), en: 'BRACKET', icon: 'bracket', perm: ['bracket', 'match'], standardOnly: true },
  { name: 'console-roles', label: t('console.layout.navRoles'), en: 'STAFF', icon: 'shield', perm: 'view' },
  { name: 'console-obs', label: t('console.layout.navObs'), en: 'OBS', icon: 'broadcast', perm: ['obs', 'view'] },
])

const navItems = computed(() =>
  ITEMS.value.filter((item) => {
    const perms = Array.isArray(item.perm) ? item.perm : [item.perm]
    if (!perms.some((p) => can(p))) return false
    if (item.individual && (isPremade.value || isIcpc.value)) return false
    if (item.premade && !isPremade.value && !isIcpc.value) return false
    if (item.draft && !isDraftFormat.value) return false
    if (item.coach && !coachEnabled.value) return false
    if (item.br && !isBattleRoyale.value) return false
    if (item.icpc && !isIcpc.value) return false
    if (item.standardOnly && (isBattleRoyale.value || isIcpc.value)) return false
    if (item.groups && !hasGroups.value) return false
    if (item.swiss && !hasSwiss.value) return false
    return true
  }).map((item, i) => ({ ...item, n: String(i + 1).padStart(2, '0') })),
)

const navIndexMap = computed<Record<string, string>>(() => {
  const map: Record<string, string> = {}
  for (const item of navItems.value) map[item.name] = item.n
  return map
})

const sectionIndex = (routeName: string, fallback = '01') => navIndexMap.value[routeName] ?? fallback

provideConsoleContext({
  id,
  tournament,
  loading: req.loading,
  error: req.error,
  reload,
  permissions,
  roles,
  can,
  canGrantHost,
  isTeam,
  isPremade,
  isDraftFormat,
  isBattleRoyale,
  isIcpc,
  coachEnabled,
  hasGroups,
  hasSwiss,
  isArchived,
  sectionIndex,
})

const hasAccess = computed(() => can('view'))
const staffRoleChips = computed(() =>
  roles.value
    .filter((r) => r !== 'PLAYER' && r !== 'COACH')
    .map((r) => ({ key: r, label: roleLabel(r, t), host: r === 'HOST' || r === 'SUPER_ADMIN' })),
)

const loginTo = computed(() => ({ name: 'login', query: { redirect: route.fullPath } }))
const publicTo = computed(() => ({ name: 'tournament-overview', params: { id: id.value } }))

function goBack() {
  if (window.history.state && window.history.state.back) router.back()
  else router.push({ name: 'home' })
}

const errorKind = computed(() => {
  const e = req.error.value
  if (!e) return null
  if (e.status === 401) return 'auth'
  if (e.status === 403) return 'forbidden'
  if (e.status === 404) return 'missing'
  return 'error'
})
</script>

<template>
  <div class="cs container container--wide">
    <!-- Not signed in -->
    <section v-if="auth.loaded && !auth.isAuthenticated" class="cs__gate panel panel--pad">
      <p class="cs__code tm-num" aria-hidden="true">401</p>
      <h1 class="tm-h2">{{ t('console.layout.authTitle') }}</h1>
      <p class="tm-secondary">{{ t('console.layout.authDesc') }}</p>
      <div class="cluster">
        <TmButton variant="primary" :to="loginTo" icon-left="login">{{ t('nav.login') }}</TmButton>
        <TmButton variant="ghost" :to="publicTo">{{ t('console.layout.viewPublic') }}</TmButton>
      </div>
    </section>

    <!-- Loading -->
    <div v-else-if="!tournament && (req.loading.value || !req.loaded.value) && !req.error.value" class="cs__loading">
      <LoadingSkeleton variant="header" />
      <LoadingSkeleton variant="table" :count="5" />
    </div>

    <!-- Load failure -->
    <section v-else-if="!tournament && errorKind && errorKind !== 'error'" class="cs__gate panel panel--pad">
      <p class="cs__code tm-num" aria-hidden="true">{{ errorKind === 'missing' ? '404' : errorKind === 'auth' ? '401' : '403' }}</p>
      <h1 class="tm-h2">{{ errorKind === 'missing' ? t('console.layout.notFoundTitle') : errorKind === 'auth' ? t('console.layout.expiredTitle') : t('console.layout.forbiddenTitle') }}</h1>
      <p class="tm-secondary">{{ req.error.value?.message }}</p>
      <div class="cluster">
        <TmButton v-if="errorKind === 'auth'" variant="primary" :to="loginTo" icon-left="login">{{ t('auth.relogin') }}</TmButton>
        <TmButton variant="secondary" :to="{ name: 'home' }" icon-left="arrowLeft">{{ t('console.layout.backToLobby') }}</TmButton>
      </div>
    </section>
    <ErrorState v-else-if="!tournament && req.error.value" :title="t('console.layout.loadError')" :error="req.error.value" @retry="reload" />

    <!-- Loaded without staff access -->
    <section v-else-if="tournament && !hasAccess" class="cs__gate panel panel--pad">
      <p class="cs__code tm-num" aria-hidden="true">403</p>
      <h1 class="tm-h2">{{ t('console.layout.notStaffTitle', { name: tournament.name }) }}</h1>
      <p class="tm-secondary">
        {{ t('console.layout.notStaffDesc') }}
      </p>
      <p v-if="roles.length" class="tm-sm tm-muted">
        {{ t('console.layout.currentRoles') }}<span v-for="r in roles" :key="r" class="cs__chip">{{ roleLabel(r, t) }}</span>
      </p>
      <div class="cluster">
        <TmButton variant="primary" :to="publicTo" icon-left="arrowLeft">{{ t('console.layout.backToTournament') }}</TmButton>
        <TmButton variant="ghost" :to="{ name: 'home' }">{{ t('nav.lobby') }}</TmButton>
      </div>
    </section>

    <!-- Console shell -->
    <template v-else-if="tournament">
      <header class="cs__top">
        <div class="cs__title-block">
          <p class="tm-eyebrow">
            {{ t('console.layout.eyebrow') }} <span class="tm-num">#{{ tournament.id }}</span>
          </p>
          <h1 class="cs__title tm-h1 break-anywhere">{{ tournament.name }}</h1>
          <div class="cluster cs__meta">
            <StatusStamp type="tournament" :status="tournament.status" />
            <RulesetChip :ruleset="tournament.ruleset" :format="tournament.format" size="sm" />
            <span v-for="c in staffRoleChips" :key="c.key" class="cs__chip" :class="{ 'is-host': c.host }">{{ c.label }}</span>
          </div>
        </div>
        <div class="cs__top-actions">
          <TmButton variant="ghost" size="sm" icon-left="arrowLeft" @click="goBack">{{ t('common.back') }}</TmButton>
          <TmButton variant="secondary" size="sm" :to="publicTo" icon-right="external">{{ t('console.layout.publicPage') }}</TmButton>
        </div>
      </header>

      <div class="cs__body">
        <nav class="cs__rail" :aria-label="t('a11y.consoleNav')">
          <p class="tm-eyebrow cs__rail-head">SECTIONS</p>
          <ul class="cs__nav">
            <li v-for="item in navItems" :key="item.name">
              <RouterLink :to="{ name: item.name, params: { id } }" class="cs__link" active-class="is-active">
                <span class="cs__n tm-num">{{ item.n }}</span>
                <TmIcon :name="item.icon" :size="17" />
                <span class="cs__label">{{ item.label }}</span>
                <span class="cs__en">{{ item.en }}</span>
              </RouterLink>
            </li>
          </ul>
          <div v-if="tournament.status === 'ARCHIVED'" class="cs__archived">
            <TmIcon name="lock" :size="15" />
            <span>{{ t('console.layout.archivedNotice') }}</span>
          </div>
        </nav>

        <section class="cs__main">
          <RouterView v-slot="{ Component }">
            <component :is="Component" :key="id" />
          </RouterView>
        </section>
      </div>
    </template>
  </div>
</template>

<style scoped>
.cs {
  padding-block: 24px 48px;
}

.cs__loading {
  display: flex;
  flex-direction: column;
  gap: 24px;
}

.cs__gate {
  max-width: 640px;
  margin: 32px auto;
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.cs__code {
  font-size: clamp(2.5rem, 2rem + 2vw, 3.5rem);
  font-weight: 700;
  line-height: 1;
  color: var(--accent-text);
}

.cs__top {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-end;
  justify-content: space-between;
  gap: 16px 24px;
  padding-bottom: 20px;
  margin-bottom: 24px;
  border-bottom: 1px solid var(--border);
  position: relative;
}

.cs__top::after {
  content: '';
  position: absolute;
  left: 0;
  bottom: -1px;
  width: 96px;
  height: 3px;
  background: var(--signal);
}

.cs__title-block {
  display: flex;
  flex-direction: column;
  gap: 8px;
  min-width: 0;
  flex: 1 1 360px;
}

.cs__meta {
  --cluster-gap: 8px;
}

.cs__chip {
  display: inline-flex;
  align-items: center;
  height: 24px;
  padding: 0 8px;
  margin-right: 4px;
  border-radius: var(--radius-stamp);
  border: 1px solid var(--accent-border);
  background: var(--accent-subtle);
  color: var(--accent-text);
  font-family: var(--font-mono);
  font-size: 0.75rem;
  font-weight: 600;
}

.cs__chip.is-host {
  background: var(--surface-inverse);
  border-color: var(--surface-inverse);
  color: var(--text-inverse);
}

.cs__top-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.cs__body {
  display: grid;
  grid-template-columns: 232px minmax(0, 1fr);
  gap: 32px;
  align-items: start;
}

.cs__rail {
  position: sticky;
  top: calc(var(--header-h) + 16px);
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.cs__rail-head {
  padding-left: 12px;
}

.cs__nav {
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.cs__link {
  position: relative;
  display: grid;
  grid-template-columns: 22px 18px minmax(0, 1fr);
  grid-template-rows: auto auto;
  column-gap: 10px;
  align-items: center;
  padding: 9px 12px;
  border-radius: var(--radius-control);
  color: var(--text-secondary);
  text-decoration: none;
  transition: background-color var(--dur-1) var(--ease-out), color var(--dur-1) var(--ease-out);
}

.cs__link:hover {
  background: var(--surface-2);
  color: var(--text);
  text-decoration: none;
}

.cs__link .tm-icon {
  grid-row: 1 / span 2;
  grid-column: 2;
}

.cs__n {
  grid-row: 1 / span 2;
  font-size: 0.75rem;
  font-weight: 600;
  color: var(--text-muted);
}

.cs__label {
  grid-column: 3;
  font-weight: 600;
  font-size: 0.875rem;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.cs__en {
  grid-column: 3;
  font-family: var(--font-mono);
  font-size: 0.75rem;
  letter-spacing: 0.08em;
  color: var(--text-muted);
}

.cs__link.is-active {
  background: var(--surface);
  color: var(--text);
  box-shadow: inset 0 0 0 1px var(--border);
}

.cs__link.is-active::before {
  content: '';
  position: absolute;
  left: 0;
  top: 8px;
  bottom: 8px;
  width: 3px;
  border-radius: 2px;
  background: var(--signal-strong);
}

.cs__link.is-active .cs__n {
  color: var(--accent-text);
}

.cs__archived {
  display: flex;
  gap: 8px;
  align-items: center;
  margin-top: 8px;
  padding: 10px 12px;
  border-radius: var(--radius-control);
  background: var(--surface-2);
  color: var(--text-muted);
  font-size: 0.75rem;
}

.cs__main {
  min-width: 0;
}

@media (max-width: 1279px) {
  .cs__body {
    grid-template-columns: 200px minmax(0, 1fr);
    gap: 24px;
  }
}

@media (max-width: 1023px) {
  .cs__body {
    grid-template-columns: minmax(0, 1fr);
    gap: 20px;
  }

  .cs__rail {
    position: static;
    gap: 0;
    margin-inline: -16px;
    padding-inline: 16px;
    border-bottom: 1px solid var(--border);
  }

  .cs__rail-head,
  .cs__archived {
    display: none;
  }

  .cs__nav {
    flex-direction: row;
    gap: 4px;
    overflow-x: auto;
    scrollbar-width: none;
  }

  .cs__nav::-webkit-scrollbar {
    display: none;
  }

  .cs__link {
    display: inline-flex;
    gap: 8px;
    padding: 10px 12px 12px;
    white-space: nowrap;
    border-radius: 0;
  }

  .cs__en {
    display: none;
  }

  .cs__link.is-active {
    background: transparent;
    box-shadow: none;
  }

  .cs__link.is-active::before {
    left: 10px;
    right: 10px;
    top: auto;
    bottom: 0;
    width: auto;
    height: 3px;
  }
}

@media (max-width: 767px) {
  .cs {
    padding-top: 16px;
  }

  .cs__n {
    display: none;
  }
}
</style>
