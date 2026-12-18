package com.salon.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.salon.entity.StylistEntity;

import jakarta.persistence.LockModeType;

public interface StylistRepository extends JpaRepository<StylistEntity, Long> {

	List<StylistEntity> findByActiveTrueOrderByNameAsc();

	/** Batch load by ids, active only (order preserved by the caller). */
	List<StylistEntity> findByIdInAndActiveTrue(Collection<Long> ids);

	Optional<StylistEntity> findByIdAndActiveTrue(Long id);

	/**
	 * Row-level pessimistic write lock on one stylist (SQL Server: UPDLOCK,
	 * held until the transaction commits). The booking flows take this lock
	 * before the availability check so concurrent requests for the same
	 * stylist serialize, even on a day with no existing booking rows to lock.
	 */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select s from StylistEntity s where s.id = :id")
	Optional<StylistEntity> findByIdForUpdate(@Param("id") Long id);
}
