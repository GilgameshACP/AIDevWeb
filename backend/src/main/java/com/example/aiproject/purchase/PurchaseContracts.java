/** File summary: Defines requests and responses for the purchases API. */
package com.example.aiproject.purchase;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

final class PurchaseContracts {
	/** Prevents instantiation of the contract container. */
	private PurchaseContracts() {}
	record Request(String receiptNumber, List<LineRequest> items) {}
	record LineRequest(String sku, String name, String category, BigDecimal quantity, BigDecimal unitPrice) {}
	record Line(String sku, String productName, String category, int quantity,
			BigDecimal unitPrice, BigDecimal lineTotal) {}
	record Response(Long id, String receiptNumber, Instant createdAt, BigDecimal subtotal,
			BigDecimal taxRate, BigDecimal tax, BigDecimal total, List<Line> items) {}
	record ImportResponse(int receiptsCreated, int linesProcessed, List<Response> receipts) {}
	record Error(String code, String message, Long row) {}
}
