package com.erp.backend.portal;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

public interface PortalLinkRepository extends JpaRepository<PortalRows.Link, Long> {
    Optional<PortalRows.Link> findByTokenHash(String tokenHash);
}
