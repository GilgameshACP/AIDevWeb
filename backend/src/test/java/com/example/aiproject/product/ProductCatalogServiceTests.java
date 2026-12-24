/** File summary: Verifies product catalog search, retrieval, and CSV import behavior. */
package com.example.aiproject.product;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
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

	/** Creates new products and updates existing products from one CSV upload. */
	@Test
	void importsProductsBySku() {
		productRepository.save(
				new Product("MUG-01", "Old Mug", "Kitchen", 2, new BigDecimal("9.00")));
		MockMultipartFile file =
				csvFile(
						"sku,name,category,quantity,unitPrice\n"
								+ "mug-01,\"Ceramic, Blue Mug\",Kitchen,8,12.50\n"
								+ "lamp-02,Desk Lamp,Lighting,3,34.99\n");

		ProductImportResult result = productCatalogService.importProducts(file);

		assertThat(result).isEqualTo(new ProductImportResult(2, 1, 1));
		assertThat(productRepository.findBySkuIgnoreCase("MUG-01"))
				.get()
				.extracting(Product::getName)
				.isEqualTo("Ceramic, Blue Mug");
		assertThat(productRepository.findBySkuIgnoreCase("LAMP-02")).isPresent();
	}

	/** Rejects the entire file without persisting valid rows when another row is invalid. */
	@Test
	void rejectsFileWithoutChangingProductsWhenAnyRowIsInvalid() {
		Product existing =
				productRepository.save(
						new Product("MUG-01", "Old Mug", "Kitchen", 2, new BigDecimal("9.00")));
		MockMultipartFile file =
				csvFile(
						"sku,name,category,quantity,unitPrice\n"
								+ "new-01,New Item,Office,1,4.00\n"
								+ "mug-01,Updated Mug,Kitchen,10,12.50\n"
								+ "bad-01,Bad Item,Office,-1,3.00\n");

		ProductImportException exception =
				assertThrows(
						ProductImportException.class, () -> productCatalogService.importProducts(file));

		assertThat(exception.getErrors())
				.anySatisfy(error -> assertThat(error.message()).contains("non-negative integer"));
		assertThat(productRepository.findBySkuIgnoreCase("NEW-01")).isEmpty();
		assertThat(productRepository.findBySkuIgnoreCase("MUG-01"))
				.get()
				.extracting(Product::getQuantity)
				.isEqualTo(existing.getQuantity());
	}

	/**
	 * Builds a multipart CSV fixture for import tests.
	 *
	 * @param contents CSV content
	 * @return multipart upload fixture
	 */
	private MockMultipartFile csvFile(String contents) {
		return new MockMultipartFile(
				"file", "products.csv", "text/csv", contents.getBytes(StandardCharsets.UTF_8));
	}
}
