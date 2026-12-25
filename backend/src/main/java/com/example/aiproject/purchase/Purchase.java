/** File summary: Persists a receipt and its historical line snapshots. */
package com.example.aiproject.purchase;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "purchases", uniqueConstraints = @UniqueConstraint(name = "uk_purchases_receipt_number", columnNames = "receipt_number"))
class Purchase {
	@Id @GeneratedValue(strategy = GenerationType.IDENTITY)
	Long id;
	@Column(nullable = false, length = 100)
	String receiptNumber;
	@Column(nullable = false)
	Instant createdAt;
	@Column(length = 200)
	String company;
	LocalDate purchaseDate;
	@Column(nullable = false, precision = 28, scale = 2)
	BigDecimal subtotal = BigDecimal.ZERO;
	@Column(nullable = false, precision = 5, scale = 4)
	BigDecimal taxRate;
	@Column(nullable = false, precision = 28, scale = 2)
	BigDecimal tax = BigDecimal.ZERO;
	@Column(nullable = false, precision = 28, scale = 2)
	BigDecimal total = BigDecimal.ZERO;
	@OneToMany(cascade = CascadeType.ALL)
	@JoinColumn(name = "purchase_id", nullable = false)
	@OrderColumn(name = "item_position", nullable = false)
	List<PurchaseItem> items = new ArrayList<>();

	/** Creates an empty purchase for JPA. */
	protected Purchase() {}

	/** Creates a receipt reservation. */
	Purchase(String receiptNumber, BigDecimal taxRate) {
		this.receiptNumber = receiptNumber;
		this.createdAt = Instant.now();
		this.taxRate = taxRate;
	}
}
