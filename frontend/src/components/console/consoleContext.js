import { computed, inject, provide } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { errorMessage, toApiError } from '@/api/client'
import { t } from '@/i18n'

/**
 * Staff console context shared by StaffConsoleLayout and its child views.
 *
 *   { id, tournament, loading, error, reload, permissions, roles, can(perm), isHost, isTeam }
 */
export const CONSOLE_CONTEXT = Symbol('tm-console-context')

export function provideConsoleContext(ctx) {
  provide(CONSOLE_CONTEXT, ctx)
}

export function useConsole() {
  const ctx = inject(CONSOLE_CONTEXT, null)
  if (ctx) return ctx
  // Defensive fallback so a child rendered outside the shell never crashes.
  const empty = computed(() => null)
  const none = computed(() => [])
  return {
    id: computed(() => ''),
    tournament: empty,
    loading: computed(() => false),
    error: empty,
    reload: async () => {},
    permissions: none,
    roles: none,
    can: () => false,
    canGrantHost: computed(() => false),
    isTeam: computed(() => false),
    isPremade: computed(() => false),
    isDraftFormat: computed(() => false),
    isArchived: computed(() => false),
  }
}

/* ------------------------------------------------------------ state machines */

export const TOURNAMENT_EDGES = {
  DRAFT: ['REGISTRATION', 'ARCHIVED'],
  REGISTRATION: ['QUALIFIERS', 'ARCHIVED'],
  QUALIFIERS: ['BRACKET', 'ARCHIVED'],
  BRACKET: ['COMPLETED', 'ARCHIVED'],
  COMPLETED: ['ARCHIVED'],
  ARCHIVED: [],
}

/** Registration & team review edges (identical per API contract). */
export const REVIEW_EDGES = {
  PENDING: ['APPROVED', 'WAITLISTED', 'REJECTED', 'WITHDRAWN'],
  WAITLISTED: ['APPROVED', 'REJECTED', 'WITHDRAWN'],
  APPROVED: ['WITHDRAWN'],
  REJECTED: [],
  WITHDRAWN: [],
  DRAFT: [],
}

export const REVIEW_ACTIONS = [
  { status: 'APPROVED', labelKey: 'labels.reviewAction.APPROVED', variant: 'primary', icon: 'check' },
  { status: 'WAITLISTED', labelKey: 'labels.reviewAction.WAITLISTED', variant: 'secondary', icon: 'clock' },
  { status: 'REJECTED', labelKey: 'labels.reviewAction.REJECTED', variant: 'danger', icon: 'ban' },
  { status: 'WITHDRAWN', labelKey: 'labels.reviewAction.WITHDRAWN', variant: 'ghost', icon: 'logout' },
]

export const SESSION_EDGES = {
  SCHEDULED: ['LIVE', 'VOID'],
  LIVE: ['COMPLETED', 'VOID'],
  COMPLETED: ['VOID'],
  VOID: [],
}

/** Review is only allowed while the tournament is in REGISTRATION or QUALIFIERS. */
export function reviewWindowOpen(tournament) {
  return !!tournament && ['REGISTRATION', 'QUALIFIERS'].includes(tournament.status)
}

/* ------------------------------------------------------------------ helpers */

/** ElMessageBox.confirm that resolves to true/false instead of rejecting. */
export async function confirmAction(message, title = t('common.confirmTitle'), options = {}) {
  try {
    await ElMessageBox.confirm(message, title, {
      confirmButtonText: options.confirmText || t('common.confirm'),
      cancelButtonText: options.cancelText || t('common.cancel'),
      type: options.type || 'warning',
      autofocus: false,
      ...options.extra,
    })
    return true
  } catch {
    return false
  }
}

/** Typed confirmation (destructive). Resolves true when the user typed `expected`. */
export async function confirmTyped(message, expected, title = t('common.dangerTitle')) {
  try {
    await ElMessageBox.prompt(message, title, {
      confirmButtonText: t('common.confirm'),
      cancelButtonText: t('common.cancel'),
      type: 'warning',
      inputPlaceholder: expected,
      inputValidator: (v) => (String(v || '').trim() === String(expected).trim() ? true : t('common.inputMismatch')),
    })
    return true
  } catch {
    return false
  }
}

/** Show an API error as a toast. Returns the normalized ApiError. */
export function toastError(error, fallback = t('common.operationFailed')) {
  const err = toApiError(error)
  const msg = errorMessage(err, fallback)
  if (msg) ElMessage.error({ message: msg, grouping: true })
  return err
}

/** Copy text to the clipboard with a textarea fallback. Never throws. */
export async function copyText(text) {
  try {
    if (navigator.clipboard && window.isSecureContext) {
      await navigator.clipboard.writeText(text)
      return true
    }
  } catch {
    /* fall through */
  }
  try {
    const el = document.createElement('textarea')
    el.value = text
    el.setAttribute('readonly', '')
    el.style.position = 'fixed'
    el.style.opacity = '0'
    document.body.appendChild(el)
    el.select()
    const ok = document.execCommand('copy')
    document.body.removeChild(el)
    return ok
  } catch {
    return false
  }
}
