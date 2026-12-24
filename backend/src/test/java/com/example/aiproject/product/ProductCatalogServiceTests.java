/** File summary: Verifies product catalog persistence and retrieval behavior. */
package com.example.aiproject.product;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@Transactional
class ProductCatalogServiceTests {

	@Autowired private ProductRepository productRepository;

	@Autowired private ProductCatalogService productCatalogService;

	/** Finds products by partial, case-insensitive matches across catalog fields. */
	@Test
	void searchesProductsByCatalogFields() {
		productRepository.save(
				new Product("MUG-01", "Ceramic Mug", "Kitchen", 8, new BigDecimal("12.50")));
		productRepository.save(
				new Product("LAMP-02", "Desk Lamp", "Lighting", 3, new BigDecimal("34.99")));

		Page<Product> results =
				productCatalogService.searchProducts("kItCh", PageRequest.of(0, 20));

		assertThat(results.getTotalElements()).isEqualTo(1);
		assertThat(results.getContent().get(0).getSku()).isEqualTo("MUG-01");
	}

	/** Finds a single product by a case-insensitive stock keeping unit. */
	@Test
	void findsProductBySkuIgnoringCase() {
		Product saved =
				productRepository.save(
						new Product("MUG-01", "Ceramic Mug", "Kitchen", 8, new BigDecimal("12.50")));

		Optional<Product> found = productCatalogService.findProductBySku("mug-01");

		assertThat(found).isPresent();
		assertThat(found.orElseThrow().getId()).isEqualTo(saved.getId());
	}
}
