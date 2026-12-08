package fr.siamois.domain.models.exporttemplate;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import fr.siamois.domain.models.exporttemplate.ExportTemplateDefinition.*;
import org.springframework.lang.Nullable;

import java.util.*;
import java.util.stream.StreamSupport;

/**
 * Codec JSON des modèles d'export — la seule définition du format (« mapping v3 », voir
 * {@code docs/mapping-description-langage.md}). Le JSON est déclaratif et peut venir d'une instance
 * centrale : tout ce qui sort de la grammaire est rejeté, y compris les clés inconnues.
 *
 * <p>La forme « fil » est celle du langage partagé avec ShareQ3 : des sources nommées, des connexions
 * de racine (une source primaire alimente une feuille), le schéma cible (colonnes ordonnées, avec leur
 * type) et une liste plate de champs (cible ← source). Le modèle en mémoire ({@link
 * ExportTemplateDefinition}) reste organisé par feuille et colonne ; ce codec fait la traduction :
 * <pre>
 * {
 *   "version": 3, "id": "uuid", "templateVersion": "1.0.0", "name": "…", "fileNamePattern": "OA{oaCode}_{date}",
 *   "sources": {
 *     "UE_1":         {"kind":"ENTITY","entity":"RECORDING_UNIT","types":[Concept]},
 *     "OA_1":         {"kind":"PROJECT"},
 *     "Relations_1":  {"kind":"TECHNICAL","key":"STRATIGRAPHIC_RELATIONSHIP"},
 *     "UE_1_project": {"join":{"topterm":"UE_1","on":{"local_key":"project","foreign_key":"id"}}}
 *   },
 *   "root_connections": [{"target_root":"UE","source_topterm":"UE_1"}],
 *   "sheets": {"UE": {"omitIfEmpty": true, "sortBy": ["type_UE"]}},
 *   "schema_target": {"UE.code_OA_NAT": {"type":"text|number|date"}},
 *   "fields": [
 *     {"target":"UE.code_OA_NAT","source":"UE_1_project","field":Field},
 *     {"target":"UE.nature","source":"UE_1","constant":"Parcelle"},
 *     {"target":"UE.ref","source":"UE_1","concat":{"separator":"_","labelSeparator":": ","parts":[{"label":"…","source":"UE_1","field":Field} | {"literal":"…"}]}}
 *   ]
 * }
 * Concept = {"thesaurus":"th338","id":"1005","uri":"…"}
 * Field   = {"concept":Concept,"property":"unit|comment"?} | {"column":"nom"} | "nom" (cœur commun)
 * ("property" : propriété imbriquée d'une mesure ; sans elle, la valeur — extension du profil Siamois)
 * </pre>
 * Une source avec {@code join} est parcourue depuis une autre (navigation à cardinalité 1) : c'est le
 * {@code join} de ShareQ3, dont {@code local_key} est ici le nom d'une navigation enregistrée côté
 * code et {@code foreign_key} vaut toujours {@code id}. La nature d'une source jointe se déduit de la
 * navigation. Les clés de sources techniques et de navigations sont vérifiées par
 * {@code ExportTemplateChecker}, pas ici.
 */
public final class ExportTemplateJson {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static final String SOURCES = "sources";
    private static final String FIELD = "field";
    private static final String THESAURUS = "thesaurus";
    private static final String CONCEPT = "concept";
    private static final String PROPERTY = "property";
    private static final String COLUMN = "column";
    private static final String SEPARATOR = "separator";
    private static final String LABEL = "label";
    private static final String LITERAL = "literal";
    private static final String KIND = "kind";
    private static final String ENTITY = "entity";
    private static final String TYPES = "types";
    private static final String JOIN = "join";
    private static final String TARGET = "target";
    private static final String SOURCE = "source";
    private static final String LABEL_SEPARATOR = "labelSeparator";
    private static final String OMIT_IF_EMPTY = "omitIfEmpty";
    private static final String SORT_BY = "sortBy";
    private static final String FOREIGN_KEY_ID = "id";
    private static final String DEFAULT_LABEL_SEPARATOR = ": ";
    private static final String VERSION = "version";
    private static final String TEMPLATE_VERSION = "templateVersion";
    private static final String FILE_NAME_PATTERN = "fileNamePattern";
    private static final String ROOT_CONNECTIONS = "root_connections";
    private static final String SHEETS = "sheets";
    private static final String EMPTY_SHEETS = "empty_sheets";
    private static final String SCHEMA_TARGET = "schema_target";
    private static final String FIELDS = "fields";
    private static final String TARGET_ROOT = "target_root";
    private static final String SOURCE_TOPTERM = "source_topterm";
    private static final String LOCAL_KEY = "local_key";
    private static final String FOREIGN_KEY = "foreign_key";
    private static final String TOPTERM = "topterm";
    private static final String SORTED = "sorted";
    private static final String CONSTANT = "constant";
    private static final String PARTS = "parts";
    private static final String CONCAT = "concat";
    private static final String LIST = "list";
    private static final String SPLIT = "split";
    private static final String UNIT = "unit";
    private static final String PART = "part";
    private static final String TARGET_ORDER = "target_order";
    private static final String FORMAT = "format";
    private static final String VALUES = "values";

