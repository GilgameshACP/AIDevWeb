/** File summary: Provides persistence operations for purchases. */
package com.example.aiproject.purchase;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

interface PurchaseRepository extends JpaRepository<Purchase, Long> {
	/** Finds a receipt by its exact receipt number. */
	Optional<Purchase> findByReceiptNumber(String receiptNumber);
}
