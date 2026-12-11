package com.example.footballanalysis.repository;

import com.example.footballanalysis.model.db.TeamMessage;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Repository
public interface TeamMessageRepository extends JpaRepository<TeamMessage, UUID> {

    /**
     * Returns the latest N messages of the given team in descending chronological order.
     * @param teamId the ID of the team
     * @param pageable the paging information (limit)
     * @return the list of messages in descending chronological order
     */
    @Query("SELECT tm FROM TeamMessage tm WHERE tm.teamId = :teamId ORDER BY tm.createdAt DESC, tm.id DESC")
    List<TeamMessage> findLatestMessagesByTeamId(@Param("teamId") UUID teamId, Pageable pageable);

    @Query("""
            SELECT tm
            FROM TeamMessage tm
            WHERE tm.teamId = :teamId
              AND tm.createdAt < :beforeCreatedAt
            ORDER BY tm.createdAt DESC, tm.id DESC
            """)
    List<TeamMessage> findMessagesBefore(
            @Param("teamId") UUID teamId,
            @Param("beforeCreatedAt") LocalDateTime beforeCreatedAt,
            Pageable pageable
    );

    @Query("""
            SELECT tm
            FROM TeamMessage tm
            WHERE tm.teamId = :teamId
              AND (tm.createdAt < :beforeCreatedAt
                   OR (tm.createdAt = :beforeCreatedAt AND tm.id < :beforeId))
            ORDER BY tm.createdAt DESC, tm.id DESC
            """)
    List<TeamMessage> findMessagesBefore(
            @Param("teamId") UUID teamId,
            @Param("beforeCreatedAt") LocalDateTime beforeCreatedAt,
            @Param("beforeId") UUID beforeId,
            Pageable pageable
    );

    /** Messages newer than the cursor, oldest first. Used to catch up after a reconnect. */
    @Query("""
            SELECT tm
            FROM TeamMessage tm
            WHERE tm.teamId = :teamId
              AND (tm.createdAt > :afterCreatedAt
                   OR (tm.createdAt = :afterCreatedAt AND tm.id > :afterId))
            ORDER BY tm.createdAt ASC, tm.id ASC
            """)
    List<TeamMessage> findMessagesAfter(
            @Param("teamId") UUID teamId,
            @Param("afterCreatedAt") LocalDateTime afterCreatedAt,
            @Param("afterId") UUID afterId,
            Pageable pageable
    );

    /** The latest clip messages of a team, newest first (the shared clips section). */
    @Query("""
            SELECT tm
            FROM TeamMessage tm
            WHERE tm.teamId = :teamId
              AND tm.clip IS NOT NULL
            ORDER BY tm.createdAt DESC, tm.id DESC
            """)
    List<TeamMessage> findLatestClipMessages(@Param("teamId") UUID teamId, Pageable pageable);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("DELETE FROM TeamMessage tm WHERE tm.sender.id = :senderId")
    int deleteBySenderId(@Param("senderId") UUID senderId);

}
