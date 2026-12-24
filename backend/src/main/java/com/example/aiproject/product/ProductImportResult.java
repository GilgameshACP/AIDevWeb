/** File summary: Defines the counts returned after a successful product CSV import. */
package com.example.aiproject.product;

public record ProductImportResult(int processed, int created, int updated) {}
