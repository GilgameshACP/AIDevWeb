/** File summary: Persists an order and its historical line snapshots. */
package com.example.aiproject.sales;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "sales", uniqueConstraints = @UniqueConstraint(name = "uk_sales_order_number", columnNames = "order_number"))
class Sale {
	@Id @GeneratedValue(strategy = GenerationType.IDENTITY)
	Long id;
	@Column(nullable = false, length = 100)
	String orderNumber;
	@Column(nullable = false)
	Instant createdAt;
	@Column(length = 200)
	String company;
	LocalDate saleDate;
	@Column(nullable = false, precision = 28, scale = 2)
	BigDecimal subtotal = BigDecimal.ZERO;
	@Column(nullable = false, precision = 5, scale = 4)
	BigDecimal taxRate;
	@Column(nullable = false, precision = 28, scale = 2)
	BigDecimal tax = BigDecimal.ZERO;
	@Column(nullable = false, precision = 28, scale = 2)
	BigDecimal total = BigDecimal.ZERO;
	@OneToMany(cascade = CascadeType.ALL)
	@JoinColumn(name = "sale_id", nullable = false)
	@OrderColumn(name = "item_position", nullable = false)
	List<SaleItem> items = new ArrayList<>();

	/** Creates an empty sale for JPA. */
	protected Sale() {}

	/** Creates an order reservation. */
	Sale(String orderNumber, BigDecimal taxRate) {
		this.orderNumber = orderNumber;
		this.createdAt = Instant.now();
		this.taxRate = taxRate;
	}
}
