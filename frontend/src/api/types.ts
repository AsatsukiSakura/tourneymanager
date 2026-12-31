// JSON response types mirror the Spring controllers and service records.

export type Ruleset = 'OSU' | 'TAIKO' | 'CATCH' | 'MANIA'
export type TournamentFormat = 'SOLO_1V1' | 'TEAM_PREMADE' | 'TEAM_DRAFT' | 'BATTLE_ROYALE' | 'ICPC'
export type DraftTiming = 'BEFORE_QUALIFIERS' | 'AFTER_QUALIFIERS'
export type DraftMode = 'CAPTAIN' | 'COACH'
export type CoachProposalDirection = 'TEAM_INVITE' | 'COACH_APPLY'
export type TournamentStatus = 'DRAFT' | 'REGISTRATION' | 'QUALIFIERS' | 'BRACKET' | 'COMPLETED' | 'ARCHIVED'
export type SeedingMethod = 'Z_SCORE' | 'AVG_RANK' | 'TOTAL_SCORE'
export type PrelimFormat = 'NONE' | 'GROUP_STAGE' | 'SWISS'
export type DualMappoolMode = 'NONE' | 'SLOT_PARITY' | 'ROUND_SPLIT'
export type GroupAssignMode = 'RANDOM' | 'SNAKE_SEED' | 'MANUAL'
export type SwissMode = 'WIN_LOSS_BUCKET' | 'FIXED_ROUNDS'
export type SwissEntrantStatus = 'ADVANCED' | 'ACTIVE' | 'ELIMINATED'
export type QualificationZone = 'WB' | 'LB' | 'OUT'
export type PrelimStageStatus = 'SETUP' | 'LIVE' | 'COMPLETED'
export type BracketType = 'SINGLE_ELIMINATION' | 'DOUBLE_ELIMINATION' | 'SPLIT_DOUBLE_ELIMINATION'
export type StaffRole = 'HOST' | 'ADMIN' | 'MAPPOOLER' | 'REFEREE' | 'STREAMER' | 'COMMENTATOR'
export type RegistrationStatus = 'PENDING' | 'APPROVED' | 'WAITLISTED' | 'REJECTED' | 'WITHDRAWN'
export type TeamStatus = 'DRAFT' | 'PENDING' | 'APPROVED' | 'WAITLISTED' | 'REJECTED' | 'WITHDRAWN'
export type JoinRequestStatus = 'PENDING' | 'APPROVED' | 'REJECTED' | 'CANCELLED'
export type DraftStatus = 'SETUP' | 'LIVE' | 'COMPLETED' | 'FINALIZED'
export type DraftOrderSort = 'RANK_ASC' | 'RANK_DESC' | 'BWS_ASC' | 'BWS_DESC' | 'QUALIFIER_SEED_ASC' | 'QUALIFIER_SEED_DESC' | 'REGISTERED_ASC' | 'RANDOM'
export type StageType = 'QUALIFIERS' | 'GROUP_1' | 'GROUP_2' | 'SWISS_1' | 'SWISS_2' | 'RO256' | 'RO128' | 'RO64' | 'RO32' | 'RO16' | 'QF' | 'SF' | 'FINALS' | 'GF'
export type SlotCategory = 'NM' | 'HD' | 'HR' | 'DT' | 'FM' | 'TB'
export type QualifierSessionStatus = 'SCHEDULED' | 'LIVE' | 'COMPLETED' | 'VOID'
export type BracketSection = 'GROUP' | 'SWISS' | 'WINNERS' | 'LOSERS' | 'GRAND_FINAL' | 'GRAND_FINAL_RESET'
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
  prelimFormat: PrelimFormat
  bracketType: BracketType
  entrantCount: number
  registrationCount: number
  approvedTeamCount: number
  createdAt: string
}

