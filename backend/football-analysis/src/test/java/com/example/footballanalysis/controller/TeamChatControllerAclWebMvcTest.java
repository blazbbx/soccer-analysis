package com.example.footballanalysis.controller;

import com.example.footballanalysis.exception.CapacityExceededException;
import com.example.footballanalysis.exception.TooManyRequestsException;
import com.example.footballanalysis.service.TestHats;

import com.example.footballanalysis.model.db.user.User;

import com.example.footballanalysis.config.SecurityConfig;
import com.example.footballanalysis.exception.BadRequestException;
import com.example.footballanalysis.exception.ForbiddenException;
import com.example.footballanalysis.model.db.user.UserRole;
import com.example.footballanalysis.model.responses.ChatMessageResponse;
import com.example.footballanalysis.model.responses.ChatSharedClipResponse;
import com.example.footballanalysis.model.responses.ChatClipSummary;
import com.example.footballanalysis.service.ChatService;
import com.example.footballanalysis.service.SseNotificationService;
import com.example.footballanalysis.service.UserAccessService;
import com.example.footballanalysis.service.UserRoleSyncService;
import com.example.footballanalysis.util.KeycloakRoleConverter;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.web.servlet.LocaleResolver;
import org.springframework.web.servlet.i18n.FixedLocaleResolver;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = TeamChatController.class)
@Import({SecurityConfig.class, KeycloakRoleConverter.class, TeamChatControllerAclWebMvcTest.MockConfig.class})
@DisplayName("TeamChatController ACL (security filters on)")
class TeamChatControllerAclWebMvcTest {

    @TestConfiguration
    static class MockConfig {
        @Bean ChatService chatService() { return Mockito.mock(ChatService.class); }
        @Bean SseNotificationService sseNotificationService() { return Mockito.mock(SseNotificationService.class); }
        @Bean UserAccessService userAccessService() { return Mockito.mock(UserAccessService.class); }
        @Bean UserRoleSyncService userRoleSyncService() {
            UserRoleSyncService mock = Mockito.mock(UserRoleSyncService.class);
            given(mock.localUserExists(any())).willReturn(true);
            return mock;
        }
        @Bean LocaleResolver localeResolver() { return new FixedLocaleResolver(Locale.ENGLISH); }
    }

    @BeforeAll
    static void forceEnglishLocale() {
        Locale.setDefault(Locale.ENGLISH);
    }

    @Autowired MockMvc mockMvc;
    @Autowired ChatService chatService;
    @Autowired SseNotificationService sseNotificationService;
    @Autowired UserAccessService userAccessService;

