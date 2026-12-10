package com.example.footballanalysis.service;

import com.example.footballanalysis.exception.BadRequestException;
import com.example.footballanalysis.exception.ExternalServiceException;
import com.example.footballanalysis.exception.NotFoundException;

import com.example.footballanalysis.model.Corner;
import com.example.footballanalysis.model.Goal;
import com.example.footballanalysis.model.JerseyColors;
import com.example.footballanalysis.model.requests.UpdateTrackingLabelDataRequest;
import com.example.footballanalysis.model.db.Clip;
import com.example.footballanalysis.model.db.Camera;
import com.example.footballanalysis.model.db.LensCorrectionSettings;
import com.example.footballanalysis.model.db.LensModelType;
import com.example.footballanalysis.model.db.Match;
import com.example.footballanalysis.model.db.Team;
import com.example.footballanalysis.model.requests.UpdateMatchRequest;
import com.example.footballanalysis.model.requests.UploadMatchRequest;
import com.example.footballanalysis.model.responses.MatchResponse;
import com.example.footballanalysis.model.responses.PageResponse;
import com.example.footballanalysis.paging.PageQuery;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.example.footballanalysis.repository.*;
import com.example.footballanalysis.model.db.user.User;
import com.example.footballanalysis.model.db.user.UserRole;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.Locale;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import software.amazon.awssdk.core.ResponseInputStream;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.core.JsonToken;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.regex.Pattern;

@Service
@RequiredArgsConstructor
@Slf4j
public class MatchService {

    private final MatchRepository matchRepository;
    private final TeamRepository teamRepository;
    private final ClipRepository clipRepository;
    private final MatchSquadMemberRepository matchSquadMemberRepository;
    private final S3PresignerService videoStorageService;
    private final MinioObjectCleanupService minioObjectCleanupService;
    private final AuditEventService auditEventService;
    private final UserAccessService userAccessService;
    private final CameraService cameraService;
    private final ObjectMapper objectMapper;
    private final S3Client s3Client;
    private final PlayerProfileRepository playerProfileRepository;
    private final PlayerParentRepository playerParentRepository;
    private final MatchMediaUrls matchMediaUrls;

    @org.springframework.beans.factory.annotation.Value("${minio.buckets.tracking-data}")
    private String trackingDataBucket;

    @org.springframework.beans.factory.annotation.Value("${app.upload.max-video-bytes:16106127360}")
    private long maxVideoBytes = UploadSizes.DEFAULT_MAX_VIDEO_BYTES;

    private static final Set<String> ALLOWED_VIDEO_EXTENSIONS = Set.of(".mp4", ".mov", ".mkv", ".webm", ".avi");

