import { watch } from 'vue'
import { createRouter, createWebHistory } from 'vue-router'
import type { RouteRecordRaw } from 'vue-router'

declare module 'vue-router' {
  interface RouteMeta {
    titleKey?: string
    tournamentTab?: boolean
    requiresAuth?: boolean
    console?: boolean
    layout?: 'bare'
    public?: boolean
  }
}
import { useAuthStore } from '@/stores/auth'
import { i18n, t } from '@/i18n'

const HomeView = () => import('@/views/HomeView.vue')

const tournamentChildren: RouteRecordRaw[] = [
  { path: '', name: 'tournament', redirect: (to) => ({ name: 'tournament-overview', params: to.params }) },
  {
    path: 'overview',
    name: 'tournament-overview',
    component: () => import('@/views/TournamentOverviewView.vue'),
    meta: { titleKey: 'meta.tournamentOverview', tournamentTab: true },
  },
  {
    path: 'registration',
    name: 'tournament-registration',
    component: () => import('@/views/TournamentRegistrationView.vue'),
    meta: { titleKey: 'meta.tournamentRegistration', tournamentTab: true },
  },
  {
    path: 'teams',
    name: 'tournament-teams',
    component: () => import('@/views/TournamentTeamsView.vue'),
    meta: { titleKey: 'meta.tournamentTeams', tournamentTab: true },
  },
  {
    path: 'draft',
    name: 'tournament-draft',
    component: () => import('@/views/TournamentDraftView.vue'),
    meta: { titleKey: 'meta.tournamentDraft', tournamentTab: true },
  },
  {
    path: 'coaches',
    name: 'tournament-coaches',
    component: () => import('@/views/TournamentCoachesView.vue'),
    meta: { titleKey: 'meta.tournamentCoaches', tournamentTab: true },
  },
  {
    path: 'roster',
    name: 'tournament-roster',
    component: () => import('@/views/TournamentRosterView.vue'),
    meta: { titleKey: 'meta.tournamentRoster', tournamentTab: true },
  },
  {
    path: 'mappools',
    name: 'tournament-mappools',
    component: () => import('@/views/TournamentMappoolsView.vue'),
    meta: { titleKey: 'meta.tournamentMappools', tournamentTab: true },
  },
  {
    path: 'standings',
    name: 'tournament-standings',
    component: () => import('@/views/TournamentStandingsView.vue'),
    meta: { titleKey: 'meta.tournamentStandings', tournamentTab: true },
  },
  {
    path: 'groups',
    name: 'tournament-groups',
    component: () => import('@/views/TournamentGroupsView.vue'),
    meta: { titleKey: 'meta.tournamentGroups', tournamentTab: true },
  },
  {
    path: 'swiss',
    name: 'tournament-swiss',
    component: () => import('@/views/TournamentSwissView.vue'),
    meta: { titleKey: 'meta.tournamentSwiss', tournamentTab: true },
  },
  {
    path: 'battle-royale',
    name: 'tournament-battle-royale',
    component: () => import('@/views/TournamentBattleRoyaleView.vue'),
    meta: { titleKey: 'meta.tournamentBattleRoyale', tournamentTab: true },
  },
  {
    path: 'icpc',
    name: 'tournament-icpc',
    component: () => import('@/views/TournamentIcpcView.vue'),
    meta: { titleKey: 'meta.tournamentIcpc', tournamentTab: true },
  },
  {
    path: 'bracket',
    name: 'tournament-bracket',
    component: () => import('@/views/TournamentBracketView.vue'),
    meta: { titleKey: 'meta.tournamentBracket', tournamentTab: true },
  },
]

const consoleChildren: RouteRecordRaw[] = [
  { path: '', name: 'console', redirect: (to) => ({ name: 'console-overview', params: to.params }) },
  { path: 'overview', name: 'console-overview', component: () => import('@/views/console/StaffOverviewView.vue'), meta: { titleKey: 'meta.consoleOverview' } },
  { path: 'registrations', name: 'console-registrations', component: () => import('@/views/console/StaffRegistrationsView.vue'), meta: { titleKey: 'meta.consoleRegistrations' } },
  { path: 'teams', name: 'console-teams', component: () => import('@/views/console/StaffTeamsView.vue'), meta: { titleKey: 'meta.consoleTeams' } },
  { path: 'draft', name: 'console-draft', component: () => import('@/views/console/StaffDraftView.vue'), meta: { titleKey: 'meta.consoleDraft' } },
  { path: 'coaches', name: 'console-coaches', component: () => import('@/views/console/StaffCoachesView.vue'), meta: { titleKey: 'meta.consoleCoaches' } },
  { path: 'stages', name: 'console-stages', component: () => import('@/views/console/StaffStagesView.vue'), meta: { titleKey: 'meta.consoleStages' } },
  { path: 'qualifiers', name: 'console-qualifiers', component: () => import('@/views/console/StaffQualifiersView.vue'), meta: { titleKey: 'meta.consoleQualifiers' } },
  { path: 'groups', name: 'console-groups', component: () => import('@/views/console/StaffGroupsView.vue'), meta: { titleKey: 'meta.consoleGroups' } },
  { path: 'swiss', name: 'console-swiss', component: () => import('@/views/console/StaffSwissView.vue'), meta: { titleKey: 'meta.consoleSwiss' } },
  { path: 'battle-royale', name: 'console-battle-royale', component: () => import('@/views/console/StaffBattleRoyaleView.vue'), meta: { titleKey: 'meta.consoleBattleRoyale' } },
  { path: 'icpc', name: 'console-icpc', component: () => import('@/views/console/StaffIcpcView.vue'), meta: { titleKey: 'meta.consoleIcpc' } },
  { path: 'bracket', name: 'console-bracket', component: () => import('@/views/console/StaffBracketView.vue'), meta: { titleKey: 'meta.consoleBracket' } },
  { path: 'roles', name: 'console-roles', component: () => import('@/views/console/StaffRolesView.vue'), meta: { titleKey: 'meta.consoleRoles' } },
  { path: 'obs', name: 'console-obs', component: () => import('@/views/console/StaffObsView.vue'), meta: { titleKey: 'meta.consoleObs' } },
]

