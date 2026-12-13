package com.erp.backend.boards;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Cards on a board. Every query names the company or a row already checked to be its own; RLS applies too. */
public interface BoardCardRepository extends JpaRepository<BoardCard, Long> {
    @Query("""
        select c from BoardCard c left join fetch c.assignee left join fetch c.project left join fetch c.customer
         where c.board.id = :boardId order by c.position, c.id""")
    List<BoardCard> findOnBoard(@Param("boardId") Long boardId);

    @Query("select c from BoardCard c where c.column.id = :columnId order by c.position, c.id")
    List<BoardCard> findInColumn(@Param("columnId") Long columnId);

    @Query("select c from BoardCard c where c.id = :id and c.tenant.id = :tenantId")
    Optional<BoardCard> find(@Param("id") Long id, @Param("tenantId") Long tenantId);

    @Query("select count(c) from BoardCard c where c.column.id = :columnId")
    long countInColumn(@Param("columnId") Long columnId);

    @Query("select c.board.id, count(c) from BoardCard c where c.tenant.id = :tenantId group by c.board.id")
    List<Object[]> countPerBoard(@Param("tenantId") Long tenantId);

    @Modifying
    @Query("delete from BoardCard c where c.board.id = :boardId")
    int deleteOnBoard(@Param("boardId") Long boardId);

    @Query("select c from BoardCard c left join fetch c.assignee where c.tenant.id = :tenantId and c.dueDate is not null")
    List<BoardCard> findDueOf(@Param("tenantId") Long tenantId);
}