    @Transactional
    public Map<String, String> initiateMatchUpload(UploadMatchRequest request, User actor) {
        log.debug("Initiating match upload for file: {}", request.originalFilename());

        // Kötelező mező validáció
        if (request.originalFilename() == null || request.originalFilename().isBlank()) {
            throw new BadRequestException("validation.match.originalFilename.required", new Object[0], "Original filename is required.");
        }

        // Checked before the match row exists, so a refused upload leaves nothing behind.
        long fileSize = UploadSizes.require(request.fileSize(), maxVideoBytes);

        String originalFilename = request.originalFilename().trim();
        // A színek ekkor még opcionálisak: a field detection javasolja, a felhasználó a sarkokkal
        // együtt hagyja jóvá (confirmCornersAndStartProcessing).
        String homeTeamColor = normalizeOptionalColor(request.homeTeamColor());
        String awayTeamColor = normalizeOptionalColor(request.awayTeamColor());
        String refereeColor = normalizeOptionalColor(request.refereeColor());
        String awayTeamName = normalizeOptionalTeamName(request.awayTeamName());

        // Ha van csapat ID, betöltjük – ha nincs (null), null marad
        Team homeTeam = request.homeTeamId() != null
                ? teamRepository.findById(request.homeTeamId())
                    .orElseThrow(() -> new NotFoundException("error.team.not_found", new Object[]{request.homeTeamId()}, "Team not found: " + request.homeTeamId()))
                : null;
        Team awayTeam = request.awayTeamId() != null
                ? teamRepository.findById(request.awayTeamId())
                    .orElseThrow(() -> new NotFoundException("error.team.not_found", new Object[]{request.awayTeamId()}, "Team not found: " + request.awayTeamId()))
                : null;

        rejectSameTeam(
                homeTeam != null ? homeTeam.getId() : null,
                awayTeam != null ? awayTeam.getId() : null);
        List<UUID> teamIds = Stream.of(homeTeam, awayTeam)
                .filter(Objects::nonNull)
                .map(Team::getId)
                .filter(Objects::nonNull)
                .toList();
        userAccessService.requireTeamAccessIfPresent(actor, teamIds);

        Match match = new Match();
        match.setId(UUID.randomUUID());
        match.setUploadedBy(actor);
        match.setHomeTeam(homeTeam);
        match.setAwayTeam(awayTeam);
        match.setAwayTeamName(awayTeam != null ? awayTeam.getName() : awayTeamName);

        // Meccs metaadatok (opcionális)
        match.setMatchDate(request.matchDate());
        match.setHomeTeamColor(homeTeamColor);
        match.setAwayTeamColor(awayTeamColor);
        match.setRefereeColor(refereeColor);

        match.setPitchType(request.pitchType());
        match.setVenueType(request.venueType());
        if (request.hasFisheyeLens()) {
            if (request.cameraId() == null) {
                throw new BadRequestException("validation.match.camera.required", new Object[0],
                        "Choose the camera that recorded this video.");
            }
            Camera camera = cameraService.requireOwnedCamera(request.cameraId(), actor);
            match.setCamera(camera);
            match.setLensCorrection(LensCorrectionSettings.fromCamera(camera));
        } else {
            match.setLensCorrection(LensCorrectionSettings.none());
        }


        String extension = extractAllowedVideoExtension(originalFilename);
        String safeMinioName = match.getId() + extension;

        match.setOriginalFileName(originalFilename);
        match.setSavedMinioFileName(safeMinioName);
        match.setOverallStatus("UPLOADING");
        match.setMlStatus("PENDING");
        match.setEncodingStatus("PENDING");
        match.setFieldDetectionStatus("PENDING");

        // 4. Save to DB
        matchRepository.save(match);
        log.debug("Match record saved to DB with ID: {} and MINIO filename: {}", match.getId(), safeMinioName);

        // 5. Generate the Presigned URL using our ultra-safe filename
        String presignedUrl = videoStorageService.generateRawVideoUploadUrl(safeMinioName, fileSize);
        log.debug("Presigned URL generated successfully for match ID: {}", match.getId());

        // actor provided by controller
        auditEventService.record(
            "MATCH_CREATED",
            actor != null ? actor.getId() : null,
            "MATCH",
            match.getId().toString(),
            "homeTeamId=" + (homeTeam != null ? homeTeam.getId() : null) + ", awayTeamId=" + (awayTeam != null ? awayTeam.getId() : null)
        );

        return Map.of(
                "uploadUrl", presignedUrl,
                "matchId", match.getId().toString() // Frontend can use this right away!
        );
    }

    private void rejectSameTeam(UUID homeTeamId, UUID awayTeamId) {
        if (homeTeamId != null && homeTeamId.equals(awayTeamId)) {
            throw new BadRequestException(
                    "error.validation.invalid_request",
                    new Object[]{"teams"},
                    "Home team and away team cannot be the same");
        }
    }

    public record PreprocessResult(Match match, boolean dispatchFieldDetection) {}

    @Transactional
    public PreprocessResult markMatchAsPreprocessing(String savedMinioFileName) {
        Match match = matchRepository.findBySavedMinioFileNameForUpdate(savedMinioFileName)
            .orElseThrow(() -> new NotFoundException("error.match.not_found_by_saved_minio_filename", new Object[]{savedMinioFileName}, "CRITICAL: Match record not found for: " + savedMinioFileName));

        String status = match.getOverallStatus();
        if (isPastUploadWebhook(status)) {
            log.info("Ignoring MinIO webhook for match {} in status {}", match.getId(), status);
            return new PreprocessResult(match, false);
        }

        match.setOverallStatus("PREPROCESSING");
        match.setFieldDetectionStatus("PENDING");
        // The goal detection runs next to the field detection; the UI waits for it (or skips it).
        match.setGoalDetectionStatus("PENDING");
        match.setGoalsJson(null);
        matchRepository.save(match);
        log.info("Match {} status updated to PREPROCESSING (awaiting field detection)", match.getId());
        return new PreprocessResult(match, true);
    }

    private static boolean isPastUploadWebhook(String status) {
        return "PREPROCESSING".equals(status)
                || "AWAITING_CORNERS".equals(status)
                || "PROCESSING".equals(status)
                || "READY".equals(status)
                || "COMPLETED".equals(status)
                || "ERROR".equals(status);
    }

