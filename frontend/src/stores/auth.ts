import type { ApiId } from '@/api'
import type { AuthMe, AuthUser, StaffRole } from '@/api/types'
import { bindSession } from '@/api/client'
import { computed, onScopeDispose, ref } from 'vue'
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
  // A failed lookup can finish the loading UI without caching an anonymous session.
  let retryNeeded = false
  let retryTimer: ReturnType<typeof setTimeout> | undefined
  let locallySignedOut = false

  let generation = 0
  const identityVersion = ref(0)
  const loggingOut = ref(false)
  onScopeDispose(() => {
    generation++
    clearTimeout(retryTimer)
  })

  function invalidate() {
    generation++
    inflight = null
    clearTimeout(retryTimer)
    retryNeeded = false
    locallySignedOut = false
    bindSession()
    return generation
  }

  function apply(next: AuthState) {
    if (me.value.user?.osuUserId !== next.user?.osuUserId || me.value.authenticated !== next.authenticated
        || me.value.superAdmin !== next.superAdmin || JSON.stringify(me.value.staffRoles) !== JSON.stringify(next.staffRoles)) {
      identityVersion.value++
    }
    me.value = next
    bindSession(next.authenticated ? () => { void ensureLoaded(true) } : undefined, locallySignedOut)
  }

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
    if (loggingOut.value || locallySignedOut || (loaded.value && !force && !retryNeeded)) return me.value
    if (inflight) return inflight
    const version = generation
    inflight = (async () => {
      try {
        const raw = await authApi.me()
        if (version === generation) {
          clearTimeout(retryTimer)
          retryNeeded = false
          apply(normalizeMe(raw))
        }
      } catch (error) {
        // 401 / network failures must never bubble up as unhandled rejections.
        const err = toApiError(error)
        if (version === generation) {
          const transient = err.isNetwork || err.isTimeout || err.status >= 500
          // One automatic retry per outage. Later navigations can retry without a polling loop.
          if (!transient) clearTimeout(retryTimer)
          else if (!retryNeeded) {
            retryTimer = setTimeout(() => { void ensureLoaded() }, 1500)
          }
          retryNeeded = transient
          apply(anonymousMe(me.value))
        }
        if (err.code !== 'ABORTED' && import.meta.env.DEV) {
          console.warn('[auth] /api/auth/me failed:', err.code, err.message)
        }
      } finally {
        if (version === generation) {
          loaded.value = true
          inflight = null
        }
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
    if (loggingOut.value) return me.value
    const version = invalidate()
    try {
      await authApi.devLogin(Number(osuUserId), username)
    } finally {
      if (version === generation) await ensureLoaded(true)
    }
    return me.value
  }

  async function logout() {
    if (loggingOut.value) return false
    loggingOut.value = true
    invalidate()
    let confirmed = false
    try {
      await authApi.logout()
      confirmed = true
    } catch (error) {
      confirmed = toApiError(error).status === 401
    } finally {
      // A failed logout may leave a valid HttpOnly cookie. Do not use it for public reads.
      locallySignedOut = !confirmed
      apply(anonymousMe(me.value))
      loaded.value = true
      loggingOut.value = false
    }
    return confirmed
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
    identityVersion,
    loggingOut,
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
