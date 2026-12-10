package com.example.footballanalysis.service;

import com.example.footballanalysis.model.db.LensCatalogVersion;
import com.example.footballanalysis.repository.LensCatalogVersionRepository;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.time.Duration;

@Slf4j
@Service
public class LensCatalogUpdateChecker {

    private static final String LATEST_RELEASE_URL = "https://api.github.com/repos/lensfun/lensfun/releases/latest";

    private final LensCatalogVersionRepository versionRepository;
    private final RestClient restClient;

    public LensCatalogUpdateChecker(LensCatalogVersionRepository versionRepository) {
        this.versionRepository = versionRepository;
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(5));
        factory.setReadTimeout(Duration.ofSeconds(10));
        this.restClient = RestClient.builder().requestFactory(factory).build();
    }

    @Scheduled(cron = "${lens-catalog.update-check-cron}")
    public void check() {
        try {
            JsonNode release = restClient.get()
                    .uri(LATEST_RELEASE_URL)
                    .header("Accept", "application/vnd.github+json")
                    .retrieve()
                    .body(JsonNode.class);
            String tag = release == null ? null : release.path("tag_name").asText(null);
            if (tag == null || tag.isBlank()) {
                log.info("Lensfun update check: no tag_name in the GitHub response");
                return;
            }
            String stored = versionRepository.findById(LensCatalogVersion.SINGLETON_ID)
                    .map(LensCatalogVersion::getLensfunVersion).orElse(null);
            if (!tag.equals(stored)) {
                log.warn("Lensfun {} is available (catalog built from {}); rerun python/tools/lens_catalog/export_lens_catalog.py",
                        tag, stored);
            }
        } catch (Exception e) {
            log.info("Lensfun update check skipped: {}", e.getMessage());
        }
    }
}
