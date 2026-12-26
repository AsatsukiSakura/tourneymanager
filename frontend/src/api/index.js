/**
 * Tourney Manager API helpers — one function per endpoint in docs/architecture/API_CONTRACT.md.
 * All functions throw ApiError on failure; callers must handle 401/403/404/409/502/503 gracefully.
 */
import { request } from './client'

const enc = (value) => encodeURIComponent(String(value))
const withSignal = (opts, signal) => (signal ? { ...opts, signal } : opts)

/* ------------------------------------------------------------------ auth */
export const auth = {
  me: (opts = {}) => request('/api/auth/me', opts),
  logout: () => request('/api/auth/logout', { method: 'POST' }),
  /** URL that 302s to osu! OAuth (or 503 OSU_API_NOT_CONFIGURED when not configured). */
  osuLoginUrl: () => '/api/auth/osu/login',
  devAccounts: (opts = {}) => request('/api/auth/dev/accounts', opts),
  devLogin: (osuUserId, username) =>
    request('/api/auth/dev/login', { method: 'POST', body: { osuUserId, username } }),
}

/* ----------------------------------------------------------- tournaments */
export const tournaments = {
  list: (params = {}, opts = {}) => request('/api/tournaments', withSignal({ query: params }, opts.signal)),
  get: (id, opts = {}) => request(`/api/tournaments/${enc(id)}`, opts),
  create: (body) => request('/api/tournaments', { method: 'POST', body }),
  update: (id, body) => request(`/api/tournaments/${enc(id)}`, { method: 'PUT', body }),
  transitionStatus: (id, status) =>
    request(`/api/tournaments/${enc(id)}/status`, { method: 'POST', body: { status } }),
  staff: (id, opts = {}) => request(`/api/tournaments/${enc(id)}/staff`, opts),
  addStaff: (id, body) => request(`/api/tournaments/${enc(id)}/staff`, { method: 'POST', body }),
  removeStaff: (id, staffRoleId) =>
    request(`/api/tournaments/${enc(id)}/staff/${enc(staffRoleId)}`, { method: 'DELETE' }),
}

/* --------------------------------------------------------- registrations */
export const registrations = {
  register: (tournamentId, body) =>
    request(`/api/tournaments/${enc(tournamentId)}/registrations`, { method: 'POST', body }),
  mine: (tournamentId, opts = {}) =>
    request(`/api/tournaments/${enc(tournamentId)}/registrations/me`, opts),
  withdrawMine: (tournamentId) =>
    request(`/api/tournaments/${enc(tournamentId)}/registrations/me/withdraw`, { method: 'POST' }),
  list: (tournamentId, params = {}, opts = {}) =>
    request(`/api/tournaments/${enc(tournamentId)}/registrations`, withSignal({ query: params }, opts.signal)),
  review: (tournamentId, registrationId, body) =>
    request(`/api/tournaments/${enc(tournamentId)}/registrations/${enc(registrationId)}/review`, {
      method: 'POST',
      body,
    }),
  roster: (tournamentId, opts = {}) => request(`/api/tournaments/${enc(tournamentId)}/roster`, opts),
}

/* ------------------------------------------------------------------- draft */
export const draft = {
  board: (tournamentId, opts = {}) => request(`/api/tournaments/${enc(tournamentId)}/draft`, opts),
  updateConfig: (tournamentId, body) =>
    request(`/api/tournaments/${enc(tournamentId)}/draft/config`, { method: 'PUT', body }),
  addCaptain: (tournamentId, body) =>
    request(`/api/tournaments/${enc(tournamentId)}/draft/captains`, { method: 'POST', body }),
  updateCaptain: (tournamentId, captainId, body) =>
    request(`/api/tournaments/${enc(tournamentId)}/draft/captains/${enc(captainId)}`, { method: 'PATCH', body }),
  removeCaptain: (tournamentId, captainId) =>
    request(`/api/tournaments/${enc(tournamentId)}/draft/captains/${enc(captainId)}`, { method: 'DELETE' }),
  reorder: (tournamentId, body) =>
    request(`/api/tournaments/${enc(tournamentId)}/draft/order`, { method: 'PUT', body }),
  start: (tournamentId) =>
    request(`/api/tournaments/${enc(tournamentId)}/draft/start`, { method: 'POST' }),
  pick: (tournamentId, registrationId) =>
    request(`/api/tournaments/${enc(tournamentId)}/draft/picks`, { method: 'POST', body: { registrationId } }),
  undo: (tournamentId) =>
    request(`/api/tournaments/${enc(tournamentId)}/draft/picks/undo`, { method: 'POST' }),
  complete: (tournamentId) =>
    request(`/api/tournaments/${enc(tournamentId)}/draft/complete`, { method: 'POST' }),
  reset: (tournamentId) =>
    request(`/api/tournaments/${enc(tournamentId)}/draft/reset`, { method: 'POST' }),
  finalize: (tournamentId) =>
    request(`/api/tournaments/${enc(tournamentId)}/draft/finalize`, { method: 'POST' }),
}

