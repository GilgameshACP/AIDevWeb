/** File summary: Connects purchase receipts to the shared transaction workspace. */
import TransactionSheets from './TransactionSheets'

/** Renders purchase-sheet imports and purchase history. */
function Purchases(props: { onSessionExpired: () => void; onImported: () => void }) {
  return <TransactionSheets kind="purchases" {...props} />
}

export default Purchases
