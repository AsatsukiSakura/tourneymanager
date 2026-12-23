import { onScopeDispose, ref, shallowRef } from 'vue'
import { isAbortError, toApiError } from '@/api/client'

/**
 * Small async request helper with abort-on-supersede, stale-response protection
 * and normalized ApiError state. Never throws.
 *
 *   const { data, error, loading, loaded, run } = useAsync((id, signal) => api.get(id, { signal }))
 *   await run(route.params.id)
 */
export function useAsync(fn, { immediate = false, initialData = null } = {}) {
  const data = shallowRef(initialData)
  const error = ref(null)
  const loading = ref(false)
  const loaded = ref(false)
  let seq = 0
  let controller = null

  async function run(...args) {
    if (controller) controller.abort()
    controller = new AbortController()
    const mySeq = ++seq
    const signal = controller.signal
    loading.value = true
    error.value = null
    try {
      const result = await fn(...args, signal)
      if (mySeq !== seq) return { ok: false, stale: true }
      data.value = result
      loaded.value = true
      return { ok: true, data: result }
    } catch (e) {
      if (mySeq !== seq || isAbortError(e)) return { ok: false, aborted: true }
      error.value = toApiError(e)
      return { ok: false, error: error.value }
    } finally {
      if (mySeq === seq) loading.value = false
    }
  }

  function abort() {
    if (controller) controller.abort()
  }

  function reset() {
    seq += 1
    abort()
    data.value = initialData
    error.value = null
    loading.value = false
    loaded.value = false
  }

  onScopeDispose(abort)

  if (immediate) run()

  return { data, error, loading, loaded, run, abort, reset }
}
