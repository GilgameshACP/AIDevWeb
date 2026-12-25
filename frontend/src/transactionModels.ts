/** File summary: Validates and formats saved sales and purchase transactions. */
import { isRecord } from './apiErrors'

export type Amount = number | string
export type TransactionKind = 'sales' | 'purchases'
type TransactionLine = {
  sku: string
  productName: string
  category: string
  quantity: number
  purchaseUnitPrice?: Amount
  unitPrice: Amount
  lineTotal: Amount
  specification?: string | null
  tax?: Amount
  totalAfterTax?: Amount
  exactAmounts?: unknown
}
export type Transaction = {
  id: number
  reference: string
  createdAt: string
  subtotal: Amount
  taxRate: Amount
  tax: Amount
  total: Amount
  items: TransactionLine[]
  company?: string | null
  purchaseDate?: string | null
  saleDate?: string | null
}

/** Checks a monetary value returned by the API. */
export function isAmount(value: unknown): value is Amount {
  return (typeof value === 'string' && value.trim() !== '' && Number.isFinite(Number(value))) ||
    (typeof value === 'number' && Number.isFinite(value))
}

/** Checks a nullable historical text value. */
function isNullableText(value: unknown): value is string | null {
  return value === null || typeof value === 'string'
}

/** Uses the exact decimal string when a compatible API provides one. */
function exactAmount(exact: unknown, key: string, fallback: Amount): Amount {
  if (exact === undefined) return fallback
  if (!isRecord(exact) || typeof exact[key] !== 'string' ||
      !/^-?\d+(?:\.\d{1,2})?$/.test(exact[key])) {
    throw new Error('The server returned an invalid exact monetary amount.')
  }
  return exact[key]
}

/** Checks a transaction line before rendering the historical snapshot. */
function isTransactionLine(value: unknown, kind: TransactionKind): value is TransactionLine {
  return isRecord(value) && typeof value.sku === 'string' &&
    typeof value.productName === 'string' && typeof value.category === 'string' &&
    typeof value.quantity === 'number' && (kind === 'purchases' || isAmount(value.purchaseUnitPrice)) &&
    isAmount(value.unitPrice) && isAmount(value.lineTotal) &&
    (kind === 'sales'
      ? (value.specification === undefined || isNullableText(value.specification)) &&
        (value.tax === undefined || isAmount(value.tax)) &&
        (value.totalAfterTax === undefined || isAmount(value.totalAfterTax))
      : isNullableText(value.specification) && isAmount(value.tax) && isAmount(value.totalAfterTax))
}

/** Validates and normalizes a historical transaction returned by the API. */
export function parseTransaction(value: unknown, kind: TransactionKind): Transaction {
  const referenceKey = kind === 'sales' ? 'orderNumber' : 'receiptNumber'
  if (!(isRecord(value) && typeof value.id === 'number' &&
    typeof value[referenceKey] === 'string' && typeof value.createdAt === 'string' &&
    isAmount(value.subtotal) && isAmount(value.taxRate) && isAmount(value.tax) && isAmount(value.total) &&
    (kind === 'sales'
      ? (value.company === undefined || isNullableText(value.company)) &&
        (value.saleDate === undefined || isNullableText(value.saleDate))
      : isNullableText(value.company) && isNullableText(value.purchaseDate)) &&
    Array.isArray(value.items) && value.items.every((item: unknown) => isTransactionLine(item, kind)))) {
    throw new Error(`The server returned unexpected ${kind === 'sales' ? 'sale' : 'purchase'} details.`)
  }
  return {
    id: value.id,
    reference: value[referenceKey],
    createdAt: value.createdAt,
    subtotal: exactAmount(value.exactAmounts, 'subtotal', value.subtotal),
    taxRate: value.taxRate,
    tax: exactAmount(value.exactAmounts, 'tax', value.tax),
    total: exactAmount(value.exactAmounts, 'total', value.total),
    items: value.items.map((item) => ({
      ...item,
      purchaseUnitPrice: kind === 'sales' && isAmount(item.purchaseUnitPrice)
        ? exactAmount(item.exactAmounts, 'purchaseUnitPrice', item.purchaseUnitPrice) : undefined,
      unitPrice: exactAmount(item.exactAmounts, 'unitPrice', item.unitPrice),
      lineTotal: exactAmount(item.exactAmounts, 'lineTotal', item.lineTotal),
      tax: isAmount(item.tax)
        ? exactAmount(item.exactAmounts, 'tax', item.tax) : undefined,
      totalAfterTax: isAmount(item.totalAfterTax)
        ? exactAmount(item.exactAmounts, 'totalAfterTax', item.totalAfterTax) : undefined,
    })),
    company: isNullableText(value.company) ? value.company : undefined,
    purchaseDate: kind === 'purchases' && isNullableText(value.purchaseDate) ? value.purchaseDate : undefined,
    saleDate: kind === 'sales' && isNullableText(value.saleDate) ? value.saleDate : undefined,
  }
}

/** Formats a recorded monetary amount. */
export function formatAmount(value: Amount): string {
  const text = typeof value === 'string' ? value : value.toFixed(2)
  const parts = /^(-?)(\d+)(?:\.(\d{1,2}))?$/.exec(text)
  if (parts) {
    const dollars = new Intl.NumberFormat('en-US', {
      style: 'currency', currency: 'USD', maximumFractionDigits: 0,
    }).format(BigInt(parts[2]))
    return `${parts[1]}${dollars}.${(parts[3] ?? '').padEnd(2, '0')}`
  }
  return new Intl.NumberFormat('en-US', { style: 'currency', currency: 'USD' }).format(Number(value))
}
