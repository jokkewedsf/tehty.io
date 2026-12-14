package com.erp.backend.publicapi;

import java.time.Instant;
import java.util.List;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface WebhookDeliveryRepository extends JpaRepository<WebhookRows.Delivery, Long> {

    List<WebhookRows.Delivery> findTop50ByTenantIdOrderByCreatedAtDesc(Long tenantId);

    @Query("select d from WebhookDelivery d where d.status = 'PENDING' and d.nextAttemptAt <= :now order by d.nextAttemptAt")
    List<WebhookRows.Delivery> findDue(@Param("now") Instant now, Pageable page);
}
