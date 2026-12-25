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
	private static final String DETAIL_HEADER = "company,date,orderId,productId,productName,specification,quantity,unitPrice,totalPriceBeforeTax,tax,totalPriceAfterTax\n";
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

		/** Imports interleaved orders with cumulative rounding, optional amounts, and a checked summary. */
		@Test
		void importsDetailedSnapshotsAndSummary() throws Exception {
			String csv = DETAIL_HEADER
					+ "Acme,2026-12-25,R1,A,Alpha,Large,1,0.05,0.05,0.01,0.06\n"
					+ "Other,2026-12-24,R2,C,Gamma,,1,0.10,,,\n"
					+ "Acme,2026-12-25,R1,B,Beta,,1,0.05,0.05,0.00,0.05\n"
					+ "SUMMARY,,,,,,,,0.20,0.02,0.22\n";
			String body = mvc.perform(multipart("/api/purchases/import").file(csv(csv)).with(user("test")).with(csrf()))
					.andExpect(status().isOk()).andExpect(jsonPath("$.receiptsCreated").value(2))
					.andExpect(jsonPath("$.linesProcessed").value(3))
					.andExpect(jsonPath("$.receipts[0].company").value("Acme"))
					.andExpect(jsonPath("$.receipts[0].purchaseDate").value("2026-12-25"))
					.andExpect(jsonPath("$.receipts[0].items[0].specification").value("Large"))
					.andExpect(jsonPath("$.receipts[0].items[0].unit").doesNotExist())
					.andExpect(jsonPath("$.receipts[0].items[0].tax").value(0.01))
					.andExpect(jsonPath("$.receipts[0].items[1].tax").value(0.00))
					.andExpect(jsonPath("$.receipts[0].items[0].exactAmounts.tax").value("0.01"))
					.andExpect(jsonPath("$.receipts[0].items[1].exactAmounts.tax").value("0.00"))
					.andExpect(jsonPath("$.receipts[0].items[1].totalAfterTax").value(0.05))
					.andReturn().getResponse().getContentAsString();
			Number id = (Number) new JsonPathExpectationsHelper("$.receipts[0].id").evaluateJsonPath(body);
			assertThat(products.findBySkuIgnoreCase("A").orElseThrow().getCategory()).isEqualTo("Uncategorized");
			mvc.perform(get("/api/purchases/" + id).with(user("test")))
					.andExpect(status().isOk()).andExpect(jsonPath("$.items[0].specification").value("Large"))
					.andExpect(jsonPath("$.items[1].tax").value(0.00));
		}

		/** Rejects invalid detailed rows and summaries without persisting products or receipts. */
		@Test
		void rejectsInvalidDetailedValuesAtomically() throws Exception {
			String valid = "Acme,2026-12-25,R,A,Alpha,,1,0.05,0.05,0.01,0.06\n";
			String[] invalid = {
					"Acme,2026-02-30,R,A,Alpha,,1,0.05,,,\n",
					"Acme,2026-12-25,R,A,Alpha,,,0.05,,,\n",
					"Acme,2026-12-25,R,A,,,1,0.05,,,\n",
					"Acme,2026-12-25,R,A,Alpha,,1,0.05,0.06,,\n",
					"Acme,2026-12-25,R,A,Alpha,,1,0.05,,0.00,\n",
					"Acme,2026-12-25,R,A,Alpha,,1,0.05,,,0.05\n",
					valid + "Other,2026-12-25,R,B,Beta,,1,1,,,\n",
					valid + "Acme,2026-12-24,R,B,Beta,,1,1,,,\n",
					valid + "SUMMARY,,,,,,,,0.05,0.00,0.05\n",
					valid + "SUMMARY,,,,,,,,0.05,,0.06\n",
					valid + "SUMMARY,,,,,,,,0.05,0.01,0.06\n" + valid,
					valid + "SUMMARY,,,X,,,,,0.05,0.01,0.06\n"
			};
			for (String rows : invalid) {
				mvc.perform(multipart("/api/purchases/import").file(csv(DETAIL_HEADER + rows)).with(user("test")).with(csrf()))
						.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_PURCHASE"))
						.andExpect(jsonPath("$.row").isNumber());
				assertThat(purchases.count()).isZero();
				assertThat(products.count()).isZero();
			}
		}

		/** Preserves absent legacy metadata and derives line taxes from the stored rate. */
		@Test
		void derivesLegacyLineTax() throws Exception {
			String content = "receiptNumber,sku,name,category,quantity,unitPrice\nR,A,A,C,1,0.05\nR,B,B,C,1,0.05\n";
			mvc.perform(multipart("/api/purchases/import").file(csv(content)).with(user("test")).with(csrf()))
					.andExpect(status().isOk()).andExpect(jsonPath("$.receipts[0].company").doesNotExist())
					.andExpect(jsonPath("$.receipts[0].purchaseDate").doesNotExist())
					.andExpect(jsonPath("$.receipts[0].items[0].tax").value(0.01))
					.andExpect(jsonPath("$.receipts[0].items[1].tax").value(0.00))
					.andExpect(jsonPath("$.receipts[0].tax").value(0.01));
		}

	/** Accepts optional JSON metadata while retaining the legacy catalog contract. */
	@Test
	void createsJsonWithOptionalSnapshots() throws Exception {
		String json = "{\"receiptNumber\":\"J\",\"company\":\"Acme\",\"purchaseDate\":\"2026-12-25\","
				+ "\"items\":[{\"sku\":\"X\",\"name\":\"X\",\"category\":\"C\",\"quantity\":2,"
				+ "\"unitPrice\":1,\"specification\":\"Large\"}]}";
		mvc.perform(post("/api/purchases").with(user("test")).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content(json))
				.andExpect(status().isCreated()).andExpect(jsonPath("$.company").value("Acme"))
				.andExpect(jsonPath("$.purchaseDate").value("2026-12-25"))
				.andExpect(jsonPath("$.items[0].unit").doesNotExist())
				.andExpect(jsonPath("$.items[0].specification").value("Large"))
				.andExpect(jsonPath("$.items[0].tax").value(0.26));
	}

	/** Returns exact decimal strings even when receipt amounts exceed JavaScript's safe integer cents. */
	@Test
	void returnsExactAmountsOnCreateAndRetrieve() throws Exception {
		String json = "{\"receiptNumber\":\"LARGE\",\"items\":[{\"sku\":\"X\",\"name\":\"X\","
				+ "\"category\":\"C\",\"quantity\":1000000,\"unitPrice\":9999999999.99}]}";
		String body = mvc.perform(post("/api/purchases").with(user("test")).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content(json))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.subtotal").isNumber())
				.andExpect(jsonPath("$.items[0].unitPrice").isNumber())
				.andExpect(jsonPath("$.exactAmounts.subtotal").value("9999999999990000.00"))
				.andExpect(jsonPath("$.exactAmounts.tax").value("1299999999998700.00"))
				.andExpect(jsonPath("$.exactAmounts.total").value("11299999999988700.00"))
				.andExpect(jsonPath("$.items[0].exactAmounts.unitPrice").value("9999999999.99"))
				.andExpect(jsonPath("$.items[0].exactAmounts.lineTotal").value("9999999999990000.00"))
				.andExpect(jsonPath("$.items[0].exactAmounts.tax").value("1299999999998700.00"))
				.andExpect(jsonPath("$.items[0].exactAmounts.totalAfterTax").value("11299999999988700.00"))
				.andReturn().getResponse().getContentAsString();
		Number id = (Number) new JsonPathExpectationsHelper("$.id").evaluateJsonPath(body);
		mvc.perform(get("/api/purchases/" + id).with(user("test")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.exactAmounts.total").value("11299999999988700.00"))
				.andExpect(jsonPath("$.items[0].exactAmounts.totalAfterTax").value("11299999999988700.00"));
	}

	/** Keeps accepting legacy files with unrelated extra columns. */
	@Test
	void acceptsLegacyCsvWithUnrelatedExtraColumn() throws Exception {
		String csv = "receiptNumber,sku,name,category,quantity,unitPrice,note\nR,A,A,C,1,1,ignored\n";
		mvc.perform(multipart("/api/purchases/import").file(csv(csv)).with(user("test")).with(csrf()))
				.andExpect(status().isOk()).andExpect(jsonPath("$.receipts[0].receiptNumber").value("R"))
				.andExpect(jsonPath("$.receipts[0].company").doesNotExist());
	}

	/** Rejects an obsolete unit column instead of silently discarding its values. */
	@Test
	void rejectsRemovedUnitColumn() throws Exception {
		String csv = DETAIL_HEADER.trim() + ",unit\n"
				+ "Acme,2026-01-01,R,A,Alpha,,2,1,2,0.26,2.26,box\n";
		mvc.perform(multipart("/api/purchases/import").file(csv(csv)).with(user("test")).with(csrf()))
				.andExpect(status().isBadRequest()).andExpect(jsonPath("$.row").value(1))
				.andExpect(jsonPath("$.message").value("The unit column is no longer supported; remove it from the sheet."));
		assertThat(purchases.count()).isZero();
		assertThat(products.count()).isZero();
	}

	/** Allows a missing specification column and treats a named SUMMARY company as a purchase. */
	@Test
	void importsSummaryCompanyWithoutSpecificationColumn() throws Exception {
		String header = "company,date,orderId,productId,productName,quantity,unitPrice,totalPriceBeforeTax,tax,totalPriceAfterTax\n";
		String rows = "SUMMARY,0001-01-01,R,A,Alpha,1,1,1,0.13,1.13\n"
				+ "Other,2026-01-01,R2,B,Beta,1,1,,,\n"
				+ "SUMMARY,,,,,,,2,0.26,2.26\n";
		String body = mvc.perform(multipart("/api/purchases/import").file(csv(header + rows)).with(user("test")).with(csrf()))
				.andExpect(status().isOk()).andExpect(jsonPath("$.receiptsCreated").value(2))
				.andExpect(jsonPath("$.linesProcessed").value(2))
				.andExpect(jsonPath("$.receipts[0].company").value("SUMMARY"))
				.andExpect(jsonPath("$.receipts[0].purchaseDate").value("0001-01-01"))
				.andExpect(jsonPath("$.receipts[0].items[0].specification").doesNotExist())
				.andReturn().getResponse().getContentAsString();
		Number id = (Number) new JsonPathExpectationsHelper("$.receipts[0].id").evaluateJsonPath(body);
		mvc.perform(get("/api/purchases/" + id).with(user("test")))
				.andExpect(status().isOk()).andExpect(jsonPath("$.company").value("SUMMARY"))
				.andExpect(jsonPath("$.items[0].specification").doesNotExist());
	}

	/** Rejects each mixed-schema column at the header without dropping data or mutating stock. */
	@Test
	void rejectsMixedLegacyAndDetailedHeaders() throws Exception {
		String legacyHeader = "receiptNumber,sku,name,category,quantity,unitPrice";
		for (String extra : new String[] {"company", "date", "orderId", "productId", "productName",
				"specification", "unit", "totalPriceBeforeTax", "tax", "totalPriceAfterTax"}) {
			String csv = legacyHeader + "," + extra + "\nR,A,Alpha,C,1,1,value\n";
			mvc.perform(multipart("/api/purchases/import").file(csv(csv)).with(user("test")).with(csrf()))
					.andExpect(status().isBadRequest()).andExpect(jsonPath("$.row").value(1))
					.andExpect(jsonPath("$.code").value("INVALID_PURCHASE"));
		}
		mvc.perform(multipart("/api/purchases/import").file(csv(DETAIL_HEADER.trim() + ",sku\n"
				+ "Acme,2026-01-01,R,A,Alpha,,1,1,,,,A\n")).with(user("test")).with(csrf()))
				.andExpect(status().isBadRequest()).andExpect(jsonPath("$.row").value(1));
		assertThat(purchases.count()).isZero();
		assertThat(products.count()).isZero();
	}

	/** Rejects zero-year dates and malformed or misplaced blank-order summary footers atomically. */
	@Test
	void rejectsInvalidBusinessDatesAndSummaryFooters() throws Exception {
		String valid = "Acme,2026-01-01,R,A,Alpha,,1,1,,,\n";
		String[] invalid = {
				valid + "Acme,0000-01-01,R2,B,Beta,,1,1,,,\n",
				valid + "SUMMARY,,,,,,,,1,0.12,1.12\n",
				valid + "SUMMARY,2026-01-01,,,,,,,1,0.13,1.13\n",
				valid + "SUMMARY,,,,,,,,1,0.13,1.13\n" + valid
		};
		for (String rows : invalid) {
			mvc.perform(multipart("/api/purchases/import").file(csv(DETAIL_HEADER + rows)).with(user("test")).with(csrf()))
					.andExpect(status().isBadRequest()).andExpect(jsonPath("$.row").value(3))
					.andExpect(jsonPath("$.code").value("INVALID_PURCHASE"));
			assertThat(purchases.count()).isZero();
			assertThat(products.count()).isZero();
		}
	}

	/** Snapshots each supplier name without changing existing catalog metadata. */
	@Test
	void snapshotsDetailedSupplierNameForExistingSku() throws Exception {
		products.saveAndFlush(new Product("A", "Catalog name", "Catalog category", 0, BigDecimal.ONE));
		String csv = DETAIL_HEADER + "Acme,2026-12-25,R,A,Supplier name,Special,1,1,1,0.13,1.13\n";
		String body = mvc.perform(multipart("/api/purchases/import").file(csv(csv)).with(user("test")).with(csrf()))
				.andExpect(status().isOk()).andExpect(jsonPath("$.receipts[0].items[0].productName").value("Supplier name"))
				.andExpect(jsonPath("$.receipts[0].items[0].lineTotal").value(1))
				.andExpect(jsonPath("$.receipts[0].items[0].tax").value(0.13))
				.andExpect(jsonPath("$.receipts[0].items[0].totalAfterTax").value(1.13))
				.andReturn().getResponse().getContentAsString();
		Number id = (Number) new JsonPathExpectationsHelper("$.receipts[0].id").evaluateJsonPath(body);
		assertThat(products.findBySkuIgnoreCase("A").orElseThrow().getName()).isEqualTo("Catalog name");
		assertThat(products.findBySkuIgnoreCase("A").orElseThrow().getCategory()).isEqualTo("Catalog category");
		mvc.perform(get("/api/purchases/" + id).with(user("test")))
				.andExpect(status().isOk()).andExpect(jsonPath("$.items[0].productName").value("Supplier name"));
		mvc.perform(multipart("/api/purchases/import").file(csv(DETAIL_HEADER
				+ "Acme,2026-12-25,R2,A,,,1,1,,,\n")).with(user("test")).with(csrf()))
				.andExpect(status().isBadRequest()).andExpect(jsonPath("$.row").value(2));
	}
	/** Constructs an uploaded CSV. */
	private MockMultipartFile csv(String content) {
		return new MockMultipartFile("file", "purchases.csv", "text/csv", content.getBytes(StandardCharsets.UTF_8));
	}
}
