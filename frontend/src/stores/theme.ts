import { computed, ref } from 'vue'
import { defineStore } from 'pinia'

const STORAGE_KEY = 'tm-theme'
const META_COLORS = { light: '#F4F1E8', dark: '#0B0E13' }

function readStored() {
  try {
    const value = localStorage.getItem(STORAGE_KEY)
    return value === 'light' || value === 'dark' ? value : null
  } catch {
    return null
  }
}

function systemPrefersDark() {
  try {
    return window.matchMedia('(prefers-color-scheme: dark)').matches
  } catch {
    return false
  }
}

function resolveInitial(): 'light' | 'dark' {
  return readStored() || (systemPrefersDark() ? 'dark' : 'light')
}

export const useThemeStore = defineStore('theme', () => {
  const theme = ref<'light' | 'dark'>(resolveInitial())
  const isDark = computed(() => theme.value === 'dark')
  let mediaQuery: MediaQueryList | null = null
  let mediaHandler: ((event: MediaQueryListEvent) => void) | null = null

  function apply() {
    const root = document.documentElement
    root.setAttribute('data-theme', theme.value)
    root.classList.toggle('dark', theme.value === 'dark')
    root.style.colorScheme = theme.value
    const meta = document.querySelector('meta[name="theme-color"]')
    if (meta) meta.setAttribute('content', META_COLORS[theme.value])
  }

  function persist() {
    try {
      localStorage.setItem(STORAGE_KEY, theme.value)
    } catch {
      /* storage unavailable — theme still applies for this page view */
    }
  }

  function setTheme(next: string, { save = true } = {}) {
    const value = next === 'dark' ? 'dark' : 'light'
    theme.value = value
    apply()
    if (save) {
      persist()
      detachSystemListener()
    }
  }

  function toggle() {
    setTheme(theme.value === 'dark' ? 'light' : 'dark', { save: true })
  }

  function onSystemChange(event: MediaQueryListEvent) {
    theme.value = event.matches ? 'dark' : 'light'
    apply()
  }

  function detachSystemListener() {
    if (mediaQuery && mediaHandler) mediaQuery.removeEventListener('change', mediaHandler)
    mediaQuery = null
    mediaHandler = null
  }

  function init() {
    apply()
    if (!readStored() && typeof window !== 'undefined' && window.matchMedia) {
      mediaQuery = window.matchMedia('(prefers-color-scheme: dark)')
      mediaHandler = onSystemChange
      mediaQuery.addEventListener('change', mediaHandler)
    }
    // Follow stored changes from other tabs.
    if (typeof window !== 'undefined') {
      window.addEventListener('storage', onStorage)
    }
  }

  function onStorage(event: StorageEvent) {
    if (event.key !== STORAGE_KEY) return
    if (event.newValue === 'light' || event.newValue === 'dark') {
      theme.value = event.newValue
      apply()
    }
  }

  function dispose() {
    detachSystemListener()
    if (typeof window !== 'undefined') window.removeEventListener('storage', onStorage)
  }

  return { theme, isDark, setTheme, toggle, init, apply, dispose }
})
