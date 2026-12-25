/** File summary: Verifies sales and product imports serialize inventory and order mutations. */
package com.example.aiproject.sales;

import static org.assertj.core.api.Assertions.assertThat;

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
import org.springframework.mock.web.MockMultipartFile;

@SpringBootTest
class SaleConcurrencyTests {
	@Autowired SaleService service;
	@Autowired SaleRepository sales;
	@Autowired ProductRepository products;
	@Autowired ProductCatalogService catalog;

	/** Clears database state before and after each concurrency test. */
	@BeforeEach @AfterEach
	void clear() {
		sales.deleteAll();
		products.deleteAll();
	}

	/** Allows only one of two simultaneous sales to consume the last unit. */
	@Test
	void preventsOverselling() throws Exception {
		products.saveAndFlush(new Product("A", "A", "Office", 1, new BigDecimal("1.00")));
		List<Object> outcomes = race(() -> create("O1", "A"), () -> create("O2", "A"));
		assertThat(outcomes.stream().filter(SaleContracts.Response.class::isInstance)).hasSize(1);
		assertThat(outcomes.stream().filter(value -> value instanceof SaleException e
				&& e.code.equals("INSUFFICIENT_STOCK"))).hasSize(1);
		assertThat(products.findBySkuIgnoreCase("A").orElseThrow().getQuantity()).isZero();
		assertThat(sales.count()).isEqualTo(1);
	}

	/** Protects the unique order number even for sales locking different products. */
	@Test
	void preventsConcurrentDuplicateOrders() throws Exception {
		products.saveAllAndFlush(List.of(
				new Product("A", "A", "Office", 1, new BigDecimal("1.00")),
				new Product("B", "B", "Office", 1, new BigDecimal("1.00"))));
		List<Object> outcomes = race(() -> create("O", "A"), () -> create("O", "B"));
		assertThat(outcomes.stream().filter(SaleContracts.Response.class::isInstance)).hasSize(1);
		assertThat(outcomes.stream().filter(value -> value instanceof SaleException e
				&& e.code.equals("DUPLICATE_ORDER"))).hasSize(1);
		assertThat(sales.count()).isEqualTo(1);
		assertThat(products.findAll().stream().mapToInt(Product::getQuantity).sum()).isEqualTo(1);
	}

	/** Serializes product CSV replacement and a sale against the same locked row. */
	@Test
	void serializesCatalogImportAndSale() throws Exception {
		products.saveAndFlush(new Product("A", "Old", "Office", 10, new BigDecimal("1.00")));
		MockMultipartFile file = new MockMultipartFile("file", "products.csv", "text/csv",
				"sku,name,category,quantity,unitPrice\nA,New,Office,20,2.00\n".getBytes(StandardCharsets.UTF_8));
		List<Object> outcomes = race(() -> create("O", "A"), () -> catalog.importProducts(file));
		assertThat(outcomes).noneMatch(value -> value instanceof Exception);
		SaleContracts.Response sale = (SaleContracts.Response) outcomes.get(0);
		Product product = products.findBySkuIgnoreCase("A").orElseThrow();
		if (sale.items().get(0).purchaseUnitPrice().compareTo(new BigDecimal("1.00")) == 0) {
			assertThat(product.getQuantity()).isEqualTo(20);
		} else {
			assertThat(sale.items().get(0).purchaseUnitPrice()).isEqualByComparingTo("2.00");
			assertThat(product.getQuantity()).isEqualTo(19);
		}
	}

	/** Runs two operations together and collects either responses or their failures. */
	private List<Object> race(Callable<Object> first, Callable<Object> second) throws Exception {
		ExecutorService executor = Executors.newFixedThreadPool(2);
		CountDownLatch start = new CountDownLatch(1);
		try {
			Future<Object> a = executor.submit(() -> execute(start, first));
			Future<Object> b = executor.submit(() -> execute(start, second));
			start.countDown();
			return List.of(a.get(30, TimeUnit.SECONDS), b.get(30, TimeUnit.SECONDS));
		} finally {
			executor.shutdownNow();
			executor.awaitTermination(30, TimeUnit.SECONDS);
		}
	}

	/** Waits for the start signal and returns a business failure as a result. */
	private Object execute(CountDownLatch start, Callable<Object> operation) throws Exception {
		start.await();
		try { return operation.call(); } catch (Exception e) { return e; }
	}

	/** Records a single-unit sale. */
	private Object create(String order, String sku) {
		return service.create(new SaleContracts.Request(order,
				List.of(new SaleContracts.LineRequest(sku, 1, new BigDecimal("2.00")))));
	}
}
