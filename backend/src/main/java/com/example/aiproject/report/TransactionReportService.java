/** File summary: Reads and summarizes historical sales and purchases using UTC date boundaries. */
package com.example.aiproject.report;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
class TransactionReportService {
	private final JdbcTemplate jdbc;

	private record RawTransaction(long id, String reference, String date, String company,
			BigDecimal subtotal, BigDecimal tax, BigDecimal total) {}
	private record RawItemLine(String sku, String productName, int quantity, BigDecimal lineTotal) {}
	record Transaction(long id, String reference, String date, String company, String subtotal, String tax, String total) {}
	record ItemAverage(String sku, String productName, long quantity, String averageUnitPrice) {}
	record Summary(long count, String subtotal, String tax, String total,
			String averageSubtotal, String averageTotal, List<Transaction> transactions, List<ItemAverage> itemAverages) {}
	record Report(String from, String to, Summary sales, Summary purchases) {}

	/** Creates a service backed by parameterized JDBC queries. */
	TransactionReportService(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	/** Reads both transaction types and calculates independent per-order summaries. */
	@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
	Report report(LocalDate from, LocalDate to) {
		OffsetDateTime start = from.atStartOfDay().atOffset(ZoneOffset.UTC);
		OffsetDateTime endExclusive = to.plusDays(1).atStartOfDay().atOffset(ZoneOffset.UTC);
		List<RawTransaction> sales = jdbc.query(
				"SELECT id, order_number, created_at, sale_date, company, subtotal, tax, total FROM sales "
						+ "WHERE (sale_date >= ? AND sale_date <= ?) "
						+ "OR (sale_date IS NULL AND created_at >= ? AND created_at < ?)",
				(rs, row) -> transaction(rs, false), from, to, start, endExclusive);
		List<RawTransaction> purchases = jdbc.query(
				"SELECT id, receipt_number, created_at, purchase_date, company, subtotal, tax, total FROM purchases "
						+ "WHERE (purchase_date >= ? AND purchase_date <= ?) "
						+ "OR (purchase_date IS NULL AND created_at >= ? AND created_at < ?)",
				(rs, row) -> transaction(rs, true), from, to, start, endExclusive);
		List<RawItemLine> saleLines = jdbc.query(
				"SELECT i.sku, i.product_name, i.quantity, i.line_total FROM sale_items i "
						+ "JOIN sales s ON s.id = i.sale_id "
						+ "WHERE (s.sale_date >= ? AND s.sale_date <= ?) "
						+ "OR (s.sale_date IS NULL AND s.created_at >= ? AND s.created_at < ?) "
						+ "ORDER BY s.id DESC, i.item_position ASC",
				(rs, row) -> itemLine(rs), from, to, start, endExclusive);
		List<RawItemLine> purchaseLines = jdbc.query(
				"SELECT i.sku, i.product_name, i.quantity, i.line_total FROM purchase_items i "
						+ "JOIN purchases p ON p.id = i.purchase_id "
						+ "WHERE (p.purchase_date >= ? AND p.purchase_date <= ?) "
						+ "OR (p.purchase_date IS NULL AND p.created_at >= ? AND p.created_at < ?) "
						+ "ORDER BY p.id DESC, i.item_position ASC",
				(rs, row) -> itemLine(rs), from, to, start, endExclusive);
		return new Report(from.toString(), to.toString(), summarize(sales, saleLines), summarize(purchases, purchaseLines));
	}

	/** Maps a transaction to its effective calendar date without using the database session time zone. */
	private RawTransaction transaction(ResultSet rs, boolean purchase) throws SQLException {
		LocalDate date = rs.getObject(purchase ? "purchase_date" : "sale_date", LocalDate.class);
		if (date == null) {
			date = rs.getObject("created_at", OffsetDateTime.class).withOffsetSameInstant(ZoneOffset.UTC).toLocalDate();
		}
		return new RawTransaction(rs.getLong("id"), rs.getString(purchase ? "receipt_number" : "order_number"),
				date.toString(), rs.getString("company"), rs.getBigDecimal("subtotal"), rs.getBigDecimal("tax"), rs.getBigDecimal("total"));
	}

	/** Maps a historical line snapshot to its raw item values. */
	private RawItemLine itemLine(ResultSet rs) throws SQLException {
		return new RawItemLine(rs.getString("sku").trim().toUpperCase(Locale.ROOT), rs.getString("product_name"),
				rs.getInt("quantity"), rs.getBigDecimal("line_total"));
	}

	/** Sorts transactions deterministically and computes exact totals with per-item average prices. */
	private Summary summarize(List<RawTransaction> source, List<RawItemLine> lines) {
		List<RawTransaction> transactions = new ArrayList<>(source);
		transactions.sort(Comparator.comparing(RawTransaction::date).thenComparingLong(RawTransaction::id).reversed());
		BigDecimal subtotal = BigDecimal.ZERO.setScale(2);
		BigDecimal tax = BigDecimal.ZERO.setScale(2);
		BigDecimal total = BigDecimal.ZERO.setScale(2);
		for (RawTransaction transaction : transactions) {
			subtotal = subtotal.add(transaction.subtotal());
			tax = tax.add(transaction.tax());
			total = total.add(transaction.total());
		}
		long count = transactions.size();
		String averageSubtotal = count == 0 ? null
				: subtotal.divide(BigDecimal.valueOf(count), 2, RoundingMode.HALF_UP).toPlainString();
		String averageTotal = count == 0 ? null
				: total.divide(BigDecimal.valueOf(count), 2, RoundingMode.HALF_UP).toPlainString();
		return new Summary(count, subtotal.toPlainString(), tax.toPlainString(), total.toPlainString(),
				averageSubtotal, averageTotal, transactions.stream().map(this::responseTransaction).toList(), summarizeItems(lines));
	}

	/** Computes weighted averages by SKU, using the most recently recorded line's name. */
	private List<ItemAverage> summarizeItems(List<RawItemLine> lines) {
		record Totals(String sku, String productName, long quantity, BigDecimal lineTotal) {}
		Map<String, Totals> totalsBySku = new LinkedHashMap<>();
		for (RawItemLine line : lines) {
			String sku = line.sku();
			Totals totals = totalsBySku.get(sku);
			if (totals == null) {
				totalsBySku.put(sku, new Totals(sku, line.productName(), line.quantity(), line.lineTotal()));
				continue;
			}
			totalsBySku.put(sku, new Totals(sku, totals.productName(), totals.quantity() + line.quantity(),
					totals.lineTotal().add(line.lineTotal())));
		}
		return totalsBySku.values().stream().sorted(Comparator.comparing(Totals::sku)).map(totals -> new ItemAverage(
				totals.sku(), totals.productName(), totals.quantity(),
				totals.lineTotal().divide(BigDecimal.valueOf(totals.quantity()), 2, RoundingMode.HALF_UP).toPlainString()))
				.toList();
	}

	/** Converts exact transaction amounts to decimal strings for JSON clients. */
	private Transaction responseTransaction(RawTransaction transaction) {
		return new Transaction(transaction.id(), transaction.reference(), transaction.date(), transaction.company(),
				transaction.subtotal().toPlainString(), transaction.tax().toPlainString(),
				transaction.total().toPlainString());
	}
}
