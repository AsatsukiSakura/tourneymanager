/**
 * Single source of truth for enum → zh-CN labels, stamp kinds and helper lookups.
 */

export const RULESETS = ['OSU', 'TAIKO', 'CATCH', 'MANIA']
export const RULESET_LABELS = {
  OSU: 'osu!standard',
  TAIKO: 'osu!taiko',
  CATCH: 'osu!catch',
  MANIA: 'osu!mania',
}
export const RULESET_SHORT = { OSU: 'osu!', TAIKO: 'taiko', CATCH: 'catch', MANIA: 'mania' }

export const FORMATS = ['SOLO_1V1', 'TEAM_PREMADE', 'TEAM_DRAFT']
export const FORMAT_LABELS = {
  SOLO_1V1: '1v1 个人赛',
  TEAM_PREMADE: '战队赛 · 自由组队',
  TEAM_DRAFT: '战队赛 · 选秀',
}
export const FORMAT_SHORT = { SOLO_1V1: '个人赛', TEAM_PREMADE: '战队赛', TEAM_DRAFT: '选秀赛' }

export const TOURNAMENT_STATUSES = ['DRAFT', 'REGISTRATION', 'QUALIFIERS', 'BRACKET', 'COMPLETED', 'ARCHIVED']
export const TOURNAMENT_STATUS_LABELS = {
  DRAFT: '草稿',
  REGISTRATION: '报名中',
  QUALIFIERS: '资格赛',
  BRACKET: '对阵中',
  COMPLETED: '已结束',
  ARCHIVED: '已归档',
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
export const SEEDING_METHOD_LABELS = {
  Z_SCORE: 'Z-Score 标准分',
  AVG_RANK: '平均排名',
  TOTAL_SCORE: '总分',
}
export const SEEDING_METHOD_SHORT = { Z_SCORE: 'Z-SCORE', AVG_RANK: 'AVG RANK', TOTAL_SCORE: 'TOTAL' }

export const BRACKET_TYPES = ['SINGLE_ELIMINATION', 'DOUBLE_ELIMINATION']
export const BRACKET_TYPE_LABELS = {
  SINGLE_ELIMINATION: '单败淘汰',
  DOUBLE_ELIMINATION: '双败淘汰',
}

export const STAFF_ROLES = ['HOST', 'ADMIN', 'MAPPOOLER', 'REFEREE', 'STREAMER', 'COMMENTATOR']
export const STAFF_ROLE_LABELS = {
  HOST: '主办',
  ADMIN: '管理员',
  MAPPOOLER: '图池负责人',
  REFEREE: '裁判',
  STREAMER: '直播',
  COMMENTATOR: '解说',
}

export const REGISTRATION_STATUS_LABELS = {
  PENDING: '待审核',
  APPROVED: '已通过',
  WAITLISTED: '候补',
  REJECTED: '未通过',
  WITHDRAWN: '已撤回',
}
export const REGISTRATION_STATUS_KIND = {
  PENDING: 'warning',
  APPROVED: 'success',
  WAITLISTED: 'warning',
  REJECTED: 'danger',
  WITHDRAWN: 'muted',
}

export const TEAM_STATUS_LABELS = {
  DRAFT: '草稿',
  PENDING: '待审核',
  APPROVED: '已通过',
  WAITLISTED: '候补',
  REJECTED: '未通过',
  WITHDRAWN: '已退出',
}
export const TEAM_STATUS_KIND = {
  DRAFT: 'muted',
  PENDING: 'warning',
  APPROVED: 'success',
  WAITLISTED: 'warning',
  REJECTED: 'danger',
  WITHDRAWN: 'muted',
}

export const STAGE_TYPES = ['QUALIFIERS', 'RO256', 'RO128', 'RO64', 'RO32', 'RO16', 'QF', 'SF', 'FINALS', 'GF']
export const STAGE_TYPE_LABELS = {
  QUALIFIERS: '资格赛',
  RO256: '256 强',
  RO128: '128 强',
  RO64: '64 强',
  RO32: '32 强',
  RO16: '16 强',
  QF: '四分之一决赛',
  SF: '半决赛',
  FINALS: '决赛',
  GF: '总决赛',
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
export const SLOT_NAMES_ZH = {
  NM: '无模组',
  HD: '隐藏',
  HR: '硬摇滚',
  DT: '双倍速',
  FM: '自由模组',
  TB: '决胜图',
}

export const QUALIFIER_SESSION_STATUS_LABELS = {
  SCHEDULED: '未开始',
  LIVE: '进行中',
  COMPLETED: '已完成',
  VOID: '作废',
}
export const QUALIFIER_SESSION_STATUS_KIND = {
  SCHEDULED: 'neutral',
  LIVE: 'live',
  COMPLETED: 'success',
  VOID: 'muted',
}

export const BRACKET_SECTIONS = ['WINNERS', 'LOSERS', 'GRAND_FINAL', 'GRAND_FINAL_RESET']
export const BRACKET_SECTION_LABELS = {
  WINNERS: '胜者组',
  LOSERS: '败者组',
  GRAND_FINAL: '总决赛',
  GRAND_FINAL_RESET: '总决赛重置赛',
}

export const MATCH_STATUS_LABELS = {
  SCHEDULED: '未开始',
  LIVE: '进行中',
  COMPLETED: '已结束',
  FORFEIT: '弃权',
}
export const MATCH_STATUS_KIND = {
  SCHEDULED: 'neutral',
  LIVE: 'live',
  COMPLETED: 'success',
  FORFEIT: 'danger',
}

export const GAME_STATUS_LABELS = {
  ACTIVE: '计入',
  WARMUP: '暖场 · 不计入',
  REPLAYED: '重开 · 原局不计入',
  DISCONNECT_REVIEW: '掉线复核',
  VOID: '作废 · 不计入',
}
export const GAME_STATUS_KIND = {
  ACTIVE: 'success',
  WARMUP: 'neutral',
  REPLAYED: 'muted',
  DISCONNECT_REVIEW: 'warning',
  VOID: 'muted',
}

export const BAN_PICK_PHASE_LABELS = { BAN: '禁用', PICK: '选用' }

export const ROLE_LABELS = {
  ...STAFF_ROLE_LABELS,
  PLAYER: '选手',
  SUPER_ADMIN: '超级管理员',
}

export function labelOf(map, key, fallback = '—') {
  if (key === null || key === undefined || key === '') return fallback
  return map[key] ?? String(key)
}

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
