package com.example.footballanalysis.repository;

import com.example.footballanalysis.model.db.MedicalClubAcceptance;
import com.example.footballanalysis.model.db.MedicalClubAcceptanceId;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Collection;
import java.util.Set;
import java.util.UUID;

@Repository
public interface MedicalClubAcceptanceRepository extends JpaRepository<MedicalClubAcceptance, MedicalClubAcceptanceId> {

    /** The clubs whose notice the family accepted for this child. */
    @Query("select a.id.clubId from MedicalClubAcceptance a where a.id.playerProfileId = :profileId")
    Set<UUID> findClubIdsByProfileId(@Param("profileId") UUID profileId);

    /** Among these children, the ones whose family accepted this club. */
    @Query("select a.id.playerProfileId from MedicalClubAcceptance a where a.id.clubId = :clubId and a.id.playerProfileId in :profileIds")
    Set<UUID> findAcceptedProfileIds(@Param("clubId") UUID clubId, @Param("profileIds") Collection<UUID> profileIds);

    /** When the family first accepted any of these clubs for this child, or null when it accepted none. */
    @Query("select min(a.acceptedAt) from MedicalClubAcceptance a where a.id.playerProfileId = :profileId and a.id.clubId in :clubIds")
    Instant findEarliestAcceptedAt(@Param("profileId") UUID profileId, @Param("clubIds") Collection<UUID> clubIds);
}
