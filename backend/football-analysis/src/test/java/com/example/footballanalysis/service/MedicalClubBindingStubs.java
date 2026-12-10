package com.example.footballanalysis.service;

import com.example.footballanalysis.model.db.Club;
import com.example.footballanalysis.model.db.user.User;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

/**
 * For the service tests that mock {@link MedicalAccessService} and {@link MedicalRequirementService}: the child has one
 * requiring club that is ready and accepted by the family, so the ready-club and acceptance answers
 * (docs/tervek/sportorvosi-egyszerusites.md) agree with the requirement and access checks the tests stub. A test about
 * readiness or acceptance itself stubs these methods directly.
 */
final class MedicalClubBindingStubs {

    private MedicalClubBindingStubs() {
    }

    /** A ready club with this id, name and notice. */
    static Club readyClub(UUID id, String name) {
        Club club = new Club();
        club.setId(id);
        club.setName(name);
        club.setMedicalLegalBasis("2004. évi I. törvény");
        club.setMedicalNoticeUrl("https://example.org/notice");
        return club;
    }

    static void wire(MedicalRequirementService requirement, MedicalAccessService access, UUID profileId, Club club) {
        when(requirement.readyRequiringClubs(profileId)).thenReturn(List.of(club));
        when(requirement.readyRequiringClubIds(profileId)).thenReturn(Set.of(club.getId()));
        when(requirement.fileRequiredFor(eq(profileId), any())).thenAnswer(call -> {
            java.util.Collection<?> clubs = call.getArgument(1);
            return clubs != null && !clubs.isEmpty() && requirement.fileRequired(profileId);
        });
        // The variants on an already loaded roster: the same answers.
        when(requirement.readyClubsAmong(anyList())).thenReturn(List.of(club));
        when(requirement.fileRequiredAmong(anyList(), any())).thenAnswer(call -> {
            java.util.Collection<?> clubs = call.getArgument(1);
            return clubs != null && !clubs.isEmpty() && requirement.fileRequired(profileId);
        });
        if (access == null) {
            return;
        }
        when(access.actorClubsFor(any(), eq(profileId))).thenReturn(Set.of(club.getId()));
        when(access.acceptedActorClubsFor(any(), eq(profileId))).thenReturn(Set.of(club.getId()));
        // The family accepted the club, so seeing answers as reaching.
        when(access.acceptedClubIds(profileId)).thenReturn(Set.of(club.getId()));
        when(access.isClubAdminSeeing(any(), eq(profileId))).thenAnswer(call ->
                access.isClubAdminRequiringProfile(call.<User>getArgument(0), profileId));
        when(access.isCoachSeeing(any(), eq(profileId))).thenAnswer(call ->
                access.isCoachRequiringProfile(call.<User>getArgument(0), profileId));
        when(access.clubAdminClubsFor(any(), eq(profileId))).thenAnswer(call ->
                access.isClubAdminRequiringProfile(call.<User>getArgument(0), profileId) ? Set.of(club.getId()) : Set.of());
    }
}
