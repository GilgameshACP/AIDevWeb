/** File summary: Verifies the HTTP contract for product search and CSV imports. */
package com.example.aiproject.product;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ProductControllerTests {

	@Autowired private MockMvc mockMvc;

	@Autowired private ProductRepository productRepository;

	/** Returns matching product records from the search endpoint. */
	@Test
	void searchesProductsOverHttp() throws Exception {
		productRepository.save(
				new Product("MUG-01", "Ceramic Mug", "Kitchen", 8, new BigDecimal("12.50")));

		mockMvc
				.perform(get("/api/products").param("q", "kitchen").with(user("test-user")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.totalElements").value(1))
				.andExpect(jsonPath("$.content[0].sku").value("MUG-01"));
	}

	/** Imports a valid multipart CSV and returns the import summary. */
	@Test
	void importsProductsOverHttp() throws Exception {
		MockMultipartFile file =
				new MockMultipartFile(
						"file",
						"products.csv",
						"text/csv",
						("sku,name,category,quantity,unitPrice\n"
										+ "MUG-01,Ceramic Mug,Kitchen,8,12.50\n")
								.getBytes(StandardCharsets.UTF_8));

		mockMvc
				.perform(multipart("/api/products/import").file(file).with(csrf()).with(user("test-user")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.processed").value(1))
				.andExpect(jsonPath("$.created").value(1))
				.andExpect(jsonPath("$.updated").value(0));
	}

	/** Returns row-level validation details and a client error for invalid CSV data. */
	@Test
	void reportsInvalidCsvRowsOverHttp() throws Exception {
		MockMultipartFile file =
				new MockMultipartFile(
						"file",
						"products.csv",
						"text/csv",
						("sku,name,category,quantity,unitPrice\n"
										+ "MUG-01,Ceramic Mug,Kitchen,-1,12.50\n")
								.getBytes(StandardCharsets.UTF_8));

		mockMvc
				.perform(multipart("/api/products/import").file(file).with(csrf()).with(user("test-user")))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors[0].row").value(2))
				.andExpect(jsonPath("$.errors[0].message").value("Quantity must be a non-negative integer."));
	}

	/** Returns a matching SKU regardless of letter case and a 404 for an unknown SKU. */
	@Test
	void retrievesProductsAndReportsMissingSkus() throws Exception {
		productRepository.save(
				new Product("MUG-01", "Ceramic Mug", "Kitchen", 8, new BigDecimal("12.50")));

		mockMvc
				.perform(get("/api/products/mug-01").with(user("test-user")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.sku").value("MUG-01"))
				.andExpect(jsonPath("$.quantity").value(8));
		mockMvc.perform(get("/api/products/UNKNOWN").with(user("test-user"))).andExpect(status().isNotFound());
	}

	/** Rejects an import request when its required file part is absent. */
	@Test
	void rejectsImportWithoutFilePart() throws Exception {
		mockMvc
				.perform(multipart("/api/products/import").with(csrf()).with(user("test-user")))
				.andExpect(status().isBadRequest());
	}

	/** Rejects an unterminated quoted field as invalid CSV rather than a server error. */
	@Test
	void reportsMalformedCsvOverHttp() throws Exception {
		MockMultipartFile file =
				new MockMultipartFile(
						"file",
						"products.csv",
						"text/csv",
						"sku,name,category,quantity,unitPrice\nMUG-01,\"Unclosed"
								.getBytes(StandardCharsets.UTF_8));

		mockMvc
				.perform(multipart("/api/products/import").file(file).with(csrf()).with(user("test-user")))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors[0].message").value("Malformed CSV syntax."));
	}

	/** Returns page metadata and only the requested number of search results. */
	@Test
	void paginatesSearchOverHttp() throws Exception {
		productRepository.save(new Product("A", "Alpha", "Office", 1, new BigDecimal("1.00")));
		productRepository.save(new Product("B", "Beta", "Office", 1, new BigDecimal("2.00")));

		mockMvc
				.perform(get("/api/products").param("page", "0").param("size", "1").with(user("test-user")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.totalElements").value(2))
				.andExpect(jsonPath("$.totalPages").value(2))
				.andExpect(jsonPath("$.content.length()").value(1));
	}
}
