/** File summary: Provides database access and search operations for inventory products. */
package com.example.aiproject.product;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;

public interface ProductRepository extends JpaRepository<Product, Long> {

	/**
	 * Finds a product by its stock keeping unit without regard to letter case.
	 *
	 * @param sku stock keeping unit to find
	 * @return the matching product, if present
	 */
	Optional<Product> findBySkuIgnoreCase(String sku);

	/** Locks a normalized SKU for an inventory mutation. */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select p from Product p where upper(p.sku) = :sku")
	Optional<Product> lockBySku(@Param("sku") String sku);

	/**
	 * Finds all products whose stock keeping units are in the supplied collection.
	 *
	 * @param skus stock keeping units to find
	 * @return matching products
	 */
	List<Product> findAllBySkuIn(Collection<String> skus);

	/**
	 * Searches product identifiers, names, and categories without regard to letter case.
	 *
	 * @param skuQuery text to match against stock keeping units
	 * @param nameQuery text to match against product names
	 * @param categoryQuery text to match against categories
	 * @param pageable pagination and sorting options
	 * @return a page of matching products
	 */
	Page<Product> findBySkuContainingIgnoreCaseOrNameContainingIgnoreCaseOrCategoryContainingIgnoreCase(
			String skuQuery, String nameQuery, String categoryQuery, Pageable pageable);
}
