/** File summary: Manages sign-in, signup, and the authenticated inventory session. */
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

/** Renders sign-in and signup controls or the authenticated inventory workspace. */
function AuthApp() {
  const [session, setSession] = useState<Session | null>(null)
  const [mode, setMode] = useState<'login' | 'signup'>('login')
  const [username, setUsername] = useState('')
  const [password, setPassword] = useState('')
  const [confirmation, setConfirmation] = useState('')
  const [error, setError] = useState('')
  const [notice, setNotice] = useState('')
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
    setMode('login')
    setPassword('')
    setConfirmation('')
    setNotice('')
    setError('Your session has expired. Please sign in again.')
  }, [])

  /** Switches between account registration and sign-in without retaining passwords. */
  function switchMode(): void {
    setMode((current) => current === 'login' ? 'signup' : 'login')
    setPassword('')
    setConfirmation('')
    setError('')
    setNotice('')
  }

  /** Authenticates with the configured account and starts a browser session. */
  async function handleLogin(event: FormEvent<HTMLFormElement>): Promise<void> {
    event.preventDefault()
    setBusy(true)
    setError('')
    setNotice('')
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

  /** Registers a new account and returns to sign-in without starting a session. */
  async function handleSignup(event: FormEvent<HTMLFormElement>): Promise<void> {
    event.preventDefault()
    setError('')
    setNotice('')
    if (password !== confirmation) {
      setError('Passwords do not match.')
      return
    }

    setBusy(true)
    try {
      const csrf = await fetchCsrfToken()
      const response = await fetch('/api/auth/register', {
        method: 'POST',
        headers: { [csrf.headerName]: csrf.token, 'Content-Type': 'application/json' },
        body: JSON.stringify({ username, password }),
      })
      if (!response.ok) {
        if (response.status === 400 || response.status === 409) {
          const value: unknown = await response.json()
          if (
            typeof value === 'object' &&
            value !== null &&
            'message' in value &&
            typeof value.message === 'string'
          ) {
            throw new Error(value.message)
          }
        }
        throw new Error('Unable to create your account. Please try again.')
      }
      setPassword('')
      setConfirmation('')
      setMode('login')
      setNotice('Account created. Please sign in.')
    } catch (failure: unknown) {
      setError(failure instanceof Error ? failure.message : 'Unable to create your account.')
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
        <h1 id="login-title">{mode === 'login' ? 'Sign in' : 'Create account'}</h1>
        <p>{mode === 'login' ? 'Sign in to manage your product inventory.' : 'Create an account to access the shared inventory.'}</p>
        {session === null && !error ? (
          <p role="status">Checking your session…</p>
        ) : session === null ? (
          <p className="login-error" role="alert">{error}</p>
        ) : (
          <form onSubmit={mode === 'login' ? handleLogin : handleSignup}>
            <label htmlFor="username">Username</label>
            <input
              id="username"
              name="username"
              autoComplete="username"
              aria-describedby={mode === 'signup' ? 'username-help' : undefined}
              value={username}
              onChange={(event) => setUsername(event.currentTarget.value)}
              required
            />
            {mode === 'signup' && (
              <p id="username-help" className="signup-help">
                Use 3-32 ASCII letters, digits, dots, underscores, or hyphens; start with a letter or digit.
              </p>
            )}
            <label htmlFor="password">Password</label>
            <input
              id="password"
              name="password"
              type="password"
              autoComplete={mode === 'login' ? 'current-password' : 'new-password'}
              aria-describedby={mode === 'signup' ? 'password-help' : undefined}
              value={password}
              onChange={(event) => setPassword(event.currentTarget.value)}
              required
            />
            {mode === 'signup' && (
              <>
                <p id="password-help" className="signup-help">Use at least 12 characters and at most 72 UTF-8 bytes.</p>
                <label htmlFor="confirmation">Confirm password</label>
                <input
                  id="confirmation"
                  name="confirmation"
                  type="password"
                  autoComplete="new-password"
                  value={confirmation}
                  onChange={(event) => setConfirmation(event.currentTarget.value)}
                  required
                />
              </>
            )}
            {error && <p className="login-error" role="alert">{error}</p>}
            {notice && <p className="login-notice" role="status">{notice}</p>}
            <button type="submit" disabled={busy}>
              {busy ? (mode === 'login' ? 'Signing in…' : 'Creating account…') : (mode === 'login' ? 'Sign in' : 'Create account')}
            </button>
            <button type="button" className="mode-button" onClick={switchMode} disabled={busy}>
              {mode === 'login' ? 'Create an account' : 'Already have an account? Sign in'}
            </button>
          </form>
        )}
      </section>
    </main>
  )
}

export default AuthApp
