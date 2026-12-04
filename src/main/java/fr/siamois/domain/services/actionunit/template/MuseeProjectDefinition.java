package fr.siamois.domain.services.actionunit.template;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import fr.siamois.domain.models.settings.tableconfig.ConfigurableTable;
import fr.siamois.domain.models.settings.tableconfig.FieldType;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.List;

/**
 * What the Musée national de Préhistoire template adds to the default project, written in
 * {@code musee-project/definition.json}: fields that are all additional fields (no column in the database), documented in the
 * complementary thesaurus th348. The types and vocabularies are those of the default project.
 */
@Component
public class MuseeProjectDefinition {

    static final String RESOURCE = "musee-project/definition.json";

    /**
     * A field added to the named types of the table.
     *
     * @param types     the labels of the default project's types it is added to; empty means every type of the table
     * @param concept   the identifier of the field's concept in the complementary thesaurus
     * @param reference the identifier of the field in the museum's specification (documentation only)
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ExtraField(ConfigurableTable table, List<String> types, String name, String description,
                             FieldType fieldType, String concept, String reference) {
        public ExtraField {
            types = types == null ? List.of() : types;
            fieldType = fieldType == null ? FieldType.TEXT : fieldType;
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record Content(String thesaurus, List<ExtraField> extraFields) {
    }

    private final Content content;

    public MuseeProjectDefinition() {
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(RESOURCE)) {
            if (in == null) {
                throw new IllegalStateException("Missing resource " + RESOURCE);
            }
            this.content = new ObjectMapper().readValue(in, Content.class);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read " + RESOURCE, e);
        }
    }

    /** The URL of the complementary thesaurus, e.g. {@code https://thesaurus.mom.fr/?idt=th348}. */
    public String thesaurusUrl() {
        return content.thesaurus();
    }

    public List<ExtraField> extraFields() {
        return content.extraFields();
    }
}
