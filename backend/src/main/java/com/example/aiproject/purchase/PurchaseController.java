/** File summary: Exposes authenticated purchases creation, import, and historical retrieval. */
package com.example.aiproject.purchase;

import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/purchases")
class PurchaseController {
	private final PurchaseService service;

	/** Creates the purchases controller. */
	PurchaseController(PurchaseService service) { this.service = service; }

	/** Records a purchase. */
	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	PurchaseContracts.Response create(@RequestBody PurchaseContracts.Request request) { return service.create(request); }

	/** Lists historical purchases in descending identifier order. */
	@GetMapping
	List<PurchaseContracts.Response> list() { return service.list(); }

	/** Retrieves one historical purchase. */
	@GetMapping("/{id}")
	PurchaseContracts.Response get(@PathVariable long id) { return service.get(id); }

	/** Imports one atomic CSV batch. */
	@PostMapping(path = "/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
	PurchaseContracts.ImportResponse importCsv(@RequestPart("file") MultipartFile file) {
		return service.importCsv(file);
	}

	/** Returns a structured business error. */
	@ExceptionHandler(PurchaseException.class)
	ResponseEntity<PurchaseContracts.Error> handle(PurchaseException e) {
		return ResponseEntity.status(e.status).body(new PurchaseContracts.Error(e.code, e.getMessage(), e.row));
	}
}
