package com.example.footballanalysis.repository;

import com.example.footballanalysis.model.db.LensCatalogEntry;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface LensCatalogEntryRepository extends JpaRepository<LensCatalogEntry, UUID> {

    List<LensCatalogEntry> findBySlugIn(List<String> slugs);

    /** The pattern is a lower-cased LIKE pattern whose wildcards are escaped with a backslash. */
    @Query(value = """
            select e from LensCatalogEntry e
            where lower(concat(e.maker, ' ', e.model, ' ', coalesce(e.cameraNames, ''))) like :pattern escape '\\'
            order by lower(e.maker), lower(e.model), e.slug
            """,
            countQuery = """
            select count(e) from LensCatalogEntry e
            where lower(concat(e.maker, ' ', e.model, ' ', coalesce(e.cameraNames, ''))) like :pattern escape '\\'
            """)
    Page<LensCatalogEntry> search(@Param("pattern") String pattern, Pageable pageable);

    @Query(value = "select e from LensCatalogEntry e order by lower(e.maker), lower(e.model), e.slug",
            countQuery = "select count(e) from LensCatalogEntry e")
    Page<LensCatalogEntry> findAllAlphabetically(Pageable pageable);
}