    /**
     * Stores the goal worker's result for the confirmation screen. Dropped (returns false) when
     * the match is gone or the user has already confirmed the corners: the confirmed goals must
     * not be overwritten by a late detection.
     */
    @Transactional
    public boolean applyGoalDetectionResult(UUID matchId, List<Goal> goals) {
        String goalsJson;
        try {
            goalsJson = objectMapper.writeValueAsString(goals == null ? List.<Goal>of() : goals);
        } catch (com.fasterxml.jackson.core.JsonProcessingException ex) {
            log.warn("Goal detection result for match {} could not be serialized; marking it failed", matchId, ex);
            return markGoalDetectionFailed(matchId, "Goals could not be serialized.");
        }
        return storeGoalDetection(matchId, "COMPLETED", goalsJson);
    }

    /** A failed goal detection never fails the match: the user can still place the goals by hand. */
    @Transactional
    public boolean markGoalDetectionFailed(UUID matchId, String errorMessage) {
        log.warn("Match {} goal detection failed: {}", matchId, errorMessage);
        return storeGoalDetection(matchId, "FAILED", null);
    }

    private boolean storeGoalDetection(UUID matchId, String status, String goalsJson) {
        int updated = matchRepository.updateGoalDetectionBeforeConfirmation(matchId, status, goalsJson);
        if (updated == 0) {
            log.info("Goal detection result ({}) for match {} dropped: match missing or corners already confirmed",
                    status, matchId);
            return false;
        }
        return true;
    }

    /**
     * Applies a field-detection result only while the match is still PREPROCESSING.
     * A late or duplicate message must not rewind a match that already moved on.
     *
     * @return the updated match, or empty when this call changed nothing
     */
    @Transactional
    public Optional<Match> applyFieldDetectionResult(UUID matchId, String defishedImageUrl, String cornersJson,
                                                     JerseyColors suggestedColors) {
        Match match = matchRepository.findByIdForUpdate(matchId)
            .orElseThrow(() -> new NotFoundException("error.match.not_found", new Object[]{matchId}, "Match not found: " + matchId));

        if (!"PREPROCESSING".equals(match.getOverallStatus())) {
            log.info("Ignoring field detection result for match {} in status {}", matchId, match.getOverallStatus());
            return Optional.empty();
        }

        match.setDefishedImageUrl(defishedImageUrl);
        match.setFieldCornersJson(cornersJson);
        applySuggestedColors(match, suggestedColors);
        match.setFieldDetectionStatus("COMPLETED");
        match.setOverallStatus("AWAITING_CORNERS");
        matchRepository.save(match);
        log.info("Match {} field detection completed; awaiting user confirmation of corners", matchId);
        return Optional.of(match);
    }

    /**
     * Marks field detection failed only while the match is still PREPROCESSING.
     *
     * @return true when this call changed the match
     */
    @Transactional
    public boolean markFieldDetectionFailed(UUID matchId, String errorMessage) {
        Match match = matchRepository.findByIdForUpdate(matchId)
            .orElseThrow(() -> new NotFoundException("error.match.not_found", new Object[]{matchId}, "Match not found: " + matchId));

        if (!"PREPROCESSING".equals(match.getOverallStatus())) {
            log.info("Ignoring field detection failure for match {} in status {}", matchId, match.getOverallStatus());
            return false;
        }

        match.setFieldDetectionStatus("FAILED");
        match.setOverallStatus("ERROR");
        matchRepository.save(match);
        log.warn("Match {} field detection failed: {}", matchId, errorMessage);
        return true;
    }

    /**
     * Result of {@link #confirmCornersAndStartProcessing}: {@code dispatchWorkers} is true only
     * when this call newly transitioned the match out of AWAITING_CORNERS.
     */
    public record CornerConfirmResult(Match match, boolean dispatchWorkers) {}

