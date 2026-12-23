import { createRouter, createWebHistory } from 'vue-router'
import { useAuthStore } from '@/stores/auth'

const HomeView = () => import('@/views/HomeView.vue')

const tournamentChildren = [
  { path: '', name: 'tournament', redirect: (to) => ({ name: 'tournament-overview', params: to.params }) },
  {
    path: 'overview',
    name: 'tournament-overview',
    component: () => import('@/views/TournamentOverviewView.vue'),
    meta: { title: '总览', tournamentTab: true },
  },
  {
    path: 'registration',
    name: 'tournament-registration',
    component: () => import('@/views/TournamentRegistrationView.vue'),
    meta: { title: '报名', tournamentTab: true },
  },
  {
    path: 'teams',
    name: 'tournament-teams',
    component: () => import('@/views/TournamentTeamsView.vue'),
    meta: { title: '战队', tournamentTab: true },
  },
  {
    path: 'roster',
    name: 'tournament-roster',
    component: () => import('@/views/TournamentRosterView.vue'),
    meta: { title: '名单', tournamentTab: true },
  },
  {
    path: 'mappools',
    name: 'tournament-mappools',
    component: () => import('@/views/TournamentMappoolsView.vue'),
    meta: { title: '图池', tournamentTab: true },
  },
  {
    path: 'standings',
    name: 'tournament-standings',
    component: () => import('@/views/TournamentStandingsView.vue'),
    meta: { title: '资格赛榜单', tournamentTab: true },
  },
  {
    path: 'bracket',
    name: 'tournament-bracket',
    component: () => import('@/views/TournamentBracketView.vue'),
    meta: { title: '对阵', tournamentTab: true },
  },
]

const consoleChildren = [
  { path: '', name: 'console', redirect: (to) => ({ name: 'console-overview', params: to.params }) },
  { path: 'overview', name: 'console-overview', component: () => import('@/views/console/StaffOverviewView.vue'), meta: { title: '管理台 · 总览' } },
  { path: 'registrations', name: 'console-registrations', component: () => import('@/views/console/StaffRegistrationsView.vue'), meta: { title: '管理台 · 报名审核' } },
  { path: 'teams', name: 'console-teams', component: () => import('@/views/console/StaffTeamsView.vue'), meta: { title: '管理台 · 战队审核' } },
  { path: 'stages', name: 'console-stages', component: () => import('@/views/console/StaffStagesView.vue'), meta: { title: '管理台 · 赛段与图池' } },
  { path: 'qualifiers', name: 'console-qualifiers', component: () => import('@/views/console/StaffQualifiersView.vue'), meta: { title: '管理台 · 资格赛' } },
  { path: 'bracket', name: 'console-bracket', component: () => import('@/views/console/StaffBracketView.vue'), meta: { title: '管理台 · 对阵' } },
  { path: 'roles', name: 'console-roles', component: () => import('@/views/console/StaffRolesView.vue'), meta: { title: '管理台 · 工作人员' } },
  { path: 'obs', name: 'console-obs', component: () => import('@/views/console/StaffObsView.vue'), meta: { title: '管理台 · 直播叠加' } },
]

const routes = [
  { path: '/', name: 'home', component: HomeView, meta: { title: '赛事大厅' } },
  { path: '/login', name: 'login', component: () => import('@/views/LoginView.vue'), meta: { title: '登录' } },
  {
    path: '/auth/callback',
    name: 'auth-callback',
    component: () => import('@/views/AuthCallbackView.vue'),
    meta: { title: '正在登录' },
  },
  {
    path: '/me',
    name: 'me',
    component: () => import('@/views/PlayerHubView.vue'),
    meta: { title: '我的', requiresAuth: true },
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
    meta: { title: '比赛详情' },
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
    meta: { title: '图池编辑器', requiresAuth: true, console: true },
  },
  {
    path: '/console/tournaments/:id(\\d+)/qualifiers/:sessionId(\\d+)',
    name: 'console-qualifier-session',
    component: () => import('@/views/console/QualifierSessionView.vue'),
    meta: { title: '资格赛成绩录入', requiresAuth: true, console: true },
  },
  {
    path: '/console/tournaments/:id(\\d+)/matches/:matchId(\\d+)',
    name: 'console-referee',
    component: () => import('@/views/console/RefereeView.vue'),
    meta: { title: '裁判台', requiresAuth: true, console: true },
  },
  {
    path: '/obs/:tournamentId(\\d+)',
    name: 'obs',
    component: () => import('@/views/ObsView.vue'),
    meta: { title: 'OBS Overlay', layout: 'bare', public: true },
  },
  {
    path: '/:pathMatch(.*)*',
    name: 'not-found',
    component: () => import('@/views/NotFoundView.vue'),
    meta: { title: '页面不存在' },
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
    if (!auth.loaded) auth.ensureLoaded()
    return true
  }
  await auth.ensureLoaded()
  if (!auth.isAuthenticated) {
    return { name: 'login', query: { redirect: to.fullPath } }
  }
  return true
})

router.afterEach((to) => {
  const titled = [...to.matched].reverse().find((r) => typeof r.meta?.title === 'string')
  const title = titled ? titled.meta.title : ''
  document.title = title ? `${title} · Tourney Manager` : 'Tourney Manager'
})

// Lazy chunk failed to load (e.g. after a redeploy) — fall back to a full reload once.
router.onError((error, to) => {
  const msg = String(error && error.message ? error.message : error)
  if (/Failed to fetch dynamically imported module|Importing a module script failed/i.test(msg)) {
    if (!sessionStorage.getItem('tm-chunk-reload')) {
      sessionStorage.setItem('tm-chunk-reload', '1')
      window.location.assign(to.fullPath)
    }
  }
})

export default router
