import type { InjectionKey, Ref } from 'vue'
import type { TournamentDetail } from '@/api/types'
import type { ApiError } from '@/api/client'
import { inject, provide } from 'vue'

interface TournamentContext {
  detail: Ref<TournamentDetail | null>
  loading: Ref<boolean>
  error: Ref<ApiError | null>
  reload: () => Promise<unknown>
  canConsole: Ref<boolean>
  myRoles: Ref<string[]>
  myPermissions: Ref<string[]>
  isTeam: Ref<boolean>
  isPremade: Ref<boolean>
  isDraftFormat: Ref<boolean>
  isBattleRoyale: Ref<boolean>
  isIcpc: Ref<boolean>
  coachEnabled: Ref<boolean>
  hasGroups: Ref<boolean>
  hasSwiss: Ref<boolean>
}

const TOURNAMENT_CONTEXT: InjectionKey<TournamentContext> = Symbol('tm-tournament-context')

/**
 * TournamentLayoutView provides:
 *   { detail, loading, error, reload, canConsole, myRoles, myPermissions }
 */
export function provideTournamentContext(ctx: TournamentContext) {
  provide(TOURNAMENT_CONTEXT, ctx)
}

export function useTournamentContext() {
  return inject(TOURNAMENT_CONTEXT) ?? null
}