    private ExportTemplateJson() {
        throw new UnsupportedOperationException();
    }

    // ------------------------------------------------------------------ écriture

    public static String toJson(ExportTemplateDefinition definition) {
        try {
            return MAPPER.writeValueAsString(toWire(definition));
        } catch (JsonProcessingException e) {
            throw new InvalidExportTemplateException("Cannot serialize export template", e);
        }
    }

    /** Forme « fil » en maps/listes sérialisables par Jackson. */
    public static Map<String, Object> toWire(ExportTemplateDefinition d) {
        Map<String, Object> sources = new LinkedHashMap<>();
        List<Object> roots = new ArrayList<>();
        Map<String, Object> sheetOptions = new LinkedHashMap<>();
        Map<String, Object> schemaTarget = new LinkedHashMap<>();
        List<Object> fields = new ArrayList<>();
        List<String> emptySheets = new ArrayList<>();
        for (Sheet sheet : d.sheets()) {
            requireSheetName(sheet.name());
            if (sheet.sources().isEmpty() && sheet.columns().isEmpty()) {
                emptySheets.add(sheet.name());
            }
            SheetWriter writer = new SheetWriter(sheet, sources);
            writer.writeSources(roots);
            if (sheet.omitIfEmpty() || !sheet.sortBy().isEmpty()) {
                sheetOptions.put(sheet.name(), optionsToWire(sheet));
            }
            writer.writeColumns(schemaTarget, fields);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put(VERSION, ExportTemplateDefinition.CURRENT_SCHEMA_VERSION);
        out.put("id", d.id());
        out.put(TEMPLATE_VERSION, d.version());
        out.put("name", d.name());
        if (d.fileNamePattern() != null) out.put(FILE_NAME_PATTERN, d.fileNamePattern());
        out.put(SOURCES, sources);
        out.put(ROOT_CONNECTIONS, roots);
        if (!sheetOptions.isEmpty()) out.put(SHEETS, sheetOptions);
        if (!emptySheets.isEmpty()) out.put(EMPTY_SHEETS, emptySheets);
        out.put(SCHEMA_TARGET, schemaTarget);
        // L'ordre des feuilles et des colonnes : un objet JSON ne le garde pas (la base le réordonne).
        out.put(TARGET_ORDER, List.copyOf(schemaTarget.keySet()));
        out.put(FIELDS, fields);
        return out;
    }

    private static Map<String, Object> optionsToWire(Sheet sheet) {
        Map<String, Object> options = new LinkedHashMap<>();
        if (sheet.omitIfEmpty()) options.put(OMIT_IF_EMPTY, true);
        if (!sheet.sortBy().isEmpty()) options.put(SORT_BY, sheet.sortBy());
        return options;
    }

    private static void requireSheetName(String name) {
        if (name.contains(".")) {
            throw new InvalidExportTemplateException("A sheet name cannot contain '.': " + name);
        }
    }

    /** Écrit les sources et les champs d'une feuille ; les noms de source sont générés et uniques. */
    private static final class SheetWriter {
        private final Sheet sheet;
        private final Map<String, Object> sources;
        private final List<String> primaryAliases = new ArrayList<>();
        private final Map<String, String> joinedAliases = new HashMap<>();

        SheetWriter(Sheet sheet, Map<String, Object> sources) {
            this.sheet = sheet;
            this.sources = sources;
        }

        void writeSources(List<Object> roots) {
            for (int i = 0; i < sheet.sources().size(); i++) {
                String alias = unique(sheet.name() + "_" + (i + 1));
                sources.put(alias, sourceToWire(sheet.sources().get(i)));
                primaryAliases.add(alias);
                Map<String, Object> root = new LinkedHashMap<>();
                root.put(TARGET_ROOT, sheet.name());
                root.put(SOURCE_TOPTERM, alias);
                roots.add(root);
            }
        }

        /** Écrit le schéma (type de chaque colonne) et les champs de toutes les colonnes de la feuille. */
        void writeColumns(Map<String, Object> schemaTarget, List<Object> fields) {
            for (Column column : sheet.columns()) {
                String target = sheet.name() + "." + column.header();
                schemaTarget.put(target, Map.of("type", column.output().name().toLowerCase(Locale.ROOT)));
                for (Rule rule : column.rules()) {
                    writeFields(target, rule, fields);
                }
            }
        }

        private String unique(String base) {
            String alias = base;
            int n = 2;
            while (sources.containsKey(alias)) alias = base + "~" + n++;
            return alias;
        }

        /** Source (primaire ou jointe) désignée par un chemin de navigations depuis la source primaire. */
        private String aliasAt(String primary, List<String> path) {
            String current = primary;
            for (String navigation : path) {
                String from = current;
                current = joinedAliases.computeIfAbsent(from + "\u0000" + navigation, k -> addJoin(from, navigation));
            }
            return current;
        }

        private String addJoin(String from, String navigation) {
            String alias = unique(from + "_" + navigation);
            Map<String, Object> on = new LinkedHashMap<>();
            on.put(LOCAL_KEY, navigation);
            on.put(FOREIGN_KEY, FOREIGN_KEY_ID);
            Map<String, Object> join = new LinkedHashMap<>();
            join.put(TOPTERM, from);
            join.put("on", on);
            sources.put(alias, Map.of(JOIN, join));
            return alias;
        }

        void writeFields(String target, Rule rule, List<Object> fields) {
            List<Integer> indexes = rule.sources().isEmpty() ? allIndexes(sheet.sources().size()) : rule.sources();
            for (int index : indexes) {
                String primary = primaryAliases.get(index);
                Map<String, Object> entry = new LinkedHashMap<>();
                entry.put(TARGET, target);
                if (rule instanceof DirectRule r) {
                    writeDirect(entry, primary, r);
                } else if (rule instanceof ConstantRule r) {
                    entry.put(SOURCE, primary);
                    entry.put(CONSTANT, r.value());
                } else if (rule instanceof ConcatRule r) {
                    writeConcat(entry, primary, r);
                }
                fields.add(entry);
            }
        }

        private void writeDirect(Map<String, Object> entry, String primary, DirectRule r) {
            entry.put(SOURCE, aliasAt(primary, r.path()));
            entry.put(FIELD, fieldToWire(r.field()));
            if (r.list() != null) {
                entry.put(LIST, Map.of(SEPARATOR, r.list().separator(), SORTED, r.list().sorted()));
            }
            if (r.split() != null) {
                entry.put(SPLIT, Map.of(SEPARATOR, r.split().separator(), PART, r.split().part()));
            }
            if (r.unit() != null) {
                entry.put(UNIT, r.unit());
            }
            if (r.format() != null) {
                entry.put(FORMAT, r.format());
            }
            if (!r.values().isEmpty()) {
                entry.put(VALUES, r.values());
            }
        }

        private void writeConcat(Map<String, Object> entry, String primary, ConcatRule r) {
            entry.put(SOURCE, primary);
            Map<String, Object> concat = new LinkedHashMap<>();
            concat.put(SEPARATOR, r.separator());
            concat.put(LABEL_SEPARATOR, r.labelSeparator());
            concat.put(PARTS, r.parts().stream().map(p -> partToWire(p, primary)).toList());
            entry.put(CONCAT, concat);
        }

        private static List<Integer> allIndexes(int count) {
            List<Integer> out = new ArrayList<>();
            for (int i = 0; i < count; i++) out.add(i);
            return out;
        }

        private Map<String, Object> partToWire(ConcatPart p, String primary) {
            Map<String, Object> m = new LinkedHashMap<>();
            if (p.label() != null) m.put(LABEL, p.label());
            if (p.literal() != null) m.put(LITERAL, p.literal());
            if (p.field() != null) {
                m.put(SOURCE, aliasAt(primary, p.path()));
                m.put(FIELD, fieldToWire(p.field()));
            }
            return m;
        }

        private static Map<String, Object> sourceToWire(Source source) {
            Map<String, Object> m = new LinkedHashMap<>();
            if (source instanceof EntitySource e) {
                m.put(KIND, "ENTITY");
                m.put(ENTITY, e.entity().name());
                if (!e.types().isEmpty()) m.put(TYPES, e.types().stream().map(SheetWriter::conceptToWire).toList());
            } else if (source instanceof TechnicalSource t) {
                m.put(KIND, "TECHNICAL");
                m.put("key", t.key());
            } else if (source instanceof TableSource t) {
                m.put(KIND, "TABLE");
                m.put("name", t.name());
            } else {
                m.put(KIND, "PROJECT");
            }
            return m;
        }

        private static Map<String, Object> conceptToWire(ConceptRef c) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put(THESAURUS, c.thesaurusId());
            m.put("id", c.conceptId());
            if (c.uri() != null) m.put("uri", c.uri());
            return m;
        }

        private static Object fieldToWire(FieldRef field) {
            if (field instanceof ConceptField c) {
                Map<String, Object> wire = new LinkedHashMap<>();
                wire.put(CONCEPT, conceptToWire(c.concept()));
                if (c.property() != null) wire.put(PROPERTY, c.property());
                return wire;
            }
            if (field instanceof NameField n) return n.name();
            return Map.of(COLUMN, ((ColumnField) field).name());
        }
    }

