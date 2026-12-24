/** File summary: Configures session authentication and CSRF protection for the inventory API. */
package com.example.aiproject.security;

import jakarta.servlet.DispatcherType;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;

@Configuration
public class SecurityConfiguration {

	/**
	 * Protects API requests with an authenticated session and requires CSRF tokens on state changes.
	 *
	 * @param http Spring Security HTTP configuration
	 * @return the configured security filter chain
	 * @throws Exception if the security configuration cannot be built
	 */
	@Bean
	SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
		http
				.authorizeHttpRequests(
						authorization ->
								authorization
										.dispatcherTypeMatchers(DispatcherType.ERROR)
										.permitAll()
										.requestMatchers("/api/auth/csrf", "/api/auth/session", "/api/auth/login")
										.permitAll()
										.anyRequest()
										.authenticated())
				.csrf(Customizer.withDefaults())
				.exceptionHandling(
						errors -> errors.authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))
				.formLogin(
						form ->
								form.loginProcessingUrl("/api/auth/login")
										.successHandler((request, response, authentication) -> response.setStatus(204))
										.failureHandler((request, response, exception) -> response.setStatus(401)))
				.logout(
						logout ->
								logout.logoutUrl("/api/auth/logout")
										.logoutSuccessHandler((request, response, authentication) -> response.setStatus(204)));
		return http.build();
	}

	/**
	 * Creates the configured local account with an encoded password.
	 *
	 * @param username account name supplied through application configuration
	 * @param password account password supplied through application configuration
	 * @param passwordEncoder encoder used for password verification
	 * @return the local account directory
	 */
	@Bean
	UserDetailsService userDetailsService(
			@Value("${app.auth.username}") String username,
			@Value("${app.auth.password}") String password,
			PasswordEncoder passwordEncoder) {
		if (username.isBlank() || password.isBlank()) {
			throw new IllegalStateException("APP_USERNAME and APP_PASSWORD must not be blank.");
		}
		return new InMemoryUserDetailsManager(
				User.withUsername(username).password(passwordEncoder.encode(password)).roles("USER").build());
	}

	/** Returns the password encoder used for the configured local account. */
	@Bean
	PasswordEncoder passwordEncoder() {
		return new BCryptPasswordEncoder();
	}
}
