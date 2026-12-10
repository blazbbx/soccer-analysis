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
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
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
 * An entry that does not fit the schema is skipped with a warning, and a failed import keeps the
 * previous catalog, so the catalog file can never stop the application from starting.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LensCatalogImporter implements ApplicationRunner {

    private static final String CATALOG_RESOURCE = "lens-catalog/lens-catalog.json";
    // Part of the hash, so a change in how entries are stored imports the unchanged file again.
    private static final String STORAGE_FORMAT = "camera-names-as-json-array";
    private static final int MAX_SLUG_LENGTH = 200;
    private static final int MAX_MAKER_LENGTH = 200;
    private static final int MAX_MODEL_LENGTH = 300;
    private static final int MAX_CAMERA_NAMES_LENGTH = 1000;
    private static final int MAX_COEFFICIENTS_LENGTH = 500;

    private final LensCatalogEntryRepository entryRepository;
    private final LensCatalogVersionRepository versionRepository;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate transactionTemplate;

    @Override
    public void run(ApplicationArguments args) {
        try {
            transactionTemplate.executeWithoutResult(status -> importIfChanged());
        } catch (Exception e) {
            log.error("Lens catalog import failed, the previous catalog stays in use", e);
        }
    }

    private void importIfChanged() {
        byte[] bytes;
        String hash;
        JsonNode root;
        try (var in = new ClassPathResource(CATALOG_RESOURCE).getInputStream()) {
            bytes = in.readAllBytes();
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update(STORAGE_FORMAT.getBytes(StandardCharsets.UTF_8));
            hash = HexFormat.of().formatHex(digest.digest(bytes));
            root = objectMapper.readTree(bytes);
        } catch (IOException | NoSuchAlgorithmException e) {
            throw new IllegalStateException("Cannot read " + CATALOG_RESOURCE, e);
        }

        LensCatalogVersion version = versionRepository.findById(LensCatalogVersion.SINGLETON_ID).orElse(null);
        if (version != null && hash.equals(version.getContentHash())) {
            log.info("Lens catalog unchanged (lensfun {}), skipping import", version.getLensfunVersion());
            return;
        }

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
        int skipped = 0;
        for (JsonNode n : entries) {
            String problem = problemWith(n);
            if (problem != null) {
                log.warn("Skipping lens catalog entry {}: {}", n.path("id").asText(), problem);
                skipped++;
                continue;
            }
            String slug = n.path("id").asText();
            LensCatalogEntry entry = existing.computeIfAbsent(slug, s -> {
                LensCatalogEntry created = new LensCatalogEntry();
                created.setSlug(s);
                return created;
            });
            entry.setMaker(n.path("maker").asText());
            entry.setModel(n.path("model").asText());
            entry.setCameraNames(cameraNamesJson(n));
            entry.setLensModel(LensModelType.valueOf(n.path("lensModel").asText()));
            entry.setCoefficientsJson(n.path("coefficients").toString());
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
        log.info("Imported {} lens catalog entries, skipped {} (lensfun {})",
                toSave.size(), skipped, version.getLensfunVersion());
    }

    private static String cameraNamesJson(JsonNode n) {
        JsonNode names = n.path("cameraNames");
        return names.isArray() ? names.toString() : "[]";
    }

    /**
     * Why the entry cannot be stored, or null if it can.
     */
    static String problemWith(JsonNode n) {
        String slug = n.path("id").asText();
        if (slug.isBlank() || slug.length() > MAX_SLUG_LENGTH) {
            return "missing or too long id";
        }
        if (n.path("maker").asText().length() > MAX_MAKER_LENGTH) {
            return "maker longer than " + MAX_MAKER_LENGTH;
        }
        if (n.path("model").asText().length() > MAX_MODEL_LENGTH) {
            return "model longer than " + MAX_MODEL_LENGTH;
        }
        if (cameraNamesJson(n).length() > MAX_CAMERA_NAMES_LENGTH) {
            return "camera names longer than " + MAX_CAMERA_NAMES_LENGTH;
        }
        JsonNode coefficients = n.path("coefficients");
        if (!coefficients.isArray() || coefficients.isEmpty()) {
            return "no coefficients";
        }
        for (JsonNode c : coefficients) {
            if (!c.isNumber()) {
                return "coefficient is not a number";
            }
        }
        if (coefficients.toString().length() > MAX_COEFFICIENTS_LENGTH) {
            return "coefficients longer than " + MAX_COEFFICIENTS_LENGTH;
        }
        try {
            LensModelType.valueOf(n.path("lensModel").asText());
        } catch (IllegalArgumentException e) {
            return "unknown lens model " + n.path("lensModel").asText();
        }
        return null;
    }
}