    // ------------------------------------------------------------------ lecture

    public static ExportTemplateDefinition parse(String json) {
        try {
            return fromJson(MAPPER.readTree(json));
        } catch (JsonProcessingException e) {
            throw new InvalidExportTemplateException("Malformed JSON: " + e.getOriginalMessage(), e);
        }
    }

    /** Source déclarée : primaire (lue dans les données) ou jointe (parcourue depuis une autre). */
    private record Declared(@Nullable Source source, @Nullable String joinFrom, @Nullable String joinKey) {
        boolean joined() {
            return joinFrom != null;
        }
    }

    /** Source primaire d'une feuille et chemin de navigations qui y mène depuis elle. */
    private record Resolved(String primary, List<String> path) {
    }

    public static ExportTemplateDefinition fromJson(@Nullable JsonNode root) {
        JsonNode node = requireObject(root, "template");
        only(node, "template", VERSION, "id", TEMPLATE_VERSION, "name", FILE_NAME_PATTERN, SOURCES,
                ROOT_CONNECTIONS, SHEETS, EMPTY_SHEETS, SCHEMA_TARGET, TARGET_ORDER,
                FIELDS);
        int version = requireInt(node, VERSION);
        if (version != ExportTemplateDefinition.CURRENT_SCHEMA_VERSION) {
            throw new InvalidExportTemplateException("Unsupported version: " + version);
        }
        Map<String, Declared> declared = readSources(required(node, SOURCES));
        Map<String, List<String>> sheetSources = readRootConnections(node, declared);
        addSourcelessSheets(required(node, SCHEMA_TARGET), sheetSources);
        addEmptySheets(node, sheetSources);
        Map<String, JsonNode> sheetOptions = readSheetOptions(node, sheetSources);
        Map<String, Map<String, OutputType>> columns = ordered(
                readSchemaTarget(required(node, SCHEMA_TARGET), sheetSources),
                readList(node, TARGET_ORDER, false, n -> requireString(n, "target_order entry")));
        Map<String, Map<String, List<Rule>>> rules = readFields(required(node, FIELDS), declared, sheetSources, columns);

        List<Sheet> sheets = new ArrayList<>();
        // Les feuilles à colonnes suivent l'ordre de schema_target ; les feuilles sans colonne (source seule, ou vides) viennent après.
        List<String> sheetNames = new ArrayList<>(columns.keySet());
        sheetSources.keySet().stream().filter(n -> !columns.containsKey(n)).forEach(sheetNames::add);
        for (String name : sheetNames) {
            Map<String, OutputType> headers = columns.getOrDefault(name, Map.of());
            List<Column> sheetColumns = new ArrayList<>();
            headers.forEach((header, output) -> sheetColumns.add(
                    new Column(header, output, mergeRules(rules.getOrDefault(name, Map.of()).getOrDefault(header, List.of())))));
            JsonNode options = sheetOptions.get(name);
            List<String> sortBy = options == null ? List.of() : readList(options, SORT_BY, false, n -> requireString(n, "sortBy entry"));
            for (String h : sortBy) {
                if (!headers.containsKey(h)) {
                    throw new InvalidExportTemplateException("sortBy references unknown header '" + h + "' in sheet " + name);
                }
            }
            boolean omit = options != null && options.has(OMIT_IF_EMPTY) && requireBoolean(options, OMIT_IF_EMPTY);
            List<Source> sources = sheetSources.get(name).stream().map(a -> declared.get(a).source()).toList();
            sheets.add(new Sheet(name, omit, sources, sortBy, sheetColumns));
        }
        return new ExportTemplateDefinition(
                version,
                requireText(node, "id"),
                requireText(node, TEMPLATE_VERSION),
                requireText(node, "name"),
                optionalText(node, FILE_NAME_PATTERN),
                sheets);
    }

