package com.example.footballanalysis.repository;

import com.example.footballanalysis.model.db.Match;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface MatchRepository extends JpaRepository<Match, UUID> {

    @Override
    @EntityGraph(attributePaths = {"homeTeam", "awayTeam", "uploadedBy"})
    Optional<Match> findById(UUID id);

    // Detaches matches from a camera that is being deleted; their lens snapshot stays untouched.
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update Match m set m.camera = null where m.camera.id = :cameraId")
    int clearCamera(@Param("cameraId") UUID cameraId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select m from Match m where m.id = :id")
    Optional<Match> findByIdForUpdate(@Param("id") UUID id);

    /** Matches that have been in {@code status} since before {@code before} (processing watchdog). */
    @Query("select m.id from Match m where m.overallStatus = :status and m.statusChangedAt < :before")
    List<UUID> findIdsInStatusSince(@Param("status") String status, @Param("before") java.time.LocalDateTime before);

    @EntityGraph(attributePaths = {"homeTeam", "awayTeam", "uploadedBy"})
    Optional<Match> findBySavedMinioFileName(String savedMinioFileName);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select m from Match m where m.savedMinioFileName = :name")
    Optional<Match> findBySavedMinioFileNameForUpdate(@Param("name") String name);

    @EntityGraph(attributePaths = {"homeTeam", "homeTeam.club", "awayTeam", "awayTeam.club", "uploadedBy"})
    @Query("select match from Match match where match.id in :ids")
    List<Match> findAllByIdWithAccess(@Param("ids") Collection<UUID> ids);

    @EntityGraph(attributePaths = {"homeTeam", "awayTeam", "uploadedBy"})
    List<Match> findAllByHomeTeam_IdOrAwayTeam_Id(UUID homeTeamId, UUID awayTeamId);

    @EntityGraph(attributePaths = {"homeTeam", "awayTeam", "uploadedBy"})
    @Query("""
            select match from Match match
            order by match.createdAt desc, match.id desc
            """)
    Page<Match> findPage(Pageable pageable);

    /**
     * Stores the goal worker's result, but only while the user has not confirmed the corners yet.
     * One conditional UPDATE, so a result that arrives at the same moment as the confirmation
     * cannot overwrite the confirmed goals: the database serialises the two, and the later
     * statement either sees the new status (no row matches) or is overwritten by the confirmation.
     *
     * @return the number of rows updated: 1 if stored, 0 if the match is gone or already confirmed
     */
    @Modifying
    @Query("UPDATE Match m SET m.goalDetectionStatus = :status, m.goalsJson = :goalsJson "
            + "WHERE m.id = :matchId AND m.overallStatus IN ('PREPROCESSING', 'AWAITING_CORNERS')")
    int updateGoalDetectionBeforeConfirmation(@Param("matchId") UUID matchId,
                                              @Param("status") String status,
                                              @Param("goalsJson") String goalsJson);

    @EntityGraph(attributePaths = {"homeTeam", "awayTeam", "uploadedBy"})
    @Query("""
            select match from Match match
            where match.homeTeam.id in :teamIds
               or match.awayTeam.id in :teamIds
            order by match.createdAt desc, match.id desc
            """)
    Page<Match> findPageByTeamIds(@Param("teamIds") Collection<UUID> teamIds, Pageable pageable);

    @EntityGraph(attributePaths = {"homeTeam", "awayTeam", "uploadedBy"})
    @Query("""
            select match from Match match
            where match.homeTeam.id in :teamIds
               or match.awayTeam.id in :teamIds
               or (match.uploadedBy.id = :actorId
                   and match.homeTeam is null
                   and match.awayTeam is null)
            order by match.createdAt desc, match.id desc
            """)
    Page<Match> findPageByTeamIdsOrOwnUpload(
            @Param("teamIds") Collection<UUID> teamIds,
            @Param("actorId") UUID actorId,
            Pageable pageable);

    @EntityGraph(attributePaths = {"homeTeam", "awayTeam", "uploadedBy"})
    @Query("""
            select match from Match match
            where match.uploadedBy.id = :actorId
              and match.homeTeam is null
              and match.awayTeam is null
            order by match.createdAt desc, match.id desc
            """)
    Page<Match> findPageOfOwnTeamlessUploads(@Param("actorId") UUID actorId, Pageable pageable);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE Match m SET m.uploadedBy = null WHERE m.uploadedBy.id = :userId")
    int clearUploadedByUserId(@Param("userId") UUID userId);
}