package com.example.footballanalysis.service;

import com.example.footballanalysis.exception.CapacityExceededException;
import com.example.footballanalysis.exception.ForbiddenException;
import com.example.footballanalysis.exception.TooManyRequestsException;
import com.example.footballanalysis.model.db.user.User;
import com.example.footballanalysis.model.db.user.UserRole;
import com.example.footballanalysis.repository.MatchRepository;
import com.example.footballanalysis.repository.TeamRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("SseNotificationService team chat broadcast")
class SseNotificationServiceTest {

    @Mock private MatchRepository matchRepository;
    @Mock private UserAccessService userAccessService;
    @Mock private TeamRepository teamRepository;
    @Spy private ObjectMapper objectMapper = new ObjectMapper();

    @InjectMocks
    private SseNotificationService sseNotificationService;

    @BeforeEach
    void sendOnTheCallingThread() {
        // The sends run at once, so each test sees their outcome without waiting.
        sseNotificationService.teamSendExecutor = Runnable::run;
    }

    @Test
    void broadcastToTeam_deliversOnlyToTheOpenTeamChat() {
        UUID teamId = UUID.randomUUID();
        User admin = admin();

        sseNotificationService.subscribeToTeamChat(admin, teamId);
        sseNotificationService.broadcastToTeam(teamId, "TEAM_CHAT_MESSAGE", "hello");
        sseNotificationService.broadcastToTeam(UUID.randomUUID(), "TEAM_CHAT_MESSAGE", "other-team");

        verify(userAccessService).requireTeamChatAccess(admin, teamId);
        verify(userAccessService, never()).hasTeamAccess(any(), any());
    }

    @Test
    void broadcastToTeam_serializesTheEventOnceForAllConnections() throws Exception {
        UUID teamId = UUID.randomUUID();
        User admin = admin();

        sseNotificationService.subscribeToTeamChat(admin, teamId);
        sseNotificationService.subscribeToTeamChat(admin, teamId);
        sseNotificationService.subscribeToTeamChat(admin, teamId);
        sseNotificationService.broadcastToTeam(teamId, "TEAM_CHAT_MESSAGE", "hello");

        verify(objectMapper, times(1)).writeValueAsString("hello");
        assertThat(sseNotificationService.openTeamChatConnections(teamId)).isEqualTo(3);
    }

    @Test
    void broadcastToTeamAfterCommit_aClientThatDoesNotReadHoldsUpOnlyItselfAndIsCutOff() throws Exception {
        UUID teamId = UUID.randomUUID();
        BlockingEmitter slow = new BlockingEmitter();
        CountingEmitter fast = new CountingEmitter();
        Deque<SseEmitter> next = new ArrayDeque<>(List.of(slow, fast));
        // The real executor (virtual threads), and emitters standing in for a client that stops reading and one that reads.
        SseNotificationService service = new SseNotificationService(
                matchRepository, userAccessService, teamRepository, objectMapper) {
            @Override
            SseEmitter newTeamChatEmitter() {
                return next.poll();
            }
        };
        try {
            service.subscribeToTeamChat(parent(), teamId);
            service.subscribeToTeamChat(parent(), teamId);
            slow.blocking = true;

            // No transaction here, so the after-commit step runs at once. It returns although the slow send is stuck.
            service.broadcastToTeamAfterCommit(teamId, "TEAM_CHAT_MESSAGE", "first");
            assertThat(slow.stuck.await(5, TimeUnit.SECONDS)).isTrue();

            for (int i = 0; i <= SseNotificationService.MAX_PENDING_EVENTS_PER_CONNECTION; i++) {
                service.broadcastToTeamAfterCommit(teamId, "TEAM_CHAT_MESSAGE", "more " + i);
            }

            // The reading member got every event while the other one was stuck.
            int expected = SseNotificationService.MAX_PENDING_EVENTS_PER_CONNECTION + 2;
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (fast.events.get() < expected && System.nanoTime() < deadline) {
                Thread.onSpinWait();
            }
            assertThat(fast.events.get()).isEqualTo(expected);
            // The stuck one left too much unread and is out; the reading one stays.
            assertThat(service.openTeamChatConnections(teamId)).isEqualTo(1);
        } finally {
            slow.release.countDown();
            service.shutdownTeamSends();
        }
    }

