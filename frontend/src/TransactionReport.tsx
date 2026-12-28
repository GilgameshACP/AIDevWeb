/** File summary: Shows sales and purchases for an inclusive date range with totals and averages. */
import { Fragment, useEffect, useRef, useState } from 'react'
import type { FormEvent } from 'react'
import { isRecord, readErrorMessage } from './apiErrors'
import { formatAmount, isAmount, parseTransaction } from './transactionModels'
import type { Amount, Transaction } from './transactionModels'
import TransactionDetail from './TransactionDetail'

type ReportRow = {
  id: number
  reference: string
  date: string
  company: string | null
  subtotal: Amount
  tax: Amount
  total: Amount
}
type ItemAverage = {
  sku: string
  productName: string
  quantity: number
  averageUnitPrice: Amount
}
type ReportGroup = {
  count: number
  subtotal: Amount
  tax: Amount
  total: Amount
  transactions: ReportRow[]
  itemAverages: ItemAverage[]
}
type Report = { from: string; to: string; sales: ReportGroup; purchases: ReportGroup }
type Selection = { kind: 'sales' | 'purchases'; id: number }
type ReportProps = { onSessionExpired: () => void; revision: number }

/** Checks a row returned for the requested date range. */
function isReportRow(value: unknown): value is ReportRow {
  return isRecord(value) && typeof value.id === 'number' && typeof value.reference === 'string' &&
    typeof value.date === 'string' && (value.company === null || typeof value.company === 'string') &&
    isAmount(value.subtotal) && isAmount(value.tax) && isAmount(value.total)
}

/** Checks totals, averages, and transaction rows for one report section. */
function isReportGroup(value: unknown): value is ReportGroup {
  return isRecord(value) && typeof value.count === 'number' &&
    isAmount(value.subtotal) && isAmount(value.tax) && isAmount(value.total) &&
    Array.isArray(value.transactions) && value.transactions.every(isReportRow) &&
    Array.isArray(value.itemAverages) && value.itemAverages.every((item) => (
      isRecord(item) && typeof item.sku === 'string' && typeof item.productName === 'string' &&
      typeof item.quantity === 'number' && isAmount(item.averageUnitPrice)
    ))
}

/** Checks a complete date-range report before rendering it. */
function isReport(value: unknown): value is Report {
  return isRecord(value) && typeof value.from === 'string' && typeof value.to === 'string' &&
    isReportGroup(value.sales) && isReportGroup(value.purchases)
}

