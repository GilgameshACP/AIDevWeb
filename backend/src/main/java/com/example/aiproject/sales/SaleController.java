/** File summary: Exposes authenticated sales creation, import, and historical retrieval. */
package com.example.aiproject.sales;

import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/sales")
class SaleController {
	private final SaleService service;

	/** Creates the sales controller. */
	SaleController(SaleService service) { this.service = service; }

	/** Records a sale. */
	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	SaleContracts.Response create(@RequestBody SaleContracts.Request request) { return service.create(request); }

	/** Lists historical sales in descending identifier order. */
	@GetMapping
	List<SaleContracts.Response> list() { return service.list(); }

	/** Retrieves one historical sale. */
	@GetMapping("/{id}")
	SaleContracts.Response get(@PathVariable long id) { return service.get(id); }

	/** Imports one atomic CSV batch. */
	@PostMapping(path = "/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
	SaleContracts.ImportResponse importCsv(@RequestPart("file") MultipartFile file) {
		return service.importCsv(file);
	}

	/** Returns a structured business error. */
	@ExceptionHandler(SaleException.class)
	ResponseEntity<SaleContracts.Error> handle(SaleException e) {
		return ResponseEntity.status(e.status).body(new SaleContracts.Error(e.code, e.getMessage(), e.row));
	}
}
