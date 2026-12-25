/** File summary: Validates, imports, records, and retrieves transactional sales. */
package com.example.aiproject.sales;

import com.example.aiproject.product.Product;
import com.example.aiproject.product.ProductRepository;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.*;
import org.apache.commons.csv.*;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

@Service
class SaleService {
	private static final BigDecimal TAX_RATE = new BigDecimal("0.13");
	private final SaleRepository sales;
	private final ProductRepository products;

	/** Creates a sales service with its repositories. */
	SaleService(SaleRepository sales, ProductRepository products) {
		this.sales = sales;
		this.products = products;
	}

	/** Records a single sale and deducts its stock atomically. */
	@Transactional
	SaleContracts.Response create(SaleContracts.Request request) {
		if (request == null) throw invalid("A sale is required.", null);
		List<InputLine> lines = new ArrayList<>();
		if (request.items() != null) {
			for (SaleContracts.LineRequest item : request.items()) {
				lines.add(item == null ? new InputLine(null, null, null, null)
						: new InputLine(item.sku(), item.quantity(), item.unitPrice(), null));
			}
		}
		return record(List.of(new InputOrder(request.orderNumber(), lines, null, null)), null).get(0);
	}

	/** Imports all orders in one transaction. */
	@Transactional
	SaleContracts.ImportResponse importCsv(MultipartFile file) {
		ParsedCsv parsed = parseCsv(file);
		List<SaleContracts.Response> recorded = record(parsed.orders(), parsed.summary());
		int lines = parsed.orders().stream().mapToInt(order -> order.lines().size()).sum();
		return new SaleContracts.ImportResponse(recorded.size(), lines, recorded);
	}

	/** Returns all sales, newest database identifier first. */
	@Transactional(readOnly = true)
	List<SaleContracts.Response> list() {
		return sales.findAll(org.springframework.data.domain.Sort.by(
				org.springframework.data.domain.Sort.Direction.DESC, "id")).stream().map(this::response).toList();
	}

	/** Retrieves a sale and its historical details. */
	@Transactional(readOnly = true)
	SaleContracts.Response get(long id) {
		return response(sales.findById(id).orElseThrow(() ->
				new SaleException(HttpStatus.NOT_FOUND, "SALE_NOT_FOUND", "Sale not found.", null)));
	}

