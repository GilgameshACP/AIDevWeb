/** File summary: Tests signup, sign-in, session expiry, and sign-out in the React interface. */
// @vitest-environment jsdom
import { cleanup, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import AuthApp from './AuthApp'

/** Creates a JSON response for a mocked session or catalog request. */
function jsonResponse(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json' },
  })
}

afterEach(() => {
  cleanup()
  vi.unstubAllGlobals()
  vi.restoreAllMocks()
})

describe('authentication interface', () => {
  it('signs in with a CSRF token and signs out using a fresh token', async () => {
    let signedIn = false
    const fetchMock = vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input)
      if (url === '/api/auth/session') {
        return jsonResponse({ authenticated: signedIn, username: signedIn ? 'user' : null })
      }
      if (url === '/api/auth/csrf') {
        return jsonResponse({ headerName: 'X-CSRF-TOKEN', token: 'test-token' })
      }
      if (url === '/api/auth/login') {
        expect(new Headers(init?.headers).get('X-CSRF-TOKEN')).toBe('test-token')
        expect(init?.body).toBeInstanceOf(URLSearchParams)
        signedIn = true
        return new Response(null, { status: 204 })
      }
      if (url === '/api/auth/logout') {
        expect(new Headers(init?.headers).get('X-CSRF-TOKEN')).toBe('test-token')
        signedIn = false
        return new Response(null, { status: 204 })
      }
      return jsonResponse({ content: [], totalElements: 0, totalPages: 0, number: 0 })
    })
    vi.stubGlobal('fetch', fetchMock)
    const user = userEvent.setup()
    render(<AuthApp />)

    await user.type(await screen.findByLabelText('Username'), 'user')
    await user.type(screen.getByLabelText('Password'), 'test-password')
    await user.click(screen.getByRole('button', { name: 'Sign in' }))
    expect(await screen.findByText('Signed in as user')).toBeTruthy()
    expect(await screen.findByText(/No products found/)).toBeTruthy()

    await user.click(screen.getByRole('button', { name: 'Sign out' }))
    expect(await screen.findByLabelText('Password')).toHaveProperty('value', '')
    expect(fetchMock.mock.calls.filter(([input]) => String(input) === '/api/auth/csrf')).toHaveLength(2)
  })

  it('shows a generic error for incorrect credentials and keeps the login form', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn(async (input: RequestInfo | URL) => {
        if (String(input) === '/api/auth/session') {
          return jsonResponse({ authenticated: false, username: null })
        }
        if (String(input) === '/api/auth/csrf') {
          return jsonResponse({ headerName: 'X-CSRF-TOKEN', token: 'test-token' })
        }
        return new Response(null, { status: 401 })
      }),
    )
    const user = userEvent.setup()
    render(<AuthApp />)

    await user.type(await screen.findByLabelText('Username'), 'user')
    await user.type(screen.getByLabelText('Password'), 'incorrect')
    await user.click(screen.getByRole('button', { name: 'Sign in' }))

    expect(await screen.findByRole('alert')).toHaveProperty('textContent', 'Incorrect username or password.')
    expect(screen.getByRole('button', { name: 'Sign in' })).toBeTruthy()
  })

  it('returns to sign-in when a catalog request finds an expired session', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn(async (input: RequestInfo | URL) =>
        String(input) === '/api/auth/session'
          ? jsonResponse({ authenticated: true, username: 'user' })
          : new Response(null, { status: 401 }),
      ),
    )
    render(<AuthApp />)

    expect(await screen.findByRole('alert')).toHaveProperty(
      'textContent',
      'Your session has expired. Please sign in again.',
    )
    expect(screen.getByLabelText('Username')).toBeTruthy()
  })

  it('creates an account with CSRF protection and then prompts the user to sign in', async () => {
    const fetchMock = vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      if (String(input) === '/api/auth/session') {
        return jsonResponse({ authenticated: false, username: null })
      }
      if (String(input) === '/api/auth/csrf') {
        return jsonResponse({ headerName: 'X-CSRF-TOKEN', token: 'test-token' })
      }
      expect(String(input)).toBe('/api/auth/register')
      expect(new Headers(init?.headers).get('X-CSRF-TOKEN')).toBe('test-token')
      expect(JSON.parse(String(init?.body))).toEqual({
        username: 'new-user',
        password: 'test-password-123',
      })
      return new Response(null, { status: 201 })
    })
    vi.stubGlobal('fetch', fetchMock)
    const user = userEvent.setup()
    render(<AuthApp />)

    await user.click(await screen.findByRole('button', { name: 'Create an account' }))
    await user.type(screen.getByLabelText('Username'), 'new-user')
    await user.type(screen.getByLabelText('Password'), 'test-password-123')
    await user.type(screen.getByLabelText('Confirm password'), 'test-password-123')
    await user.click(screen.getByRole('button', { name: 'Create account' }))

    expect(await screen.findByRole('status')).toHaveProperty('textContent', 'Account created. Please sign in.')
    expect(screen.getByRole('button', { name: 'Sign in' })).toBeTruthy()
    expect(screen.getByLabelText('Password')).toHaveProperty('value', '')
    expect(fetchMock.mock.calls.some(([input]) => String(input) === '/api/auth/login')).toBe(false)
  })

  it('shows a username conflict and keeps the signup form available', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn(async (input: RequestInfo | URL) => {
        if (String(input) === '/api/auth/session') {
          return jsonResponse({ authenticated: false, username: null })
        }
        if (String(input) === '/api/auth/csrf') {
          return jsonResponse({ headerName: 'X-CSRF-TOKEN', token: 'test-token' })
        }
        return jsonResponse({ message: 'Username is already in use.' }, 409)
      }),
    )
    const user = userEvent.setup()
    render(<AuthApp />)

    await user.click(await screen.findByRole('button', { name: 'Create an account' }))
    await user.type(screen.getByLabelText('Username'), 'existing-user')
    await user.type(screen.getByLabelText('Password'), 'test-password-123')
    await user.type(screen.getByLabelText('Confirm password'), 'test-password-123')
    await user.click(screen.getByRole('button', { name: 'Create account' }))

    expect(await screen.findByRole('alert')).toHaveProperty('textContent', 'Username is already in use.')
    expect(screen.getByRole('button', { name: 'Create account' })).toBeTruthy()
  })

  it('rejects mismatched confirmation without sending a registration request', async () => {
    const fetchMock = vi.fn(async () => jsonResponse({ authenticated: false, username: null }))
    vi.stubGlobal('fetch', fetchMock)
    const user = userEvent.setup()
    render(<AuthApp />)

    await user.click(await screen.findByRole('button', { name: 'Create an account' }))
    await user.type(screen.getByLabelText('Username'), 'new-user')
    await user.type(screen.getByLabelText('Password'), 'test-password-123')
    await user.type(screen.getByLabelText('Confirm password'), 'different-password')
    await user.click(screen.getByRole('button', { name: 'Create account' }))

    expect(screen.getByRole('alert')).toHaveProperty('textContent', 'Passwords do not match.')
    expect(fetchMock).toHaveBeenCalledTimes(1)
  })
})
