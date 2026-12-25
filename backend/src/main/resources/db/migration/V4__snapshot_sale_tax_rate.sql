-- File summary: Preserves existing sales with their historical 13% rate and requires future snapshots.
ALTER TABLE sales ADD COLUMN tax_rate NUMERIC(5, 4) DEFAULT 0.13 NOT NULL;
ALTER TABLE sales ALTER COLUMN tax_rate DROP DEFAULT;
