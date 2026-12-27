// JSON response types mirror the Spring controllers and service records.

export type Ruleset = 'OSU' | 'TAIKO' | 'CATCH' | 'MANIA'
export type TournamentFormat = 'SOLO_1V1' | 'TEAM_PREMADE' | 'TEAM_DRAFT'
export type DraftTiming = 'BEFORE_QUALIFIERS' | 'AFTER_QUALIFIERS'
export type DraftMode = 'CAPTAIN' | 'COACH'
export type CoachProposalDirection = 'TEAM_INVITE' | 'COACH_APPLY'
export type TournamentStatus = 'DRAFT' | 'REGISTRATION' | 'QUALIFIERS' | 'BRACKET' | 'COMPLETED' | 'ARCHIVED'
export type SeedingMethod = 'Z_SCORE' | 'AVG_RANK' | 'TOTAL_SCORE'
export type BracketType = 'SINGLE_ELIMINATION' | 'DOUBLE_ELIMINATION'
export type StaffRole = 'HOST' | 'ADMIN' | 'MAPPOOLER' | 'REFEREE' | 'STREAMER' | 'COMMENTATOR'
export type RegistrationStatus = 'PENDING' | 'APPROVED' | 'WAITLISTED' | 'REJECTED' | 'WITHDRAWN'
export type TeamStatus = 'DRAFT' | 'PENDING' | 'APPROVED' | 'WAITLISTED' | 'REJECTED' | 'WITHDRAWN'
export type JoinRequestStatus = 'PENDING' | 'APPROVED' | 'REJECTED' | 'CANCELLED'
export type DraftStatus = 'SETUP' | 'LIVE' | 'COMPLETED' | 'FINALIZED'
export type DraftOrderSort = 'RANK_ASC' | 'RANK_DESC' | 'BWS_ASC' | 'BWS_DESC' | 'QUALIFIER_SEED_ASC' | 'QUALIFIER_SEED_DESC' | 'REGISTERED_ASC' | 'RANDOM'
export type StageType = 'QUALIFIERS' | 'RO256' | 'RO128' | 'RO64' | 'RO32' | 'RO16' | 'QF' | 'SF' | 'FINALS' | 'GF'
export type SlotCategory = 'NM' | 'HD' | 'HR' | 'DT' | 'FM' | 'TB'
export type QualifierSessionStatus = 'SCHEDULED' | 'LIVE' | 'COMPLETED' | 'VOID'
export type BracketSection = 'WINNERS' | 'LOSERS' | 'GRAND_FINAL' | 'GRAND_FINAL_RESET'
export type MatchStatus = 'SCHEDULED' | 'LIVE' | 'COMPLETED' | 'FORFEIT'
export type GameStatus = 'ACTIVE' | 'WARMUP' | 'REPLAYED' | 'DISCONNECT_REVIEW' | 'VOID'
export type BanPickPhase = 'BAN' | 'PICK'

export interface Page<T> {
  items: T[]
  page: number
  size: number
  total: number
  totalPages: number
}

export interface AuthUser {
  id: number
  osuUserId: number
  username: string
  avatarUrl: string | null
  countryCode: string | null
  pp: number | null
  globalRank: number | null
}

export interface StaffAssignment {
  tournamentId: number
  role: StaffRole
}

export interface AuthMe {
  authenticated: boolean
  user?: AuthUser
  superAdmin: boolean
  staffRoles: StaffAssignment[]
  devAuthEnabled: boolean
  osuLoginConfigured: boolean
}

export interface DevAccountView {
  osuUserId: number
  username: string
  staffRole: StaffRole | null
  label: string
  tournamentId: number | null
}

export interface DevLoginResponse {
  authenticated: boolean
  user: AuthUser
}

export interface CreatorView {
  osuUserId: number
  username: string
  avatarUrl: string | null
}

export interface TournamentSummary {
  id: number
  name: string
  ruleset: Ruleset
  format: TournamentFormat
  draftTiming: DraftTiming | null
  draftMode: DraftMode | null
  coachEnabled: boolean
  status: TournamentStatus
  startDate: string | null
  description: string
  creatorName: string | null
  entrantCount: number
  registrationCount: number
  approvedTeamCount: number
  createdAt: string
}

export interface TournamentDetail {
  id: number
  name: string
  ruleset: Ruleset
  format: TournamentFormat
  draftTiming: DraftTiming | null
  draftMode: DraftMode | null
  coachEnabled: boolean
  status: TournamentStatus
  startDate: string | null
  description: string
  registrationOpensAt: string | null
  registrationClosesAt: string | null
  minRank: number | null
  maxRank: number | null
  minBws: number | null
  maxBws: number | null
  teamMinSize: number | null
  teamMaxSize: number | null
  seedingMethod: SeedingMethod
  bracketType: BracketType
  creator: CreatorView | null
  creatorName?: string | null
  entrantCount: number
  registrationCount: number
  approvedTeamCount: number
  myRoles: string[]
  myPermissions: string[]
  createdAt: string
  updatedAt: string
}

