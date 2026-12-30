import type { IcpcProblemView } from '@/api/types'

/**
 * Default 13-color balloon palette matching backend IcpcService.BALLOON_PALETTE.
 * Used as data for el-color-picker predefine and batch defaults (never in <style>).
 */
export const BALLOON_PALETTE: readonly string[] = [
  '#EF4444',
  '#F97316',
  '#F59E0B',
  '#EAB308',
  '#84CC16',
  '#22C55E',
  '#10B981',
  '#14B8A6',
  '#06B6D4',
  '#3B82F6',
  '#6366F1',
  '#8B5CF6',
  '#EC4899',
]

export const MOD_SPEC_OPTIONS = ['NM', 'HD', 'HR', 'DT', 'FM', 'FREEMOD'] as const
export const MAP_STATUS_OPTIONS = ['RANKED', 'LOVED', 'APPROVED', 'QUALIFIED', 'GRAVEYARD'] as const

const HEX_COLOR_RE = /^#[0-9A-Fa-f]{6}$/

/** Extract SlotTicket category from a problem modSpec string. */
export function modCategory(modSpec: string | null | undefined): string {
  const s = (modSpec || 'NM').toUpperCase().trim()
  if (s.includes('FREEMOD')) return 'FM'
  const m = /(NM|HD|HR|DT|FM|TB)/.exec(s)
  return m ? m[1] : 'NM'
}

/** Compact modSpec label (max 4 chars) for SlotTicket. */
export function modTicketLabel(modSpec: string | null | undefined): string {
  const s = (modSpec || 'NM').toUpperCase().trim()
  if (s === 'FREEMOD') return 'FM'
  return s.length > 4 ? s.slice(0, 4) : s || 'NM'
}

