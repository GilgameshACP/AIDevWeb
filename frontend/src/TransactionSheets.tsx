/** File summary: Imports transaction sheets and displays saved sales or purchase details. */
import { useEffect, useRef, useState } from 'react'
import type { ChangeEvent, FormEvent } from 'react'
import { fetchCsrfToken } from './auth'
import { isRecord, readErrorMessage } from './apiErrors'

type Amount = number | string
type TransactionLine = {
  sku: string
  productName: string
  category: string
  quantity: number
  purchaseUnitPrice?: Amount
  unitPrice: Amount
  lineTotal: Amount
}
type Transaction = {
  id: number
  reference: string
  createdAt: string
  subtotal: Amount
  taxRate: Amount
  tax: Amount
  total: Amount
  items: TransactionLine[]
}
type TransactionSheetsProps = {
  kind: 'sales' | 'purchases'
  onSessionExpired: () => void
  onImported: () => void
}

const sheetTypes = {
  sales: {
    api: '/api/sales',
    title: 'Sales sheets',
    description: 'Record orders and deduct sold quantities from stock.',
    fileLabel: 'Choose a sales CSV file',
    importLabel: 'Import sales sheet',
    help: 'Columns: orderNumber, sku, quantity, unitPrice (pre-tax selling price). Rows sharing an order number form one sale. Tax is 13%. Invalid sheets do not change stock.',
    sample: '/sample-sales.csv',
    sampleLabel: 'Download sample sales CSV',
    historyTitle: 'Sales history',
    empty: 'No sales recorded yet.',
    referenceKey: 'orderNumber',
    referenceLabel: 'Order',
    countKey: 'ordersCreated',
    countLabel: 'orders',
  },
  purchases: {
    api: '/api/purchases',
    title: 'Purchase receipts',
    description: 'Record purchases, replenish stock, and add new products.',
    fileLabel: 'Choose a purchase CSV file',
    importLabel: 'Import purchase sheet',
    help: 'Columns: receiptNumber, sku, name, category, quantity, unitPrice (pre-tax purchase price). Name and category are required for new products; existing names and categories are unchanged. The latest received price becomes the catalog purchase price. Rows sharing a receipt number form one receipt; each receipt number must be new. Tax is 13%. Invalid sheets do not change stock.',
    sample: '/sample-purchases.csv',
    sampleLabel: 'Download sample purchase CSV',
    historyTitle: 'Purchase history',
    empty: 'No purchase receipts recorded yet.',
    referenceKey: 'receiptNumber',
    referenceLabel: 'Receipt',
    countKey: 'receiptsCreated',
    countLabel: 'receipts',
  },
} as const

/** Checks a monetary value returned by the API. */
function isAmount(value: unknown): value is Amount {
  return (typeof value === 'string' && value.trim() !== '' && Number.isFinite(Number(value))) ||
    (typeof value === 'number' && Number.isFinite(value))
}

/** Checks a transaction line before rendering the historical snapshot. */
function isTransactionLine(value: unknown, kind: TransactionSheetsProps['kind']): value is TransactionLine {
  return isRecord(value) && typeof value.sku === 'string' &&
    typeof value.productName === 'string' && typeof value.category === 'string' &&
    typeof value.quantity === 'number' && (kind === 'purchases' || isAmount(value.purchaseUnitPrice)) &&
    isAmount(value.unitPrice) && isAmount(value.lineTotal)
}

/** Validates and normalizes a historical transaction returned by the API. */
function parseTransaction(value: unknown, kind: TransactionSheetsProps['kind']): Transaction {
  const referenceKey = sheetTypes[kind].referenceKey
  if (!(isRecord(value) && typeof value.id === 'number' &&
    typeof value[referenceKey] === 'string' && typeof value.createdAt === 'string' &&
    isAmount(value.subtotal) && isAmount(value.taxRate) && isAmount(value.tax) && isAmount(value.total) &&
    Array.isArray(value.items) && value.items.every((item: unknown) => isTransactionLine(item, kind)))) {
    throw new Error(`The server returned unexpected ${kind === 'sales' ? 'sale' : 'purchase'} details.`)
  }
  return {
    id: value.id,
    reference: value[referenceKey],
    createdAt: value.createdAt,
    subtotal: value.subtotal,
    taxRate: value.taxRate,
    tax: value.tax,
    total: value.total,
    items: value.items,
  }
}

/** Formats a recorded monetary amount. */
function formatAmount(value: Amount): string {
  return new Intl.NumberFormat('en-US', { style: 'currency', currency: 'USD' }).format(Number(value))
}