export interface StaffView {
  id: number
  role: StaffRole
  osuUserId: number | null
  username: string
  createdAt: string
}

export interface RegistrationView {
  id: number
  tournamentId: number
  osuUserId: number
  username: string
  rank: number
  badgeCount: number
  bwsScore: number
  status: RegistrationStatus
  captainVolunteer: boolean
  playerNote: string
  reviewNote: string
  reviewedAt: string | null
  entrantId: number | null
  createdAt: string
  updatedAt: string
}

export interface MyRegistration {
  registration: RegistrationView | null
}

export interface CoachInfo {
  coachRegistrationId: number
  osuUserId: number
  username: string
  rank: number | null
}

export interface AssignedTeamSummary {
  teamId: number
  teamName: string
  teamTag: string | null
  status: string
}

export interface CoachRegistrationView {
  id: number
  tournamentId: number
  osuUserId: number
  username: string
  rank: number | null
  status: RegistrationStatus
  coachNote: string
  reviewNote: string | null
  reviewedAt: string | null
  assignedTeamId: number | null
  assignedTeamName: string | null
  assignedTeamTag: string | null
  createdAt: string
  updatedAt: string
}

export interface CoachProposalView {
  id: number
  teamId: number
  teamName: string
  teamTag: string | null
  coachRegistrationId: number
  coachOsuUserId: number
  coachUsername: string
  direction: CoachProposalDirection
  message: string
  status: JoinRequestStatus
  createdAt: string
  decidedAt: string | null
}

export interface MyCoachView {
  registration: CoachRegistrationView | null
  assignedTeam: AssignedTeamSummary | null
  incomingInvites: CoachProposalView[]
  outgoingApplications: CoachProposalView[]
}

export interface RandomAssignPair {
  teamId: number
  teamName: string
  coachRegistrationId: number
  coachOsuUserId: number
  coachUsername: string
}

export interface RandomAssignResult {
  assignedCount: number
  unmatchedTeams: number
  unmatchedCoaches: number
  assignments: RandomAssignPair[]
}

export interface RosterMember {
  osuUserId: number
  username: string
  rank: number | null
  bwsScore: number | null
  role: string
}

export interface RosterTeam {
  id: number
  name: string
  tag: string | null
  description: string
  coach: CoachInfo | null
  members: RosterMember[]
}

export interface RosterEntry {
  entrantId: number
  seed: number | null
  kind: string
  displayName: string
  osuUserId: number | null
  rank: number | null
  bwsScore: number | null
  team: RosterTeam | null
}

export interface RosterResponse {
  tournamentId: number
  format: TournamentFormat
  entrants: RosterEntry[]
}

export interface TeamMember {
  id: number
  osuUserId: number
  username: string
  rank: number | null
  bwsScore: number | null
  memberRole: string
  status: string
  captain: boolean
}

export interface JoinRequestView {
  id: number
  osuUserId: number
  username: string
  message: string
  status: JoinRequestStatus
  createdAt: string
  decidedAt: string | null
}

export interface TeamView {
  id: number
  tournamentId: number
  name: string
  tag: string | null
  description: string
  captainOsuUserId: number
  captainUsername: string
  coach: CoachInfo | null
  status: TeamStatus
  reviewNote: string | null
  members: TeamMember[]
  joinRequests: JoinRequestView[] | null
  myRole: string | null
  myJoinRequestStatus: JoinRequestStatus | null
  entrantId: number | null
  createdAt: string
  updatedAt: string
}

export interface TeamSummary {
  id: number
  tournamentId: number
  name: string
  tag: string | null
  description: string
  captainName: string
  coach: CoachInfo | null
  status: TeamStatus
  memberCount: number
  createdAt: string
}

export interface InvitationView {
  memberId: number
  teamId: number
  tournamentId: number
  teamName: string
  teamTag: string | null
  inviterName: string
  invitedAt: string
}

export interface MyJoinRequestView {
  requestId: number
  teamId: number
  teamName: string
  status: JoinRequestStatus
  message: string
  createdAt: string
}

export interface MyTeams {
  team: TeamView | null
  invitations: InvitationView[]
  joinRequests: MyJoinRequestView[]
}

export interface DraftMember {
  osuUserId: number
  username: string
  rank: number | null
  bwsScore: number | null
  qualifierSeed: number | null
  role: string
  pickNumber: number | null
  staffOverride: boolean
}

