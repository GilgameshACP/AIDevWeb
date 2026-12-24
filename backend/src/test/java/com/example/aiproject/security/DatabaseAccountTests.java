/** File summary: Verifies persisted account lookup and one-time credential bootstrapping. */
package com.example.aiproject.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@Transactional
class DatabaseAccountTests {

	@Autowired private UserAccountRepository accounts;

	@Autowired private PasswordEncoder passwordEncoder;

	@Autowired private DatabaseUserDetailsService userDetailsService;

	/** Stores the initial account with a one-way password hash and canonical username. */
	@Test
	void bootstrapsAHashedDatabaseAccount() {
		accounts.deleteAll();
		accounts.flush();
		AccountBootstrap bootstrap =
				new AccountBootstrap(accounts, passwordEncoder, "  New-User  ", "initial-test-password");

		bootstrap.run(new DefaultApplicationArguments());

		UserAccount account = accounts.findByUsername("new-user").orElseThrow();
		assertThat(account.getPasswordHash()).isNotEqualTo("initial-test-password");
		assertThat(passwordEncoder.matches("initial-test-password", account.getPasswordHash())).isTrue();
		UserDetails details = userDetailsService.loadUserByUsername(" NEW-USER ");
		assertThat(details.getUsername()).isEqualTo("new-user");
		assertThat(passwordEncoder.matches("initial-test-password", details.getPassword())).isTrue();
	}

	/** Keeps existing accounts unchanged when bootstrap credentials are changed. */
	@Test
	void doesNotOverwriteExistingAccountOnRestart() {
		UserAccount original = accounts.findByUsername("test-user").orElseThrow();
		String originalHash = original.getPasswordHash();
		AccountBootstrap bootstrap =
				new AccountBootstrap(accounts, passwordEncoder, "other-user", "other-test-password");

		bootstrap.run(new DefaultApplicationArguments());

		assertThat(accounts.findByUsername("other-user")).isEmpty();
		assertThat(accounts.findByUsername("test-user").orElseThrow().getPasswordHash())
				.isEqualTo(originalHash);
		assertThat(passwordEncoder.matches("test-only-password", originalHash)).isTrue();
	}

	/** Refuses passwords that cannot be represented safely by the configured encoder. */
	@Test
	void rejectsOverlongBootstrapPassword() {
		accounts.deleteAll();
		accounts.flush();
		AccountBootstrap bootstrap =
				new AccountBootstrap(accounts, passwordEncoder, "user", "a".repeat(73));

		assertThrows(IllegalStateException.class, () -> bootstrap.run(new DefaultApplicationArguments()));
		assertThat(accounts.count()).isZero();
	}

	/** Allows an empty database to start without optional bootstrap credentials. */
	@Test
	void allowsNoBootstrapCredentials() {
		accounts.deleteAll();
		accounts.flush();
		AccountBootstrap bootstrap = new AccountBootstrap(accounts, passwordEncoder, "", "");

		bootstrap.run(new DefaultApplicationArguments());

		assertThat(accounts.count()).isZero();
	}

	/** Rejects an incomplete optional bootstrap configuration. */
	@Test
	void rejectsIncompleteBootstrapCredentials() {
		AccountBootstrap bootstrap = new AccountBootstrap(accounts, passwordEncoder, "username", "");

		assertThrows(IllegalStateException.class, () -> bootstrap.run(new DefaultApplicationArguments()));
	}

	/** Rejects attempts to load an unknown database account. */
	@Test
	void rejectsUnknownAccount() {
		assertThrows(
				UsernameNotFoundException.class, () -> userDetailsService.loadUserByUsername("missing"));
	}
}
