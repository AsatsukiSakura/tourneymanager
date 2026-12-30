import type { SlotCategory } from '@/api/types'
/**
 * Single source of truth for enum constants, i18n label keys, stamp kinds and helper lookups.
 * API/database enum values are never translated.
 */
import { t } from '@/i18n'

export const RULESETS = ['OSU', 'TAIKO', 'CATCH', 'MANIA'] as const
export const RULESET_LABELS: Record<string, string> = {
  OSU: 'osu!standard',
  TAIKO: 'osu!taiko',
  CATCH: 'osu!catch',
  MANIA: 'osu!mania',
}
export const RULESET_SHORT = { OSU: 'osu!', TAIKO: 'taiko', CATCH: 'catch', MANIA: 'mania' }

export const FORMATS = ['SOLO_1V1', 'TEAM_PREMADE', 'TEAM_DRAFT', 'BATTLE_ROYALE', 'ICPC'] as const
export const FORMAT_LABEL_KEYS = {
  SOLO_1V1: 'labels.format.SOLO_1V1',
  TEAM_PREMADE: 'labels.format.TEAM_PREMADE',
  TEAM_DRAFT: 'labels.format.TEAM_DRAFT',
  BATTLE_ROYALE: 'labels.format.BATTLE_ROYALE',
  ICPC: 'labels.format.ICPC',
}
export const FORMAT_SHORT_KEYS = {
  SOLO_1V1: 'labels.formatShort.SOLO_1V1',
  TEAM_PREMADE: 'labels.formatShort.TEAM_PREMADE',
  TEAM_DRAFT: 'labels.formatShort.TEAM_DRAFT',
  BATTLE_ROYALE: 'labels.formatShort.BATTLE_ROYALE',
  ICPC: 'labels.formatShort.ICPC',
}

export const DRAFT_TIMINGS = ['BEFORE_QUALIFIERS', 'AFTER_QUALIFIERS'] as const
export const DRAFT_TIMING_LABEL_KEYS = {
  BEFORE_QUALIFIERS: 'labels.draftTiming.BEFORE_QUALIFIERS',
  AFTER_QUALIFIERS: 'labels.draftTiming.AFTER_QUALIFIERS',
}

export const DRAFT_MODES = ['CAPTAIN', 'COACH'] as const
export const DRAFT_MODE_LABEL_KEYS = {
  CAPTAIN: 'labels.draftMode.CAPTAIN',
  COACH: 'labels.draftMode.COACH',
}

export const DRAFT_STATUSES = ['SETUP', 'LIVE', 'COMPLETED', 'FINALIZED'] as const
export const DRAFT_STATUS_LABEL_KEYS = {
  SETUP: 'labels.draftStatus.SETUP',
  LIVE: 'labels.draftStatus.LIVE',
  COMPLETED: 'labels.draftStatus.COMPLETED',
  FINALIZED: 'labels.draftStatus.FINALIZED',
}
export const DRAFT_STATUS_KIND = {
  SETUP: 'neutral',
  LIVE: 'live',
  COMPLETED: 'warning',
  FINALIZED: 'success',
} as const

export const DRAFT_ORDER_SORTS = [
  'RANK_ASC',
  'RANK_DESC',
  'BWS_ASC',
  'BWS_DESC',
  'QUALIFIER_SEED_ASC',
  'QUALIFIER_SEED_DESC',
  'REGISTERED_ASC',
  'RANDOM',
] as const
export const DRAFT_ORDER_SORT_LABEL_KEYS = {
  RANK_ASC: 'labels.draftOrderSort.RANK_ASC',
  RANK_DESC: 'labels.draftOrderSort.RANK_DESC',
  BWS_ASC: 'labels.draftOrderSort.BWS_ASC',
  BWS_DESC: 'labels.draftOrderSort.BWS_DESC',
  QUALIFIER_SEED_ASC: 'labels.draftOrderSort.QUALIFIER_SEED_ASC',
  QUALIFIER_SEED_DESC: 'labels.draftOrderSort.QUALIFIER_SEED_DESC',
  REGISTERED_ASC: 'labels.draftOrderSort.REGISTERED_ASC',
  RANDOM: 'labels.draftOrderSort.RANDOM',
}

