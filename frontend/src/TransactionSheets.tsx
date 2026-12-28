/** File summary: Imports transaction sheets and displays saved sales or purchase details. */
import { Fragment, useEffect, useRef, useState } from 'react'
import type { ChangeEvent, FormEvent } from 'react'
import { fetchCsrfToken } from './auth'
import { isRecord, readErrorMessage } from './apiErrors'
import { formatAmount, parseTransaction } from './transactionModels'
import type { Transaction } from './transactionModels'
import TransactionDetail from './TransactionDetail'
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
    help: 'Detailed sheets include company, date, orderId, productId, productName, specification, quantity, unitPrice, totalPriceBeforeTax, tax, and totalPriceAfterTax. Specification is optional; the three calculated amounts may be left blank. Rows sharing an order ID form one sale. Tax is 13%.',
    sample: '/sample-sales.csv',
    sampleLabel: 'Download sample sales CSV',
    historyTitle: 'Sales history',
    empty: 'No sales recorded yet.',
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
    help: 'Detailed sheets include company, date, orderId, productId, productName, specification, quantity, unitPrice, totalPriceBeforeTax, tax, and totalPriceAfterTax. Specification is optional; the three calculated amounts may be left blank. Rows sharing an order ID form one receipt. Tax is 13%.',
    sample: '/sample-purchases.csv',
    sampleLabel: 'Download sample purchase CSV',
    historyTitle: 'Purchase history',
    empty: 'No purchase receipts recorded yet.',
    referenceLabel: 'Receipt',
    countKey: 'receiptsCreated',
    countLabel: 'receipts',
  },
} as const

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

  /** Opens or closes a historical transaction, allowing failed requests to be retried. */
  function selectTransaction(id: number): void {
    if (selectedId === id && !detailError) {
      setSelectedId(null)
      setSelected(null)
      return
    }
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
              <thead><tr>
                <th scope="col">{config.referenceLabel}</th><th scope="col">Company</th>
                <th scope="col">Recorded</th><th scope="col" className="price-column">Total</th>
              </tr></thead>
              <tbody>
                {transactions.map((transaction) => (
                  <Fragment key={transaction.id}>
                    <tr>
                      <td><button type="button" aria-expanded={selectedId === transaction.id}
                        aria-controls={selectedId === transaction.id ? `${kind}-detail-${transaction.id}` : undefined}
                        onClick={() => selectTransaction(transaction.id)}>{transaction.reference}</button></td>
                      <td>{transaction.company ?? 'Not recorded'}</td>
                      <td>{new Date(transaction.createdAt).toLocaleString()}</td>
                      <td className="price-column">{formatAmount(transaction.total)}</td>
                    </tr>
                    {selectedId === transaction.id && (
                      <tr className="sheet-detail-row">
                        <td colSpan={4}>
                          <div id={`${kind}-detail-${transaction.id}`}>
                            {!selected && !detailError && <p role="status">Loading {config.referenceLabel.toLowerCase()} details…</p>}
                            {detailError && <p className="message error-message" role="alert">{detailError} Select the sheet again to retry.</p>}
                            {selected && <TransactionDetail transaction={selected} kind={kind} />}
                          </div>
                        </td>
                      </tr>
                    )}
                  </Fragment>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </section>
    </div>
  )
}

export default TransactionSheets
