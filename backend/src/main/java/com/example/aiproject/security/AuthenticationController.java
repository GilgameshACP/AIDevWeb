/** File summary: Provides the current session and CSRF token required by the frontend. */
package com.example.aiproject.security;

import java.security.Principal;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
public class AuthenticationController {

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

	public record CsrfResponse(String headerName, String token) {}

	public record SessionResponse(boolean authenticated, String username) {}
}
