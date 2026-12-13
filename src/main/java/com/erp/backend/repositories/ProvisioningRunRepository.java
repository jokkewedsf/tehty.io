package com.erp.backend.repositories;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.erp.backend.entities.ProvisioningRun;

public interface ProvisioningRunRepository extends JpaRepository<ProvisioningRun, Long> {

    Optional<ProvisioningRun> findByIdempotencyKey(String idempotencyKey);
}
