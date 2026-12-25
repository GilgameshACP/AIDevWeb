/** File summary: Verifies precise monetary values in historical transactions. */
import { describe, expect, it } from 'vitest'
import { formatAmount, parseTransaction } from './transactionModels'

describe('transaction amounts', () => {
  it('uses exact purchase amounts without changing the existing numeric API fields', () => {
    const purchase = parseTransaction({
      id: 1, receiptNumber: 'R', createdAt: '2026-01-01T00:00:00Z',
      company: 'Supplier', purchaseDate: '2026-01-01',
      subtotal: 9007199254740992, taxRate: 0.13, tax: 0, total: 9007199254740992,
      exactAmounts: { subtotal: '9007199254740993.05', tax: '0.00', total: '9007199254740993.05' },
      items: [{
        sku: 'A', productName: 'Product', category: 'Office', specification: null,
        quantity: 1, unitPrice: 1, lineTotal: 9007199254740992, tax: 0, totalAfterTax: 9007199254740992,
        exactAmounts: { unitPrice: '1.00', lineTotal: '9007199254740993.05',
          tax: '0.00', totalAfterTax: '9007199254740993.05' },
      }],
    }, 'purchases')
    expect(formatAmount(purchase.total)).toBe('$9,007,199,254,740,993.05')
    expect(formatAmount(purchase.items[0].lineTotal)).toBe('$9,007,199,254,740,993.05')
  })

  it('uses exact sales amounts for historical line details', () => {
    const sale = parseTransaction({
      id: 2, orderNumber: 'S', createdAt: '2026-01-01T00:00:00Z',
      subtotal: 9007199254740992, taxRate: 0.13, tax: 0, total: 9007199254740992,
      exactAmounts: { subtotal: '9007199254740993.05', tax: '0.00', total: '9007199254740993.05' },
      items: [{
        sku: 'A', productName: 'Product', category: 'Office', quantity: 1,
        purchaseUnitPrice: 1, unitPrice: 1, lineTotal: 9007199254740992, tax: 0,
        totalAfterTax: 9007199254740992,
        exactAmounts: { purchaseUnitPrice: '1.00', unitPrice: '1.00', lineTotal: '9007199254740993.05',
          tax: '0.00', totalAfterTax: '9007199254740993.05' },
      }],
    }, 'sales')
    expect(formatAmount(sale.total)).toBe('$9,007,199,254,740,993.05')
    expect(formatAmount(sale.items[0].lineTotal)).toBe('$9,007,199,254,740,993.05')
    expect(sale.items[0].totalAfterTax).toBe('9007199254740993.05')
  })

  it('rejects malformed exact amounts rather than silently using rounded numbers', () => {
    expect(() => parseTransaction({
      id: 1, orderNumber: 'S', createdAt: '2026-01-01T00:00:00Z',
      subtotal: 1, taxRate: 0.13, tax: 0.13, total: 1.13,
      exactAmounts: { subtotal: '1.00', tax: 'not-money', total: '1.13' }, items: [],
    }, 'sales')).toThrow('The server returned an invalid exact monetary amount.')
  })
})