    /**
     * Persists the user-confirmed corners and jersey colors and transitions the match to
     * PROCESSING. The colors overwrite whatever the field-detection suggestion stored.
     * {@code goals} is the list the user left on the preview (null or empty = no goals): it
     * replaces the worker's detections, so what is stored from here on is always the confirmed
     * state. Repeating the call while the match is already PROCESSING/READY is a no-op so a
     * retried HTTP request cannot 400 after a successful first confirmation.
     */
    @Transactional
    public CornerConfirmResult confirmCornersAndStartProcessing(UUID matchId, List<Corner> corners,
                                                                JerseyColors colors, List<Goal> goals, User actor) {
        Match match = matchRepository.findByIdForUpdate(matchId)
            .orElseThrow(() -> new NotFoundException("error.match.not_found", new Object[]{matchId}, "Match not found: " + matchId));

        userAccessService.requireMatchManageAccess(actor, matchId);

        String status = match.getOverallStatus();
        if (isAlreadyPastCornerConfirmation(status)) {
            log.info("Match {} corners already confirmed (status={}); treating confirm as idempotent",
                    matchId, status);
            return new CornerConfirmResult(match, false);
        }

        if (!"AWAITING_CORNERS".equals(status)) {
            throw new BadRequestException("validation.match.corners.invalid_state", new Object[]{status},
                    "Corners can only be confirmed while the match is in AWAITING_CORNERS state.");
        }

        if (corners == null || corners.size() != 4) {
            throw new BadRequestException("validation.match.corners.invalid_count", new Object[0],
                    "Exactly four corners are required.");
        }

        String cornersJson;
        try {
            cornersJson = objectMapper.writeValueAsString(corners);
        } catch (com.fasterxml.jackson.core.JsonProcessingException ex) {
            throw new BadRequestException("validation.match.corners.invalid", new Object[0],
                    "Corners could not be serialized.");
        }

        List<Goal> confirmedGoals = goals == null ? List.of() : goals;
        if (confirmedGoals.size() > MAX_GOALS || !confirmedGoals.stream().allMatch(g -> g != null && g.isComplete())) {
            throw new BadRequestException("validation.match.goals.invalid", new Object[0],
                    "At most two goals with four placed corners each are accepted.");
        }
        String goalsJson;
        try {
            goalsJson = objectMapper.writeValueAsString(confirmedGoals);
        } catch (com.fasterxml.jackson.core.JsonProcessingException ex) {
            throw new BadRequestException("validation.match.goals.invalid", new Object[0],
                    "Goals could not be serialized.");
        }

        if (colors == null) {
            throw new BadRequestException("validation.match.color.required", new Object[0], "Match shirt color is required.");
        }
        // Validate all three before touching the entity, so a bad value changes nothing.
        String homeColor = normalizeRequiredColor(colors.home());
        String awayColor = normalizeRequiredColor(colors.away());
        String refereeColor = normalizeRequiredColor(colors.referee());
        match.setHomeTeamColor(homeColor);
        match.setAwayTeamColor(awayColor);
        match.setRefereeColor(refereeColor);

        match.setFieldCornersJson(cornersJson);
        match.setGoalsJson(goalsJson);
        match.setGoalDetectionStatus("CONFIRMED");
        match.setOverallStatus("PROCESSING");
        matchRepository.save(match);
        log.info("Match {} corners and {} goal(s) confirmed by user {}; transitioning to PROCESSING", matchId,
                confirmedGoals.size(), actor != null ? actor.getId() : null);
        return new CornerConfirmResult(match, true);
    }

    private static boolean isAlreadyPastCornerConfirmation(String status) {
        return "PROCESSING".equals(status) || "READY".equals(status) || "COMPLETED".equals(status);
    }

    @Transactional
    public void revertToAwaitingCorners(UUID matchId) {
        Match match = matchRepository.findById(matchId)
            .orElseThrow(() -> new NotFoundException("error.match.not_found", new Object[]{matchId}, "Match not found: " + matchId));
        if ("PROCESSING".equals(match.getOverallStatus())) {
            match.setOverallStatus("AWAITING_CORNERS");
            matchRepository.save(match);
            log.warn("Match {} reverted to AWAITING_CORNERS after processing dispatch failure", matchId);
        }
    }

    @Transactional(readOnly = true)
    public MatchResponse getMatchDetails(UUID matchId, User actor) {
        log.debug("Fetching match details for ID: {}", matchId);
        Match match = matchRepository.findById(matchId)
            .orElseThrow(() -> new NotFoundException("error.match.not_found", new Object[]{matchId}, "Match not found: " + matchId));
        userAccessService.requireMatchAccess(actor, matchId);
        return toResponse(match);
    }

