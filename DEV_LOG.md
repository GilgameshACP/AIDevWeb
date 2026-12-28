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

## 2026-12-24 — React inventory interface

- Added a React and TypeScript inventory screen with paginated search, CSV upload, import summaries, and row validation feedback.
- Configured Vite to proxy API requests to the Spring Boot backend and added a downloadable sample CSV.
- Verification: `Set-Location frontend; npm.cmd run build` and `npm.cmd run lint` — passed.
- Verification: `Set-Location backend; .\gradlew.bat test` — passed.

## 2026-12-24 — Local Docker Compose stack

- Added multi-stage images for the Spring Boot backend and React frontend, with Nginx routing `/api` requests to the backend.
- Added PostgreSQL with a persistent volume, database readiness checks, and a required local password; documented the local-only setup.
- Verification: built and started an isolated Compose stack, imported the sample CSV, searched through the frontend proxy, and confirmed data persisted across a restart.

## 2026-12-24 — Local Compose password configuration

- Documented and ignored the root `.env` file so local database credentials stay out of version control.

## 2026-12-24 — Backend regression coverage

- Expanded CSV validation, normalization, numeric-boundary, duplicate-SKU, search, pagination, and HTTP contract tests.
- Fixed BOM-prefixed headers with whitespace and report malformed CSV syntax as a validation error.
- Verification: `Set-Location backend; .\gradlew.bat test` — passed.

## 2026-12-24 — React behavior tests

- Added Vitest and React Testing Library coverage for search, pagination, CSV upload, validation feedback, and server failures.
- Verification: `Set-Location frontend; npm.cmd test`, `npm.cmd run build`, and `npm.cmd run lint` — passed.

## 2026-12-24 — Test plan

- Documented the test layers, coverage matrix, commands, manual Docker smoke procedure, limitations, and completion criteria in `TEST_PLAN.md`.

## 2026-12-24 — Backend account authentication

- Added session-based sign-in and sign-out for one configured local account, requiring authentication for the catalog and CSRF tokens for state-changing requests.
- Added integration coverage for login, logout, session rotation, CSRF, and authenticated imports.
- Verification: `Set-Location backend; .\gradlew.bat test` — passed.

## 2026-12-24 — Authentication interface

- Added React sign-in, session-expiration handling, sign-out, and CSRF-protected imports.
- Verification: `Set-Location frontend; npm.cmd test`, `npm.cmd run build`, and `npm.cmd run lint` — passed.

## 2026-12-24 — Local authenticated Compose setup

- Wired required local account credentials into Compose and documented configuration, test coverage, and development-only limitations.
- Verification: an isolated Compose stack passed anonymous-access denial, CSRF login, authenticated CSV import and search, and logout against PostgreSQL.

## 2026-12-24 — Database-backed accounts

- Added Flyway migrations for the existing product catalog and a database-backed account table; existing catalogs are baselined without deleting records.
- Replaced the in-memory account with a case-insensitive database lookup and one-time bootstrap storing a password hash.
- Verification: backend tests passed; an isolated populated PostgreSQL catalog survived migration and restart, and its initial account continued to authenticate after bootstrap settings changed.

## 2026-12-24 — Account registration API

- Added CSRF-protected signup with case-insensitive unique usernames, password hashing, input validation, and duplicate-conflict handling.
- Made initial-account bootstrap optional when users will register themselves.
- Verification: `Set-Location backend; .\gradlew.bat test` — passed.

## 2026-12-24 — Signup interface

- Added account creation with password confirmation, server validation feedback, and a return to sign-in after registration.
- Verification: `Set-Location frontend; npm.cmd test`, `npm.cmd run build`, and `npm.cmd run lint` — passed.

## 2026-12-24 — Signup documentation and system checks

- Documented shared-catalog behavior, registration rules, optional bootstrap credentials, and local-only limitations.
- Verification: isolated PostgreSQL Compose stacks passed signup on both a migrated catalog and a fresh database; registered accounts persisted across restart.