export const TOURNAMENT_STATUSES = ['DRAFT', 'REGISTRATION', 'QUALIFIERS', 'BRACKET', 'COMPLETED', 'ARCHIVED'] as const
export const TOURNAMENT_STATUS_LABEL_KEYS = {
  DRAFT: 'labels.tournamentStatus.DRAFT',
  REGISTRATION: 'labels.tournamentStatus.REGISTRATION',
  QUALIFIERS: 'labels.tournamentStatus.QUALIFIERS',
  BRACKET: 'labels.tournamentStatus.BRACKET',
  COMPLETED: 'labels.tournamentStatus.COMPLETED',
  ARCHIVED: 'labels.tournamentStatus.ARCHIVED',
}
export const TOURNAMENT_STATUS_KIND = {
  DRAFT: 'muted',
  REGISTRATION: 'accent',
  QUALIFIERS: 'accent',
  BRACKET: 'accent',
  COMPLETED: 'success',
  ARCHIVED: 'muted',
} as const

export const SEEDING_METHODS = ['Z_SCORE', 'AVG_RANK', 'TOTAL_SCORE'] as const
export const SEEDING_METHOD_LABEL_KEYS = {
  Z_SCORE: 'labels.seedingMethod.Z_SCORE',
  AVG_RANK: 'labels.seedingMethod.AVG_RANK',
  TOTAL_SCORE: 'labels.seedingMethod.TOTAL_SCORE',
}
export const SEEDING_METHOD_SHORT = { Z_SCORE: 'Z-SCORE', AVG_RANK: 'AVG RANK', TOTAL_SCORE: 'TOTAL' }

export const PRELIM_FORMATS = ['NONE', 'GROUP_STAGE', 'SWISS'] as const
export const PRELIM_FORMAT_LABEL_KEYS = {
  NONE: 'labels.prelimFormat.NONE',
  GROUP_STAGE: 'labels.prelimFormat.GROUP_STAGE',
  SWISS: 'labels.prelimFormat.SWISS',
}

export const DUAL_MAPPOOL_MODES = ['NONE', 'SLOT_PARITY', 'ROUND_SPLIT'] as const
export const DUAL_MAPPOOL_MODE_LABEL_KEYS = {
  NONE: 'labels.dualMappoolMode.NONE',
  SLOT_PARITY: 'labels.dualMappoolMode.SLOT_PARITY',
  ROUND_SPLIT: 'labels.dualMappoolMode.ROUND_SPLIT',
}

export const SWISS_MODES = ['WIN_LOSS_BUCKET', 'FIXED_ROUNDS'] as const
export const SWISS_MODE_LABEL_KEYS = {
  WIN_LOSS_BUCKET: 'labels.swissMode.WIN_LOSS_BUCKET',
  FIXED_ROUNDS: 'labels.swissMode.FIXED_ROUNDS',
}

export const SWISS_STATUS_LABEL_KEYS = {
  ADVANCED: 'labels.swissStatus.ADVANCED',
  ACTIVE: 'labels.swissStatus.ACTIVE',
  ELIMINATED: 'labels.swissStatus.ELIMINATED',
}
export const SWISS_STATUS_KIND = {
  ADVANCED: 'success',
  ACTIVE: 'accent',
  ELIMINATED: 'danger',
} as const

export const PRELIM_STATUS_KIND = {
  SETUP: 'neutral',
  LIVE: 'live',
  COMPLETED: 'success',
} as const

export const QUAL_ZONE_LABEL_KEYS = {
  WB: 'labels.qualZone.WB',
  LB: 'labels.qualZone.LB',
  OUT: 'labels.qualZone.OUT',
}
export const QUAL_ZONE_KIND = {
  WB: 'signal',
  LB: 'accent',
  OUT: 'muted',
} as const

export const BRACKET_TYPES = ['SINGLE_ELIMINATION', 'DOUBLE_ELIMINATION', 'SPLIT_DOUBLE_ELIMINATION'] as const
export const BRACKET_TYPE_LABEL_KEYS = {
  SINGLE_ELIMINATION: 'labels.bracketType.SINGLE_ELIMINATION',
  DOUBLE_ELIMINATION: 'labels.bracketType.DOUBLE_ELIMINATION',
  SPLIT_DOUBLE_ELIMINATION: 'labels.bracketType.SPLIT_DOUBLE_ELIMINATION',
}

