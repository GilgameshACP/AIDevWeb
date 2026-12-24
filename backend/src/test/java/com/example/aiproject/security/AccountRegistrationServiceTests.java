/** File summary: Verifies concurrent username conflicts are distinguished from other database errors. */
package com.example.aiproject.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.Optional;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.server.ResponseStatusException;

class AccountRegistrationServiceTests {

	/** Returns a conflict when the database rejects a concurrently registered username. */
	@Test
	void translatesUsernameConstraintFailure() {
		UserAccountRepository accounts = mock(UserAccountRepository.class);
		PasswordEncoder encoder = mock(PasswordEncoder.class);
		ConstraintViolationException cause = mock(ConstraintViolationException.class);
		when(cause.getConstraintName()).thenReturn("uk_user_accounts_username");
		when(accounts.findByUsername("new-user")).thenReturn(Optional.empty());
		when(encoder.encode("test-password-123")).thenReturn("encoded");
		when(accounts.saveAndFlush(any(UserAccount.class)))
				.thenThrow(new DataIntegrityViolationException("duplicate", cause));

		ResponseStatusException exception =
				assertThrows(
						ResponseStatusException.class,
						() -> new AccountRegistrationService(accounts, encoder).register("new-user", "test-password-123"));

		assertThat(exception.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
	}

	/** Does not disguise unrelated database constraint failures as username conflicts. */
	@Test
	void propagatesOtherDatabaseFailures() {
		UserAccountRepository accounts = mock(UserAccountRepository.class);
		PasswordEncoder encoder = mock(PasswordEncoder.class);
		ConstraintViolationException cause = mock(ConstraintViolationException.class);
		when(cause.getConstraintName()).thenReturn("other_constraint");
		when(accounts.findByUsername("new-user")).thenReturn(Optional.empty());
		when(encoder.encode("test-password-123")).thenReturn("encoded");
		when(accounts.saveAndFlush(any(UserAccount.class)))
				.thenThrow(new DataIntegrityViolationException("database failure", cause));

		assertThrows(
				DataIntegrityViolationException.class,
				() -> new AccountRegistrationService(accounts, encoder).register("new-user", "test-password-123"));
	}
}