    /** An emitter whose sends, once blocking is on, wait like a write to a client that does not read. */
    private static final class BlockingEmitter extends SseEmitter {
        final CountDownLatch stuck = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        volatile boolean blocking;

        @Override
        public void send(SseEventBuilder builder) throws IOException {
            if (!blocking) {
                super.send(builder);
                return;
            }
            stuck.countDown();
            try {
                release.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    /** An emitter that only counts the chat events it was sent (not the INIT). */
    private static final class CountingEmitter extends SseEmitter {
        final AtomicInteger events = new AtomicInteger();
        private boolean initSent;

        @Override
        public void send(SseEventBuilder builder) {
            if (!initSent) {
                initSent = true;
                return;
            }
            events.incrementAndGet();
        }
    }

    @Test
    void sendTeamHeartbeats_removesDeadConnectionAndKeepsLiveOne() {
        UUID teamId = UUID.randomUUID();
        User admin = admin();
        when(userAccessService.isAdmin(admin)).thenReturn(true);

        sseNotificationService.subscribeToTeamChat(admin, teamId);
        SseEmitter dead = sseNotificationService.subscribeToTeamChat(admin, teamId);
        // A completed emitter throws IllegalStateException on send, like a connection that has gone away.
        dead.complete();

        sseNotificationService.sendTeamHeartbeats();
        assertThat(sseNotificationService.openTeamChatConnections(teamId)).isEqualTo(1);

        sseNotificationService.sendTeamHeartbeats();
        assertThat(sseNotificationService.openTeamChatConnections(teamId)).isEqualTo(1);
        verify(teamRepository, never()).findUserIdsWithChatAccess(any(), any());
    }

    @Test
    void sendTeamHeartbeats_closesRemovedMemberAndKeepsOtherMemberAndAdmin() {
        UUID teamId = UUID.randomUUID();
        User admin = admin();
        User member = parent();
        User removed = parent();
        when(userAccessService.isAdmin(admin)).thenReturn(true);
        when(teamRepository.findUserIdsWithChatAccess(eq(teamId), eq(Set.of(member.getId(), removed.getId()))))
                .thenReturn(List.of(member.getId()));

        sseNotificationService.subscribeToTeamChat(admin, teamId);
        sseNotificationService.subscribeToTeamChat(member, teamId);
        SseEmitter removedEmitter = sseNotificationService.subscribeToTeamChat(removed, teamId);

        sseNotificationService.sendTeamHeartbeats();

        assertThat(sseNotificationService.openTeamChatConnections(teamId)).isEqualTo(2);
        // The removed member's connection got ACCESS_REVOKED and was completed.
        assertThatThrownBy(() -> removedEmitter.send("late")).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void sendTeamHeartbeats_keepsConnectionsWhenTheAccessCheckFails() {
        UUID teamId = UUID.randomUUID();
        User member = parent();
        when(teamRepository.findUserIdsWithChatAccess(any(), any())).thenThrow(new IllegalStateException("db down"));

        sseNotificationService.subscribeToTeamChat(member, teamId);
        sseNotificationService.sendTeamHeartbeats();

        assertThat(sseNotificationService.openTeamChatConnections(teamId)).isEqualTo(1);
    }

    @Test
    void subscribeToTeamChat_refusesWith503AtTheLimitAndTakesNoPlace() {
        sseNotificationService.maxOpenTeamChats = 2;
        UUID teamId = UUID.randomUUID();
        UUID otherTeam = UUID.randomUUID();

        sseNotificationService.subscribeToTeamChat(parent(), teamId);
        sseNotificationService.subscribeToTeamChat(parent(), otherTeam);

        // The limit is for the whole server, not per team.
        assertThatThrownBy(() -> sseNotificationService.subscribeToTeamChat(parent(), teamId))
                .isInstanceOf(CapacityExceededException.class);
        assertThat(sseNotificationService.openTeamChatConnections()).isEqualTo(2);
        assertThat(sseNotificationService.openTeamChatConnections(teamId)).isEqualTo(1);
    }

    @Test
    void subscribeToTeamChat_aClosedConnectionGivesItsPlaceBackOnce() {
        sseNotificationService.maxOpenTeamChats = 1;
        UUID teamId = UUID.randomUUID();

        SseEmitter dead = sseNotificationService.subscribeToTeamChat(parent(), teamId);
        dead.complete();
        // The failed ping removes it. A second round finds nothing to give back again.
        sseNotificationService.sendTeamHeartbeats();
        sseNotificationService.sendTeamHeartbeats();
        assertThat(sseNotificationService.openTeamChatConnections()).isZero();

        sseNotificationService.subscribeToTeamChat(parent(), teamId);
        assertThatThrownBy(() -> sseNotificationService.subscribeToTeamChat(parent(), teamId))
                .isInstanceOf(CapacityExceededException.class);
        assertThat(sseNotificationService.openTeamChatConnections()).isEqualTo(1);
    }

    @Test
    void subscribeToTeamChat_aRevokedConnectionGivesItsPlaceBack() {
        UUID teamId = UUID.randomUUID();
        User removed = parent();
        when(teamRepository.findUserIdsWithChatAccess(eq(teamId), eq(Set.of(removed.getId())))).thenReturn(List.of());

        sseNotificationService.subscribeToTeamChat(removed, teamId);
        sseNotificationService.sendTeamHeartbeats();

        assertThat(sseNotificationService.openTeamChatConnections()).isZero();
    }

    @Test
    void subscribeToTeamChat_withoutAccessTakesNoPlace() {
        sseNotificationService.maxOpenTeamChats = 1;
        UUID teamId = UUID.randomUUID();
        User outsider = parent();
        doThrow(new ForbiddenException("no access")).when(userAccessService).requireTeamChatAccess(outsider, teamId);

        assertThatThrownBy(() -> sseNotificationService.subscribeToTeamChat(outsider, teamId))
                .isInstanceOf(ForbiddenException.class);
        assertThat(sseNotificationService.openTeamChatConnections()).isZero();
        sseNotificationService.subscribeToTeamChat(parent(), teamId);
    }

    @Test
    void teamChatLimit_withoutSettingIsTheLowerOfHalfTheHeapAnd85PercentOfTomcatsConnections() {
        sseNotificationService.maxOpenTeamChats = 0;
        long halfHeap = Runtime.getRuntime().maxMemory() / 2 / SseNotificationService.HEAP_PER_TEAM_CHAT_BYTES;

        // Spring Boot's default 8192 connections: 6963 chats at most, the rest stays for the other requests.
        sseNotificationService.tomcatMaxConnections = 8192;
        assertThat(sseNotificationService.teamChatLimit()).isEqualTo((int) Math.min(halfHeap, 6963));

        // Few connections: they decide, whatever the heap.
        sseNotificationService.tomcatMaxConnections = 100;
        assertThat(sseNotificationService.teamChatLimit()).isEqualTo(85);

        // Raised or unlimited (-1) connections: the heap decides.
        sseNotificationService.tomcatMaxConnections = Integer.MAX_VALUE;
        assertThat(sseNotificationService.teamChatLimit()).isEqualTo((int) halfHeap);
        sseNotificationService.tomcatMaxConnections = -1;
        assertThat(sseNotificationService.teamChatLimit()).isEqualTo((int) halfHeap);
    }

    @Test
    void teamChatLimit_aSettingWins() {
        sseNotificationService.maxOpenTeamChats = 25;
        assertThat(sseNotificationService.teamChatLimit()).isEqualTo(25);
    }

    @Test
    void subscribeToTeamChat_refusesWith429OverTheUsersLimitAndTakesNoPlace() {
        sseNotificationService.maxOpenTeamChatsPerUser = 2;
        User member = parent();
        UUID teamId = UUID.randomUUID();

        sseNotificationService.subscribeToTeamChat(member, teamId);
        // The limit is per user, not per team.
        sseNotificationService.subscribeToTeamChat(member, UUID.randomUUID());

        assertThatThrownBy(() -> sseNotificationService.subscribeToTeamChat(member, teamId))
                .isInstanceOf(TooManyRequestsException.class);
        assertThat(sseNotificationService.openTeamChatConnectionsOf(member.getId())).isEqualTo(2);
        assertThat(sseNotificationService.openTeamChatConnections()).isEqualTo(2);
        assertThat(sseNotificationService.openTeamChatConnections(teamId)).isEqualTo(1);
    }

    @Test
    void subscribeToTeamChat_theUsersLimitLeavesOtherUsersAlone() {
        sseNotificationService.maxOpenTeamChatsPerUser = 1;
        User member = parent();
        UUID teamId = UUID.randomUUID();

        sseNotificationService.subscribeToTeamChat(member, teamId);
        assertThatThrownBy(() -> sseNotificationService.subscribeToTeamChat(member, teamId))
                .isInstanceOf(TooManyRequestsException.class);

        sseNotificationService.subscribeToTeamChat(parent(), teamId);
        assertThat(sseNotificationService.openTeamChatConnections(teamId)).isEqualTo(2);
    }

    @Test
    void subscribeToTeamChat_aClosedConnectionGivesTheUsersPlaceBackOnce() {
        sseNotificationService.maxOpenTeamChatsPerUser = 2;
        UUID teamId = UUID.randomUUID();
        // Platform admins have the limit too. The heartbeat skips their access check, so only the dead one goes.
        User admin = admin();
        when(userAccessService.isAdmin(admin)).thenReturn(true);

        sseNotificationService.subscribeToTeamChat(admin, teamId);
        SseEmitter dead = sseNotificationService.subscribeToTeamChat(admin, teamId);
        assertThatThrownBy(() -> sseNotificationService.subscribeToTeamChat(admin, teamId))
                .isInstanceOf(TooManyRequestsException.class);

        dead.complete();
        sseNotificationService.sendTeamHeartbeats();
        sseNotificationService.sendTeamHeartbeats();
        assertThat(sseNotificationService.openTeamChatConnectionsOf(admin.getId())).isEqualTo(1);

        sseNotificationService.subscribeToTeamChat(admin, teamId);
        assertThatThrownBy(() -> sseNotificationService.subscribeToTeamChat(admin, teamId))
                .isInstanceOf(TooManyRequestsException.class);
        assertThat(sseNotificationService.openTeamChatConnectionsOf(admin.getId())).isEqualTo(2);
    }

    @Test
    void subscribeToTeamChat_refusedAtTheServersLimitTakesNoPlaceOfTheUser() {
        sseNotificationService.maxOpenTeamChats = 1;
        UUID teamId = UUID.randomUUID();
        User late = parent();

        sseNotificationService.subscribeToTeamChat(parent(), teamId);
        assertThatThrownBy(() -> sseNotificationService.subscribeToTeamChat(late, teamId))
                .isInstanceOf(CapacityExceededException.class);

        assertThat(sseNotificationService.openTeamChatConnectionsOf(late.getId())).isZero();
    }

    @Test
    void subscribeToTeamChat_noUsersLimitWhenSetToZero() {
        sseNotificationService.maxOpenTeamChatsPerUser = 0;
        User member = parent();
        UUID teamId = UUID.randomUUID();

        for (int i = 0; i < 8; i++) {
            sseNotificationService.subscribeToTeamChat(member, teamId);
        }
        assertThat(sseNotificationService.openTeamChatConnections(teamId)).isEqualTo(8);
    }

    @Test
    void subscribeToTeamChat_theSameTabReplacesItsOwnConnection() {
        User member = parent();
        UUID teamId = UUID.randomUUID();
        UUID tab = UUID.randomUUID();

        SseEmitter first = sseNotificationService.subscribeToTeamChat(member, teamId, tab);
        sseNotificationService.subscribeToTeamChat(member, teamId, tab);

        assertThat(sseNotificationService.openTeamChatConnectionsOf(member.getId())).isEqualTo(1);
        assertThat(sseNotificationService.openTeamChatConnections()).isEqualTo(1);
        assertThat(sseNotificationService.openTeamChatConnections(teamId)).isEqualTo(1);
        // The old one is closed: completing it again changes nothing, and its place is not given back twice.
        first.complete();
        assertThat(sseNotificationService.openTeamChatConnectionsOf(member.getId())).isEqualTo(1);
    }

    /** The review's case: three tabs, two of them reloaded twice within a heartbeat, all under the limit of five. */
    @Test
    void subscribeToTeamChat_reloadsDoNotRunIntoTheUsersLimit() {
        User member = parent();
        UUID teamId = UUID.randomUUID();
        UUID tabA = UUID.randomUUID();
        UUID tabB = UUID.randomUUID();
        UUID tabC = UUID.randomUUID();

        for (UUID tab : List.of(tabA, tabB, tabC, tabA, tabB, tabA, tabB)) {
            sseNotificationService.subscribeToTeamChat(member, teamId, tab);
        }

        assertThat(sseNotificationService.openTeamChatConnectionsOf(member.getId())).isEqualTo(3);
        assertThat(sseNotificationService.openTeamChatConnections(teamId)).isEqualTo(3);
    }

    @Test
    void subscribeToTeamChat_anotherChatInTheSameTabClosesTheFirstOne() {
        User member = parent();
        UUID firstTeam = UUID.randomUUID();
        UUID secondTeam = UUID.randomUUID();
        UUID tab = UUID.randomUUID();

        sseNotificationService.subscribeToTeamChat(member, firstTeam, tab);
        sseNotificationService.subscribeToTeamChat(member, secondTeam, tab);

        assertThat(sseNotificationService.openTeamChatConnections(firstTeam)).isZero();
        assertThat(sseNotificationService.openTeamChatConnections(secondTeam)).isEqualTo(1);
        assertThat(sseNotificationService.openTeamChatConnectionsOf(member.getId())).isEqualTo(1);
    }

    @Test
    void subscribeToTeamChat_differentTabsStillGet429OverTheUsersLimit() {
        sseNotificationService.maxOpenTeamChatsPerUser = 2;
        User member = parent();
        UUID teamId = UUID.randomUUID();

        sseNotificationService.subscribeToTeamChat(member, teamId, UUID.randomUUID());
        sseNotificationService.subscribeToTeamChat(member, teamId, UUID.randomUUID());

        assertThatThrownBy(() -> sseNotificationService.subscribeToTeamChat(member, teamId, UUID.randomUUID()))
                .isInstanceOf(TooManyRequestsException.class);
        assertThat(sseNotificationService.openTeamChatConnectionsOf(member.getId())).isEqualTo(2);
    }

    @Test
    void subscribeToTeamChat_theSameTabIdOfAnotherUserReplacesNothing() {
        UUID teamId = UUID.randomUUID();
        UUID tab = UUID.randomUUID();

        sseNotificationService.subscribeToTeamChat(parent(), teamId, tab);
        sseNotificationService.subscribeToTeamChat(parent(), teamId, tab);

        assertThat(sseNotificationService.openTeamChatConnections(teamId)).isEqualTo(2);
    }

    /** A revoked connection keeps its place until the notice went out and it closed, then gives it back. */
    @Test
    void sendTeamHeartbeats_aRevokedConnectionKeepsItsPlaceUntilTheNoticeWentOut() throws Exception {
        UUID teamId = UUID.randomUUID();
        BlockingEmitter slow = new BlockingEmitter();
        SseNotificationService service = new SseNotificationService(
                matchRepository, userAccessService, teamRepository, objectMapper) {
            @Override
            SseEmitter newTeamChatEmitter() {
                return slow;
            }
        };
        try {
            User removed = parent();
            when(teamRepository.findUserIdsWithChatAccess(eq(teamId), eq(Set.of(removed.getId())))).thenReturn(List.of());
            service.subscribeToTeamChat(removed, teamId);
            slow.blocking = true;

            service.sendTeamHeartbeats();
            assertThat(slow.stuck.await(5, TimeUnit.SECONDS)).isTrue();
            assertThat(service.openTeamChatConnections()).isEqualTo(1);

            slow.release.countDown();
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (service.openTeamChatConnections() > 0 && System.nanoTime() < deadline) {
                Thread.onSpinWait();
            }
            assertThat(service.openTeamChatConnections()).isZero();
        } finally {
            slow.release.countDown();
            service.shutdownTeamSends();
        }
    }

    private static User admin() {
        User admin = TestHats.user(UserRole.ADMIN);
        admin.setId(UUID.randomUUID());
        TestHats.grant(admin, UserRole.ADMIN);
        return admin;
    }

    private static User parent() {
        User parent = TestHats.user(UserRole.PARENT);
        parent.setId(UUID.randomUUID());
        TestHats.grant(parent, UserRole.PARENT);
        return parent;
    }
}