/** Parse a beatmap ID from raw digits or osu! beatmap URLs. */
export function parseBeatmapId(raw: string | number | null | undefined): number | null {
  if (raw === null || raw === undefined) return null
  const s = String(raw).trim()
  if (!s) return null
  if (/^\d+$/.test(s)) {
    const n = Number(s)
    return Number.isSafeInteger(n) && n > 0 ? n : null
  }
  // Matches /b/12345, /beatmaps/12345, #osu/12345, #taiko/12345, #fruits/12345, #mania/12345
  const m = /(?:\/b\/|\/beatmaps\/|#[a-z]+\/)(\d+)/i.exec(s)
  if (m) {
    const n = Number(m[1])
    return Number.isSafeInteger(n) && n > 0 ? n : null
  }
  return null
}

/** Compute next free single-letter code A–Z given existing problems. */
export function nextProblemCode(existing: readonly Pick<IcpcProblemView, 'code'>[]): string {
  const used = new Set(existing.map((p) => p.code.toUpperCase()))
  for (let i = 0; i < 26; i++) {
    const letter = String.fromCharCode(65 + i)
    if (!used.has(letter)) return letter
  }
  return `P${existing.length + 1}`
}

/** Compute next free sortOrder (1–26) given existing problems. */
export function nextSortOrder(existing: readonly Pick<IcpcProblemView, 'sortOrder'>[]): number {
  const used = new Set(existing.map((p) => p.sortOrder))
  for (let i = 1; i <= 26; i++) {
    if (!used.has(i)) return i
  }
  return Math.min(26, existing.length + 1)
}

/** Pick default balloon color by 1-based sortOrder. */
export function defaultBalloonForOrder(sortOrder: number): string {
  const idx = Math.max(0, sortOrder - 1) % BALLOON_PALETTE.length
  return BALLOON_PALETTE[idx]
}

export interface ParsedBatchRow {
  lineNumber: number
  raw: string
  code: string
  sortOrder: number
  beatmapId: number | null
  modSpec: string
  balloonColor: string
  errorKey: string | null
}

/**
 * Parse lines of `beatmapId [MOD] [#RRGGBB]` for batch problem creation.
 * Assigns next available letters and sortOrders automatically.
 */
export function parseBatchProblemLines(
  text: string,
  existing: readonly Pick<IcpcProblemView, 'code' | 'sortOrder' | 'beatmapId'>[],
): ParsedBatchRow[] {
  const lines = text.split(/\r?\n/)
  const usedCodes = new Set(existing.map((p) => p.code.toUpperCase()))
  const usedOrders = new Set(existing.map((p) => p.sortOrder))
  const usedBeatmaps = new Set(existing.map((p) => p.beatmapId))
  const rows: ParsedBatchRow[] = []

  const allocCode = () => {
    for (let i = 0; i < 26; i++) {
      const ch = String.fromCharCode(65 + i)
      if (!usedCodes.has(ch)) {
        usedCodes.add(ch)
        return ch
      }
    }
    return '?'
  }
  const allocOrder = () => {
    for (let i = 1; i <= 26; i++) {
      if (!usedOrders.has(i)) {
        usedOrders.add(i)
        return i
      }
    }
    return 0
  }

  lines.forEach((rawLine, idx) => {
    const trimmed = rawLine.trim()
    if (!trimmed) return
    const parts = trimmed.split(/[\s,]+/).filter(Boolean)
    const beatmapId = parseBeatmapId(parts[0])
    let modSpec = 'NM'
    let balloonColor = ''
    let errorKey: string | null = null

    for (let i = 1; i < parts.length; i++) {
      const token = parts[i]
      if (token.startsWith('#')) {
        if (HEX_COLOR_RE.test(token)) {
          balloonColor = token.toUpperCase()
        } else {
          errorKey = 'console.icpc.batchErrColor'
        }
      } else if (modSpec === 'NM' && i === 1) {
        modSpec = token.toUpperCase().slice(0, 16)
      } else if (!balloonColor && HEX_COLOR_RE.test(`#${token}`)) {
        balloonColor = `#${token.toUpperCase()}`
      }
    }

    const code = allocCode()
    const sortOrder = allocOrder()
    if (!balloonColor) {
      balloonColor = defaultBalloonForOrder(sortOrder || rows.length + 1)
    }

    if (!beatmapId) {
      errorKey = 'console.icpc.batchErrBeatmap'
    } else if (usedBeatmaps.has(beatmapId)) {
      errorKey = 'console.icpc.batchErrDupBeatmap'
    } else if (sortOrder === 0 || code === '?') {
      errorKey = 'console.icpc.batchErrCapacity'
    } else {
      usedBeatmaps.add(beatmapId)
    }

    rows.push({
      lineNumber: idx + 1,
      raw: trimmed,
      code,
      sortOrder,
      beatmapId,
      modSpec,
      balloonColor,
      errorKey,
    })
  })

  return rows
}

/** Format LocalDateTime 'YYYY-MM-DDTHH:mm:ss' minus N minutes as 'YYYY-MM-DD HH:mm'. */
export function subtractMinutesLocal(iso: string | null | undefined, minutes: number): string | null {
  if (!iso || !Number.isFinite(minutes)) return null
  const m = /^(\d{4})-(\d{2})-(\d{2})[T ](\d{2}):(\d{2})(?::(\d{2}))?/.exec(iso.trim())
  if (!m) return null
  const utcMs = Date.UTC(
    Number(m[1]),
    Number(m[2]) - 1,
    Number(m[3]),
    Number(m[4]),
    Number(m[5]),
    Number(m[6] || '0'),
  )
  const target = new Date(utcMs - Math.round(minutes) * 60_000)
  const pad = (n: number) => String(n).padStart(2, '0')
  return `${target.getUTCFullYear()}-${pad(target.getUTCMonth() + 1)}-${pad(target.getUTCDate())} ${pad(
    target.getUTCHours(),
  )}:${pad(target.getUTCMinutes())}`
}

/** Add N minutes to a LocalDateTime string, returning 'YYYY-MM-DDTHH:mm:ss'. */
export function addMinutesLocal(iso: string | null | undefined, minutes: number): string | null {
  if (!iso || !Number.isFinite(minutes)) return null
  const m = /^(\d{4})-(\d{2})-(\d{2})[T ](\d{2}):(\d{2})(?::(\d{2}))?/.exec(iso.trim())
  if (!m) return null
  const utcMs = Date.UTC(
    Number(m[1]),
    Number(m[2]) - 1,
    Number(m[3]),
    Number(m[4]),
    Number(m[5]),
    Number(m[6] || '0'),
  )
  const target = new Date(utcMs + Math.round(minutes) * 60_000)
  const pad = (n: number) => String(n).padStart(2, '0')
  return `${target.getUTCFullYear()}-${pad(target.getUTCMonth() + 1)}-${pad(target.getUTCDate())}T${pad(
    target.getUTCHours(),
  )}:${pad(target.getUTCMinutes())}:${pad(target.getUTCSeconds())}`
}

/** Format problem range label like 'A–M' or 'A'. */
export function problemRangeLabel(problems: readonly Pick<IcpcProblemView, 'code'>[]): string {
  if (!problems.length) return ''
  if (problems.length === 1) return problems[0].code
  return `${problems[0].code}–${problems[problems.length - 1].code}`
}
