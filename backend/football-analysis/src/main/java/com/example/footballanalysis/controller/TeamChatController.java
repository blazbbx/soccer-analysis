package com.example.footballanalysis.controller;

import com.example.footballanalysis.model.db.user.User;
import com.example.footballanalysis.model.requests.ChatMessageRequest;
import com.example.footballanalysis.model.responses.ChatHistoryResponse;
import com.example.footballanalysis.model.responses.ChatMessageResponse;
import com.example.footballanalysis.model.responses.ChatSharedClipResponse;
import com.example.footballanalysis.service.ChatService;
import com.example.footballanalysis.service.SseNotificationService;
import com.example.footballanalysis.service.UserAccessService;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Tag(name = "Team Chat", description = "Csapat chat API végpontjai")
@RestController
@RequestMapping("/api/teams")
@RequiredArgsConstructor
@Validated
public class TeamChatController {

    private final ChatService chatService;
    private final SseNotificationService sseNotificationService;
    private final UserAccessService userAccessService;

    /**
     * Üzenet küldése az adott csapatnak.
     *
     * @param teamId a csapat azonosítója
     * @param request az üzenet tartalma
     * @param jwt a hitelesítési token az aktuális felhasználó azonosításához
     * @return a küldött üzenet DTO-ja
     */
    @Operation(summary = "Üzenet küldése a csapat chatjéhez")
    @PostMapping(value = "/{teamId}/chat", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<ChatMessageResponse> sendMessage(
            @PathVariable UUID teamId,
            @Valid @RequestBody ChatMessageRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        User sender = userAccessService.resolveCurrentUser(jwt);
        ChatMessageResponse response = chatService.sendMessage(teamId, sender, request);
        return ResponseEntity.ok(response);
    }

    /**
     * Csapat üzenetélőzményeinek lekérése.
     * Első hívásra az utolsó 50 üzenetet adja vissza.
     * Infinite scroll esetén a kliens a nextBeforeCreatedAt és nextBeforeId kurzort küldi vissza.
     * Ha csak az idő érkezik, a régi kliens továbbra is ennél korábbi üzeneteket kap.
     *
     * @param teamId a csapat azonosítója
     * @param beforeCreatedAt kurzor: ennél régebbi üzeneteket kérünk
     * @param beforeId ugyanazon időpillanatnál ennél kisebb üzenetazonosító
     * @param afterCreatedAt kurzor: ennél újabb üzeneteket kérünk (újracsatlakozás utáni pótlás)
     * @param afterId ugyanazon időpillanatnál ennél nagyobb üzenetazonosító (az afterCreatedAt-tel együtt kötelező)
     * @param limit lapméret (1-50)
     * @param jwt a hitelesítési token az aktuális felhasználó azonosításához
     * @return lapozott üzenetlista metaadatokkal
     */
    @Operation(summary = "Csapat üzenetélőzményeinek lekérése")
    @GetMapping(value = "/{teamId}/chat", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<ChatHistoryResponse> getHistory(
            @PathVariable UUID teamId,
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
            LocalDateTime beforeCreatedAt,
            @RequestParam(required = false) UUID beforeId,
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
            LocalDateTime afterCreatedAt,
            @RequestParam(required = false) UUID afterId,
            @RequestParam(defaultValue = "50")
            @Min(1)
            @Max(50)
            Integer limit,
            @AuthenticationPrincipal Jwt jwt
    ) {
        User requester = userAccessService.resolveCurrentUser(jwt);
        ChatHistoryResponse history = chatService.getHistory(
                teamId, requester, beforeCreatedAt, beforeId, afterCreatedAt, afterId, limit);
        return ResponseEntity.ok(history);
    }

    /**
     * A csapat chatjében megosztott klipek: a legutóbbi 50 klipüzenetből klipenként a legfrissebb, legfeljebb 20.
     *
     * @param teamId a csapat azonosítója
     * @param jwt a hitelesítési token az aktuális felhasználó azonosításához
     * @return a megosztott klipek, a legfrissebb elöl
     */
    @Operation(summary = "A csapat chatjében megosztott klipek")
    @GetMapping(value = "/{teamId}/chat/clips", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<List<ChatSharedClipResponse>> getSharedClips(
            @PathVariable UUID teamId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        User requester = userAccessService.resolveCurrentUser(jwt);
        return ResponseEntity.ok(chatService.getSharedClips(teamId, requester));
    }

    /**
     * Team chat SSE subscription endpoint.
     * A kliens ezt az endpoint-et használja az SSE kapcsolat létrehozásához.
     *
     * @param tab a böngészőlap azonosítója (opcionális): ugyanannak a lapnak az új feliratkozása lecseréli a régit
     * @param jwt a hitelesítési token az aktuális felhasználó azonosításához
     * @return az SseEmitter objektum az real-time üzenetek fogadásához
     */
    @Operation(summary = "Team chat SSE kapcsolat létrehozása a megnyitott csapathoz")
    @GetMapping(value = "/{teamId}/chat/subscribe", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter subscribeToTeamChat(
            @PathVariable UUID teamId,
            @RequestParam(name = "tab", required = false) String tab,
            @AuthenticationPrincipal Jwt jwt
    ) {
        User user = userAccessService.resolveCurrentUser(jwt);
        return sseNotificationService.subscribeToTeamChat(user, teamId, parseTab(tab));
    }

    /**
     * The browser tab's id: the same tab's new subscription replaces its old one. A missing or malformed id is not an
     * error, the subscription only goes without replacement, as from an older client.
     */
    private static UUID parseTab(String tab) {
        if (tab == null || tab.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(tab.trim());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

}




