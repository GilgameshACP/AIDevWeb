/** File summary: Connects the sales-sheet view to the shared transaction workspace. */
import TransactionSheets from './TransactionSheets'

/** Renders sales-sheet imports and sales history. */
function Sales(props: { onSessionExpired: () => void; onImported: () => void }) {
  return <TransactionSheets kind="sales" {...props} />
}

export default Sales
