package com.erp.backend.boards;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Columns of a board. Every query names the company or a row already checked to be its own; RLS applies too. */
public interface BoardColumnRepository extends JpaRepository<BoardColumn, Long> {
    @Query("select c from BoardColumn c where c.board.id = :boardId order by c.position, c.id")
    List<BoardColumn> findOnBoard(@Param("boardId") Long boardId);

    @Query("select c from BoardColumn c where c.id = :id and c.tenant.id = :tenantId")
    Optional<BoardColumn> find(@Param("id") Long id, @Param("tenantId") Long tenantId);

    @Modifying
    @Query("delete from BoardColumn c where c.board.id = :boardId")
    int deleteOnBoard(@Param("boardId") Long boardId);
}
