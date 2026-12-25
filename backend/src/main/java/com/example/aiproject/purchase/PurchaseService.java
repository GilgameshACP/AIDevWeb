/** File summary: Validates, imports, records, and retrieves transactional purchases. */
package com.example.aiproject.purchase;

import com.example.aiproject.product.Product;
import com.example.aiproject.product.ProductRepository;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.util.*;
import org.apache.commons.csv.*;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

@Service
class PurchaseService {
	private static final BigDecimal TAX_RATE = new BigDecimal("0.13");
	private final PurchaseRepository purchases;
	private final ProductRepository products;

	/** Creates a purchases service with its repositories. */
	PurchaseService(PurchaseRepository purchases, ProductRepository products) {
		this.purchases = purchases;
		this.products = products;
	}

	/** Records a single purchase and increases its stock atomically. */
	@Transactional
	PurchaseContracts.Response create(PurchaseContracts.Request request) {
		if (request == null) throw invalid("A purchase is required.", null);
		List<InputLine> lines = new ArrayList<>();
		if (request.items() != null) {
			for (PurchaseContracts.LineRequest item : request.items()) {
				lines.add(item == null ? new InputLine(null, null, null, null, null, null)
						: new InputLine(item.sku(), item.name(), item.category(), quantity(item.quantity()), item.unitPrice(), null));
			}
		}
		return record(List.of(new InputReceipt(request.receiptNumber(), lines))).get(0);
	}

	/** Converts JSON quantities without truncation or overflow. */
	private Integer quantity(BigDecimal value) {
		try {
			return value == null ? null : value.intValueExact();
		} catch (ArithmeticException e) {
			throw invalid("Quantity must be a positive integer.", null);
		}
	}

	/** Imports all receipts in one transaction. */
	@Transactional
	PurchaseContracts.ImportResponse importCsv(MultipartFile file) {
		List<InputReceipt> receipts = parseCsv(file);
		List<PurchaseContracts.Response> recorded = record(receipts);
		int lines = receipts.stream().mapToInt(receipt -> receipt.lines().size()).sum();
		return new PurchaseContracts.ImportResponse(recorded.size(), lines, recorded);
	}

	/** Returns all purchases, newest database identifier first. */
	@Transactional(readOnly = true)
	List<PurchaseContracts.Response> list() {
		return purchases.findAll(org.springframework.data.domain.Sort.by(
				org.springframework.data.domain.Sort.Direction.DESC, "id")).stream().map(this::response).toList();
	}

	/** Retrieves a purchase and its historical details. */
	@Transactional(readOnly = true)
	PurchaseContracts.Response get(long id) {
		return response(purchases.findById(id).orElseThrow(() ->
				new PurchaseException(HttpStatus.NOT_FOUND, "PURCHASE_NOT_FOUND", "Purchase not found.", null)));
	}

	/** Validates requests, reserves unique receipt numbers, locks products, and persists snapshots. */
	private List<PurchaseContracts.Response> record(List<InputReceipt> inputs) {
		Map<String, InputReceipt> normalized = new LinkedHashMap<>();
		Set<String> skus = new TreeSet<>();
		Map<String, InputLine> firstLines = new HashMap<>();
		for (InputReceipt input : inputs) {
			String number = input.number() == null ? "" : input.number().trim();
			if (number.isEmpty() || number.length() > 100)
				throw invalid("Receipt number is required and must be 100 characters or fewer.", null);
			if (normalized.containsKey(number))
				throw invalid("Receipt number appears more than once.", null);
			if (input.lines().isEmpty()) throw invalid("At least one line item is required.", null);
			List<InputLine> lines = new ArrayList<>();
			Set<String> receiptSkus = new HashSet<>();
			for (InputLine line : input.lines()) {
				String sku = line.sku() == null ? "" : line.sku().trim().toUpperCase(Locale.ROOT);
				if (sku.isEmpty() || sku.length() > 64)
					throw invalid("SKU is required and must be 64 characters or fewer.", line.row());
				if (!receiptSkus.add(sku)) throw invalid("SKU appears more than once in a receipt: " + sku + ".", line.row());
				String name = line.name() == null ? "" : line.name().trim();
				String category = line.category() == null ? "" : line.category().trim();
				if (name.length() > 200 || category.length() > 100)
					throw invalid("Name must be at most 200 characters and category at most 100 characters.", line.row());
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
				InputLine normalizedLine = new InputLine(sku, name, category, line.quantity(), price, line.row());
				lines.add(normalizedLine);
				skus.add(sku);
				firstLines.putIfAbsent(sku, normalizedLine);
			}
			normalized.put(number, new InputReceipt(number, lines));
		}
		Map<String, Purchase> reservations = new HashMap<>();
		for (String number : new TreeSet<>(normalized.keySet())) {
			if (purchases.findByReceiptNumber(number).isPresent()) throw duplicate(number);
			try {
				reservations.put(number, purchases.saveAndFlush(new Purchase(number, TAX_RATE)));
			} catch (DataIntegrityViolationException e) {
				if (uniqueViolation(e))
					throw duplicate(number);
				throw e;
			}
		}
		Map<String, Product> locked = new HashMap<>();
		for (String sku : skus) {
			products.lockBySku(sku).ifPresent(product -> locked.put(sku, product));
		}
		for (String sku : skus) {
			if (locked.containsKey(sku)) continue;
			InputLine line = firstLines.get(sku);
			if (line.name().isEmpty() || line.category().isEmpty())
				throw invalid("New SKU requires name and category: " + sku + ".", line.row());
			try {
				locked.put(sku, products.saveAndFlush(new Product(sku, line.name(), line.category(), 0, line.price())));
			} catch (DataIntegrityViolationException e) {
				if (uniqueViolation(e))
					throw new PurchaseException(HttpStatus.CONFLICT, "SKU_CONFLICT",
							"SKU was created concurrently; retry the purchase: " + sku + ".", line.row());
				throw e;
			}
		}
		List<PurchaseContracts.Response> result = new ArrayList<>();
		for (InputReceipt receipt : normalized.values()) {
			Purchase purchase = reservations.get(receipt.number());
			BigDecimal subtotal = BigDecimal.ZERO.setScale(2);
			for (InputLine line : receipt.lines()) {
				Product product = locked.get(line.sku());
				if (product.getQuantity() > Integer.MAX_VALUE - line.quantity())
					throw new PurchaseException(HttpStatus.CONFLICT, "STOCK_OVERFLOW",
							"Stock exceeds the supported range for SKU: " + line.sku() + ".", line.row());
				PurchaseItem item = new PurchaseItem(product, line.quantity(), line.price());
				product.receiveStock(line.quantity(), line.price());
				purchase.items.add(item);
				subtotal = subtotal.add(item.lineTotal);
			}
			BigDecimal tax = subtotal.multiply(purchase.taxRate).setScale(2, RoundingMode.HALF_UP);
			BigDecimal total = subtotal.add(tax);
			if (total.precision() > 28) throw invalid("Receipt total exceeds the supported range.", null);
			purchase.subtotal = subtotal;
			purchase.tax = tax;
			purchase.total = total;
			result.add(response(purchase));
		}
		purchases.flush();
		return result;
	}

