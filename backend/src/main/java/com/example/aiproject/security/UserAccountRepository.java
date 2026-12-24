/** File summary: Provides persistence operations for database-backed accounts. */
package com.example.aiproject.security;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface UserAccountRepository extends JpaRepository<UserAccount, Long> {

	/**
	 * Finds an account by its canonical username.
	 *
	 * @param username canonical account name
	 * @return the account, if present
	 */
	Optional<UserAccount> findByUsername(String username);
}