    private static Map<String, Declared> readSources(JsonNode node) {
        requireObject(node, SOURCES);
        Map<String, Declared> out = new LinkedHashMap<>();
        node.fields().forEachRemaining(e -> out.put(e.getKey(), declaredFromJson(e.getValue())));
        for (Map.Entry<String, Declared> e : out.entrySet()) {
            checkNoCycle(e.getKey(), out);
        }
        return out;
    }

    private static Declared declaredFromJson(JsonNode node) {
        requireObject(node, SOURCE);
        if (!node.has(JOIN)) {
            return new Declared(sourceFromJson(node), null, null);
        }
        only(node, SOURCE, JOIN);
        JsonNode join = requireObject(node.get(JOIN), JOIN);
        only(join, JOIN, TOPTERM, "on");
        JsonNode on = requireObject(required(join, "on"), "on");
        only(on, "on", LOCAL_KEY, FOREIGN_KEY);
        String foreign = requireText(on, FOREIGN_KEY);
        if (!FOREIGN_KEY_ID.equals(foreign)) {
            throw new InvalidExportTemplateException("foreign_key must be 'id', got '" + foreign + "'");
        }
        return new Declared(null, requireText(join, TOPTERM), requireText(on, LOCAL_KEY));
    }

    private static void checkNoCycle(String alias, Map<String, Declared> declared) {
        Set<String> seen = new HashSet<>();
        String current = alias;
        while (declared.get(current) != null && declared.get(current).joined()) {
            if (!seen.add(current)) throw new InvalidExportTemplateException("Join cycle on source '" + alias + "'");
            current = declared.get(current).joinFrom();
            if (!declared.containsKey(current)) {
                throw new InvalidExportTemplateException("Join from unknown source '" + current + "'");
            }
        }
    }

