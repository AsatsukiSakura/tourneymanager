/**
 * Fetch wrapper for the Tourney Manager REST API.
 *
 * - credentials: 'include' (Sa-Token cookie `satoken`)
 * - JSON request / response handling
 * - Normalizes every failure into an ApiError: { status, code, message, rawMessage, errors, fieldErrors, path }
 * - Supports timeout + external AbortSignal
 * - Never leaves a rejection unhandled by itself: callers should use `attempt()` or try/catch.
 */
import { t, te } from '@/i18n'

interface FieldIssue {
  field?: string | null
  code?: string | null
  message?: string | null
}

interface ErrorDetails {
  status?: number
  code?: string
  message?: string
  errors?: FieldIssue[] | null
  path?: string | null
}

type QueryValue = string | number | boolean | null | undefined
export type Query = Record<string, QueryValue | readonly QueryValue[]>

export interface RequestOptions {
  method?: string
  body?: unknown
  query?: Query
  timeout?: number
  signal?: AbortSignal
  headers?: Record<string, string>
  raw?: boolean
}

const DEFAULT_TIMEOUT = 15000
const API_BASE = normalizeBase(import.meta.env.VITE_API_BASE || '')

function normalizeBase(base: string) {
  if (!base) return ''
  return String(base).replace(/\/+$/, '')
}

function statusFallbackMessage(status: number) {
  if (status && te(`errors.status.${status}`)) return t(`errors.status.${status}`)
  if (status >= 500) return t('errors.status.503')
  return t('errors.requestFailed')
}

function resolveMessage(code: string, status: number, rawMessage: string, fallback?: string) {
  if (code && te(`errors.codes.${code}`)) {
    return t(`errors.codes.${code}`)
  }
  if (typeof rawMessage === 'string' && rawMessage.trim()) {
    return rawMessage.trim()
  }
  if (fallback) return fallback
  return statusFallbackMessage(status)
}

export class ApiError extends Error {
  readonly status: number
  readonly code: string
  readonly rawMessage: string
  readonly errors: FieldIssue[]
  readonly path: string | null
  readonly fieldErrors: Record<string, string> = {}

  constructor({ status = 0, code = 'UNKNOWN', message = '', errors = null, path = null }: ErrorDetails = {}) {
    const normalizedCode = code || 'UNKNOWN'
    const rawMessage = typeof message === 'string' ? message.trim() : ''
    const displayMessage = resolveMessage(normalizedCode, status, rawMessage)
    super(displayMessage)
    this.name = 'ApiError'
    this.status = status
    this.code = normalizedCode
    this.rawMessage = rawMessage
    this.message = displayMessage
    this.errors = Array.isArray(errors) ? errors : []
    this.path = path || null
    for (const issue of this.errors) {
      if (issue && issue.field) {
        if (!this.fieldErrors[issue.field]) {
          const codeKey = issue.code ? `errors.codes.${issue.code}` : ''
          this.fieldErrors[issue.field] = codeKey && te(codeKey) ? t(codeKey) : (issue.message || '')
        }
      }
    }
  }

  get isAbort() {
    return this.code === 'ABORTED'
  }

  get isAborted() {
    return this.code === 'ABORTED'
  }

  get isTimeout() {
    return this.code === 'TIMEOUT'
  }

  get isNetwork() {
    return this.code === 'NETWORK_ERROR'
  }

  get isAuth() {
    return this.status === 401
  }

  get isForbidden() {
    return this.status === 403
  }

  get isNotFound() {
    return this.status === 404
  }
}

export function isApiError(error: unknown): error is ApiError {
  return error instanceof ApiError || (!!error && typeof error === 'object' && 'name' in error && error.name === 'ApiError')
}

export function isAbortError(error: unknown) {
  return isApiError(error) && error.code === 'ABORTED'
}

export function toApiError(error: unknown) {
  if (isApiError(error)) return error
  if (error && typeof error === 'object' && 'name' in error && error.name === 'AbortError') {
    return new ApiError({ status: 0, code: 'ABORTED', message: t('errors.codes.ABORTED') })
  }
  return new ApiError({
    status: 0,
    code: 'UNKNOWN',
    message: error && typeof error === 'object' && 'message' in error && error.message ? String(error.message) : t('errors.codes.UNKNOWN'),
  })
}

/** Human readable localized message for any thrown value. */
export function errorMessage(error: unknown, fallback?: string) {
  const err = toApiError(error)
  if (err.code === 'ABORTED') return ''
  return resolveMessage(err.code, err.status, err.rawMessage, fallback || t('errors.defaultFallback'))
}

export const apiErrorMessage = errorMessage

function buildQuery(query?: Query) {
  if (!query) return ''
  const params = new URLSearchParams()
  for (const [key, value] of Object.entries(query)) {
    if (value === undefined || value === null || value === '') continue
    if (Array.isArray(value)) {
      for (const v of value) {
        if (v !== undefined && v !== null && v !== '') params.append(key, String(v))
      }
    } else {
      params.append(key, String(value))
    }
  }
  const qs = params.toString()
  return qs ? `?${qs}` : ''
}

