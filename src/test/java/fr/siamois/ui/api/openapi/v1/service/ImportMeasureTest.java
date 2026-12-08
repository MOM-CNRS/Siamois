package fr.siamois.ui.api.openapi.v1.service;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ImportMeasureTest {

    @Test
    void measureOf_readsTheNumberAndItsUnit() {
        assertThat(ImportFieldValuesWriter.measureOf("0,8 g")).isEqualTo(Map.of("numericValue", "0,8", "symbol", "g"));
        assertThat(ImportFieldValuesWriter.measureOf("501")).isEqualTo(Map.of("numericValue", "501"));
    }
}
