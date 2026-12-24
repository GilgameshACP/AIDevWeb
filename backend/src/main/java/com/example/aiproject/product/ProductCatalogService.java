/** File summary: Implements catalog search and single-product retrieval. */
package com.example.aiproject.product;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.Optional;

@Service
public class ProductCatalogService {

	private final ProductRepository productRepository;

	/**
	 * Creates the catalog service.
	 *
	 * @param productRepository product persistence operations
	 */
	public ProductCatalogService(ProductRepository productRepository) {
		this.productRepository = productRepository;
	}

	/**
	 * Searches catalog fields or returns all products when the query is blank.
	 *
	 * @param query optional text to match against SKU, name, or category
	 * @param pageable pagination and sorting options
	 * @return a page of matching products
	 */
	@Transactional(readOnly = true)
	public Page<Product> searchProducts(String query, Pageable pageable) {
		if (query == null || query.isBlank()) {
			return productRepository.findAll(pageable);
		}

		String searchText = query.trim();
		return productRepository
				.findBySkuContainingIgnoreCaseOrNameContainingIgnoreCaseOrCategoryContainingIgnoreCase(
						searchText, searchText, searchText, pageable);
	}

	/**
	 * Finds a product using its stock keeping unit.
	 *
	 * @param sku stock keeping unit to find
	 * @return the matching product, if present
	 */
	@Transactional(readOnly = true)
	public Optional<Product> findProductBySku(String sku) {
		return productRepository.findBySkuIgnoreCase(sku.trim());
	}
}
