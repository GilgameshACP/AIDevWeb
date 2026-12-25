/** File summary: Verifies concurrent purchase, sale, and catalog inventory operations. */
package com.example.aiproject.purchase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.example.aiproject.product.*;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
class PurchaseConcurrencyTests {
	@Autowired PurchaseService service;
	@Autowired PurchaseRepository purchases;
	@MockitoSpyBean ProductRepository products;
	@Autowired ProductCatalogService catalog;
	@Autowired MockMvc mvc;
	@Autowired JdbcTemplate jdbc;

	/** Clears committed records before and after each test. */
	@BeforeEach @AfterEach
	void clear() {
		jdbc.update("DELETE FROM sale_items");
		jdbc.update("DELETE FROM sales");
		purchases.deleteAll();
		products.deleteAll();
	}

	/** Ensures concurrent creation never loses inventory or overwrites product data. */
	@Test
	void concurrentNewSkuCreation() throws Exception {
		CountDownLatch bothAbsent = new CountDownLatch(2);
		doAnswer(invocation -> {
			bothAbsent.countDown();
			if (!bothAbsent.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("Race did not start");
			return java.util.Optional.empty();
		}).when(products).lockBySku(eq("A"));
		List<Object> outcomes = race(() -> create("R1", "A"), () -> create("R2", "A"));
		long successes = outcomes.stream().filter(PurchaseContracts.Response.class::isInstance).count();
		assertThat(successes).as("Outcomes: %s", outcomes).isEqualTo(1);
		assertThat(outcomes.stream().filter(o -> o instanceof PurchaseException e
				&& e.code.equals("SKU_CONFLICT"))).hasSize(1);
		assertThat(products.findBySkuIgnoreCase("A").orElseThrow().getQuantity()).isEqualTo((int) successes);
		assertThat(purchases.count()).isEqualTo(successes);
	}

	/** Enforces unique receipt numbers under simultaneous requests. */
	@Test
	void concurrentDuplicateReceipt() throws Exception {
		products.saveAndFlush(new Product("A", "A", "C", 0, BigDecimal.ONE));
		List<Object> outcomes = race(() -> create("R", "A"), () -> create("R", "A"));
		assertThat(outcomes.stream().filter(PurchaseContracts.Response.class::isInstance)).hasSize(1);
		assertThat(outcomes.stream().filter(o -> o instanceof PurchaseException e
				&& e.code.equals("DUPLICATE_RECEIPT"))).hasSize(1);
		assertThat(products.findBySkuIgnoreCase("A").orElseThrow().getQuantity()).isEqualTo(1);
	}

	/** Serializes sales and catalog replacements against purchase stock updates. */
	@Test
	void serializesWithSalesAndCatalog() throws Exception {
		products.saveAndFlush(new Product("A", "A", "C", 10, BigDecimal.ONE));
		List<Object> sale = race(() -> create("R", "A"), () -> mvc.perform(post("/api/sales")
				.with(user("test")).with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content("{\"orderNumber\":\"S\",\"items\":[{\"sku\":\"A\",\"quantity\":2,\"unitPrice\":4}]}"))
				.andReturn().getResponse().getStatus());
		assertThat(sale.get(0)).isInstanceOf(PurchaseContracts.Response.class);
		assertThat(sale.get(1)).isEqualTo(201);
		assertThat(products.findBySkuIgnoreCase("A").orElseThrow().getQuantity()).isEqualTo(9);
		MockMultipartFile file = new MockMultipartFile("file", "products.csv", "text/csv",
				"sku,name,category,quantity,unitPrice\nA,Updated,C,20,3\n".getBytes(StandardCharsets.UTF_8));
		List<Object> imported = race(() -> create("R2", "A"), () -> catalog.importProducts(file));
		assertThat(imported).noneMatch(o -> o instanceof Exception);
		Product product = products.findBySkuIgnoreCase("A").orElseThrow();
		assertThat(product.getQuantity()).isIn(20, 21);
		assertThat(product.getUnitPrice()).isEqualByComparingTo(product.getQuantity() == 20 ? "3" : "2");
	}

	/** Records one receipt with a new or existing product. */
	private Object create(String number, String sku) {
		return service.create(new PurchaseContracts.Request(number, List.of(
				new PurchaseContracts.LineRequest(sku, "A", "C", BigDecimal.ONE, new BigDecimal("2"), null)),
				null, null));
	}

	/** Runs both operations with a common start signal. */
	private List<Object> race(Callable<Object> a, Callable<Object> b) throws Exception {
		ExecutorService executor = Executors.newFixedThreadPool(2);
		CountDownLatch start = new CountDownLatch(1);
		try {
			Future<Object> first = executor.submit(() -> execute(start, a));
			Future<Object> second = executor.submit(() -> execute(start, b));
			start.countDown();
			return List.of(first.get(30, TimeUnit.SECONDS), second.get(30, TimeUnit.SECONDS));
		} finally {
			executor.shutdownNow();
			executor.awaitTermination(30, TimeUnit.SECONDS);
		}
	}

	/** Returns either an operation result or its failure. */
	private Object execute(CountDownLatch start, Callable<Object> operation) throws Exception {
		start.await();
		try { return operation.call(); } catch (Exception e) { return e; }
	}
}