    private static Map<String, List<String>> readRootConnections(JsonNode node, Map<String, Declared> declared) {
        Map<String, List<String>> out = new LinkedHashMap<>();
        // Un modèle sans aucune source déclarée n'a pas de racine : il ne porte que des feuilles vides.
        List<JsonNode> connections = declared.isEmpty() ? readList(node, ROOT_CONNECTIONS, false, n -> n) : readListNodes(node, ROOT_CONNECTIONS);
        for (JsonNode c : connections) {
            requireObject(c, "root connection");
            only(c, "root connection", TARGET_ROOT, SOURCE_TOPTERM);
            String sheet = requireText(c, TARGET_ROOT);
            requireSheetName(sheet);
            String alias = requireText(c, SOURCE_TOPTERM);
            Declared d = declared.get(alias);
            if (d == null) throw new InvalidExportTemplateException("Unknown source '" + alias + "'");
            if (d.joined()) throw new InvalidExportTemplateException("Source '" + alias + "' is joined: it cannot feed a sheet");
            List<String> aliases = out.computeIfAbsent(sheet, k -> new ArrayList<>());
            if (aliases.contains(alias)) {
                throw new InvalidExportTemplateException("Source '" + alias + "' feeds sheet '" + sheet + "' twice");
            }
            aliases.add(alias);
        }
        if (out.isEmpty() && !declared.isEmpty()) throw new InvalidExportTemplateException("'root_connections' cannot be empty");
        return out;
    }

    /**
     * Une feuille déclarée dans {@code schema_target} sans source dans {@code root_connections} est une
     * feuille sans ligne (ses en-têtes seulement) : le modèle la porte pour qu'on la branche plus tard.
     */
    private static void addSourcelessSheets(JsonNode schemaTarget, Map<String, List<String>> sheetSources) {
        requireObject(schemaTarget, SCHEMA_TARGET).fieldNames().forEachRemaining(target -> {
            int dot = target.indexOf('.');
            if (dot > 0) {
                String sheet = target.substring(0, dot);
                requireSheetName(sheet);
                sheetSources.putIfAbsent(sheet, new ArrayList<>());
            }
        });
    }

    /** Feuilles déclarées sans source ni colonne : le modèle les porte pour qu'on les remplisse plus tard. */
    private static void addEmptySheets(JsonNode node, Map<String, List<String>> sheetSources) {
        for (String name : readList(node, EMPTY_SHEETS, false, n -> requireString(n, "empty sheet name"))) {
            requireSheetName(name);
            sheetSources.putIfAbsent(name, new ArrayList<>());
        }
    }

    private static Map<String, JsonNode> readSheetOptions(JsonNode node, Map<String, List<String>> sheetSources) {
        Map<String, JsonNode> out = new LinkedHashMap<>();
        if (!node.has(SHEETS)) return out;
        requireObject(node.get(SHEETS), SHEETS).fields().forEachRemaining(e -> {
            if (!sheetSources.containsKey(e.getKey())) {
                throw new InvalidExportTemplateException("Options for unknown sheet '" + e.getKey() + "'");
            }
            requireObject(e.getValue(), "sheet options");
            only(e.getValue(), "sheet options", OMIT_IF_EMPTY, SORT_BY);
            out.put(e.getKey(), e.getValue());
        });
        return out;
    }

    private static Map<String, Map<String, OutputType>> readSchemaTarget(JsonNode node, Map<String, List<String>> sheetSources) {
        Map<String, Map<String, OutputType>> out = new LinkedHashMap<>();
        requireObject(node, SCHEMA_TARGET).fields().forEachRemaining(e -> {
            String[] target = splitTarget(e.getKey(), sheetSources);
            JsonNode column = requireObject(e.getValue(), "schema_target entry");
            only(column, "schema_target entry", "type");
            OutputType type = column.has("type")
                    ? enumValue(OutputType.class, requireText(column, "type").toUpperCase(Locale.ROOT), "type")
                    : OutputType.TEXT;
            out.computeIfAbsent(target[0], k -> new LinkedHashMap<>()).put(target[1], type);
        });
        return out;
    }