export const STAFF_ROLES = ['HOST', 'ADMIN', 'MAPPOOLER', 'REFEREE', 'STREAMER', 'COMMENTATOR'] as const
export const STAFF_ROLE_LABEL_KEYS = {
  HOST: 'labels.role.HOST',
  ADMIN: 'labels.role.ADMIN',
  MAPPOOLER: 'labels.role.MAPPOOLER',
  REFEREE: 'labels.role.REFEREE',
  STREAMER: 'labels.role.STREAMER',
  COMMENTATOR: 'labels.role.COMMENTATOR',
}

export const REGISTRATION_STATUS_LABEL_KEYS = {
  PENDING: 'labels.registrationStatus.PENDING',
  APPROVED: 'labels.registrationStatus.APPROVED',
  WAITLISTED: 'labels.registrationStatus.WAITLISTED',
  REJECTED: 'labels.registrationStatus.REJECTED',
  WITHDRAWN: 'labels.registrationStatus.WITHDRAWN',
}
export const REGISTRATION_STATUS_KIND = {
  PENDING: 'warning',
  APPROVED: 'success',
  WAITLISTED: 'warning',
  REJECTED: 'danger',
  WITHDRAWN: 'muted',
} as const

export const TEAM_STATUS_LABEL_KEYS = {
  DRAFT: 'labels.teamStatus.DRAFT',
  PENDING: 'labels.teamStatus.PENDING',
  APPROVED: 'labels.teamStatus.APPROVED',
  WAITLISTED: 'labels.teamStatus.WAITLISTED',
  REJECTED: 'labels.teamStatus.REJECTED',
  WITHDRAWN: 'labels.teamStatus.WITHDRAWN',
}
export const TEAM_STATUS_KIND = {
  DRAFT: 'muted',
  PENDING: 'warning',
  APPROVED: 'success',
  WAITLISTED: 'warning',
  REJECTED: 'danger',
  WITHDRAWN: 'muted',
} as const

export const JOIN_REQUEST_STATUS_LABEL_KEYS = {
  PENDING: 'labels.joinRequestStatus.PENDING',
  APPROVED: 'labels.joinRequestStatus.APPROVED',
  REJECTED: 'labels.joinRequestStatus.REJECTED',
  CANCELLED: 'labels.joinRequestStatus.CANCELLED',
}
export const JOIN_REQUEST_STATUS_KIND = {
  PENDING: 'warning',
  APPROVED: 'success',
  REJECTED: 'danger',
  CANCELLED: 'muted',
} as const

export const STAGE_TYPES = ['QUALIFIERS', 'GROUP_1', 'GROUP_2', 'SWISS_1', 'SWISS_2', 'RO256', 'RO128', 'RO64', 'RO32', 'RO16', 'QF', 'SF', 'FINALS', 'GF'] as const
export const STAGE_TYPE_LABEL_KEYS = {
  QUALIFIERS: 'labels.stageType.QUALIFIERS',
  GROUP_1: 'labels.stageType.GROUP_1',
  GROUP_2: 'labels.stageType.GROUP_2',
  SWISS_1: 'labels.stageType.SWISS_1',
  SWISS_2: 'labels.stageType.SWISS_2',
  RO256: 'labels.stageType.RO256',
  RO128: 'labels.stageType.RO128',
  RO64: 'labels.stageType.RO64',
  RO32: 'labels.stageType.RO32',
  RO16: 'labels.stageType.RO16',
  QF: 'labels.stageType.QF',
  SF: 'labels.stageType.SF',
  FINALS: 'labels.stageType.FINALS',
  GF: 'labels.stageType.GF',
}

export const SLOT_CATEGORIES = ['NM', 'HD', 'HR', 'DT', 'FM', 'TB'] as const
export const SLOT_NAMES: Record<string, string> = {
  NM: 'NoMod',
  HD: 'Hidden',
  HR: 'Hard Rock',
  DT: 'Double Time',
  FM: 'FreeMod',
  TB: 'Tiebreaker',
}
export const SLOT_NAME_LOCAL_KEYS = {
  NM: 'labels.slotName.NM',
  HD: 'labels.slotName.HD',
  HR: 'labels.slotName.HR',
  DT: 'labels.slotName.DT',
  FM: 'labels.slotName.FM',
  TB: 'labels.slotName.TB',
}

