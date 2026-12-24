/** File summary: Converts product CSV validation exceptions into HTTP 400 responses. */
package com.example.aiproject.product;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class ProductImportExceptionHandler {

	/**
	 * Builds a client error response containing row-level CSV validation details.
	 *
	 * @param exception import validation exception
	 * @return HTTP 400 response with validation errors
	 */
	@ExceptionHandler(ProductImportException.class)
	public ResponseEntity<ProductImportErrorResponse> handleImportValidation(
			ProductImportException exception) {
		return ResponseEntity.status(HttpStatus.BAD_REQUEST)
				.body(new ProductImportErrorResponse(exception.getErrors()));
	}
}