    @Transactional(readOnly = true)
    public PageResponse<MatchResponse> getAllMatches(User actor, UserRole view, List<UUID> requestedTeamIds, Integer page, Integer size) {
        int resolvedPage = PageQuery.page(page);
        int resolvedSize = PageQuery.size(size);
        if (actor == null) {
            return PageQuery.envelope(List.of(), resolvedPage, resolvedSize, 0);
        }

        boolean filtered = requestedTeamIds != null && !requestedTeamIds.isEmpty();
        boolean seeAll = (view == null || view == UserRole.ADMIN) && userAccessService.isAdmin(actor);
        if (seeAll && filtered) {
            Page<Match> result = matchRepository.findPageByTeamIds(Set.copyOf(requestedTeamIds), PageQuery.of(resolvedPage, resolvedSize));
            return matchPage(result, resolvedPage, resolvedSize);
        }
        if (seeAll) {
            Page<Match> result = matchRepository.findPage(PageQuery.of(resolvedPage, resolvedSize));
            return matchPage(result, resolvedPage, resolvedSize);
        }

        if (view == UserRole.PARENT && !filtered) {
            return PageQuery.envelope(List.of(), resolvedPage, resolvedSize, 0);
        }

        Set<UUID> accessible = view == null
                ? userAccessService.getAccessibleTeamIds(actor)
                : userAccessService.getAccessibleTeamIds(actor, view);
        if (accessible == null) {
            accessible = Set.of();
        }
        Set<UUID> teamIds = !filtered
                ? accessible
                : requestedTeamIds.stream().filter(accessible::contains).collect(Collectors.toCollection(LinkedHashSet::new));
        // A list asked for some teams holds only their matches, not the own uploads without a team.
        boolean includeOwnUploads = !filtered && view != UserRole.PARENT && actor.getId() != null;
        PageableQuery query = new PageableQuery(teamIds, includeOwnUploads, actor.getId(), resolvedPage, resolvedSize);
        Page<Match> result = query.load(matchRepository);
        return matchPage(result, resolvedPage, resolvedSize);
    }

    private PageResponse<MatchResponse> matchPage(Page<Match> result, int page, int size) {
        List<Match> matches = result == null ? List.of() : result.getContent();
        log.info("Found {} matches", result == null ? 0 : result.getTotalElements());
        return PageQuery.envelope(matches.stream().map(this::toResponse).toList(), page, size,
                result == null ? 0 : result.getTotalElements());
    }

    private record PageableQuery(Set<UUID> teamIds, boolean includeOwnUploads, UUID actorId, int page, int size) {
        private Page<Match> load(MatchRepository matchRepository) {
            var pageable = PageQuery.of(page, size);
            if (teamIds.isEmpty() && includeOwnUploads) {
                return matchRepository.findPageOfOwnTeamlessUploads(actorId, pageable);
            }
            if (teamIds.isEmpty()) {
                return Page.empty(pageable);
            }
            if (includeOwnUploads) {
                return matchRepository.findPageByTeamIdsOrOwnUpload(teamIds, actorId, pageable);
            }
            return matchRepository.findPageByTeamIds(teamIds, pageable);
        }
    }

    @Transactional
    public MatchResponse updateMatch(UUID matchId, UpdateMatchRequest request, User actor) {
        log.debug("Updating match details for ID: {}", matchId);
        Match match = matchRepository.findById(matchId)
            .orElseThrow(() -> new NotFoundException("error.match.not_found", new Object[]{matchId}, "Match not found: " + matchId));

        userAccessService.requireMatchManageAccess(actor, matchId);
        userAccessService.requireTeamAccessIfPresent(actor, Stream.of(request.homeTeamId(), request.awayTeamId()).toList());
        UUID nextHomeId = request.homeTeamId() != null
                ? request.homeTeamId()
                : (match.getHomeTeam() != null ? match.getHomeTeam().getId() : null);
        UUID nextAwayId = request.awayTeamId() != null
                ? request.awayTeamId()
                : (match.getAwayTeam() != null ? match.getAwayTeam().getId() : null);
        rejectSameTeam(nextHomeId, nextAwayId);

        if (request.homeTeamId() != null) {
            Team team = teamRepository.findById(request.homeTeamId())
                .orElseThrow(() -> new NotFoundException("error.team.not_found", new Object[]{request.homeTeamId()}, "Team not found"));
            match.setHomeTeam(team);
        }
        if (request.awayTeamId() != null) {
            Team team = teamRepository.findById(request.awayTeamId())
                .orElseThrow(() -> new NotFoundException("error.team.not_found", new Object[]{request.awayTeamId()}, "Team not found"));
            match.setAwayTeam(team);
        }

        if (request.matchDate() != null) match.setMatchDate(request.matchDate());
        if (request.homeScore() != null) match.setHomeScore(request.homeScore());
        if (request.awayScore() != null) match.setAwayScore(request.awayScore());

        matchRepository.save(match);
        return toResponse(match);
    }


