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
	private static final String DETAIL_HEADER = "company,date,orderId,productId,productName,specification,quantity,unitPrice,totalPriceBeforeTax,tax,totalPriceAfterTax\n";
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

	/** Preserves exact large amounts as strings while retaining the numeric sales fields. */
	@Test
	void returnsExactAmountsForLargeSale() throws Exception {
		products.save(new Product("LARGE", "Large order", "Office", 9008, new BigDecimal("4.37")));
		String json = mvc.perform(post("/api/sales").with(user("test")).with(csrf())
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"orderNumber\":\"large-order\",\"items\":[{\"sku\":\"LARGE\",\"quantity\":9008,\"unitPrice\":9999999999.99}]}"))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.subtotal").isNumber())
				.andExpect(jsonPath("$.tax").isNumber())
				.andExpect(jsonPath("$.total").isNumber())
				.andExpect(jsonPath("$.exactAmounts.subtotal").value("90079999999909.92"))
				.andExpect(jsonPath("$.exactAmounts.tax").value("11710399999988.29"))
				.andExpect(jsonPath("$.exactAmounts.total").value("101790399999898.21"))
				.andExpect(jsonPath("$.items[0].purchaseUnitPrice").isNumber())
				.andExpect(jsonPath("$.items[0].unitPrice").isNumber())
				.andExpect(jsonPath("$.items[0].lineTotal").isNumber())
				.andExpect(jsonPath("$.items[0].exactAmounts.purchaseUnitPrice").value("4.37"))
				.andExpect(jsonPath("$.items[0].exactAmounts.unitPrice").value("9999999999.99"))
				.andExpect(jsonPath("$.items[0].exactAmounts.lineTotal").value("90079999999909.92"))
				.andReturn().getResponse().getContentAsString();
		Number id = (Number) new org.springframework.test.util.JsonPathExpectationsHelper("$.id").evaluateJsonPath(json);
		mvc.perform(get("/api/sales/" + id).with(user("test")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.exactAmounts.subtotal").value("90079999999909.92"))
				.andExpect(jsonPath("$.exactAmounts.tax").value("11710399999988.29"))
				.andExpect(jsonPath("$.exactAmounts.total").value("101790399999898.21"))
				.andExpect(jsonPath("$.items[0].exactAmounts.purchaseUnitPrice").value("4.37"))
				.andExpect(jsonPath("$.items[0].exactAmounts.unitPrice").value("9999999999.99"))
				.andExpect(jsonPath("$.items[0].exactAmounts.lineTotal").value("90079999999909.92"));
		mvc.perform(get("/api/sales").with(user("test")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$[0].exactAmounts.total").value("101790399999898.21"))
				.andExpect(jsonPath("$[0].items[0].exactAmounts.lineTotal").value("90079999999909.92"));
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
				.andExpect(jsonPath("$.orders[0].exactAmounts.total").value("0.85"))
				.andExpect(jsonPath("$.orders[0].items[0].exactAmounts.lineTotal").value("0.25"))
				.andExpect(jsonPath("$.orders[1].taxRate").value(0.13))
				.andExpect(jsonPath("$.orders[0].items.length()").value(2));
		mvc.perform(multipart("/api/sales/import").file(file).with(user("test")).with(csrf()))
				.andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("DUPLICATE_ORDER"));
	}

	/** Checks optional pre-tax line totals without accepting a partially invalid sheet. */
	@Test
	void validatesOptionalCsvLineTotals() throws Exception {
		products.save(new Product("A", "A", "Office", 10, new BigDecimal("1.00")));
		String header = "orderNumber,sku,quantity,unitPrice,totalPrice\n";
		for (String total : new String[] {"1.99", "2.001", "-2", "invalid"}) {
			MockMultipartFile invalid = csv(header + "O1,A,1,1,1.00\nO2,A,2,1," + total + "\n");
			mvc.perform(multipart("/api/sales/import").file(invalid).with(user("test")).with(csrf()))
					.andExpect(status().isBadRequest()).andExpect(jsonPath("$.row").value(3));
			assertThat(products.findBySkuIgnoreCase("A").orElseThrow().getQuantity()).isEqualTo(10);
			assertThat(sales.count()).isZero();
		}
		MockMultipartFile valid = csv(header + "O1,A,1,1,1.00\nO2,A,2,1,\n");
		mvc.perform(multipart("/api/sales/import").file(valid).with(user("test")).with(csrf()))
				.andExpect(status().isOk()).andExpect(jsonPath("$.ordersCreated").value(2));
		assertThat(products.findBySkuIgnoreCase("A").orElseThrow().getQuantity()).isEqualTo(7);
	}

	/** Records detailed sales, supplier-provided names, and per-line rounded tax snapshots. */
	@Test
	void importsDetailedSalesAndSummary() throws Exception {
		products.saveAndFlush(new Product("A", "Catalog name", "C", 4, new BigDecimal("1.00")));
		products.saveAndFlush(new Product("B", "Other", "C", 4, new BigDecimal("1.00")));
		String csv = DETAIL_HEADER
				+ "Customer,2026-03-01,O1,A,Sheet name,Large,1,0.05,0.05,0.01,0.06\n"
				+ "Other,2026-03-02,O2,A,Sheet name,,1,0.10,,,\n"
				+ "Customer,2026-03-01,O1,B,Other,,1,0.05,0.05,0.00,0.05\n"
				+ "SUMMARY,,,,,,,,0.20,0.02,0.22\n";
		String body = mvc.perform(multipart("/api/sales/import").file(csv(csv)).with(user("test")).with(csrf()))
				.andExpect(status().isOk()).andExpect(jsonPath("$.ordersCreated").value(2))
				.andExpect(jsonPath("$.orders[0].company").value("Customer"))
				.andExpect(jsonPath("$.orders[0].saleDate").value("2026-03-01"))
				.andExpect(jsonPath("$.orders[0].items[0].productName").value("Sheet name"))
				.andExpect(jsonPath("$.orders[0].items[0].specification").value("Large"))
				.andExpect(jsonPath("$.orders[0].items[0].tax").value(0.01))
				.andExpect(jsonPath("$.orders[0].items[0].exactAmounts.totalAfterTax").value("0.06"))
				.andExpect(jsonPath("$.orders[0].items[1].tax").value(0.00))
				.andExpect(jsonPath("$.orders[0].items[1].totalAfterTax").value(0.05))
				.andReturn().getResponse().getContentAsString();
		Number id = (Number) new org.springframework.test.util.JsonPathExpectationsHelper("$.orders[0].id").evaluateJsonPath(body);
		assertThat(products.findBySkuIgnoreCase("A").orElseThrow().getName()).isEqualTo("Catalog name");
		assertThat(products.findBySkuIgnoreCase("A").orElseThrow().getQuantity()).isEqualTo(2);
		mvc.perform(get("/api/sales/" + id).with(user("test")))
				.andExpect(status().isOk()).andExpect(jsonPath("$.saleDate").value("2026-03-01"))
				.andExpect(jsonPath("$.items[0].specification").value("Large"))
				.andExpect(jsonPath("$.items[1].tax").value(0.00));
	}

	/** Rejects invalid detailed sheets atomically, including after orders have been processed. */
	@Test
	void rejectsInvalidDetailedSalesAtomically() throws Exception {
		products.saveAndFlush(new Product("A", "A", "C", 5, BigDecimal.ONE));
		String valid = "Acme,2026-03-01,O1,A,Name,,1,1,1,0.13,1.13\n";
		String[] invalid = {
				"Acme,0000-01-01,O1,A,Name,,1,1,,,\n",
				",2026-03-01,O1,A,Name,,1,1,,,\n",
				"Acme,2026-03-01,O1,A,,,1,1,,,\n",
				"Acme,2026-03-01,O1,A,Name,,1,1,2,,\n",
				"Acme,2026-03-01,O1,A,Name,,1,1,,0.12,\n",
				"Acme,2026-03-01,O1,A,Name,,1,1,,,1.12\n",
				valid + "Other,2026-03-01,O1,A,Name,,1,1,,,\n",
				valid + "SUMMARY,,,,,,,,1,0.12,1.12\n",
				valid + "SUMMARY,,,,,,,,1,0.13,1.13\n" + valid
		};
		for (String rows : invalid) {
			mvc.perform(multipart("/api/sales/import").file(csv(DETAIL_HEADER + rows)).with(user("test")).with(csrf()))
					.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_SALE"));
			assertThat(sales.count()).isZero();
			assertThat(products.findBySkuIgnoreCase("A").orElseThrow().getQuantity()).isEqualTo(5);
		}
		mvc.perform(multipart("/api/sales/import").file(csv(DETAIL_HEADER.trim() + ",sku\n"
				+ "Acme,2026-03-01,O1,A,Name,,1,1,,,,A\n")).with(user("test")).with(csrf()))
				.andExpect(status().isBadRequest()).andExpect(jsonPath("$.row").value(1));
	}

	/** Allows an omitted specification column and a customer actually named SUMMARY. */
	@Test
	void importsWithoutSpecificationColumn() throws Exception {
		products.saveAndFlush(new Product("A", "A", "C", 2, BigDecimal.ONE));
		String csv = "company,date,orderId,productId,productName,quantity,unitPrice,totalPriceBeforeTax,tax,totalPriceAfterTax\n"
				+ "SUMMARY,2026-03-01,O1,A,Name,1,1,1,0.13,1.13\n"
				+ "SUMMARY,,,,,,,1,0.13,1.13\n";
		mvc.perform(multipart("/api/sales/import").file(csv(csv)).with(user("test")).with(csrf()))
				.andExpect(status().isOk()).andExpect(jsonPath("$.orders[0].company").value("SUMMARY"))
				.andExpect(jsonPath("$.orders[0].items[0].specification").doesNotExist());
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
