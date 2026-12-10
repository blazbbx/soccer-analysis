package com.example.footballanalysis.service;

import com.example.footballanalysis.model.db.user.User;
import com.example.footballanalysis.model.db.user.UserRole;

import ch.qos.logback.classic.Level;
import com.example.footballanalysis.config.RabbitMQConfig;
import com.example.footballanalysis.dto.FieldDetectionStartMessage;
import com.example.footballanalysis.dto.GoalDetectionStartMessage;
import com.example.footballanalysis.dto.LensCorrectionPayload;
import com.example.footballanalysis.exception.ExternalServiceException;
import com.example.footballanalysis.dto.VideoProcessingStartMessage;
import com.example.footballanalysis.model.Corner;
import com.example.footballanalysis.model.db.LensCorrectionSettings;
import com.example.footballanalysis.model.db.LensModelType;
import com.example.footballanalysis.model.db.Match;
import com.example.footballanalysis.testsupport.LogCaptureSession;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Webhook flow now triggers only the field-detection worker. The encoder and ML workers
 * are dispatched separately by the confirm-corners endpoint (covered by other tests).
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("MatchIngestionOrchestrator log tesztek")
class MatchIngestionOrchestratorLoggingTest {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    @Mock
    private RabbitTemplate rabbitTemplate;

    @Mock
    private MatchService matchService;

    @Mock
    private S3PresignerService presignerService;

    private MatchIngestionOrchestrator newOrchestrator() {
        MatchIngestionOrchestrator orchestrator = new MatchIngestionOrchestrator(rabbitTemplate, matchService, presignerService);
        ReflectionTestUtils.setField(orchestrator, "rawVideoBucket", "raw-videos");
        return orchestrator;
    }

    @Test
    void testEvent_logsDebugAndSkipsPublishing() throws Exception {
        MatchIngestionOrchestrator orchestrator = newOrchestrator();
        JsonNode payload = OBJECT_MAPPER.readTree("""
                {"EventName":"s3:TestEvent"}
                """);

        try (LogCaptureSession logs = LogCaptureSession.capture(MatchIngestionOrchestrator.class, Level.DEBUG)) {
            orchestrator.triggerProcessingPipeline(payload);

            assertThat(logs.events())
                    .anySatisfy(event -> {
                        assertThat(event.getLevel()).isEqualTo(Level.DEBUG);
                        assertThat(event.getFormattedMessage()).isEqualTo("Received MinIO setup test event");
                    });
        }

        verifyNoInteractions(rabbitTemplate, matchService, presignerService);
    }

    @Test
    void webhookPayload_publishesOnlyFieldAndGoalDetectionRequests() throws Exception {
        MatchIngestionOrchestrator orchestrator = newOrchestrator();
        JsonNode payload = OBJECT_MAPPER.readTree("""
                {
                  "Records": [
                    {
                      "s3": {
                        "bucket": { "name": "raw-videos" },
                        "object": { "key": "video%20file.mp4" }
                      }
                    }
                  ]
                }
                """);

        UUID matchId = UUID.randomUUID();
        Match match = new Match();
        match.setId(matchId);
        match.setSavedMinioFileName("video file.mp4");
        match.setLensCorrection(new LensCorrectionSettings(LensModelType.RADIAL, "[0.1, -0.02]", 0.9, "GoPro"));
        LensCorrectionPayload lens = new LensCorrectionPayload("RADIAL", List.of(0.1, -0.02), 0.9);

        when(matchService.markMatchAsPreprocessing("video file.mp4"))
                .thenReturn(new MatchService.PreprocessResult(match, true));
        when(presignerService.generateInternalRawVideoDownloadUrl(eq("video file.mp4"), any(Duration.class)))
                .thenReturn("http://minio:9000/raw-videos/video%20file.mp4?sig=fake");

        try (LogCaptureSession logs = LogCaptureSession.capture(MatchIngestionOrchestrator.class, Level.DEBUG)) {
            orchestrator.triggerProcessingPipeline(payload);

            assertThat(logs.events())
                    .anySatisfy(event -> {
                        assertThat(event.getLevel()).isEqualTo(Level.DEBUG);
                        assertThat(event.getFormattedMessage()).isEqualTo("MinIO webhook triggered for file video file.mp4 in bucket raw-videos");
                    });
        }

        verify(matchService).markMatchAsPreprocessing("video file.mp4");
        verify(rabbitTemplate).convertAndSend(
                eq(RabbitMQConfig.EXCHANGE_NAME),
                eq(RabbitMQConfig.FIELD_DETECTION_ROUTING_KEY),
                eq(new FieldDetectionStartMessage(
                        matchId.toString(), "http://minio:9000/raw-videos/video%20file.mp4?sig=fake", lens)));
        // The goal detection runs in parallel with the field detection, on the same video URL and lens.
        verify(rabbitTemplate).convertAndSend(
                eq(RabbitMQConfig.EXCHANGE_NAME),
                eq(RabbitMQConfig.GOAL_DETECTION_ROUTING_KEY),
                eq(new GoalDetectionStartMessage(
                        matchId.toString(), "http://minio:9000/raw-videos/video%20file.mp4?sig=fake", lens)));
        // The ML and encoder queues are NOT published from the webhook anymore.
        verify(rabbitTemplate, org.mockito.Mockito.never()).convertAndSend(
                eq(RabbitMQConfig.EXCHANGE_NAME),
                eq(RabbitMQConfig.ENCODER_ROUTING_KEY),
                any(Object.class));
        verify(rabbitTemplate, org.mockito.Mockito.never()).convertAndSend(
                eq(RabbitMQConfig.EXCHANGE_NAME),
                eq(RabbitMQConfig.ML_ROUTING_KEY),
                any(Object.class));
    }