export interface TournamentDetail {
  icpcRosterLocked: boolean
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
  prelimFormat: PrelimFormat
  bracketType: BracketType
  grandFinalResetEnabled: boolean
  creator: CreatorView | null
  creatorName?: string | null
  entrantCount: number
  registrationCount: number
  approvedTeamCount: number
  myRoles: string[]
  myPermissions: string[]
  seedingStale: boolean
  draftFinalized: boolean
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
  sessionId: number | null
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
  tournamentId: number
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
  status: string | null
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
  historicalEntrants: QualifierEntrant[]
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
  stale: boolean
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
  groupCode: string | null
  swissBucket: string | null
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
  grandFinalResetEnabled: boolean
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
  groupCode: string | null
  swissBucket: string | null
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

export interface PrelimEntrantBrief {
  entrantId: number
  displayName: string
  seed: number | null
  kind: string
  osuUserId: number | null
  teamId: number | null
}

export interface GroupStandingItem {
  entrantId: number
  displayName: string
  seed: number | null
  groupCode: string
  slotNumber: number
  rank: number
  matchesPlayed: number
  wins: number
  losses: number
  closeWins: number
  closeLosses: number
  points: number
  mapsWon: number
  mapsLost: number
  mapDiff: number
  zone: QualificationZone
  tiebreakOrder: number | null
  tieGroup: number | null
  tied: boolean
  tiebreakReason: string
}

export interface GroupMatchItem {
  id: number
  stageId: number
  stageName: string
  stageType: StageType
  groupCode: string
  roundNumber: number
  matchNumber: number
  bestOf: number
  entrant1: PrelimEntrantBrief | null
  entrant2: PrelimEntrantBrief | null
  entrant1Score: number | null
  entrant2Score: number | null
  winnerEntrantId: number | null
  status: MatchStatus
  scheduledAt: string | null
  mpLink: string | null
}

export interface GroupPoolView {
  groupCode: string
  standings: GroupStandingItem[]
  matches: GroupMatchItem[]
  hasUnresolvedTies: boolean
}

export interface GroupBoardView {
  tournamentId: number
  status: PrelimStageStatus
  groupCount: number
  bestOf: number
  winPoints: number
  closeWinPoints: number
  closeLossPoints: number
  lossPoints: number
  advanceWbPerGroup: number
  advanceLbPerGroup: number
  dualMappoolMode: DualMappoolMode
  totalMatches: number
  completedMatches: number
  readyForBracket: boolean
  bracketExists: boolean
  canReset: boolean
  hasUnresolvedTies: boolean
  groups: GroupPoolView[]
  unassignedEntrants: PrelimEntrantBrief[]
}

export interface SwissStandingItem {
  entrantId: number
  displayName: string
  seed: number | null
  initialSeed: number
  rank: number
  status: SwissEntrantStatus
  record: string
  wins: number
  losses: number
  byes: number
  mapsWon: number
  mapsLost: number
  mapDiff: number
  buchholzScore: number
  sbScore: number
  bestDefeatedOppRank: number | null
  bestOppRank: number | null
  zone: QualificationZone
  tiebreakOrder: number | null
  tieGroup: number | null
  tied: boolean
}

export interface SwissMatchItem {
  rematch: boolean
  id: number
  stageId: number
  stageName: string
  stageType: StageType
  roundNumber: number
  matchNumber: number
  swissBucket: string | null
  bestOf: number
  entrant1: PrelimEntrantBrief | null
  entrant2: PrelimEntrantBrief | null
  slot2Bye: boolean
  entrant1Score: number | null
  entrant2Score: number | null
  winnerEntrantId: number | null
  status: MatchStatus
  scheduledAt: string | null
  mpLink: string | null
}

export interface SwissRoundView {
  roundNumber: number
  stageType: StageType
  stageName: string
  completedMatches: number
  totalMatches: number
  matches: SwissMatchItem[]
}

export interface SwissBucketGroupView {
  record: string
  status: SwissEntrantStatus
  entrants: SwissStandingItem[]
}

export interface SwissBoardView {
  eligibleCount: number
  tournamentId: number
  status: PrelimStageStatus
  mode: SwissMode
  totalRounds: number
  winsToAdvance: number
  lossesToEliminate: number
  bestOf: number
  advanceWbCount: number
  advanceLbCount: number
  pool1UntilRound: number
  currentRound: number
  totalMatches: number
  completedMatches: number
  canPairNextRound: boolean
  readyForBracket: boolean
  bracketExists: boolean
  canReset: boolean
  hasUnresolvedTies: boolean
  standings: SwissStandingItem[]
  buckets: SwissBucketGroupView[]
  rounds: SwissRoundView[]
}

export type BrScoringFormula = 'MP5_2025' | 'MP5_2026'
export type BrFlowPreset = 'CLASSIC_2025' | 'SUMMER_2026'
export type BrRoomStatus = 'SETUP' | 'LIVE' | 'COMPLETED'
export type BrPlayerStatus = 'ALIVE' | 'ELIMINATED' | 'NO_SHOW' | 'WINNER'
export type BrMapSource = 'HOST_FIXED' | 'SELF_PICK'
export type BrGameStatus = 'PENDING' | 'COMPLETED' | 'VOID'

export interface BrConfigView {
  scoringFormula: BrScoringFormula
  flowPreset: BrFlowPreset
  ensureFixedMapPerRound: boolean
  finaleFixedMapLast: boolean
  bonusMultiplier: number
  ezMultiplier: number
  maxPp: number
  maxStarRating: number
  maxLengthSeconds: number
  minAr: number
  maxAr: number
  maxCs: number
  lotteryMinRound: number
}

export interface BrRoundPlan {
  roundNumber: number
  fromCount: number
  toCount: number
  eliminateCount: number
  gamesCount: number
  cumulativeGames: number
  finalRound: boolean
}

export interface BrRoomSummaryView {
  id: number
  code: string
  name: string
  ppBandLabel: string
  scheduledAt: string | null
  mpLink: string | null
  status: BrRoomStatus
  selfPicksLocked: boolean
  fixedMapsPublished: boolean
  canViewFixedMaps: boolean
  startingPlayerCount: number | null
  currentRound: number
  totalRounds: number
  playerCount: number
  aliveCount: number
  fixedMapCount: number
  selfPickCount: number
  hiddenSelfPickCount: number
  completedGames: number
  totalPlannedGames: number
  winnerEntrantId: number | null
  winnerDisplayName: string | null
}

export interface BrPlayerView {
  entrantId: number
  displayName: string
  osuUserId: number | null
  ppSnapshot: number | null
  ppSource: 'MANUAL' | 'OSU_PROFILE' | 'LEGACY' | null
  ppRuleset: string | null
  ppCapturedAt: string | null
  checkedIn: boolean
  status: BrPlayerStatus
  rank: number
  survivedRounds: number
  eliminatedInRound: number | null
  totalPoints: number
  totalZScore: number
  gamesPlayed: number
  lotteryEligible: boolean
  lotteryWeightPercent: number
  manualTiebreakOrder: number | null
  selfPickSubmitted: boolean
  selfPickApproved: boolean | null
}

export interface BrMapView {
  id: number
  source: BrMapSource
  ownerEntrantId: number | null
  ownerDisplayName: string | null
  beatmapId: number
  beatmapsetId: number | null
  artist: string
  title: string
  version: string
  mapper: string
  starRating: number | null
  totalLength: number | null
  bpm: number | null
  ar: number | null
  cs: number | null
  fixedMod: string
  bonusMod: string
  forcedMod: string
  isFinale: boolean
  approved: boolean
  reviewNote: string
  revealed: boolean
  playedInRound: number | null
  playedGameIndex: number | null
  ruleWarnings: string[]
}

export interface BrGameScoreView {
  entrantId: number
  displayName: string
  rawScore: number
  playedMods: string
  bonusApplied: boolean
  ezApplied: boolean
  adjustedScore: number
  rankPosition: number | null
  pointsAwarded: number
  zScore: number
  disconnected: boolean
  proofNote: string
}

export interface BrGameView {
  id: number
  roundNumber: number
  gameIndex: number
  roundGameIndex: number
  mapId: number
  mapTitle: string
  mapArtist: string
  mapVersion: string
  mapSource: BrMapSource
  mapOwnerName: string | null
  fixedMod: string
  bonusMod: string
  forcedMod: string
  isFinale: boolean
  aliveCount: number
  status: BrGameStatus
  mpGameId: number | null
  notes: string
  scores: BrGameScoreView[]
}

export interface BrEntrantBrief {
  entrantId: number
  displayName: string
  osuUserId: number | null
  seedValue: number | null
  pp: number | null
}

export interface BrOverviewView {
  tournamentId: number
  config: BrConfigView
  rooms: BrRoomSummaryView[]
  unassignedEntrants: BrEntrantBrief[]
  flowTable: Record<string, BrRoundPlan[]>
  myRoomId: number | null
  myEntrantId: number | null
}

export interface BrRoomDetailView {
  tournamentId: number
  config: BrConfigView
  summary: BrRoomSummaryView
  notes: string
  roundPlans: BrRoundPlan[]
  standings: BrPlayerView[]
  maps: BrMapView[]
  games: BrGameView[]
  mySelfPick: BrMapView | null
  canEditSelfPick: boolean
}

export type IcpcStatus = 'SETUP' | 'LIVE' | 'COMPLETED'
export type IcpcAttemptStatus = 'VALID' | 'VIOLATION_MULTI_PLAYER' | 'OUT_OF_WINDOW' | 'VOID'
export type IcpcAttemptSource = 'MP_IMPORT' | 'MANUAL'
export type IcpcCellStatus = 'FIRST_BLOOD' | 'SOLVED' | 'FROZEN_PENDING' | 'PARTIAL' | 'ATTEMPTED' | 'UNATTEMPTED'
export type IcpcAttemptOutcome =
  | 'PASS'
  | 'NEAR_MISS'
  | 'FAILED_PENALTY'
  | 'REDUNDANT'
  | 'VIOLATION_MULTI_PLAYER'
  | 'OUT_OF_WINDOW'
  | 'VOID'
  | 'FROZEN'

export interface IcpcResetPreview {
  tournamentId: number
  count: number
  revision: number
}

export interface IcpcConfigView {
  runNumber: number
  status: IcpcStatus
  contestStartAt: string | null
  contestEndAt: string | null
  durationMinutes: number
  solversRequired: number
  passScoreThreshold: number
  penaltyScoreThreshold: number
  wrongAttemptPenaltyMinutes: number
  maxSimultaneousPlayers: number
  freezeMinutesBeforeEnd: number
  freezeStartAt: string | null
  problemsPublished: boolean
  scoreboardFrozen: boolean
  scoreboardUnfrozen: boolean
  notes: string
}

export interface IcpcProblemView {
  id: number
  code: string
  sortOrder: number
  balloonColor: string
  beatmapId: number
  beatmapsetId: number | null
  artist: string
  title: string
  version: string
  mapper: string
  starRating: number | null
  totalLength: number | null
  bpm: number | null
  modSpec: string
  mapStatus: string
  notes: string
  solvedCount: number
  attemptedTeams: number
  wrongAttempts: number
  nearMissAttempts: number
  pendingFrozenCount: number
  firstBloodEntrantId: number | null
  firstBloodTeamName: string | null
  firstBloodMinute: number | null
}

export interface IcpcPlayerPass {
  playerOsuUserId: number
  playerUsername: string
  score: number
  elapsedMinutes: number
  attemptedAt: string
}

export interface IcpcCellResult {
  problemId: number
  problemCode: string
  cellStatus: IcpcCellStatus
  solved: boolean
  firstBlood: boolean
  solveMinute: number | null
  penaltyMinutes: number
  passCount: number
  wrongAttempts: number
  nearMissAttempts: number
  pendingFrozenCount: number
  passes: IcpcPlayerPass[]
}

export interface IcpcTeamStanding {
  rank: number
  tied: boolean
  entrantId: number
  displayName: string
  tag: string | null
  memberCount: number
  solvedCount: number
  totalPenaltyMinutes: number
  lastSolveMinute: number
  totalWrongAttempts: number
  totalNearMissAttempts: number
  pendingFrozenCount: number
  violationCount: number
  cells: IcpcCellResult[]
}

export interface IcpcTeamMemberBrief {
  osuUserId: number
  username: string
  role: string
}

export interface IcpcTeamRoomView {
  entrantId: number
  teamName: string
  teamTag: string | null
  mpLink: string | null
  mpMatchId: number | null
  lastImportedAt: string | null
  lastImportNote: string
  members: IcpcTeamMemberBrief[]
}

export interface IcpcAttemptView {
  id: number
  entrantId: number
  teamName: string
  problemId: number
  problemCode: string
  playerOsuUserId: number
  playerUsername: string
  score: number | null
  accuracy: number | null
  maxCombo: number | null
  playedMods: string
  passedMap: boolean
  attemptedAt: string
  elapsedMinutes: number
  mpMatchId: number | null
  mpGameId: number | null
  simultaneousPlayerCount: number
  status: IcpcAttemptStatus
  source: IcpcAttemptSource
  outcome: IcpcAttemptOutcome
  masked: boolean
  notes: string
}

export interface IcpcBoardView {
  tournamentId: number
  config: IcpcConfigView
  showingFrozenTruth: boolean
  canViewProblems: boolean
  serverTime: string
  problems: IcpcProblemView[]
  standings: IcpcTeamStanding[]
  rooms: IcpcTeamRoomView[]
  recentAttempts: IcpcAttemptView[]
  myEntrantId: number | null
}

export interface IcpcRoomImportSummary {
  skippedUnverifiedTime: number
  entrantId: number
  teamName: string
  mpMatchId: number
  gamesFetched: number
  poolGamesMatched: number
  importedValid: number
  importedViolations: number
  importedOutOfWindow: number
  skippedExisting: number
  skippedNonPool: number
  skippedUnknownPlayer: number
  error: string | null
}

export interface IcpcBatchImportSummary {
  roomsAttempted: number
  roomsSucceeded: number
  roomsFailed: number
  results: IcpcRoomImportSummary[]
}
