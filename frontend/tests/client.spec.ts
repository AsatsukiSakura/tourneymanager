import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { bindSession, request } from '@/api/client'
import { useAuthStore } from '@/stores/auth'

const user = { authenticated: true, user: { osuUserId: 1 } }

beforeEach(() => {
  setActivePinia(createPinia())
  vi.useFakeTimers()
  vi.spyOn(console, 'warn').mockImplementation(() => {})
})
afterEach(() => {
  bindSession()
  vi.unstubAllGlobals()
  vi.restoreAllMocks()
  vi.useRealTimers()
})

it.each([['text/html', '<html>'], ['application/json', '{']])('rejects malformed %s responses', async (type, body) => {
  vi.stubGlobal('fetch', async () => new Response(body, { headers: { 'Content-Type': type } }))
  await expect(request('/api/test')).rejects.toMatchObject({ code: 'INVALID_RESPONSE' })
})

it.each(['TIMEOUT', 'ABORTED'])('handles %s after headers arrive', async code => {
  const external = new AbortController()
  vi.stubGlobal('fetch', async (_: string, { signal }: RequestInit) =>
    new Response(new ReadableStream({
      start(controller) {
        signal!.addEventListener('abort', () => controller.error(signal!.reason))
      },
    }), { headers: { 'Content-Type': 'application/json' } }))
  const check = expect(request('/api/test', { timeout: 40, signal: external.signal })).rejects.toMatchObject({ code })
  await vi.advanceTimersByTimeAsync(1)
  if (code === 'ABORTED') external.abort()
  await vi.advanceTimersByTimeAsync(40)
  await check
})

it('recovers from transient auth failures with one retry and coalesced navigation reads', async () => {
  const auth = useAuthStore()
  const credentials: string[] = []
  let calls = 0
  vi.stubGlobal('fetch', async (path: string, options: RequestInit) => {
    if (path.endsWith('/auth/me')) {
      calls++
      if (calls < 3) return Response.json({}, { status: calls === 1 ? 503 : 502 })
      if (calls === 3) throw new TypeError('offline')
      return Response.json(user)
    }
    credentials.push(options.credentials!)
    return Response.json({})
  })
  await auth.refresh()
  await request('/api/test')
  await auth.ensureLoaded()
  expect(calls).toBe(2)
  await vi.advanceTimersByTimeAsync(1800)
  expect([calls, auth.loaded, auth.isAuthenticated]).toEqual([3, true, false])
  await request('/api/test')
  await Promise.all(Array.from({ length: 10 }, () => auth.ensureLoaded()))
  await auth.ensureLoaded()
  expect([calls, credentials, auth.isAuthenticated]).toEqual([4, ['include', 'include'], true])
  auth.$dispose()
})

it('discards a late identity response after failed logout and concurrent 401s', async () => {
  const auth = useAuthStore()
  const delay = Promise.withResolvers<void>()
  let calls = 0
  vi.stubGlobal('fetch', async (path: string) => {
    if (path.endsWith('/auth/me')) {
      if (++calls > 1) await delay.promise
      return Response.json(user)
    }
    if (path.endsWith('/auth/logout')) throw new TypeError('offline')
    return Response.json({ code: 'UNAUTHORIZED' }, { status: 401 })
  })
  await auth.refresh()
  await Promise.allSettled(Array.from({ length: 10 }, () => request('/api/test')))
  const refresh = auth.refresh()
  expect(await auth.logout()).toBe(false)
  delay.resolve()
  await refresh
  await auth.ensureLoaded()
  expect([calls, auth.isAuthenticated, auth.user]).toEqual([2, false, null])
  auth.$dispose()
})
