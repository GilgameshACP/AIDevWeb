/** File summary: Exercises transaction report authentication, date boundaries, and exact order summaries. */
package com.example.aiproject.report;

import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class TransactionReportTests {
	@Autowired MockMvc mvc;
	@Autowired JdbcTemplate jdbc;

	/** Checks UTC boundary inclusion, effective purchase dates, order, totals, and half-up averages. */
	@Test
	void reportsIndependentOrdersWithinInclusiveUtcDates() throws Exception {
		sale("before", "2024-02-29T23:59:59Z", "8.00", "0.00", "8.00");
		sale("first", "2024-03-01T01:00:00+01:00", "0.01", "0.01", "0.02");
		sale("second", "2024-03-03T00:59:59.999999+01:00", "0.02", "0.01", "0.03");
		sale("after", "2024-03-02T19:00:00-05:00", "9.00", "0.00", "9.00");
		purchase("legacy", "2024-03-01T23:30:00-02:00", null, "1.00", "0.10", "1.10");
		purchase("dated", "2024-04-02T00:00:00Z", "2024-03-02", "2.01", "0.20", "2.21");
		purchase("outside", "2024-03-02T12:00:00Z", "2024-03-03", "7.00", "0.00", "7.00");
		purchase("legacy-before", "2024-03-01T00:30:00+01:00", null, "6.00", "0.00", "6.00");
		long datedId = purchaseId("dated");
		long legacyId = purchaseId("legacy");

		mvc.perform(get("/api/reports/transactions").with(user("test"))
				.param("from", "2024-03-01").param("to", "2024-03-02"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.from").value("2024-03-01"))
				.andExpect(jsonPath("$.to").value("2024-03-02"))
				.andExpect(jsonPath("$.sales.count").value(2))
				.andExpect(jsonPath("$.sales.subtotal").value("0.03"))
				.andExpect(jsonPath("$.sales.tax").value("0.02"))
				.andExpect(jsonPath("$.sales.total").value("0.05"))
				.andExpect(jsonPath("$.sales.averageSubtotal").value("0.02"))
				.andExpect(jsonPath("$.sales.averageTotal").value("0.03"))
				.andExpect(jsonPath("$.sales.transactions[0].reference").value("second"))
				.andExpect(jsonPath("$.sales.transactions[0].date").value("2024-03-02"))
				.andExpect(jsonPath("$.sales.transactions[0].subtotal").value("0.02"))
				.andExpect(jsonPath("$.sales.transactions[0].tax").value("0.01"))
				.andExpect(jsonPath("$.sales.transactions[0].total").value("0.03"))
				.andExpect(jsonPath("$.sales.transactions[1].reference").value("first"))
				.andExpect(jsonPath("$.sales.transactions[1].date").value("2024-03-01"))
				.andExpect(jsonPath("$.purchases.count").value(2))
				.andExpect(jsonPath("$.purchases.subtotal").value("3.01"))
				.andExpect(jsonPath("$.purchases.tax").value("0.30"))
				.andExpect(jsonPath("$.purchases.total").value("3.31"))
				.andExpect(jsonPath("$.purchases.averageSubtotal").value("1.51"))
				.andExpect(jsonPath("$.purchases.averageTotal").value("1.66"))
				.andExpect(jsonPath("$.purchases.transactions[0].id").value(datedId))
				.andExpect(jsonPath("$.purchases.transactions[0].reference").value("dated"))
				.andExpect(jsonPath("$.purchases.transactions[0].date").value("2024-03-02"))
				.andExpect(jsonPath("$.purchases.transactions[0].subtotal").value("2.01"))
				.andExpect(jsonPath("$.purchases.transactions[0].tax").value("0.20"))
				.andExpect(jsonPath("$.purchases.transactions[0].total").value("2.21"))
				.andExpect(jsonPath("$.purchases.transactions[1].id").value(legacyId))
				.andExpect(jsonPath("$.purchases.transactions[1].reference").value("legacy"))
				.andExpect(jsonPath("$.purchases.transactions[1].date").value("2024-03-02"));
	}

	/** Preserves large decimal values and sorts same-day sales by descending identifier. */
	@Test
	void retainsExactAmountsAndOrdersSameDayById() throws Exception {
		sale("large", "2024-06-01T23:59:59Z", "99999999999999999999999999.99", "0.00",
				"99999999999999999999999999.99");
		sale("small", "2024-06-01T00:00:00Z", "0.02", "0.00", "0.02");
		purchase("large-purchase", "2024-06-01T12:00:00Z", "2024-06-01",
				"90071992547409.93", "2.01", "90071992547411.94");
		purchase("small-purchase", "2024-06-01T12:00:00Z", "2024-06-01", "0.02", "0.01", "0.03");
		mvc.perform(get("/api/reports/transactions").with(user("test"))
				.param("from", "2024-06-01").param("to", "2024-06-01"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.sales.count").isNumber())
				.andExpect(jsonPath("$.sales.transactions[0].id").isNumber())
				.andExpect(jsonPath("$.sales.transactions[0].reference").value("small"))
				.andExpect(jsonPath("$.sales.transactions[1].reference").value("large"))
				.andExpect(jsonPath("$.sales.transactions[1].subtotal").value("99999999999999999999999999.99"))
				.andExpect(jsonPath("$.sales.subtotal").value("100000000000000000000000000.01"))
				.andExpect(jsonPath("$.sales.averageSubtotal").value("50000000000000000000000000.01"))
				.andExpect(jsonPath("$.purchases.count").isNumber())
				.andExpect(jsonPath("$.purchases.transactions[1].id").isNumber())
				.andExpect(jsonPath("$.purchases.transactions[1].subtotal").value("90071992547409.93"))
				.andExpect(jsonPath("$.purchases.transactions[1].tax").value("2.01"))
				.andExpect(jsonPath("$.purchases.transactions[1].total").value("90071992547411.94"))
				.andExpect(jsonPath("$.purchases.subtotal").value("90071992547409.95"))
				.andExpect(jsonPath("$.purchases.tax").value("2.02"))
				.andExpect(jsonPath("$.purchases.total").value("90071992547411.97"))
				.andExpect(jsonPath("$.purchases.averageSubtotal").value("45035996273704.98"))
				.andExpect(jsonPath("$.purchases.averageTotal").value("45035996273705.99"));
	}

	/** Includes records at the end of the last accepted year without overflowing the upper bound. */
	@Test
	void includesLastSupportedCalendarDate() throws Exception {
		sale("last-sale", "9999-12-31T23:59:59Z", "1.00", "0.00", "1.00");
		purchase("last-purchase", "2024-01-01T00:00:00Z", "9999-12-31", "2.00", "0.00", "2.00");
		mvc.perform(get("/api/reports/transactions").with(user("test"))
				.param("from", "9999-12-31").param("to", "9999-12-31"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.sales.count").value(1))
				.andExpect(jsonPath("$.sales.transactions[0].date").value("9999-12-31"))
				.andExpect(jsonPath("$.purchases.count").value(1))
				.andExpect(jsonPath("$.purchases.transactions[0].date").value("9999-12-31"));
	}

	/** Filters dated sales by their sale date and legacy sales by the recorded UTC date. */
	@Test
	void usesSaleDateWithLegacyFallback() throws Exception {
		sale("legacy", "2024-03-01T23:59:59Z", "1.00", "0.13", "1.13");
		sale("dated", "2024-04-01T00:00:00Z", "2.00", "0.26", "2.26");
		sale("outside", "2024-03-01T12:00:00Z", "3.00", "0.39", "3.39");
		jdbc.update("UPDATE sales SET sale_date = ? WHERE order_number = ?", LocalDate.parse("2024-03-01"), "dated");
		jdbc.update("UPDATE sales SET sale_date = ? WHERE order_number = ?", LocalDate.parse("2024-04-01"), "outside");
		mvc.perform(get("/api/reports/transactions").with(user("test"))
				.param("from", "2024-03-01").param("to", "2024-03-01"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.sales.count").value(2))
				.andExpect(jsonPath("$.sales.total").value("3.39"))
				.andExpect(jsonPath("$.sales.transactions[0].reference").value("dated"))
				.andExpect(jsonPath("$.sales.transactions[0].date").value("2024-03-01"))
				.andExpect(jsonPath("$.sales.transactions[1].reference").value("legacy"));
	}

	/** Returns zero totals and null averages for empty reports, including the last four-digit year. */
	@Test
	void returnsEmptySummariesAndSupportsMaximumEndDate() throws Exception {
		mvc.perform(get("/api/reports/transactions").with(user("test"))
				.param("from", "9999-12-31").param("to", "9999-12-31"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.sales.count").value(0))
				.andExpect(jsonPath("$.sales.subtotal").value("0.00"))
				.andExpect(jsonPath("$.sales.tax").value("0.00"))
				.andExpect(jsonPath("$.sales.total").value("0.00"))
				.andExpect(jsonPath("$.sales.averageSubtotal").value(nullValue()))
				.andExpect(jsonPath("$.sales.averageTotal").value(nullValue()))
				.andExpect(jsonPath("$.sales.transactions.length()").value(0))
				.andExpect(jsonPath("$.purchases.count").value(0))
				.andExpect(jsonPath("$.purchases.subtotal").value("0.00"))
				.andExpect(jsonPath("$.purchases.tax").value("0.00"))
				.andExpect(jsonPath("$.purchases.total").value("0.00"))
				.andExpect(jsonPath("$.purchases.averageSubtotal").value(nullValue()))
				.andExpect(jsonPath("$.purchases.averageTotal").value(nullValue()))
				.andExpect(jsonPath("$.purchases.transactions.length()").value(0));
	}

	/** Rejects absent, malformed, impossible, and reversed dates, and requires authentication. */
	@Test
	void validatesDatesAndRequiresAuthentication() throws Exception {
		mvc.perform(get("/api/reports/transactions")).andExpect(status().isUnauthorized());
		mvc.perform(get("/api/reports/transactions").with(user("test"))).andExpect(status().isBadRequest());
		mvc.perform(get("/api/reports/transactions").with(user("test")).param("from", "2024-01-01"))
				.andExpect(status().isBadRequest());
		mvc.perform(get("/api/reports/transactions").with(user("test")).param("to", "2024-01-01"))
				.andExpect(status().isBadRequest());
		for (String invalid : new String[] {"", "2024-2-01", "2024-02-30", "0000-01-01", "10000-01-01", "not-a-date"}) {
			mvc.perform(get("/api/reports/transactions").with(user("test"))
					.param("from", invalid).param("to", "2024-03-01")).andExpect(status().isBadRequest());
			mvc.perform(get("/api/reports/transactions").with(user("test"))
					.param("from", "2024-01-01").param("to", invalid)).andExpect(status().isBadRequest());
		}
		mvc.perform(get("/api/reports/transactions").with(user("test"))
				.param("from", "2024-03-02").param("to", "2024-03-01")).andExpect(status().isBadRequest());
	}

	/** Inserts a sale snapshot at a specified instant. */
	private void sale(String reference, String instant, String subtotal, String tax, String total) {
		jdbc.update("INSERT INTO sales (order_number, created_at, subtotal, tax_rate, tax, total) VALUES (?, ?, ?, ?, ?, ?)",
				reference, OffsetDateTime.parse(instant), new BigDecimal(subtotal), new BigDecimal("0.1300"),
				new BigDecimal(tax), new BigDecimal(total));
	}

	/** Inserts a purchase snapshot with an optional effective date. */
	private void purchase(String reference, String instant, String date, String subtotal, String tax, String total) {
		jdbc.update("INSERT INTO purchases (receipt_number, created_at, purchase_date, subtotal, tax_rate, tax, total) "
						+ "VALUES (?, ?, ?, ?, ?, ?, ?)",
				reference, OffsetDateTime.parse(instant), date == null ? null : LocalDate.parse(date),
				new BigDecimal(subtotal), new BigDecimal("0.1300"), new BigDecimal(tax), new BigDecimal(total));
	}

	/** Finds a purchase fixture's generated identifier. */
	private long purchaseId(String reference) {
		return jdbc.queryForObject("SELECT id FROM purchases WHERE receipt_number = ?", Long.class, reference);
	}
}
