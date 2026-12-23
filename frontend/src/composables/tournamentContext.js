import { inject, provide } from 'vue'

export const TOURNAMENT_CONTEXT = Symbol('tm-tournament-context')

/**
 * TournamentLayoutView provides:
 *   { detail, loading, error, reload, canConsole, myRoles, myPermissions }
 */
export function provideTournamentContext(ctx) {
  provide(TOURNAMENT_CONTEXT, ctx)
}

export function useTournamentContext() {
  return inject(TOURNAMENT_CONTEXT, null)
}
