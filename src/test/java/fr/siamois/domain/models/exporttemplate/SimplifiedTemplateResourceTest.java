package fr.siamois.domain.models.exporttemplate;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** The simplified inventories are a subset of the detailed one: same columns, filled the same way. */
class SimplifiedTemplateResourceTest {

    private static JsonNode load(String template) throws IOException {
        try (InputStream in = SimplifiedTemplateResourceTest.class.getResourceAsStream("/export-templates/" + template + ".json")) {
            assertThat(in).isNotNull();
            return new ObjectMapper().readTree(in);
        }
    }

    @Test
    void everyColumnComesUnchangedFromTheDetailedInventory() throws IOException {
        JsonNode detailed = load("rapport-operation-national");
        JsonNode simplified = load("rapport-operation-national-inventaires-simplifies");

        assertThat(elements(detailed.get("fields"))).containsAll(elements(simplified.get("fields")));
        assertThat(elements(detailed.get("root_connections"))).containsAll(elements(simplified.get("root_connections")));
        simplified.get("sources").fields().forEachRemaining(source ->
                assertThat(source.getValue()).as(source.getKey()).isEqualTo(detailed.get("sources").get(source.getKey())));
        assertThat(simplified.get("sheets").fieldNames()).toIterable()
                .containsExactly("UE", "relation", "mobilier", "VAB", "prelevement", "documentation");
    }

    private static List<JsonNode> elements(JsonNode array) {
        List<JsonNode> out = new ArrayList<>();
        array.forEach(out::add);
        return out;
    }
}
