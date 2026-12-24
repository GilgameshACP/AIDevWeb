/** File summary: Validates and persists newly registered accounts with encoded passwords. */
package com.example.aiproject.security;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class AccountRegistrationService {

	private final UserAccountRepository accounts;
	private final PasswordEncoder passwordEncoder;

	/**
	 * Creates the account registration service.
	 *
	 * @param accounts account persistence operations
	 * @param passwordEncoder password encoder used for new accounts
	 */
	public AccountRegistrationService(UserAccountRepository accounts, PasswordEncoder passwordEncoder) {
		this.accounts = accounts;
		this.passwordEncoder = passwordEncoder;
	}

	/**
	 * Registers a unique account after validating its username and password.
	 *
	 * @param username requested username
	 * @param password requested plaintext password
	 * @throws ResponseStatusException if the input is invalid or the username is taken
	 */
	public void register(String username, String password) {
		if (username == null || !UserAccount.normalizeUsername(username).matches("[a-z0-9][a-z0-9._-]{2,31}")) {
			throw new ResponseStatusException(
					HttpStatus.BAD_REQUEST,
					"Username must be 3-32 ASCII letters, digits, dots, underscores, or hyphens and start with a letter or digit.");
		}
		if (password == null
				|| password.isBlank()
				|| password.codePointCount(0, password.length()) < 12
				|| password.getBytes(StandardCharsets.UTF_8).length > 72) {
			throw new ResponseStatusException(
					HttpStatus.BAD_REQUEST, "Password must be at least 12 characters and at most 72 UTF-8 bytes.");
		}

		String canonicalUsername = UserAccount.normalizeUsername(username);
		if (accounts.findByUsername(canonicalUsername).isPresent()) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "Username is already in use.");
		}
		try {
			accounts.saveAndFlush(new UserAccount(canonicalUsername, passwordEncoder.encode(password)));
		} catch (DataIntegrityViolationException exception) {
			if (isUsernameConflict(exception)) {
				throw new ResponseStatusException(HttpStatus.CONFLICT, "Username is already in use.", exception);
			}
			throw exception;
		}
	}

	/**
	 * Identifies a database uniqueness violation for the canonical username.
	 *
	 * @param failure persistence error to inspect
	 * @return whether the username unique constraint caused the failure
	 */
	private boolean isUsernameConflict(Throwable failure) {
		Throwable current = failure;
		while (current != null) {
			if (current instanceof ConstraintViolationException violation
					&& violation.getConstraintName() != null
					&& violation.getConstraintName().toLowerCase(Locale.ROOT).contains("uk_user_accounts_username")) {
				return true;
			}
			current = current.getCause();
		}
		return false;
	}
}
