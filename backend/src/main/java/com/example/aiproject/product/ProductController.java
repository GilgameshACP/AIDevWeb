/** File summary: Exposes HTTP endpoints for searching, retrieving, and importing products. */
package com.example.aiproject.product;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/products")
public class ProductController {

	private final ProductCatalogService productCatalogService;

	/**
	 * Creates the product API controller.
	 *
	 * @param productCatalogService catalog operations
	 */
	public ProductController(ProductCatalogService productCatalogService) {
		this.productCatalogService = productCatalogService;
	}

	/**
	 * Searches products by SKU, name, or category with pagination.
	 *
	 * @param query optional search text
	 * @param pageable pagination options; defaults to 20 records per page
	 * @return a page of matching products
	 */
	@GetMapping
	public Page<Product> searchProducts(
			@RequestParam(required = false, name = "q") String query,
			@PageableDefault(size = 20) Pageable pageable) {
		return productCatalogService.searchProducts(query, pageable);
	}

	/**
	 * Retrieves one product by its stock keeping unit.
	 *
	 * @param sku stock keeping unit to retrieve
	 * @return the matching product
	 * @throws ResponseStatusException when no matching product exists
	 */
	@GetMapping("/{sku}")
	public Product getProduct(@PathVariable String sku) {
		return productCatalogService
				.findProductBySku(sku)
				.orElseThrow(
						() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Product not found"));
	}

	/**
	 * Imports products from a CSV file and reports the created and updated counts.
	 *
	 * @param file CSV file with the required product columns
	 * @return import summary
	 */
	@PostMapping(path = "/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
	public ProductImportResult importProducts(@RequestPart("file") MultipartFile file) {
		return productCatalogService.importProducts(file);
	}
}