export const QUALIFIER_SESSION_STATUS_LABEL_KEYS = {
  SCHEDULED: 'labels.sessionStatus.SCHEDULED',
  LIVE: 'labels.sessionStatus.LIVE',
  COMPLETED: 'labels.sessionStatus.COMPLETED',
  VOID: 'labels.sessionStatus.VOID',
}
export const QUALIFIER_SESSION_STATUS_KIND = {
  SCHEDULED: 'neutral',
  LIVE: 'live',
  COMPLETED: 'success',
  VOID: 'muted',
} as const

export const BRACKET_SECTIONS = ['GROUP', 'SWISS', 'WINNERS', 'LOSERS', 'GRAND_FINAL', 'GRAND_FINAL_RESET'] as const
export const BRACKET_SECTION_LABEL_KEYS = {
  GROUP: 'labels.bracketSection.GROUP',
  SWISS: 'labels.bracketSection.SWISS',
  WINNERS: 'labels.bracketSection.WINNERS',
  LOSERS: 'labels.bracketSection.LOSERS',
  GRAND_FINAL: 'labels.bracketSection.GRAND_FINAL',
  GRAND_FINAL_RESET: 'labels.bracketSection.GRAND_FINAL_RESET',
}

export const MATCH_STATUS_LABEL_KEYS = {
  SCHEDULED: 'labels.matchStatus.SCHEDULED',
  LIVE: 'labels.matchStatus.LIVE',
  COMPLETED: 'labels.matchStatus.COMPLETED',
  FORFEIT: 'labels.matchStatus.FORFEIT',
}
export const MATCH_STATUS_KIND = {
  SCHEDULED: 'neutral',
  LIVE: 'live',
  COMPLETED: 'success',
  FORFEIT: 'danger',
} as const

export const GAME_STATUS_LABEL_KEYS = {
  ACTIVE: 'labels.gameStatus.ACTIVE',
  WARMUP: 'labels.gameStatus.WARMUP',
  REPLAYED: 'labels.gameStatus.REPLAYED',
  DISCONNECT_REVIEW: 'labels.gameStatus.DISCONNECT_REVIEW',
  VOID: 'labels.gameStatus.VOID',
}
export const GAME_STATUS_KIND = {
  ACTIVE: 'success',
  WARMUP: 'neutral',
  REPLAYED: 'muted',
  DISCONNECT_REVIEW: 'warning',
  VOID: 'muted',
} as const

export const BAN_PICK_PHASE_LABEL_KEYS = {
  BAN: 'labels.banPickPhase.BAN',
  PICK: 'labels.banPickPhase.PICK',
}

export const ROLE_LABEL_KEYS = {
  ...STAFF_ROLE_LABEL_KEYS,
  COACH: 'labels.role.COACH',
  PLAYER: 'labels.role.PLAYER',
  SUPER_ADMIN: 'labels.role.SUPER_ADMIN',
}

type LabelKey = string | number | null | undefined
type Translate = (key: string) => string
type SlotOrder = { category: SlotCategory; orderIndex?: number | null }

export function labelOf(map: Record<string, string> | null, key: LabelKey, fallback = '—', tFn: Translate = t) {
  if (key === null || key === undefined || key === '') return fallback
  const entry = map ? map[key] : undefined
  if (entry === undefined) return String(key)
  if (typeof entry === 'string' && entry.startsWith('labels.')) return tFn(entry)
  return entry
}

