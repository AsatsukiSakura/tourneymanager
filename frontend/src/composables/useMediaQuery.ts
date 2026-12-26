import { onBeforeUnmount, ref } from 'vue'

/** Reactive matchMedia. Cleans up its listener with the owning component. */
export function useMediaQuery(query: string) {
  const supported = typeof window !== 'undefined' && typeof window.matchMedia === 'function'
  const mql = supported ? window.matchMedia(query) : null
  const matches = ref(mql ? mql.matches : false)
  const handler = (e: MediaQueryListEvent) => {
    matches.value = e.matches
  }
  if (mql) mql.addEventListener('change', handler)
  onBeforeUnmount(() => {
    if (mql) mql.removeEventListener('change', handler)
  })
  return matches
}

export const useIsMobile = () => useMediaQuery('(max-width: 767px)')
