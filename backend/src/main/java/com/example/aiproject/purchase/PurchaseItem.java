/** File summary: Stores product and price values as they were at the time of purchase. */
package com.example.aiproject.purchase;

import com.example.aiproject.product.Product;
import jakarta.persistence.*;
import java.math.BigDecimal;

@Entity
@Table(name = "purchase_items")
class PurchaseItem {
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
	BigDecimal unitPrice;
	@Column(nullable = false, precision = 28, scale = 2)
	BigDecimal lineTotal;

	/** Creates an empty snapshot for JPA. */
	protected PurchaseItem() {}

	/** Captures the locked product and purchase values. */
	PurchaseItem(Product product, int quantity, BigDecimal unitPrice) {
		this.sku = product.getSku();
		this.productName = product.getName();
		this.category = product.getCategory();
		this.quantity = quantity;
		this.unitPrice = unitPrice;
		this.lineTotal = unitPrice.multiply(BigDecimal.valueOf(quantity));
	}
}
