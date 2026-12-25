/** File summary: Represents a safe, client-facing sales validation or conflict error. */
package com.example.aiproject.sales;

import org.springframework.http.HttpStatus;

class SaleException extends RuntimeException {
	final HttpStatus status;
	final String code;
	final Long row;

	/** Creates an error with an optional CSV record number. */
	SaleException(HttpStatus status, String code, String message, Long row) {
		super(message);
		this.status = status;
		this.code = code;
		this.row = row;
	}
}
