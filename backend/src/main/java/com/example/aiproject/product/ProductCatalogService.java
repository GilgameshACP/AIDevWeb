/** File summary: Implements product catalog retrieval, search, and CSV imports. */
package com.example.aiproject.product;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.apache.commons.csv.CSVException;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

@Service
public class ProductCatalogService {

	private static final List<String> REQUIRED_HEADERS =
			List.of("sku", "name", "category", "quantity", "unitprice");

	private final ProductRepository productRepository;

	/**
	 * Creates the catalog service.
	 *
	 * @param productRepository product persistence operations
	 */
	public ProductCatalogService(ProductRepository productRepository) {
		this.productRepository = productRepository;
	}

	/**
	 * Searches catalog fields or returns all products when the query is blank.
	 *
	 * @param query optional text to match against SKU, name, or category
	 * @param pageable pagination and sorting options
	 * @return a page of matching products
	 */
	@Transactional(readOnly = true)
	public Page<Product> searchProducts(String query, Pageable pageable) {
		if (query == null || query.isBlank()) {
			return productRepository.findAll(pageable);
		}

		String searchText = query.trim();
		return productRepository
				.findBySkuContainingIgnoreCaseOrNameContainingIgnoreCaseOrCategoryContainingIgnoreCase(
						searchText, searchText, searchText, pageable);
	}

	/**
	 * Finds a product using its stock keeping unit.
	 *
	 * @param sku stock keeping unit to find
	 * @return the matching product, if present
	 */
	@Transactional(readOnly = true)
	public Optional<Product> findProductBySku(String sku) {
		return productRepository.findBySkuIgnoreCase(sku.trim());
	}

	/**
	 * Validates and imports a CSV file, creating or updating products by SKU.
	 *
	 * @param file uploaded CSV file
	 * @return counts of processed, created, and updated products
	 * @throws ProductImportException when the file contains invalid data
	 */
	@Transactional
	public ProductImportResult importProducts(MultipartFile file) {
		List<ParsedProduct> rows = parseCsv(file);
		Set<String> skus = new HashSet<>();
		for (ParsedProduct row : rows) {
			skus.add(row.sku());
		}

		Map<String, Product> existingProducts = new HashMap<>();
		for (String sku : skus.stream().sorted().toList()) {
			productRepository.lockBySku(sku).ifPresent(product -> existingProducts.put(sku, product));
		}

		List<Product> productsToSave = new ArrayList<>();
		int updatedCount = 0;
		for (ParsedProduct row : rows) {
			Product product = existingProducts.get(row.sku());
			if (product == null) {
				product =
						new Product(
								row.sku(), row.name(), row.category(), row.quantity(), row.unitPrice());
				existingProducts.put(row.sku(), product);
			} else {
				product.updateDetails(row.name(), row.category(), row.quantity(), row.unitPrice());
				updatedCount++;
			}
			productsToSave.add(product);
		}

		productRepository.saveAll(productsToSave);
		return new ProductImportResult(rows.size(), rows.size() - updatedCount, updatedCount);
	}

	/**
	 * Parses a CSV upload and rejects it if its header or any row is invalid.
	 *
	 * @param file uploaded CSV file
	 * @return parsed product rows
	 * @throws ProductImportException when validation fails
	 */
	private List<ParsedProduct> parseCsv(MultipartFile file) {
		if (file == null || file.isEmpty()) {
			throw new ProductImportException(
					List.of(new ProductImportError(1, "", "The uploaded CSV file is empty.")));
		}

		try (CSVParser parser =
				CSVFormat.DEFAULT.builder()
						.setTrim(true)
						.setIgnoreEmptyLines(true)
						.get()
						.parse(new InputStreamReader(file.getInputStream(), StandardCharsets.UTF_8))) {
			List<CSVRecord> records;
			try {
				records = parser.getRecords();
			} catch (UncheckedIOException exception) {
				if (exception.getCause() instanceof CSVException) {
					throw new ProductImportException(
							List.of(
									new ProductImportError(
											Math.max(1, parser.getCurrentLineNumber()),
											"",
											"Malformed CSV syntax.")));
				}
				throw exception;
			}
			if (records.isEmpty()) {
				throw new ProductImportException(
						List.of(new ProductImportError(1, "", "The uploaded CSV file is empty.")));
			}

			Map<String, Integer> headerIndexes = parseHeaders(records.get(0));
			List<ProductImportError> errors = new ArrayList<>();
			for (String requiredHeader : REQUIRED_HEADERS) {
				if (!headerIndexes.containsKey(requiredHeader)) {
					errors.add(
							new ProductImportError(
									1, "", "Missing required column: " + requiredHeader + "."));
				}
			}
			if (!errors.isEmpty()) {
				throw new ProductImportException(errors);
			}
			if (records.size() == 1) {
				throw new ProductImportException(
						List.of(new ProductImportError(1, "", "The CSV contains no product rows.")));
			}

			List<ParsedProduct> parsedRows = new ArrayList<>();
			Set<String> seenSkus = new HashSet<>();
			for (int index = 1; index < records.size(); index++) {
				CSVRecord record = records.get(index);
				if (record.size() != headerIndexes.size()) {
					errors.add(
							new ProductImportError(
									record.getRecordNumber(),
									"",
									"Row has "
											+ record.size()
											+ " values; expected "
											+ headerIndexes.size()
											+ "."));
					continue;
				}

				ParsedProduct parsedRow = parseRow(record, headerIndexes, seenSkus, errors);
				if (parsedRow != null) {
					parsedRows.add(parsedRow);
				}
			}
			if (!errors.isEmpty()) {
				throw new ProductImportException(errors);
			}
			return parsedRows;
		} catch (IOException exception) {
			throw new UncheckedIOException("Unable to read uploaded CSV file.", exception);
		}
	}

