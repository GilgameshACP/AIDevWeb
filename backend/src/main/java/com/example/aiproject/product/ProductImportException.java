/** File summary: Carries validation errors that reject an entire product CSV import. */
package com.example.aiproject.product;

import java.util.List;

public class ProductImportException extends RuntimeException {

	private final List<ProductImportError> errors;

	/**
	 * Creates a validation exception for a rejected upload.
	 *
	 * @param errors row-level validation errors
	 */
	public ProductImportException(List<ProductImportError> errors) {
		super("The CSV import contains invalid data.");
		this.errors = List.copyOf(errors);
	}

	/** Returns the validation errors for the rejected upload. */
	public List<ProductImportError> getErrors() {
		return errors;
	}
}
