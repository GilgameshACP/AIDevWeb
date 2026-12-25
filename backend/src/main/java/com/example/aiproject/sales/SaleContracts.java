/** File summary: Defines requests and responses for the sales API. */
package com.example.aiproject.sales;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

final class SaleContracts {
	/** Prevents instantiation of the contract container. */
	private SaleContracts() {}
	record Request(String orderNumber, List<LineRequest> items) {}
	record LineRequest(String sku, Integer quantity, BigDecimal unitPrice) {}
	record ExactLineAmounts(String purchaseUnitPrice, String unitPrice, String lineTotal, String tax, String totalAfterTax) {}
	record ExactSaleAmounts(String subtotal, String tax, String total) {}
	record Line(String sku, String productName, String category, int quantity,
			BigDecimal purchaseUnitPrice, BigDecimal unitPrice, BigDecimal lineTotal, ExactLineAmounts exactAmounts,
			String specification, BigDecimal tax, BigDecimal totalAfterTax) {}
	record Response(Long id, String orderNumber, Instant createdAt, BigDecimal subtotal,
			BigDecimal taxRate, BigDecimal tax, BigDecimal total, List<Line> items, ExactSaleAmounts exactAmounts,
			String company, LocalDate saleDate) {}
	record ImportResponse(int ordersCreated, int linesProcessed, List<Response> orders) {}
	record Error(String code, String message, Long row) {}
}
