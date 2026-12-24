/** File summary: Manages the signed-in session and displays the inventory or login screen. */
import { useCallback, useEffect, useState } from 'react'
import type { FormEvent } from 'react'
import App from './App'
import { fetchCsrfToken } from './auth'
import './AuthApp.css'

type Session = {
  authenticated: boolean
  username: string | null
}

/** Reads the current authentication state without exposing credentials. */
async function fetchSession(signal?: AbortSignal): Promise<Session> {
  const response = await fetch('/api/auth/session', { signal })
  if (!response.ok) {
    throw new Error('Unable to check your session. Refresh the page to try again.')
  }
  const value: unknown = await response.json()
  if (
    typeof value !== 'object' ||
    value === null ||
    !('authenticated' in value) ||
    !('username' in value) ||
    typeof value.authenticated !== 'boolean' ||
    (typeof value.username !== 'string' && value.username !== null) ||
    value.authenticated !== (typeof value.username === 'string')
  ) {
    throw new Error('The server returned an invalid session response.')
  }
  return { authenticated: value.authenticated, username: value.username }
}

/** Renders sign-in controls or the authenticated inventory workspace. */
function AuthApp() {
  const [session, setSession] = useState<Session | null>(null)
  const [username, setUsername] = useState('')
  const [password, setPassword] = useState('')
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)

  // Checks the server session before showing either sign-in or inventory.
  useEffect(() => {
    const controller = new AbortController()
    fetchSession(controller.signal)
      .then(setSession)
      .catch((failure: unknown) => {
        if (!controller.signal.aborted) {
          setError(failure instanceof Error ? failure.message : 'Unable to check your session.')
        }
      })
    return () => controller.abort()
  }, [])

  /** Returns the user to the login form when the server session expires. */
  const handleSessionExpired = useCallback(() => {
    setSession({ authenticated: false, username: null })
    setPassword('')
    setError('Your session has expired. Please sign in again.')
  }, [])

  /** Authenticates with the configured account and starts a browser session. */
  async function handleLogin(event: FormEvent<HTMLFormElement>): Promise<void> {
    event.preventDefault()
    setBusy(true)
    setError('')
    try {
      const csrf = await fetchCsrfToken()
      const response = await fetch('/api/auth/login', {
        method: 'POST',
        headers: { [csrf.headerName]: csrf.token },
        body: new URLSearchParams({ username, password }),
      })
      if (response.status === 401) {
        throw new Error('Incorrect username or password.')
      }
      if (!response.ok) {
        throw new Error('Unable to sign in. Please try again.')
      }
      const currentSession = await fetchSession()
      if (!currentSession.authenticated) {
        throw new Error('Sign-in did not establish a session. Please try again.')
      }
      setPassword('')
      setSession(currentSession)
    } catch (failure: unknown) {
      setError(failure instanceof Error ? failure.message : 'Unable to sign in.')
    } finally {
      setBusy(false)
    }
  }

  /** Ends the current session using a fresh CSRF token. */
  async function handleLogout(): Promise<void> {
    setBusy(true)
    setError('')
    try {
      const csrf = await fetchCsrfToken()
      const response = await fetch('/api/auth/logout', {
        method: 'POST',
        headers: { [csrf.headerName]: csrf.token },
      })
      if (!response.ok && response.status !== 401) {
        throw new Error('Unable to sign out. Please try again.')
      }
      setSession({ authenticated: false, username: null })
      setPassword('')
    } catch (failure: unknown) {
      setError(failure instanceof Error ? failure.message : 'Unable to sign out.')
    } finally {
      setBusy(false)
    }
  }

  if (session?.authenticated) {
    return (
      <>
        <div className="account-bar">
          <span>Signed in as {session.username}</span>
          <button type="button" onClick={handleLogout} disabled={busy}>
            {busy ? 'Signing out…' : 'Sign out'}
          </button>
        </div>
        {error && <p className="account-error" role="alert">{error}</p>}
        <App onSessionExpired={handleSessionExpired} />
      </>
    )
  }

  return (
    <main className="login-page">
      <section className="login-card" aria-labelledby="login-title">
        <span className="login-brand">stockroom</span>
        <h1 id="login-title">Sign in</h1>
        <p>Sign in to manage your product inventory.</p>
        {session === null && !error ? (
          <p role="status">Checking your session…</p>
        ) : session === null ? (
          <p className="login-error" role="alert">{error}</p>
        ) : (
          <form onSubmit={handleLogin}>
            <label htmlFor="username">Username</label>
            <input
              id="username"
              name="username"
              autoComplete="username"
              value={username}
              onChange={(event) => setUsername(event.currentTarget.value)}
              required
            />
            <label htmlFor="password">Password</label>
            <input
              id="password"
              name="password"
              type="password"
              autoComplete="current-password"
              value={password}
              onChange={(event) => setPassword(event.currentTarget.value)}
              required
            />
            {error && <p className="login-error" role="alert">{error}</p>}
            <button type="submit" disabled={busy}>
              {busy ? 'Signing in…' : 'Sign in'}
            </button>
          </form>
        )}
      </section>
    </main>
  )
}

export default AuthApp
