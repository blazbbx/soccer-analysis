package com.example.footballanalysis.controller;

import com.example.footballanalysis.model.db.user.User;
import com.example.footballanalysis.model.requests.CreateCameraRequest;
import com.example.footballanalysis.model.responses.CameraResponse;
import com.example.footballanalysis.service.CameraService;
import com.example.footballanalysis.service.UserAccessService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@Tag(name = "Cameras", description = "User-owned cameras copied from the lens catalog")
@RestController
@RequestMapping(value = "/api/cameras", produces = MediaType.APPLICATION_JSON_VALUE)
@RequiredArgsConstructor
public class CameraController {

    private final CameraService cameraService;
    private final UserAccessService userAccessService;

    @Operation(summary = "List the current user's cameras")
    @GetMapping
    public ResponseEntity<List<CameraResponse>> listCameras(@AuthenticationPrincipal Jwt jwt) {
        User user = userAccessService.resolveCurrentUser(jwt);
        return ResponseEntity.ok(cameraService.listCameras(user));
    }

    @Operation(summary = "Add a camera from a lens catalog entry")
    @PostMapping
    public ResponseEntity<CameraResponse> addCamera(
            @AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody CreateCameraRequest request) {
        User user = userAccessService.resolveCurrentUser(jwt);
        return ResponseEntity.ok(cameraService.addCameraFromCatalog(request.catalogEntryId(), user));
    }

    @Operation(summary = "Remove a camera")
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> removeCamera(
            @PathVariable UUID id,
            @AuthenticationPrincipal Jwt jwt) {
        User user = userAccessService.resolveCurrentUser(jwt);
        cameraService.removeCamera(id, user);
        return ResponseEntity.noContent().build();
    }
}
