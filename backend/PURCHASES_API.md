# Purchase receipts API

All endpoints require an authenticated session. POST requests also require a CSRF token.
Catalog and receipt unit prices are **pre-tax purchase costs**.

## Create and retrieve

`POST /api/purchases` accepts JSON and returns HTTP 201:

```json
{"receiptNumber":"R-1","items":[{"sku":"A","name":"Paper","category":"Office","quantity":2,"unitPrice":0.25}]}
```

`name` and `category` can be omitted or blank for an existing SKU. They are required
for a new SKU. The response has this shape; `GET /api/purchases/{id}` returns the same
shape and `GET /api/purchases` returns an array ordered by descending ID:

```json
{"id":1,"receiptNumber":"R-1","createdAt":"2026-12-25T16:00:00Z","subtotal":0.50,"taxRate":0.13,"tax":0.07,"total":0.57,"items":[{"sku":"A","productName":"Paper","category":"Office","quantity":2,"unitPrice":0.25,"lineTotal":0.50,"specification":null,"tax":0.07,"totalAfterTax":0.57,"exactAmounts":{"unitPrice":"0.25","lineTotal":"0.50","tax":"0.07","totalAfterTax":"0.57"}}],"company":null,"purchaseDate":null,"exactAmounts":{"subtotal":"0.50","tax":"0.07","total":"0.57"}}
```

The receipt number is trimmed, case-sensitive, unique, and at most 100 characters.
Each receipt requires at least one item. SKUs are trimmed and normalized case-insensitively
as in the catalog (up to 64 characters); duplicate SKUs in one receipt are rejected.
Quantity must be a positive 32-bit integer. Prices are non-negative with at most two
fractional digits and ten integer digits. Names and categories have maximum lengths of
200 and 100 characters. Supplied values for existing products are validated but never
overwrite their catalog names or categories. Line totals are quantity multiplied by
unit price. Tax is 13% of each receipt subtotal rounded HALF_UP to cents; the tax rate,
name, category, SKU, and price are snapshotted for history.
Optional JSON fields `company`, `purchaseDate` (ISO date), and item `specification`
are also snapshotted. Company is limited to 200 characters and specification to 500.
Legacy and omitted values remain null; no business date or company is invented.
Reports may use `createdAt`'s UTC date as a documented
fallback for a missing purchase date. Line tax is the difference between successive
cumulative receipt subtotals multiplied by the stored rate and rounded HALF_UP to cents.
Thus the line taxes add to the receipt tax without changing historical totals.
The receipt's `exactAmounts` object contains `subtotal`, `tax`, and `total`, and each
line's contains `unitPrice`, `lineTotal`, `tax`, and `totalAfterTax`. These are plain
decimal strings for lossless display, including amounts beyond JavaScript's safe integer
range in cents. Existing numeric fields remain available unchanged.

## Import

`POST /api/purchases/import` accepts `multipart/form-data` with a `file` CSV part.
The following headers are required, case-insensitive, and may be reordered:

```csv
receiptNumber,sku,name,category,quantity,unitPrice
R-1,A,Paper,Office,2,0.25
R-2,A,,,3,0.50
```

Rows are grouped by trimmed, case-sensitive receipt number. Receipts are processed in
first-seen receipt order, and lines in their order within each receipt. A new SKU's
first processed line must supply name and category; later receipts may use blank values.
This applies even when rows for different receipts are interleaved. The catalog quantity
is incremented, and its unit price becomes the cost of the last processed line for that
SKU. All receipts, new products, and stock changes commit together or roll back together.
Product imports replace quantities, and serialize with purchases and sales for existing
products; a concurrent new-SKU insertion conflict must be retried.

The HTTP 200 import response is `{"receiptsCreated":2,"linesProcessed":2,"receipts":[...]}`,
where each array entry has the receipt response shape above.

### Detailed purchase sheet

Alternatively, import the following case-insensitive, reorderable headers (`category`
and `specification` are optional); all other shown headers are required even when their
values may be blank. Legacy-only and detailed-only column names cannot be mixed in one
file, preventing sheet details from being silently ignored:

```csv
company,date,orderId,productId,productName,specification,quantity,unitPrice,totalPriceBeforeTax,tax,totalPriceAfterTax
Acme,2026-12-25,R-1,A,Paper,Letter,2,0.25,0.50,0.07,0.57
SUMMARY,,,,,,,,0.50,0.07,0.57
```

`orderId` maps to `receiptNumber`, `productId` to SKU, and `productName` to the
line name. Company, an ISO `date`, product name, quantity and unit price are
required on every detailed row; specification may be absent or blank. Dates must use
`yyyy-MM-dd` with a year from 0001 through 9999. If a new SKU's category is
absent or blank, the catalog category is `Uncategorized`.
Existing catalog names and categories are not overwritten. A supplied detailed product
name is saved as the line snapshot, including for existing SKUs. Rows of an order
must have the same company and date. Interleaved orders and lines retain first-seen
receipt order and per-receipt row order. The obsolete `unit` column is rejected; remove
it from older sheets before importing them.

The three money values on ordinary rows can be blank; otherwise each must equal the
server-calculated line total, cumulative-allocated tax, or after-tax total respectively.
The optional final summary row has `company=SUMMARY` (case-insensitive), a blank
`orderId`, all other non-money columns blank, and all three money values required and
equal to the sum of the receipt totals. It is never imported. A company named SUMMARY
with a nonblank order ID is an ordinary purchase row. Mismatches and misplaced or malformed summaries reject the entire batch
with the offending CSV record number. All imports remain atomic.

## Errors

Business errors use `{"code":"INVALID_PURCHASE","message":"...","row":null}`.
`row` is a one-based CSV record number when applicable, otherwise null.

| HTTP | Code | Meaning |
|---|---|---|
| 400 | `INVALID_PURCHASE` | Invalid field, CSV, duplicate SKU in a receipt, missing new-product details, or total out of range |
| 404 | `PURCHASE_NOT_FOUND` | Receipt ID does not exist |
| 409 | `DUPLICATE_RECEIPT` | Receipt number already exists |
| 409 | `STOCK_OVERFLOW` | Adding stock exceeds the 32-bit quantity limit |
| 409 | `SKU_CONFLICT` | A new SKU was inserted concurrently; retry the entire request |

Malformed JSON, missing multipart parts, invalid path types, and other framework errors
retain Spring's standard responses. Unauthenticated requests receive 401; missing or
invalid CSRF tokens on state-changing requests receive 403.