/* ----------------------------------------------------------------- teams */
export const teams = {
  list: (tournamentId, params = {}, opts = {}) =>
    request(`/api/tournaments/${enc(tournamentId)}/teams`, withSignal({ query: params }, opts.signal)),
  create: (tournamentId, body) =>
    request(`/api/tournaments/${enc(tournamentId)}/teams`, { method: 'POST', body }),
  mine: (tournamentId, opts = {}) =>
    request(`/api/tournaments/${enc(tournamentId)}/teams/mine`, opts),
  get: (teamId, opts = {}) => request(`/api/teams/${enc(teamId)}`, opts),
  update: (teamId, body) => request(`/api/teams/${enc(teamId)}`, { method: 'PATCH', body }),
  submit: (teamId) => request(`/api/teams/${enc(teamId)}/submit`, { method: 'POST' }),
  withdraw: (teamId) => request(`/api/teams/${enc(teamId)}/withdraw`, { method: 'POST' }),
  invite: (teamId, body) => request(`/api/teams/${enc(teamId)}/invite`, { method: 'POST', body }),
  acceptInvitation: (teamId, memberId) =>
    request(`/api/teams/${enc(teamId)}/invitations/${enc(memberId)}/accept`, { method: 'POST' }),
  declineInvitation: (teamId, memberId) =>
    request(`/api/teams/${enc(teamId)}/invitations/${enc(memberId)}/decline`, { method: 'POST' }),
  leave: (teamId) => request(`/api/teams/${enc(teamId)}/leave`, { method: 'POST' }),
  removeMember: (teamId, memberId) =>
    request(`/api/teams/${enc(teamId)}/members/${enc(memberId)}`, { method: 'DELETE' }),
  createJoinRequest: (teamId, body) =>
    request(`/api/teams/${enc(teamId)}/join-requests`, { method: 'POST', body }),
  listJoinRequests: (teamId, opts = {}) => request(`/api/teams/${enc(teamId)}/join-requests`, opts),
  cancelJoinRequest: (teamId, requestId) =>
    request(`/api/teams/${enc(teamId)}/join-requests/${enc(requestId)}/cancel`, { method: 'POST' }),
  reviewJoinRequest: (teamId, requestId, body) =>
    request(`/api/teams/${enc(teamId)}/join-requests/${enc(requestId)}/review`, { method: 'POST', body }),
  review: (teamId, body) => request(`/api/teams/${enc(teamId)}/review`, { method: 'POST', body }),
}

/* ------------------------------------------------------- stages & pools */
export const stages = {
  list: (tournamentId, opts = {}) => request(`/api/tournaments/${enc(tournamentId)}/stages`, opts),
  create: (tournamentId, body) =>
    request(`/api/tournaments/${enc(tournamentId)}/stages`, { method: 'POST', body }),
  update: (stageId, body) => request(`/api/stages/${enc(stageId)}`, { method: 'PATCH', body }),
  remove: (stageId) => request(`/api/stages/${enc(stageId)}`, { method: 'DELETE' }),
  mappool: (stageId, opts = {}) => request(`/api/stages/${enc(stageId)}/mappool`, opts),
}

export const mappools = {
  get: (mappoolId, opts = {}) => request(`/api/mappools/${enc(mappoolId)}`, opts),
  update: (mappoolId, body) => request(`/api/mappools/${enc(mappoolId)}`, { method: 'PATCH', body }),
  publish: (mappoolId) => request(`/api/mappools/${enc(mappoolId)}/publish`, { method: 'POST' }),
  unpublish: (mappoolId) => request(`/api/mappools/${enc(mappoolId)}/unpublish`, { method: 'POST' }),
  createSlot: (mappoolId, body) =>
    request(`/api/mappools/${enc(mappoolId)}/slots`, { method: 'POST', body }),
  updateSlot: (slotId, body) => request(`/api/mappool-slots/${enc(slotId)}`, { method: 'PUT', body }),
  deleteSlot: (slotId) => request(`/api/mappool-slots/${enc(slotId)}`, { method: 'DELETE' }),
}

