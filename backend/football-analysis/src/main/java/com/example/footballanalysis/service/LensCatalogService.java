package com.example.footballanalysis.service;

import com.example.footballanalysis.model.db.LensCatalogEntry;
import com.example.footballanalysis.model.responses.LensCatalogEntryResponse;
import com.example.footballanalysis.repository.LensCatalogEntryRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;

@Service
@RequiredArgsConstructor
public class LensCatalogService {

    static final int MAX_QUERY_LENGTH = 100;
    static final int MAX_PAGE_SIZE = 100;

    private final LensCatalogEntryRepository entryRepository;
    private final ObjectMapper objectMapper;

    @Transactional(readOnly = true)
    public Page<LensCatalogEntryResponse> search(String query, int page, int size) {
        PageRequest pageable = PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), MAX_PAGE_SIZE));
        String trimmed = query == null ? "" : query.trim();
        if (trimmed.length() > MAX_QUERY_LENGTH) {
            trimmed = trimmed.substring(0, MAX_QUERY_LENGTH);
        }
        Page<LensCatalogEntry> result;
        if (trimmed.isEmpty()) {
            result = entryRepository.findAllAlphabetically(pageable);
        } else {
            String escaped = trimmed.toLowerCase(Locale.ROOT)
                    .replace("\\", "\\\\")
                    .replace("%", "\\%")
                    .replace("_", "\\_");
            result = entryRepository.search("%" + escaped + "%", pageable);
        }
        return result.map(this::toResponse);
    }

    private LensCatalogEntryResponse toResponse(LensCatalogEntry entry) {
        List<String> cameraNames;
        List<Double> coefficients;
        try {
            cameraNames = cameraNames(entry.getCameraNames());
            coefficients = objectMapper.readValue(entry.getCoefficientsJson(), new TypeReference<List<Double>>() {});
        } catch (Exception e) {
            throw new IllegalStateException("Corrupt lens catalog entry " + entry.getSlug(), e);
        }
        return new LensCatalogEntryResponse(
                entry.getId(), entry.getSlug(), entry.getMaker(), entry.getModel(), cameraNames,
                entry.getLensModel().name(), coefficients, entry.getZoom(), entry.getSource());
    }

    /**
     * The names are stored as a JSON array; rows imported before that hold a comma-separated list.
     */
    List<String> cameraNames(String stored) throws JsonProcessingException {
        if (stored == null || stored.isBlank()) {
            return List.of();
        }
        if (stored.startsWith("[")) {
            return objectMapper.readValue(stored, new TypeReference<List<String>>() {});
        }
        return Arrays.stream(stored.split(",")).map(String::trim).toList();
    }
}
