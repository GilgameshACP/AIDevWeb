# Development Log

## 2026-12-24 — Product catalog model and retrieval API

- Created the product entity with unique SKU, name, category, quantity, and unit price.
- Added paginated search across SKU, name, and category, plus lookup by SKU.
- Added integration tests using the existing in-memory H2 test database.
- Verification: `Set-Location backend; .\gradlew.bat test` — passed.

## 2026-12-24 — Atomic CSV product import

- Added multipart CSV import with required-column and row validation, case-normalized SKUs, and create-or-update behavior.
- Made imports all-or-nothing: invalid files report row errors and do not change product records.
- Added a sample product CSV and API documentation.
- Verification: `Set-Location backend; .\gradlew.bat test` — passed.

## 2026-12-24 — Product API integration tests

- Added HTTP-level tests for product search, successful CSV imports, and row-level validation responses.
- Verification: `Set-Location backend; .\gradlew.bat test` — passed.

## 2026-12-24 — Database schema initialization

- Enabled Hibernate schema updates so the PostgreSQL application creates the product table on startup.
- Verification: `Set-Location backend; .\gradlew.bat test` — passed.
- Next: complete the React interface for importing and searching products.
