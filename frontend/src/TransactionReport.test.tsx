/** File summary: Tests date-range reports, averages, and transaction detail navigation. */
// @vitest-environment jsdom
import { cleanup, fireEvent, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import TransactionReport from './TransactionReport'

const report = {
  from: '2026-12-01',
  to: '2026-12-31',
  sales: {
    count: 2, subtotal: 30, tax: 3.9, total: 33.9,
    transactions: [
      { id: 1, reference: 'ORDER-1', date: '2026-12-24', company: 'Customer A', subtotal: 10, tax: 1.3, total: 11.3 },
      { id: 3, reference: 'ORDER-2', date: '2026-12-23', company: null, subtotal: 20, tax: 2.6, total: 22.6 },
    ],
    itemAverages: [
      { sku: 'A', productName: 'Mug', quantity: 3, averageUnitPrice: 10 },
      { sku: 'B', productName: 'Lamp', quantity: 1, averageUnitPrice: 15 },
    ],
  },
  purchases: {
    count: 1, subtotal: 20, tax: 2.6, total: 22.6,
    transactions: [{ id: 2, reference: 'RECEIPT-1', date: '2026-12-23', company: 'Supplier B', subtotal: 20, tax: 2.6, total: 22.6 }],
    itemAverages: [{ sku: 'C', productName: 'Notebook', quantity: 5, averageUnitPrice: 4 }],
  },
}

/** Returns a JSON response for a mocked request. */
function jsonResponse(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } })
}

/** Selects the sample date range. */
function selectRange(): void {
  fireEvent.change(screen.getByLabelText('Start date'), { target: { value: '2026-12-01' } })
  fireEvent.change(screen.getByLabelText('End date'), { target: { value: '2026-12-31' } })
}

afterEach(() => {
  cleanup()
  vi.unstubAllGlobals()
  vi.restoreAllMocks()
})

