/**
 * Tourney Manager API helpers — one function per endpoint in docs/architecture/API_CONTRACT.md.
 * All functions throw ApiError on failure; callers must handle 401/403/404/409/502/503 gracefully.
 */
import { request } from './client'
import type { Query, RequestOptions } from './client'
import type {
  AuthMe,
  BanPick,
  BeatmapInfo,
  BracketResponse,
  CoachInfo,
  CoachProposalView,
  CoachRegistrationView,
  DevAccountView,
  DevLoginResponse,
  DraftBoard,
  JoinRequestView,
  MappoolView,
  MatchDetail,
  MatchImportSummary,
  MatchSummary,
  MyCoachView,
  MyRegistration,
  MyTeams,
  ObsSnapshot,
  Page,
  QualifierDetail,
  QualifierImportSummary,
  QualifierScore,
  QualifierSession,
  RandomAssignResult,
  RegistrationView,
  RosterResponse,
  SeedingResponse,
  SlotView,
  StaffView,
  StageView,
  TeamMember,
  TeamSummary,
  TeamView,
  TournamentDetail,
  TournamentStatus,
  TournamentSummary,
} from './types'
import type {
  ApplyCoachInput,
  AssignCoachInput,
  BanPickInput,
  BracketInput,
  CoachRegisterInput,
  CoachReviewInput,
  DraftCaptainInput,
  DraftReorderInput,
  DraftTeamInput,
  ForfeitInput,
  GameInput,
  GameReviewInput,
  InviteCoachInput,
  JoinDecision,
  MappoolInput,
  MatchInput,
  RandomAssignInput,
  RegistrationInput,
  RegistrationReviewInput,
  ScoreInput,
  SeedingInput,
  SessionInput,
  SessionUpdateInput,
  SlotInput,
  StaffInput,
  StageInput,
  StageUpdateInput,
  TeamInput,
  TeamReviewInput,
  TeamUpdateInput,
  TournamentInput,
  UserInput,
} from './inputs'

export type ApiId = string | number
type EndpointOptions = Omit<RequestOptions, 'raw'>
type Message = { message: string }
type Health = { status: string }

const enc = (value: ApiId) => encodeURIComponent(String(value))
const withSignal = (opts: EndpointOptions, signal?: AbortSignal) => (signal ? { ...opts, signal } : opts)

/* ------------------------------------------------------------------ auth */
export const auth = {
  me: (opts: EndpointOptions = {}) => request<AuthMe>('/api/auth/me', opts),
  logout: () => request<Message>('/api/auth/logout', { method: 'POST' }),
  /** URL that 302s to osu! OAuth (or 503 OSU_API_NOT_CONFIGURED when not configured). */
  osuLoginUrl: () => '/api/auth/osu/login',
  devAccounts: (opts: EndpointOptions = {}) => request<DevAccountView[]>('/api/auth/dev/accounts', opts),
  devLogin: (osuUserId: number, username?: string) =>
    request<DevLoginResponse>('/api/auth/dev/login', { method: 'POST', body: { osuUserId, username } }),
}

/* ----------------------------------------------------------- tournaments */
export const tournaments = {
  list: (params: Query = {}, opts: EndpointOptions = {}) => request<Page<TournamentSummary>>('/api/tournaments', withSignal({ query: params }, opts.signal)),
  get: (id: ApiId, opts: EndpointOptions = {}) => request<TournamentDetail>(`/api/tournaments/${enc(id)}`, opts),
  create: (body: TournamentInput) => request<TournamentDetail>('/api/tournaments', { method: 'POST', body }),
  update: (id: ApiId, body: TournamentInput) => request<TournamentDetail>(`/api/tournaments/${enc(id)}`, { method: 'PUT', body }),
  transitionStatus: (id: ApiId, status: TournamentStatus) =>
    request<TournamentDetail>(`/api/tournaments/${enc(id)}/status`, { method: 'POST', body: { status } }),
  staff: (id: ApiId, opts: EndpointOptions = {}) => request<StaffView[]>(`/api/tournaments/${enc(id)}/staff`, opts),
  addStaff: (id: ApiId, body: StaffInput) => request<StaffView>(`/api/tournaments/${enc(id)}/staff`, { method: 'POST', body }),
  removeStaff: (id: ApiId, staffRoleId: ApiId) =>
    request<null>(`/api/tournaments/${enc(id)}/staff/${enc(staffRoleId)}`, { method: 'DELETE' }),
}

