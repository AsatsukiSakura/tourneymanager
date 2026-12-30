import type { InjectionKey, Ref } from 'vue'
import type { ElMessageBoxOptions } from 'element-plus'
import type { QualifierSessionStatus, TeamStatus, TournamentDetail, TournamentStatus } from '@/api/types'
import type { ApiError } from '@/api/client'
import { computed, inject, provide } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { errorMessage, toApiError } from '@/api/client'
import { t } from '@/i18n'

/**
 * Staff console context shared by StaffConsoleLayout and its child views.
 *
 *   { id, tournament, loading, error, reload, permissions, roles, can(perm), isHost, isTeam }
 */
interface ConsoleContext {
  id: Ref<string>
  tournament: Ref<TournamentDetail | null>
  loading: Ref<boolean>
  error: Ref<ApiError | null>
  reload: () => Promise<unknown>
  permissions: Ref<string[]>
  roles: Ref<string[]>
  can: (permission: string) => boolean
  canGrantHost: Ref<boolean>
  isTeam: Ref<boolean>
  isPremade: Ref<boolean>
  isDraftFormat: Ref<boolean>
  isBattleRoyale: Ref<boolean>
  isIcpc: Ref<boolean>
  coachEnabled: Ref<boolean>
  hasGroups: Ref<boolean>
  hasSwiss: Ref<boolean>
  isArchived: Ref<boolean>
  sectionIndex: (routeName: string, fallback?: string) => string
}

export type ReviewTarget = 'APPROVED' | 'WAITLISTED' | 'REJECTED' | 'WITHDRAWN'

export interface ReviewDecision {
  status: ReviewTarget
  note: string | null
}

const CONSOLE_CONTEXT: InjectionKey<ConsoleContext> = Symbol('tm-console-context')

export function provideConsoleContext(ctx: ConsoleContext) {
  provide(CONSOLE_CONTEXT, ctx)
}

export function useConsole(): ConsoleContext {
  const ctx = inject(CONSOLE_CONTEXT)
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
    isBattleRoyale: computed(() => false),
    isIcpc: computed(() => false),
    coachEnabled: computed(() => false),
    hasGroups: computed(() => false),
    hasSwiss: computed(() => false),
    isArchived: computed(() => false),
    sectionIndex: (_routeName: string, fallback = '01') => fallback,
  }
}

/* ------------------------------------------------------------ state machines */

export const TOURNAMENT_EDGES: Record<TournamentStatus, TournamentStatus[]> = {
  DRAFT: ['REGISTRATION', 'ARCHIVED'],
  REGISTRATION: ['QUALIFIERS', 'ARCHIVED'],
  QUALIFIERS: ['BRACKET', 'ARCHIVED'],
  BRACKET: ['COMPLETED', 'ARCHIVED'],
  COMPLETED: ['ARCHIVED'],
  ARCHIVED: [],
}

/** Registration & team review edges (identical per API contract). */
export const REVIEW_EDGES: Record<TeamStatus, ReviewTarget[]> = {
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
] as const

export const SESSION_EDGES: Record<QualifierSessionStatus, Exclude<QualifierSessionStatus, 'SCHEDULED'>[]> = {
  SCHEDULED: ['LIVE', 'VOID'],
  LIVE: ['COMPLETED', 'VOID'],
  COMPLETED: ['VOID'],
  VOID: [],
}

/** Review is only allowed while the tournament is in REGISTRATION or QUALIFIERS. */
export function reviewWindowOpen(tournament: Pick<TournamentDetail, 'status'> | null | undefined) {
  return !!tournament && ['REGISTRATION', 'QUALIFIERS'].includes(tournament.status)
}

/* ------------------------------------------------------------------ helpers */

/** ElMessageBox.confirm that resolves to true/false instead of rejecting. */
export async function confirmAction(message: string, title = t('common.confirmTitle'), options: {
  confirmText?: string
  cancelText?: string
  type?: ElMessageBoxOptions['type']
  extra?: ElMessageBoxOptions
} = {}) {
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
export async function confirmTyped(message: string, expected: string, title = t('common.dangerTitle')) {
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
export function toastError(error: unknown, fallback = t('common.operationFailed')) {
  const err = toApiError(error)
  const msg = errorMessage(err, fallback)
  if (msg) ElMessage.error({ message: msg, grouping: true })
  return err
}

/** Copy text to the clipboard with a textarea fallback. Never throws. */
export async function copyText(text: string) {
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
