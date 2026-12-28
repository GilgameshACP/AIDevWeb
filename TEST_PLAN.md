# Inventory Application Test Plan

## Objectives and scope

Verify that catalog data, sales sheets, and purchase receipts can be imported, validated, stored,
retrieved, and displayed without partial updates from an invalid CSV. Cover the Spring Boot
API and persistence, the React interaction flow, and the Docker integration
between the UI, API, and PostgreSQL. Tests must use synthetic data only.

## Test structure

| Layer | Location | Tools and isolation | Purpose |
| --- | --- | --- | --- |
| Backend application | `backend/src/test/java/com/example/aiproject/AiProjectApplicationTests.java` | JUnit, Spring Boot, in-memory H2 | Application context starts. |
| Catalog integration | `backend/src/test/java/com/example/aiproject/product/ProductCatalogServiceTests.java` | JUnit, Spring Boot, H2, transaction rollback | Validate search, import rules, persistence, and invalid-file atomicity. |
| HTTP integration | `backend/src/test/java/com/example/aiproject/product/ProductControllerTests.java` | Spring MockMvc, Spring Boot, H2, transaction rollback | Verify routing, status codes, JSON shape, and multipart uploads. |
| Sales integration | `backend\src\test\java\com\example\aiproject\sales` | Spring MockMvc, Spring Boot, H2, concurrent transactions | Verify sales, tax, historical snapshots, rollback, access controls, and concurrent inventory changes. |
| Purchase integration | `backend\src\test\java\com\example\aiproject\purchase` | Spring MockMvc, Spring Boot, H2, concurrent transactions | Verify replenishment, creation, historical snapshots, rollback, access controls, and concurrent inventory changes. |
| Transaction reports | `backend\src\test\java\com\example\aiproject\report` | Spring MockMvc, Spring Boot, H2 | Verify inclusive UTC boundaries, receipt dates, exact totals and averages, validation, and access controls. |
| Authentication integration | `backend/src/test/java/com/example/aiproject/security/AuthenticationTests.java` | Spring MockMvc, Spring Security, synthetic account | Verify session authentication, CSRF, session rotation, and logout. |
| Account persistence | `backend/src/test/java/com/example/aiproject/security/DatabaseAccountTests.java` | Spring Boot, H2, transaction rollback | Verify password hashing, canonical lookup, and one-time bootstrap. |
| Account signup | `backend/src/test/java/com/example/aiproject/security/AccountRegistrationTests.java` and `AccountRegistrationServiceTests.java` | Spring MockMvc, H2, Mockito | Verify registration, validation, password hashing, CSRF, and uniqueness conflicts. |
| Schema migration | `backend/src/test/java/com/example/aiproject/security/LegacySchemaMigrationTests.java` | Flyway, isolated H2 database | Verify a pre-existing catalog survives account migrations. |
| React behavior | `frontend/src/App.test.tsx` | Vitest, jsdom, React Testing Library, mocked `fetch` | Verify user interactions and presentation of API outcomes. |
| Sales interface | `frontend/src/Sales.test.tsx` and `App.test.tsx` | Vitest, jsdom, React Testing Library, mocked `fetch` | Verify import, error feedback, saved details, session expiry, and stock refresh. |
| Purchase interface | `frontend\src\Purchases.test.tsx` and `App.test.tsx` | Vitest, jsdom, React Testing Library, mocked `fetch` | Verify receipt import, saved details, rejection, and refreshed stock and products. |
| Report interface | `frontend\src\TransactionReport.test.tsx` and `transactionModels.test.ts` | Vitest, jsdom, React Testing Library, mocked `fetch` | Verify range selection, summaries, detail links, stale data, and exact decimal amounts. |
| React authentication | `frontend/src/AuthApp.test.tsx` | Vitest, jsdom, React Testing Library, mocked `fetch` | Verify sign-in, session expiration, sign-out, and token usage. |
| System smoke | Manual procedure below | Docker Compose, Nginx, PostgreSQL, browser | Check the actual containers and proxy together. Not currently automated. |

Some test methods exercise several invalid inputs. The backend tests
use H2, not PostgreSQL; mocked browser requests do not test a real network or
browser rendering.

## Automated coverage matrix

