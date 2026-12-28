import { onScopeDispose, ref, shallowRef } from 'vue'
import { isAbortError, toApiError } from '@/api/client'
import type { ApiError } from '@/api/client'

/**
 * Small async request helper with abort-on-supersede, stale-response protection
 * and normalized ApiError state. Never throws.
 *
 *   const { data, error, loading, loaded, run } = useAsync((id, signal) => api.get(id, { signal }))
 *   await run(route.params.id)
 */
type RunResult<T> =
  | { ok: true; data: T }
  | { ok: false; stale: true }
  | { ok: false; aborted: true }
  | { ok: false; error: ApiError }

export function useAsync<Args extends unknown[], T>(
  fn: (...args: [...Args, AbortSignal]) => Promise<T>,
  { immediate = false, initialData = null }: {
    immediate?: Args extends [] ? boolean : false
    initialData?: T | null
  } = {},
) {
  const data = shallowRef<T | null>(initialData)
  const error = ref<ApiError | null>(null)
  const loading = ref(false)
  const loaded = ref(false)
  let seq = 0
  let controller: AbortController | null = null

  async function run(...args: Args): Promise<RunResult<T>> {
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

  function invalidate() {
    seq++
    abort()
    loading.value = false
  }

  function commit(value: T) {
    invalidate()
    data.value = value
    error.value = null
    loaded.value = true
  }

  function reset() {
    invalidate()
    data.value = initialData
    error.value = null
    loading.value = false
    loaded.value = false
  }

  onScopeDispose(invalidate)

  if (immediate) run(...([] as unknown as Args))

  return { data, error, loading, loaded, run, abort, reset, invalidate, commit }
}
