/** File summary: Tests purchase receipt imports and historical details. */
// @vitest-environment jsdom
import { cleanup, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import Purchases from './Purchases'

const receipt = {
  id: 2, receiptNumber: 'RECEIPT-1', createdAt: '2026-12-25T12:00:00Z',
  company: 'Example Supply', purchaseDate: '2026-12-24',
  subtotal: 25, taxRate: 0.13, tax: 3.25, total: 28.25,
  items: [{ sku: 'MUG-01', productName: 'Mug', category: 'Kitchen',
    specification: 'Blue', quantity: 5, unitPrice: 5, lineTotal: 25,
    tax: 3.25, totalAfterTax: 28.25 }],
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

describe('purchase receipts', () => {
  it('imports a sheet, refreshes inventory, and shows saved receipt details', async () => {
    let imported = false
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input)
      if (url === '/api/auth/csrf') return jsonResponse({ headerName: 'X-CSRF-TOKEN', token: 'token' })
      if (url === '/api/purchases/import') {
        expect(new Headers(init?.headers).get('X-CSRF-TOKEN')).toBe('token')
        expect(init?.body).toBeInstanceOf(FormData)
        imported = true
        return jsonResponse({ receiptsCreated: 1, linesProcessed: 1, receipts: [receipt] })
      }
      if (url === '/api/purchases/2') return jsonResponse(receipt)
      return jsonResponse(imported ? [receipt] : [])
    }))
    const onImported = vi.fn()
    const user = userEvent.setup()
    render(<Purchases onSessionExpired={vi.fn()} onImported={onImported} />)

    await screen.findByText('No purchase receipts recorded yet.')
    await user.upload(screen.getByLabelText('Choose a purchase CSV file'),
      new File(['receiptNumber,sku'], 'purchases.csv', { type: 'text/csv' }))
    await user.click(screen.getByRole('button', { name: 'Import purchase sheet' }))
    expect(await screen.findByText('1 receipts recorded, 1 lines processed.')).toBeTruthy()
    expect(onImported).toHaveBeenCalledOnce()
    expect(screen.getByRole('columnheader', { name: 'Company' })).toBeTruthy()
    expect(screen.getByText('Example Supply')).toBeTruthy()
    const receiptButton = await screen.findByRole('button', { name: 'RECEIPT-1' })
    await user.click(receiptButton)
    const detail = await screen.findByRole('region', { name: 'Receipt RECEIPT-1 details' })
    expect(receiptButton.closest('tr')?.nextElementSibling).toBe(detail.closest('tr'))
    expect(screen.getByText('MUG-01')).toBeTruthy()
    expect(screen.getByText('Blue')).toBeTruthy()
    expect(screen.queryByRole('columnheader', { name: 'Unit' })).toBeNull()
    expect(screen.getByText(/Company: Example Supply/)).toBeTruthy()
    expect(screen.getByText(/Tax \(13%\): \$3.25/)).toBeTruthy()
  })

  it('shows a rejected row without refreshing stock', async () => {
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL) => {
      if (String(input) === '/api/auth/csrf') return jsonResponse({ headerName: 'X-CSRF-TOKEN', token: 'token' })
      if (String(input) === '/api/purchases/import') return jsonResponse({ message: 'Name is required.', row: 2 }, 400)
      return jsonResponse([])
    }))
    const onImported = vi.fn()
    const user = userEvent.setup()
    render(<Purchases onSessionExpired={vi.fn()} onImported={onImported} />)
    await screen.findByText('No purchase receipts recorded yet.')
    await user.upload(screen.getByLabelText('Choose a purchase CSV file'),
      new File(['invalid'], 'purchases.csv', { type: 'text/csv' }))
    await user.click(screen.getByRole('button', { name: 'Import purchase sheet' }))
    expect(await screen.findByRole('alert')).toHaveProperty('textContent', 'Row 2: Name is required.')
    expect(screen.getByText('purchases.csv')).toBeTruthy()
    expect(onImported).not.toHaveBeenCalled()
  })
})
