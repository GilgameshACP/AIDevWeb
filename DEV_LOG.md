# Development Log

## 2026-12-24 — Product catalog model and retrieval API

- Created the product entity with unique SKU, name, category, quantity, and unit price.
- Added paginated search across SKU, name, and category, plus lookup by SKU.
- Added integration tests using the existing in-memory H2 test database.
- Verification: `Set-Location backend; .\gradlew.bat test` — passed.
- Next: implement validated CSV import with atomic file-level updates, then add a React UI.
