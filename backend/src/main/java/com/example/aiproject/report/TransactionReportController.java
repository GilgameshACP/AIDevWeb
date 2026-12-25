/** File summary: Exposes the authenticated, date-bounded transaction report. */
package com.example.aiproject.report;

import java.time.DateTimeException;
import java.time.LocalDate;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
class TransactionReportController {
	private final TransactionReportService reports;

	/** Creates the report endpoint with its read-only query service. */
	TransactionReportController(TransactionReportService reports) {
		this.reports = reports;
	}

	/** Returns separate sales and purchase summaries for an inclusive date range. */
	@GetMapping("/api/reports/transactions")
	TransactionReportService.Report transactions(@RequestParam("from") String from, @RequestParam("to") String to) {
		LocalDate start = parseDate(from);
		LocalDate end = parseDate(to);
		if (start.isAfter(end)) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "from must not be after to");
		}
		return reports.report(start, end);
	}

	/** Accepts only valid four-digit ISO calendar dates representable by SQL DATE. */
	private LocalDate parseDate(String value) {
		try {
			if (!value.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")) {
				throw new DateTimeException("Expected YYYY-MM-DD");
			}
			LocalDate date = LocalDate.parse(value);
			if (date.getYear() == 0) {
				throw new DateTimeException("Year zero is not supported");
			}
			return date;
		} catch (DateTimeException exception) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid date", exception);
		}
	}
}
