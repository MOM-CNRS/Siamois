package fr.siamois.domain.services.actionunit;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import fr.siamois.domain.models.relation.RelationEndKind;
import fr.siamois.domain.models.settings.tableconfig.ConfigurableTable;
import fr.siamois.domain.models.settings.tableconfig.FieldType;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.Map;

/**
 * What a "default project" is made of, written in {@code default-project/definition.json}: a thesaurus, and for each
 * table the types it starts with. A type is named by its identifier in the thesaurus, so reading the definition needs no
 * label and no call to the thesaurus: it is imported once, when the application starts
 * ({@code DefaultProjectThesaurusInitializer}). The values a field offers for a type are not listed here: the thesaurus
 * relates them to the type, and the layouts' {@code RELATED_TO_TYPE} rule reads that relation.
 */
@Component
public class DefaultProjectDefinition {

    static final String RESOURCE = "default-project/definition.json";
    private static final String VOCABULARY_MARKER = "/?idt=";

    /**
     * A field added to a type, besides the thesaurus' vocabulary fields: an additional field (no column in the database).
     *
     * @param concept the identifier of the field's concept in the thesaurus, only to make the definition traceable
     * @param alignedOn the concept of the default thesaurus the created field is given, by which import and export
     *                  templates name it (null for none)
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ExtraField(String name, String description, FieldType fieldType, String concept, String alignedOn) {
        public ExtraField {
            fieldType = fieldType == null ? FieldType.TEXT : fieldType;
        }
    }

    /**
     * A simple relation from the type's records to another kind of record, entered as an additional field.
     *
     * @param targets the kinds of record it can link
     * @param mirror  the label of the field of the other side, created but placed on no form (null for none)
     * @param concept the identifier of the field's concept in the thesaurus, only to make the definition traceable
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record RelationField(String name, String description, List<RelationEndKind> targets, String mirror, String concept) {
        public RelationField {
            targets = targets == null ? List.of() : targets;
        }
    }

    /**
     * @param vocabulary       the thesaurus holding the type's concept (th338…) when it is not the one of the table's types
     * @param label            the type's name in the thesaurus, only to make the definition readable
     * @param concept          the identifier of the type's concept in the thesaurus
     * @param identifierFormat the format of the identifiers of this type's records, null for the table's default
     * @param defaults         the concept (its identifier in the thesaurus) a new record of this type starts with, by field
     *                         code; only for a field whose list the thesaurus restricts to that one value for this type
     * @param fields           the additional fields (text, date, yes/no…) of this type
     * @param relations        the additional relation fields of this type
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Type(String label, String concept, String identifierFormat, Map<String, String> defaults,
                       List<ExtraField> fields, List<RelationField> relations, String vocabulary) {
        public Type {
            defaults = defaults == null ? Map.of() : defaults;
            fields = fields == null ? List.of() : fields;
            relations = relations == null ? List.of() : relations;
        }

        public Type(String label, String concept, String identifierFormat, Map<String, String> defaults) {
            this(label, concept, identifierFormat, defaults, List.of(), List.of(), null);
        }
    }

    /** @param typeCode the field code of the table's type: the thesaurus is asked for the types under it */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Table(ConfigurableTable table, String typeCode, List<Type> types) {
    }

    /**
     * A qualifier of the stratigraphic order and its mirror, each by its identifier in the thesaurus.
     *
     * @param qualifier as the posterior unit reads it
     * @param mirror    as the anterior unit reads it
     * @param label     only to make the definition readable
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record MirrorPair(String qualifier, String mirror, String label) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record Content(String thesaurus, List<Table> tables, List<MirrorPair> stratigraphyMirrors) {
        private Content {
            stratigraphyMirrors = stratigraphyMirrors == null ? List.of() : stratigraphyMirrors;
        }
    }

    private final Content content;

    public DefaultProjectDefinition() {
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(RESOURCE)) {
            if (in == null) {
                throw new IllegalStateException("Missing resource " + RESOURCE);
            }
            this.content = new ObjectMapper().readValue(in, Content.class);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read " + RESOURCE, e);
        }
    }

    /** The URL of the thesaurus, e.g. {@code https://thesaurus.mom.fr/?idt=th338}. */
    public String thesaurusUrl() {
        return content.thesaurus();
    }

    public String baseUri() {
        return content.thesaurus().substring(0, marker());
    }

    public String externalVocabularyId() {
        return content.thesaurus().substring(marker() + VOCABULARY_MARKER.length());
    }

    private int marker() {
        int marker = content.thesaurus().indexOf(VOCABULARY_MARKER);
        if (marker < 0) {
            throw new IllegalStateException("Not a thesaurus URL: " + content.thesaurus());
        }
        return marker;
    }

    public List<Table> tables() {
        return content.tables();
    }

    /** The pairs a new project adds to the rules of the stratigraphic order. */
    public List<MirrorPair> stratigraphyMirrors() {
        return content.stratigraphyMirrors();
    }
}