	/**
	 * Builds a normalized CSV header map and reports duplicate column names.
	 *
	 * @param header CSV header row
	 * @return normalized column names and their positions
	 */
	private Map<String, Integer> parseHeaders(CSVRecord header) {
		Map<String, Integer> indexes = new HashMap<>();
		List<ProductImportError> errors = new ArrayList<>();
		for (int index = 0; index < header.size(); index++) {
			String column = header.get(index).toLowerCase(Locale.ROOT);
			if (index == 0 && column.startsWith("\uFEFF")) {
				column = column.substring(1).trim();
			}
			Integer previousIndex = indexes.putIfAbsent(column, index);
			if (previousIndex != null) {
				errors.add(
						new ProductImportError(
								1, "", "Duplicate column name: " + header.get(index) + "."));
			}
		}
		if (!errors.isEmpty()) {
			throw new ProductImportException(errors);
		}
		return indexes;
	}

	/**
	 * Validates and converts one CSV data row.
	 *
	 * @param record CSV row to validate
	 * @param headerIndexes normalized header positions
	 * @param seenSkus SKUs already present in the upload
	 * @param errors accumulated validation errors
	 * @return a parsed product, or {@code null} when the row is invalid
	 */
	private ParsedProduct parseRow(
			CSVRecord record,
			Map<String, Integer> headerIndexes,
			Set<String> seenSkus,
			List<ProductImportError> errors) {
		int startingErrorCount = errors.size();
		long rowNumber = record.getRecordNumber();
		String sku = cell(record, headerIndexes, "sku").trim().toUpperCase(Locale.ROOT);
		if (sku.isEmpty()) {
			errors.add(new ProductImportError(rowNumber, "", "SKU is required."));
		} else {
			if (sku.length() > 64) {
				errors.add(
						new ProductImportError(rowNumber, sku, "SKU must be 64 characters or fewer."));
			}
			if (!seenSkus.add(sku)) {
				errors.add(
						new ProductImportError(rowNumber, sku, "SKU appears more than once in this file."));
			}
		}

		String name = cell(record, headerIndexes, "name").trim();
		String category = cell(record, headerIndexes, "category").trim();
		if (name.isEmpty() || name.length() > 200) {
			errors.add(
					new ProductImportError(
							rowNumber, sku, "Name is required and must be 200 characters or fewer."));
		}
		if (category.isEmpty() || category.length() > 100) {
			errors.add(
					new ProductImportError(
							rowNumber, sku, "Category is required and must be 100 characters or fewer."));
		}

		Integer quantity = parseQuantity(cell(record, headerIndexes, "quantity"), rowNumber, sku, errors);
		BigDecimal unitPrice =
				parseUnitPrice(cell(record, headerIndexes, "unitprice"), rowNumber, sku, errors);
		if (errors.size() != startingErrorCount) {
			return null;
		}
		return new ParsedProduct(sku, name, category, quantity, unitPrice);
	}

	/**
	 * Returns the value of a named CSV cell.
	 *
	 * @param record CSV row
	 * @param headerIndexes normalized header positions
	 * @param header normalized column name
	 * @return cell contents
	 */
	private String cell(CSVRecord record, Map<String, Integer> headerIndexes, String header) {
		return record.get(headerIndexes.get(header));
	}

	/**
	 * Parses a non-negative integer quantity.
	 *
	 * @param value raw CSV value
	 * @param rowNumber CSV row number
	 * @param sku row SKU for error context
	 * @param errors accumulated validation errors
	 * @return parsed quantity, or {@code null} when invalid
	 */
	private Integer parseQuantity(
			String value, long rowNumber, String sku, List<ProductImportError> errors) {
		try {
			int quantity = Integer.parseInt(value.trim());
			if (quantity < 0) {
				throw new NumberFormatException("negative quantity");
			}
			return quantity;
		} catch (NumberFormatException exception) {
			errors.add(
					new ProductImportError(rowNumber, sku, "Quantity must be a non-negative integer."));
			return null;
		}
	}

	/**
	 * Parses a non-negative unit price with at most two decimal places.
	 *
	 * @param value raw CSV value
	 * @param rowNumber CSV row number
	 * @param sku row SKU for error context
	 * @param errors accumulated validation errors
	 * @return parsed unit price, or {@code null} when invalid
	 */
	private BigDecimal parseUnitPrice(
			String value, long rowNumber, String sku, List<ProductImportError> errors) {
		try {
			BigDecimal price = new BigDecimal(value.trim()).setScale(2, RoundingMode.UNNECESSARY);
			if (price.signum() < 0 || price.precision() > 12) {
				throw new NumberFormatException("unit price outside supported range");
			}
			return price;
		} catch (NumberFormatException | ArithmeticException exception) {
			errors.add(
					new ProductImportError(
							rowNumber,
							sku,
							"Unit price must be non-negative with at most two decimal places."));
			return null;
		}
	}

	private record ParsedProduct(
			String sku, String name, String category, int quantity, BigDecimal unitPrice) {}
}
