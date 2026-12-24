/** File summary: Verifies account signup validation, uniqueness, hashing, and sign-in. */
package com.example.aiproject.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class AccountRegistrationTests {

	@Autowired private MockMvc mockMvc;

	@Autowired private UserAccountRepository accounts;

	@Autowired private PasswordEncoder passwordEncoder;

	/** Creates a hashed account without signing in and allows case-insensitive login afterward. */
	@Test
	void registersAndThenSignsIn() throws Exception {
		mockMvc
				.perform(
						post("/api/auth/register")
								.with(csrf())
								.contentType(MediaType.APPLICATION_JSON)
								.content("{\"username\":\" New.User \",\"password\":\"test-password-123\"}"))
				.andExpect(status().isCreated());

		UserAccount account = accounts.findByUsername("new.user").orElseThrow();
		assertThat(account.getPasswordHash()).isNotEqualTo("test-password-123");
		assertThat(passwordEncoder.matches("test-password-123", account.getPasswordHash())).isTrue();
		mockMvc
				.perform(get("/api/auth/session"))
				.andExpect(jsonPath("$.authenticated").value(false));
		mockMvc
				.perform(
						post("/api/auth/login")
								.with(csrf())
								.param("username", "NEW.USER")
								.param("password", "test-password-123"))
				.andExpect(status().isNoContent());
	}

	/** Rejects an existing username regardless of case without modifying its password. */
	@Test
	void rejectsDuplicateCanonicalUsername() throws Exception {
		String originalHash = accounts.findByUsername("test-user").orElseThrow().getPasswordHash();

		mockMvc
				.perform(
						post("/api/auth/register")
								.with(csrf())
								.contentType(MediaType.APPLICATION_JSON)
								.content("{\"username\":\" TEST-USER \",\"password\":\"another-test-password\"}"))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.message").value("Username is already in use."));

		assertThat(accounts.findByUsername("test-user").orElseThrow().getPasswordHash())
				.isEqualTo(originalHash);
	}

	/** Rejects invalid usernames and passwords, including the UTF-8 byte limit. */
	@Test
	void rejectsInvalidRegistrationInputs() throws Exception {
		List<String> bodies =
				List.of(
						"{\"username\":\"ab\",\"password\":\"test-password-123\"}",
						"{\"username\":\"bad name\",\"password\":\"test-password-123\"}",
						"{\"username\":\"valid-user\",\"password\":\"short\"}",
						"{\"username\":\"valid-user\",\"password\":\"" + "é".repeat(37) + "\"}",
						"{\"username\":null,\"password\":\"test-password-123\"}",
						"{\"username\":\"valid-user\",\"password\":null}");
		for (String body : bodies) {
			mockMvc
					.perform(
							post("/api/auth/register")
									.with(csrf())
									.contentType(MediaType.APPLICATION_JSON)
									.content(body))
					.andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.message").isString());
		}
		assertThat(accounts.findByUsername("valid-user")).isEmpty();
	}

	/** Rejects signup without the session-bound CSRF token. */
	@Test
	void rejectsRegistrationWithoutCsrf() throws Exception {
		mockMvc
				.perform(
						post("/api/auth/register")
								.contentType(MediaType.APPLICATION_JSON)
								.content("{\"username\":\"new-user\",\"password\":\"test-password-123\"}"))
				.andExpect(status().isForbidden());
		assertThat(accounts.findByUsername("new-user")).isEmpty();
	}
}