    /** Feuilles et colonnes dans l'ordre de {@code target_order} ; ce qu'il ne cite pas suit. */
    private static Map<String, Map<String, OutputType>> ordered(Map<String, Map<String, OutputType>> columns,
                                                              List<String> order) {
        Map<String, Map<String, OutputType>> out = new LinkedHashMap<>();
        for (String target : order) {
            int dot = target.indexOf('.');
            String sheet = dot > 0 ? target.substring(0, dot) : "";
            OutputType type = columns.getOrDefault(sheet, Map.of()).get(target.substring(dot + 1));
            if (type == null) {
                throw new InvalidExportTemplateException("'target_order' cites unknown target '" + target + "'");
            }
            out.computeIfAbsent(sheet, k -> new LinkedHashMap<>()).put(target.substring(dot + 1), type);
        }
        columns.forEach((sheet, headers) -> headers.forEach((header, type) ->
                out.computeIfAbsent(sheet, k -> new LinkedHashMap<>()).putIfAbsent(header, type)));
        return out;
    }

    private static String[] splitTarget(String target, Map<String, List<String>> sheetSources) {
        int dot = target.indexOf('.');
        if (dot <= 0 || dot == target.length() - 1) {
            throw new InvalidExportTemplateException("Invalid target '" + target + "' (expected 'Sheet.Column')");
        }
        String sheet = target.substring(0, dot);
        if (!sheetSources.containsKey(sheet)) {
            throw new InvalidExportTemplateException("Target '" + target + "' refers to an unknown sheet");
        }
        return new String[]{sheet, target.substring(dot + 1)};
    }

    private static Map<String, Map<String, List<Rule>>> readFields(JsonNode node, Map<String, Declared> declared,
                                                                    Map<String, List<String>> sheetSources,
                                                                    Map<String, Map<String, OutputType>> columns) {
        Map<String, Map<String, List<Rule>>> out = new LinkedHashMap<>();
        Set<String> covered = new HashSet<>();
        if (!node.isArray()) throw new InvalidExportTemplateException("'fields' must be an array");
        for (JsonNode f : node) {
            requireObject(f, "field entry");
            only(f, "field entry", TARGET, SOURCE, FIELD, LIST, SPLIT, UNIT, FORMAT, VALUES, CONSTANT, CONCAT, "status");
            String target = requireText(f, TARGET);
            String[] t = splitTarget(target, sheetSources);
            if (!columns.getOrDefault(t[0], Map.of()).containsKey(t[1])) {
                throw new InvalidExportTemplateException("Target '" + target + "' is not in schema_target");
            }
            Resolved resolved = resolve(requireText(f, SOURCE), declared);
            int index = sheetSources.get(t[0]).indexOf(resolved.primary());
            if (index < 0) {
                throw new InvalidExportTemplateException("Source '" + resolved.primary() + "' does not feed sheet '" + t[0] + "'");
            }
            if (!covered.add(target + "\u0000" + index)) {
                throw new InvalidExportTemplateException("Several fields target '" + target + "' from the same source");
            }
            out.computeIfAbsent(t[0], k -> new LinkedHashMap<>()).computeIfAbsent(t[1], k -> new ArrayList<>())
                    .add(ruleFromEntry(f, resolved, declared, List.of(index)));
        }
        return out;
    }

    /** The options that shape the value read from a field: a constant or a concat takes none. */
    private static void requireNoFieldOption(JsonNode f) {
        for (String option : List.of(LIST, SPLIT, UNIT)) {
            if (f.has(option)) {
                throw new InvalidExportTemplateException("'" + option + "' only applies to a 'field' entry");
            }
        }
        if (f.has(FORMAT) || f.has(VALUES)) {
            throw new InvalidExportTemplateException("'format' and 'values' only apply to a 'field' entry");
        }
    }

    private static Rule ruleFromEntry(JsonNode f, Resolved resolved, Map<String, Declared> declared, List<Integer> sources) {
        boolean hasField = f.has(FIELD);
        boolean hasConstant = f.has(CONSTANT);
        boolean hasConcat = f.has(CONCAT);
        if ((hasField ? 1 : 0) + (hasConstant ? 1 : 0) + (hasConcat ? 1 : 0) != 1) {
            throw new InvalidExportTemplateException("A field entry needs exactly one of 'field', 'constant' or 'concat'");
        }
        if (!hasField) {
            requireNoFieldOption(f);
        }
        if (hasField) {
            return new DirectRule(sources, fieldFromJson(f.get(FIELD)), resolved.path(), listOptions(f.get(LIST)),
                    splitOptions(f.get(SPLIT)), optionalText(f, UNIT), optionalText(f, FORMAT), values(f.get(VALUES)));
        }
        if (hasConstant) {
            if (!resolved.path().isEmpty()) {
                throw new InvalidExportTemplateException("A constant must use a primary source");
            }
            return new ConstantRule(sources, requireString(f.get(CONSTANT), CONSTANT));
        }
        if (!resolved.path().isEmpty()) {
            throw new InvalidExportTemplateException("A concat must use a primary source");
        }
        JsonNode concat = requireObject(f.get(CONCAT), CONCAT);
        only(concat, CONCAT, SEPARATOR, LABEL_SEPARATOR, PARTS);
        return new ConcatRule(
                sources,
                readList(concat, PARTS, true, p -> partFromJson(p, resolved.primary(), declared)),
                concat.has(SEPARATOR) ? requireString(concat.get(SEPARATOR), SEPARATOR) : "",
                concat.has(LABEL_SEPARATOR) ? requireString(concat.get(LABEL_SEPARATOR), LABEL_SEPARATOR) : DEFAULT_LABEL_SEPARATOR);
    }