/* --------------------------------------------------------- registrations */
export const registrations = {
  register: (tournamentId: ApiId, body: RegistrationInput) =>
    request<RegistrationView>(`/api/tournaments/${enc(tournamentId)}/registrations`, { method: 'POST', body }),
  mine: (tournamentId: ApiId, opts: EndpointOptions = {}) =>
    request<MyRegistration>(`/api/tournaments/${enc(tournamentId)}/registrations/me`, opts),
  withdrawMine: (tournamentId: ApiId) =>
    request<RegistrationView>(`/api/tournaments/${enc(tournamentId)}/registrations/me/withdraw`, { method: 'POST' }),
  list: (tournamentId: ApiId, params: Query = {}, opts: EndpointOptions = {}) =>
    request<Page<RegistrationView>>(`/api/tournaments/${enc(tournamentId)}/registrations`, withSignal({ query: params }, opts.signal)),
  review: (tournamentId: ApiId, registrationId: ApiId, body: RegistrationReviewInput) =>
    request<RegistrationView>(`/api/tournaments/${enc(tournamentId)}/registrations/${enc(registrationId)}/review`, {
      method: 'POST',
      body,
    }),
  roster: (tournamentId: ApiId, opts: EndpointOptions = {}) => request<RosterResponse>(`/api/tournaments/${enc(tournamentId)}/roster`, opts),
}

/* ------------------------------------------------------------------- draft */
export const draft = {
  board: (tournamentId: ApiId, opts: EndpointOptions = {}) => request<DraftBoard>(`/api/tournaments/${enc(tournamentId)}/draft`, opts),
  updateConfig: (tournamentId: ApiId, body: { rosterSize: number }) =>
    request<DraftBoard>(`/api/tournaments/${enc(tournamentId)}/draft/config`, { method: 'PUT', body }),
  addCaptain: (tournamentId: ApiId, body: DraftCaptainInput) =>
    request<DraftBoard>(`/api/tournaments/${enc(tournamentId)}/draft/captains`, { method: 'POST', body }),
  updateCaptain: (tournamentId: ApiId, captainId: ApiId, body: DraftTeamInput) =>
    request<DraftBoard>(`/api/tournaments/${enc(tournamentId)}/draft/captains/${enc(captainId)}`, { method: 'PATCH', body }),
  removeCaptain: (tournamentId: ApiId, captainId: ApiId) =>
    request<DraftBoard>(`/api/tournaments/${enc(tournamentId)}/draft/captains/${enc(captainId)}`, { method: 'DELETE' }),
  reorder: (tournamentId: ApiId, body: DraftReorderInput) =>
    request<DraftBoard>(`/api/tournaments/${enc(tournamentId)}/draft/order`, { method: 'PUT', body }),
  start: (tournamentId: ApiId) =>
    request<DraftBoard>(`/api/tournaments/${enc(tournamentId)}/draft/start`, { method: 'POST' }),
  pick: (tournamentId: ApiId, registrationId: ApiId) =>
    request<DraftBoard>(`/api/tournaments/${enc(tournamentId)}/draft/picks`, { method: 'POST', body: { registrationId } }),
  undo: (tournamentId: ApiId) =>
    request<DraftBoard>(`/api/tournaments/${enc(tournamentId)}/draft/picks/undo`, { method: 'POST' }),
  complete: (tournamentId: ApiId) =>
    request<DraftBoard>(`/api/tournaments/${enc(tournamentId)}/draft/complete`, { method: 'POST' }),
  reset: (tournamentId: ApiId) =>
    request<DraftBoard>(`/api/tournaments/${enc(tournamentId)}/draft/reset`, { method: 'POST' }),
  finalize: (tournamentId: ApiId) =>
    request<DraftBoard>(`/api/tournaments/${enc(tournamentId)}/draft/finalize`, { method: 'POST' }),
  setPlayingCaptain: (tournamentId: ApiId, captainId: ApiId, osuUserId: number) =>
    request<DraftBoard>(`/api/tournaments/${enc(tournamentId)}/draft/captains/${enc(captainId)}/playing-captain`, {
      method: 'PUT',
      body: { osuUserId },
    }),
}

