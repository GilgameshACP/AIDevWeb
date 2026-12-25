/** File summary: Defines requests and responses for the sales API. */
package com.example.aiproject.sales;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

final class SaleContracts {
	/** Prevents instantiation of the contract container. */
	private SaleContracts() {}
	record Request(String orderNumber, List<LineRequest> items) {}
	record LineRequest(String sku, Integer quantity, BigDecimal unitPrice) {}
	record Line(String sku, String productName, String category, int quantity,
			BigDecimal purchaseUnitPrice, BigDecimal unitPrice, BigDecimal lineTotal) {}
	record Response(Long id, String orderNumber, Instant createdAt, BigDecimal subtotal,
			BigDecimal taxRate, BigDecimal tax, BigDecimal total, List<Line> items) {}
	record ImportResponse(int ordersCreated, int linesProcessed, List<Response> orders) {}
	record Error(String code, String message, Long row) {}
}