	/** Validates requests, reserves unique order numbers, locks products, and persists snapshots. */
	private List<SaleContracts.Response> record(List<InputOrder> inputs, Summary summary) {
		Map<String, InputOrder> normalized = new LinkedHashMap<>();
		Set<String> skus = new TreeSet<>();
		Map<String, InputLine> firstLines = new HashMap<>();
		for (InputOrder input : inputs) {
			String number = input.number() == null ? "" : input.number().trim();
			if (number.isEmpty() || number.length() > 100)
				throw invalid("Order number is required and must be 100 characters or fewer.", null);
			if (normalized.containsKey(number))
				throw invalid("Order number appears more than once.", null);
			if (input.lines().isEmpty()) throw invalid("At least one line item is required.", null);
			List<InputLine> lines = new ArrayList<>();
			Set<String> orderSkus = new HashSet<>();
			for (InputLine line : input.lines()) {
				String sku = line.sku() == null ? "" : line.sku().trim().toUpperCase(Locale.ROOT);
				if (sku.isEmpty() || sku.length() > 64)
					throw invalid("SKU is required and must be 64 characters or fewer.", line.row());
				if (!orderSkus.add(sku)) throw invalid("SKU appears more than once in an order: " + sku + ".", line.row());
				if (line.quantity() == null || line.quantity() <= 0)
					throw invalid("Quantity must be a positive integer.", line.row());
				BigDecimal price;
				try {
					price = line.price();
					if (price.signum() < 0 || price.scale() > 2
							|| (long) price.precision() - price.scale() > 10) throw new ArithmeticException();
					price = price.setScale(2, RoundingMode.UNNECESSARY);
				} catch (NullPointerException | ArithmeticException e) {
					throw invalid("Unit price must be non-negative with at most two decimal places and at most 10 integer digits.", line.row());
				}
				if (line.totalPrice() != null
						&& line.totalPrice().compareTo(price.multiply(BigDecimal.valueOf(line.quantity()))) != 0)
					throw invalid("totalPrice does not match quantity times unit price.", line.row());
				String name = optional(line.name(), 200, "Product name", line.row());
				if (line.detailed() && name == null) throw invalid("Product name is required.", line.row());
				String specification = optional(line.specification(), 500, "Specification", line.row());
				lines.add(new InputLine(sku, line.quantity(), price, line.row(), line.totalPrice(), name,
						specification, line.detailed(), line.before(), line.tax(), line.after()));
				skus.add(sku);
				firstLines.putIfAbsent(sku, line);
			}
			normalized.put(number, new InputOrder(number, lines, input.company(), input.date()));
		}
		Map<String, Sale> reservations = new HashMap<>();
		for (String number : new TreeSet<>(normalized.keySet())) {
			if (sales.findByOrderNumber(number).isPresent()) throw duplicate(number);
			try {
				reservations.put(number, sales.saveAndFlush(new Sale(number, TAX_RATE)));
			} catch (DataIntegrityViolationException e) {
				if (e.getMostSpecificCause().getMessage().toLowerCase(Locale.ROOT).contains("uk_sales_order_number"))
					throw duplicate(number);
				throw e;
			}
		}
		Map<String, Product> locked = new HashMap<>();
		for (String sku : skus) {
			Long row = firstLines.get(sku).row();
			Product product = products.lockBySku(sku).orElseThrow(() -> invalid("Unknown SKU: " + sku + ".", row));
			locked.put(sku, product);
		}
		List<SaleContracts.Response> result = new ArrayList<>();
		for (InputOrder order : normalized.values()) {
			Sale sale = reservations.get(order.number());
			sale.company = order.company();
			sale.saleDate = order.date();
			BigDecimal subtotal = BigDecimal.ZERO.setScale(2);
			BigDecimal previousTax = BigDecimal.ZERO.setScale(2);
			for (InputLine line : order.lines()) {
				Product product = locked.get(line.sku());
				if (product.getQuantity() < line.quantity())
					throw new SaleException(HttpStatus.CONFLICT, "INSUFFICIENT_STOCK",
							"Insufficient stock for SKU: " + line.sku() + ".", line.row());
				SaleItem item = new SaleItem(product, line.quantity(), line.price());
				if (line.detailed()) item.productName = line.name();
				item.specification = line.specification();
				BigDecimal nextSubtotal = subtotal.add(item.lineTotal);
				BigDecimal cumulativeTax = nextSubtotal.multiply(sale.taxRate).setScale(2, RoundingMode.HALF_UP);
				BigDecimal lineTax = cumulativeTax.subtract(previousTax);
				checkAmount(line.before(), item.lineTotal, "totalPriceBeforeTax", line.row());
				checkAmount(line.tax(), lineTax, "tax", line.row());
				checkAmount(line.after(), item.lineTotal.add(lineTax), "totalPriceAfterTax", line.row());
				product.deductStock(line.quantity());
				sale.items.add(item);
				subtotal = nextSubtotal;
				previousTax = cumulativeTax;
			}
			BigDecimal tax = subtotal.multiply(sale.taxRate).setScale(2, RoundingMode.HALF_UP);
			BigDecimal total = subtotal.add(tax);
			if (total.precision() > 28) throw invalid("Order total exceeds the supported range.", null);
			sale.subtotal = subtotal;
			sale.tax = tax;
			sale.total = total;
			result.add(response(sale));
		}
		if (summary != null) {
			BigDecimal subtotal = result.stream().map(SaleContracts.Response::subtotal).reduce(BigDecimal.ZERO, BigDecimal::add);
			BigDecimal tax = result.stream().map(SaleContracts.Response::tax).reduce(BigDecimal.ZERO, BigDecimal::add);
			checkAmount(summary.before(), subtotal, "summary totalPriceBeforeTax", summary.row());
			checkAmount(summary.tax(), tax, "summary tax", summary.row());
			checkAmount(summary.after(), subtotal.add(tax), "summary totalPriceAfterTax", summary.row());
		}
		sales.flush();
		return result;
	}

	/** Converts an initialized sale to its public representation. */
	private SaleContracts.Response response(Sale sale) {
		List<SaleContracts.Line> items = new ArrayList<>();
		BigDecimal subtotal = BigDecimal.ZERO;
		BigDecimal previousTax = BigDecimal.ZERO.setScale(2);
		for (SaleItem item : sale.items) {
			subtotal = subtotal.add(item.lineTotal);
			BigDecimal cumulativeTax = subtotal.multiply(sale.taxRate).setScale(2, RoundingMode.HALF_UP);
			BigDecimal lineTax = cumulativeTax.subtract(previousTax);
			BigDecimal afterTax = item.lineTotal.add(lineTax);
			items.add(new SaleContracts.Line(item.sku, item.productName, item.category, item.quantity,
					item.purchaseUnitPrice, item.unitPrice, item.lineTotal,
					new SaleContracts.ExactLineAmounts(item.purchaseUnitPrice.toPlainString(),
							item.unitPrice.toPlainString(), item.lineTotal.toPlainString(),
							lineTax.toPlainString(), afterTax.toPlainString()),
					item.specification, lineTax, afterTax));
			previousTax = cumulativeTax;
		}
		return new SaleContracts.Response(sale.id, sale.orderNumber, sale.createdAt,
				sale.subtotal, sale.taxRate, sale.tax, sale.total, items,
				new SaleContracts.ExactSaleAmounts(sale.subtotal.toPlainString(),
						sale.tax.toPlainString(), sale.total.toPlainString()), sale.company, sale.saleDate);
	}