    @Transactional
public MatchResponse updateTrackingLabelData(UUID matchId, UpdateTrackingLabelDataRequest request, User actor) {
    // 1. Meccs lekérése (hogy tudjuk, melyik fájlról van szó)
    Match match = matchRepository.findById(matchId)
        .orElseThrow(() -> new NotFoundException("error.match.not_found", new Object[]{matchId}, "Match not found: " + matchId));

    userAccessService.requireMatchManageAccess(actor, matchId);

    JsonNode labelData = request != null ? request.labelData() : null;
    if (labelData == null || !labelData.isArray()) {
        throw new BadRequestException("validation.match.labelData.required", new Object[0], "labelData must be a JSON array.");
    }

    ParsedObjectLocation location = resolveTrackingLocation(matchId, match.getTrackingDataUrl());
    if (location == null) {
        throw new NotFoundException("error.match.tracking_not_found", new Object[]{matchId}, "Tracking data location not found for match: " + matchId);
    }

        // Beolvassuk a 200.000 sort, kicseréljük a címkéket, és visszatöltjük (streaming módon)
        patchLabelData(location.bucket(), location.key(), labelData);

    auditEventService.record(
            "TRACKING_LABEL_DATA_UPDATED",
            actor != null ? actor.getId() : null,
            "MATCH",
            matchId.toString(),
            "trackingBucket=" + location.bucket() + ", trackingKey=" + location.key()
    );
    
    return toResponse(match);
}

    @Transactional
    public void deleteMatch(UUID matchId, User actor) {
        log.debug("Attempting to delete match with ID: {}", matchId);
        Match match = matchRepository.findById(matchId)
                .orElseThrow(() -> new NotFoundException("error.match.not_found", new Object[]{matchId}, "Match not found: " + matchId));

        userAccessService.requireMatchManageAccess(actor, matchId);

        // Előbb a kapcsolt clip rekordokat és a csapat-független meccsre mutató rekordokat töröljük,
        // majd a MinIO objektumokat takarítjuk el a megmaradt metaadatok alapján.
        List<Clip> clips = clipRepository.findAllByMatch_IdIn(List.of(matchId));

        clipRepository.deleteAllByMatch_IdIn(List.of(matchId));
        matchSquadMemberRepository.deleteAllByMatch_Id(matchId);
        matchRepository.delete(match);
        matchRepository.flush();

        minioObjectCleanupService.deleteMatchArtifacts(match, clips);
        auditEventService.record(
            "MATCH_DELETED",
            actor != null ? actor.getId() : null,
            "MATCH",
            matchId.toString(),
            "clipIds=" + formatUuidList(clips.stream().map(Clip::getId).toList())
        );
        log.info("Match successfully deleted: matchId={}, originalFileName={}, clipsDeleted={}",
                matchId,
                match.getOriginalFileName(),
                clips.size());
    }



    private String extractAllowedVideoExtension(String originalFilename) {
        int dot = originalFilename.lastIndexOf('.');
        if (dot <= 0 || dot == originalFilename.length() - 1) {
            throw new BadRequestException(
                    "validation.match.originalFilename.extension",
                    new Object[0],
                    "Video filename must have an allowed extension (.mp4, .mov, .mkv, .webm, .avi).");
        }
        String extension = originalFilename.substring(dot).toLowerCase(Locale.ROOT);
        if (extension.indexOf('/') >= 0 || extension.indexOf('\\') >= 0
                || !ALLOWED_VIDEO_EXTENSIONS.contains(extension)) {
            throw new BadRequestException(
                    "validation.match.originalFilename.extension",
                    new Object[]{extension},
                    "Video filename must have an allowed extension (.mp4, .mov, .mkv, .webm, .avi).");
        }
        return extension;
    }

    private String formatUuidList(List<UUID> ids) {
        if (ids == null || ids.isEmpty()) {
            return "[]";
        }

        return ids.stream()
                .map(UUID::toString)
                .collect(Collectors.joining(", ", "[", "]"));
    }

    private ParsedObjectLocation resolveTrackingLocation(UUID matchId, String trackingDataUrl) {
        ParsedObjectLocation location = parseObjectLocation(trackingDataUrl);
        if (location != null) {
            return location;
        }

        if (matchId == null) {
            return null;
        }

        return new ParsedObjectLocation(trackingDataBucket, matchId + ".json");
    }

    private ObjectNode readTrackingPayload(String bucket, String key) {
        try (ResponseInputStream<GetObjectResponse> stream = s3Client.getObject(GetObjectRequest.builder()
                .bucket(bucket)
                .key(key)
                .build())) {
            JsonNode root = objectMapper.readTree(stream);
            if (!(root instanceof ObjectNode objectNode)) {
                throw new BadRequestException("validation.match.tracking.invalid_format", new Object[0], "Tracking payload must be a JSON object.");
            }
            return objectNode;
        } catch (NoSuchKeyException ex) {
            throw new NotFoundException("error.match.tracking_not_found", new Object[]{key}, "Could not load tracking payload: " + bucket + "/" + key);
        } catch (java.io.IOException ex) {
            throw new BadRequestException("validation.match.tracking.invalid_format", new Object[0], "Tracking payload is not valid JSON.");
        } catch (Exception ex) {
            throw new ExternalServiceException("Could not load tracking payload from storage.", ex);
        }
    }

