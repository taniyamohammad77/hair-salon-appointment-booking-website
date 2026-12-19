package com.salon.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.salon.entity.UserEntity;

/**
 * Customer accounts (auth Phase 2). Email is stored lowercase (normalized
 * by AuthService); the IgnoreCase lookups are defense in depth, mirroring
 * BookingRepository's email handling.
 */
public interface UserRepository extends JpaRepository<UserEntity, Long> {

	Optional<UserEntity> findByEmailIgnoreCase(String email);

	boolean existsByEmailIgnoreCase(String email);

	/** PHASE 5 / 3.2: hash lookup for POST /api/auth/verify. Callers pass the
	 *  SHA-256 hash of the incoming raw token (64 hex chars); the raw token is
	 *  never stored. Values are unique CSPRNG-derived hashes, never chosen. */
	Optional<UserEntity> findByVerificationToken(String verificationToken);
}