	/** Parses and groups CSV records, preserving order and row positions. */
	private ParsedCsv parseCsv(MultipartFile file) {
		if (file == null || file.isEmpty()) throw invalid("The uploaded CSV file is empty.", 1L);
		try (CSVParser parser = CSVFormat.DEFAULT.builder().setTrim(true).setIgnoreEmptyLines(true)
				.get().parse(new InputStreamReader(file.getInputStream(), StandardCharsets.UTF_8))) {
			List<CSVRecord> records = parser.getRecords();
			if (records.isEmpty()) throw invalid("The uploaded CSV file is empty.", 1L);
			Map<String, Integer> headers = new HashMap<>();
			CSVRecord header = records.get(0);
			for (int i = 0; i < header.size(); i++) {
				String name = header.get(i).toLowerCase(Locale.ROOT);
				if (i == 0 && name.startsWith("\uFEFF")) name = name.substring(1).trim();
				if (headers.putIfAbsent(name, i) != null) throw invalid("Duplicate column: " + name + ".", 1L);
			}
			if (headers.containsKey("unit"))
				throw invalid("The unit column is no longer supported; remove it from the sheet.", 1L);
			boolean legacy = List.of("ordernumber", "sku", "totalprice").stream().anyMatch(headers::containsKey);
			boolean detailed = List.of("company", "date", "orderid", "productid", "productname",
					"specification", "totalpricebeforetax", "tax", "totalpriceaftertax")
					.stream().anyMatch(headers::containsKey);
			if (legacy && detailed) throw invalid("Legacy and detailed CSV columns cannot be mixed.", 1L);
			List<String> requiredHeaders = detailed
					? List.of("company", "date", "orderid", "productid", "productname", "quantity", "unitprice",
							"totalpricebeforetax", "tax", "totalpriceaftertax")
					: List.of("ordernumber", "sku", "quantity", "unitprice");
			for (String required : requiredHeaders)
				if (!headers.containsKey(required)) throw invalid("Missing required column: " + required + ".", 1L);
			if (records.size() == 1) throw invalid("The CSV contains no sales rows.", 1L);
			Map<String, InputOrder> groups = new LinkedHashMap<>();
			Summary summary = null;
			for (int i = 1; i < records.size(); i++) {
				CSVRecord row = records.get(i);
				long number = row.getRecordNumber();
				if (row.size() != header.size()) throw invalid("CSV row has an unexpected number of values.", number);
				if (detailed && value(row, headers, "company").equalsIgnoreCase("SUMMARY")
						&& value(row, headers, "orderid").isEmpty()) {
					if (i != records.size() - 1) throw invalid("Summary must be the final row.", number);
					for (Map.Entry<String, Integer> entry : headers.entrySet()) {
						if (!List.of("company", "totalpricebeforetax", "tax", "totalpriceaftertax").contains(entry.getKey())
								&& !row.get(entry.getValue()).trim().isEmpty())
							throw invalid("Summary non-money fields must be blank.", number);
					}
					summary = new Summary(amount(value(row, headers, "totalpricebeforetax"), true, number),
							amount(value(row, headers, "tax"), true, number),
							amount(value(row, headers, "totalpriceaftertax"), true, number), number);
					continue;
				}
				String order = value(row, headers, detailed ? "orderid" : "ordernumber");
				if (order.isEmpty() || order.length() > 100)
					throw invalid("Order number is required and must be 100 characters or fewer.", number);
				String company = null;
				LocalDate date = null;
				if (detailed) {
					company = optional(value(row, headers, "company"), 200, "Company", number);
					if (company == null) throw invalid("Company is required.", number);
					try {
						String text = value(row, headers, "date");
						if (!text.matches("\\d{4}-\\d{2}-\\d{2}")) throw new DateTimeParseException("Not ISO date", text, 0);
						date = LocalDate.parse(text);
						if (date.getYear() == 0 || !date.toString().equals(text))
							throw new DateTimeParseException("Not ISO business date", text, 0);
					} catch (DateTimeParseException e) {
						throw invalid("Date must be a valid ISO date (yyyy-MM-dd).", number);
					}
				}
				Integer quantity;
				BigDecimal price;
				try { quantity = Integer.valueOf(value(row, headers, "quantity")); }
				catch (NumberFormatException e) { throw invalid("Quantity must be a positive integer.", number); }
				try { price = new BigDecimal(value(row, headers, "unitprice")); }
				catch (NumberFormatException e) { throw invalid("Unit price must be a valid decimal.", number); }
				InputOrder group = groups.get(order);
				if (group == null) {
					group = new InputOrder(order, new ArrayList<>(), company, date);
					groups.put(order, group);
				} else if (!Objects.equals(group.company(), company) || !Objects.equals(group.date(), date)) {
					throw invalid("Company and date must be consistent for an order.", number);
				}
				group.lines().add(new InputLine(value(row, headers, detailed ? "productid" : "sku"), quantity,
						price, number, amount(value(row, headers, "totalprice"), false, number),
						value(row, headers, "productname"), value(row, headers, "specification"), detailed,
						detailed ? amount(value(row, headers, "totalpricebeforetax"), false, number) : null,
						detailed ? amount(value(row, headers, "tax"), false, number) : null,
						detailed ? amount(value(row, headers, "totalpriceaftertax"), false, number) : null));
			}
			if (groups.isEmpty()) throw invalid("The CSV contains no sales rows.", 1L);
			return new ParsedCsv(new ArrayList<>(groups.values()), summary);
		} catch (UncheckedIOException e) {
			if (e.getCause() instanceof CSVException) throw invalid("Malformed CSV syntax.", null);
			throw e;
		} catch (CSVException e) {
			throw invalid("Malformed CSV syntax.", null);
		} catch (IOException e) {
			throw new UncheckedIOException("Unable to read uploaded CSV file.", e);
		}
	}

