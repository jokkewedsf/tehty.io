package com.erp.backend.boards;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Boards of a company. Every query names the company or a row already checked to be its own; RLS applies too. */
public interface BoardRepository extends JpaRepository<Board, Long> {
    @Query("select b from Board b where b.tenant.id = :tenantId order by b.position, b.id")
    List<Board> findAllOf(@Param("tenantId") Long tenantId);

    @Query("select b from Board b where b.id = :id and b.tenant.id = :tenantId")
    Optional<Board> find(@Param("id") Long id, @Param("tenantId") Long tenantId);
}
