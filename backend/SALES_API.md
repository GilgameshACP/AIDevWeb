# Sales API

Sales endpoints use the existing authenticated session and CSRF protection. State-changing
requests require a CSRF token. Product `unitPrice` remains the purchasing price; the sales
`unitPrice` is the selling price before tax.

## Create and retrieve

`POST /api/sales` accepts JSON:

```json
{"orderNumber":"ORD-1","items":[{"sku":"SKU-1","quantity":2,"unitPrice":12.50}]}
```

It returns HTTP 201 and a sale. `GET /api/sales/{id}` returns the same shape with HTTP 200;
`GET /api/sales` returns an array of sales ordered by descending ID. Amounts are JSON numbers:

```json
{
  "id": 1,
  "orderNumber": "ORD-1",
  "createdAt": "2026-12-25T16:00:00Z",
  "subtotal": 25.00,
  "taxRate": 0.13,
  "tax": 3.25,
  "total": 28.25,
  "items": [
    {"sku":"SKU-1","productName":"Name","category":"Category","quantity":2,
     "purchaseUnitPrice":5.00,"unitPrice":12.50,"lineTotal":25.00}
  ]
}
```

The order number is required, trimmed, case-sensitive, unique, and at most 100 characters.
Each order requires at least one item. SKUs are trimmed and case-insensitive, up to 64
characters; duplicate SKUs within one order are rejected. Quantity must be a positive
32-bit integer. Selling prices must be non-negative, have at most two fractional digits,
and fit 10 integer digits. Catalog product names, categories, SKUs, and purchasing prices
are snapshotted. Each line total is quantity times selling price. `taxRate` is the
snapshotted fractional rate used for that sale (currently 0.13, meaning 13%); order tax is
the subtotal multiplied by that rate, rounded to cents using HALF_UP, and total is subtotal
plus tax. The rate is not supplied in requests and is retained even if the application's rate
changes later.

## CSV import

`POST /api/sales/import` accepts `multipart/form-data` with a `file` part. CSV headers are
case-insensitive, may be reordered, and must include:

```csv
orderNumber,sku,quantity,unitPrice
ORD-1,SKU-1,2,12.50
ORD-1,SKU-2,1,7.00
ORD-2,SKU-1,1,13.00
```

Rows with the same trimmed, case-sensitive order number form one order; duplicate SKUs
within that order are rejected. The response is HTTP 200:

```json
{"ordersCreated":2,"linesProcessed":3,"orders":[{"id":1,"orderNumber":"ORD-1","createdAt":"2026-12-25T16:00:00Z","subtotal":32.00,"taxRate":0.13,"tax":4.16,"total":36.16,"items":[{"sku":"SKU-1","productName":"Name","category":"Category","quantity":2,"purchaseUnitPrice":5.00,"unitPrice":12.50,"lineTotal":25.00},{"sku":"SKU-2","productName":"Other","category":"Category","quantity":1,"purchaseUnitPrice":3.00,"unitPrice":7.00,"lineTotal":7.00}]},{"id":2,"orderNumber":"ORD-2","createdAt":"2026-12-25T16:00:00Z","subtotal":13.00,"taxRate":0.13,"tax":1.69,"total":14.69,"items":[{"sku":"SKU-1","productName":"Name","category":"Category","quantity":1,"purchaseUnitPrice":5.00,"unitPrice":13.00,"lineTotal":13.00}]}]}
```

All orders and inventory changes in an upload commit together or roll back together.
Product CSV imports replace inventory quantities and serialize with sales on existing
products; whichever transaction executes last determines the resulting quantity.

## Errors

Sales business errors use `{"code":"INVALID_SALE","message":"...","row":null}`.
`row` is a one-based CSV record number where applicable, otherwise `null`. The first
encountered business error is returned:

| HTTP | Code | Meaning |
|---|---|---|
| 400 | `INVALID_SALE` | Invalid fields, CSV, unknown SKU, duplicate SKU in an order, or total outside supported range |
| 404 | `SALE_NOT_FOUND` | No sale with that ID |
| 409 | `DUPLICATE_ORDER` | Order number already recorded |
| 409 | `INSUFFICIENT_STOCK` | Available inventory cannot fulfill a line |

Malformed JSON, a missing multipart part, invalid path types, upload size limits, and other
framework errors retain Spring's normal error responses. Unauthenticated requests receive
401, and state-changing requests without a valid CSRF token receive 403.