const routes: RouteRecordRaw[] = [
  { path: '/', name: 'home', component: HomeView, meta: { titleKey: 'meta.home' } },
  { path: '/login', name: 'login', component: () => import('@/views/LoginView.vue'), meta: { titleKey: 'meta.login' } },
  {
    path: '/auth/callback',
    name: 'auth-callback',
    component: () => import('@/views/AuthCallbackView.vue'),
    meta: { titleKey: 'meta.authCallback' },
  },
  {
    path: '/me',
    name: 'me',
    component: () => import('@/views/PlayerHubView.vue'),
    meta: { titleKey: 'meta.me', requiresAuth: true },
  },
  {
    path: '/tournaments/:id(\\d+)',
    component: () => import('@/views/TournamentLayoutView.vue'),
    children: tournamentChildren,
  },
  {
    path: '/tournaments/:id(\\d+)/matches/:matchId(\\d+)',
    name: 'match-detail',
    component: () => import('@/views/MatchDetailView.vue'),
    meta: { titleKey: 'meta.matchDetail' },
  },
  {
    path: '/console/tournaments/:id(\\d+)',
    component: () => import('@/views/console/StaffConsoleLayout.vue'),
    meta: { requiresAuth: true, console: true },
    children: consoleChildren,
  },
  {
    path: '/console/tournaments/:id(\\d+)/mappools/:mappoolId(\\d+)',
    name: 'console-mappool-editor',
    component: () => import('@/views/console/MappoolEditorView.vue'),
    meta: { titleKey: 'meta.consoleMappoolEditor', requiresAuth: true, console: true },
  },
  {
    path: '/console/tournaments/:id(\\d+)/qualifiers/:sessionId(\\d+)',
    name: 'console-qualifier-session',
    component: () => import('@/views/console/QualifierSessionView.vue'),
    meta: { titleKey: 'meta.consoleQualifierSession', requiresAuth: true, console: true },
  },
  {
    path: '/console/tournaments/:id(\\d+)/matches/:matchId(\\d+)',
    name: 'console-referee',
    component: () => import('@/views/console/RefereeView.vue'),
    meta: { titleKey: 'meta.consoleReferee', requiresAuth: true, console: true },
  },
  {
    path: '/obs/:tournamentId(\\d+)',
    name: 'obs',
    component: () => import('@/views/ObsView.vue'),
    meta: { titleKey: 'meta.obs', layout: 'bare', public: true },
  },
  {
    path: '/:pathMatch(.*)*',
    name: 'not-found',
    component: () => import('@/views/NotFoundView.vue'),
    meta: { titleKey: 'meta.notFound' },
  },
]

const router = createRouter({
  history: createWebHistory(import.meta.env.BASE_URL),
  routes,
  scrollBehavior(to, from, savedPosition) {
    if (savedPosition) return savedPosition
    if (to.path === from.path) return false
    // Switching tabs inside the same tournament keeps the header in view instead of jumping.
    const toT = to.matched[0]?.path
    if (toT && toT === from.matched[0]?.path && to.params.id === from.params.id && to.meta.tournamentTab) {
      return false
    }
    if (to.hash) return { el: to.hash, top: 80 }
    return { top: 0 }
  },
})

router.beforeEach(async (to) => {
  if (to.meta.layout === 'bare') return true
  const auth = useAuthStore()
  const needsAuth = to.matched.some((r) => r.meta && r.meta.requiresAuth)
  if (!needsAuth) {
    // Hydrate in the background for public pages; never blocks navigation.
    void auth.ensureLoaded()
    return true
  }
  await auth.ensureLoaded()
  if (!auth.isAuthenticated) {
    return { name: 'login', query: { redirect: to.fullPath } }
  }
  return true
})

export function updateDocumentTitle(to = router.currentRoute.value) {
  if (typeof document === 'undefined' || !to) return
  const titled = [...to.matched].reverse().find((r) => typeof r.meta?.titleKey === 'string')
  const title = titled?.meta.titleKey ? t(titled.meta.titleKey) : ''
  document.title = title ? `${title} · Tourney Manager` : 'Tourney Manager'
}

const recoveryKey = 'tm-chunk-reload'
router.afterEach((to, _from, failure) => {
  if (!failure) {
    try { sessionStorage.removeItem(recoveryKey) } catch { /* storage disabled */ }
  }
  updateDocumentTitle(to)
})

watch(i18n.global.locale, () => {
  updateDocumentTitle(router.currentRoute.value)
})

// Lazy chunk failed to load (e.g. after a redeploy) — fall back to a full reload once.
router.onError((error, to) => {
  const msg = String(error && error.message ? error.message : error)
  if (/Failed to fetch dynamically imported module|Importing a module script failed/i.test(msg)) {
    const marker = JSON.stringify([import.meta.url, to.fullPath])
    try {
      if (sessionStorage.getItem(recoveryKey) !== marker) {
        sessionStorage.setItem(recoveryKey, marker)
        window.location.assign(router.resolve(to).href)
        return
      }
    } catch { /* storage disabled: no automatic reload loop */ }
    window.alert(t('audit.reload'))
  }
})

export default router
