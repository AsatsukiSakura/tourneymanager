/**
 * Fetch wrapper for the Tourney Manager REST API.
 *
 * - credentials: 'include' (Sa-Token cookie `satoken`)
 * - JSON request / response handling
 * - Normalizes every failure into an ApiError: { status, code, message, errors, fieldErrors, path }
 * - Supports timeout + external AbortSignal
 * - Never leaves a rejection unhandled by itself: callers should use `attempt()` or try/catch.
 */

const DEFAULT_TIMEOUT = 15000
const API_BASE = normalizeBase(import.meta.env.VITE_API_BASE || '')

function normalizeBase(base) {
  if (!base) return ''
  return String(base).replace(/\/+$/, '')
}

const STATUS_MESSAGES = {
  400: '请求参数有误，请检查后重试',
  401: '请先登录后再操作',
  403: '没有权限执行此操作',
  404: '请求的资源不存在',
  405: '请求方法不被允许',
  409: '当前状态不允许此操作',
  413: '提交内容过大',
  415: '不支持的内容类型',
  429: '操作过于频繁，请稍后再试',
  500: '服务器开小差了，请稍后重试',
  502: '上游服务暂时不可用，请稍后重试',
  503: '服务暂时不可用，请稍后重试',
  504: '上游服务响应超时，请稍后重试',
}

export class ApiError extends Error {
  constructor({ status = 0, code = 'UNKNOWN', message = '请求失败', errors = null, path = null } = {}) {
    super(message || STATUS_MESSAGES[status] || '请求失败')
    this.name = 'ApiError'
    this.status = status
    this.code = code || 'UNKNOWN'
    this.message = message || STATUS_MESSAGES[status] || '请求失败'
    this.errors = Array.isArray(errors) ? errors : []
    this.path = path || null
    /** Convenience lookup: { fieldName: message } */
    this.fieldErrors = {}
    for (const issue of this.errors) {
      if (issue && issue.field) {
        if (!this.fieldErrors[issue.field]) this.fieldErrors[issue.field] = issue.message || ''
      }
    }
  }

  get isAbort() {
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

export function isApiError(error) {
  return error instanceof ApiError || (!!error && typeof error === 'object' && error.name === 'ApiError')
}

export function isAbortError(error) {
  return isApiError(error) && error.code === 'ABORTED'
}

export function toApiError(error) {
  if (isApiError(error)) return error
  if (error && error.name === 'AbortError') {
    return new ApiError({ status: 0, code: 'ABORTED', message: '请求已取消' })
  }
  return new ApiError({
    status: 0,
    code: 'UNKNOWN',
    message: error && error.message ? String(error.message) : '发生未知错误',
  })
}

/** Human readable message for any thrown value. */
export function errorMessage(error, fallback = '操作失败，请稍后重试') {
  const err = toApiError(error)
  if (err.code === 'ABORTED') return ''
  return err.message || fallback
}

function buildQuery(query) {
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

function resolveUrl(path) {
  if (/^https?:\/\//i.test(path)) return path
  const p = path.startsWith('/') ? path : `/${path}`
  return `${API_BASE}${p}`
}

function fallbackMessage(status) {
  return STATUS_MESSAGES[status] || (status >= 500 ? '服务暂时不可用，请稍后重试' : '请求失败')
}

/**
 * Core request function.
 *
 * @param {string} path  e.g. '/api/tournaments'
 * @param {object} [options]
 * @param {string} [options.method='GET']
 * @param {any}    [options.body]        plain object → JSON; FormData / URLSearchParams / string passed through
 * @param {object} [options.query]       query object; null/undefined/'' values skipped
 * @param {number} [options.timeout]     ms, 0 disables
 * @param {AbortSignal} [options.signal] external cancellation
 * @param {object} [options.headers]
 * @param {boolean} [options.raw]        resolve the raw Response (for streaming / no-content)
 */
export async function request(path, options = {}) {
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
  const controller = new AbortController()
  let timedOut = false
  let timer = null

  const onExternalAbort = () => controller.abort()
  if (signal) {
    if (signal.aborted) {
      throw new ApiError({ status: 0, code: 'ABORTED', message: '请求已取消', path })
    }
    signal.addEventListener('abort', onExternalAbort, { once: true })
  }
  if (timeout > 0) {
    timer = setTimeout(() => {
      timedOut = true
      controller.abort()
    }, timeout)
  }

  const finalHeaders = { Accept: 'application/json', ...headers }
  let payload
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

  let response
  try {
    response = await fetch(url, {
      method,
      credentials: 'include',
      headers: finalHeaders,
      body: payload,
      signal: controller.signal,
      cache: 'no-store',
    })
  } catch (error) {
    if (timedOut) {
      throw new ApiError({ status: 0, code: 'TIMEOUT', message: '请求超时，请检查网络后重试', path })
    }
    if (controller.signal.aborted || (error && error.name === 'AbortError')) {
      throw new ApiError({ status: 0, code: 'ABORTED', message: '请求已取消', path })
    }
    throw new ApiError({
      status: 0,
      code: 'NETWORK_ERROR',
      message: '无法连接到服务器，请检查网络或稍后重试',
      path,
    })
  } finally {
    if (timer) clearTimeout(timer)
    if (signal) signal.removeEventListener('abort', onExternalAbort)
  }

  if (raw) return response

  if (response.status === 204 || response.status === 205) return null

  const contentType = response.headers.get('content-type') || ''
  const isJson = contentType.includes('json')
  let data = null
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
    const text = await response.text().catch(() => '')
    data = text || null
  }

  if (!response.ok) {
    const fromBody = data && typeof data === 'object' ? data : {}
    const errors = Array.isArray(fromBody.errors) ? fromBody.errors : []
    const message =
      (typeof fromBody.message === 'string' && fromBody.message.trim()) ||
      (typeof data === 'string' && data.length < 200 && data.trim()) ||
      fallbackMessage(response.status)
    throw new ApiError({
      status: response.status,
      code: typeof fromBody.code === 'string' && fromBody.code ? fromBody.code : `HTTP_${response.status}`,
      message,
      errors,
      path: fromBody.path || path,
    })
  }

  if (parseFailed) {
    throw new ApiError({ status: response.status, code: 'INVALID_RESPONSE', message: '服务器返回了无法解析的数据', path })
  }
  return data
}

/**
 * Settle a request promise into `{ ok, data, error }` — never throws.
 * Useful in views that render error states instead of catching.
 */
export async function attempt(promise) {
  try {
    const data = await promise
    return { ok: true, data, error: null }
  } catch (error) {
    return { ok: false, data: null, error: toApiError(error) }
  }
}

export const apiBase = API_BASE
