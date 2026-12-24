/** File summary: Describes one product CSV validation error. */
package com.example.aiproject.product;

public record ProductImportError(long row, String sku, String message) {}
