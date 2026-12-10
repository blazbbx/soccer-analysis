package com.example.footballanalysis.service;

import com.example.footballanalysis.exception.ForbiddenException;
import com.example.footballanalysis.model.db.Camera;
import com.example.footballanalysis.model.db.LensCatalogEntry;
import com.example.footballanalysis.model.db.LensModelType;
import com.example.footballanalysis.model.db.user.User;
import com.example.footballanalysis.model.responses.CameraResponse;
import com.example.footballanalysis.repository.CameraRepository;
import com.example.footballanalysis.repository.LensCatalogEntryRepository;
import com.example.footballanalysis.repository.MatchRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CameraServiceTest {

    @Mock
    private CameraRepository cameraRepository;

    @Mock
    private MatchRepository matchRepository;

    @Mock
    private LensCatalogEntryRepository lensCatalogEntryRepository;

    private CameraService service() {
        return new CameraService(cameraRepository, matchRepository, lensCatalogEntryRepository, new ObjectMapper());
    }

    private static User user() {
        User user = new User();
        user.setId(UUID.randomUUID());
        return user;
    }

    private static LensCatalogEntry entry() {
        LensCatalogEntry entry = new LensCatalogEntry();
        entry.setId(UUID.randomUUID());
        entry.setMaker("DJI");
        entry.setModel("Osmo Action 4");
        entry.setLensModel(LensModelType.FISHEYE);
        entry.setCoefficientsJson("[0.12,-0.04,0.08,-0.1]");
        entry.setZoom(0.75);
        return entry;
    }

    private static Camera camera(User owner, UUID catalogEntryId) {
        Camera camera = new Camera();
        camera.setId(UUID.randomUUID());
        camera.setOwner(owner);
        camera.setDisplayName("DJI Osmo Action 4");
        camera.setLensModel(LensModelType.FISHEYE);
        camera.setLensCoefficientsJson("[0.12,-0.04,0.08,-0.1]");
        camera.setZoom(0.75);
        camera.setCatalogEntryId(catalogEntryId);
        return camera;
    }

    @Test
    void addingTheSameEntryAgainReturnsTheExistingCamera() {
        User owner = user();
        LensCatalogEntry entry = entry();
        Camera existing = camera(owner, entry.getId());
        when(cameraRepository.findByOwner_IdAndCatalogEntryId(owner.getId(), entry.getId()))
                .thenReturn(Optional.of(existing));

        CameraResponse response = service().addCameraFromCatalog(entry.getId(), owner);

        assertThat(response.id()).isEqualTo(existing.getId());
        verify(cameraRepository, never()).saveAndFlush(any());
    }

    @Test
    void concurrentAddReturnsTheCameraTheOtherRequestCreated() {
        User owner = user();
        LensCatalogEntry entry = entry();
        Camera addedMeanwhile = camera(owner, entry.getId());
        when(cameraRepository.findByOwner_IdAndCatalogEntryId(owner.getId(), entry.getId()))
                .thenReturn(Optional.empty(), Optional.of(addedMeanwhile));
        when(lensCatalogEntryRepository.findById(entry.getId())).thenReturn(Optional.of(entry));
        when(cameraRepository.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("duplicate"));

        CameraResponse response = service().addCameraFromCatalog(entry.getId(), owner);

        assertThat(response.id()).isEqualTo(addedMeanwhile.getId());
    }

    @Test
    void anotherUsersCameraIsForbidden() {
        Camera camera = camera(user(), UUID.randomUUID());
        when(cameraRepository.findById(camera.getId())).thenReturn(Optional.of(camera));

        assertThatThrownBy(() -> service().requireOwnedCamera(camera.getId(), user()))
                .isInstanceOf(ForbiddenException.class);
    }
}
