import { onBeforeUnmount, onMounted } from 'vue'

/**
 * Runs `fn` every `interval` ms while mounted. Pauses when the tab is hidden and
 * fires immediately on becoming visible again. `fn` must handle its own errors.
 */
export function usePolling(fn: () => unknown, interval = 10000, { immediate = true } = {}) {
  let timer: ReturnType<typeof setInterval> | null = null
  let mounted = false
  let running = false
  let stopped = false

  async function tick() {
    if (!mounted || running || stopped || document.visibilityState === 'hidden') return
    running = true
    try {
      await fn()
    } catch {
      /* fn is responsible for surfacing errors */
    } finally {
      running = false
    }
  }

  function schedule() {
    clear()
    if (stopped || !mounted) return
    timer = setInterval(() => {
      if (typeof document !== 'undefined' && document.visibilityState === 'hidden') return
      tick()
    }, interval)
  }

  function clear() {
    if (timer) clearInterval(timer)
    timer = null
  }

  function onVisibility() {
    if (document.visibilityState === 'visible') tick()
  }

  onMounted(() => {
    mounted = true
    if (immediate) tick()
    schedule()
    document.addEventListener('visibilitychange', onVisibility)
  })

  onBeforeUnmount(() => {
    mounted = false
    stopped = true
    clear()
    document.removeEventListener('visibilitychange', onVisibility)
  })

  return { tick, stop: () => { stopped = true; clear() }, restart: () => { stopped = false; schedule() } }
}
