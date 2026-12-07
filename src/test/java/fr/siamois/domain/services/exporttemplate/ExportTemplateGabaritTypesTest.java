package fr.siamois.domain.services.exporttemplate;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.util.LinkedHashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/** A record of any type of the "Chartres - SDA" project template lands on a sheet of the national export. */
class ExportTemplateGabaritTypesTest {

    @Test
    void theNationalExportTakesEveryTypeOfTheChartresProjectTemplate() throws IOException {
        JsonNode gabarit = read("chartres-sda-project/definition.json");
        Set<String> exported = new LinkedHashSet<>();
        read("export-templates/rapport-operation-national.json").get("sources")
                .forEach(source -> source.path("types").forEach(type ->
                        exported.add(type.get("thesaurus").asText() + "/" + type.get("id").asText())));
        String thesaurus = gabarit.get("thesaurus").asText().replaceAll(".*idt=", "");

        Set<String> offered = new LinkedHashSet<>();
        gabarit.get("tables").forEach(table -> table.get("types").forEach(type -> offered.add(
                type.path("vocabulary").asText(thesaurus) + "/" + type.get("concept").asText())));

        assertThat(offered).isNotEmpty().isSubsetOf(exported);
    }

    private static JsonNode read(String resource) throws IOException {
        try (InputStream in = ExportTemplateGabaritTypesTest.class.getClassLoader().getResourceAsStream(resource)) {
            return new ObjectMapper().readTree(in);
        }
    }
}
