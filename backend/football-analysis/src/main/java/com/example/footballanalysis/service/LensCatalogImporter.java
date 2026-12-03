package com.example.footballanalysis.service;

import com.example.footballanalysis.model.db.LensCatalogEntry;
import com.example.footballanalysis.model.db.LensCatalogVersion;
import com.example.footballanalysis.model.db.LensModelType;
import com.example.footballanalysis.repository.LensCatalogEntryRepository;
import com.example.footballanalysis.repository.LensCatalogVersionRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

/**
 * Imports classpath:lens-catalog/lens-catalog.json into the database when the file's SHA-256
 * differs from the one stored at the last import. Entries are upserted by slug; entries that
 * disappeared from the file are left in place (cameras copied their values anyway).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LensCatalogImporter implements ApplicationRunner {

    private static final String CATALOG_RESOURCE = "lens-catalog/lens-catalog.json";

    private final LensCatalogEntryRepository entryRepository;
    private final LensCatalogVersionRepository versionRepository;
    private final ObjectMapper objectMapper;

    @Override
    @Transactional
    public void run(ApplicationArguments args) throws Exception {
        byte[] bytes;
        try (var in = new ClassPathResource(CATALOG_RESOURCE).getInputStream()) {
            bytes = in.readAllBytes();
        }
        String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));

        LensCatalogVersion version = versionRepository.findById(LensCatalogVersion.SINGLETON_ID).orElse(null);
        if (version != null && hash.equals(version.getContentHash())) {
            log.info("Lens catalog unchanged (lensfun {}), skipping import", version.getLensfunVersion());
            return;
        }

        JsonNode root = objectMapper.readTree(bytes);
        JsonNode entries = root.path("entries");
        List<String> slugs = new ArrayList<>();
        for (JsonNode n : entries) {
            slugs.add(n.path("id").asText());
        }
        Map<String, LensCatalogEntry> existing = new HashMap<>();
        for (LensCatalogEntry e : entryRepository.findBySlugIn(slugs)) {
            existing.put(e.getSlug(), e);
        }

        List<LensCatalogEntry> toSave = new ArrayList<>();
        for (JsonNode n : entries) {
            String slug = n.path("id").asText();
            LensCatalogEntry entry = existing.computeIfAbsent(slug, s -> {
                LensCatalogEntry created = new LensCatalogEntry();
                created.setSlug(s);
                return created;
            });
            List<String> cameraNames = new ArrayList<>();
            n.path("cameraNames").forEach(c -> cameraNames.add(c.asText()));
            entry.setMaker(n.path("maker").asText());
            entry.setModel(n.path("model").asText());
            entry.setCameraNames(String.join(",", cameraNames));
            entry.setLensModel(LensModelType.valueOf(n.path("lensModel").asText()));
            entry.setCoefficientsJson(objectMapper.writeValueAsString(n.path("coefficients")));
            entry.setZoom(n.path("zoom").asDouble(1.0));
            entry.setSource(n.path("source").asText());
            toSave.add(entry);
        }
        entryRepository.saveAll(toSave);

        if (version == null) {
            version = new LensCatalogVersion();
        }
        version.setLensfunVersion(root.path("lensfunVersion").asText(null));
        version.setContentHash(hash);
        version.setImportedAt(LocalDateTime.now());
        versionRepository.save(version);
        log.info("Imported {} lens catalog entries (lensfun {})", toSave.size(), version.getLensfunVersion());
    }
}
