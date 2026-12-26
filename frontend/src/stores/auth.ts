import type { ApiId } from '@/api'
import type { AuthMe, AuthUser, StaffRole } from '@/api/types'
import { computed, ref } from 'vue'
import { defineStore } from 'pinia'
import { auth as authApi, toApiError } from '@/api'

type AuthState = Omit<AuthMe, 'user'> & { user: AuthUser | null }

function anonymousMe(prev: AuthState | null = null): AuthState {
  return {
    authenticated: false,
    user: null,
    superAdmin: false,
    staffRoles: [],
    devAuthEnabled: prev?.devAuthEnabled ?? false,
    osuLoginConfigured: prev?.osuLoginConfigured ?? false,
  }
}

function normalizeMe(raw: AuthMe | AuthState | null): AuthState {
  const me: Partial<AuthState> = raw && typeof raw === 'object' ? raw : {}
  return {
    authenticated: !!me.authenticated,
    user: me.user ?? null,
    superAdmin: !!me.superAdmin,
    staffRoles: Array.isArray(me.staffRoles)
      ? me.staffRoles.filter((r) => r && r.tournamentId != null && r.role)
      : [],
    devAuthEnabled: !!me.devAuthEnabled,
    osuLoginConfigured: !!me.osuLoginConfigured,
  }
}

export const useAuthStore = defineStore('auth', () => {
  const me = ref(anonymousMe())
  const loaded = ref(false)
  let inflight: Promise<AuthState> | null = null

  const isAuthenticated = computed(() => me.value.authenticated && !!me.value.user)
  const user = computed(() => me.value.user)
  const superAdmin = computed(() => me.value.superAdmin)
  const staffRoles = computed(() => me.value.staffRoles)
  const devAuthEnabled = computed(() => me.value.devAuthEnabled)
  const osuLoginConfigured = computed(() => me.value.osuLoginConfigured)

  const staffTournamentIds = computed(() => {
    const ids = new Set()
    for (const r of me.value.staffRoles) ids.add(r.tournamentId)
    return [...ids]
  })

  const hasAnyConsoleAccess = computed(() => me.value.superAdmin || me.value.staffRoles.length > 0)

  /**
   * Fetch /api/auth/me once. Never throws — failures degrade to anonymous.
   * @param {boolean} force bypass the cached result
   */
  async function ensureLoaded(force = false) {
    if (loaded.value && !force) return me.value
    if (inflight) return inflight
    inflight = (async () => {
      try {
        const raw = await authApi.me()
        me.value = normalizeMe(raw)
      } catch (error) {
        // 401 / network failures must never bubble up as unhandled rejections.
        const err = toApiError(error)
        me.value = anonymousMe(me.value)
        if (err.code !== 'ABORTED' && import.meta.env.DEV) {
          console.warn('[auth] /api/auth/me failed:', err.code, err.message)
        }
      } finally {
        loaded.value = true
        inflight = null
      }
      return me.value
    })()
    return inflight
  }

  /** Re-read session (after login / callback). Never throws. */
  async function refresh() {
    return ensureLoaded(true)
  }

  /** Dev-profile quick login. Throws ApiError so the caller can display it. */
  async function devLogin(osuUserId: ApiId, username?: string) {
    const res = await authApi.devLogin(Number(osuUserId), username)
    if (res && res.authenticated && res.user) {
      // Optimistically merge, then hydrate roles / flags from /api/auth/me.
      me.value = normalizeMe({ ...me.value, authenticated: true, user: res.user })
      await ensureLoaded(true)
    }
    return me.value
  }

  /** Logout — idempotent and never throws. */
  async function logout() {
    try {
      await authApi.logout()
    } catch (error) {
      // Still clear local state; the cookie may already be invalid.
      if (import.meta.env.DEV) console.warn('[auth] logout failed:', toApiError(error).code)
    }
    me.value = anonymousMe(me.value)
    loaded.value = true
    return true
  }

  function isSuperAdmin() {
    return me.value.superAdmin
  }

  /** True when the current user has any of the given staff roles for a tournament. */
  function hasRole(tournamentId: ApiId, role: StaffRole | StaffRole[]) {
    if (me.value.superAdmin) return true
    const id = Number(tournamentId)
    const roles = Array.isArray(role) ? role : [role]
    return me.value.staffRoles.some((r) => Number(r.tournamentId) === id && roles.includes(r.role))
  }

  function rolesFor(tournamentId: ApiId) {
    const id = Number(tournamentId)
    return me.value.staffRoles.filter((r) => Number(r.tournamentId) === id).map((r) => r.role)
  }

  /** Whether the user may open the staff console for a tournament. */
  function canAccessConsole(tournamentId: ApiId) {
    if (me.value.superAdmin) return true
    return rolesFor(tournamentId).length > 0
  }

  /** Whether the user has HOST or ADMIN rights (or super admin) on a tournament. */
  function canManage(tournamentId: ApiId) {
    return hasRole(tournamentId, ['HOST', 'ADMIN'])
  }

  return {
    me,
    loaded,
    isAuthenticated,
    user,
    superAdmin,
    staffRoles,
    devAuthEnabled,
    osuLoginConfigured,
    staffTournamentIds,
    hasAnyConsoleAccess,
    ensureLoaded,
    refresh,
    devLogin,
    logout,
    isSuperAdmin,
    hasRole,
    rolesFor,
    canAccessConsole,
    canManage,
  }
})
