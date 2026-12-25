/** File summary: Imports sales sheets and displays saved sales and their line details. */
import { useEffect, useRef, useState } from 'react'
import type { ChangeEvent, FormEvent } from 'react'
import { fetchCsrfToken } from './auth'
import { isRecord, readErrorMessage } from './apiErrors'

type Amount = number | string
type SaleLine = {
  sku: string
  productName: string
  category: string
  quantity: number
  purchaseUnitPrice: Amount
  unitPrice: Amount
  lineTotal: Amount
}
type Sale = {
  id: number
  orderNumber: string
  createdAt: string
  subtotal: Amount
  taxRate: Amount
  tax: Amount
  total: Amount
  items: SaleLine[]
}
type SalesProps = { onSessionExpired: () => void; onImported: () => void }

/** Checks a monetary value returned by the API. */
function isAmount(value: unknown): value is Amount {
  return (typeof value === 'string' && value.trim() !== '' && Number.isFinite(Number(value))) ||
    (typeof value === 'number' && Number.isFinite(value))
}

/** Checks a sale line before rendering the historical snapshot. */
function isSaleLine(value: unknown): value is SaleLine {
  return isRecord(value) && typeof value.sku === 'string' &&
    typeof value.productName === 'string' && typeof value.category === 'string' &&
    typeof value.quantity === 'number' && isAmount(value.purchaseUnitPrice) &&
    isAmount(value.unitPrice) && isAmount(value.lineTotal)
}

/** Checks a sale returned by the API. */
function isSale(value: unknown): value is Sale {
  return isRecord(value) && typeof value.id === 'number' &&
    typeof value.orderNumber === 'string' && typeof value.createdAt === 'string' &&
    isAmount(value.subtotal) && isAmount(value.taxRate) && isAmount(value.tax) && isAmount(value.total) &&
    Array.isArray(value.items) && value.items.every(isSaleLine)
}

/** Formats a recorded monetary amount. */
function formatAmount(value: Amount): string {
  return new Intl.NumberFormat('en-US', { style: 'currency', currency: 'USD' }).format(Number(value))
}