function resolveUrl(path: string) {
  if (/^https?:\/\//i.test(path)) return path
  const p = path.startsWith('/') ? path : `/${path}`
  return `${API_BASE}${p}`
}

// Capture the auth generation when a request starts, before any session change.
let unauthorized: (() => void) | undefined
let omitSession = false
export function bindSession(onUnauthorized?: () => void, localLogout = false) {
  unauthorized = onUnauthorized
  omitSession = localLogout
}

/**
 * Core request function.
 *
 * @param {string} path  e.g. '/api/tournaments'
 * @param {object} [options]
 * @param {string} [options.method='GET']
 * @param {unknown} [options.body]        plain object → JSON; FormData / URLSearchParams / string passed through
 * @param {object} [options.query]       query object; null/undefined/'' values skipped
 * @param {number} [options.timeout]     ms, 0 disables
 * @param {AbortSignal} [options.signal] external cancellation
 * @param {object} [options.headers]
 * @param {boolean} [options.raw]        resolve the raw Response (for streaming / no-content)
 */
export function request(path: string, options: RequestOptions & { raw: true }): Promise<Response>
export function request<T>(path: string, options?: RequestOptions & { raw?: false }): Promise<T>
export async function request(path: string, options: RequestOptions = {}): Promise<unknown> {
  const {
    method = 'GET',
    body,
    query,
    timeout = DEFAULT_TIMEOUT,
    signal,
    headers = {},
    raw = false,
  } = options

  const url = `${resolveUrl(path)}${buildQuery(query)}`
  const handleUnauthorized = unauthorized
  const controller = new AbortController()
  let timedOut = false
  let timer = null

  const finalHeaders: Record<string, string> = { Accept: 'application/json', ...headers }
  let payload: BodyInit | undefined
  if (body !== undefined && body !== null) {
    if (typeof FormData !== 'undefined' && body instanceof FormData) {
      payload = body
    } else if (body instanceof URLSearchParams || typeof body === 'string') {
      payload = body
      if (!finalHeaders['Content-Type']) finalHeaders['Content-Type'] = 'application/x-www-form-urlencoded'
    } else {
      payload = JSON.stringify(body)
      if (!finalHeaders['Content-Type']) finalHeaders['Content-Type'] = 'application/json'
    }
  }

  const onExternalAbort = () => controller.abort()
  if (signal) {
    if (signal.aborted) {
      throw new ApiError({ status: 0, code: 'ABORTED', message: t('errors.codes.ABORTED'), path })
    }
    signal.addEventListener('abort', onExternalAbort, { once: true })
  }
  if (timeout > 0) {
    timer = setTimeout(() => {
      timedOut = true
      controller.abort()
    }, timeout)
  }

  let response
  try {
    response = await fetch(url, {
      method,
      credentials: omitSession && !path.startsWith('/api/auth/') ? 'omit' : 'include',
      headers: finalHeaders,
      body: payload,
      signal: controller.signal,
      cache: 'no-store',
    })
    if (response.status === 401 && !path.startsWith('/api/auth/') && handleUnauthorized === unauthorized) {
      handleUnauthorized?.()
    }
    if (raw) return response
    const result = await decodeResponse(response, path)
    controller.signal.throwIfAborted()
    return result
  } catch (error) {
    if (isApiError(error)) throw error
    if (timedOut) {
      throw new ApiError({ status: 0, code: 'TIMEOUT', message: t('errors.codes.TIMEOUT'), path })
    }
    if (controller.signal.aborted || (error && typeof error === 'object' && 'name' in error && error.name === 'AbortError')) {
      throw new ApiError({ status: 0, code: 'ABORTED', message: t('errors.codes.ABORTED'), path })
    }
    throw new ApiError({
      status: 0,
      code: 'NETWORK_ERROR',
      message: t('errors.codes.NETWORK_ERROR'),
      path,
    })
  } finally {
    if (timer) clearTimeout(timer)
    if (signal) signal.removeEventListener('abort', onExternalAbort)
  }
}

async function decodeResponse(response: Response, path: string) {
  if (response.status === 204 || response.status === 205) return null

  const contentType = response.headers.get('content-type') || ''
  const isJson = contentType.includes('json')
  let data: unknown = null
  let parseFailed = false
  if (isJson) {
    const text = await response.text()
    if (text) {
      try {
        data = JSON.parse(text)
      } catch {
        parseFailed = true
      }
    }
  } else {
    const text = await response.text()
    data = text || null
  }

  if (!response.ok) {
    const fromBody = data && typeof data === 'object' ? data as Partial<Record<keyof ErrorDetails, unknown>> : {}
    const errors = Array.isArray(fromBody.errors) ? fromBody.errors : []
    const message =
      (typeof fromBody.message === 'string' && fromBody.message.trim()) ||
      (typeof data === 'string' && data.length < 200 && data.trim()) ||
      ''
    throw new ApiError({
      status: response.status,
      code: typeof fromBody.code === 'string' && fromBody.code ? fromBody.code : `HTTP_${response.status}`,
      message,
      errors,
      path: typeof fromBody.path === 'string' && fromBody.path ? fromBody.path : path,
    })
  }

  if (parseFailed || (!isJson && data !== null)) {
    throw new ApiError({ status: response.status, code: 'INVALID_RESPONSE', message: t('errors.codes.INVALID_RESPONSE'), path })
  }
  return data
}

/**
 * Settle a request promise into `{ ok, data, error }` — never throws.
 * Useful in views that render error states instead of catching.
 */
export async function attempt<T>(promise: Promise<T>): Promise<
  { ok: true; data: T; error: null } | { ok: false; data: null; error: ApiError }
> {
  try {
    const data = await promise
    return { ok: true, data, error: null }
  } catch (error) {
    return { ok: false, data: null, error: toApiError(error) }
  }
}

export const apiBase = API_BASE
