package com.example.footballanalysis.service;

import com.example.footballanalysis.exception.ForbiddenException;
import com.example.footballanalysis.exception.NotFoundException;
import com.example.footballanalysis.model.db.Camera;
import com.example.footballanalysis.model.db.LensCatalogEntry;
import com.example.footballanalysis.model.db.user.User;
import com.example.footballanalysis.model.responses.CameraResponse;
import com.example.footballanalysis.repository.CameraRepository;
import com.example.footballanalysis.repository.LensCatalogEntryRepository;
import com.example.footballanalysis.repository.MatchRepository;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class CameraService {

    private final CameraRepository cameraRepository;
    private final MatchRepository matchRepository;
    private final LensCatalogEntryRepository lensCatalogEntryRepository;
    private final ObjectMapper objectMapper;

    @Transactional(readOnly = true)
    public List<CameraResponse> listCameras(User owner) {
        return cameraRepository.findByOwner_IdOrderByDisplayNameAsc(owner.getId()).stream()
                .map(this::toResponse)
                .toList();
    }

    /**
     * Copies a lens catalog entry into a camera owned by the user.
     * Idempotent: if the user already added this entry, the existing camera is returned.
     * Not transactional: a failed insert would mark the transaction rollback-only, and the camera added by the
     * concurrent request could not be read afterwards.
     */
    public CameraResponse addCameraFromCatalog(UUID catalogEntryId, User owner) {
        Camera existing = cameraRepository
                .findByOwner_IdAndCatalogEntryId(owner.getId(), catalogEntryId)
                .orElse(null);
        if (existing != null) {
            return toResponse(existing);
        }

        LensCatalogEntry entry = lensCatalogEntryRepository.findById(catalogEntryId)
                .orElseThrow(() -> new NotFoundException(
                        "error.lens_catalog.not_found",
                        new Object[]{catalogEntryId},
                        "Lens catalog entry not found: " + catalogEntryId
                ));

        Camera camera = new Camera();
        camera.setOwner(owner);
        camera.setDisplayName(entry.getMaker() + " " + entry.getModel());
        camera.setLensModel(entry.getLensModel());
        camera.setLensCoefficientsJson(entry.getCoefficientsJson());
        camera.setZoom(entry.getZoom());
        camera.setCatalogEntryId(entry.getId());

        try {
            return toResponse(cameraRepository.saveAndFlush(camera));
        } catch (DataIntegrityViolationException e) {
            Camera added = cameraRepository
                    .findByOwner_IdAndCatalogEntryId(owner.getId(), catalogEntryId)
                    .orElseThrow(() -> e);
            return toResponse(added);
        }
    }

    @Transactional
    public void removeCamera(UUID cameraId, User actor) {
        Camera camera = requireOwnedCamera(cameraId, actor);
        // The match keeps its own lens snapshot; only the reference to the camera is cleared.
        matchRepository.clearCamera(camera.getId());
        cameraRepository.delete(camera);
    }

    /**
     * Returns the camera if it exists and belongs to the actor.
     */
    @Transactional(readOnly = true)
    public Camera requireOwnedCamera(UUID cameraId, User actor) {
        Camera camera = cameraRepository.findById(cameraId)
                .orElseThrow(() -> new NotFoundException(
                        "error.camera.not_found",
                        new Object[]{cameraId},
                        "Camera not found: " + cameraId
                ));

        if (!camera.getOwner().getId().equals(actor.getId())) {
            throw new ForbiddenException(
                    "error.auth.forbidden",
                    new Object[0],
                    "Only the camera owner can use this camera"
            );
        }
        return camera;
    }

    private CameraResponse toResponse(Camera camera) {
        List<Double> coefficients;
        try {
            coefficients = objectMapper.readValue(camera.getLensCoefficientsJson(), new TypeReference<List<Double>>() {});
        } catch (Exception e) {
            throw new IllegalStateException("Corrupt lens coefficients for camera " + camera.getId(), e);
        }
        return new CameraResponse(
                camera.getId(),
                camera.getDisplayName(),
                camera.getLensModel().name(),
                coefficients,
                camera.getZoom(),
                camera.getCatalogEntryId(),
                camera.getCreatedAt()
        );
    }
}
