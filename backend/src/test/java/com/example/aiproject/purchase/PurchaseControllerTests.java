/** File summary: Exercises purchase HTTP contracts, validation, snapshots, and atomicity. */
package com.example.aiproject.purchase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.example.aiproject.product.Product;
import com.example.aiproject.product.ProductRepository;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.util.JsonPathExpectationsHelper;

@SpringBootTest
@AutoConfigureMockMvc
class PurchaseControllerTests {
	@Autowired MockMvc mvc;
	@Autowired ProductRepository products;
	@Autowired PurchaseRepository purchases;
	@Autowired JdbcTemplate jdbc;

	/** Clears committed records between requests. */
	@BeforeEach @AfterEach
	void clear() {
		purchases.deleteAll();
		products.deleteAll();
	}

	/** Groups receipts in first-seen order and preserves catalog and historical snapshots. */
	@Test
	void importsAndRetrievesSnapshots() throws Exception {
		products.saveAndFlush(new Product("legacy", "Original", "Office", 3, new BigDecimal("9.00")));
		String body = mvc.perform(multipart("/api/purchases/import").file(csv(
				"receiptNumber,sku,name,category,quantity,unitPrice\n"
				+ " R1 ,LEGACY,Changed,Other,2,0.25\n"
				+ "R2,new,,,3,2.00\n"
				+ "R1,NEW,New name,Tools,1,1.00\n"))
				.with(user("test")).with(csrf()))
				.andExpect(status().isOk()).andExpect(jsonPath("$.receiptsCreated").value(2))
				.andExpect(jsonPath("$.linesProcessed").value(3))
				.andExpect(jsonPath("$.receipts[0].subtotal").value(1.50))
				.andExpect(jsonPath("$.receipts[0].taxRate").value(0.13))
				.andExpect(jsonPath("$.receipts[0].tax").value(0.20))
				.andExpect(jsonPath("$.receipts[0].total").value(1.70))
				.andExpect(jsonPath("$.receipts[0].items[0].sku").value("legacy"))
				.andExpect(jsonPath("$.receipts[0].items[0].productName").value("Original"))
				.andExpect(jsonPath("$.receipts[0].items[0].category").value("Office"))
				.andExpect(jsonPath("$.receipts[0].items[0].unitPrice").value(0.25))
				.andExpect(jsonPath("$.receipts[0].items[0].purchaseUnitPrice").doesNotExist())
				.andReturn().getResponse().getContentAsString();
		Number id = (Number) new JsonPathExpectationsHelper("$.receipts[0].id").evaluateJsonPath(body);
		Product existing = products.findBySkuIgnoreCase("legacy").orElseThrow();
		assertThat(existing.getQuantity()).isEqualTo(5);
		assertThat(existing.getName()).isEqualTo("Original");
		assertThat(existing.getUnitPrice()).isEqualByComparingTo("0.25");
		Product created = products.findBySkuIgnoreCase("new").orElseThrow();
		assertThat(created.getQuantity()).isEqualTo(4);
		assertThat(created.getUnitPrice()).isEqualByComparingTo("2.00");
		created.updateDetails("Later", "Later", 7, new BigDecimal("9.00"));
		products.saveAndFlush(created);
		jdbc.update("UPDATE purchases SET tax_rate = 0.07 WHERE id = ?", id);
		mvc.perform(get("/api/purchases/" + id).with(user("test")))
				.andExpect(status().isOk()).andExpect(jsonPath("$.taxRate").value(0.07))
				.andExpect(jsonPath("$.items[1].productName").value("New name"))
				.andExpect(jsonPath("$.items[1].unitPrice").value(1.00));
		mvc.perform(get("/api/purchases").with(user("test")))
				.andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2));
	}

	/** Creates an individual receipt and enforces authentication and CSRF. */
	@Test
	void createsJsonAndProtectsEndpoints() throws Exception {
		String json = "{\"receiptNumber\":\"R\",\"items\":[{\"sku\":\"a\",\"name\":\"A\",\"category\":\"C\",\"quantity\":2,\"unitPrice\":0.25}]}";
		mvc.perform(post("/api/purchases").with(user("test")).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(json))
				.andExpect(status().isCreated()).andExpect(jsonPath("$.tax").value(0.07));
		mvc.perform(post("/api/purchases").with(user("test")).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(json))
				.andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("DUPLICATE_RECEIPT"));
		mvc.perform(get("/api/purchases/999999").with(user("test")))
				.andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("PURCHASE_NOT_FOUND"));
		mvc.perform(get("/api/purchases")).andExpect(status().isUnauthorized());
		mvc.perform(post("/api/purchases").with(user("test"))).andExpect(status().isForbidden());
		mvc.perform(multipart("/api/purchases/import").file(csv("")).with(user("test")))
				.andExpect(status().isForbidden());
	}

	/** Rejects invalid values and rolls back earlier receipts and product creation. */
	@Test
	void rejectsInvalidBatchesAtomically() throws Exception {
		products.saveAndFlush(new Product("A", "A", "C", Integer.MAX_VALUE, BigDecimal.ONE));
		String prefix = "receiptNumber,sku,name,category,quantity,unitPrice\n";
		mvc.perform(multipart("/api/purchases/import").file(csv(prefix + "R1,NEW,New,C,1,1\nR2,A,,,1,2\n"))
				.with(user("test")).with(csrf()))
				.andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("STOCK_OVERFLOW"))
				.andExpect(jsonPath("$.row").value(3));
		assertThat(purchases.count()).isZero();
		assertThat(products.findBySkuIgnoreCase("NEW")).isEmpty();
		assertThat(products.findBySkuIgnoreCase("A").orElseThrow().getUnitPrice()).isEqualByComparingTo("1");
		for (String rows : new String[] {
				"R,A,,,1,1\nR,a,,,1,1\n", "R,NEW,,,1,1\n", "R,A,,,0,1\n",
				"R,A,,,1,-1\n", "R,A,,,1,1.001\n", "R,A,,,1,10000000000\n",
				"R,A,,,2147483648,1\n"}) {
			mvc.perform(multipart("/api/purchases/import").file(csv(prefix + rows)).with(user("test")).with(csrf()))
					.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_PURCHASE"));
		}
		mvc.perform(multipart("/api/purchases/import").file(csv(prefix + "R,\"bad")).with(user("test")).with(csrf()))
				.andExpect(status().isBadRequest());
		mvc.perform(post("/api/purchases").with(user("test")).with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content("{\"receiptNumber\":\"R\",\"items\":[{\"sku\":\"A\",\"quantity\":1.5,\"unitPrice\":1}]}"))
				.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_PURCHASE"));
		assertThat(purchases.count()).isZero();
	}

	/** Constructs an uploaded CSV. */
	private MockMultipartFile csv(String content) {
		return new MockMultipartFile("file", "purchases.csv", "text/csv", content.getBytes(StandardCharsets.UTF_8));
	}
}