/** Renders sales import, history, and individual order details. */
function Sales({ onSessionExpired, onImported }: SalesProps) {
  const [file, setFile] = useState<File | null>(null)
  const [busy, setBusy] = useState(false)
  const [message, setMessage] = useState('')
  const [importError, setImportError] = useState('')
  const [historyError, setHistoryError] = useState('')
  const [detailError, setDetailError] = useState('')
  const [loading, setLoading] = useState(true)
  const [sales, setSales] = useState<Sale[]>([])
  const [selectedId, setSelectedId] = useState<number | null>(null)
  const [selected, setSelected] = useState<Sale | null>(null)
  const [revision, setRevision] = useState(0)
  const [detailRevision, setDetailRevision] = useState(0)
  const fileInput = useRef<HTMLInputElement>(null)

  // Reloads saved orders after a successful import.
  useEffect(() => {
    const controller = new AbortController()
    fetch('/api/sales', { signal: controller.signal })
      .then(async (response) => {
        if (response.status === 401) {
          onSessionExpired()
          return
        }
        if (!response.ok) throw new Error(await readErrorMessage(response))
        const payload: unknown = await response.json()
        if (!Array.isArray(payload) || !payload.every(isSale)) {
          throw new Error('The server returned an unexpected sales history.')
        }
        if (!controller.signal.aborted) setSales(payload)
      })
      .catch((error: unknown) => {
        if (!controller.signal.aborted) {
          setHistoryError(error instanceof Error ? error.message : 'Unable to load sales history.')
          setSales([])
        }
      })
      .finally(() => { if (!controller.signal.aborted) setLoading(false) })
    return () => controller.abort()
  }, [revision, onSessionExpired])

  // Loads details for the currently selected order.
  useEffect(() => {
    if (selectedId === null) return
    const controller = new AbortController()
    fetch(`/api/sales/${selectedId}`, { signal: controller.signal })
      .then(async (response) => {
        if (response.status === 401) {
          onSessionExpired()
          return
        }
        if (!response.ok) throw new Error(await readErrorMessage(response))
        const payload: unknown = await response.json()
        if (!isSale(payload)) throw new Error('The server returned unexpected sale details.')
        if (!controller.signal.aborted) setSelected(payload)
      })
      .catch((error: unknown) => {
        if (!controller.signal.aborted) {
          setDetailError(error instanceof Error ? error.message : 'Unable to load sale details.')
        }
      })
    return () => controller.abort()
  }, [selectedId, detailRevision, onSessionExpired])

  /** Selects a sales sheet and clears previous import feedback. */
  function handleFileChange(event: ChangeEvent<HTMLInputElement>): void {
    setFile(event.currentTarget.files?.[0] ?? null)
    setMessage('')
    setImportError('')
  }

  /** Selects a historical order and clears any previous details. */
  function selectSale(id: number): void {
    setSelected(null)
    setDetailError('')
    setSelectedId(id)
    setDetailRevision((value) => value + 1)
  }

  /** Refreshes sales history and inventory after a confirmed or uncertain import. */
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
      setImportError('Choose a sales CSV file before importing.')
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
      const response = await fetch('/api/sales/import', {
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
      if (!isRecord(payload) || typeof payload.ordersCreated !== 'number' ||
          typeof payload.linesProcessed !== 'number') {
        throw new Error('The server returned an unexpected sales import summary.')
      }
      setMessage(`${payload.ordersCreated} orders recorded, ${payload.linesProcessed} lines processed.`)
      setFile(null)
      if (fileInput.current) fileInput.current.value = ''
      outcomeUncertain = false
      refreshAfterImport()
    } catch (error: unknown) {
      if (requestSent || outcomeUncertain) {
        refreshAfterImport()
        setImportError('The import outcome could not be confirmed. Check sales history before retrying.')
      } else {
        setImportError(error instanceof Error ? error.message : 'Unable to import the sales sheet.')
      }
    } finally {
      setBusy(false)
    }
  }

  return (
    <div className="import-panel">
      <div className="panel-heading">
        <div>
          <h2>Sales sheets</h2>
          <p>Record orders and deduct sold quantities from stock.</p>
        </div>
      </div>
      <form className="import-form" onSubmit={handleImport}>
        <label className="file-picker">
          <span className="file-picker-label">{file ? file.name : 'Choose a sales CSV file'}</span>
          <input ref={fileInput} type="file" accept=".csv,text/csv" onChange={handleFileChange} />
        </label>
        <button className="primary-button" type="submit" disabled={!file || busy}>
          {busy ? 'Importing…' : 'Import sales sheet'}
        </button>
      </form>
      <p className="help-text">
        Columns: orderNumber, sku, quantity, unitPrice (pre-tax selling price). Rows sharing an
        order number form one sale. Tax is 13%. Invalid sheets do not change stock.
      </p>
      <a className="sample-link" href="/sample-sales.csv" download>Download sample sales CSV</a>
      {message && <p className="message success-message" role="status">{message}</p>}
      {importError && <p className="message error-message" role="alert">{importError}</p>}

      <section className="sales-history" aria-labelledby="sales-history-title">
        <h2 id="sales-history-title">Sales history</h2>
        {loading && <p>Loading sales…</p>}
        {historyError && <p className="message error-message" role="alert">{historyError}</p>}
        {!loading && !historyError && sales.length === 0 && <p>No sales recorded yet.</p>}
        {sales.length > 0 && (
          <div className="table-wrapper">
            <table>
              <thead><tr><th scope="col">Order</th><th scope="col">Recorded</th><th scope="col" className="price-column">Total</th></tr></thead>
              <tbody>
                {sales.map((sale) => (
                  <tr key={sale.id}>
                    <td><button type="button" onClick={() => selectSale(sale.id)}>{sale.orderNumber}</button></td>
                    <td>{new Date(sale.createdAt).toLocaleString()}</td>
                    <td className="price-column">{formatAmount(sale.total)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </section>

      {selectedId !== null && !selected && !detailError && <p>Loading order details…</p>}
      {detailError && <p className="message error-message" role="alert">{detailError}</p>}
      {selected && (
        <section className="sales-detail" aria-label={`Order ${selected.orderNumber} details`}>
          <h2>Order {selected.orderNumber}</h2>
          <div className="table-wrapper">
            <table>
              <thead><tr><th scope="col">Product</th><th scope="col">SKU</th><th scope="col">Quantity</th><th scope="col">Purchase price</th><th scope="col">Sale price</th><th scope="col">Line total</th></tr></thead>
              <tbody>{selected.items.map((item, index) => (
                <tr key={`${item.sku}-${index}`}>
                  <td>{item.productName}</td><td>{item.sku}</td><td>{item.quantity}</td>
                  <td>{formatAmount(item.purchaseUnitPrice)}</td><td>{formatAmount(item.unitPrice)}</td>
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

export default Sales
