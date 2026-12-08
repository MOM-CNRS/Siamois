package fr.siamois.domain.services.exporttemplate;

import fr.siamois.domain.models.document.Document;
import fr.siamois.domain.models.exporttemplate.ExportSubject;
import fr.siamois.domain.models.form.customfield.CustomField;
import fr.siamois.domain.models.recordingunit.RecordingUnit;
import fr.siamois.domain.models.specimen.Specimen;
import fr.siamois.domain.models.study.Study;
import org.springframework.beans.BeanUtils;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.io.InputStream;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A system field whose binding is no property of its entity exports an empty column, silently. Checked on the fields the
 * delivered templates read, by their concept.
 */
class ExportSystemFieldBindingsTest {

    private static final Map<ExportSubject, Class<?>> ENTITIES = Map.of(
            ExportSubject.RECORDING_UNIT, RecordingUnit.class,
            ExportSubject.SPECIMEN, Specimen.class,
            ExportSubject.DOCUMENT, Document.class,
            ExportSubject.STUDY, Study.class);

    @ParameterizedTest
    @ValueSource(strings = {"rapport-operation-national", "rapport-operation-national-sous-marin",
            "rapport-operation-national-inventaires-simplifies",
            "rapport-operation-national-contenants"})
    void theFieldsOfADeliveredTemplateReadAPropertyOfTheirEntity(String template) throws IOException {
        JsonNode definition;
        try (InputStream in = getClass().getResourceAsStream("/export-templates/" + template + ".json")) {
            definition = new ObjectMapper().readTree(in);
        }
        ExportFieldResolver resolver = new ExportFieldResolver(null, null);
        List<String> unreadable = new ArrayList<>();
        for (JsonNode column : definition.get("fields")) {
            JsonNode source = definition.get("sources").get(column.path("source").asText());
            if (source == null || !source.has("entity") || !column.path("field").has("concept")) {
                continue;
            }
            ExportSubject subject = ExportSubject.valueOf(source.get("entity").asText());
            Class<?> entity = ENTITIES.get(subject);
            if (entity == null) {
                continue;
            }
            String concept = column.path("field").path("concept").path("id").asText();
            for (CustomField field : resolver.systemFields(subject)) {
                if (field.getConcept() != null && concept.equals(field.getConcept().getExternalId())) {
                    String property = ExportValueReader.propertyOf(entity, field.getValueBinding());
                    if (property != null && BeanUtils.getPropertyDescriptor(entity, property) == null) {
                        unreadable.add(column.get("target").asText() + " -> " + property);
                    }
                }
            }
        }

        assertThat(unreadable).isEmpty();
    }
}