    private void writeTrackingPayload(String bucket, String key, ObjectNode payload) {
        try {
            PutObjectRequest putRequest = PutObjectRequest.builder()
                    .bucket(bucket)
                    .key(key)
                    .contentType("application/json")
                    .build();
            s3Client.putObject(putRequest, software.amazon.awssdk.core.sync.RequestBody.fromString(objectMapper.writeValueAsString(payload)));
        } catch (Exception ex) {
            throw new ExternalServiceException("Could not save tracking payload.", ex);
        }
    }

    // Streaming patch: read JSON from S3, copy fields except labelData, append new labelData and upload
    private void patchLabelData(String bucket, String key, JsonNode newLabelData) {
        try (ResponseInputStream<GetObjectResponse> stream = s3Client.getObject(
                GetObjectRequest.builder().bucket(bucket).key(key).build())) {

            ByteArrayOutputStream out = new ByteArrayOutputStream();

            try (JsonParser parser = objectMapper.getFactory().createParser(stream);
                 JsonGenerator generator = objectMapper.getFactory().createGenerator(out)) {

                // Gyökér objektum nyitása
                if (parser.nextToken() != JsonToken.START_OBJECT) {
                    throw new BadRequestException("validation.match.tracking.invalid_format",
                            new Object[0], "Tracking payload must be a JSON object.");
                }
                generator.writeStartObject();

                // Mezők másolása, labelData kihagyásával
                while (parser.nextToken() != JsonToken.END_OBJECT) {
                    String fieldName = parser.currentName();
                    parser.nextToken(); // move to value

                    if ("labelData".equals(fieldName)) {
                        parser.skipChildren(); // kihagyjuk a régit
                    } else {
                        generator.writeFieldName(fieldName);
                        generator.copyCurrentStructure(parser);
                    }
                }

                // Új labelData hozzáfűzése
                generator.writeFieldName("labelData");
                generator.writeTree(newLabelData);

                generator.writeEndObject();
            }

            // Visszaírás S3-ba
            byte[] result = out.toByteArray();
            s3Client.putObject(
                    PutObjectRequest.builder()
                            .bucket(bucket)
                            .key(key)
                            .contentType("application/json")
                            .contentLength((long) result.length)
                            .build(),
                    software.amazon.awssdk.core.sync.RequestBody.fromBytes(result));

        } catch (NoSuchKeyException ex) {
            throw new NotFoundException("error.match.tracking_not_found",
                    new Object[]{key}, "Could not load tracking payload: " + bucket + "/" + key);
        } catch (IOException ex) {
            throw new BadRequestException("validation.match.tracking.invalid_format",
                    new Object[0], "Tracking payload is not valid JSON.");
        } catch (Exception ex) {
            throw new ExternalServiceException("Could not patch tracking payload.", ex);
        }
    }

    private String toPresignedTrackingUrl(String trackingDataUrl) {
        ParsedObjectLocation location = parseObjectLocation(trackingDataUrl);
        if (location == null) {
            return null;
        }
        try {
            return videoStorageService.generateDownloadUrl(
                    location.bucket(), location.key(), java.time.Duration.ofMinutes(15), "application/json");
        } catch (RuntimeException ex) {
            log.warn("Could not presign tracking URL {}; returning stored URL", trackingDataUrl, ex);
            return trackingDataUrl;
        }
    }

