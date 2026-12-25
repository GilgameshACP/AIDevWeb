/** File summary: Implements inventory, transaction imports, and date-range reporting. */
import { useEffect, useRef, useState } from 'react'
import type { ChangeEvent, FormEvent } from 'react'
import { fetchCsrfToken } from './auth'
import { isRecord, readErrorMessage } from './apiErrors'
import Sales from './Sales'
import Purchases from './Purchases'
import TransactionReport from './TransactionReport'
import './App.css'

type AppProps = {
  onSessionExpired: () => void
}

class SessionExpiredError extends Error {}

type Product = {
  sku: string
  name: string
  category: string
  quantity: number
  unitPrice: number | string
}

type ProductPage = {
  content: Product[]
  totalElements: number
  totalPages: number
  number: number
}

type ImportResult = {
  processed: number
  created: number
  updated: number
}

/** Validates a product returned by the backend before rendering it. */
function isProduct(value: unknown): value is Product {
  return (
    isRecord(value) &&
    typeof value.sku === 'string' &&
    typeof value.name === 'string' &&
    typeof value.category === 'string' &&
    typeof value.quantity === 'number' &&
    (typeof value.unitPrice === 'number' || typeof value.unitPrice === 'string')
  )
}

/** Validates the paginated product response returned by Spring Data. */
function isProductPage(value: unknown): value is ProductPage {
  return (
    isRecord(value) &&
    Array.isArray(value.content) &&
    value.content.every(isProduct) &&
    typeof value.totalElements === 'number' &&
    typeof value.totalPages === 'number' &&
    typeof value.number === 'number'
  )
}

/** Validates the successful CSV import response. */
function isImportResult(value: unknown): value is ImportResult {
  return (
    isRecord(value) &&
    typeof value.processed === 'number' &&
    typeof value.created === 'number' &&
    typeof value.updated === 'number'
  )
}

/** Loads a page of products using the catalog API. */
async function fetchProducts(
  query: string,
  page: number,
  signal: AbortSignal,
): Promise<ProductPage> {
  const parameters = new URLSearchParams({ page: String(page), size: '20' })
  if (query.trim()) {
    parameters.set('q', query.trim())
  }

  const response = await fetch(`/api/products?${parameters}`, { signal })
  if (response.status === 401) {
    throw new SessionExpiredError('Your session has expired.')
  }
  if (!response.ok) {
    throw new Error(await readErrorMessage(response))
  }

  const payload: unknown = await response.json()
  if (!isProductPage(payload)) {
    throw new Error('The server returned an unexpected product list.')
  }
  return payload
}

/** Formats a product price as USD. */
function formatPrice(price: Product['unitPrice']): string {
  const numericPrice = typeof price === 'string' ? Number(price) : price
  return new Intl.NumberFormat('en-US', {
    style: 'currency',
    currency: 'USD',
  }).format(numericPrice)
}

