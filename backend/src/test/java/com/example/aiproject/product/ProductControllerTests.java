/** File summary: Verifies the HTTP contract for product search and CSV imports. */
package com.example.aiproject.product;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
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
				.perform(get("/api/products").param("q", "kitchen"))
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
				.perform(multipart("/api/products/import").file(file))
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
				.perform(multipart("/api/products/import").file(file))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors[0].row").value(2))
				.andExpect(jsonPath("$.errors[0].message").value("Quantity must be a non-negative integer."));
	}
}
