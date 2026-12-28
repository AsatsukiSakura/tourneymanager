import { computed, ref } from 'vue'
import { defineStore } from 'pinia'
import {
  DEFAULT_LOCALE,
  LOCALE_OPTIONS,
  LOCALE_STORAGE_KEY,
  SUPPORTED_LOCALES,
  resolveInitialLocale,
  isLocale,
  normalizeLocale,
  setI18nLocale,
} from '@/i18n'
import type { Locale } from '@/i18n'

export const useLocaleStore = defineStore('locale', () => {
  const locale = ref<Locale>(resolveInitialLocale())
  const override = ref<Locale | null>(null)

  const effectiveLocale = computed(() => override.value || locale.value)
  const currentOption = computed(
    () => LOCALE_OPTIONS.find((opt) => opt.code === effectiveLocale.value) || LOCALE_OPTIONS[0],
  )

  async function apply() {
    const next = effectiveLocale.value
    const result = await setI18nLocale(next)
    if (next === effectiveLocale.value && result !== next) {
      if (override.value) override.value = result
      else { locale.value = result; persist(result) }
    }
  }

  function persist(value: Locale) {
    try {
      localStorage.setItem(LOCALE_STORAGE_KEY, value)
    } catch {
      /* storage unavailable — locale still applies for this page view */
    }
  }

  function setLocale(next: unknown, { save = true } = {}) {
    const value = normalizeLocale(next) || DEFAULT_LOCALE
    locale.value = value
    if (save) persist(value)
    apply()
  }

  /** Temporary page-scoped override (e.g. OBS ?lang=ja) without touching localStorage. */
  function setOverride(raw: unknown) {
    const value = normalizeLocale(raw)
    if (!value) {
      clearOverride()
      return
    }
    override.value = value
    apply()
  }

  function clearOverride() {
    if (override.value === null) return
    override.value = null
    apply()
  }

  function onStorage(event: StorageEvent) {
    if (event.key !== LOCALE_STORAGE_KEY) return
    if (isLocale(event.newValue)) {
      locale.value = event.newValue
      apply()
    }
  }

  function init() {
    if (typeof window !== 'undefined') {
      window.addEventListener('storage', onStorage)
    }
    return apply()
  }

  function dispose() {
    if (typeof window !== 'undefined') {
      window.removeEventListener('storage', onStorage)
    }
  }

  return {
    locale,
    override,
    effectiveLocale,
    currentOption,
    options: LOCALE_OPTIONS,
    supportedLocales: SUPPORTED_LOCALES,
    setLocale,
    setOverride,
    clearOverride,
    init,
    apply,
    dispose,
  }
})
