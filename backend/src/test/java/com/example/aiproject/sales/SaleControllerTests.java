/** File summary: Exercises the sales HTTP contract, snapshots, rollback, and CSV validation. */
package com.example.aiproject.sales;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.example.aiproject.product.Product;
import com.example.aiproject.product.ProductRepository;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
class SaleControllerTests {
	@Autowired MockMvc mvc;
	@Autowired ProductRepository products;
	@Autowired SaleRepository sales;
	@Autowired JdbcTemplate jdbc;

	/** Clears committed records between HTTP requests in separate tests. */
	@BeforeEach @AfterEach
	void clear() {
		sales.deleteAll();
		products.deleteAll();
	}

	/** Creates and retrieves a sale with rounded tax and immutable product snapshots. */
	@Test
	void createsAndRetrievesSnapshots() throws Exception {
		Product product = products.save(new Product("A", "Original", "Office", 5, new BigDecimal("2.50")));
		String json = mvc.perform(post("/api/sales").with(user("test")).with(csrf())
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"orderNumber\":\"O-1\",\"items\":[{\"sku\":\"a\",\"quantity\":2,\"unitPrice\":0.25}]}"))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.subtotal").value(0.50))
				.andExpect(jsonPath("$.taxRate").value(0.13))
				.andExpect(jsonPath("$.tax").value(0.07))
				.andExpect(jsonPath("$.total").value(0.57))
				.andExpect(jsonPath("$.items[0].purchaseUnitPrice").value(2.50))
				.andReturn().getResponse().getContentAsString();
		product = products.findBySkuIgnoreCase("A").orElseThrow();
		assertThat(product.getQuantity()).isEqualTo(3);
		product.updateDetails("Changed", "New", 4, new BigDecimal("8.00"));
		products.saveAndFlush(product);
		org.springframework.test.util.JsonPathExpectationsHelper idPath =
				new org.springframework.test.util.JsonPathExpectationsHelper("$.id");
		Number id = (Number) idPath.evaluateJsonPath(json);
		mvc.perform(get("/api/sales/" + id).with(user("test")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.taxRate").value(0.13))
				.andExpect(jsonPath("$.items[0].productName").value("Original"))
				.andExpect(jsonPath("$.items[0].purchaseUnitPrice").value(2.50))
				.andExpect(jsonPath("$.items[0].unitPrice").value(0.25));
		mvc.perform(get("/api/sales").with(user("test")))
				.andExpect(status().isOk()).andExpect(jsonPath("$[0].orderNumber").value("O-1"))
				.andExpect(jsonPath("$[0].taxRate").value(0.13));
		jdbc.update("UPDATE sales SET tax_rate = 0.07, tax = 0.04, total = 0.54 WHERE id = ?", id);
		mvc.perform(get("/api/sales/" + id).with(user("test")))
				.andExpect(status().isOk()).andExpect(jsonPath("$.taxRate").value(0.07))
				.andExpect(jsonPath("$.tax").value(0.04)).andExpect(jsonPath("$.total").value(0.54));
	}

	/** Rejects an invalid or conflicting batch without leaving orders or stock changes. */
	@Test
	void rejectsWholeBatchAndDuplicates() throws Exception {
		products.save(new Product("A", "Item", "Office", 2, new BigDecimal("1.00")));
		MockMultipartFile file = csv("orderNumber,sku,quantity,unitPrice\nA,A,1,2.00\nB,A,2,2.00\n");
		mvc.perform(multipart("/api/sales/import").file(file).with(user("test")).with(csrf()))
				.andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("INSUFFICIENT_STOCK"))
				.andExpect(jsonPath("$.row").value(3));
		assertThat(products.findBySkuIgnoreCase("A").orElseThrow().getQuantity()).isEqualTo(2);
		mvc.perform(get("/api/sales").with(user("test"))).andExpect(jsonPath("$.length()").value(0));
		MockMultipartFile duplicate = csv("orderNumber,sku,quantity,unitPrice\nA,A,1,2\nA,a,1,3\n");
		mvc.perform(multipart("/api/sales/import").file(duplicate).with(user("test")).with(csrf()))
				.andExpect(status().isBadRequest()).andExpect(jsonPath("$.row").value(3));
	}

