/**
 * Single source of truth for enum constants, i18n label keys, stamp kinds and helper lookups.
 * API/database enum values are never translated.
 */
import { t } from '@/i18n'

export const RULESETS = ['OSU', 'TAIKO', 'CATCH', 'MANIA']
export const RULESET_LABELS = {
  OSU: 'osu!standard',
  TAIKO: 'osu!taiko',
  CATCH: 'osu!catch',
  MANIA: 'osu!mania',
}
export const RULESET_SHORT = { OSU: 'osu!', TAIKO: 'taiko', CATCH: 'catch', MANIA: 'mania' }

export const FORMATS = ['SOLO_1V1', 'TEAM_PREMADE', 'TEAM_DRAFT']
export const FORMAT_LABEL_KEYS = {
  SOLO_1V1: 'labels.format.SOLO_1V1',
  TEAM_PREMADE: 'labels.format.TEAM_PREMADE',
  TEAM_DRAFT: 'labels.format.TEAM_DRAFT',
}
export const FORMAT_SHORT_KEYS = {
  SOLO_1V1: 'labels.formatShort.SOLO_1V1',
  TEAM_PREMADE: 'labels.formatShort.TEAM_PREMADE',
  TEAM_DRAFT: 'labels.formatShort.TEAM_DRAFT',
}

export const DRAFT_TIMINGS = ['BEFORE_QUALIFIERS', 'AFTER_QUALIFIERS']
export const DRAFT_TIMING_LABEL_KEYS = {
  BEFORE_QUALIFIERS: 'labels.draftTiming.BEFORE_QUALIFIERS',
  AFTER_QUALIFIERS: 'labels.draftTiming.AFTER_QUALIFIERS',
}

export const DRAFT_STATUSES = ['SETUP', 'LIVE', 'COMPLETED', 'FINALIZED']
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
}

export const DRAFT_ORDER_SORTS = [
  'RANK_ASC',
  'RANK_DESC',
  'BWS_ASC',
  'BWS_DESC',
  'QUALIFIER_SEED_ASC',
  'QUALIFIER_SEED_DESC',
]
export const DRAFT_ORDER_SORT_LABEL_KEYS = {
  RANK_ASC: 'labels.draftOrderSort.RANK_ASC',
  RANK_DESC: 'labels.draftOrderSort.RANK_DESC',
  BWS_ASC: 'labels.draftOrderSort.BWS_ASC',
  BWS_DESC: 'labels.draftOrderSort.BWS_DESC',
  QUALIFIER_SEED_ASC: 'labels.draftOrderSort.QUALIFIER_SEED_ASC',
  QUALIFIER_SEED_DESC: 'labels.draftOrderSort.QUALIFIER_SEED_DESC',
}

export const TOURNAMENT_STATUSES = ['DRAFT', 'REGISTRATION', 'QUALIFIERS', 'BRACKET', 'COMPLETED', 'ARCHIVED']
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
}

export const SEEDING_METHODS = ['Z_SCORE', 'AVG_RANK', 'TOTAL_SCORE']
export const SEEDING_METHOD_LABEL_KEYS = {
  Z_SCORE: 'labels.seedingMethod.Z_SCORE',
  AVG_RANK: 'labels.seedingMethod.AVG_RANK',
  TOTAL_SCORE: 'labels.seedingMethod.TOTAL_SCORE',
}
export const SEEDING_METHOD_SHORT = { Z_SCORE: 'Z-SCORE', AVG_RANK: 'AVG RANK', TOTAL_SCORE: 'TOTAL' }

export const BRACKET_TYPES = ['SINGLE_ELIMINATION', 'DOUBLE_ELIMINATION']
export const BRACKET_TYPE_LABEL_KEYS = {
  SINGLE_ELIMINATION: 'labels.bracketType.SINGLE_ELIMINATION',
  DOUBLE_ELIMINATION: 'labels.bracketType.DOUBLE_ELIMINATION',
}

export const STAFF_ROLES = ['HOST', 'ADMIN', 'MAPPOOLER', 'REFEREE', 'STREAMER', 'COMMENTATOR']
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
}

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
}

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
}

export const STAGE_TYPES = ['QUALIFIERS', 'RO256', 'RO128', 'RO64', 'RO32', 'RO16', 'QF', 'SF', 'FINALS', 'GF']
export const STAGE_TYPE_LABEL_KEYS = {
  QUALIFIERS: 'labels.stageType.QUALIFIERS',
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

export const SLOT_CATEGORIES = ['NM', 'HD', 'HR', 'DT', 'FM', 'TB']
export const SLOT_NAMES = {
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
}

export const BRACKET_SECTIONS = ['WINNERS', 'LOSERS', 'GRAND_FINAL', 'GRAND_FINAL_RESET']
export const BRACKET_SECTION_LABEL_KEYS = {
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
}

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
}

export const BAN_PICK_PHASE_LABEL_KEYS = {
  BAN: 'labels.banPickPhase.BAN',
  PICK: 'labels.banPickPhase.PICK',
}

export const ROLE_LABEL_KEYS = {
  ...STAFF_ROLE_LABEL_KEYS,
  PLAYER: 'labels.role.PLAYER',
  SUPER_ADMIN: 'labels.role.SUPER_ADMIN',
}

