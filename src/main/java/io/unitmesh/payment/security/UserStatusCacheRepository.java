package io.unitmesh.payment.security;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface UserStatusCacheRepository extends JpaRepository<UserStatusCache, String> {
    Optional<UserStatusCache> findByUsernameIgnoreCase(String username);
}
