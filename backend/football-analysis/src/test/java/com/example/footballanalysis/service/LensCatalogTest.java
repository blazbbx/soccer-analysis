package com.example.footballanalysis.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class LensCatalogTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    private JsonNode entry(String lensModel, String cameraName) throws Exception {
        return objectMapper.readTree("""
                {"id": "dji-osmo-action-4", "maker": "DJI", "model": "Osmo Action 4",
                 "cameraNames": ["%s"], "lensModel": "%s", "coefficients": [0.12, -0.04, 0.08, -0.1],
                 "zoom": 0.75, "source": "hand"}
                """.formatted(cameraName, lensModel));
    }

    @Test
    void validEntryHasNoProblem() throws Exception {
        assertThat(LensCatalogImporter.problemWith(entry("FISHEYE", "Osmo Action 4"))).isNull();
    }

    @Test
    void unknownLensModelIsSkipped() throws Exception {
        assertThat(LensCatalogImporter.problemWith(entry("PANORAMIC", "Osmo Action 4"))).contains("PANORAMIC");
    }

    @Test
    void tooLongCameraListIsSkipped() throws Exception {
        assertThat(LensCatalogImporter.problemWith(entry("FISHEYE", "x".repeat(1001)))).isNotNull();
    }

    @Test
    void cameraNamesWithCommasStayWhole() throws Exception {
        LensCatalogService service = new LensCatalogService(null, objectMapper);

        assertThat(service.cameraNames("[\"EOS 5D Mark II, EOS 5D\",\"EOS 6D\"]"))
                .containsExactly("EOS 5D Mark II, EOS 5D", "EOS 6D");
    }

    @Test
    void namesImportedBeforeTheJsonFormatAreStillRead() throws Exception {
        LensCatalogService service = new LensCatalogService(null, objectMapper);

        assertThat(service.cameraNames("EOS 5D, EOS 6D")).containsExactly("EOS 5D", "EOS 6D");
    }
}