    @Test
    void goalDetectionRequestFailure_doesNotFailTheUpload_butMarksGoalDetectionFailed() throws Exception {
        MatchIngestionOrchestrator orchestrator = newOrchestrator();
        JsonNode payload = OBJECT_MAPPER.readTree("""
                { "Records": [ { "s3": { "bucket": { "name": "raw-videos" },
                                         "object": { "key": "video%20file.mp4" } } } ] }
                """);

        UUID matchId = UUID.randomUUID();
        Match match = new Match();
        match.setId(matchId);
        match.setSavedMinioFileName("video file.mp4");

        when(matchService.markMatchAsPreprocessing("video file.mp4"))
                .thenReturn(new MatchService.PreprocessResult(match, true));
        when(presignerService.generateInternalRawVideoDownloadUrl(eq("video file.mp4"), any(Duration.class)))
                .thenReturn("http://minio:9000/raw-videos/video%20file.mp4?sig=fake");
        // The first publish (field detection) succeeds, the second (goal detection) fails.
        doNothing().doThrow(new AmqpException("boom"))
                .when(rabbitTemplate)
                .convertAndSend(eq(RabbitMQConfig.EXCHANGE_NAME), anyString(), any(Object.class));

        orchestrator.triggerProcessingPipeline(payload); // must not throw

        // The field detection request still went out, and the UI is told not to wait for the goals.
        verify(rabbitTemplate).convertAndSend(
                eq(RabbitMQConfig.EXCHANGE_NAME),
                eq(RabbitMQConfig.FIELD_DETECTION_ROUTING_KEY),
                any(FieldDetectionStartMessage.class));
        verify(matchService).markGoalDetectionFailed(eq(matchId), any(String.class));
    }

    @Test
    void amqpFailure_throwsExternalServiceException() throws Exception {
        MatchIngestionOrchestrator orchestrator = newOrchestrator();
        JsonNode payload = OBJECT_MAPPER.readTree("""
                {
                  "Records": [
                    {
                      "s3": {
                        "bucket": { "name": "raw-videos" },
                        "object": { "key": "video%20file.mp4" }
                      }
                    }
                  ]
                }
                """);

        UUID matchId = UUID.randomUUID();
        Match match = new Match();
        match.setId(matchId);
        match.setSavedMinioFileName("video file.mp4");

        when(matchService.markMatchAsPreprocessing("video file.mp4"))
                .thenReturn(new MatchService.PreprocessResult(match, true));
        when(presignerService.generateInternalRawVideoDownloadUrl(eq("video file.mp4"), any(Duration.class)))
                .thenReturn("http://minio:9000/raw-videos/video%20file.mp4?sig=fake");
        doThrow(new AmqpException("boom"))
                .when(rabbitTemplate)
                .convertAndSend(eq(RabbitMQConfig.EXCHANGE_NAME), eq(RabbitMQConfig.FIELD_DETECTION_ROUTING_KEY), any(FieldDetectionStartMessage.class));

        try (LogCaptureSession logs = LogCaptureSession.capture(MatchIngestionOrchestrator.class, Level.DEBUG)) {
            assertThatThrownBy(() -> orchestrator.triggerProcessingPipeline(payload))
                    .isInstanceOf(ExternalServiceException.class)
                    .hasMessage("Failed to send the field-detection message.");

            assertThat(logs.events())
                    .anySatisfy(event -> {
                        assertThat(event.getLevel()).isEqualTo(Level.DEBUG);
                        assertThat(event.getFormattedMessage()).isEqualTo("MinIO webhook triggered for file video file.mp4 in bucket raw-videos");
                    });
        }
    }

