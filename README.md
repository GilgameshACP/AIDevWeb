# AI Project

The backend is a Spring Boot application using Java 21, Gradle and PostgreSQL.
The frontend is a React and TypeScript application.

## Run with Docker Compose

Install Docker Desktop and start its engine. From the project root in
PowerShell, choose a local development database password and start the stack:

```powershell
$env:DB_PASSWORD = '<choose a database password>'
docker compose up --build -d
```

Alternatively, put `DB_PASSWORD=<your local database password>` in a root-level
`.env` file. That file is ignored by Git; values already set in your shell take
precedence.

Open [http://localhost:8080](http://localhost:8080). The database can take a
short time to initialize on the first run; the UI may show a temporary error
until the backend is ready. Create an account and sign in, then upload the
downloadable sample CSV to try the catalog. Stop the containers with
`docker compose down`; the PostgreSQL data
remains in a Docker volume. Use the same password when restarting an existing
volume. To change it, update the PostgreSQL user's password as well; changing
the environment variable alone does not update an initialized database.

This configuration is for local development only. Accounts use case-insensitive
usernames and hashed passwords. All registered accounts can read and modify the
same shared catalog; accounts do not isolate products.

Optionally set both `APP_USERNAME` and `APP_PASSWORD` to bootstrap an account
on the first startup when the account table is empty. This can preserve the
sign-in credentials from the prior in-memory-account version during migration.
These values do not change existing accounts on later starts; changing an
environment variable is not a password reset. If neither is set, create the
first account using signup.

Flyway applies versioned schema migrations and preserves an existing catalog.
Back up an important database before upgrading. The web port is bound to
localhost; PostgreSQL and the backend are not published to the host. Do not
expose this setup publicly: production requires HTTPS, secure cookies, account
recovery and verification, and protections such as signup and sign-in rate
limiting.

## IntelliJ setup

Open this directory in IntelliJ, then import `backend\build.gradle` as a Gradle
project. Select a Java 21 JDK for the project and Gradle.

## Run the backend

Install and start PostgreSQL, create a database named `ai_project`, and give
your database user access to it. In PowerShell, set the connection details
before starting the application:

```powershell
$env:DB_URL = 'jdbc:postgresql://localhost:5432/ai_project'
$env:DB_USER = 'postgres'
$env:DB_PASSWORD = '<your database password>'
Set-Location 'J:\AI_Work\AI_Project\backend'
.\gradlew.bat bootRun
```

In IntelliJ, set the same environment variables in the Spring Boot run
configuration for `AiProjectApplication`. The URL and username have the
defaults shown above; the database password must be supplied. The optional
bootstrap credentials behave as described above. Set `SESSION_COOKIE_SECURE=true`
only when serving the application over HTTPS.

Run `.\gradlew.bat test` from `backend` to execute tests. Tests use an
in-memory H2 database and do not require a running PostgreSQL server.
See `TEST_PLAN.md` for the test structure, frontend commands, and Docker smoke
test procedure.

## Continuous integration

GitHub Actions runs backend tests, frontend tests/build/lint, and container
image builds for pushes to `master` and pull requests targeting `master`.
The container job only builds images; it does not deploy or test a live
PostgreSQL stack.

## Product catalog API

The backend supports product search, lookup by SKU, and CSV import:

- `GET /api/products?q=mug&page=0&size=20` searches SKU, name, and category.
- `GET /api/products/{sku}` retrieves one product (case-insensitive SKU).
- `POST /api/products/import` accepts multipart form data with a `file` field.

These endpoints require a signed-in session. `GET /api/auth/csrf` provides a
session-bound CSRF token for `POST /api/auth/login` (form fields `username`
and `password`), `POST /api/auth/register` (JSON fields `username` and
`password`), imports, and `POST /api/auth/logout`. Registration returns HTTP
201 but does not sign in automatically; invalid input returns 400 and a taken
username returns 409. Usernames must contain 3-32 ASCII letters, digits, dots,
underscores, or hyphens, beginning with a letter or digit. Passwords must have
at least 12 characters and at most 72 UTF-8 bytes. Fetch a fresh token after
login because authentication rotates the token. `GET /api/auth/session` reports
the current session without disclosing credentials.

CSV imports require `sku,name,category,quantity,unitPrice` columns. SKUs are
trimmed and normalized to uppercase; duplicate SKUs within a file and invalid
values are rejected. Imports are atomic: if any row is invalid, no products
from that file are changed. Valid imports create unknown SKUs and update
existing products, replacing their current stock quantities. `unitPrice` is
the product's pre-tax purchasing price; existing catalog prices are interpreted
as purchase prices after this change.
The interface currently displays monetary amounts in USD.

`frontend/public/sample-products.csv` contains a small example upload.

## Sales sheets

Import a CSV with
`company,date,orderId,productId,productName,specification,quantity,unitPrice,totalPriceBeforeTax,tax,totalPriceAfterTax`
columns. Company identifies the customer; dates use `YYYY-MM-DD`. Specification
and its column are optional. Rows with the same order ID form one sale and must
have the same company and date. The three calculated amount cells may be blank;
if supplied, they must match the calculated values. An optional final `SUMMARY`
row totals all sales in the sheet.
`unitPrice` is the pre-tax selling price, not the catalog purchasing price.
The application calculates 13% tax on each order's subtotal, rounded to the
nearest cent (half up). Line tax uses cumulative rounding so it sums to the
order's tax. It saves the company, sale date, product details, rate, totals, and
purchase-price snapshot with the sale. A
successful import deducts quantities from stock; a rejected sheet makes no
changes. Order numbers are case-sensitive and must not have been recorded
before. Each SKU may appear only once per order. Sale history is
shared with all signed-in accounts, like the product catalog.

The earlier `orderNumber,sku,quantity,unitPrice` format is still supported; its
optional `totalPrice` must match quantity times unit price when supplied.
Download the sample sales sheet from the workspace. Its SKU matches the sample
product catalog. Do not reimport the sample product file afterwards unless you
intend to reset those products' stock quantities.

The authenticated sales API also supports recording an individual order and
retrieving sales by ID. See `backend\SALES_API.md` for request formats, limits,
and error responses.

## Purchase receipts

Open **Manage purchase receipts** to download and import a detailed CSV with
`company,date,orderId,productId,productName,specification,quantity,unitPrice,totalPriceBeforeTax,tax,totalPriceAfterTax`
columns. Dates use `YYYY-MM-DD`; both the specification column and its values
are optional. Quantity is added to stock and a new product is created if needed.
Use consistent quantities because automatic unit conversion is not implemented.
An optional `category` column sets the category of a new product;
otherwise it is `Uncategorized`. The latest processed pre-tax unit price becomes
the catalog purchasing price.

Rows sharing an order ID form one receipt and must have the same company and
date. Order IDs are case-sensitive and cannot be reused. Calculated amount
cells may be left blank; if supplied, they must match the server's calculation.
An optional final `SUMMARY` row totals all receipts in the sheet. Tax is
13% of each receipt subtotal rounded to cents; line tax is allocated using
cumulative rounding so line amounts sum to that receipt tax.

The receipt saves its company, purchase date, product details, quantity, prices,
tax rate and totals for later review. Old receipt data and the earlier
`receiptNumber,sku,name,category,quantity,unitPrice` CSV format remain supported;
missing historical company and purchase date are shown as not recorded.
Older sheets containing a `unit` column must have that column removed before import.
Receipt history is shared by all signed-in accounts. Invalid sheets are
rejected without changing stock. The separate product CSV import still
**replaces** quantities; use purchase receipts for replenishment. Tax filing
and recoverability are not implemented.
See `backend\PURCHASES_API.md` for the purchase API and validation rules.

## Date-range reports

Open **View date-range report** and choose inclusive start and end dates.
Sales and purchases are listed separately with before-tax, tax and after-tax
totals, plus a full item list with quantity-weighted pre-tax average unit prices,
rounded half-up to cents. Items are grouped by case-insensitive SKU and use the
most recently recorded line's product name. Sheet lists also show the company.
Sales and purchases use their sheet date, or the recorded UTC date for older
transactions without a sheet date. Click a transaction reference to expand its details
directly below the row; click it again to close them. Sheet history works the same way.

## Frontend

The React and TypeScript frontend lives in `frontend`. Start the backend with
`Set-Location backend; .\gradlew.bat bootRun`, then start the frontend in a
separate terminal with `Set-Location frontend; npm install; npm run dev`. The
Vite development server proxies `/api` requests to the backend on port 8080.