export const formatLabel = (key: LabelKey, tFn: Translate = t) => labelOf(FORMAT_LABEL_KEYS, key, '—', tFn)
export const formatShortLabel = (key: LabelKey, tFn: Translate = t) => labelOf(FORMAT_SHORT_KEYS, key, '', tFn)
export const draftTimingLabel = (key: LabelKey, tFn: Translate = t) => labelOf(DRAFT_TIMING_LABEL_KEYS, key, '—', tFn)
export const draftModeLabel = (key: LabelKey, tFn: Translate = t) => labelOf(DRAFT_MODE_LABEL_KEYS, key, '—', tFn)
export const draftStatusLabel = (key: LabelKey, tFn: Translate = t) => labelOf(DRAFT_STATUS_LABEL_KEYS, key, '—', tFn)
export const draftOrderSortLabel = (key: LabelKey, tFn: Translate = t) => labelOf(DRAFT_ORDER_SORT_LABEL_KEYS, key, '—', tFn)
export const tournamentStatusLabel = (key: LabelKey, tFn: Translate = t) => labelOf(TOURNAMENT_STATUS_LABEL_KEYS, key, '—', tFn)
export const seedingMethodLabel = (key: LabelKey, tFn: Translate = t) => labelOf(SEEDING_METHOD_LABEL_KEYS, key, '—', tFn)
export const bracketTypeLabel = (key: LabelKey, tFn: Translate = t) => labelOf(BRACKET_TYPE_LABEL_KEYS, key, '—', tFn)
export const prelimFormatLabel = (key: LabelKey, tFn: Translate = t) => labelOf(PRELIM_FORMAT_LABEL_KEYS, key, '—', tFn)
export const dualMappoolModeLabel = (key: LabelKey, tFn: Translate = t) => labelOf(DUAL_MAPPOOL_MODE_LABEL_KEYS, key, '—', tFn)
export const swissModeLabel = (key: LabelKey, tFn: Translate = t) => labelOf(SWISS_MODE_LABEL_KEYS, key, '—', tFn)
export const swissStatusLabel = (key: LabelKey, tFn: Translate = t) => labelOf(SWISS_STATUS_LABEL_KEYS, key, '—', tFn)
export const qualZoneLabel = (key: LabelKey, tFn: Translate = t) => labelOf(QUAL_ZONE_LABEL_KEYS, key, '—', tFn)
export const staffRoleLabel = (key: LabelKey, tFn: Translate = t) => labelOf(STAFF_ROLE_LABEL_KEYS, key, '—', tFn)
export const roleLabel = (key: LabelKey, tFn: Translate = t) => labelOf(ROLE_LABEL_KEYS, key, '—', tFn)
export const registrationStatusLabel = (key: LabelKey, tFn: Translate = t) => labelOf(REGISTRATION_STATUS_LABEL_KEYS, key, '—', tFn)
export const teamStatusLabel = (key: LabelKey, tFn: Translate = t) => labelOf(TEAM_STATUS_LABEL_KEYS, key, '—', tFn)
export const joinRequestStatusLabel = (key: LabelKey, tFn: Translate = t) => labelOf(JOIN_REQUEST_STATUS_LABEL_KEYS, key, '—', tFn)
export const stageTypeLabel = (key: LabelKey, tFn: Translate = t) => labelOf(STAGE_TYPE_LABEL_KEYS, key, '—', tFn)
export const slotNameLocal = (key: LabelKey, tFn: Translate = t) => labelOf(SLOT_NAME_LOCAL_KEYS, key, '', tFn)
export const qualifierSessionStatusLabel = (key: LabelKey, tFn: Translate = t) => labelOf(QUALIFIER_SESSION_STATUS_LABEL_KEYS, key, '—', tFn)
export const bracketSectionLabel = (key: LabelKey, tFn: Translate = t) => labelOf(BRACKET_SECTION_LABEL_KEYS, key, '—', tFn)
export const matchStatusLabel = (key: LabelKey, tFn: Translate = t) => labelOf(MATCH_STATUS_LABEL_KEYS, key, '—', tFn)
export const gameStatusLabel = (key: LabelKey, tFn: Translate = t) => labelOf(GAME_STATUS_LABEL_KEYS, key, '—', tFn)
export const banPickPhaseLabel = (key: LabelKey, tFn: Translate = t) => labelOf(BAN_PICK_PHASE_LABEL_KEYS, key, '—', tFn)

/** Builds the canonical slot label: TB, or category + orderIndex (e.g. NM1). */
export function slotLabel(category: string | null | undefined, orderIndex?: number | null) {
  if (!category) return '—'
  if (category === 'TB') return 'TB'
  return orderIndex === null || orderIndex === undefined ? category : `${category}${orderIndex}`
}

