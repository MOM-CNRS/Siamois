package fr.siamois.domain.services.form.layout;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import fr.siamois.domain.models.form.config.FieldDefault;
import fr.siamois.domain.models.form.config.FieldWidth;
import fr.siamois.domain.models.form.customfield.CustomField;
import fr.siamois.domain.models.form.layout.FormLayout;
import fr.siamois.domain.models.form.rules.ConceptIdLookup;
import fr.siamois.domain.models.form.rules.FieldRules;
import fr.siamois.domain.models.form.rules.FieldRulesJson;
import fr.siamois.domain.models.settings.tableconfig.ConfigurableTable;
import fr.siamois.ui.table.definitions.SystemFieldCatalog;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.*;
import java.util.stream.Collectors;

/**
 * The initial layout of each configurable table, read from {@code form-layouts/<TABLE>.json}.
 * <pre>
 * {GROUPS:[{"label":"…",FIELDS:[{FIELD_ID:-301,"width":"QUARTER","required":true,"rules":{…}}]}]}
 * </pre>
 * Fields are the table's system fields (by their stable id). Rules cite concepts by their thesaurus
 * identifiers ({@code vocabularyExtId}/{@code conceptExtId}), which are portable between instances;
 * they are turned into internal concept ids here. A field whose rules cite a concept this instance
 * does not have keeps no rules (and a warning is logged) rather than a rule that could never match.
 * A field may also carry a {@code "default"}: the concepts a new entity starts with.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FormLayoutSeeds {

    private static final String VOCABULARY_EXT_ID = "vocabularyExtId";
    private static final String CONCEPT_EXT_ID = "conceptExtId";

    private static final String FIELD_ID = "fieldId";

    private static final String FIELDS = "fields";

    private static final String GROUPS = "groups";

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final ConceptIdLookup conceptIds;
    private final Map<ConfigurableTable, JsonNode> raw = new EnumMap<>(ConfigurableTable.class);

    /**
     * The table's initial layout: every field active unless the seed says {@code "active": false}, mandatory where it
     * says so; a section takes the measures users add on the fly only where it says {@code "allowMeasures": true}.
     */
    public FormLayout layoutOf(ConfigurableTable table) {
        Map<Long, CustomField> catalog = SystemFieldCatalog.sharedFieldsOf(table).stream()
                .collect(Collectors.toMap(CustomField::getId, f -> f));
        List<FormLayout.Group> groups = new ArrayList<>();
        for (JsonNode group : rawOf(table).get(GROUPS)) {
            List<FormLayout.Item> items = new ArrayList<>();
            for (JsonNode field : group.get(FIELDS)) {
                long fieldId = field.get(FIELD_ID).asLong();
                CustomField customField = catalog.get(fieldId);
                if (customField == null) {
                    throw new IllegalStateException("form-layouts/" + table + ".json cites field " + fieldId
                            + ", which is not a system field of " + table);
                }
                items.add(new FormLayout.Item(
                        customField,
                        FieldWidth.valueOf(field.path("width").asText(FieldWidth.QUARTER.name())),
                        field.path("active").asBoolean(true),
                        field.path("required").asBoolean(false),
                        false,
                        rulesOf(table, fieldId, field.get("rules")),
                        null,
                        defaultOf(table, fieldId, field.get("default"))));
            }
            // Only the sections a seed opens to them take the measures users add on the fly.
            groups.add(new FormLayout.Group(null, group.get("label").asText(), items,
                    group.path("allowMeasures").asBoolean(false)));
        }
        return new FormLayout(groups);
    }

    /** The ids of the fields the initial layout marks mandatory — no rule resolution involved. */
    public Set<Long> requiredFieldIds(ConfigurableTable table) {
        Set<Long> ids = new HashSet<>();
        for (JsonNode group : rawOf(table).get(GROUPS)) {
            for (JsonNode field : group.get(FIELDS)) {
                if (field.path("required").asBoolean(false)) ids.add(field.get(FIELD_ID).asLong());
            }
        }
        return ids;
    }

    /**
     * The fields of the sections the initial layout does not give the type: those kept for other types only
     * ({@code "onlyForTypes"}) and those that exclude it ({@code "exceptForTypes"}). What a type configured by a
     * project template does not show.
     */
    public Set<Long> fieldIdsNotForType(ConfigurableTable table, String vocabularyExtId, String conceptExtId) {
        Set<Long> ids = new HashSet<>();
        for (JsonNode group : rawOf(table).get(GROUPS)) {
            JsonNode only = group.get("onlyForTypes");
            boolean hidden = only != null && !cites(only, vocabularyExtId, conceptExtId)
                    || cites(group.path("exceptForTypes"), vocabularyExtId, conceptExtId);
            if (hidden) {
                group.get(FIELDS).forEach(field -> ids.add(field.get(FIELD_ID).asLong()));
            }
        }
        return ids;
    }

    private static boolean cites(JsonNode types, String vocabularyExtId, String conceptExtId) {
        for (JsonNode type : types) {
            if (type.get(VOCABULARY_EXT_ID).asText().equalsIgnoreCase(vocabularyExtId)
                    && type.get(CONCEPT_EXT_ID).asText().equalsIgnoreCase(conceptExtId)) {
                return true;
            }
        }
        return false;
    }

    /** The rules the initial layout gives a field, {@link FieldRules#NONE} when it has none. */
    public FieldRules rulesOf(ConfigurableTable table, long fieldId) {
        for (JsonNode group : rawOf(table).get(GROUPS)) {
            for (JsonNode field : group.get(FIELDS)) {
                if (field.get(FIELD_ID).asLong() == fieldId) return rulesOf(table, fieldId, field.get("rules"));
            }
        }
        return FieldRules.NONE;
    }

    private FieldRules rulesOf(ConfigurableTable table, long fieldId, JsonNode rules) {
        if (rules == null || rules.isNull()) return FieldRules.NONE;
        JsonNode resolved = withInternalConceptIds(rules.deepCopy());
        if (resolved == null) {
            log.warn("Rules of field {} in form-layouts/{}.json cite a concept missing from this instance; ignored",
                    fieldId, table);
            return FieldRules.NONE;
        }
        return FieldRulesJson.fromJson(resolved);
    }

    /**
     * The default the initial layout gives a field, null when it has none. Its concepts are cited like the
     * rules' ({@code {"concepts":[{VOCABULARY_EXT_ID:…,CONCEPT_EXT_ID:…}]}}); one this instance does not
     * have drops the whole default (a warning is logged) rather than a half of it.
     */
    private FieldDefault defaultOf(ConfigurableTable table, long fieldId, JsonNode value) {
        if (value == null || value.isNull()) return null;
        JsonNode resolved = withInternalConceptIds(value.deepCopy());
        if (resolved == null) {
            log.warn("Default of field {} in form-layouts/{}.json cites a concept missing from this instance; ignored",
                    fieldId, table);
            return null;
        }
        List<String> ids = new ArrayList<>();
        resolved.path("concepts").forEach(c -> ids.add(c.path("conceptId").asText()));
        FieldDefault out = FieldDefault.ofConceptIds(ids);
        return out.isEmpty() ? null : out;
    }

    /** Replaces every thesaurus-identified concept by its internal id; null if one is unknown. */
    private JsonNode withInternalConceptIds(JsonNode node) {
        if (node.isObject()) {
            if (node.has(VOCABULARY_EXT_ID) && node.has(CONCEPT_EXT_ID)) {
                Optional<Long> id = conceptIds.conceptId(node.get(VOCABULARY_EXT_ID).asText(), node.get(CONCEPT_EXT_ID).asText());
                if (id.isEmpty()) return null;
                ObjectNode out = MAPPER.createObjectNode();
                out.put("conceptId", String.valueOf(id.get()));
                return out;
            }
            return replaceInFields((ObjectNode) node);
        }
        return node.isArray() ? replaceInElements((ArrayNode) node) : node;
    }

    private JsonNode replaceInFields(ObjectNode object) {
        for (var it = object.fields(); it.hasNext(); ) {
            var entry = it.next();
            JsonNode replaced = withInternalConceptIds(entry.getValue());
            if (replaced == null) return null;
            entry.setValue(replaced);
        }
        return object;
    }

    private JsonNode replaceInElements(ArrayNode array) {
        for (int i = 0; i < array.size(); i++) {
            JsonNode replaced = withInternalConceptIds(array.get(i));
            if (replaced == null) return null;
            array.set(i, replaced);
        }
        return array;
    }

    private synchronized JsonNode rawOf(ConfigurableTable table) {
        return raw.computeIfAbsent(table, t -> {
            String path = "/form-layouts/" + t.name() + ".json";
            try (InputStream in = FormLayoutSeeds.class.getResourceAsStream(path)) {
                if (in == null) throw new IllegalStateException("Missing " + path);
                return MAPPER.readTree(in);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        });
    }
}
