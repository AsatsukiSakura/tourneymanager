const REDIRECT_KEY = 'tm-auth-redirect'

/** Store an intended post-login route (same-origin relative only). */
export function rememberRedirect(raw: unknown) {
  try {
    if (typeof raw === 'string' && raw.startsWith('/') && !raw.startsWith('//') && !raw.startsWith('/\\')) {
      sessionStorage.setItem(REDIRECT_KEY, raw)
    }
  } catch {
    /* ignore */
  }
}

export function consumeRedirect() {
  try {
    const value = sessionStorage.getItem(REDIRECT_KEY)
    sessionStorage.removeItem(REDIRECT_KEY)
    return value
  } catch {
    return null
  }
}

export function clearRedirect() {
  try {
    sessionStorage.removeItem(REDIRECT_KEY)
  } catch {
    /* ignore */
  }
}
