package com.example.footballanalysis.repository;

import com.example.footballanalysis.model.db.LensCatalogVersion;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface LensCatalogVersionRepository extends JpaRepository<LensCatalogVersion, Long> {
}
