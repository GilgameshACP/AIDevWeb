# Product inventory frontend

The React and TypeScript frontend supports product search, paginated results,
CSV upload, and row-level validation feedback. It uses a session-based sign-in
and sends a fresh CSRF token with state-changing requests. Users can register
an account, then sign in to the shared catalog.

Run `npm install` once, then start the Vite server with `npm run dev`. The Vite
development server proxies `/api` requests to the Spring Boot backend at
`http://localhost:8080`.

Build the production bundle with `npm run build`.
Run the React behavior tests with `npm test` and the linter with `npm run lint`.
