/** File summary: Tests sales sheet imports and historical order details. */
// @vitest-environment jsdom
import { act, cleanup, render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import Sales from './Sales'

const sale = {
  id: 1, orderNumber: 'ORDER-1', createdAt: '2026-12-25T12:00:00Z',
  company: 'Example Customer', saleDate: '2026-12-24',
  subtotal: 30, taxRate: 0.13, tax: 3.9, total: 33.9,
  items: [{ sku: 'MUG-01', productName: 'Mug', category: 'Kitchen', quantity: 2,
    specification: 'Blue', purchaseUnitPrice: 8, unitPrice: 15, lineTotal: 30,
    tax: 3.9, totalAfterTax: 33.9 }],
}

/** Returns a JSON response for a mocked request. */
function jsonResponse(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } })
}

afterEach(() => {
  cleanup()
  vi.unstubAllGlobals()
  vi.restoreAllMocks()
})

describe('sales sheets', () => {
  it('imports a sheet, refreshes inventory and opens saved order details', async () => {
    let imported = false
    const fetchMock = vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input)
      if (url === '/api/auth/csrf') return jsonResponse({ headerName: 'X-CSRF-TOKEN', token: 'token' })
      if (url === '/api/sales/import') {
        expect(new Headers(init?.headers).get('X-CSRF-TOKEN')).toBe('token')
        expect(init?.body).toBeInstanceOf(FormData)
        imported = true
        return jsonResponse({ ordersCreated: 1, linesProcessed: 1, orders: [sale] })
      }
      if (url === '/api/sales/1') return jsonResponse(sale)
      return jsonResponse(imported ? [sale] : [])
    })
    vi.stubGlobal('fetch', fetchMock)
    const onImported = vi.fn()
    const user = userEvent.setup()
    render(<Sales onSessionExpired={vi.fn()} onImported={onImported} />)

    await screen.findByText('No sales recorded yet.')
    await user.upload(screen.getByLabelText('Choose a sales CSV file'),
      new File(['orderNumber,sku'], 'sales.csv', { type: 'text/csv' }))
    await user.click(screen.getByRole('button', { name: 'Import sales sheet' }))
    expect(await screen.findByText('1 orders recorded, 1 lines processed.')).toBeTruthy()
    expect(onImported).toHaveBeenCalledOnce()
    expect(screen.getByRole('columnheader', { name: 'Company' })).toBeTruthy()
    expect(screen.getByText('Example Customer')).toBeTruthy()
    await user.click(await screen.findByRole('button', { name: 'ORDER-1' }))
    expect(await screen.findByRole('region', { name: 'Order ORDER-1 details' })).toBeTruthy()
    expect(screen.getByText('MUG-01')).toBeTruthy()
    expect(screen.getByText('Blue')).toBeTruthy()
    expect(screen.getByText(/Company: Example Customer/)).toBeTruthy()
    expect(screen.getByText(/Sale date: 2026-12-24/)).toBeTruthy()
    expect(screen.getByRole('columnheader', { name: 'After tax' })).toBeTruthy()
    expect(screen.getByText(/Tax \(13%\): \$3.90/)).toBeTruthy()
  })

  it('shows row errors and keeps the selected sheet without refreshing stock', async () => {
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL) => {
      if (String(input) === '/api/auth/csrf') return jsonResponse({ headerName: 'X-CSRF-TOKEN', token: 'token' })
      if (String(input) === '/api/sales/import') return jsonResponse({ message: 'Insufficient stock.', row: 2 }, 400)
      return jsonResponse([])
    }))
    const onImported = vi.fn()
    const user = userEvent.setup()
    render(<Sales onSessionExpired={vi.fn()} onImported={onImported} />)
    await screen.findByText('No sales recorded yet.')
    await user.upload(screen.getByLabelText('Choose a sales CSV file'),
      new File(['invalid'], 'sales.csv', { type: 'text/csv' }))
    await user.click(screen.getByRole('button', { name: 'Import sales sheet' }))
    expect(await screen.findByRole('alert')).toHaveProperty('textContent', 'Row 2: Insufficient stock.')
    expect(screen.getByText('sales.csv')).toBeTruthy()
    expect(onImported).not.toHaveBeenCalled()
  })

  it('refreshes and warns when the import outcome is uncertain', async () => {
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL) => {
      if (String(input) === '/api/auth/csrf') return jsonResponse({ headerName: 'X-CSRF-TOKEN', token: 'token' })
      if (String(input) === '/api/sales/import') throw new Error('Connection lost')
      return jsonResponse([])
    }))
    const onImported = vi.fn()
    const user = userEvent.setup()
    render(<Sales onSessionExpired={vi.fn()} onImported={onImported} />)
    await screen.findByText('No sales recorded yet.')
    await user.upload(screen.getByLabelText('Choose a sales CSV file'),
      new File(['sales'], 'sales.csv', { type: 'text/csv' }))
    await user.click(screen.getByRole('button', { name: 'Import sales sheet' }))
    expect(await screen.findByRole('alert')).toHaveProperty(
      'textContent', 'The import outcome could not be confirmed. Check sales history before retrying.',
    )
    expect(onImported).toHaveBeenCalledOnce()
  })

  it('returns to sign-in when sales history reports an expired session', async () => {
    vi.stubGlobal('fetch', vi.fn(async () => jsonResponse({}, 401)))
    const onSessionExpired = vi.fn()
    render(<Sales onSessionExpired={onSessionExpired} onImported={vi.fn()} />)
    await waitFor(() => expect(onSessionExpired).toHaveBeenCalledOnce())
  })

  it('reports an invalid history response instead of rendering it', async () => {
    vi.stubGlobal('fetch', vi.fn(async () => jsonResponse({ content: [] })))
    render(<Sales onSessionExpired={vi.fn()} onImported={vi.fn()} />)
    expect(await screen.findByRole('alert')).toHaveProperty(
      'textContent', 'The server returned an unexpected sales history.',
    )
  })

  it('marks a historical sheet without a company as not recorded', async () => {
    vi.stubGlobal('fetch', vi.fn(async () => jsonResponse([{ ...sale, company: null }])))
    render(<Sales onSessionExpired={vi.fn()} onImported={vi.fn()} />)
    expect(await screen.findByText('Not recorded')).toBeTruthy()
  })

  it('can retry loading an order after a temporary failure', async () => {
    let attempts = 0
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL) => {
      if (String(input) === '/api/sales/1') {
        attempts += 1
        return attempts === 1 ? jsonResponse({ message: 'Unavailable' }, 503) : jsonResponse(sale)
      }
      return jsonResponse([sale])
    }))
    const user = userEvent.setup()
    render(<Sales onSessionExpired={vi.fn()} onImported={vi.fn()} />)
    const order = await screen.findByRole('button', { name: 'ORDER-1' })
    await user.click(order)
    expect(await screen.findByRole('alert')).toHaveProperty('textContent', 'Unavailable Select the sheet again to retry.')
    await user.click(order)
    expect(await screen.findByRole('region', { name: 'Order ORDER-1 details' })).toBeTruthy()
  })

  it('expands details directly below the chosen row and closes or switches them', async () => {
    const second = { ...sale, id: 2, orderNumber: 'ORDER-2' }
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL) => {
      if (String(input) === '/api/sales/1') return jsonResponse(sale)
      if (String(input) === '/api/sales/2') return jsonResponse(second)
      return jsonResponse([sale, second])
    }))
    const user = userEvent.setup()
    render(<Sales onSessionExpired={vi.fn()} onImported={vi.fn()} />)
    const firstButton = await screen.findByRole('button', { name: 'ORDER-1' })
    const secondButton = screen.getByRole('button', { name: 'ORDER-2' })
    expect(firstButton.getAttribute('aria-expanded')).toBe('false')
    await user.click(firstButton)
    const firstDetail = await screen.findByRole('region', { name: 'Order ORDER-1 details' })
    expect(firstButton.getAttribute('aria-expanded')).toBe('true')
    expect(firstButton.closest('tr')?.nextElementSibling).toBe(firstDetail.closest('tr'))
    expect(within(firstDetail).getByText('MUG-01')).toBeTruthy()
    await user.click(secondButton)
    const secondDetail = await screen.findByRole('region', { name: 'Order ORDER-2 details' })
    expect(secondButton.closest('tr')?.nextElementSibling).toBe(secondDetail.closest('tr'))
    expect(screen.queryByRole('region', { name: 'Order ORDER-1 details' })).toBeNull()
    expect(firstButton.getAttribute('aria-expanded')).toBe('false')
    await user.click(secondButton)
    expect(screen.queryByRole('region', { name: 'Order ORDER-2 details' })).toBeNull()
    expect(secondButton.getAttribute('aria-expanded')).toBe('false')
  })

  it('does not display a late response after switching to another sheet', async () => {
    const second = { ...sale, id: 2, orderNumber: 'ORDER-2' }
    let finishFirst: (response: Response) => void = () => {}
    const firstResponse = new Promise<Response>((resolve) => { finishFirst = resolve })
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL) => {
      if (String(input) === '/api/sales/1') return firstResponse
      if (String(input) === '/api/sales/2') return jsonResponse(second)
      return jsonResponse([sale, second])
    }))
    const user = userEvent.setup()
    render(<Sales onSessionExpired={vi.fn()} onImported={vi.fn()} />)
    await user.click(await screen.findByRole('button', { name: 'ORDER-1' }))
    expect(screen.getByRole('status')).toHaveProperty('textContent', 'Loading order details…')
    await user.click(screen.getByRole('button', { name: 'ORDER-2' }))
    await screen.findByRole('region', { name: 'Order ORDER-2 details' })
    await act(async () => { finishFirst(jsonResponse(sale)); await firstResponse })
    expect(screen.queryByRole('region', { name: 'Order ORDER-1 details' })).toBeNull()
    expect(screen.getByRole('region', { name: 'Order ORDER-2 details' })).toBeTruthy()
  })

  it('displays the rate saved with an older order', async () => {
    const olderSale = { ...sale, taxRate: 0.05, tax: 1.5, total: 31.5 }
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL) =>
      jsonResponse(String(input) === '/api/sales/1' ? olderSale : [olderSale])))
    const user = userEvent.setup()
    render(<Sales onSessionExpired={vi.fn()} onImported={vi.fn()} />)
    await user.click(await screen.findByRole('button', { name: 'ORDER-1' }))
    expect(await screen.findByText(/Tax \(5%\): \$1.50/)).toBeTruthy()
  })
})