/* --------------------------------------------------------------- coaches */
export const coaches = {
  register: (tournamentId: ApiId, body: CoachRegisterInput) =>
    request<CoachRegistrationView>(`/api/tournaments/${enc(tournamentId)}/coaches/registrations`, { method: 'POST', body }),
  mine: (tournamentId: ApiId, opts: EndpointOptions = {}) =>
    request<MyCoachView>(`/api/tournaments/${enc(tournamentId)}/coaches/me`, opts),
  withdrawMine: (tournamentId: ApiId) =>
    request<CoachRegistrationView>(`/api/tournaments/${enc(tournamentId)}/coaches/me/withdraw`, { method: 'POST' }),
  list: (tournamentId: ApiId, params: Query = {}, opts: EndpointOptions = {}) =>
    request<Page<CoachRegistrationView>>(`/api/tournaments/${enc(tournamentId)}/coaches`, withSignal({ query: params }, opts.signal)),
  review: (tournamentId: ApiId, coachRegId: ApiId, body: CoachReviewInput) =>
    request<CoachRegistrationView>(`/api/tournaments/${enc(tournamentId)}/coaches/${enc(coachRegId)}/review`, { method: 'POST', body }),
  randomAssign: (tournamentId: ApiId, body: RandomAssignInput = {}) =>
    request<RandomAssignResult>(`/api/tournaments/${enc(tournamentId)}/coaches/random-assign`, { method: 'POST', body }),
  inviteToTeam: (teamId: ApiId, body: InviteCoachInput) =>
    request<CoachProposalView>(`/api/teams/${enc(teamId)}/coach/invite`, { method: 'POST', body }),
  applyToTeam: (teamId: ApiId, body: ApplyCoachInput) =>
    request<CoachProposalView>(`/api/teams/${enc(teamId)}/coach/apply`, { method: 'POST', body }),
  listProposals: (teamId: ApiId, opts: EndpointOptions = {}) =>
    request<CoachProposalView[]>(`/api/teams/${enc(teamId)}/coach/proposals`, opts),
  decideProposal: (teamId: ApiId, proposalId: ApiId, body: { decision: JoinDecision }) =>
    request<CoachProposalView>(`/api/teams/${enc(teamId)}/coach/proposals/${enc(proposalId)}/review`, { method: 'POST', body }),
  cancelProposal: (teamId: ApiId, proposalId: ApiId) =>
    request<CoachProposalView>(`/api/teams/${enc(teamId)}/coach/proposals/${enc(proposalId)}/cancel`, { method: 'POST' }),
  assignToTeam: (teamId: ApiId, body: AssignCoachInput) =>
    request<CoachInfo>(`/api/teams/${enc(teamId)}/coach`, { method: 'PUT', body }),
  unbindFromTeam: (teamId: ApiId) =>
    request<null>(`/api/teams/${enc(teamId)}/coach`, { method: 'DELETE' }),
}

/* ----------------------------------------------------------------- teams */
export const teams = {
  list: (tournamentId: ApiId, params: Query = {}, opts: EndpointOptions = {}) =>
    request<Page<TeamSummary>>(`/api/tournaments/${enc(tournamentId)}/teams`, withSignal({ query: params }, opts.signal)),
  create: (tournamentId: ApiId, body: TeamInput) =>
    request<TeamView>(`/api/tournaments/${enc(tournamentId)}/teams`, { method: 'POST', body }),
  mine: (tournamentId: ApiId, opts: EndpointOptions = {}) =>
    request<MyTeams>(`/api/tournaments/${enc(tournamentId)}/teams/mine`, opts),
  get: (teamId: ApiId, opts: EndpointOptions = {}) => request<TeamView>(`/api/teams/${enc(teamId)}`, opts),
  update: (teamId: ApiId, body: TeamUpdateInput) => request<TeamView>(`/api/teams/${enc(teamId)}`, { method: 'PATCH', body }),
  submit: (teamId: ApiId) => request<TeamView>(`/api/teams/${enc(teamId)}/submit`, { method: 'POST' }),
  withdraw: (teamId: ApiId) => request<TeamView>(`/api/teams/${enc(teamId)}/withdraw`, { method: 'POST' }),
  invite: (teamId: ApiId, body: UserInput) => request<TeamMember>(`/api/teams/${enc(teamId)}/invite`, { method: 'POST', body }),
  acceptInvitation: (teamId: ApiId, memberId: ApiId) =>
    request<TeamView>(`/api/teams/${enc(teamId)}/invitations/${enc(memberId)}/accept`, { method: 'POST' }),
  declineInvitation: (teamId: ApiId, memberId: ApiId) =>
    request<null>(`/api/teams/${enc(teamId)}/invitations/${enc(memberId)}/decline`, { method: 'POST' }),
  leave: (teamId: ApiId) => request<null>(`/api/teams/${enc(teamId)}/leave`, { method: 'POST' }),
  removeMember: (teamId: ApiId, memberId: ApiId) =>
    request<null>(`/api/teams/${enc(teamId)}/members/${enc(memberId)}`, { method: 'DELETE' }),
  createJoinRequest: (teamId: ApiId, body: { message?: string | null }) =>
    request<JoinRequestView>(`/api/teams/${enc(teamId)}/join-requests`, { method: 'POST', body }),
  listJoinRequests: (teamId: ApiId, opts: EndpointOptions = {}) => request<JoinRequestView[]>(`/api/teams/${enc(teamId)}/join-requests`, opts),
  cancelJoinRequest: (teamId: ApiId, requestId: ApiId) =>
    request<JoinRequestView>(`/api/teams/${enc(teamId)}/join-requests/${enc(requestId)}/cancel`, { method: 'POST' }),
  reviewJoinRequest: (teamId: ApiId, requestId: ApiId, body: { decision: JoinDecision }) =>
    request<TeamView>(`/api/teams/${enc(teamId)}/join-requests/${enc(requestId)}/review`, { method: 'POST', body }),
  review: (teamId: ApiId, body: TeamReviewInput) => request<TeamView>(`/api/teams/${enc(teamId)}/review`, { method: 'POST', body }),
}

