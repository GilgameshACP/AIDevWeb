/** File summary: Defines requests and responses for the purchases API. */
package com.example.aiproject.purchase;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

final class PurchaseContracts {
	/** Prevents instantiation of the contract container. */
	private PurchaseContracts() {}
	record Request(String receiptNumber, List<LineRequest> items, String company, LocalDate purchaseDate) {}
	record LineRequest(String sku, String name, String category, BigDecimal quantity, BigDecimal unitPrice,
			String specification) {}
	record Line(String sku, String productName, String category, int quantity,
			BigDecimal unitPrice, BigDecimal lineTotal, String specification,
			BigDecimal tax, BigDecimal totalAfterTax, LineExactAmounts exactAmounts) {}
	record LineExactAmounts(String unitPrice, String lineTotal, String tax, String totalAfterTax) {}
	record Response(Long id, String receiptNumber, Instant createdAt, BigDecimal subtotal,
			BigDecimal taxRate, BigDecimal tax, BigDecimal total, List<Line> items,
			String company, LocalDate purchaseDate, ReceiptExactAmounts exactAmounts) {}
	record ReceiptExactAmounts(String subtotal, String tax, String total) {}
	record ImportResponse(int receiptsCreated, int linesProcessed, List<Response> receipts) {}
	record Error(String code, String message, Long row) {}
}
