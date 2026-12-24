/** File summary: Verifies product catalog search, retrieval, and CSV import behavior. */
package com.example.aiproject.product;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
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
				.isEqualTo(2);
	}

	/** Accepts mixed-case, reordered headers and trims and normalizes product fields. */
	@Test
	void importsReorderedHeadersAndNormalizesFields() {
		ProductImportResult result =
				productCatalogService.importProducts(
						csvFile(
								"\uFEFF Name,UNITPRICE,Sku,Quantity,Category\n"
										+ "  Brass Lamp  ,0.00, lamp-2 ,0, Lighting \n"));

		assertThat(result).isEqualTo(new ProductImportResult(1, 1, 0));
		Product product = productRepository.findBySkuIgnoreCase("LAMP-2").orElseThrow();
		assertThat(product.getSku()).isEqualTo("LAMP-2");
		assertThat(product.getName()).isEqualTo("Brass Lamp");
		assertThat(product.getCategory()).isEqualTo("Lighting");
		assertThat(product.getQuantity()).isZero();
		assertThat(product.getUnitPrice()).isEqualByComparingTo("0.00");
	}

	/** Accepts supported maximum numeric values and updates the same SKU on reimport. */
	@Test
	void acceptsMaximumValuesAndReimportsWithoutDuplicates() {
		MockMultipartFile file =
				csvFile(
						"sku,name,category,quantity,unitPrice\n"
								+ "MAX,Maximum,Office,2147483647,9999999999.99\n");

		assertThat(productCatalogService.importProducts(file))
				.isEqualTo(new ProductImportResult(1, 1, 0));
		assertThat(productCatalogService.importProducts(file))
				.isEqualTo(new ProductImportResult(1, 0, 1));
		assertThat(productRepository.count()).isEqualTo(1);
		Product product = productRepository.findBySkuIgnoreCase("MAX").orElseThrow();
		assertThat(product.getQuantity()).isEqualTo(Integer.MAX_VALUE);
		assertThat(product.getUnitPrice()).isEqualByComparingTo("9999999999.99");
	}

	/** Rejects an empty file, a header-only file, and invalid or duplicate headers. */
	@Test
	void rejectsMissingOrInvalidHeaders() {
		List<String> invalidFiles =
				List.of(
						"",
						"sku,name,category,quantity,unitPrice\n",
						"sku,name,category,quantity\nA,Item,Office,1\n",
						"sku,SKU,name,category,quantity,unitPrice\nA,A,Item,Office,1,1.00\n");

		for (String csv : invalidFiles) {
			ProductImportException exception =
					assertThrows(
							ProductImportException.class,
							() -> productCatalogService.importProducts(csvFile(csv)));
			assertThat(exception.getErrors()).isNotEmpty();
		}
		assertThat(productRepository.count()).isZero();
	}

	/** Rejects duplicate SKUs regardless of case, without saving either row. */
	@Test
	void rejectsDuplicateSkusCaseInsensitively() {
		ProductImportException exception =
				assertThrows(
						ProductImportException.class,
						() ->
								productCatalogService.importProducts(
										csvFile(
												"sku,name,category,quantity,unitPrice\n"
														+ "MUG-01,Mug,Kitchen,1,1.00\n"
														+ " mug-01 ,Other,Kitchen,2,2.00\n")));

		assertThat(exception.getErrors())
				.anySatisfy(
						error -> {
							assertThat(error.row()).isEqualTo(3);
							assertThat(error.message()).contains("more than once");
						});
		assertThat(productRepository.count()).isZero();
	}

	/** Rejects malformed row lengths and invalid required or numeric field values. */
	@Test
	void rejectsInvalidProductValuesAndRowLengths() {
		List<String> invalidRows =
				List.of(
						"ONE,Item,Office,1",
						",Item,Office,1,1.00",
						"ONE,,Office,1,1.00",
						"ONE,Item,,1,1.00",
						"ONE,Item,Office,1.5,1.00",
						"ONE,Item,Office,2147483648,1.00",
						"ONE,Item,Office,1,-1.00",
						"ONE,Item,Office,1,1.234",
						"ONE,Item,Office,1,10000000000.00");

		for (String row : invalidRows) {
			ProductImportException exception =
					assertThrows(
							ProductImportException.class,
							() ->
									productCatalogService.importProducts(
											csvFile("sku,name,category,quantity,unitPrice\n" + row + "\n")));
			assertThat(exception.getErrors()).as("CSV row: %s", row).isNotEmpty();
		}
		assertThat(productRepository.count()).isZero();
	}

	/** Rejects text that exceeds the product column length limits. */
	@Test
	void rejectsOverlongProductFields() {
		ProductImportException exception =
				assertThrows(
						ProductImportException.class,
						() ->
								productCatalogService.importProducts(
										csvFile(
												"sku,name,category,quantity,unitPrice\n"
														+ "S".repeat(65)
														+ ","
														+ "N".repeat(201)
														+ ","
														+ "C".repeat(101)
														+ ",1,1.00\n")));

		assertThat(exception.getErrors()).hasSize(3);
		assertThat(productRepository.count()).isZero();
	}

	/** Returns all records for a blank query and respects requested pagination. */
	@Test
	void paginatesBlankSearch() {
		productRepository.save(new Product("A", "A", "Office", 1, new BigDecimal("1.00")));
		productRepository.save(new Product("B", "B", "Office", 1, new BigDecimal("2.00")));

		Page<Product> results = productCatalogService.searchProducts("  ", PageRequest.of(0, 1));

		assertThat(results.getTotalElements()).isEqualTo(2);
		assertThat(results.getTotalPages()).isEqualTo(2);
		assertThat(results.getContent()).hasSize(1);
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