    /** Remonte les jointures d'une source jusqu'à sa source primaire, en collectant les navigations. */
    private static Resolved resolve(String alias, Map<String, Declared> declared) {
        Declared d = declared.get(alias);
        if (d == null) throw new InvalidExportTemplateException("Unknown source '" + alias + "'");
        LinkedList<String> path = new LinkedList<>();
        String current = alias;
        while (declared.get(current).joined()) {
            path.addFirst(declared.get(current).joinKey());
            current = declared.get(current).joinFrom();
        }
        return new Resolved(current, List.copyOf(path));
    }

    private static Source sourceFromJson(JsonNode node) {
        String kind = requireText(node, KIND);
        return switch (kind) {
            case "ENTITY" -> {
                only(node, SOURCE, KIND, ENTITY, TYPES);
                yield new EntitySource(
                        enumValue(EntityKind.class, requireText(node, ENTITY), ENTITY),
                        readList(node, TYPES, false, ExportTemplateJson::conceptFromJson));
            }
            case "PROJECT" -> {
                only(node, SOURCE, KIND);
                yield new ProjectSource();
            }
            case "TECHNICAL" -> {
                only(node, SOURCE, KIND, "key");
                yield new TechnicalSource(requireText(node, "key"));
            }
            case "TABLE" -> {
                only(node, SOURCE, KIND, "name");
                yield new TableSource(requireText(node, "name"));
            }
            default -> throw new InvalidExportTemplateException("Unknown source kind: " + kind);
        };
    }

    private static ConceptRef conceptFromJson(JsonNode node) {
        requireObject(node, CONCEPT);
        only(node, CONCEPT, THESAURUS, "id", "uri");
        return new ConceptRef(requireText(node, THESAURUS), requireText(node, "id"), optionalText(node, "uri"));
    }

    @Nullable
    private static SplitOptions splitOptions(@Nullable JsonNode node) {
        if (node == null || node.isNull()) return null;
        requireObject(node, SPLIT);
        only(node, SPLIT, SEPARATOR, PART);
        int part = node.path(PART).asInt(0);
        if (part < 1) throw new InvalidExportTemplateException("'part' starts at 1");
        return new SplitOptions(requireString(node.get(SEPARATOR), SEPARATOR), part);
    }

    private static Map<String, String> values(@Nullable JsonNode node) {
        if (node == null || node.isNull()) return Map.of();
        Map<String, String> out = new LinkedHashMap<>();
        requireObject(node, VALUES).fields().forEachRemaining(e -> out.put(e.getKey(), requireString(e.getValue(), VALUES)));
        return out;
    }

    private static ListOptions listOptions(@Nullable JsonNode node) {
        if (node == null || node.isNull()) return null;
        requireObject(node, LIST);
        only(node, LIST, SEPARATOR, SORTED);
        return new ListOptions(
                requireString(required(node, SEPARATOR), SEPARATOR),
                node.has(SORTED) && requireBoolean(node, SORTED));
    }

    private static ConcatPart partFromJson(JsonNode node, String primary, Map<String, Declared> declared) {
        requireObject(node, "part");
        only(node, "part", LABEL, LITERAL, SOURCE, FIELD);
        boolean hasField = node.has(FIELD);
        boolean hasLiteral = node.has(LITERAL);
        if (hasField == hasLiteral) {
            throw new InvalidExportTemplateException("A concat part needs exactly one of 'field' or 'literal'");
        }
        if (hasLiteral && node.has(SOURCE)) {
            throw new InvalidExportTemplateException("A literal concat part cannot have a source");
        }
        List<String> path = List.of();
        if (hasField) {
            Resolved resolved = resolve(requireText(node, SOURCE), declared);
            if (!resolved.primary().equals(primary)) {
                throw new InvalidExportTemplateException("A concat part must come from the same primary source as its field entry");
            }
            path = resolved.path();
        }
        return new ConcatPart(
                optionalText(node, LABEL),
                hasLiteral ? requireString(node.get(LITERAL), LITERAL) : null,
                hasField ? fieldFromJson(node.get(FIELD)) : null,
                path);
    }