/* ------------------------------------------------------- stages & pools */
export const stages = {
  list: (tournamentId: ApiId, opts: EndpointOptions = {}) => request<StageView[]>(`/api/tournaments/${enc(tournamentId)}/stages`, opts),
  create: (tournamentId: ApiId, body: StageInput) =>
    request<StageView>(`/api/tournaments/${enc(tournamentId)}/stages`, { method: 'POST', body }),
  update: (stageId: ApiId, body: StageUpdateInput) => request<StageView>(`/api/stages/${enc(stageId)}`, { method: 'PATCH', body }),
  remove: (stageId: ApiId) => request<null>(`/api/stages/${enc(stageId)}`, { method: 'DELETE' }),
  mappool: (stageId: ApiId, opts: EndpointOptions = {}) => request<MappoolView>(`/api/stages/${enc(stageId)}/mappool`, opts),
}

export const mappools = {
  get: (mappoolId: ApiId, opts: EndpointOptions = {}) => request<MappoolView>(`/api/mappools/${enc(mappoolId)}`, opts),
  update: (mappoolId: ApiId, body: MappoolInput) => request<MappoolView>(`/api/mappools/${enc(mappoolId)}`, { method: 'PATCH', body }),
  publish: (mappoolId: ApiId) => request<MappoolView>(`/api/mappools/${enc(mappoolId)}/publish`, { method: 'POST' }),
  unpublish: (mappoolId: ApiId) => request<MappoolView>(`/api/mappools/${enc(mappoolId)}/unpublish`, { method: 'POST' }),
  createSlot: (mappoolId: ApiId, body: SlotInput) =>
    request<SlotView>(`/api/mappools/${enc(mappoolId)}/slots`, { method: 'POST', body }),
  updateSlot: (slotId: ApiId, body: SlotInput) => request<SlotView>(`/api/mappool-slots/${enc(slotId)}`, { method: 'PUT', body }),
  deleteSlot: (slotId: ApiId) => request<null>(`/api/mappool-slots/${enc(slotId)}`, { method: 'DELETE' }),
}

export const osu = {
  beatmap: (beatmapId: ApiId, opts: EndpointOptions = {}) => request<BeatmapInfo>(`/api/osu/beatmaps/${enc(beatmapId)}`, opts),
}

/* ------------------------------------------------------------- qualifiers */
export const qualifiers = {
  listSessions: (tournamentId: ApiId, opts: EndpointOptions = {}) =>
    request<QualifierSession[]>(`/api/tournaments/${enc(tournamentId)}/qualifier-sessions`, opts),
  createSession: (tournamentId: ApiId, body: SessionInput) =>
    request<QualifierSession>(`/api/tournaments/${enc(tournamentId)}/qualifier-sessions`, { method: 'POST', body }),
  updateSession: (sessionId: ApiId, body: SessionUpdateInput) =>
    request<QualifierSession>(`/api/qualifier-sessions/${enc(sessionId)}`, { method: 'PATCH', body }),
  detail: (sessionId: ApiId, opts: EndpointOptions = {}) => request<QualifierDetail>(`/api/qualifier-sessions/${enc(sessionId)}/detail`, opts),
  upsertScore: (sessionId: ApiId, entrantId: ApiId, slotId: ApiId, body: ScoreInput) =>
    request<QualifierScore>(`/api/qualifier-sessions/${enc(sessionId)}/scores/${enc(entrantId)}/${enc(slotId)}`, {
      method: 'PUT',
      body,
    }),
  deleteScore: (sessionId: ApiId, entrantId: ApiId, slotId: ApiId) =>
    request<null>(`/api/qualifier-sessions/${enc(sessionId)}/scores/${enc(entrantId)}/${enc(slotId)}`, {
      method: 'DELETE',
    }),
  importSession: (sessionId: ApiId, mpLink: string) =>
    request<QualifierImportSummary>(`/api/qualifier-sessions/${enc(sessionId)}/import`, { method: 'POST', body: { mpLink } }),
}

