/** File summary: Defines a persisted account with a canonical username and encoded password. */
package com.example.aiproject.security;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.util.Locale;

@Entity
@Table(
		name = "user_accounts",
		uniqueConstraints = @UniqueConstraint(name = "uk_user_accounts_username", columnNames = "username"))
public class UserAccount {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(nullable = false, length = 64)
	private String username;

	@Column(name = "password_hash", nullable = false, length = 100)
	private String passwordHash;

	/** Creates an empty account for JPA. */
	protected UserAccount() {}

	/**
	 * Creates an account with an already-encoded password.
	 *
	 * @param username account name
	 * @param passwordHash encoded password, never the plaintext value
	 */
	public UserAccount(String username, String passwordHash) {
		this.username = normalizeUsername(username);
		this.passwordHash = passwordHash;
	}

	/**
	 * Canonicalizes a username for storage and lookup.
	 *
	 * @param username supplied account name
	 * @return the trimmed, case-insensitive account name
	 */
	public static String normalizeUsername(String username) {
		return username.trim().toLowerCase(Locale.ROOT);
	}

	/** Returns the canonical account name. */
	public String getUsername() {
		return username;
	}

	/** Returns the encoded password used by the authentication provider. */
	public String getPasswordHash() {
		return passwordHash;
	}
}