	/** Retrieves an optional CSV field without depending on column order. */
	private String value(CSVRecord row, Map<String, Integer> headers, String name) {
		Integer index = headers.get(name);
		return index == null ? "" : row.get(index).trim();
	}

	/** Normalizes an optional text snapshot and checks its storage limit. */
	private String optional(String value, int limit, String field, Long row) {
		if (value == null || value.trim().isEmpty()) return null;
		String trimmed = value.trim();
		if (trimmed.length() > limit) throw invalid(field + " is too long.", row);
		return trimmed;
	}

	/** Parses an optional or required supplied monetary value. */
	private BigDecimal amount(String text, boolean required, long row) {
		if (text.isEmpty() && !required) return null;
		try {
			BigDecimal value = new BigDecimal(text);
			if (value.signum() < 0 || value.scale() > 2 || value.precision() > 28) throw new NumberFormatException();
			return value;
		} catch (NumberFormatException e) {
			throw invalid("Money must be a non-negative decimal with at most two fractional digits.", row);
		}
	}

	/** Compares a supplied amount to its server-calculated value. */
	private void checkAmount(BigDecimal supplied, BigDecimal expected, String field, Long row) {
		if (supplied != null && supplied.compareTo(expected) != 0)
			throw invalid(field + " does not match the calculated amount.", row);
	}

	/** Creates a validation error. */
	private SaleException invalid(String message, Long row) {
		return new SaleException(HttpStatus.BAD_REQUEST, "INVALID_SALE", message, row);
	}

	/** Creates a duplicate order conflict. */
	private SaleException duplicate(String number) {
		return new SaleException(HttpStatus.CONFLICT, "DUPLICATE_ORDER", "Order number already exists: " + number + ".", null);
	}

	private record InputOrder(String number, List<InputLine> lines, String company, LocalDate date) {}
	private record InputLine(String sku, Integer quantity, BigDecimal price, Long row, BigDecimal totalPrice,
			String name, String specification, boolean detailed, BigDecimal before, BigDecimal tax, BigDecimal after) {
		/** Creates an input line without a supplied CSV total. */
		InputLine(String sku, Integer quantity, BigDecimal price, Long row) {
			this(sku, quantity, price, row, null, null, null, false, null, null, null);
		}
	}
	private record Summary(BigDecimal before, BigDecimal tax, BigDecimal after, long row) {}
	private record ParsedCsv(List<InputOrder> orders, Summary summary) {}
}