/** Renders the searchable inventory and CSV upload controls. */
function App({ onSessionExpired }: AppProps) {
  const [query, setQuery] = useState('')
  const [page, setPage] = useState(0)
  const [refreshKey, setRefreshKey] = useState(0)
  const [products, setProducts] = useState<Product[]>([])
  const [totalProducts, setTotalProducts] = useState(0)
  const [totalPages, setTotalPages] = useState(0)
  const [selectedFile, setSelectedFile] = useState<File | null>(null)
  const [isLoading, setIsLoading] = useState(true)
  const [isImporting, setIsImporting] = useState(false)
  const [loadError, setLoadError] = useState('')
  const [importError, setImportError] = useState('')
  const [importMessage, setImportMessage] = useState('')
  const [showSales, setShowSales] = useState(false)
  const [showPurchases, setShowPurchases] = useState(false)
  const [showReport, setShowReport] = useState(false)
  const fileInput = useRef<HTMLInputElement>(null)

  // Reloads the current page when search terms, pagination, or imports change.
  useEffect(() => {
    const controller = new AbortController()
    const timeout = window.setTimeout(() => {
      setIsLoading(true)
      setLoadError('')
      fetchProducts(query, page, controller.signal)
        .then((result) => {
          setProducts(result.content)
          setTotalProducts(result.totalElements)
          setTotalPages(result.totalPages)
        })
        .catch((error: unknown) => {
          if (!controller.signal.aborted) {
            if (error instanceof SessionExpiredError) {
              onSessionExpired()
              return
            }
            setLoadError(
              error instanceof Error ? error.message : 'Unable to load products.',
            )
            setProducts([])
            setTotalProducts(0)
            setTotalPages(0)
          }
        })
        .finally(() => {
          if (!controller.signal.aborted) {
            setIsLoading(false)
          }
        })
    }, 200)

    return () => {
      window.clearTimeout(timeout)
      controller.abort()
    }
  }, [query, page, refreshKey, onSessionExpired])

  /** Updates the search and returns to the first result page. */
  function handleSearchChange(event: ChangeEvent<HTMLInputElement>): void {
    setQuery(event.currentTarget.value)
    setPage(0)
  }

  /** Stores the selected CSV file and clears any previous import messages. */
  function handleFileChange(event: ChangeEvent<HTMLInputElement>): void {
    setSelectedFile(event.currentTarget.files?.[0] ?? null)
    setImportError('')
    setImportMessage('')
  }

  /** Uploads the selected CSV and refreshes the catalog after a successful import. */
  async function handleImport(event: FormEvent<HTMLFormElement>): Promise<void> {
    event.preventDefault()
    if (!selectedFile) {
      setImportError('Choose a CSV file before importing.')
      return
    }

    setIsImporting(true)
    setImportError('')
    setImportMessage('')
    const formData = new FormData()
    formData.append('file', selectedFile)

    try {
      const csrf = await fetchCsrfToken()
      const response = await fetch('/api/products/import', {
        method: 'POST',
        body: formData,
        headers: { [csrf.headerName]: csrf.token },
      })
      if (response.status === 401) {
        onSessionExpired()
        return
      }
      if (!response.ok) {
        throw new Error(await readErrorMessage(response))
      }

      const payload: unknown = await response.json()
      if (!isImportResult(payload)) {
        throw new Error('The server returned an unexpected import summary.')
      }

      setImportMessage(
        `${payload.processed} rows processed: ${payload.created} created, ${payload.updated} updated.`,
      )
      setSelectedFile(null)
      if (fileInput.current) {
        fileInput.current.value = ''
      }
      setPage(0)
      setRefreshKey((currentKey) => currentKey + 1)
    } catch (error: unknown) {
      setImportError(
        error instanceof Error ? error.message : 'Unable to import the selected file.',
      )
    } finally {
      setIsImporting(false)
    }
  }

  return (
    <main className="app-shell">
      <header className="topbar">
        <a className="brand" href="/" aria-label="Stockroom home">
          <span className="brand-mark" aria-hidden="true">S</span>
          <span>stockroom</span>
        </a>
        <span className="topbar-label">INVENTORY WORKSPACE</span>
      </header>

      <section className="page-heading" aria-labelledby="page-title">
        <div>
          <p className="eyebrow">CATALOG MANAGEMENT</p>
          <h1 id="page-title">Product inventory</h1>
          <p className="page-description">
            Keep your catalog up to date and find the products you need.
          </p>
        </div>
        <a className="sample-link" href="/sample-products.csv" download>
          Download sample CSV
        </a>
      </section>

      <section className="import-panel" aria-labelledby="import-title">
        <div className="panel-heading">
          <div className="panel-icon" aria-hidden="true">↑</div>
          <div>
            <h2 id="import-title">Import products</h2>
            <p>Upload a CSV to add products or update existing SKUs.</p>
          </div>
        </div>
        <form className="import-form" onSubmit={handleImport}>
          <label className="file-picker">
            <span className="file-picker-label">
              {selectedFile ? selectedFile.name : 'Choose a CSV file'}
            </span>
            <input
              ref={fileInput}
              type="file"
              accept=".csv,text/csv"
              onChange={handleFileChange}
            />
          </label>
          <button className="primary-button" type="submit" disabled={!selectedFile || isImporting}>
            {isImporting ? 'Importing…' : 'Upload and import'}
          </button>
        </form>
        <p className="help-text">
          Required columns: SKU, name, category, quantity, and unitPrice (purchase price before
          tax). Invalid files are not applied. Importing an existing SKU replaces its stock quantity.
        </p>
        {importMessage && <p className="message success-message" role="status">{importMessage}</p>}
        {importError && <p className="message error-message" role="alert">{importError}</p>}
      </section>

      <section className="sales-section" aria-label="Sales management">
        <button className="primary-button" type="button" onClick={() => setShowSales(!showSales)}
          aria-expanded={showSales}>
          {showSales ? 'Hide sales sheets' : 'Manage sales sheets'}
        </button>
        {showSales && (
          <Sales
            onSessionExpired={onSessionExpired}
            onImported={() => setRefreshKey((currentKey) => currentKey + 1)}
          />
        )}
      </section>

      <section className="sales-section" aria-label="Purchase management">
        <button className="primary-button" type="button" onClick={() => setShowPurchases(!showPurchases)}
          aria-expanded={showPurchases}>
          {showPurchases ? 'Hide purchase receipts' : 'Manage purchase receipts'}
        </button>
        {showPurchases && (
          <Purchases
            onSessionExpired={onSessionExpired}
            onImported={() => setRefreshKey((currentKey) => currentKey + 1)}
          />
        )}
      </section>

      <section className="sales-section" aria-label="Transaction reporting">
        <button className="primary-button" type="button" onClick={() => setShowReport(!showReport)}
          aria-expanded={showReport}>
          {showReport ? 'Hide date-range report' : 'View date-range report'}
        </button>
        {showReport && <TransactionReport onSessionExpired={onSessionExpired} revision={refreshKey} />}
      </section>

      <section className="catalog-section" aria-labelledby="catalog-title">
        <div className="catalog-heading">
          <div>
            <h2 id="catalog-title">Products</h2>
            <p className="result-count">
              {isLoading ? 'Loading catalog…' : `${totalProducts} products`}
            </p>
          </div>
          <label className="search-box">
            <span className="search-icon" aria-hidden="true">⌕</span>
            <span className="visually-hidden">Search products</span>
            <input
              type="search"
              value={query}
              onChange={handleSearchChange}
              placeholder="Search SKU, name, or category"
            />
          </label>
        </div>

        {loadError && <p className="message error-message" role="alert">{loadError}</p>}
        <div className="table-wrapper">
          <table>
            <thead>
              <tr>
                <th scope="col">Product</th>
                <th scope="col">SKU</th>
                <th scope="col">Category</th>
                <th scope="col">In stock</th>
                <th scope="col" className="price-column">Purchase price</th>
              </tr>
            </thead>
            <tbody>
              {!isLoading && !loadError && products.length === 0 && (
                <tr>
                  <td className="empty-state" colSpan={5}>
                    No products found. Try another search or import a CSV.
                  </td>
                </tr>
              )}
              {products.map((product) => (
                <tr key={product.sku}>
                  <td className="product-name">{product.name}</td>
                  <td><span className="sku-tag">{product.sku}</span></td>
                  <td>{product.category}</td>
                  <td>
                    <span className={product.quantity > 0 ? 'stock-value' : 'stock-value out-of-stock'}>
                      {product.quantity}
                    </span>
                  </td>
                  <td className="price-column">{formatPrice(product.unitPrice)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>

        <div className="pagination">
          <span>
            {totalProducts === 0 ? 'No results' : `Page ${page + 1} of ${Math.max(totalPages, 1)}`}
          </span>
          <div className="pagination-actions">
            <button
              type="button"
              onClick={() => setPage((currentPage) => Math.max(currentPage - 1, 0))}
              disabled={page === 0 || isLoading}
            >
              Previous
            </button>
            <button
              type="button"
              onClick={() => setPage((currentPage) => currentPage + 1)}
              disabled={page + 1 >= totalPages || isLoading}
            >
              Next
            </button>
          </div>
        </div>
      </section>

      <footer className="page-footer">Stockroom · Product catalog</footer>
    </main>
  )
}

export default App
