-- File summary: Adds optional sale-sheet snapshots without changing historical records.
ALTER TABLE sales ADD COLUMN company VARCHAR(200);
ALTER TABLE sales ADD COLUMN sale_date DATE;
ALTER TABLE sale_items ADD COLUMN specification VARCHAR(500);
