# AI Project

The backend is a Spring Boot application using Java 21, Gradle and PostgreSQL.
The frontend is a React and TypeScript application.

## Run with Docker Compose

Install Docker Desktop and start its engine. From the project root in
PowerShell, choose a local development database password and start the stack:

```powershell
$env:DB_PASSWORD = '<choose a database password>'
$env:APP_USERNAME = '<choose an application username>'
$env:APP_PASSWORD = '<choose a separate application password>'
docker compose up --build -d
```

Alternatively, put `DB_PASSWORD`, `APP_USERNAME`, and `APP_PASSWORD` in a
root-level `.env` file, one `NAME=value` entry per line. That file is ignored
by Git; values already set in your shell take precedence.

Open [http://localhost:8080](http://localhost:8080). The database can take a
short time to initialize on the first run; the UI may show a temporary error
until the backend is ready. Sign in with the configured application account,
then upload the downloadable sample CSV to try the
catalog. Stop the containers with `docker compose down`; the PostgreSQL data
remains in a Docker volume. Use the same password when restarting an existing
volume. To change it, update the PostgreSQL user's password as well; changing
the environment variable alone does not update an initialized database.

This configuration is for local development only. On the first startup with
an empty account table, the application creates a database-backed account from
`APP_USERNAME` and `APP_PASSWORD`. Usernames are case-insensitive, and passwords
are stored as hashes. These values do not change existing accounts on later
starts; changing an environment variable is not a password reset.

Flyway applies versioned schema migrations and preserves an existing catalog.
Back up an important database before upgrading. The web port is bound to
localhost; PostgreSQL and the backend are not published to the host. Do not
expose this setup publicly: production requires HTTPS, secure cookies, account
management, and protections such as sign-in rate limiting.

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
$env:APP_USERNAME = '<choose an application username>'
$env:APP_PASSWORD = '<choose a separate application password>'
Set-Location 'J:\AI_Work\AI_Project\backend'
.\gradlew.bat bootRun
```

In IntelliJ, set the same environment variables in the Spring Boot run
configuration for `AiProjectApplication`. The URL and username have the
defaults shown above; the database password and application credentials must be
supplied. Set `SESSION_COOKIE_SECURE=true` only when serving the application
over HTTPS.

Run `.\gradlew.bat test` from `backend` to execute tests. Tests use an
in-memory H2 database and do not require a running PostgreSQL server.
See `TEST_PLAN.md` for the test structure, frontend commands, and Docker smoke
test procedure.

## Product catalog API

The backend supports product search, lookup by SKU, and CSV import:

- `GET /api/products?q=mug&page=0&size=20` searches SKU, name, and category.
- `GET /api/products/{sku}` retrieves one product (case-insensitive SKU).
- `POST /api/products/import` accepts multipart form data with a `file` field.

These endpoints require a signed-in session. `GET /api/auth/csrf` provides a
session-bound CSRF token for `POST /api/auth/login` (form fields `username`
and `password`), imports, and `POST /api/auth/logout`. Fetch a fresh token
after login because authentication rotates the token. `GET /api/auth/session`
reports the current session without disclosing credentials.

CSV imports require `sku,name,category,quantity,unitPrice` columns. SKUs are
trimmed and normalized to uppercase; duplicate SKUs within a file and invalid
values are rejected. Imports are atomic: if any row is invalid, no products
from that file are changed. Valid imports create unknown SKUs and update
existing products.

`frontend/public/sample-products.csv` contains a small example upload.

## Frontend

The React and TypeScript frontend lives in `frontend`. Start the backend with
`Set-Location backend; .\gradlew.bat bootRun`, then start the frontend in a
separate terminal with `Set-Location frontend; npm install; npm run dev`. The
Vite development server proxies `/api` requests to the backend on port 8080.