    @Test
    void getHistory_unauthenticated_returns401() throws Exception {
        mockMvc.perform(get("/api/teams/{id}/chat", UUID.randomUUID()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void sendMessage_emptyContentRejectedByService_returns400() throws Exception {
        UUID teamId = UUID.randomUUID();
        User coach = coach();
        given(userAccessService.resolveCurrentUser(any())).willReturn(coach);
        given(chatService.sendMessage(eq(teamId), eq(coach), any()))
                .willThrow(new BadRequestException("validation.message.content.required", new Object[0], "empty"));

        mockMvc.perform(post("/api/teams/{id}/chat", teamId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"  \"}")
                        .with(roleJwt("coach")))
                .andExpect(status().isBadRequest());
    }

    @Test
    void sendMessage_tooLongContent_returns400() throws Exception {
        mockMvc.perform(post("/api/teams/{id}/chat", UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"" + "x".repeat(5001) + "\"}")
                        .with(roleJwt("coach")))
                .andExpect(status().isBadRequest());
    }

    @Test
    void sendMessage_clipNotOfTeam_returns403() throws Exception {
        UUID teamId = UUID.randomUUID();
        User coach = coach();
        given(userAccessService.resolveCurrentUser(any())).willReturn(coach);
        given(chatService.sendMessage(eq(teamId), eq(coach), any()))
                .willThrow(new ForbiddenException("error.chat.clip_not_in_team", new Object[0], "foreign clip"));

        mockMvc.perform(post("/api/teams/{id}/chat", teamId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"\",\"clipId\":\"" + UUID.randomUUID() + "\"}")
                        .with(roleJwt("coach")))
                .andExpect(status().isForbidden());
    }

    @Test
    void getSharedClips_player_returns200() throws Exception {
        UUID teamId = UUID.randomUUID();
        User player = coach();
        TestHats.grant(player, UserRole.PLAYER);
        UUID clipId = UUID.randomUUID();
        given(userAccessService.resolveCurrentUser(any())).willReturn(player);
        given(chatService.getSharedClips(teamId, player)).willReturn(List.of(new ChatSharedClipResponse(
                UUID.randomUUID(), LocalDateTime.of(2026, 1, 1, 12, 0), "Coach C",
                new ChatClipSummary(clipId, "Goal", UUID.randomUUID(), "A vs B"))));

        mockMvc.perform(get("/api/teams/{id}/chat/clips", teamId).with(roleJwt("player")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].clip.id").value(clipId.toString()));
    }

    @Test
    void sendMessage_coach_returns200() throws Exception {
        UUID teamId = UUID.randomUUID();
        UUID messageId = UUID.randomUUID();
        User coach = coach();
        given(userAccessService.resolveCurrentUser(any())).willReturn(coach);
        given(chatService.sendMessage(eq(teamId), eq(coach), any()))
                .willReturn(new ChatMessageResponse(messageId, teamId, coach.getId(), "C", "C", "Coach", "hello",
                        LocalDateTime.of(2026, 1, 1, 12, 0), null, null, "TEXT", null));

        mockMvc.perform(post("/api/teams/{id}/chat", teamId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"hello\"}")
                        .with(roleJwt("coach")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").value("hello"));
    }

    @Test
    void getHistory_forbiddenByService_returns403() throws Exception {
        UUID teamId = UUID.randomUUID();
        User coach = coach();
        given(userAccessService.resolveCurrentUser(any())).willReturn(coach);
        given(chatService.getHistory(eq(teamId), eq(coach), any(), any(), any(), any(), any()))
                .willThrow(new ForbiddenException("error.auth.forbidden", new Object[0], "denied"));

        mockMvc.perform(get("/api/teams/{id}/chat", teamId).with(roleJwt("coach")))
                .andExpect(status().isForbidden());
    }

    @Test
    void chat_fanOnly_returns403() throws Exception {
        UUID teamId = UUID.randomUUID();
        // Fans do not see the team chat: the route rule refuses them before the service.
        mockMvc.perform(get("/api/teams/{id}/chat", teamId).with(roleJwt("fan")))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/teams/{id}/chat/subscribe", teamId).with(roleJwt("fan")))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/teams/{id}/chat/clips", teamId).with(roleJwt("fan")))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/teams/{id}/chat", teamId).with(roleJwt("fan"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"hi\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void subscribe_coach_returns200() throws Exception {
        UUID teamId = UUID.randomUUID();
        User coach = coach();
        given(userAccessService.resolveCurrentUser(any())).willReturn(coach);
        given(sseNotificationService.subscribeToTeamChat(eq(coach), eq(teamId), isNull())).willReturn(new SseEmitter());

        mockMvc.perform(get("/api/teams/{id}/chat/subscribe", teamId).with(roleJwt("coach")))
                .andExpect(status().isOk());
        verify(sseNotificationService).subscribeToTeamChat(eq(coach), eq(teamId), isNull());
    }

    /** The tab id goes to the service; a malformed one is dropped, not refused. */
    @Test
    void subscribe_passesTheTabIdAndIgnoresAMalformedOne() throws Exception {
        UUID teamId = UUID.randomUUID();
        UUID tabId = UUID.randomUUID();
        User coach = coach();
        given(userAccessService.resolveCurrentUser(any())).willReturn(coach);
        given(sseNotificationService.subscribeToTeamChat(eq(coach), eq(teamId), any())).willReturn(new SseEmitter());

        mockMvc.perform(get("/api/teams/{id}/chat/subscribe", teamId).param("tab", tabId.toString()).with(roleJwt("coach")))
                .andExpect(status().isOk());
        verify(sseNotificationService).subscribeToTeamChat(coach, teamId, tabId);

        mockMvc.perform(get("/api/teams/{id}/chat/subscribe", teamId).param("tab", "not-a-uuid").with(roleJwt("coach")))
                .andExpect(status().isOk());
        verify(sseNotificationService).subscribeToTeamChat(eq(coach), eq(teamId), isNull());
    }

    /** At the open chat limit the browser's subscribe (Accept: text/event-stream) gets 503, which it retries. */
    @Test
    void subscribe_atTheOpenChatLimit_returns503WithRetryAfter() throws Exception {
        UUID teamId = UUID.randomUUID();
        User coach = coach();
        given(userAccessService.resolveCurrentUser(any())).willReturn(coach);
        given(sseNotificationService.subscribeToTeamChat(eq(coach), eq(teamId), isNull())).willThrow(
                new CapacityExceededException("error.chat.live_full", null, "Too many team chats are open"));

        mockMvc.perform(get("/api/teams/{id}/chat/subscribe", teamId).with(roleJwt("coach"))
                        .accept(MediaType.TEXT_EVENT_STREAM))
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().string("Retry-After", "30"));
    }

    /** Over one user's own chat limit the subscribe gets 429, which the browser retries the same way. */
    @Test
    void subscribe_overTheUsersChatLimit_returns429WithRetryAfter() throws Exception {
        UUID teamId = UUID.randomUUID();
        User coach = coach();
        given(userAccessService.resolveCurrentUser(any())).willReturn(coach);
        given(sseNotificationService.subscribeToTeamChat(eq(coach), eq(teamId), isNull())).willThrow(
                new TooManyRequestsException("error.chat.too_many_per_user", null, "Too many team chats for this user"));

        mockMvc.perform(get("/api/teams/{id}/chat/subscribe", teamId).with(roleJwt("coach"))
                        .accept(MediaType.TEXT_EVENT_STREAM))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "30"));
    }

    private static User coach() {
        User coach = TestHats.user(UserRole.COACH);
        coach.setId(UUID.randomUUID());
        TestHats.grant(coach, UserRole.COACH);
        return coach;
    }

    private static RequestPostProcessor roleJwt(String role) {
        return jwt().jwt(jwt -> jwt
                        .claim("azp", "football-web-client")
                        .claim("email", role + "@test.com")
                        .claim("resource_access", java.util.Map.of(
                                "football-web-client", java.util.Map.of("roles", java.util.List.of(role)))))
                .authorities(new SimpleGrantedAuthority("ROLE_" + role), new SimpleGrantedAuthority("ROLE_" + role.toUpperCase()));
    }
}
