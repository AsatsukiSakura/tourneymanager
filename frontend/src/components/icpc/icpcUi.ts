import type { IcpcCellResult, SlotCategory } from '@/api/types'
import { parseShanghai } from '@/utils/format'

const VALID_HEX_COLOR = /^#[0-9a-fA-F]{3,8}$/

/**
 * Compact score formatter for rule chips:
 * 500000 -> "500k", 1250000 -> "1.25M", <1000 -> raw integer.
 */
export function compactScore(value: number | null | undefined): string {
  if (value === null || value === undefined || !Number.isFinite(Number(value))) return '—'
  const n = Math.round(Number(value))
  if (Math.abs(n) >= 1_000_000) {
    const m = n / 1_000_000
    return `${trimTrailingZeros(m, 2)}M`
  }
  if (Math.abs(n) >= 1_000) {
    const k = n / 1_000
    return `${trimTrailingZeros(k, 2)}k`
  }
  return String(n)
}

function trimTrailingZeros(n: number, maxDecimals: number): string {
  return n.toFixed(maxDecimals).replace(/\.?0+$/, '')
}

/**
 * Resolve the SlotTicket category from a problem's modSpec string.
 * Checks first matching of NM|HD|HR|DT|FM|TB, maps FREEMOD -> FM, else NM.
 */
export function modCategory(modSpec: string | null | undefined): SlotCategory {
  if (!modSpec) return 'NM'
  const upper = modSpec.trim().toUpperCase()
  if (!upper) return 'NM'
  if (upper.includes('FREEMOD')) return 'FM'
  const m = /(NM|HD|HR|DT|FM|TB)/.exec(upper)
  return m ? (m[1] as SlotCategory) : 'NM'
}

/** Compact label for SlotTicket (max 4 chars; FREEMOD -> FM). */
export function modBadgeLabel(modSpec: string | null | undefined): string {
  if (!modSpec) return 'NM'
  const upper = modSpec.trim().toUpperCase()
  if (!upper) return 'NM'
  if (upper === 'FREEMOD') return 'FM'
  return upper.length > 4 ? upper.slice(0, 4) : upper
}

/**
 * Parse backend LocalDateTime (Asia/Shanghai UTC+8, no zone suffix) consistently
 * into epoch milliseconds so serverTime offsets cancel across all browser timezones.
 */
export function parseLocal(value: string | null | undefined): number | null {
  if (!value) return null
  const d = parseShanghai(value)
  return d ? d.getTime() : null
}

/** Format milliseconds (non-negative) as HH:MM:SS. */
export function fmtClock(ms: number | null | undefined): string {
  if (ms === null || ms === undefined || !Number.isFinite(ms)) return '—'
  const totalSec = Math.max(0, Math.floor(ms / 1000))
  const h = Math.floor(totalSec / 3600)
  const m = Math.floor((totalSec % 3600) / 60)
  const s = totalSec % 60
  return `${String(h).padStart(2, '0')}:${String(m).padStart(2, '0')}:${String(s).padStart(2, '0')}`
}

/** Format milliseconds (non-negative) as HH:MM (for compact bar marker). */
export function fmtHm(ms: number | null | undefined): string {
  if (ms === null || ms === undefined || !Number.isFinite(ms)) return '—'
  const totalMin = Math.max(0, Math.floor(ms / 60_000))
  const h = Math.floor(totalMin / 60)
  const m = totalMin % 60
  return `${String(h).padStart(2, '0')}:${String(m).padStart(2, '0')}`
}

/** Guard balloon hex color coming from problem data before binding to --balloon. */
export function safeBalloonColor(color: string | null | undefined): string {
  if (color && VALID_HEX_COLOR.test(color.trim())) return color.trim()
  return 'var(--accent)'
}

export interface CellDisplayLines {
  line1: string
  line2: string
  isSafeMissOnly: boolean
  progressPct: number
}

/**
 * Compute exact 2-line tabular strings and variant metadata for an ICPC matrix cell.
 * Strictly uses server-returned fields; never derives masked values.
 */
export function cellLines(cell: IcpcCellResult, solversRequired: number): CellDisplayLines {
  const req = Math.max(1, solversRequired || 1)
  const w = cell.wrongAttempts ?? 0
  const m = cell.nearMissAttempts ?? 0
  const p = cell.passCount ?? 0
  const q = cell.pendingFrozenCount ?? 0

  switch (cell.cellStatus) {
    case 'FIRST_BLOOD':
    case 'SOLVED':
      return {
        line1: w > 0 ? `+${w}` : '+',
        line2: cell.solveMinute !== null && cell.solveMinute !== undefined ? String(cell.solveMinute) : '',
        isSafeMissOnly: false,
        progressPct: 100,
      }
    case 'PARTIAL': {
      const line2 = w > 0 ? `-${w}` : m > 0 ? `~${m}` : ''
      return {
        line1: `${p}/${req}`,
        line2,
        isSafeMissOnly: false,
        progressPct: Math.min(100, Math.max(0, (p / req) * 100)),
      }
    }
    case 'FROZEN_PENDING': {
      const line2 = p > 0 ? `${p}/${req}` : w > 0 ? `-${w}` : m > 0 ? `~${m}` : ''
      return {
        line1: `? ${q}`,
        line2,
        isSafeMissOnly: false,
        progressPct: 0,
      }
    }
    case 'ATTEMPTED':
      if (w > 0) {
        return {
          line1: `-${w}`,
          line2: m > 0 ? `~${m}` : '',
          isSafeMissOnly: false,
          progressPct: 0,
        }
      }
      return {
        line1: `~${m}`,
        line2: '',
        isSafeMissOnly: true,
        progressPct: 0,
      }
    case 'UNATTEMPTED':
    default:
      return {
        line1: '',
        line2: '',
        isSafeMissOnly: false,
        progressPct: 0,
      }
  }
}
