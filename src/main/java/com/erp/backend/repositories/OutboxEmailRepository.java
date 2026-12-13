package com.erp.backend.repositories;

import java.time.Instant;
import java.util.List;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import com.erp.backend.entities.OutboxEmail;

public interface OutboxEmailRepository extends JpaRepository<OutboxEmail, Long> {

    boolean existsByDedupeKey(String dedupeKey);

    List<OutboxEmail> findByStatusAndNextAttemptAtLessThanEqualOrderById(OutboxEmail.Status status, Instant now, Pageable page);

    List<OutboxEmail> findByRecipientOrderById(String recipient);
}