| ID | Area and inputs | Expected result | Status |
| --- | --- | --- | --- |
| B01 | Application context startup | Spring application starts with the H2 test configuration. | Automated |
| B02 | Blank and partial case-insensitive catalog search; pagination | Matching products and correct page totals are returned. | Automated |
| B03 | Existing and missing SKU lookup | Case-insensitive match returns the product; a missing SKU returns HTTP 404. | Automated |
| B04 | New and existing SKUs in one file; quoted commas | Correct products are created or updated and summary counts match. | Automated |
| B05 | Reordered, mixed-case headers; UTF-8 BOM; surrounding whitespace | Required columns are recognized and product fields are normalized. | Automated |
| B06 | Zero and maximum supported quantity and price; reimport | Boundary values persist, and reimport updates rather than duplicates a SKU. | Automated |
| B07 | Empty file, header-only file, missing or duplicate header | The import is rejected with validation errors and no products are created. | Automated |
| B08 | Duplicate SKUs differing only by case or whitespace | The duplicate row is reported and the entire file is rejected. | Automated |
| B09 | Missing or overlong fields, wrong column count, invalid or out-of-range numbers | The file is rejected and no products are created. | Automated |
| B10 | Invalid row alongside otherwise valid new and existing records | No new product is created and the existing quantity remains unchanged. | Automated |
| B11 | Multipart success, missing file, validation errors, malformed quotes | Success returns counts; invalid requests return HTTP 400 and applicable row-level errors. | Automated |
| B12 | Anonymous access, bad credentials, missing CSRF, login and logout | Access is denied when appropriate; login rotates the session and logout invalidates it. | Automated |
| B13 | Initial account, password hash, canonical lookup, restart | An encoded account is created once and existing credentials are not overwritten. | Automated |
| B14 | Populated pre-Flyway catalog | Migrations create the account table without changing existing products. | Automated on H2; PostgreSQL smoke verified separately |
| B15 | Signup, duplicate usernames, invalid input, missing CSRF | Signup creates a hashed account without login; invalid requests and duplicate names are rejected. | Automated |
| B16 | Concurrent username-constraint failure and unrelated database errors | Username conflicts return 409; unrelated database failures propagate. | Automated with mocked constraint errors |
| F01 | Search and page navigation | Results render; changing search returns to the first page. | Automated |
| F02 | Select and upload a CSV successfully | Multipart request is sent, summary appears, and products refresh. | Automated |
| F03 | Import rejected with row-level errors | Row details appear, the chosen file remains selected, and the catalog is not refreshed. | Automated |
| F04 | Catalog HTTP failure or invalid JSON response shape | An error is shown instead of treating the response as a valid catalog. | Automated |
| F05 | Sign-in, sign-out, bad credentials, expired session | The interface reflects session state and sends CSRF tokens with state-changing requests. | Automated |
| F06 | Successful signup, duplicate name, mismatched passwords | Signup returns to sign-in; errors appear and mismatched passwords are not submitted. | Automated |
| F07 | Sales import, rejection, uncertain network outcome, session expiry, history and details | Results and errors appear; stock refreshes after success or an uncertain outcome, and order snapshots are shown. | Automated |
| F08 | Purchase import, rejection, history and details | Receipt snapshots and errors appear; stock and newly created products refresh after import. | Automated |
| B17 | Detailed purchase sheets, optional specification, totals and summary footer | Metadata is saved, supplied amounts are validated, and rejected sheets leave stock unchanged. | Automated |
| B18 | Transaction reports across date boundaries, legacy receipts, empty and large totals | Inclusive dates, UTC fallback, per-item average price lists, and exact decimal strings are returned. | Automated |
| B19 | Detailed sales sheets with customer, date, optional specification and summary | Snapshots, line taxes, stock deductions and dated reports are correct; invalid sheets roll back. | Automated |
| F09 | Report range, details, stale data, and large monetary values | Separate sales and purchase summaries and exact amounts appear; stale results are hidden. | Automated |
| S01 | Real browser, Compose proxy, PostgreSQL persistence | UI, upload, search, validation feedback, and restart persistence work together. | Manual; procedure below |

Sales regression checks cover multi-line orders, cent rounding at 13%,
persisted product and price snapshots, insufficient stock, unknown SKU,
duplicate order numbers, invalid rows, atomic rollback, and concurrent stock
updates. The sales UI tests exercise upload, history and detail views, import
errors, session expiration, and catalog refresh after a successful or
uncertain import.

