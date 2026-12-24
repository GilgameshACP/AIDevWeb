/** File summary: Wraps row-level validation errors returned for a rejected product import. */
package com.example.aiproject.product;

import java.util.List;

public record ProductImportErrorResponse(List<ProductImportError> errors) {}
