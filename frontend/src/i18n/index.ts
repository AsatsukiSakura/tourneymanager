import { createI18n } from 'vue-i18n'
import zhCN from './locales/zh-CN.json'
export const SUPPORTED_LOCALES = ['zh-CN', 'zh-TW', 'en', 'ja'] as const
export type Locale = typeof SUPPORTED_LOCALES[number]

export function isLocale(value: unknown): value is Locale {
  return SUPPORTED_LOCALES.some((locale) => locale === value)
}
export const DEFAULT_LOCALE = 'zh-CN'
export const LOCALE_STORAGE_KEY = 'tm-locale'

export const LOCALE_OPTIONS: { code: Locale; label: string; short: string }[] = [
  { code: 'zh-CN', label: '简体中文', short: '简' },
  { code: 'zh-TW', label: '繁體中文', short: '繁' },
  { code: 'en', label: 'English', short: 'EN' },
  { code: 'ja', label: '日本語', short: 'JA' },
]

/**
 * Normalize a BCP 47 tag or colloquial code (e.g. 'jp', 'zh_HK', 'zh-Hant-TW')
 * into one of SUPPORTED_LOCALES, or null if unrecognized.
 */
export function normalizeLocale(raw: unknown): Locale | null {
  if (!raw || typeof raw !== 'string') return null
  const tag = raw.trim().toLowerCase().replace(/_/g, '-')
  if (!tag) return null
  if (tag === 'zh-tw' || tag === 'zh-hk' || tag === 'zh-mo' || tag === 'zh-hant' || tag.startsWith('zh-hant-')) {
    return 'zh-TW'
  }
  if (tag === 'zh' || tag.startsWith('zh-')) {
    return 'zh-CN'
  }
  if (tag === 'ja' || tag === 'jp' || tag.startsWith('ja-')) {
    return 'ja'
  }
  if (tag === 'en' || tag.startsWith('en-')) {
    return 'en'
  }
  return null
}

function readStoredLocale() {
  try {
    const value = localStorage.getItem(LOCALE_STORAGE_KEY)
    return isLocale(value) ? value : null
  } catch {
    return null
  }
}

function detectNavigatorLocale() {
  if (typeof navigator === 'undefined') return null
  const list = Array.isArray(navigator.languages) && navigator.languages.length
    ? navigator.languages
    : navigator.language
      ? [navigator.language]
      : []
  if (!list.length) return null
  for (const lang of list) {
    const matched = normalizeLocale(lang)
    if (matched) return matched
  }
  return 'en'
}

export function resolveInitialLocale() {
  return readStoredLocale() || detectNavigatorLocale() || DEFAULT_LOCALE
}

const loaders = {
  'zh-TW': () => import('./locales/zh-TW.json'),
  en: () => import('./locales/en.json'),
  ja: () => import('./locales/ja.json'),
}

export const i18n = createI18n({
  legacy: false,
  globalInjection: true,
  locale: DEFAULT_LOCALE,
  fallbackLocale: DEFAULT_LOCALE,
  messages: { 'zh-CN': zhCN } as Partial<Record<Locale, typeof zhCN>>,
  missingWarn: import.meta.env.DEV,
  fallbackWarn: import.meta.env.DEV,
})

/** Non-component translation helper. */
export function t(key: string, values?: Record<string, string | number>) {
  return values ? i18n.global.t(key, values) : i18n.global.t(key)
}

/** Non-component translation existence helper. */
export function te(key: string, locale?: Locale) {
  return i18n.global.te(key, locale)
}

export function getI18nLocale(): Locale {
  return i18n.global.locale.value
}

let displayCjkRequested = false

/**
 * zh-CN display headlines use 'TM Display CJK' (see tokens.css). Its @font-face sheet is ~79 KB of
 * unicode-range lists, so it is split into its own CSS chunk and fetched only once a page is zh-CN.
 * The woff2 chunks themselves load on demand per glyph range.
 */
function ensureDisplayFont(locale: Locale) {
  if (locale !== 'zh-CN' || displayCjkRequested) return
  displayCjkRequested = true
  import('@/styles/fonts-display-cjk.css').catch(() => {
    displayCjkRequested = false
  })
}

let version = 0
export async function setI18nLocale(next: unknown) {
  const token = ++version
  const resolved = normalizeLocale(next) || DEFAULT_LOCALE
  if (resolved !== DEFAULT_LOCALE && !i18n.global.availableLocales.includes(resolved)) {
    try {
      const messages = await loaders[resolved]()
      i18n.global.setLocaleMessage(resolved, messages.default)
    } catch {
      if (token === version) window.alert(t('audit.reload'))
      return getI18nLocale()
    }
  }
  if (token !== version) return getI18nLocale()
  i18n.global.locale.value = resolved
  if (typeof document !== 'undefined') {
    document.documentElement.lang = resolved
  }
  ensureDisplayFont(resolved)
  return resolved
}
