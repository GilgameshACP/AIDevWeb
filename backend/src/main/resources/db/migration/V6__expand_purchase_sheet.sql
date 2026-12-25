-- File summary: Adds optional purchase-sheet snapshots without changing historical records.
ALTER TABLE purchases ADD COLUMN company VARCHAR(200);
ALTER TABLE purchases ADD COLUMN purchase_date DATE;
ALTER TABLE purchase_items ADD COLUMN specification VARCHAR(500);
ALTER TABLE purchase_items ADD COLUMN unit VARCHAR(100);