export interface DraftCoachCandidate {
  coachRegistrationId: number
  osuUserId: number
  username: string
  rank: number | null
  coachNote: string | null
  status: string
}

export interface DraftCaptain {
  id: number
  draftOrder: number
  teamId: number
  teamName: string
  teamTag: string | null
  teamDescription: string
  teamStatus: string
  registrationId: number | null
  coachRegistrationId: number | null
  coachRole: boolean
  osuUserId: number
  username: string
  rank: number | null
  bwsScore: number | null
  qualifierSeed: number | null
  captainVolunteer: boolean
  playingCaptainOsuUserId: number | null
  playingCaptainUsername: string | null
  entrantId: number | null
  teamSeed: number | null
  members: DraftMember[]
}

export interface DraftPlayer {
  registrationId: number
  osuUserId: number
  username: string
  rank: number
  badgeCount: number
  bwsScore: number
  captainVolunteer: boolean
  qualifierSeed: number | null
  playerNote: string | null
  status: string
}

export interface DraftPick {
  id: number
  pickNumber: number
  roundNumber: number
  pickInRound: number
  reversedRound: boolean
  teamId: number
  teamName: string
  teamTag: string | null
  captainOsuUserId: number
  captainUsername: string
  registrationId: number
  pickedOsuUserId: number
  pickedUsername: string
  pickedRank: number | null
  pickedBwsScore: number | null
  pickedQualifierSeed: number | null
  pickedByUsername: string | null
  staffOverride: boolean
  createdAt: string
}

export interface DraftScheduleSlot {
  pickNumber: number
  roundNumber: number
  pickInRound: number
  reversedRound: boolean
  draftOrder: number
  captainId: number
  teamId: number
  teamName: string
  teamTag: string | null
  state: string
  pickedRegistrationId: number | null
  pickedUsername: string | null
}

export interface DraftTurn {
  pickNumber: number
  roundNumber: number
  pickInRound: number
  reversedRound: boolean
  captainId: number
  draftOrder: number
  teamId: number
  teamName: string
  teamTag: string | null
  captainOsuUserId: number
  captainUsername: string
}

export interface DraftBoard {
  tournamentId: number
  draftTiming: DraftTiming
  draftMode: DraftMode
  status: DraftStatus
  teamMinSize: number
  teamMaxSize: number
  rosterSize: number
  currentPickNumber: number
  totalPicks: number
  picksMade: number
  availablePoolCount: number
  stageReady: boolean
  stageReason: string | null
  canManage: boolean
  isCaptain: boolean
  myCaptainId: number | null
  canPickNow: boolean
  currentTurn: DraftTurn | null
  captains: DraftCaptain[]
  availablePlayers: DraftPlayer[]
  approvedPlayers: DraftPlayer[]
  availableCoaches: DraftCoachCandidate[]
  picks: DraftPick[]
  schedule: DraftScheduleSlot[]
  startedAt: string | null
  completedAt: string | null
  finalizedAt: string | null
}

export interface MappoolSummary {
  id: number
  name: string
  published: boolean
  slotCount: number
  publishedAt: string | null
  updatedAt: string
}

export interface StageView {
  id: number
  tournamentId: number
  name: string
  type: StageType
  sortOrder: number
  mappool: MappoolSummary | null
}

export interface SlotView {
  id: number
  mappoolId: number
  category: SlotCategory
  orderIndex: number
  label: string
  beatmapId: number
  beatmapsetId: number | null
  artist: string
  title: string
  version: string
  mapper: string
  starRating: number | null
  mode: string | null
  totalLength: number | null
  bpm: number | null
  customNote: string
  updatedAt: string
}

export interface MappoolView {
  id: number
  stageId: number
  stageName: string
  stageType: StageType
  name: string
  description: string
  published: boolean
  publishedAt: string | null
  slots: SlotView[]
  updatedAt: string
}

export interface BeatmapInfo {
  id: number
  beatmapsetId: number
  artist: string
  title: string
  version: string
  mapper: string
  starRating: number | null
  mode: string | null
  totalLength: number | null
  bpm: number | null
  coverUrl: string | null
}

export interface QualifierSession {
  id: number
  tournamentId: number
  stageId: number
  stageName: string
  name: string
  mpLink: string | null
  mpMatchId: number | null
  status: QualifierSessionStatus
  playedAt: string | null
  createdByUsername: string | null
  scoreCount: number
  createdAt: string
  updatedAt: string
}

export interface QualifierEntrant {
  entrantId: number
  displayName: string
  kind: string
  osuUserId: number | null
}

