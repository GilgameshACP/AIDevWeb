/** File summary: Provides persistence operations for sales. */
package com.example.aiproject.sales;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

interface SaleRepository extends JpaRepository<Sale, Long> {
	/** Finds an order by its exact order number. */
	Optional<Sale> findByOrderNumber(String orderNumber);
}