describe('transaction reports', () => {
  it('loads totals and averages for the inclusive range and opens transaction details', async () => {
    const fetchMock = vi.fn(async (input: RequestInfo | URL) => {
      if (String(input) === '/api/sales/1') return jsonResponse({
        id: 1, orderNumber: 'ORDER-1', createdAt: '2026-12-24T12:00:00Z',
        subtotal: 10, taxRate: 0.13, tax: 1.3, total: 11.3,
        items: [{ sku: 'A', productName: 'Mug', category: 'Kitchen', quantity: 1,
          purchaseUnitPrice: 5, unitPrice: 10, lineTotal: 10 }],
      })
      return jsonResponse(report)
    })
    vi.stubGlobal('fetch', fetchMock)
    const user = userEvent.setup()
    render(<TransactionReport onSessionExpired={vi.fn()} revision={0} />)
    selectRange()
    await user.click(screen.getByRole('button', { name: 'Show report' }))

    const sales = await screen.findByRole('region', { name: 'Sales report' })
    expect(within(sales).getByText('$33.90')).toBeTruthy()
    expect(within(screen.getByRole('region', { name: 'Purchases report' })).getAllByText('$22.60')).toHaveLength(2)
    expect(within(sales).getByText('Average price by item')).toBeTruthy()
    expect(within(sales).getByText('Customer A')).toBeTruthy()
    expect(within(sales).getByText('Not recorded')).toBeTruthy()
    expect(within(screen.getByRole('region', { name: 'Purchases report' })).getByText('Supplier B')).toBeTruthy()
    expect(within(sales).getByText('Mug')).toBeTruthy()
    expect(within(sales).getAllByText('$10.00')).toHaveLength(2)
    expect(fetchMock.mock.calls.some(([input]) =>
      String(input) === '/api/reports/transactions?from=2026-12-01&to=2026-12-31')).toBe(true)
    const orderButton = within(sales).getByRole('button', { name: 'ORDER-1' })
    await user.click(orderButton)
    const detail = await screen.findByRole('region', { name: 'Order ORDER-1 details' })
    expect(detail).toBeTruthy()
    expect(within(detail).getByText('Mug')).toBeTruthy()
    expect(orderButton.getAttribute('aria-expanded')).toBe('true')
    expect(orderButton.closest('tr')?.nextElementSibling).toBe(detail.closest('tr'))
    await user.click(orderButton)
    expect(screen.queryByRole('region', { name: 'Order ORDER-1 details' })).toBeNull()
    expect(orderButton.getAttribute('aria-expanded')).toBe('false')
  })

  it('opens purchase details in their own report row and retries a failed request', async () => {
    let attempts = 0
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL) => {
      if (String(input) === '/api/purchases/2') {
        attempts += 1
        return attempts === 1 ? jsonResponse({ message: 'Unavailable' }, 503) : jsonResponse({
          id: 2, receiptNumber: 'RECEIPT-1', createdAt: '2026-12-23T12:00:00Z',
          company: 'Supplier B', purchaseDate: '2026-12-23',
          subtotal: 20, taxRate: 0.13, tax: 2.6, total: 22.6, items: [],
        })
      }
      return jsonResponse(report)
    }))
    const user = userEvent.setup()
    render(<TransactionReport onSessionExpired={vi.fn()} revision={0} />)
    selectRange()
    await user.click(screen.getByRole('button', { name: 'Show report' }))
    const receipt = await screen.findByRole('button', { name: 'RECEIPT-1' })
    await user.click(receipt)
    const error = await screen.findByRole('alert')
    expect(receipt.closest('tr')?.nextElementSibling).toBe(error.closest('tr'))
    await user.click(receipt)
    const detail = await screen.findByRole('region', { name: 'Receipt RECEIPT-1 details' })
    expect(receipt.closest('tr')?.nextElementSibling).toBe(detail.closest('tr'))
    expect(screen.queryByRole('alert')).toBeNull()
  })

  it('rejects reversed dates without sending a request', async () => {
    const fetchMock = vi.fn()
    vi.stubGlobal('fetch', fetchMock)
    const user = userEvent.setup()
    render(<TransactionReport onSessionExpired={vi.fn()} revision={0} />)
    fireEvent.change(screen.getByLabelText('Start date'), { target: { value: '2026-12-31' } })
    fireEvent.change(screen.getByLabelText('End date'), { target: { value: '2026-12-01' } })
    await user.click(screen.getByRole('button', { name: 'Show report' }))
    expect(await screen.findByRole('alert')).toHaveProperty(
      'textContent', 'Choose a valid date range with the start on or before the end.',
    )
    expect(fetchMock).not.toHaveBeenCalled()
  })

  it('invalidates results after inventory changes', async () => {
    vi.stubGlobal('fetch', vi.fn(async () => jsonResponse(report)))
    const onSessionExpired = vi.fn()
    const user = userEvent.setup()
    const view = render(<TransactionReport onSessionExpired={onSessionExpired} revision={0} />)
    selectRange()
    await user.click(screen.getByRole('button', { name: 'Show report' }))
    await screen.findByRole('region', { name: 'Sales report' })
    view.rerender(<TransactionReport onSessionExpired={onSessionExpired} revision={1} />)
    expect(screen.getByRole('status')).toHaveProperty('textContent', 'Inventory changed. Run the report again to refresh it.')
    expect(screen.queryByRole('region', { name: 'Sales report' })).toBeNull()
  })

  it('hides results when the selected dates change', async () => {
    vi.stubGlobal('fetch', vi.fn(async () => jsonResponse(report)))
    const user = userEvent.setup()
    render(<TransactionReport onSessionExpired={vi.fn()} revision={0} />)
    selectRange()
    await user.click(screen.getByRole('button', { name: 'Show report' }))
    await screen.findByRole('region', { name: 'Sales report' })
    fireEvent.change(screen.getByLabelText('End date'), { target: { value: '2026-12-30' } })
    expect(screen.getByRole('status')).toHaveProperty('textContent', 'Dates changed. Run the report again to refresh it.')
    expect(screen.queryByRole('region', { name: 'Sales report' })).toBeNull()
  })

  it('shows empty results without inventing averages', async () => {
    const empty = { count: 0, subtotal: 0, tax: 0, total: 0, transactions: [], itemAverages: [] }
    vi.stubGlobal('fetch', vi.fn(async () => jsonResponse({ ...report, sales: empty, purchases: empty })))
    const user = userEvent.setup()
    render(<TransactionReport onSessionExpired={vi.fn()} revision={0} />)
    selectRange()
    await user.click(screen.getByRole('button', { name: 'Show report' }))
    const sales = await screen.findByRole('region', { name: 'Sales report' })
    expect(within(sales).getByText('No sales in this date range.')).toBeTruthy()
    expect(within(sales).getByText('No items in this date range.')).toBeTruthy()
  })

  it('displays large decimal-string totals without rounding away cents', async () => {
    const large = {
      count: 1, subtotal: '9007199254740993.05', tax: '0.00', total: '9007199254740993.05',
      transactions: [], itemAverages: [{ sku: 'A', productName: 'Large', quantity: 1, averageUnitPrice: '9007199254740993.05' }],
    }
    vi.stubGlobal('fetch', vi.fn(async () => jsonResponse({ ...report, sales: large })))
    const user = userEvent.setup()
    render(<TransactionReport onSessionExpired={vi.fn()} revision={0} />)
    selectRange()
    await user.click(screen.getByRole('button', { name: 'Show report' }))
    const sales = await screen.findByRole('region', { name: 'Sales report' })
    expect(within(sales).getAllByText('$9,007,199,254,740,993.05')).toHaveLength(3)
  })
})
