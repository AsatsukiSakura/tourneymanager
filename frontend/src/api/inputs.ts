import type {
  BanPickPhase, BracketType, DraftMode, DraftOrderSort, DraftTiming, GameStatus, QualifierSessionStatus,
  RegistrationStatus, Ruleset, SeedingMethod, SlotCategory, StaffRole, StageType, TeamStatus, TournamentFormat,
} from './types'

export interface TournamentInput {
  name: string
  ruleset: Ruleset
  format: TournamentFormat
  draftTiming?: DraftTiming | null
  draftMode?: DraftMode | null
  coachEnabled?: boolean | null
  startDate?: string | null
  description?: string | null
  registrationOpensAt?: string | null
  registrationClosesAt?: string | null
  minRank?: number | null
  maxRank?: number | null
  minBws?: number | null
  maxBws?: number | null
  teamMinSize?: number | null
  teamMaxSize?: number | null
  seedingMethod?: SeedingMethod | null
  bracketType?: BracketType | null
}

export interface UserInput {
  osuUserId?: number | null
  username?: string | null
}

export interface StaffInput extends UserInput {
  role: StaffRole
}

export interface RegistrationInput {
  rank: number
  badgeCount?: number | null
  note?: string | null
  captainVolunteer?: boolean | null
}

export interface RegistrationReviewInput {
  status: RegistrationStatus
  note?: string | null
}

export interface DraftTeamInput {
  teamName?: string | null
  teamTag?: string | null
  teamDescription?: string | null
}

export interface DraftCaptainInput extends DraftTeamInput {
  registrationId?: number | null
  coachRegistrationId?: number | null
}

export interface CoachRegisterInput {
  note?: string | null
}

export interface CoachReviewInput {
  status: RegistrationStatus
  note?: string | null
}

export interface InviteCoachInput {
  coachRegistrationId: number
  message?: string | null
}

export interface ApplyCoachInput {
  message?: string | null
}

export interface AssignCoachInput {
  coachRegistrationId: number
}

export interface RandomAssignInput {
  approvedTeamsOnly?: boolean
}

export type DraftReorderInput = { captainIds: number[] } | { sortBy: DraftOrderSort }

export interface TeamUpdateInput {
  name?: string | null
  tag?: string | null
  description?: string | null
}

export interface TeamInput extends TeamUpdateInput {
  name: string
  rank?: number | null
  badgeCount?: number | null
}

export type JoinDecision = 'APPROVE' | 'REJECT'

export interface TeamReviewInput {
  status: TeamStatus
  note?: string | null
}

export interface StageUpdateInput {
  name?: string | null
  sortOrder?: number | null
}

export interface StageInput extends StageUpdateInput {
  name: string
  type: StageType
}

export interface MappoolInput {
  name?: string | null
  description?: string | null
}

export interface SlotInput {
  category: SlotCategory
  orderIndex?: number | null
  beatmapId: number
  beatmapsetId?: number | null
  artist?: string | null
  title?: string | null
  version?: string | null
  mapper?: string | null
  starRating?: number | null
  mode?: string | null
  totalLength?: number | null
  bpm?: number | null
  customNote?: string | null
}

export interface SessionInput {
  stageId: number
  name: string
  mpLink?: string | null
  playedAt?: string | null
}

export interface SessionUpdateInput {
  name?: string | null
  mpLink?: string | null
  playedAt?: string | null
  status?: QualifierSessionStatus | null
}

export interface ScoreInput {
  score: number
  accuracy?: number | null
  maxCombo?: number | null
  mods?: string | null
}

export interface SeedingInput {
  stageId?: number | null
  method?: SeedingMethod | null
}

export interface BracketInput {
  bracketType?: BracketType | null
  force?: boolean | null
  bestOf?: number | null
}

export interface MatchInput {
  scheduledAt?: string | null
  bestOf?: number | null
  mpLink?: string | null
  notes?: string | null
}

export interface GameInput {
  slotId?: number | null
  beatmapId?: number | null
  beatmapTitle?: string | null
  mods?: string | null
  entrant1Score?: number | null
  entrant2Score?: number | null
  winnerEntrantId?: number | null
  status?: GameStatus | null
  reviewNote?: string | null
}

export interface GameReviewInput {
  status: GameStatus
  entrant1Score?: number | null
  entrant2Score?: number | null
  winnerEntrantId?: number | null
  reviewNote?: string | null
}

export interface ForfeitInput {
  winnerEntrantId: number
  reason?: string | null
}

export interface BanPickInput {
  phase: BanPickPhase
  entrantId: number
  slotId: number
  actionOrder?: number | null
}