export interface QualifierScore {
  id: number
  sessionId: number
  entrantId: number
  entrantName: string
  slotId: number
  slotLabel: string
  score: number
  accuracy: number | null
  maxCombo: number | null
  mods: string
  gameIndex: number | null
  source: string
  updatedAt: string
}

export interface QualifierDetail {
  session: QualifierSession
  slots: SlotView[]
  entrants: QualifierEntrant[]
  scores: QualifierScore[]
}

export interface QualifierImportSummary {
  sessionId: number
  mpLink: string
  matchId: number
  gamesFetched: number
  imported: number
  overwritten: number
  ignoredWarmup: number
  ignoredUnmatched: number
  unmatchedOsuUserIds: number[]
}

export interface SeedingSlot {
  id: number
  label: string
  category: string
  orderIndex: number
}

export interface SeedingRow {
  seed: number
  entrantId: number
  displayName: string
  kind: string
  osuUserId: number | null
  teamId: number | null
  totalScore: number
  averageRank: number | null
  averageZ: number | null
  mapsPlayed: number
  scores: Partial<Record<number, number>>
}

export interface SeedingResponse {
  tournamentId: number
  stageId: number
  method: SeedingMethod
  generated: boolean
  slots: SeedingSlot[]
  standings: SeedingRow[]
}

export interface MatchEntrant {
  entrantId: number
  displayName: string
  seed: number | null
  kind: string
  osuUserId: number | null
  teamId: number | null
}

export interface BracketStage {
  id: number
  name: string
  type: StageType
  sortOrder: number
  mappoolPublished: boolean
}

export interface MatchSummary {
  id: number
  stageId: number
  stageName: string
  section: BracketSection
  roundNumber: number
  roundName: string
  matchNumber: number
  bestOf: number
  entrant1: MatchEntrant | null
  entrant2: MatchEntrant | null
  entrant1Score: number | null
  entrant2Score: number | null
  winnerEntrantId: number | null
  status: MatchStatus
  scheduledAt: string | null
  mpLink: string | null
  slot1Bye: boolean
  slot2Bye: boolean
  nextMatchId: number | null
  nextMatchSlot: number | null
  loserNextMatchId: number | null
  loserNextMatchSlot: number | null
  gamesCount: number
  pendingReviewCount: number
  notes: string
}

export interface BracketRound {
  section: BracketSection
  roundNumber: number
  roundName: string
  stageId: number
  matches: MatchSummary[]
}

export interface BracketResponse {
  tournamentId: number
  bracketType: BracketType
  stages: BracketStage[]
  entrants: MatchEntrant[]
  rounds: BracketRound[]
  championEntrantId: number | null
  totalMatches: number
  completedMatches: number
}

export interface MatchGame {
  id: number
  gameIndex: number
  slotId: number | null
  slotLabel: string | null
  beatmapId: number
  beatmapTitle: string
  mods: string
  entrant1Score: number
  entrant2Score: number
  winnerEntrantId: number | null
  status: GameStatus
  reviewNote: string
  mpGameId: number | null
}

export interface BanPick {
  id: number
  phase: BanPickPhase
  actionOrder: number
  entrantId: number
  slotId: number
  slot: SlotView | null
}

export interface MatchMappool {
  id: number
  name: string
  published: boolean
  slots: SlotView[]
}

export interface MatchDetail {
  id: number
  tournamentId: number
  stageId: number
  stageName: string
  section: BracketSection
  roundNumber: number
  roundName: string
  matchNumber: number
  bestOf: number
  status: MatchStatus
  entrant1: MatchEntrant | null
  entrant2: MatchEntrant | null
  entrant1Score: number | null
  entrant2Score: number | null
  winnerEntrantId: number | null
  scheduledAt: string | null
  startedAt: string | null
  completedAt: string | null
  mpLink: string | null
  notes: string
  slot1Bye: boolean
  slot2Bye: boolean
  nextMatchId: number | null
  nextMatchSlot: number | null
  loserNextMatchId: number | null
  loserNextMatchSlot: number | null
  pendingReviewCount: number
  games: MatchGame[]
  banPicks: BanPick[]
  mappool: MatchMappool | null
}

export interface MatchImportSummary {
  matchId: number
  mpLink: string
  mpMatchId: number
  gamesFetched: number
  imported: number
  skippedExisting: number
  warmup: number
  replayed: number
  disconnectReview: number
  unmatchedOsuUserIds: number[]
  entrant1Score: number
  entrant2Score: number
}

export interface ObsTournament {
  id: number
  name: string
  ruleset: Ruleset
  format: TournamentFormat
  status: TournamentStatus
}

export interface ObsSnapshot {
  tournament: ObsTournament
  match: MatchDetail | null
  mappool: MatchMappool | null
  stageName: string | null
  generatedAt: string
}
