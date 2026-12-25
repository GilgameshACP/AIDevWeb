/** File summary: Defines the persisted product record used by the inventory catalog. */
package com.example.aiproject.product;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.math.BigDecimal;

@Entity
@Table(
		name = "products",
		uniqueConstraints = @UniqueConstraint(name = "uk_products_sku", columnNames = "sku"))
public class Product {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(nullable = false, length = 64)
	private String sku;

	@Column(nullable = false, length = 200)
	private String name;

	@Column(nullable = false, length = 100)
	private String category;

	@Column(nullable = false)
	private int quantity;

	@Column(nullable = false, precision = 12, scale = 2)
	private BigDecimal unitPrice;

	/** Creates an empty product for JPA. */
	protected Product() {}

	/**
	 * Creates a product with the supplied catalog values.
	 *
	 * @param sku normalized stock keeping unit
	 * @param name product name
	 * @param category product category
	 * @param quantity available units
	 * @param unitPrice price per unit
	 */
	public Product(String sku, String name, String category, int quantity, BigDecimal unitPrice) {
		this.sku = sku;
		this.name = name;
		this.category = category;
		this.quantity = quantity;
		this.unitPrice = unitPrice;
	}

	/**
	 * Replaces editable catalog values while preserving the product identity.
	 *
	 * @param name updated product name
	 * @param category updated product category
	 * @param quantity updated available units
	 * @param unitPrice updated price per unit
	 */
	public void updateDetails(String name, String category, int quantity, BigDecimal unitPrice) {
		this.name = name;
		this.category = category;
		this.quantity = quantity;
		this.unitPrice = unitPrice;
	}

	/** Deducts already-validated units from locked inventory. */
	public void deductStock(int units) {
		if (units <= 0 || units > quantity) {
			throw new IllegalArgumentException("Invalid stock deduction");
		}
		quantity -= units;
	}

	/** Adds validated units and records their pre-tax cost on locked inventory. */
	public void receiveStock(int units, BigDecimal price) {
		if (units <= 0 || quantity > Integer.MAX_VALUE - units) {
			throw new IllegalArgumentException("Invalid stock addition");
		}
		quantity += units;
		unitPrice = price;
	}

	/** Returns the database identifier. */
	public Long getId() {
		return id;
	}

	/** Returns the stock keeping unit. */
	public String getSku() {
		return sku;
	}

	/** Returns the product name. */
	public String getName() {
		return name;
	}

	/** Returns the product category. */
	public String getCategory() {
		return category;
	}

	/** Returns the available unit count. */
	public int getQuantity() {
		return quantity;
	}

	/** Returns the price per unit. */
	public BigDecimal getUnitPrice() {
		return unitPrice;
	}
}