## 2026-12-24 — GitHub Actions CI

- Added independent backend, frontend, and container-build checks for `master` pushes and pull requests.
- Pinned Actions to commit SHAs and verified the project checks and image builds locally.
- No deployment or production credentials are configured.

## 2026-12-25 — Sales sheets and purchasing prices

- Reinterpreted catalog unit prices as pre-tax purchasing prices and retained the existing CSV/API field.
- Added atomic sales-sheet imports, stock deductions, order history and historical product, price, and tax-rate snapshots. Sales tax is fixed at 13% per order.
- Added authenticated sales APIs, a sales workspace, a schema migration, and regression coverage for validation, rollback, concurrency, and the interface.
- Verification: backend tests and frontend tests, build, and lint passed. PostgreSQL/Compose smoke testing was not run because Docker's engine was unavailable.

## 2026-12-25 — Sales PostgreSQL smoke check

- Rebuilt and started the local Compose stack; sales migrations applied to the existing database.
- Verified sales import, 13% tax rounding, stock updates, order history, duplicate protection, and atomic rollback against an isolated PostgreSQL database. The order and stock persisted across container restarts.

## 2026-12-25 — Purchase receipts and replenishment

- Added atomic purchase-sheet imports that replenish existing SKUs, create new products, and retain receipt, price, and 13% tax snapshots.
- Added purchase history and details to the workspace, reusing the sales-sheet interface and refreshing the catalog after imports.
- Verification: backend and frontend tests, frontend build and lint passed. An isolated PostgreSQL and Nginx stack verified existing-data migration, purchases, concurrent receipts, rollback, and persistence across restarts.
- Rebuilt the local Compose stack and applied the purchase migration to its existing database.

## 2026-12-25 — Transaction reports and detailed purchase sheets

- Added inclusive date-range reports with separate sales and purchase totals, per-transaction averages, and links to historical details.
- Expanded purchase sheets with company, purchase date, optional specification, unit, line amounts, and an optional validated summary; existing receipts and import formats remain supported.
- Preserved exact decimal amounts in report and detail displays while retaining existing numeric API fields.
- Verification: backend tests and frontend tests, build, and lint passed. An isolated PostgreSQL and Nginx stack verified migration of existing records, detailed and sample imports, date boundaries, rollback, proxy access, and persistence across restarts.
- Rebuilt the local Compose stack and applied the additive purchase migration to its existing database.

## 2026-12-25 — Sample transaction sheets

- Confirmed the purchase sample includes the detailed purchase columns and summary; added an optional, validated pre-tax line total to the sales sample.
- Verification: sales controller tests, frontend tests, build, and lint passed; checked sample columns and amounts.

## 2026-12-25 — Purchase quantities and fresh database

- Removed the separate purchase unit-of-measure field while retaining quantity and unit price. Updated the sample, API, interface, and schema migration.
- Verification: backend and frontend tests, frontend build and lint passed. An isolated PostgreSQL stack imported the updated sample successfully.
- Reset the local PostgreSQL database at the user's request; accounts, inventory, and transaction history were removed.

## 2026-12-25 — Detailed sales sheets

- Added customer, sale date, product specification, line taxes, and a validated summary to sales-sheet imports and history; the previous sales format remains supported.
- Updated date-range reports to use the sale date, with recorded UTC dates for older sales.
- Verification: backend and frontend tests, frontend build and lint passed. An isolated PostgreSQL stack verified migration, sample import, reporting, rollback, and persistence across restarts.

## 2026-12-28 — Item-average reports and sheet companies

- Replaced per-transaction averages in the report UI with quantity-weighted average unit prices for each SKU in the selected range; the original API fields remain available.
- Added company to sales and purchase sheet history rows in the UI.
- Verification: full backend and frontend tests, frontend build and lint passed.
