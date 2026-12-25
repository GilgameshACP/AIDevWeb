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
		return record(List.of(new InputOrder(request.orderNumber(), lines))).get(0);
	}

	/** Imports all orders in one transaction. */
	@Transactional
	SaleContracts.ImportResponse importCsv(MultipartFile file) {
		List<InputOrder> orders = parseCsv(file);
		List<SaleContracts.Response> recorded = record(orders);
		int lines = orders.stream().mapToInt(order -> order.lines().size()).sum();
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
	private List<SaleContracts.Response> record(List<InputOrder> inputs) {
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
				lines.add(new InputLine(sku, line.quantity(), price, line.row()));
				skus.add(sku);
				firstLines.putIfAbsent(sku, line);
			}
			normalized.put(number, new InputOrder(number, lines));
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
			BigDecimal subtotal = BigDecimal.ZERO.setScale(2);
			for (InputLine line : order.lines()) {
				Product product = locked.get(line.sku());
				if (product.getQuantity() < line.quantity())
					throw new SaleException(HttpStatus.CONFLICT, "INSUFFICIENT_STOCK",
							"Insufficient stock for SKU: " + line.sku() + ".", line.row());
				SaleItem item = new SaleItem(product, line.quantity(), line.price());
				product.deductStock(line.quantity());
				sale.items.add(item);
				subtotal = subtotal.add(item.lineTotal);
			}
			BigDecimal tax = subtotal.multiply(sale.taxRate).setScale(2, RoundingMode.HALF_UP);
			BigDecimal total = subtotal.add(tax);
			if (total.precision() > 28) throw invalid("Order total exceeds the supported range.", null);
			sale.subtotal = subtotal;
			sale.tax = tax;
			sale.total = total;
			result.add(response(sale));
		}
		sales.flush();
		return result;
	}

	/** Converts an initialized sale to its public representation. */
	private SaleContracts.Response response(Sale sale) {
		List<SaleContracts.Line> items = sale.items.stream().map(item -> new SaleContracts.Line(
				item.sku, item.productName, item.category, item.quantity,
				item.purchaseUnitPrice, item.unitPrice, item.lineTotal)).toList();
		return new SaleContracts.Response(sale.id, sale.orderNumber, sale.createdAt,
				sale.subtotal, sale.taxRate, sale.tax, sale.total, items);
	}

	/** Parses and groups CSV records, preserving order and row positions. */
	private List<InputOrder> parseCsv(MultipartFile file) {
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
			for (String required : List.of("ordernumber", "sku", "quantity", "unitprice"))
				if (!headers.containsKey(required)) throw invalid("Missing required column: " + required + ".", 1L);
			if (records.size() == 1) throw invalid("The CSV contains no sales rows.", 1L);
			Map<String, List<InputLine>> groups = new LinkedHashMap<>();
			for (int i = 1; i < records.size(); i++) {
				CSVRecord row = records.get(i);
				long number = row.getRecordNumber();
				if (row.size() != header.size()) throw invalid("CSV row has an unexpected number of values.", number);
				String order = row.get(headers.get("ordernumber")).trim();
				if (order.isEmpty() || order.length() > 100)
					throw invalid("Order number is required and must be 100 characters or fewer.", number);
				Integer quantity;
				BigDecimal price;
				try { quantity = Integer.valueOf(row.get(headers.get("quantity"))); }
				catch (NumberFormatException e) { throw invalid("Quantity must be a positive integer.", number); }
				try { price = new BigDecimal(row.get(headers.get("unitprice"))); }
				catch (NumberFormatException e) { throw invalid("Unit price must be a valid decimal.", number); }
				groups.computeIfAbsent(order, ignored -> new ArrayList<>()).add(
						new InputLine(row.get(headers.get("sku")), quantity, price, number));
			}
			return groups.entrySet().stream().map(entry -> new InputOrder(entry.getKey(), entry.getValue())).toList();
		} catch (UncheckedIOException e) {
			if (e.getCause() instanceof CSVException) throw invalid("Malformed CSV syntax.", null);
			throw e;
		} catch (CSVException e) {
			throw invalid("Malformed CSV syntax.", null);
		} catch (IOException e) {
			throw new UncheckedIOException("Unable to read uploaded CSV file.", e);
		}
	}

	/** Creates a validation error. */
	private SaleException invalid(String message, Long row) {
		return new SaleException(HttpStatus.BAD_REQUEST, "INVALID_SALE", message, row);
	}

	/** Creates a duplicate order conflict. */
	private SaleException duplicate(String number) {
		return new SaleException(HttpStatus.CONFLICT, "DUPLICATE_ORDER", "Order number already exists: " + number + ".", null);
	}

	private record InputOrder(String number, List<InputLine> lines) {}
	private record InputLine(String sku, Integer quantity, BigDecimal price, Long row) {}
}
