package com.example.footballanalysis.repository;

import com.example.footballanalysis.model.db.Camera;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface CameraRepository extends JpaRepository<Camera, UUID> {

    List<Camera> findByOwner_IdOrderByDisplayNameAsc(UUID ownerId);

    boolean existsByOwner_IdAndCatalogEntryId(UUID ownerId, UUID catalogEntryId);

    Optional<Camera> findByOwner_IdAndCatalogEntryId(UUID ownerId, UUID catalogEntryId);
}