export function labelOf(map, key, fallback = '—', tFn = t) {
  if (key === null || key === undefined || key === '') return fallback
  const entry = map ? map[key] : undefined
  if (entry === undefined) return String(key)
  if (typeof entry === 'string' && entry.startsWith('labels.')) return tFn(entry)
  return entry
}

export const formatLabel = (key, tFn = t) => labelOf(FORMAT_LABEL_KEYS, key, '—', tFn)
export const formatShortLabel = (key, tFn = t) => labelOf(FORMAT_SHORT_KEYS, key, '', tFn)
export const draftTimingLabel = (key, tFn = t) => labelOf(DRAFT_TIMING_LABEL_KEYS, key, '—', tFn)
export const draftStatusLabel = (key, tFn = t) => labelOf(DRAFT_STATUS_LABEL_KEYS, key, '—', tFn)
export const draftOrderSortLabel = (key, tFn = t) => labelOf(DRAFT_ORDER_SORT_LABEL_KEYS, key, '—', tFn)
export const tournamentStatusLabel = (key, tFn = t) => labelOf(TOURNAMENT_STATUS_LABEL_KEYS, key, '—', tFn)
export const seedingMethodLabel = (key, tFn = t) => labelOf(SEEDING_METHOD_LABEL_KEYS, key, '—', tFn)
export const bracketTypeLabel = (key, tFn = t) => labelOf(BRACKET_TYPE_LABEL_KEYS, key, '—', tFn)
export const staffRoleLabel = (key, tFn = t) => labelOf(STAFF_ROLE_LABEL_KEYS, key, '—', tFn)
export const roleLabel = (key, tFn = t) => labelOf(ROLE_LABEL_KEYS, key, '—', tFn)
export const registrationStatusLabel = (key, tFn = t) => labelOf(REGISTRATION_STATUS_LABEL_KEYS, key, '—', tFn)
export const teamStatusLabel = (key, tFn = t) => labelOf(TEAM_STATUS_LABEL_KEYS, key, '—', tFn)
export const joinRequestStatusLabel = (key, tFn = t) => labelOf(JOIN_REQUEST_STATUS_LABEL_KEYS, key, '—', tFn)
export const stageTypeLabel = (key, tFn = t) => labelOf(STAGE_TYPE_LABEL_KEYS, key, '—', tFn)
export const slotNameLocal = (key, tFn = t) => labelOf(SLOT_NAME_LOCAL_KEYS, key, '', tFn)
export const qualifierSessionStatusLabel = (key, tFn = t) => labelOf(QUALIFIER_SESSION_STATUS_LABEL_KEYS, key, '—', tFn)
export const bracketSectionLabel = (key, tFn = t) => labelOf(BRACKET_SECTION_LABEL_KEYS, key, '—', tFn)
export const matchStatusLabel = (key, tFn = t) => labelOf(MATCH_STATUS_LABEL_KEYS, key, '—', tFn)
export const gameStatusLabel = (key, tFn = t) => labelOf(GAME_STATUS_LABEL_KEYS, key, '—', tFn)
export const banPickPhaseLabel = (key, tFn = t) => labelOf(BAN_PICK_PHASE_LABEL_KEYS, key, '—', tFn)

/** Builds the canonical slot label: TB, or category + orderIndex (e.g. NM1). */
export function slotLabel(category, orderIndex) {
  if (!category) return '—'
  if (category === 'TB') return 'TB'
  return orderIndex === null || orderIndex === undefined ? category : `${category}${orderIndex}`
}

/** Extract the slot category from a server generated label like 'HR2' or 'TB'. */
export function categoryFromLabel(label) {
  if (!label || typeof label !== 'string') return null
  const m = /^(NM|HD|HR|DT|FM|TB)/.exec(label.toUpperCase())
  return m ? m[1] : null
}

/** Sort slots: NM → HD → HR → DT → FM → TB then orderIndex. */
export function sortSlots(slots = []) {
  const order = (c) => {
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
export function groupSlotsByCategory(slots = []) {
  const sorted = sortSlots(slots)
  const groups = []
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
export function entrantSide(side) {
  return side === 1
    ? { side: 1, letter: 'A', label: 'SIDE A', color: 'var(--side-a)', ink: 'var(--side-a-ink)' }
    : { side: 2, letter: 'B', label: 'SIDE B', color: 'var(--side-b)', ink: 'var(--side-b-ink)' }
}

export const OSU_MATCH_URL = (mpLink) => {
  if (!mpLink) return null
  const raw = String(mpLink).trim()
  if (/^\d+$/.test(raw)) return `https://osu.ppy.sh/community/matches/${raw}`
  if (/^https:\/\/(osu\.ppy\.sh|osu\.ppy\.sh\/community\/matches)\//i.test(raw)) return raw
  if (/^https?:\/\//i.test(raw)) return raw
  return null
}

export const OSU_BEATMAP_URL = (beatmapId) =>
  beatmapId ? `https://osu.ppy.sh/beatmaps/${encodeURIComponent(beatmapId)}` : null

export const OSU_USER_URL = (osuUserId) =>
  osuUserId ? `https://osu.ppy.sh/users/${encodeURIComponent(osuUserId)}` : null