    @Test
    void confirmCorners_revertsStatusWhenPublishFails() {
        MatchIngestionOrchestrator orchestrator = newOrchestrator();
        UUID matchId = UUID.randomUUID();
        Match match = new Match();
        match.setId(matchId);
        match.setSavedMinioFileName("clip.mp4");
        User actor = TestHats.user(UserRole.COACH);
        actor.setId(UUID.randomUUID());
        List<Corner> corners = List.of();

        when(matchService.confirmCornersAndStartProcessing(matchId, corners, null, null, actor))
                .thenReturn(new MatchService.CornerConfirmResult(match, true));
        doThrow(new AmqpException("broker down"))
                .when(rabbitTemplate)
                .convertAndSend(eq(RabbitMQConfig.EXCHANGE_NAME), eq(RabbitMQConfig.ENCODER_ROUTING_KEY), any(VideoProcessingStartMessage.class));

        assertThatThrownBy(() -> orchestrator.confirmCornersAndDispatch(matchId, corners, null, null, actor))
                .isInstanceOf(ExternalServiceException.class)
                .hasMessage("Failed to send the processing message to worker services.");

        verify(matchService).revertToAwaitingCorners(matchId);
    }

    @Test
    void confirmCorners_skipsDispatchWhenAlreadyConfirmed() {
        MatchIngestionOrchestrator orchestrator = newOrchestrator();
        UUID matchId = UUID.randomUUID();
        Match match = new Match();
        match.setId(matchId);
        match.setOverallStatus("PROCESSING");
        User actor = TestHats.user(UserRole.COACH);
        actor.setId(UUID.randomUUID());
        List<Corner> corners = List.of();

        when(matchService.confirmCornersAndStartProcessing(matchId, corners, null, null, actor))
                .thenReturn(new MatchService.CornerConfirmResult(match, false));

        Match returned = orchestrator.confirmCornersAndDispatch(matchId, corners, null, null, actor);

        assertThat(returned).isSameAs(match);
        verifyNoInteractions(rabbitTemplate);
        verify(matchService, never()).revertToAwaitingCorners(any());
    }

    @Test
    void webhookPayload_skipsDispatchWhenMatchAlreadyProcessed() throws Exception {
        MatchIngestionOrchestrator orchestrator = newOrchestrator();
        JsonNode payload = OBJECT_MAPPER.readTree("""
                {
                  "Records": [
                    {
                      "s3": {
                        "bucket": { "name": "raw-videos" },
                        "object": { "key": "video%20file.mp4" }
                      }
                    }
                  ]
                }
                """);

        UUID matchId = UUID.randomUUID();
        Match match = new Match();
        match.setId(matchId);
        match.setOverallStatus("COMPLETED");
        when(matchService.markMatchAsPreprocessing("video file.mp4"))
                .thenReturn(new MatchService.PreprocessResult(match, false));

        orchestrator.triggerProcessingPipeline(payload);

        verify(rabbitTemplate, never()).convertAndSend(any(), any(), any(Object.class));
        verifyNoInteractions(presignerService);
    }

    @Test
    void confirmCorners_doesNotRevertWhenEncoderAlreadyPublished() {
        MatchIngestionOrchestrator orchestrator = newOrchestrator();
        UUID matchId = UUID.randomUUID();
        Match match = new Match();
        match.setId(matchId);
        match.setSavedMinioFileName("clip.mp4");
        User actor = TestHats.user(UserRole.COACH);
        actor.setId(UUID.randomUUID());
        List<Corner> corners = List.of();

        when(matchService.confirmCornersAndStartProcessing(matchId, corners, null, null, actor))
                .thenReturn(new MatchService.CornerConfirmResult(match, true));
        org.mockito.Mockito.doNothing()
                .when(rabbitTemplate)
                .convertAndSend(eq(RabbitMQConfig.EXCHANGE_NAME), eq(RabbitMQConfig.ENCODER_ROUTING_KEY), any(VideoProcessingStartMessage.class));
        doThrow(new AmqpException("broker down"))
                .when(rabbitTemplate)
                .convertAndSend(eq(RabbitMQConfig.EXCHANGE_NAME), eq(RabbitMQConfig.ML_ROUTING_KEY), any(VideoProcessingStartMessage.class));

        assertThatThrownBy(() -> orchestrator.confirmCornersAndDispatch(matchId, corners, null, null, actor))
                .isInstanceOf(com.example.footballanalysis.exception.PartialWorkerDispatchException.class);

        verify(matchService, never()).revertToAwaitingCorners(matchId);
    }
}
