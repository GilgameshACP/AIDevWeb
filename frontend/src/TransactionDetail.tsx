/** File summary: Displays historical sales and purchase line details with tax totals. */
import { formatAmount } from './transactionModels'
import type { Transaction, TransactionKind } from './transactionModels'

/** Renders a saved transaction with its historical line and tax details. */
function TransactionDetail({ transaction, kind }: { transaction: Transaction; kind: TransactionKind }) {
  const referenceLabel = kind === 'sales' ? 'Order' : 'Receipt'
  return (
    <section className="sales-detail" aria-label={`${referenceLabel} ${transaction.reference} details`}>
      <h2>{referenceLabel} {transaction.reference}</h2>
      <p className="help-text">
        Company: {transaction.company ?? 'Not recorded'} · {kind === 'sales' ? 'Sale' : 'Purchase'} date: {(
          kind === 'sales' ? transaction.saleDate : transaction.purchaseDate
        ) ?? 'Not recorded'}
      </p>
      <div className="table-wrapper">
        <table>
          <thead><tr>
            <th scope="col">Product</th><th scope="col">Product ID</th>
            <th scope="col">Specification</th>
            <th scope="col">Quantity</th><th scope="col">Purchase price</th>
            {kind === 'sales' && <th scope="col">Sale price</th>}
            <th scope="col">Before tax</th>
            <th scope="col">Tax</th><th scope="col">After tax</th>
          </tr></thead>
          <tbody>{transaction.items.map((item, index) => (
            <tr key={`${item.sku}-${index}`}>
              <td>{item.productName}</td><td>{item.sku}</td>
              <td>{item.specification ?? '—'}</td>
              <td>{item.quantity}</td>
              {kind === 'sales' && item.purchaseUnitPrice !== undefined
                ? <><td>{formatAmount(item.purchaseUnitPrice)}</td><td>{formatAmount(item.unitPrice)}</td></>
                : <td>{formatAmount(item.unitPrice)}</td>}
              <td>{formatAmount(item.lineTotal)}</td>
              <td>{item.tax === undefined ? '—' : formatAmount(item.tax)}</td>
              <td>{item.totalAfterTax === undefined ? '—' : formatAmount(item.totalAfterTax)}</td>
            </tr>
          ))}</tbody>
        </table>
      </div>
      <p className="help-text">Subtotal: {formatAmount(transaction.subtotal)} · Tax ({new Intl.NumberFormat('en-US', { style: 'percent', maximumFractionDigits: 4 }).format(Number(transaction.taxRate))}): {formatAmount(transaction.tax)} · Total: {formatAmount(transaction.total)}</p>
    </section>
  )
}

export default TransactionDetail
