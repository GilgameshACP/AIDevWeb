/** File summary: Exercises session authentication, authorization, CSRF protection, and logout. */
package com.example.aiproject.security;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class AuthenticationTests {

	@Autowired private MockMvc mockMvc;

	/** Requires authentication for catalog reads and state changes. */
	@Test
	void rejectsAnonymousCatalogRequests() throws Exception {
		mockMvc.perform(get("/api/products")).andExpect(status().isUnauthorized());
		mockMvc.perform(post("/api/products/import")).andExpect(status().isForbidden());
		mockMvc.perform(multipart("/api/products/import").with(csrf())).andExpect(status().isUnauthorized());
		mockMvc
				.perform(get("/api/auth/session"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.authenticated").value(false));
	}

	/** Requires a valid CSRF token even when credentials are supplied. */
	@Test
	void rejectsLoginWithoutCsrfToken() throws Exception {
		mockMvc
				.perform(
						post("/api/auth/login")
								.param("username", "test-user")
								.param("password", "test-only-password"))
				.andExpect(status().isForbidden());
	}

	/** Rejects an incorrect password without creating an authenticated session. */
	@Test
	void rejectsIncorrectCredentials() throws Exception {
		MvcResult csrf = mockMvc.perform(get("/api/auth/csrf")).andExpect(status().isOk()).andReturn();
		MockHttpSession session = (MockHttpSession) csrf.getRequest().getSession(false);
		String token = JsonPath.read(csrf.getResponse().getContentAsString(), "$.token");

		mockMvc
				.perform(
						post("/api/auth/login")
								.session(session)
								.param("_csrf", token)
								.param("username", "test-user")
								.param("password", "wrong-password"))
				.andExpect(status().isUnauthorized());
		mockMvc
				.perform(get("/api/auth/session").session(session))
				.andExpect(jsonPath("$.authenticated").value(false));
	}

	/** Signs in with a session-bound token, protects writes, and invalidates the session on logout. */
	@Test
	void logsInAndOutWithCsrfProtection() throws Exception {
		MvcResult csrf = mockMvc.perform(get("/api/auth/csrf")).andExpect(status().isOk()).andReturn();
		MockHttpSession session = (MockHttpSession) csrf.getRequest().getSession(false);
		String token = JsonPath.read(csrf.getResponse().getContentAsString(), "$.token");
		String originalSessionId = session.getId();

		MvcResult login =
				mockMvc
						.perform(
								post("/api/auth/login")
										.session(session)
										.param("_csrf", token)
										.param("username", "test-user")
										.param("password", "test-only-password"))
						.andExpect(status().isNoContent())
						.andReturn();
		MockHttpSession authenticatedSession = (MockHttpSession) login.getRequest().getSession(false);
		assertThat(authenticatedSession.getId()).isNotEqualTo(originalSessionId);

		mockMvc.perform(get("/api/products").session(authenticatedSession)).andExpect(status().isOk());
		mockMvc
				.perform(get("/api/auth/session").session(authenticatedSession))
				.andExpect(jsonPath("$.authenticated").value(true))
				.andExpect(jsonPath("$.username").value("test-user"));
		mockMvc
				.perform(post("/api/auth/logout").session(authenticatedSession))
				.andExpect(status().isForbidden());
		mockMvc
				.perform(multipart("/api/products/import").session(authenticatedSession))
				.andExpect(status().isForbidden());

		MvcResult refreshedCsrf =
				mockMvc
						.perform(get("/api/auth/csrf").session(authenticatedSession))
						.andExpect(status().isOk())
						.andReturn();
		String logoutToken = JsonPath.read(refreshedCsrf.getResponse().getContentAsString(), "$.token");
		MockMultipartFile file =
				new MockMultipartFile(
						"file",
						"products.csv",
						"text/csv",
						"sku,name,category,quantity,unitPrice\nAUTH-01,Item,Office,3,1.00\n"
								.getBytes(StandardCharsets.UTF_8));
		mockMvc
				.perform(
						multipart("/api/products/import")
								.file(file)
								.session(authenticatedSession)
								.param("_csrf", logoutToken))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.created").value(1));
		mockMvc
				.perform(
						post("/api/auth/logout").session(authenticatedSession).param("_csrf", logoutToken))
				.andExpect(status().isNoContent());
		assertThat(authenticatedSession.isInvalid()).isTrue();
		mockMvc.perform(get("/api/products")).andExpect(status().isUnauthorized());
	}
}
