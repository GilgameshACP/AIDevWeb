-- File summary: Removes the purchase unit-of-measure field while retaining quantities.
ALTER TABLE purchase_items DROP COLUMN unit;