    private static FieldRef fieldFromJson(JsonNode node) {
        if (node.isTextual()) {
            if (node.textValue().isBlank()) throw new InvalidExportTemplateException("A field name cannot be blank");
            return new NameField(node.textValue());
        }
        requireObject(node, FIELD);
        if (node.has(CONCEPT)) {
            only(node, FIELD, CONCEPT, PROPERTY);
            String property = node.has(PROPERTY) ? requireText(node, PROPERTY) : null;
            if (property != null && !ConceptField.MEASUREMENT_PROPERTIES.contains(property)
                    && !ConceptField.ADDRESS_PROPERTIES.contains(property)
                    && !ConceptField.GEOMETRY_PROPERTIES.contains(property)) {
                throw new InvalidExportTemplateException("Unknown field property '" + property + "'");
            }
            return new ConceptField(conceptFromJson(node.get(CONCEPT)), property);
        }
        if (node.has(COLUMN)) {
            only(node, FIELD, COLUMN);
            return new ColumnField(requireText(node, COLUMN));
        }
        throw new InvalidExportTemplateException("A field needs 'concept' or 'column' (or a name)");
    }

    /** Fusionne les règles identiques à leurs sources près (une entrée du fil = une source). */
    private static List<Rule> mergeRules(List<Rule> rules) {
        List<Rule> out = new ArrayList<>();
        for (Rule rule : rules) {
            int same = -1;
            for (int i = 0; i < out.size() && same < 0; i++) {
                if (withSources(out.get(i), List.of()).equals(withSources(rule, List.of()))) same = i;
            }
            if (same < 0) {
                out.add(rule);
            } else {
                List<Integer> merged = new ArrayList<>(out.get(same).sources());
                merged.addAll(rule.sources());
                out.set(same, withSources(out.get(same), merged.stream().sorted().toList()));
            }
        }
        return out;
    }

    private static Rule withSources(Rule rule, List<Integer> sources) {
        if (rule instanceof DirectRule r) return new DirectRule(sources, r.field(), r.path(), r.list(), r.split(), r.unit(), r.format(), r.values());
        if (rule instanceof ConstantRule r) return new ConstantRule(sources, r.value());
        ConcatRule r = (ConcatRule) rule;
        return new ConcatRule(sources, r.parts(), r.separator(), r.labelSeparator());
    }

    // ------------------------------------------------------------------ utilitaires

    private static List<JsonNode> readListNodes(JsonNode parent, String key) {
        return readList(parent, key, true, n -> n);
    }

    private static <T> List<T> readList(JsonNode parent, String key, boolean nonEmpty, java.util.function.Function<JsonNode, T> reader) {
        JsonNode array = parent.get(key);
        if (array == null || array.isNull()) {
            if (nonEmpty) throw new InvalidExportTemplateException("Missing '" + key + "'");
            return List.of();
        }
        if (!array.isArray()) throw new InvalidExportTemplateException("'" + key + "' must be an array");
        if (nonEmpty && array.isEmpty()) throw new InvalidExportTemplateException("'" + key + "' cannot be empty");
        return StreamSupport.stream(array.spliterator(), false).map(reader).toList();
    }

    private static void only(JsonNode node, String what, String... allowed) {
        Set<String> ok = Set.of(allowed);
        node.fieldNames().forEachRemaining(name -> {
            if (!ok.contains(name)) throw new InvalidExportTemplateException("Unknown property '" + name + "' in " + what);
        });
    }

    private static JsonNode requireObject(@Nullable JsonNode node, String what) {
        if (node == null || !node.isObject()) throw new InvalidExportTemplateException("Expected an object for " + what);
        return node;
    }

    private static JsonNode required(JsonNode node, String key) {
        JsonNode v = node.get(key);
        if (v == null || v.isNull()) throw new InvalidExportTemplateException("Missing '" + key + "'");
        return v;
    }

    private static String requireString(JsonNode node, String what) {
        if (!node.isTextual()) throw new InvalidExportTemplateException("Expected a string for " + what);
        return node.textValue();
    }

    private static String requireText(JsonNode node, String key) {
        String s = requireString(required(node, key), key);
        if (s.isBlank()) throw new InvalidExportTemplateException("'" + key + "' cannot be blank");
        return s;
    }

    @Nullable
    private static String optionalText(JsonNode node, String key) {
        JsonNode v = node.get(key);
        return v == null || v.isNull() ? null : requireString(v, key);
    }

    private static int requireInt(JsonNode node, String key) {
        JsonNode v = required(node, key);
        if (!v.isInt()) throw new InvalidExportTemplateException("Expected an integer for " + key);
        return v.intValue();
    }

    private static boolean requireBoolean(JsonNode node, String key) {
        JsonNode v = node.get(key);
        if (v == null || !v.isBoolean()) throw new InvalidExportTemplateException("Expected a boolean for " + key);
        return v.booleanValue();
    }

    private static <E extends Enum<E>> E enumValue(Class<E> type, String value, String what) {
        try {
            return Enum.valueOf(type, value);
        } catch (IllegalArgumentException e) {
            throw new InvalidExportTemplateException("Unknown " + what + ": " + value, e);
        }
    }
}