	/** Imports grouped orders and rejects an already recorded order. */
	@Test
	void importsGroupedOrders() throws Exception {
		products.save(new Product("A", "A", "Office", 5, new BigDecimal("1.00")));
		products.save(new Product("B", "B", "Office", 5, new BigDecimal("2.00")));
		MockMultipartFile file = csv("orderNumber,sku,quantity,unitPrice\nO1,A,1,0.25\nO2,A,1,1.00\nO1,B,2,0.25\n");
		mvc.perform(multipart("/api/sales/import").file(file).with(user("test")).with(csrf()))
				.andExpect(status().isOk()).andExpect(jsonPath("$.ordersCreated").value(2))
				.andExpect(jsonPath("$.linesProcessed").value(3))
				.andExpect(jsonPath("$.orders[0].subtotal").value(0.75))
				.andExpect(jsonPath("$.orders[0].taxRate").value(0.13))
				.andExpect(jsonPath("$.orders[0].tax").value(0.10))
				.andExpect(jsonPath("$.orders[1].taxRate").value(0.13))
				.andExpect(jsonPath("$.orders[0].items.length()").value(2));
		mvc.perform(multipart("/api/sales/import").file(file).with(user("test")).with(csrf()))
				.andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("DUPLICATE_ORDER"));
	}

	/** Validates prices, malformed files, missing records, authentication, and CSRF. */
	@Test
	void rejectsInvalidRequestsAndProtectsEndpoints() throws Exception {
		products.save(new Product("A", "Item", "Office", 2, new BigDecimal("1.00")));
		for (String price : new String[] {"-1", "1.001", "1.000", "10000000000", "1e100000000"}) {
			mvc.perform(post("/api/sales").with(user("test")).with(csrf()).contentType(MediaType.APPLICATION_JSON)
					.content("{\"orderNumber\":\"O\",\"items\":[{\"sku\":\"A\",\"quantity\":1,\"unitPrice\":" + price + "}]}"))
					.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_SALE"));
		}
		mvc.perform(multipart("/api/sales/import").file(csv("orderNumber,sku,quantity,unitPrice\nX,\"oops"))
				.with(user("test")).with(csrf())).andExpect(status().isBadRequest());
		mvc.perform(multipart("/api/sales/import").file(csv("orderNumber,sku,quantity,unitPrice\nX,UNKNOWN,1,1"))
				.with(user("test")).with(csrf())).andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.row").value(2));
		mvc.perform(post("/api/sales").with(user("test")).with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content("{\"orderNumber\":\"O\",\"items\":[{\"sku\":\"A\",\"quantity\":0,\"unitPrice\":1}]}"))
				.andExpect(status().isBadRequest());
		mvc.perform(get("/api/sales/999999").with(user("test")))
				.andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("SALE_NOT_FOUND"));
		mvc.perform(get("/api/sales")).andExpect(status().isUnauthorized());
		mvc.perform(post("/api/sales").with(user("test"))).andExpect(status().isForbidden());
	}

	/** Supports products retained with lowercase SKUs by a legacy schema migration. */
	@Test
	void sellsLegacyLowercaseSku() throws Exception {
		products.saveAndFlush(new Product("legacy", "Legacy", "Office", 2, new BigDecimal("1.00")));
		mvc.perform(post("/api/sales").with(user("test")).with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content("{\"orderNumber\":\"legacy-order\",\"items\":[{\"sku\":\"LEGACY\",\"quantity\":1,\"unitPrice\":1}]}"))
				.andExpect(status().isCreated()).andExpect(jsonPath("$.items[0].sku").value("legacy"));
	}

	/** Creates a multipart CSV file. */
	private MockMultipartFile csv(String content) {
		return new MockMultipartFile("file", "sales.csv", "text/csv", content.getBytes(StandardCharsets.UTF_8));
	}
}
