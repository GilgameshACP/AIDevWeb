/** File summary: Retrieves session-bound CSRF tokens for authenticated API requests. */

export type CsrfToken = {
  headerName: string
  token: string
}

/** Fetches and validates the current session's CSRF token. */
export async function fetchCsrfToken(): Promise<CsrfToken> {
  const response = await fetch('/api/auth/csrf')
  if (!response.ok) {
    throw new Error('Unable to prepare a secure request. Please try again.')
  }
  const value: unknown = await response.json()
  if (
    typeof value !== 'object' ||
    value === null ||
    !('headerName' in value) ||
    !('token' in value) ||
    typeof value.headerName !== 'string' ||
    typeof value.token !== 'string' ||
    !value.headerName ||
    !value.token
  ) {
    throw new Error('The server returned an invalid security token.')
  }
  return { headerName: value.headerName, token: value.token }
}