/** Renders one section of the report and links to transaction details. */
function ReportSection({ title, kind, group, onSelect, selection, detail, detailError }: {
  title: string
  kind: Selection['kind']
  group: ReportGroup
  onSelect: (selection: Selection) => void
  selection: Selection | null
  detail: Transaction | null
  detailError: string
}) {
  return (
    <section className="sales-history" aria-label={`${title} report`}>
      <h2>{title}</h2>
      <p className="help-text">{group.count} {kind === 'sales' ? 'sales' : 'receipts'}</p>
      <div className="table-wrapper">
        <table>
          <thead><tr>
            <th scope="col">Date</th><th scope="col">{kind === 'sales' ? 'Order' : 'Receipt'}</th><th scope="col">Company</th>
            <th scope="col">Before tax</th><th scope="col">Tax</th><th scope="col">After tax</th>
          </tr></thead>
          <tbody>
            {group.transactions.length === 0 && (
              <tr><td className="empty-state" colSpan={6}>No {kind} in this date range.</td></tr>
            )}
            {group.transactions.map((transaction) => (
              <Fragment key={transaction.id}>
                <tr>
                  <td>{transaction.date}</td>
                  <td><button type="button" aria-expanded={selection?.kind === kind && selection.id === transaction.id}
                    aria-controls={selection?.kind === kind && selection.id === transaction.id ? `report-${kind}-detail-${transaction.id}` : undefined}
                    onClick={() => onSelect({ kind, id: transaction.id })}>{transaction.reference}</button></td>
                  <td>{transaction.company ?? 'Not recorded'}</td>
                  <td>{formatAmount(transaction.subtotal)}</td><td>{formatAmount(transaction.tax)}</td>
                  <td>{formatAmount(transaction.total)}</td>
                </tr>
                {selection?.kind === kind && selection.id === transaction.id && (
                  <tr className="sheet-detail-row">
                    <td colSpan={6}>
                      <div id={`report-${kind}-detail-${transaction.id}`}>
                        {!detail && !detailError && <p role="status">Loading transaction details…</p>}
                        {detailError && <p className="message error-message" role="alert">{detailError} Select the sheet again to retry.</p>}
                        {detail && <TransactionDetail transaction={detail} kind={kind} />}
                      </div>
                    </td>
                  </tr>
                )}
              </Fragment>
            ))}
          </tbody>
          <tfoot>
            <tr><th scope="row" colSpan={3}>Total</th>
              <td>{formatAmount(group.subtotal)}</td><td>{formatAmount(group.tax)}</td>
              <td>{formatAmount(group.total)}</td>
            </tr>
          </tfoot>
        </table>
      </div>
      <h3>Average price by item</h3>
      <div className="table-wrapper">
        <table>
          <thead><tr>
            <th scope="col">Product</th><th scope="col">Product ID</th>
            <th scope="col">Quantity</th><th scope="col">Average unit price</th>
          </tr></thead>
          <tbody>
            {group.itemAverages.length === 0 && (
              <tr><td className="empty-state" colSpan={4}>No items in this date range.</td></tr>
            )}
            {group.itemAverages.map((item) => (
              <tr key={item.sku}>
                <td>{item.productName}</td><td>{item.sku}</td>
                <td>{item.quantity}</td><td>{formatAmount(item.averageUnitPrice)}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </section>
  )
}

/** Renders date selection, separate sales and purchase summaries, and transaction details. */
function TransactionReport({ onSessionExpired, revision }: ReportProps) {
  const [from, setFrom] = useState('')
  const [to, setTo] = useState('')
  const [report, setReport] = useState<Report | null>(null)
  const [loadedRevision, setLoadedRevision] = useState(revision)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const [selection, setSelection] = useState<Selection | null>(null)
  const [detail, setDetail] = useState<Transaction | null>(null)
  const [detailError, setDetailError] = useState('')
  const request = useRef<AbortController | null>(null)
  const currentReport = loadedRevision === revision && report?.from === from && report.to === to ? report : null

  // Cancels the report request when this panel closes.
  useEffect(() => () => request.current?.abort(), [])

  // Loads details for a selected transaction while the displayed report is current.
  useEffect(() => {
    if (!selection || !currentReport) return
    const controller = new AbortController()
    fetch(`/api/${selection.kind}/${selection.id}`, { signal: controller.signal })
      .then(async (response) => {
        if (response.status === 401) {
          onSessionExpired()
          return
        }
        if (!response.ok) throw new Error(await readErrorMessage(response))
        const payload: unknown = await response.json()
        const transaction = parseTransaction(payload, selection.kind)
        if (!controller.signal.aborted) setDetail(transaction)
      })
      .catch((failure: unknown) => {
        if (!controller.signal.aborted) {
          setDetailError(failure instanceof Error ? failure.message : 'Unable to load transaction details.')
        }
      })
    return () => controller.abort()
  }, [selection, currentReport, onSessionExpired])

  /** Loads a report for the inclusive range selected by the user. */
  async function handleSubmit(event: FormEvent<HTMLFormElement>): Promise<void> {
    event.preventDefault()
    if (!from || !to || from > to) {
      setError('Choose a valid date range with the start on or before the end.')
      return
    }
    request.current?.abort()
    const controller = new AbortController()
    request.current = controller
    setBusy(true)
    setError('')
    setReport(null)
    setSelection(null)
    setDetail(null)
    setDetailError('')
    try {
      const parameters = new URLSearchParams({ from, to })
      const response = await fetch(`/api/reports/transactions?${parameters}`, { signal: controller.signal })
      if (response.status === 401) {
        onSessionExpired()
        return
      }
      if (!response.ok) throw new Error(await readErrorMessage(response))
      const payload: unknown = await response.json()
      if (!isReport(payload) || payload.from !== from || payload.to !== to) {
        throw new Error('The server returned an unexpected transaction report.')
      }
      if (!controller.signal.aborted) {
        setReport(payload)
        setLoadedRevision(revision)
      }
    } catch (failure: unknown) {
      if (!controller.signal.aborted) {
        setError(failure instanceof Error ? failure.message : 'Unable to load the transaction report.')
      }
    } finally {
      if (!controller.signal.aborted) setBusy(false)
    }
  }

  /** Opens or closes a report row and allows failed detail requests to be retried. */
  function selectTransaction(value: Selection): void {
    if (selection?.kind === value.kind && selection.id === value.id && !detailError) {
      setSelection(null)
      setDetail(null)
      return
    }
    setDetail(null)
    setDetailError('')
    setSelection(value)
  }

  return (
    <div className="import-panel">
      <h2>Date-range report</h2>
      <p className="help-text">
        Dates are inclusive. Sales and purchases use their sheet date; older transactions without a
        sheet date use their recorded UTC date. Item averages are weighted by quantity and exclude tax.
      </p>
      <form className="report-form" onSubmit={handleSubmit}>
        <label>Start date <input type="date" value={from} onChange={(event) => setFrom(event.currentTarget.value)} required /></label>
        <label>End date <input type="date" value={to} onChange={(event) => setTo(event.currentTarget.value)} required /></label>
        <button className="primary-button" type="submit" disabled={busy}>{busy ? 'Loading…' : 'Show report'}</button>
      </form>
      {error && <p className="message error-message" role="alert">{error}</p>}
      {report && !currentReport && (
        <p className="message error-message" role="status">
          {loadedRevision !== revision
            ? 'Inventory changed. Run the report again to refresh it.'
            : 'Dates changed. Run the report again to refresh it.'}
        </p>
      )}
      {currentReport && (
        <>
          <p className="help-text">Results: {currentReport.from} through {currentReport.to}</p>
          <ReportSection title="Sales" kind="sales" group={currentReport.sales} onSelect={selectTransaction}
            selection={selection} detail={detail} detailError={detailError} />
          <ReportSection title="Purchases" kind="purchases" group={currentReport.purchases} onSelect={selectTransaction}
            selection={selection} detail={detail} detailError={detailError} />
        </>
      )}
    </div>
  )
}

export default TransactionReport
