/** File summary: Represents a safe, client-facing purchases validation or conflict error. */
package com.example.aiproject.purchase;

import org.springframework.http.HttpStatus;

class PurchaseException extends RuntimeException {
	final HttpStatus status;
	final String code;
	final Long row;

	/** Creates an error with an optional CSV record number. */
	PurchaseException(HttpStatus status, String code, String message, Long row) {
		super(message);
		this.status = status;
		this.code = code;
		this.row = row;
	}
}
