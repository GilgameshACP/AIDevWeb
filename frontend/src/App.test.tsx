/** File summary: Exercises inventory search and CSV import through the React interface. */
// @vitest-environment jsdom
import { cleanup, render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import App from './App'

const emptyPage = {
  content: [],
  totalElements: 0,
  totalPages: 0,
  number: 0,
}

/** Creates a JSON response for a mocked catalog request. */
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

describe('inventory interface', () => {
  it('searches and displays matching products', async () => {
    const fetchMock = vi.fn(async (input: RequestInfo | URL) => {
      const url = String(input)
      return jsonResponse(
        url.includes('q=mug')
          ? {
              content: [
                { sku: 'MUG-01', name: 'Ceramic Mug', category: 'Kitchen', quantity: 8, unitPrice: 12.5 },
              ],
              totalElements: 1,
              totalPages: 1,
              number: 0,
            }
          : emptyPage,
      )
    })
    vi.stubGlobal('fetch', fetchMock)
    const user = userEvent.setup()
    render(<App onSessionExpired={vi.fn()} />)

    await screen.findByText(/No products found/)
    await user.type(screen.getByRole('searchbox', { name: 'Search products' }), 'mug')

    expect(await screen.findByText('Ceramic Mug')).toBeTruthy()
    expect(screen.getByText('MUG-01')).toBeTruthy()
    expect(screen.getByText('$12.50')).toBeTruthy()
    expect(screen.getByRole('columnheader', { name: 'Purchase price' })).toBeTruthy()
    expect(fetchMock.mock.calls.some(([url]) => String(url).includes('q=mug'))).toBe(true)
  })

  it('uploads a CSV and refreshes the product list after success', async () => {
    let imported = false
    const fetchMock = vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      if (String(input) === '/api/auth/csrf') {
        return jsonResponse({ headerName: 'X-CSRF-TOKEN', token: 'test-token' })
      }
      if (init?.method === 'POST') {
        expect(String(input)).toBe('/api/products/import')
        expect(new Headers(init.headers).get('X-CSRF-TOKEN')).toBe('test-token')
        if (!(init.body instanceof FormData)) {
          throw new Error('Expected multipart form data')
        }
        const uploadedFile = init.body.get('file')
        expect(uploadedFile).toBeInstanceOf(File)
        if (!(uploadedFile instanceof File)) {
          throw new Error('Expected an uploaded file')
        }
        expect(uploadedFile.name).toBe('products.csv')
        imported = true
        return jsonResponse({ processed: 1, created: 1, updated: 0 })
      }
      return jsonResponse(
        imported
          ? {
              content: [
                { sku: 'MUG-01', name: 'Ceramic Mug', category: 'Kitchen', quantity: 8, unitPrice: 12.5 },
              ],
              totalElements: 1,
              totalPages: 1,
              number: 0,
            }
          : emptyPage,
      )
    })
    vi.stubGlobal('fetch', fetchMock)
    const user = userEvent.setup()
    render(<App onSessionExpired={vi.fn()} />)
    await screen.findByText(/No products found/)

    await user.upload(
      screen.getByLabelText('Choose a CSV file'),
      new File(['sku,name'], 'products.csv', { type: 'text/csv' }),
    )
    await user.click(screen.getByRole('button', { name: 'Upload and import' }))

    expect(await screen.findByRole('status')).toHaveProperty(
      'textContent',
      '1 rows processed: 1 created, 0 updated.',
    )
    expect(await screen.findByText('Ceramic Mug')).toBeTruthy()
    expect(screen.getByRole<HTMLButtonElement>('button', { name: 'Upload and import' }).disabled).toBe(true)
  })

  it('shows row-level errors without refreshing after a rejected import', async () => {
    const fetchMock = vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      if (String(input) === '/api/auth/csrf') {
        return jsonResponse({ headerName: 'X-CSRF-TOKEN', token: 'test-token' })
      }
      return init?.method === 'POST'
        ? jsonResponse(
            { errors: [{ row: 3, sku: 'BAD-01', message: 'Quantity must be a non-negative integer.' }] },
            400,
          )
        : jsonResponse(emptyPage)
    })
    vi.stubGlobal('fetch', fetchMock)
    const user = userEvent.setup()
    render(<App onSessionExpired={vi.fn()} />)
    await screen.findByText(/No products found/)

    await user.upload(
      screen.getByLabelText('Choose a CSV file'),
      new File(['invalid'], 'invalid.csv', { type: 'text/csv' }),
    )
    await user.click(screen.getByRole('button', { name: 'Upload and import' }))

    expect(await screen.findByRole('alert')).toHaveProperty(
      'textContent',
      'Row 3 (BAD-01): Quantity must be a non-negative integer.',
    )
    expect(fetchMock.mock.calls.filter(([, init]) => init?.method === 'POST')).toHaveLength(1)
    expect(fetchMock.mock.calls.filter(([input]) => String(input).startsWith('/api/products?'))).toHaveLength(1)
    expect(screen.getByText('invalid.csv')).toBeTruthy()
  })

  it('reports an unavailable catalog instead of displaying stale products', async () => {
    vi.stubGlobal('fetch', vi.fn(async () => jsonResponse({ message: 'Service unavailable' }, 503)))
    render(<App onSessionExpired={vi.fn()} />)

    expect(await screen.findByRole('alert')).toHaveProperty('textContent', 'Service unavailable')
    await waitFor(() => expect(screen.queryByText('Loading catalog…')).toBeNull())
  })

  it('moves between pages and resets to the first page when searching', async () => {
    const fetchMock = vi.fn(async (input: RequestInfo | URL) => {
      const url = new URL(String(input), 'http://localhost')
      const page = Number(url.searchParams.get('page'))
      const query = url.searchParams.get('q')
      return jsonResponse({
        content: [
          {
            sku: page === 0 ? 'PAGE-1' : 'PAGE-2',
            name: page === 0 ? 'First Product' : 'Second Product',
            category: 'Office',
            quantity: 1,
            unitPrice: 1,
          },
        ],
        totalElements: 2,
        totalPages: 2,
        number: page,
        query,
      })
    })
    vi.stubGlobal('fetch', fetchMock)
    const user = userEvent.setup()
    render(<App onSessionExpired={vi.fn()} />)

    expect(await screen.findByText('First Product')).toBeTruthy()
    await user.click(screen.getByRole('button', { name: 'Next' }))
    expect(await screen.findByText('Second Product')).toBeTruthy()
    await user.type(screen.getByRole('searchbox', { name: 'Search products' }), 'pen')
    await waitFor(() =>
      expect(
        fetchMock.mock.calls.some(
          ([input]) => String(input).includes('page=0') && String(input).includes('q=pen'),
        ),
      ).toBe(true),
    )
    expect(await screen.findByText('First Product')).toBeTruthy()
  })

  it('reports an unexpected catalog response instead of rendering it', async () => {
    vi.stubGlobal('fetch', vi.fn(async () => jsonResponse({ content: 'not a product list' })))
    render(<App onSessionExpired={vi.fn()} />)

    expect(await screen.findByRole('alert')).toHaveProperty(
      'textContent',
      'The server returned an unexpected product list.',
    )
  })

  it('refreshes displayed stock after importing a sales sheet', async () => {
    let imported = false
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL) => {
      const url = String(input)
      if (url === '/api/auth/csrf') return jsonResponse({ headerName: 'X-CSRF-TOKEN', token: 'test-token' })
      if (url === '/api/sales/import') {
        imported = true
        return jsonResponse({ ordersCreated: 1, linesProcessed: 1, orders: [] })
      }
      if (url === '/api/sales') return jsonResponse([])
      return jsonResponse({
        content: [{ sku: 'MUG-01', name: 'Mug', category: 'Kitchen',
          quantity: imported ? 6 : 8, unitPrice: 12.5 }],
        totalElements: 1, totalPages: 1, number: 0,
      })
    }))
    const user = userEvent.setup()
    render(<App onSessionExpired={vi.fn()} />)
    expect(await screen.findByText('8')).toBeTruthy()
    await user.click(screen.getByRole('button', { name: 'Manage sales sheets' }))
    await user.upload(screen.getByLabelText('Choose a sales CSV file'),
      new File(['sales'], 'sales.csv', { type: 'text/csv' }))
    await user.click(screen.getByRole('button', { name: 'Import sales sheet' }))
    expect(await screen.findByText('6')).toBeTruthy()
  })

  it('refreshes replenished stock and new products after a purchase import', async () => {
    let imported = false
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL) => {
      const url = String(input)
      if (url === '/api/auth/csrf') return jsonResponse({ headerName: 'X-CSRF-TOKEN', token: 'test-token' })
      if (url === '/api/purchases/import') {
        imported = true
        return jsonResponse({ receiptsCreated: 1, linesProcessed: 2, receipts: [] })
      }
      if (url === '/api/purchases') return jsonResponse([])
      return jsonResponse({
        content: [
          { sku: 'MUG-01', name: 'Mug', category: 'Kitchen',
            quantity: imported ? 13 : 8, unitPrice: 12.5 },
          ...(imported ? [{ sku: 'NEW-01', name: 'New Product', category: 'Office',
            quantity: 3, unitPrice: 4 }] : []),
        ],
        totalElements: imported ? 2 : 1, totalPages: 1, number: 0,
      })
    }))
    const user = userEvent.setup()
    render(<App onSessionExpired={vi.fn()} />)
    expect(await screen.findByText('8')).toBeTruthy()
    await user.click(screen.getByRole('button', { name: 'Manage purchase receipts' }))
    await user.upload(screen.getByLabelText('Choose a purchase CSV file'),
      new File(['purchases'], 'purchases.csv', { type: 'text/csv' }))
    await user.click(screen.getByRole('button', { name: 'Import purchase sheet' }))
    expect(await screen.findByText('13')).toBeTruthy()
    expect(screen.getByText('New Product')).toBeTruthy()
  })

  it('can show sales and purchase history together', async () => {
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL) =>
      jsonResponse(String(input).startsWith('/api/products?') ? emptyPage : [])))
    const user = userEvent.setup()
    render(<App onSessionExpired={vi.fn()} />)
    await screen.findByText(/No products found/)
    await user.click(screen.getByRole('button', { name: 'Manage sales sheets' }))
    await user.click(screen.getByRole('button', { name: 'Manage purchase receipts' }))
    expect(await screen.findByRole('region', { name: 'Sales history' })).toBeTruthy()
    expect(await screen.findByRole('region', { name: 'Purchase history' })).toBeTruthy()
  })
})