/** Renders sheet import, history, and individual transaction details. */
function TransactionSheets({ kind, onSessionExpired, onImported }: TransactionSheetsProps) {
  const config = sheetTypes[kind]
  const [file, setFile] = useState<File | null>(null)
  const [busy, setBusy] = useState(false)
  const [message, setMessage] = useState('')
  const [importError, setImportError] = useState('')
  const [historyError, setHistoryError] = useState('')
  const [detailError, setDetailError] = useState('')
  const [loading, setLoading] = useState(true)
  const [transactions, setTransactions] = useState<Transaction[]>([])
  const [selectedId, setSelectedId] = useState<number | null>(null)
  const [selected, setSelected] = useState<Transaction | null>(null)
  const [revision, setRevision] = useState(0)
  const [detailRevision, setDetailRevision] = useState(0)
  const fileInput = useRef<HTMLInputElement>(null)

  // Reloads saved transactions after a successful import.
  useEffect(() => {
    const controller = new AbortController()
    fetch(config.api, { signal: controller.signal })
      .then(async (response) => {
        if (response.status === 401) {
          onSessionExpired()
          return
        }
        if (!response.ok) throw new Error(await readErrorMessage(response))
        const payload: unknown = await response.json()
        if (!Array.isArray(payload)) throw new Error(`The server returned an unexpected ${kind === 'sales' ? 'sales' : 'purchase'} history.`)
        const parsed = payload.map((item: unknown) => parseTransaction(item, kind))
        if (!controller.signal.aborted) setTransactions(parsed)
      })
      .catch((error: unknown) => {
        if (!controller.signal.aborted) {
          setHistoryError(error instanceof Error ? error.message : `Unable to load ${kind} history.`)
          setTransactions([])
        }
      })
      .finally(() => { if (!controller.signal.aborted) setLoading(false) })
    return () => controller.abort()
  }, [revision, onSessionExpired, config.api, kind])

  // Loads details for the currently selected transaction.
  useEffect(() => {
    if (selectedId === null) return
    const controller = new AbortController()
    fetch(`${config.api}/${selectedId}`, { signal: controller.signal })
      .then(async (response) => {
        if (response.status === 401) {
          onSessionExpired()
          return
        }
        if (!response.ok) throw new Error(await readErrorMessage(response))
        const payload: unknown = await response.json()
        const transaction = parseTransaction(payload, kind)
        if (!controller.signal.aborted) setSelected(transaction)
      })
      .catch((error: unknown) => {
        if (!controller.signal.aborted) {
          setDetailError(error instanceof Error ? error.message : `Unable to load ${kind} details.`)
        }
      })
    return () => controller.abort()
  }, [selectedId, detailRevision, onSessionExpired, config.api, kind])

  /** Selects a sheet and clears previous import feedback. */
  function handleFileChange(event: ChangeEvent<HTMLInputElement>): void {
    setFile(event.currentTarget.files?.[0] ?? null)
    setMessage('')
    setImportError('')
  }

  /** Selects a historical transaction and clears any previous details. */
  function selectTransaction(id: number): void {
    setSelected(null)
    setDetailError('')
    setSelectedId(id)
    setDetailRevision((value) => value + 1)
  }

  /** Refreshes history and inventory after a confirmed or uncertain import. */
  function refreshAfterImport(): void {
    setSelectedId(null)
    setSelected(null)
    setDetailError('')
    setLoading(true)
    setHistoryError('')
    setRevision((value) => value + 1)
    onImported()
  }

  /** Uploads a sheet and refreshes the history and stock after success. */
  async function handleImport(event: FormEvent<HTMLFormElement>): Promise<void> {
    event.preventDefault()
    if (!file) {
      setImportError(`Choose a ${kind === 'sales' ? 'sales' : 'purchase'} CSV file before importing.`)
      return
    }
    setBusy(true)
    setMessage('')
    setImportError('')
    let requestSent = false
    let outcomeUncertain = false
    try {
      const csrf = await fetchCsrfToken()
      const data = new FormData()
      data.append('file', file)
      requestSent = true
      const response = await fetch(`${config.api}/import`, {
        method: 'POST', body: data, headers: { [csrf.headerName]: csrf.token },
      })
      requestSent = false
      if (response.status === 401) {
        onSessionExpired()
        return
      }
      if (!response.ok) {
        outcomeUncertain = response.status >= 500
        throw new Error(await readErrorMessage(response))
      }
      outcomeUncertain = true
      const payload: unknown = await response.json()
      if (!isRecord(payload) || typeof payload[config.countKey] !== 'number' ||
          typeof payload.linesProcessed !== 'number') {
        throw new Error(`The server returned an unexpected ${kind} import summary.`)
      }
      setMessage(`${payload[config.countKey]} ${config.countLabel} recorded, ${payload.linesProcessed} lines processed.`)
      setFile(null)
      if (fileInput.current) fileInput.current.value = ''
      outcomeUncertain = false
      refreshAfterImport()
    } catch (error: unknown) {
      if (requestSent || outcomeUncertain) {
        refreshAfterImport()
        setImportError(`The import outcome could not be confirmed. Check ${kind === 'sales' ? 'sales' : 'purchase'} history before retrying.`)
      } else {
        setImportError(error instanceof Error ? error.message : `Unable to import the ${kind} sheet.`)
      }
    } finally {
      setBusy(false)
    }
  }

  return (
    <div className="import-panel">
      <div className="panel-heading">
        <div>
          <h2>{config.title}</h2>
          <p>{config.description}</p>
        </div>
      </div>
      <form className="import-form" onSubmit={handleImport}>
        <label className="file-picker">
          <span className="file-picker-label">{file ? file.name : config.fileLabel}</span>
          <input ref={fileInput} type="file" accept=".csv,text/csv" onChange={handleFileChange} />
        </label>
        <button className="primary-button" type="submit" disabled={!file || busy}>
          {busy ? 'Importing…' : config.importLabel}
        </button>
      </form>
      <p className="help-text">{config.help}</p>
      <a className="sample-link" href={config.sample} download>{config.sampleLabel}</a>
      {message && <p className="message success-message" role="status">{message}</p>}
      {importError && <p className="message error-message" role="alert">{importError}</p>}

      <section className="sales-history" aria-labelledby={`${kind}-history-title`}>
        <h2 id={`${kind}-history-title`}>{config.historyTitle}</h2>
        {loading && <p>Loading {kind}…</p>}
        {historyError && <p className="message error-message" role="alert">{historyError}</p>}
        {!loading && !historyError && transactions.length === 0 && <p>{config.empty}</p>}
        {transactions.length > 0 && (
          <div className="table-wrapper">
            <table>
              <thead><tr><th scope="col">{config.referenceLabel}</th><th scope="col">Recorded</th><th scope="col" className="price-column">Total</th></tr></thead>
              <tbody>
                {transactions.map((transaction) => (
                  <tr key={transaction.id}>
                    <td><button type="button" onClick={() => selectTransaction(transaction.id)}>{transaction.reference}</button></td>
                    <td>{new Date(transaction.createdAt).toLocaleString()}</td>
                    <td className="price-column">{formatAmount(transaction.total)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </section>

      {selectedId !== null && !selected && !detailError && <p>Loading {config.referenceLabel.toLowerCase()} details…</p>}
      {detailError && <p className="message error-message" role="alert">{detailError}</p>}
      {selected && (
        <section className="sales-detail" aria-label={`${config.referenceLabel} ${selected.reference} details`}>
          <h2>{config.referenceLabel} {selected.reference}</h2>
          <div className="table-wrapper">
            <table>
              <thead><tr><th scope="col">Product</th><th scope="col">SKU</th><th scope="col">Quantity</th><th scope="col">Purchase price</th>{kind === 'sales' && <th scope="col">Sale price</th>}<th scope="col">Line total</th></tr></thead>
              <tbody>{selected.items.map((item, index) => (
                <tr key={`${item.sku}-${index}`}>
                  <td>{item.productName}</td><td>{item.sku}</td><td>{item.quantity}</td>
                  {kind === 'sales' && item.purchaseUnitPrice !== undefined
                    ? <><td>{formatAmount(item.purchaseUnitPrice)}</td><td>{formatAmount(item.unitPrice)}</td></>
                    : <td>{formatAmount(item.unitPrice)}</td>}
                  <td>{formatAmount(item.lineTotal)}</td>
                </tr>
              ))}</tbody>
            </table>
          </div>
          <p className="help-text">Subtotal: {formatAmount(selected.subtotal)} · Tax ({new Intl.NumberFormat('en-US', { style: 'percent', maximumFractionDigits: 4 }).format(Number(selected.taxRate))}): {formatAmount(selected.tax)} · Total: {formatAmount(selected.total)}</p>
        </section>
      )}
    </div>
  )
}

export default TransactionSheets