/** Extract the slot category from a server generated label like 'HR2' or 'TB'. */
export function categoryFromLabel(label: unknown): SlotCategory | null {
  if (!label || typeof label !== 'string') return null
  const m = /^(NM|HD|HR|DT|FM|TB)/.exec(label.toUpperCase())
  return m ? m[1] as SlotCategory : null
}

/** Sort slots: NM → HD → HR → DT → FM → TB then orderIndex. */
export function sortSlots<T extends SlotOrder>(slots: readonly T[] = []) {
  const order = (c: SlotCategory) => {
    const i = SLOT_CATEGORIES.indexOf(c)
    return i === -1 ? 99 : i
  }
  return [...slots].sort((a, b) => {
    const byCat = order(a.category) - order(b.category)
    if (byCat !== 0) return byCat
    return (a.orderIndex ?? 0) - (b.orderIndex ?? 0)
  })
}

/** Group slots into [{category, name, slots:[]}] in canonical category order. */
export function groupSlotsByCategory<T extends SlotOrder>(slots: readonly T[] = []) {
  const sorted = sortSlots(slots)
  const groups: { category: SlotCategory; name: string; slots: T[] }[] = []
  for (const slot of sorted) {
    const cat = slot.category || 'NM'
    let group = groups.find((g) => g.category === cat)
    if (!group) {
      group = { category: cat, name: SLOT_NAMES[cat] || cat, slots: [] }
      groups.push(group)
    }
    group.slots.push(slot)
  }
  return groups
}

/** Side identification for match entrants (never colour alone). */
export function entrantSide(side: number) {
  return side === 1
    ? { side: 1, letter: 'A', label: 'SIDE A', color: 'var(--side-a)', ink: 'var(--side-a-ink)' }
    : { side: 2, letter: 'B', label: 'SIDE B', color: 'var(--side-b)', ink: 'var(--side-b-ink)' }
}