    private ParsedObjectLocation parseObjectLocation(String objectUrl) {
        if (objectUrl == null || objectUrl.isBlank()) {
            return null;
        }

        try {
            java.net.URI uri = java.net.URI.create(objectUrl);
            String path = uri.getPath();
            if (path == null || path.isBlank()) {
                return null;
            }

            String normalizedPath = path.startsWith("/") ? path.substring(1) : path;
            int separatorIndex = normalizedPath.indexOf('/');
            if (separatorIndex <= 0 || separatorIndex >= normalizedPath.length() - 1) {
                return null;
            }

            String bucket = normalizedPath.substring(0, separatorIndex);
            String key = normalizedPath.substring(separatorIndex + 1);
            // The URL comes from a worker message. Only its key is used, and only inside the tracking
            // bucket: a forged URL must not make us presign or overwrite an object in another bucket.
            if (!bucket.equals(trackingDataBucket) || key.contains("..")) {
                log.warn("Ignoring tracking URL outside the {} bucket: {}", trackingDataBucket, objectUrl);
                return null;
            }
            return new ParsedObjectLocation(bucket, key);
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    private MatchResponse toResponse(Match match) {
        UUID homeTeamId     = match.getHomeTeam() != null ? match.getHomeTeam().getId()   : null;
        String homeTeamName = match.getHomeTeam() != null ? match.getHomeTeam().getName() : null;
        UUID awayTeamId     = match.getAwayTeam() != null ? match.getAwayTeam().getId()   : null;
        String awayTeamName = match.getAwayTeam() != null ? match.getAwayTeam().getName() : match.getAwayTeamName();

        List<Corner> fieldCorners = parseCorners(match.getFieldCornersJson());

        return new MatchResponse(
                match.getId(),
                homeTeamId,     homeTeamName,
                awayTeamId,     awayTeamName,
                match.getHomeTeamColor(),
                match.getAwayTeamColor(),
                match.getRefereeColor(),
                match.getMatchDate(),
                match.getHomeScore(),
                match.getAwayScore(),
                match.getOriginalFileName(),
                // Both buckets are private: the browser gets a tokened playlist URL and a presigned image URL.
                matchMediaUrls.playlistUrl(match.getId(), match.getHlsManifestUrl()),
                toPresignedTrackingUrl(match.getTrackingDataUrl()),
                matchMediaUrls.fieldImageUrl(match.getDefishedImageUrl()),
                fieldCorners,
                match.getFieldDetectionStatus(),
                match.getGoalDetectionStatus(),
                parseGoals(match.getGoalsJson()),
                match.getOverallStatus(),
                match.getMlStatus(),
                match.getEncodingStatus(),
                match.getCreatedAt(),
                match.effectivePitchType(),
                match.effectiveVenueType(),
                match.effectivePitchType().lengthInMeters(),
                match.effectivePitchType().widthInMeters(),
                match.effectiveLensCorrection().getLensCameraName(),
                match.effectiveLensCorrection().getLensModel() != LensModelType.NONE
        );
    }

    private List<Corner> parseCorners(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readValue(json,
                    objectMapper.getTypeFactory().constructCollectionType(List.class, Corner.class));
        } catch (IOException ex) {
            log.warn("Failed to parse stored field corners JSON: {}", ex.getMessage());
            return null;
        }
    }

    /** The stored goals, or null when none were ever stored (the response then omits the list). */
    public List<Goal> parseGoals(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readValue(json,
                    objectMapper.getTypeFactory().constructCollectionType(List.class, Goal.class));
        } catch (IOException ex) {
            log.warn("Failed to parse stored goals JSON: {}", ex.getMessage());
            return null;
        }
    }

    private record ParsedObjectLocation(String bucket, String key) {}

    private String normalizeRequiredColor(String value) {
        if (value == null) {
            throw new BadRequestException("validation.match.color.required", new Object[0], "Match shirt color is required.");
        }

        String normalized = value.trim();
        if (normalized.isEmpty()) {
            throw new BadRequestException("validation.match.color.required", new Object[0], "Match shirt color is required.");
        }

        return normalized;
    }

    private String normalizeOptionalColor(String value) {
        if (value == null) {
            return null;
        }

        String normalized = value.trim();
        return normalized.isEmpty() ? null : normalized;
    }

    private static final Pattern HEX_COLOR = Pattern.compile("^#[0-9a-fA-F]{6}$");

    /** A pitch has two goals; the goal worker is also asked for at most two. */
    private static final int MAX_GOALS = 2;

    /**
     * Stores the worker's suggested colors, but only into colors that are still blank (an
     * explicitly provided color is never overwritten by a suggestion) and only if the value is
     * a well-formed #rrggbb. A malformed suggestion is ignored; the user then picks the color.
     */
    private void applySuggestedColors(Match match, JerseyColors suggested) {
        if (suggested == null) {
            return;
        }
        if (match.getHomeTeamColor() == null) {
            match.setHomeTeamColor(validSuggestedColor(suggested.home()));
        }
        if (match.getAwayTeamColor() == null) {
            match.setAwayTeamColor(validSuggestedColor(suggested.away()));
        }
        if (match.getRefereeColor() == null) {
            match.setRefereeColor(validSuggestedColor(suggested.referee()));
        }
    }

    private String validSuggestedColor(String value) {
        if (value == null || !HEX_COLOR.matcher(value).matches()) {
            return null;
        }
        return value.toLowerCase(Locale.ROOT);
    }

    private String normalizeOptionalTeamName(String value) {
        if (value == null) {
            return null;
        }

        String normalized = value.trim();
        return normalized.isEmpty() ? null : normalized;
    }
}