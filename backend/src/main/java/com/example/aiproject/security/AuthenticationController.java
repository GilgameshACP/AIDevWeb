/** File summary: Provides the current session and CSRF token required by the frontend. */
package com.example.aiproject.security;

import java.security.Principal;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/auth")
public class AuthenticationController {

	private final AccountRegistrationService registrationService;

	/**
	 * Creates the authentication controller.
	 *
	 * @param registrationService account creation operations
	 */
	public AuthenticationController(AccountRegistrationService registrationService) {
		this.registrationService = registrationService;
	}

	/**
	 * Returns a session-bound CSRF token for a subsequent state-changing request.
	 *
	 * @param token the token provided by Spring Security
	 * @return the token and header name to use in requests
	 */
	@GetMapping("/csrf")
	public CsrfResponse csrf(CsrfToken token) {
		return new CsrfResponse(token.getHeaderName(), token.getToken());
	}

	/**
	 * Describes whether the current session is authenticated.
	 *
	 * @param principal authenticated principal, if any
	 * @return the authentication state and account name
	 */
	@GetMapping("/session")
	public SessionResponse session(Principal principal) {
		return principal == null
				? new SessionResponse(false, null)
				: new SessionResponse(true, principal.getName());
	}

	/**
	 * Registers an account without automatically authenticating the session.
	 *
	 * @param request requested username and password
	 */
	@PostMapping("/register")
	@ResponseStatus(HttpStatus.CREATED)
	public void register(@RequestBody RegistrationRequest request) {
		registrationService.register(request.username(), request.password());
	}

	/**
	 * Returns a readable validation or conflict message for an invalid registration.
	 *
	 * @param exception registration error with an HTTP status
	 * @return the error status and safe message
	 */
	@ExceptionHandler(ResponseStatusException.class)
	public ResponseEntity<RegistrationError> handleRegistrationError(ResponseStatusException exception) {
		return ResponseEntity.status(exception.getStatusCode()).body(new RegistrationError(exception.getReason()));
	}

	public record CsrfResponse(String headerName, String token) {}

	public record SessionResponse(boolean authenticated, String username) {}

	public record RegistrationRequest(String username, String password) {}

	public record RegistrationError(String message) {}
}