export const osu = {
  beatmap: (beatmapId, opts = {}) => request(`/api/osu/beatmaps/${enc(beatmapId)}`, opts),
}

/* ------------------------------------------------------------- qualifiers */
export const qualifiers = {
  listSessions: (tournamentId, opts = {}) =>
    request(`/api/tournaments/${enc(tournamentId)}/qualifier-sessions`, opts),
  createSession: (tournamentId, body) =>
    request(`/api/tournaments/${enc(tournamentId)}/qualifier-sessions`, { method: 'POST', body }),
  updateSession: (sessionId, body) =>
    request(`/api/qualifier-sessions/${enc(sessionId)}`, { method: 'PATCH', body }),
  detail: (sessionId, opts = {}) => request(`/api/qualifier-sessions/${enc(sessionId)}/detail`, opts),
  upsertScore: (sessionId, entrantId, slotId, body) =>
    request(`/api/qualifier-sessions/${enc(sessionId)}/scores/${enc(entrantId)}/${enc(slotId)}`, {
      method: 'PUT',
      body,
    }),
  deleteScore: (sessionId, entrantId, slotId) =>
    request(`/api/qualifier-sessions/${enc(sessionId)}/scores/${enc(entrantId)}/${enc(slotId)}`, {
      method: 'DELETE',
    }),
  importSession: (sessionId, mpLink) =>
    request(`/api/qualifier-sessions/${enc(sessionId)}/import`, { method: 'POST', body: { mpLink } }),
}

/* ---------------------------------------------------------------- seeding */
export const seeding = {
  standings: (tournamentId, params = {}, opts = {}) =>
    request(`/api/tournaments/${enc(tournamentId)}/seeding`, withSignal({ query: params }, opts.signal)),
  generate: (tournamentId, body = {}) =>
    request(`/api/tournaments/${enc(tournamentId)}/seeding/generate`, { method: 'POST', body }),
}

/* ---------------------------------------------------------------- bracket */
export const bracket = {
  get: (tournamentId, opts = {}) => request(`/api/tournaments/${enc(tournamentId)}/bracket`, opts),
  generate: (tournamentId, body = {}) =>
    request(`/api/tournaments/${enc(tournamentId)}/bracket/generate`, { method: 'POST', body }),
  matches: (tournamentId, params = {}, opts = {}) =>
    request(`/api/tournaments/${enc(tournamentId)}/matches`, withSignal({ query: params }, opts.signal)),
}

/* ---------------------------------------------------------------- matches */
export const matches = {
  get: (matchId, opts = {}) => request(`/api/matches/${enc(matchId)}`, opts),
  update: (matchId, body) => request(`/api/matches/${enc(matchId)}`, { method: 'PATCH', body }),
  start: (matchId) => request(`/api/matches/${enc(matchId)}/start`, { method: 'POST' }),
  importMp: (matchId, mpLink) =>
    request(`/api/matches/${enc(matchId)}/import`, { method: 'POST', body: { mpLink } }),
  addGame: (matchId, body) => request(`/api/matches/${enc(matchId)}/games`, { method: 'POST', body }),
  reviewGame: (matchId, gameId, body) =>
    request(`/api/matches/${enc(matchId)}/games/${enc(gameId)}/review`, { method: 'PATCH', body }),
  finalize: (matchId) => request(`/api/matches/${enc(matchId)}/finalize`, { method: 'POST' }),
  forfeit: (matchId, body) => request(`/api/matches/${enc(matchId)}/forfeit`, { method: 'POST', body }),
  addBanPick: (matchId, body) => request(`/api/matches/${enc(matchId)}/banpicks`, { method: 'POST', body }),
  deleteBanPick: (matchId, banpickId) =>
    request(`/api/matches/${enc(matchId)}/banpicks/${enc(banpickId)}`, { method: 'DELETE' }),
}

/* -------------------------------------------------------------------- obs */
export const obs = {
  snapshot: (tournamentId, params = {}, opts = {}) =>
    request(`/api/obs/tournaments/${enc(tournamentId)}`, withSignal({ query: params }, opts.signal)),
}

/* ------------------------------------------------------------------- misc */
export const system = {
  health: (opts = {}) => request('/api/health', opts),
}

export { request, attempt, ApiError, isApiError, isAbortError, toApiError, errorMessage, apiErrorMessage } from './client'
