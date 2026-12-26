/**
 * Date / number formatters. Backend datetimes are Asia/Shanghai (UTC+8) local strings
 * without a timezone suffix: 'YYYY-MM-DDTHH:mm:ss'.
 */

import type { TournamentDetail } from '@/api/types'

type DisplayValue = string | number | null | undefined

const SHANGHAI_OFFSET_MS = 8 * 60 * 60 * 1000
const pad = (n: number) => String(n).padStart(2, '0')

/** Parse 'YYYY-MM-DD' or 'YYYY-MM-DDTHH:mm[:ss]' as Asia/Shanghai wall time → Date (absolute instant). */
export function parseShanghai(value: DisplayValue | Date) {
  if (!value) return null
  if (value instanceof Date) return Number.isNaN(value.getTime()) ? null : value
  const m = /^(\d{4})-(\d{2})-(\d{2})(?:[T ](\d{2}):(\d{2})(?::(\d{2}))?)?/.exec(String(value).trim())
  if (!m) {
    const d = new Date(value)
    return Number.isNaN(d.getTime()) ? null : d
  }
  const [, y, mo, d, hh = '00', mm = '00', ss = '00'] = m
  const utc = Date.UTC(Number(y), Number(mo) - 1, Number(d), Number(hh), Number(mm), Number(ss))
  return new Date(utc - SHANGHAI_OFFSET_MS)
}

/** 'YYYY-MM-DD' → 'YYYY-MM-DD' (date-only, no timezone conversion). */
export function formatDate(value: string | null | undefined) {
  if (!value) return '—'
  const s = String(value)
  const m = /^(\d{4}-\d{2}-\d{2})/.exec(s)
  return m ? m[1] : s
}

/** 'YYYY-MM-DDTHH:mm:ss' → 'YYYY-MM-DD HH:mm' (as stored, UTC+8 wall time). */
export function formatDateTime(value: string | Date | null | undefined, fallback = '—') {
  if (!value) return fallback
  const s = String(value).replace('T', ' ')
  return s.length >= 16 ? s.slice(0, 16) : s
}

/** 'YYYY-MM-DDTHH:mm:ss' → 'HH:mm' */
export function formatClock(value: string | null | undefined, fallback = '—') {
  if (!value) return fallback
  const m = /[T ](\d{2}:\d{2})/.exec(String(value))
  return m ? m[1] : fallback
}

export function formatNumber(value: DisplayValue, fallback = '—') {
  if (value === null || value === undefined || value === '' || Number.isNaN(Number(value))) return fallback
  return Number(value).toLocaleString('en-US')
}

export function formatScore(value: DisplayValue) {
  if (value === null || value === undefined || value === '') return '—'
  const n = Number(value)
  if (Number.isNaN(n)) return '—'
  return n.toLocaleString('en-US')
}

export function formatDecimal(value: DisplayValue, digits = 2, fallback = '—') {
  if (value === null || value === undefined || value === '') return fallback
  const n = Number(value)
  if (Number.isNaN(n)) return fallback
  return n.toFixed(digits)
}

export function formatSigned(value: DisplayValue, digits = 3, fallback = '—') {
  if (value === null || value === undefined || value === '') return fallback
  const n = Number(value)
  if (Number.isNaN(n)) return fallback
  return `${n >= 0 ? '+' : ''}${n.toFixed(digits)}`
}

/** Seconds → 'mm:ss' (or 'h:mm:ss' when long). */
export function formatDuration(seconds: DisplayValue) {
  if (seconds === null || seconds === undefined || seconds === '') return '—'
  const total = Math.max(0, Math.floor(Number(seconds)))
  if (Number.isNaN(total)) return '—'
  const h = Math.floor(total / 3600)
  const m = Math.floor((total % 3600) / 60)
  const s = total % 60
  if (h > 0) return `${h}:${pad(m)}:${pad(s)}`
  return `${pad(m)}:${pad(s)}`
}

/** Seed displayed as 'S03'. */
export function formatSeed(seed: DisplayValue) {
  if (seed === null || seed === undefined || seed === '') return null
  const n = Number(seed)
  if (Number.isNaN(n)) return String(seed)
  return `S${pad(n)}`
}

/** Preview BWS: round2(rank × 100 / (100 + 15 × badgeCount)). Server remains authoritative. */
export function previewBws(rank: DisplayValue, badgeCount: DisplayValue = 0) {
  const r = Number(rank)
  const b = Number(badgeCount) || 0
  if (!Number.isFinite(r) || r <= 0) return null
  return Math.round(((r * 100) / (100 + 15 * b)) * 100) / 100
}

/** 'YYYY-MM-DD HH:mm:ss' in Asia/Shanghai for the given instant. */
export function shanghaiNowStamp(date = new Date()) {
  const d = new Date(date.getTime() + SHANGHAI_OFFSET_MS)
  return `${d.getUTCFullYear()}-${pad(d.getUTCMonth() + 1)}-${pad(d.getUTCDate())} ${pad(d.getUTCHours())}:${pad(
    d.getUTCMinutes(),
  )}:${pad(d.getUTCSeconds())}`
}

export function shanghaiClock(date = new Date()) {
  const d = new Date(date.getTime() + SHANGHAI_OFFSET_MS)
  return `${pad(d.getUTCHours())}:${pad(d.getUTCMinutes())}`
}

/** Two-grapheme monogram fallback for avatars. */
export function monogram(name: string | null | undefined) {
  if (!name) return '—'
  const chars = Array.from(String(name).trim())
  if (!chars.length) return '—'
  return chars.slice(0, 2).join('').toUpperCase()
}

export function hasCjk(text: string | null | undefined) {
  return /[\p{Script=Han}\p{Script=Hiragana}\p{Script=Katakana}\p{Script=Hangul}\u3000-\u303f\uff01-\uff60\uff66-\uff9f]/u.test(text || '')
}

/**
 * The zh-CN display face (TM Display CJK) has Han glyphs but no kana or Hangul. A name mixing
 * them would render half in the display face and half in the system font, so such names opt out
 * and keep the plain sans stack.
 */
export function needsPlainCjk(text: string | null | undefined) {
  return /[\p{Script=Hiragana}\p{Script=Katakana}\p{Script=Hangul}]/u.test(text || '')
}

/**
 * Effective registration window state for a SOLO tournament.
 * Returns 'open' | 'upcoming' | 'closed' | 'not-registration' | 'unknown'
 */
export function registrationWindowState(tournament: Pick<TournamentDetail, 'status' | 'registrationOpensAt' | 'registrationClosesAt'> | null | undefined, now = new Date()) {
  if (!tournament) return 'unknown'
  if (tournament.status !== 'REGISTRATION') return 'not-registration'
  const opens = parseShanghai(tournament.registrationOpensAt)
  const closes = parseShanghai(tournament.registrationClosesAt)
  if (opens && now.getTime() < opens.getTime()) return 'upcoming'
  if (closes && now.getTime() > closes.getTime()) return 'closed'
  return 'open'
}

/**
 * Only allow same-origin relative paths as post-login redirect targets.
 */
export function safeRedirect(raw: unknown, fallback = '/me') {
  if (typeof raw !== 'string') return fallback
  const value = raw.trim()
  if (!value || value.length > 512) return fallback
  if (!value.startsWith('/') || value.startsWith('//')) return fallback
  if (value.startsWith('/\\') || value.includes('\\')) return fallback
  if (/[\r\n\t]/.test(value)) return fallback
  const path = value.split(/[?#]/)[0]
  if (path === '/login' || path === '/auth/callback' || path.startsWith('/obs')) return fallback
  return value
}