	/** Converts an initialized purchase to its public representation. */
	private PurchaseContracts.Response response(Purchase purchase) {
		List<PurchaseContracts.Line> items = purchase.items.stream().map(item -> new PurchaseContracts.Line(
				item.sku, item.productName, item.category, item.quantity,
				item.unitPrice, item.lineTotal)).toList();
		return new PurchaseContracts.Response(purchase.id, purchase.receiptNumber, purchase.createdAt,
				purchase.subtotal, purchase.taxRate, purchase.tax, purchase.total, items);
	}

	/** Parses and groups CSV records, preserving receipt and row positions. */
	private List<InputReceipt> parseCsv(MultipartFile file) {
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
			for (String required : List.of("receiptnumber", "sku", "name", "category", "quantity", "unitprice"))
				if (!headers.containsKey(required)) throw invalid("Missing required column: " + required + ".", 1L);
			if (records.size() == 1) throw invalid("The CSV contains no purchase rows.", 1L);
			Map<String, List<InputLine>> groups = new LinkedHashMap<>();
			for (int i = 1; i < records.size(); i++) {
				CSVRecord row = records.get(i);
				long number = row.getRecordNumber();
				if (row.size() != header.size()) throw invalid("CSV row has an unexpected number of values.", number);
				String receipt = row.get(headers.get("receiptnumber")).trim();
				if (receipt.isEmpty() || receipt.length() > 100)
					throw invalid("Receipt number is required and must be 100 characters or fewer.", number);
				Integer quantity;
				BigDecimal price;
				try { quantity = Integer.valueOf(row.get(headers.get("quantity"))); }
				catch (NumberFormatException e) { throw invalid("Quantity must be a positive integer.", number); }
				try { price = new BigDecimal(row.get(headers.get("unitprice"))); }
				catch (NumberFormatException e) { throw invalid("Unit price must be a valid decimal.", number); }
				groups.computeIfAbsent(receipt, ignored -> new ArrayList<>()).add(
						new InputLine(row.get(headers.get("sku")), row.get(headers.get("name")),
								row.get(headers.get("category")), quantity, price, number));
			}
			return groups.entrySet().stream().map(entry -> new InputReceipt(entry.getKey(), entry.getValue())).toList();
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
	private PurchaseException invalid(String message, Long row) {
		return new PurchaseException(HttpStatus.BAD_REQUEST, "INVALID_PURCHASE", message, row);
	}

	/** Creates a duplicate receipt conflict. */
	private PurchaseException duplicate(String number) {
		return new PurchaseException(HttpStatus.CONFLICT, "DUPLICATE_RECEIPT", "Receipt number already exists: " + number + ".", null);
	}

	/** Recognizes unique constraint violations even on legacy catalogs with generated constraint names. */
	private boolean uniqueViolation(Throwable exception) {
		for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
			if (cause instanceof SQLException sql && "23505".equals(sql.getSQLState())) return true;
		}
		return false;
	}

	private record InputReceipt(String number, List<InputLine> lines) {}
	private record InputLine(String sku, String name, String category, Integer quantity, BigDecimal price, Long row) {}
}
