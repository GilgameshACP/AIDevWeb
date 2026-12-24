/** File summary: Optionally creates an initial configured account when the account table is empty. */
package com.example.aiproject.security;

import java.nio.charset.StandardCharsets;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class AccountBootstrap implements ApplicationRunner {

	private final UserAccountRepository accounts;
	private final PasswordEncoder passwordEncoder;
	private final String username;
	private final String password;

	/**
	 * Creates the initial-account bootstrapper.
	 *
	 * @param accounts account persistence operations
	 * @param passwordEncoder encoder used for stored passwords
	 * @param username configured initial account name
	 * @param password configured initial account password
	 */
	public AccountBootstrap(
			UserAccountRepository accounts,
			PasswordEncoder passwordEncoder,
			@Value("${app.auth.username}") String username,
			@Value("${app.auth.password}") String password) {
		this.accounts = accounts;
		this.passwordEncoder = passwordEncoder;
		this.username = username;
		this.password = password;
	}

	/**
	 * Initializes the first account once without changing existing credentials.
	 *
	 * @param arguments application startup arguments
	 */
	@Override
	@Transactional
	public void run(ApplicationArguments arguments) {
		if (username.isBlank() && password.isBlank()) {
			return;
		}
		if (username.isBlank() || password.isBlank()) {
			throw new IllegalStateException("Set both APP_USERNAME and APP_PASSWORD, or neither.");
		}
		if (accounts.count() != 0) {
			return;
		}
		String canonicalUsername = UserAccount.normalizeUsername(username);
		if (canonicalUsername.isBlank() || canonicalUsername.length() > 64 || password.isBlank()) {
			throw new IllegalStateException("Initial account username and password must be valid and nonblank.");
		}
		if (password.getBytes(StandardCharsets.UTF_8).length > 72) {
			throw new IllegalStateException("Initial account password must not exceed 72 UTF-8 bytes.");
		}
		accounts.save(new UserAccount(canonicalUsername, passwordEncoder.encode(password)));
	}
}