/* ---------------------------------------------------------------- seeding */
export const seeding = {
  standings: (tournamentId: ApiId, params: Query = {}, opts: EndpointOptions = {}) =>
    request<SeedingResponse>(`/api/tournaments/${enc(tournamentId)}/seeding`, withSignal({ query: params }, opts.signal)),
  generate: (tournamentId: ApiId, body: SeedingInput = {}) =>
    request<SeedingResponse>(`/api/tournaments/${enc(tournamentId)}/seeding/generate`, { method: 'POST', body }),
}

/* ---------------------------------------------------------------- bracket */
export const bracket = {
  get: (tournamentId: ApiId, opts: EndpointOptions = {}) => request<BracketResponse>(`/api/tournaments/${enc(tournamentId)}/bracket`, opts),
  generate: (tournamentId: ApiId, body: BracketInput = {}) =>
    request<BracketResponse>(`/api/tournaments/${enc(tournamentId)}/bracket/generate`, { method: 'POST', body }),
  matches: (tournamentId: ApiId, params: Query = {}, opts: EndpointOptions = {}) =>
    request<MatchSummary[]>(`/api/tournaments/${enc(tournamentId)}/matches`, withSignal({ query: params }, opts.signal)),
}

/* ---------------------------------------------------------------- matches */
export const matches = {
  get: (matchId: ApiId, opts: EndpointOptions = {}) => request<MatchDetail>(`/api/matches/${enc(matchId)}`, opts),
  update: (matchId: ApiId, body: MatchInput) => request<MatchDetail>(`/api/matches/${enc(matchId)}`, { method: 'PATCH', body }),
  start: (matchId: ApiId) => request<MatchDetail>(`/api/matches/${enc(matchId)}/start`, { method: 'POST' }),
  importMp: (matchId: ApiId, mpLink: string) =>
    request<MatchImportSummary>(`/api/matches/${enc(matchId)}/import`, { method: 'POST', body: { mpLink } }),
  addGame: (matchId: ApiId, body: GameInput) => request<MatchDetail>(`/api/matches/${enc(matchId)}/games`, { method: 'POST', body }),
  reviewGame: (matchId: ApiId, gameId: ApiId, body: GameReviewInput) =>
    request<MatchDetail>(`/api/matches/${enc(matchId)}/games/${enc(gameId)}/review`, { method: 'PATCH', body }),
  finalize: (matchId: ApiId) => request<MatchDetail>(`/api/matches/${enc(matchId)}/finalize`, { method: 'POST' }),
  forfeit: (matchId: ApiId, body: ForfeitInput) => request<MatchDetail>(`/api/matches/${enc(matchId)}/forfeit`, { method: 'POST', body }),
  addBanPick: (matchId: ApiId, body: BanPickInput) => request<BanPick>(`/api/matches/${enc(matchId)}/banpicks`, { method: 'POST', body }),
  deleteBanPick: (matchId: ApiId, banpickId: ApiId) =>
    request<null>(`/api/matches/${enc(matchId)}/banpicks/${enc(banpickId)}`, { method: 'DELETE' }),
}

/* -------------------------------------------------------------------- obs */
export const obs = {
  snapshot: (tournamentId: ApiId, params: Query = {}, opts: EndpointOptions = {}) =>
    request<ObsSnapshot>(`/api/obs/tournaments/${enc(tournamentId)}`, withSignal({ query: params }, opts.signal)),
}

/* ------------------------------------------------------------------- misc */
export const system = {
  health: (opts: EndpointOptions = {}) => request<Health>('/api/health', opts),
}

export { request, attempt, ApiError, isApiError, isAbortError, toApiError, errorMessage, apiErrorMessage } from './client'
