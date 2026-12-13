package com.erp.backend.orders;

import java.util.Collection;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PurchaseOrderLineRepository extends JpaRepository<OrderRows.Line, Long> {
    List<OrderRows.Line> findByOrderIdOrderByPositionAsc(Long orderId);

    List<OrderRows.Line> findByOrderIdIn(Collection<Long> orderIds);

    @Modifying
    @Query("delete from PurchaseOrderLine l where l.orderId = :orderId")
    int deleteByOrder(@Param("orderId") Long orderId);
}
