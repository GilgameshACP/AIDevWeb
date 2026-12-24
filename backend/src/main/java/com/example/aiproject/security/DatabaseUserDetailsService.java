/** File summary: Loads database-backed accounts for Spring Security authentication. */
package com.example.aiproject.security;

import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DatabaseUserDetailsService implements UserDetailsService {

	private final UserAccountRepository accounts;

	/**
	 * Creates the database-backed account lookup.
	 *
	 * @param accounts account persistence operations
	 */
	public DatabaseUserDetailsService(UserAccountRepository accounts) {
		this.accounts = accounts;
	}

	/**
	 * Loads an account by its case-insensitive username.
	 *
	 * @param username supplied account name
	 * @return Spring Security's representation of the account
	 * @throws UsernameNotFoundException if the account does not exist
	 */
	@Override
	@Transactional(readOnly = true)
	public UserDetails loadUserByUsername(String username) {
		UserAccount account =
				accounts
						.findByUsername(UserAccount.normalizeUsername(username))
						.orElseThrow(() -> new UsernameNotFoundException("Account not found"));
		return User.withUsername(account.getUsername())
				.password(account.getPasswordHash())
				.roles("USER")
				.build();
	}
}
