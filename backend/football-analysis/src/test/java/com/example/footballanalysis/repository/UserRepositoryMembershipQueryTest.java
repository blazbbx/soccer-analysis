package com.example.footballanalysis.repository;

import org.junit.jupiter.api.Test;
import org.springframework.data.jpa.repository.Query;

import java.lang.reflect.Method;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class UserRepositoryMembershipQueryTest {

    @Test
    void clubQueryUsesMembershipTablesNotTheRoleStamp() throws Exception {
        Method page = clubMemberPage();
        String clubQuery = page.getAnnotation(Query.class).value();
        assertThat(clubQuery).contains("coach_teams");
        assertThat(clubQuery).contains("fan_favorite_teams");
        assertThat(clubQuery).contains("team_roster");
        assertThat(clubQuery).contains("player_parents");
        assertThat(clubQuery).doesNotContain("u.role");
        assertThat(page.getAnnotation(Query.class).nativeQuery()).isTrue();
    }

    /**
     * A klubtagok keresése csak névre és e-mailre szűr. A szerepkör-oszlop (u.role) csak az elsődleges szerepet
     * tárolja, ezért félrevezető találatot adna; a csapatnévre keresés pedig tagonként négy EXISTS volt.
     */
    @Test
    void clubMemberSearchMatchesOnlyNameAndEmail() throws Exception {
        String clubQuery = clubMemberPage().getAnnotation(Query.class).value();
        String countQuery = UserRepository.class.getMethod("countUsersInClub", UUID.class, String.class)
                .getAnnotation(Query.class).value();

        for (String query : new String[]{clubQuery, countQuery}) {
            assertThat(query).contains(UserSearchSql.NAME_OR_EMAIL_MATCH);
            assertThat(query).doesNotContain("u.role");
            assertThat(query).doesNotContain("team_match");
        }
        assertThat(clubQuery).contains("count(*) OVER ()");
    }

    /**
     * Keresés nélkül nincs névfeltétel. A „%” mintás feltétel általános terve a trigram indexekből indulna, és
     * minden hívásnál a teljes users táblát olvasná (docs/funkciok/lekerdezesek/terheleses-meres.md, 6.3).
     */
    @Test
    void clubMemberListWithoutSearchHasNoNameCondition() throws Exception {
        String page = UserRepository.class.getMethod("findAllClubMemberPage", UUID.class, int.class, int.class)
                .getAnnotation(Query.class).value();
        String count = UserRepository.class.getMethod("countAllUsersInClub", UUID.class)
                .getAnnotation(Query.class).value();

        for (String query : new String[]{page, count}) {
            assertThat(query).contains(ClubMembershipSql.MEMBER_IDS);
            assertThat(query).doesNotContain("LIKE");
            assertThat(query).doesNotContain(":pattern");
            // Sima IN mellett a tervező a teljes users táblát olvasná egy hash join kedvéért.
            assertThat(query).contains("u.id = ANY(ARRAY(");
        }
        assertThat(page).contains("count(*) OVER ()");
    }

    /** A globális és a klubkeresés ugyanazt a feltételt használja, így mindkettő a V15 trigram indexeire illik. */
    @Test
    void globalSearchSharesTheIndexedCondition() throws Exception {
        Query global = UserRepository.class.getMethod(
                "findPageMatching", String.class, org.springframework.data.domain.Pageable.class)
                .getAnnotation(Query.class);
        assertThat(global.nativeQuery()).isTrue();
        assertThat(global.value()).contains(UserSearchSql.NAME_OR_EMAIL_MATCH);
        assertThat(global.countQuery()).contains(UserSearchSql.NAME_OR_EMAIL_MATCH);
    }

    private static Method clubMemberPage() throws NoSuchMethodException {
        return UserRepository.class.getMethod("findClubMemberPage", UUID.class, String.class, int.class, int.class);
    }
}