export const OSU_MATCH_URL = (mpLink: LabelKey) => {
  if (!mpLink) return null
  const raw = String(mpLink).trim()
  if (/^\d+$/.test(raw)) return `https://osu.ppy.sh/community/matches/${raw}`
  if (/^https:\/\/(osu\.ppy\.sh|osu\.ppy\.sh\/community\/matches)\//i.test(raw)) return raw
  if (/^https?:\/\//i.test(raw)) return raw
  return null
}

export const OSU_BEATMAP_URL = (beatmapId: LabelKey) =>
  beatmapId ? `https://osu.ppy.sh/beatmaps/${encodeURIComponent(String(beatmapId))}` : null

export const OSU_USER_URL = (osuUserId: LabelKey) =>
  osuUserId ? `https://osu.ppy.sh/users/${encodeURIComponent(String(osuUserId))}` : null

export const BR_SCORING_FORMULAS = ['MP5_2025', 'MP5_2026'] as const
export const BR_SCORING_FORMULA_KEYS = {
  MP5_2025: 'labels.brFormula.MP5_2025',
  MP5_2026: 'labels.brFormula.MP5_2026',
}
export const BR_FLOW_PRESETS = ['CLASSIC_2025', 'SUMMER_2026'] as const
export const BR_FLOW_PRESET_KEYS = {
  CLASSIC_2025: 'labels.brPreset.CLASSIC_2025',
  SUMMER_2026: 'labels.brPreset.SUMMER_2026',
}
export const BR_ROOM_STATUS_KIND = {
  SETUP: 'neutral',
  LIVE: 'live',
  COMPLETED: 'success',
} as const
export const BR_PLAYER_STATUS_KIND = {
  ALIVE: 'accent',
  ELIMINATED: 'danger',
  NO_SHOW: 'muted',
  WINNER: 'success',
} as const
export const BR_GAME_STATUS_KIND = {
  PENDING: 'warning',
  COMPLETED: 'success',
  VOID: 'muted',
} as const
export const brFormulaLabel = (key: LabelKey, tFn: Translate = t) => labelOf(BR_SCORING_FORMULA_KEYS, key, '—', tFn)
export const brPresetLabel = (key: LabelKey, tFn: Translate = t) => labelOf(BR_FLOW_PRESET_KEYS, key, '—', tFn)
export const brRoomStatusLabel = (key: LabelKey, tFn: Translate = t) => (key ? tFn(`labels.brRoomStatus.${key}`) : '—')
export const brPlayerStatusLabel = (key: LabelKey, tFn: Translate = t) => (key ? tFn(`labels.brPlayerStatus.${key}`) : '—')
export const brGameStatusLabel = (key: LabelKey, tFn: Translate = t) => (key ? tFn(`labels.brGameStatus.${key}`) : '—')

export const ICPC_STATUSES = ['SETUP', 'LIVE', 'COMPLETED'] as const
export const ICPC_STATUS_LABEL_KEYS = {
  SETUP: 'labels.icpcStatus.SETUP',
  LIVE: 'labels.icpcStatus.LIVE',
  COMPLETED: 'labels.icpcStatus.COMPLETED',
}
export const ICPC_STATUS_KIND = {
  SETUP: 'neutral',
  LIVE: 'live',
  COMPLETED: 'success',
} as const

export const ICPC_CELL_STATUS_LABEL_KEYS = {
  FIRST_BLOOD: 'labels.icpcCellStatus.FIRST_BLOOD',
  SOLVED: 'labels.icpcCellStatus.SOLVED',
  FROZEN_PENDING: 'labels.icpcCellStatus.FROZEN_PENDING',
  PARTIAL: 'labels.icpcCellStatus.PARTIAL',
  ATTEMPTED: 'labels.icpcCellStatus.ATTEMPTED',
  UNATTEMPTED: 'labels.icpcCellStatus.UNATTEMPTED',
}
export const ICPC_CELL_STATUS_KIND = {
  FIRST_BLOOD: 'signal',
  SOLVED: 'success',
  FROZEN_PENDING: 'warning',
  PARTIAL: 'accent',
  ATTEMPTED: 'danger',
  UNATTEMPTED: 'muted',
} as const

export const ICPC_OUTCOME_LABEL_KEYS = {
  PASS: 'labels.icpcOutcome.PASS',
  NEAR_MISS: 'labels.icpcOutcome.NEAR_MISS',
  FAILED_PENALTY: 'labels.icpcOutcome.FAILED_PENALTY',
  REDUNDANT: 'labels.icpcOutcome.REDUNDANT',
  VIOLATION_MULTI_PLAYER: 'labels.icpcOutcome.VIOLATION_MULTI_PLAYER',
  OUT_OF_WINDOW: 'labels.icpcOutcome.OUT_OF_WINDOW',
  VOID: 'labels.icpcOutcome.VOID',
  FROZEN: 'labels.icpcOutcome.FROZEN',
}
export const ICPC_OUTCOME_KIND = {
  PASS: 'success',
  NEAR_MISS: 'neutral',
  FAILED_PENALTY: 'danger',
  REDUNDANT: 'muted',
  VIOLATION_MULTI_PLAYER: 'danger',
  OUT_OF_WINDOW: 'muted',
  VOID: 'muted',
  FROZEN: 'warning',
} as const

export const ICPC_ATTEMPT_STATUS_LABEL_KEYS = {
  VALID: 'labels.icpcAttemptStatus.VALID',
  VIOLATION_MULTI_PLAYER: 'labels.icpcAttemptStatus.VIOLATION_MULTI_PLAYER',
  OUT_OF_WINDOW: 'labels.icpcAttemptStatus.OUT_OF_WINDOW',
  VOID: 'labels.icpcAttemptStatus.VOID',
}
export const ICPC_ATTEMPT_STATUS_KIND = {
  VALID: 'success',
  VIOLATION_MULTI_PLAYER: 'danger',
  OUT_OF_WINDOW: 'warning',
  VOID: 'muted',
} as const

export const icpcStatusLabel = (key: LabelKey, tFn: Translate = t) => labelOf(ICPC_STATUS_LABEL_KEYS, key, '—', tFn)
export const icpcCellStatusLabel = (key: LabelKey, tFn: Translate = t) => labelOf(ICPC_CELL_STATUS_LABEL_KEYS, key, '—', tFn)
export const icpcOutcomeLabel = (key: LabelKey, tFn: Translate = t) => labelOf(ICPC_OUTCOME_LABEL_KEYS, key, '—', tFn)
export const icpcAttemptStatusLabel = (key: LabelKey, tFn: Translate = t) => labelOf(ICPC_ATTEMPT_STATUS_LABEL_KEYS, key, '—', tFn)
