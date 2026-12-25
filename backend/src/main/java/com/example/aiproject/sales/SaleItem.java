/** File summary: Stores product and price values as they were at the time of sale. */
package com.example.aiproject.sales;

import com.example.aiproject.product.Product;
import jakarta.persistence.*;
import java.math.BigDecimal;

@Entity
@Table(name = "sale_items")
class SaleItem {
	@Id @GeneratedValue(strategy = GenerationType.IDENTITY)
	Long id;
	@Column(nullable = false, length = 64)
	String sku;
	@Column(nullable = false, length = 200)
	String productName;
	@Column(nullable = false, length = 100)
	String category;
	@Column(length = 500)
	String specification;
	@Column(nullable = false)
	int quantity;
	@Column(nullable = false, precision = 12, scale = 2)
	BigDecimal purchaseUnitPrice;
	@Column(nullable = false, precision = 12, scale = 2)
	BigDecimal unitPrice;
	@Column(nullable = false, precision = 28, scale = 2)
	BigDecimal lineTotal;

	/** Creates an empty snapshot for JPA. */
	protected SaleItem() {}

	/** Captures the locked product and sale values. */
	SaleItem(Product product, int quantity, BigDecimal unitPrice) {
		this.sku = product.getSku();
		this.productName = product.getName();
		this.category = product.getCategory();
		this.quantity = quantity;
		this.purchaseUnitPrice = product.getUnitPrice();
		this.unitPrice = unitPrice;
		this.lineTotal = unitPrice.multiply(BigDecimal.valueOf(quantity));
	}
}