Purchase checks cover existing and new SKUs in the same receipt, accumulated
stock and current purchase price, saved line and tax-rate snapshots, duplicate
receipts, invalid files, overflow, transaction rollback, and concurrent
inventory mutations. The UI tests cover receipt import, history, rejection,
and refreshing the inventory.

## Running automated checks

From the project root, using Java 21 and Node.js compatible with the frontend
dependencies:

```powershell
Set-Location backend
.\gradlew.bat test
Set-Location ..\frontend
npm ci
npm test
npm run build
npm run lint
```

`npm ci` installs the locked frontend dependencies; it is only needed before
the first frontend run or after dependencies change. The backend HTML test
report is `backend\build\reports\tests\test\index.html`. The H2 test database is
in memory and does not require the Docker stack.

For a focused backend run, use for example
`.\gradlew.bat test --tests '*ProductControllerTests'` from `backend`. Run
`npm test` from `frontend` for the frontend suite.

## Manual system smoke test

Use a **disposable local database**, not a shared or important catalog. The
following checks modify product records. Make sure localhost port 8080 is
available, configure a local `DB_PASSWORD` as described in `README.md`, and run
`docker compose up --build -d` from the project root. Wait until the backend
finishes starting; inspect `docker compose ps` and `docker compose logs backend`
if requests fail.

1. Open `http://localhost:8080`; create an account and sign in. Confirm the
   inventory page loads without an API error and the empty catalog state is
   shown in a new database.
2. Download the sample CSV and upload it. Confirm the summary reports five
   created products. Search for `mug` and confirm `MUG-01` appears with its
   expected name, quantity, and price.
3. Upload the same file again. Confirm the summary reports five updates and
   that the catalog still has five products.
4. In a separate copy of the CSV, set a row's quantity to `-1`, upload it,
   and confirm a row error is displayed. Verify the previously imported
   product's quantity is unchanged.
5. On the disposable stack, run `docker compose stop`, then
   `docker compose up -d`. After startup, search for `MUG-01` again and
   confirm the data persists.
6. Sign out and confirm the sign-in form reappears. Check a narrow browser
   viewport and keyboard navigation: search, file
   selection, upload, and pagination controls should remain usable and
   display visible focus.
7. Sign in, open sales management and import the sample sales CSV. Verify the
   order details, 13% tax, and stock decrease. Restart the stack and verify
   the order and stock still appear. Reimport the same sheet and verify that
   it is rejected and stock does not change.
8. Open purchase management and import a receipt containing an existing SKU
   and a new SKU. Verify that stock increases, the new product appears, and
   receipt history shows the saved purchase prices and 13% tax. Reimport the
   receipt and verify it is rejected without changing inventory.
9. Import the detailed sample purchase sheet. Confirm its company, purchase
   date, optional specification, quantity, line taxes and summary are saved.
   Alter a supplied total in a fresh order and confirm the sheet is rejected
   without changing stock.
10. Open the date-range report and select a range containing those
    transactions. Confirm the separate totals, per-item average price lists and
    detail links. Include a legacy purchase without a purchase date and check
    that its recorded UTC date is used.

`docker compose down` stops and removes the containers but preserves the
database volume. Do not remove a volume unless its data is known to be
disposable and its removal is intended.

## Known gaps and future additions

- Automate real PostgreSQL and Compose integration in an isolated CI
  environment; H2 cannot establish PostgreSQL-specific behavior.
- Add browser-driven end-to-end and accessibility checks; jsdom does not
  verify layout, browser-specific behavior, or assistive technology output.
- Test file-size limits, invalid encodings, concurrent imports of the same
  SKU, database write failures, and import performance on large files.
- Add coverage for account verification and recovery, fine-grained permissions,
  rate limiting, and production HTTPS when those features are implemented. All
  accounts currently share one catalog; this setup is not for public deployment.
- Exercise a stable sort for pagination if an ordering guarantee is added;
  current tests only assert page sizes and totals, not ordering.

## Completion criteria

Relevant automated checks pass with no failing tests, and changes to an API or
import rule include corresponding regression cases. For changes to Docker,
PostgreSQL, proxying, or the end-to-end upload flow, run the manual system
smoke test against a disposable environment and record the outcome in
`DEV_LOG.md`. Document any skipped checks and their reason rather than
reporting them as passed.
