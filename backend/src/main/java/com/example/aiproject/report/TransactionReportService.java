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
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class TransactionReportService {
	private final JdbcTemplate jdbc;

	private record RawTransaction(long id, String reference, String date,
			BigDecimal subtotal, BigDecimal tax, BigDecimal total) {}
	record Transaction(long id, String reference, String date, String subtotal, String tax, String total) {}
	record Summary(long count, String subtotal, String tax, String total,
			String averageSubtotal, String averageTotal, List<Transaction> transactions) {}
	record Report(String from, String to, Summary sales, Summary purchases) {}

	/** Creates a service backed by parameterized JDBC queries. */
	TransactionReportService(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	/** Reads both transaction types and calculates independent per-order summaries. */
	@Transactional(readOnly = true)
	Report report(LocalDate from, LocalDate to) {
		OffsetDateTime start = from.atStartOfDay().atOffset(ZoneOffset.UTC);
		OffsetDateTime endExclusive = to.plusDays(1).atStartOfDay().atOffset(ZoneOffset.UTC);
		List<RawTransaction> sales = jdbc.query(
				"SELECT id, order_number, created_at, sale_date, subtotal, tax, total FROM sales "
						+ "WHERE (sale_date >= ? AND sale_date <= ?) "
						+ "OR (sale_date IS NULL AND created_at >= ? AND created_at < ?)",
				(rs, row) -> transaction(rs, false), from, to, start, endExclusive);
		List<RawTransaction> purchases = jdbc.query(
				"SELECT id, receipt_number, created_at, purchase_date, subtotal, tax, total FROM purchases "
						+ "WHERE (purchase_date >= ? AND purchase_date <= ?) "
						+ "OR (purchase_date IS NULL AND created_at >= ? AND created_at < ?)",
				(rs, row) -> transaction(rs, true), from, to, start, endExclusive);
		return new Report(from.toString(), to.toString(), summarize(sales), summarize(purchases));
	}

	/** Maps a transaction to its effective calendar date without using the database session time zone. */
	private RawTransaction transaction(ResultSet rs, boolean purchase) throws SQLException {
		LocalDate date = rs.getObject(purchase ? "purchase_date" : "sale_date", LocalDate.class);
		if (date == null) {
			date = rs.getObject("created_at", OffsetDateTime.class).withOffsetSameInstant(ZoneOffset.UTC).toLocalDate();
		}
		return new RawTransaction(rs.getLong("id"), rs.getString(purchase ? "receipt_number" : "order_number"),
				date.toString(), rs.getBigDecimal("subtotal"), rs.getBigDecimal("tax"), rs.getBigDecimal("total"));
	}

	/** Sorts transactions deterministically and computes exact totals and rounded per-order averages. */
	private Summary summarize(List<RawTransaction> source) {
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
		BigDecimal averageSubtotal = count == 0 ? null
				: subtotal.divide(BigDecimal.valueOf(count), 2, RoundingMode.HALF_UP);
		BigDecimal averageTotal = count == 0 ? null
				: total.divide(BigDecimal.valueOf(count), 2, RoundingMode.HALF_UP);
		return new Summary(count, subtotal.toPlainString(), tax.toPlainString(), total.toPlainString(),
				averageSubtotal == null ? null : averageSubtotal.toPlainString(),
				averageTotal == null ? null : averageTotal.toPlainString(),
				transactions.stream().map(this::responseTransaction).toList());
	}

	/** Converts exact transaction amounts to decimal strings for JSON clients. */
	private Transaction responseTransaction(RawTransaction transaction) {
		return new Transaction(transaction.id(), transaction.reference(), transaction.date(),
				transaction.subtotal().toPlainString(), transaction.tax().toPlainString(),
				transaction.total().toPlainString());
	}
}
