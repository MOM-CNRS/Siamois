package fr.siamois.ui.bean.settings.exporttemplate;

import fr.siamois.domain.models.exporttemplate.ExportTemplateDefinition;
import fr.siamois.domain.models.exporttemplate.ExportTemplateDefinition.*;
import lombok.Getter;
import lombok.Setter;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Copie modifiable d'un {@link ExportTemplateDefinition} pour les formulaires de l'éditeur : les
 * records de la définition sont immuables, et un formulaire a besoin de setters et de valeurs
 * textuelles. {@link #from} et {@link #toDefinition} font l'aller-retour sans perte.
 *
 * <p>Un champ est désigné dans le formulaire par une clé texte : {@code "thesaurus|id|uri"} pour un
 * concept, le nom de la colonne pour une colonne de table technique (voir {@link EditField}).
 */
@Getter
@Setter
public class ExportTemplateEditModel implements Serializable {

    public static final String KIND_ENTITY = "ENTITY";
    public static final String KIND_PROJECT = "PROJECT";
    public static final String KIND_TECHNICAL = "TECHNICAL";
    /** Source du cœur commun, conservée telle quelle : l'éditeur ne la crée pas. */
    public static final String KIND_TABLE = "TABLE";
    public static final String RULE_DIRECT = "DIRECT";
    public static final String RULE_CONSTANT = "CONSTANT";
    public static final String RULE_CONCAT = "CONCAT";
    public static final String FIELD_CONCEPT = "CONCEPT";
    public static final String FIELD_COLUMN = "COLUMN";
    public static final String FIELD_NAME = "NAME";

    private static final String KEY_SEPARATOR = "|";
    private static final String DEFAULT_LIST_SEPARATOR = " & ";
    private static final String DEFAULT_LABEL_SEPARATOR = ": ";

    private int schemaVersion = ExportTemplateDefinition.CURRENT_SCHEMA_VERSION;
    private String id;
    private String version;
    private String name;
    private String fileNamePattern;
    private List<EditSheet> sheets = new ArrayList<>();

    @Getter
    @Setter
    public static class EditSheet implements Serializable {
        private String name;
        private boolean omitIfEmpty;
        private List<EditSource> sources = new ArrayList<>();
        private List<String> sortBy = new ArrayList<>();
        private List<EditColumn> columns = new ArrayList<>();
    }

    @Getter
    @Setter
    public static class EditSource implements Serializable {
        private String kind = KIND_PROJECT;
        private String entity;
        private String technicalKey;
        private String tableName;
        /** Types (concepts) sous forme de clés {@code "thesaurus|id|uri"}. */
        private List<String> typeKeys = new ArrayList<>();
    }

    @Getter
    @Setter
    public static class EditColumn implements Serializable {
        private String header;
        private String output = OutputType.TEXT.name();
        private List<EditRule> rules = new ArrayList<>();
    }

    /** Champ édité : un concept ({@code key = "thesaurus|id|uri"}) ou une colonne technique ({@code key = nom}). */
    @Getter
    @Setter
    public static class EditField implements Serializable {
        private String kind = FIELD_CONCEPT;
        private String key;
        /** Propriété imbriquée d'une mesure ({@code unit}, {@code comment}) ; vide = la valeur. */
        private String property;
    }


    /** Séparateur des trois morceaux d'un choix de champ : chemin, clé du champ, propriété de mesure. */
    public static final String CHOICE_SEPARATOR = "::";

    /** Choix de champ d'une liste déroulante : {@code chemin::clé::propriété} (chemin = navigations séparées par des virgules). */
    public static String choiceOf(String path, EditField field) {
        if (field == null || field.getKey() == null || field.getKey().isBlank()) {
            return "";
        }
        return (path == null ? "" : path) + CHOICE_SEPARATOR + field.getKey() + CHOICE_SEPARATOR
                + (field.getProperty() == null ? "" : field.getProperty());
    }

    /** @return {chemin, clé, propriété} d'un choix ; trois chaînes vides pour un choix vide */
    public static String[] splitChoice(String choice) {
        if (choice == null || choice.isBlank()) {
            return new String[]{"", "", ""};
        }
        String[] parts = choice.split(CHOICE_SEPARATOR, -1);
        return parts.length == 3 ? parts : new String[]{"", "", ""};
    }

    @Getter
    @Setter
    public static class EditRule implements Serializable {
        private String type = RULE_DIRECT;
        /** Indices de sources ciblés, en texte pour les cases à cocher ; vide = toutes. */
        private List<String> sources = new ArrayList<>();
        private EditField field = new EditField();
        /** Navigations séparées par des virgules. */
        private String path = "";
        private boolean list;
        private String listSeparator = DEFAULT_LIST_SEPARATOR;
        private boolean listSorted;
        /** Réglages que l'éditeur ne montre pas : conservés tels quels à l'enregistrement. */
        private SplitOptions split;
        private String unit;
        private String format;
        /** Table de correspondance : texte lu → texte écrit. */
        private java.util.Map<String, String> values = new java.util.LinkedHashMap<>();
        private String constantValue = "";
        private List<EditPart> parts = new ArrayList<>();
        private String separator = "";
        private String labelSeparator = DEFAULT_LABEL_SEPARATOR;

        public String getPersonFormat() {
            return format == null ? DirectRule.DEFAULT_PERSON_FORMAT : format;
        }

        /** Vide ou égal au défaut : rien à écrire dans le modèle. */
        public void setPersonFormat(String pattern) {
            format = pattern == null || pattern.isBlank() || DirectRule.DEFAULT_PERSON_FORMAT.equals(pattern) ? null : pattern;
        }

        public String getTrueValue() {
            return values.get("true");
        }

        public void setTrueValue(String text) {
            setValue("true", text);
        }

        public String getFalseValue() {
            return values.get("false");
        }

        public void setFalseValue(String text) {
            setValue("false", text);
        }

        private void setValue(String read, String written) {
            if (written == null || written.isBlank()) {
                values.remove(read);
            } else {
                values.put(read, written);
            }
        }

        public String getFieldChoice() {
            return choiceOf(path, field);
        }

        public void setFieldChoice(String choice) {
            String[] p = splitChoice(choice);
            path = p[0];
            field.setKey(p[1].isEmpty() ? null : p[1]);
            field.setProperty(p[2].isEmpty() ? null : p[2]);
        }
    }

    @Getter
    @Setter
    public static class EditPart implements Serializable {
        private String label;
        /** Vrai pour un texte littéral ({@code field} est alors ignoré), même si le texte saisi est vide. */
        private boolean literalPart;
        private String literal;
        private EditField field = new EditField();
        private String path = "";

        public String getFieldChoice() {
            return choiceOf(path, field);
        }

        public void setFieldChoice(String choice) {
            String[] p = splitChoice(choice);
            path = p[0];
            field.setKey(p[1].isEmpty() ? null : p[1]);
            field.setProperty(p[2].isEmpty() ? null : p[2]);
        }
    }

    // ------------------------------------------------------------------ définition -> formulaire

    public static ExportTemplateEditModel from(ExportTemplateDefinition d) {
        ExportTemplateEditModel m = new ExportTemplateEditModel();
        m.schemaVersion = d.schemaVersion();
        m.id = d.id();
        m.version = d.version();
        m.name = d.name();
        m.fileNamePattern = d.fileNamePattern();
        d.sheets().forEach(s -> m.sheets.add(sheetFrom(s)));
        return m;
    }

    private static EditSheet sheetFrom(Sheet s) {
        EditSheet e = new EditSheet();
        e.name = s.name();
        e.omitIfEmpty = s.omitIfEmpty();
        e.sortBy = new ArrayList<>(s.sortBy());
        s.sources().forEach(src -> e.sources.add(sourceFrom(src)));
        s.columns().forEach(c -> e.columns.add(columnFrom(c)));
        targetEachType(e);
        return e;
    }

    /**
     * Une source d'entité à plusieurs types se cible type par type (« i:type ») : un mapping qui visait la source
     * entière (« i ») vise désormais chacun de ses types, ce qui revient au même à l'export.
     */
    private static void targetEachType(EditSheet sheet) {
        for (int i = 0; i < sheet.sources.size(); i++) {
            EditSource src = sheet.sources.get(i);
            if (!KIND_ENTITY.equals(src.kind) || src.typeKeys.size() < 2) {
                continue;
            }
            String whole = String.valueOf(i);
            List<String> perType = src.typeKeys.stream().map(key -> whole + ":" + key).toList();
            for (EditColumn column : sheet.columns) {
                for (EditRule rule : column.rules) {
                    if (rule.sources.remove(whole)) {
                        rule.sources.addAll(perType);
                    }
                }
            }
        }
    }

    private static EditSource sourceFrom(Source source) {
        EditSource e = new EditSource();
        if (source instanceof EntitySource s) {
            e.kind = KIND_ENTITY;
            e.entity = s.entity().name();
            s.types().forEach(t -> e.typeKeys.add(keyOf(t)));
        } else if (source instanceof TechnicalSource s) {
            e.kind = KIND_TECHNICAL;
            e.technicalKey = s.key();
        } else if (source instanceof TableSource s) {
            e.kind = KIND_TABLE;
            e.tableName = s.name();
        } else {
            e.kind = KIND_PROJECT;
        }
        return e;
    }

    private static EditColumn columnFrom(Column c) {
        EditColumn e = new EditColumn();
        e.header = c.header();
        e.output = c.output().name();
        c.rules().forEach(r -> e.rules.add(ruleFrom(r)));
        return e;
    }

    private static EditRule ruleFrom(Rule rule) {
        EditRule e = new EditRule();
        rule.sources().forEach(i -> e.sources.add(String.valueOf(i)));
        if (rule instanceof DirectRule r) {
            e.split = r.split();
            e.unit = r.unit();
            e.format = r.format();
            e.values = new java.util.LinkedHashMap<>(r.values());
            e.type = RULE_DIRECT;
            e.field = fieldFrom(r.field());
            e.path = String.join(",", r.path());
            if (r.list() != null) {
                e.list = true;
                e.listSeparator = r.list().separator();
                e.listSorted = r.list().sorted();
            }
        } else if (rule instanceof ConstantRule r) {
            e.type = RULE_CONSTANT;
            e.constantValue = r.value();
        } else if (rule instanceof ConcatRule r) {
            e.type = RULE_CONCAT;
            e.separator = r.separator();
            e.labelSeparator = r.labelSeparator();
            r.parts().forEach(p -> e.parts.add(partFrom(p)));
        }
        return e;
    }

    private static EditPart partFrom(ConcatPart p) {
        EditPart e = new EditPart();
        e.label = p.label();
        e.literalPart = p.literal() != null;
        e.literal = p.literal();
        if (p.field() != null) e.field = fieldFrom(p.field());
        e.path = String.join(",", p.path());
        return e;
    }

    private static EditField fieldFrom(FieldRef f) {
        EditField e = new EditField();
        if (f instanceof ConceptField c) {
            e.kind = FIELD_CONCEPT;
            e.key = keyOf(c.concept());
            e.property = c.property();
        } else if (f instanceof NameField n) {
            e.kind = FIELD_NAME;
            e.key = n.name();
        } else {
            e.kind = FIELD_COLUMN;
            e.key = ((ColumnField) f).name();
        }
        return e;
    }

    // ------------------------------------------------------------------ formulaire -> définition

    public ExportTemplateDefinition toDefinition() {
        return new ExportTemplateDefinition(schemaVersion, id, version, name, blankToNull(fileNamePattern),
                sheets.stream().map(ExportTemplateEditModel::sheetTo).toList());
    }

    /** Définition pour l'aperçu : les règles encore incomplètes (champ pas choisi) sont ignorées au lieu de faire échouer le calcul. */
    public ExportTemplateDefinition toPreviewDefinition() {
        return new ExportTemplateDefinition(schemaVersion, id, version, name, blankToNull(fileNamePattern),
                sheets.stream().map(s -> {
                    Map<String, List<Integer>> map = tokenIndexes(s);
                    return new Sheet(s.name, s.omitIfEmpty, expandedSources(s), List.copyOf(s.sortBy),
                            s.columns.stream().map(c -> previewColumnTo(c, map)).toList());
                }).toList());
    }

    private static Column previewColumnTo(EditColumn c, Map<String, List<Integer>> map) {
        return new Column(c.header, OutputType.valueOf(c.output),
                c.rules.stream().filter(ExportTemplateEditModel::isComplete).map(r -> ruleTo(r, map)).toList());
    }

    private static boolean isComplete(EditRule r) {
        return switch (r.type) {
            case RULE_CONSTANT -> true;
            case RULE_CONCAT -> r.parts.stream().allMatch(p -> p.isLiteralPart() || hasField(p.field));
            default -> hasField(r.field);
        };
    }

    private static boolean hasField(EditField f) {
        if (f == null || f.key == null || f.key.isBlank()) {
            return false;
        }
        if (!FIELD_CONCEPT.equals(f.kind)) {
            return true;
        }
        try {
            refOf(f.key);
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    /** Copie profonde d'une feuille (par un aller-retour par la définition). */
    public static EditSheet copyOf(EditSheet sheet) {
        return sheetFrom(sheetTo(sheet));
    }

    private static Sheet sheetTo(EditSheet s) {
        Map<String, List<Integer>> map = tokenIndexes(s);
        return new Sheet(s.name, s.omitIfEmpty, expandedSources(s), List.copyOf(s.sortBy),
                s.columns.stream().map(c -> columnTo(c, map)).toList());
    }

    /**
     * Sources de la définition : une source d'entité filtrée sur plusieurs types est éclatée en une source par type,
     * pour qu'un mapping puisse cibler un type précis.
     */
    private static List<Source> expandedSources(EditSheet s) {
        List<Source> out = new ArrayList<>();
        for (EditSource src : s.sources) {
            if (KIND_ENTITY.equals(src.kind) && src.typeKeys.size() > 1) {
                for (String key : src.typeKeys) {
                    out.add(sourceTo(src, List.of(key)));
                }
            } else {
                out.add(sourceTo(src));
            }
        }
        return out;
    }

    /** Pour chaque cible de mapping (« i » ou « i:typeKey »), les positions correspondantes dans les sources éclatées. */
    private static Map<String, List<Integer>> tokenIndexes(EditSheet s) {
        Map<String, List<Integer>> map = new java.util.HashMap<>();
        int next = 0;
        for (int i = 0; i < s.sources.size(); i++) {
            EditSource src = s.sources.get(i);
            if (KIND_ENTITY.equals(src.kind) && src.typeKeys.size() > 1) {
                List<Integer> all = new ArrayList<>();
                for (String key : src.typeKeys) {
                    map.put(i + ":" + key, List.of(next));
                    all.add(next++);
                }
                map.put(String.valueOf(i), all);
            } else {
                map.put(String.valueOf(i), List.of(next));
                if (src.typeKeys.size() == 1) {
                    map.put(i + ":" + src.typeKeys.get(0), List.of(next));
                }
                next++;
            }
        }
        return map;
    }

    private static Source sourceTo(EditSource s) {
        return sourceTo(s, s.typeKeys);
    }

    private static Source sourceTo(EditSource s, List<String> typeKeys) {
        return switch (s.kind) {
            case KIND_ENTITY -> {
                if (s.entity == null || s.entity.isBlank()) {
                    throw new IllegalArgumentException("An entity source needs an entity");
                }
                yield new EntitySource(EntityKind.valueOf(s.entity),
                        typeKeys.stream().map(ExportTemplateEditModel::refOf).toList());
            }
            case KIND_TECHNICAL -> new TechnicalSource(s.technicalKey);
            case KIND_TABLE -> new TableSource(s.tableName);
            default -> new ProjectSource();
        };
    }

    private static Column columnTo(EditColumn c, Map<String, List<Integer>> map) {
        return new Column(c.header, OutputType.valueOf(c.output), c.rules.stream().map(r -> ruleTo(r, map)).toList());
    }

    private static Rule ruleTo(EditRule r, Map<String, List<Integer>> map) {
        List<Integer> sources = r.sources.stream()
                .flatMap(t -> map.getOrDefault(t, List.of(Integer.valueOf(t.contains(":") ? t.substring(0, t.indexOf(':')) : t))).stream())
                .distinct().sorted().toList();
        return switch (r.type) {
            case RULE_CONSTANT -> new ConstantRule(sources, r.constantValue == null ? "" : r.constantValue);
            case RULE_CONCAT -> new ConcatRule(sources, r.parts.stream().map(ExportTemplateEditModel::partTo).toList(),
                    r.separator == null ? "" : r.separator,
                    r.labelSeparator == null ? DEFAULT_LABEL_SEPARATOR : r.labelSeparator);
            default -> new DirectRule(sources, fieldTo(r.field), pathOf(r.path), listOptionsOf(r),
                    r.split, r.unit, r.format, java.util.Map.copyOf(r.values));
        };
    }

    private static ListOptions listOptionsOf(EditRule r) {
        if (!r.list) {
            return null;
        }
        return new ListOptions(r.listSeparator == null ? DEFAULT_LIST_SEPARATOR : r.listSeparator, r.listSorted);
    }

    private static ConcatPart partTo(EditPart p) {
        if (p.isLiteralPart()) {
            return new ConcatPart(blankToNull(p.label), p.literal == null ? "" : p.literal, null, List.of());
        }
        return new ConcatPart(blankToNull(p.label), null, fieldTo(p.field), pathOf(p.path));
    }

    private static FieldRef fieldTo(EditField f) {
        if (FIELD_COLUMN.equals(f.kind)) {
            return new ColumnField(f.key);
        }
        if (FIELD_NAME.equals(f.kind)) {
            return new NameField(f.key);
        }
        return new ConceptField(refOf(f.key), f.property == null || f.property.isBlank() ? null : f.property);
    }

    // ------------------------------------------------------------------ copie

    /** Copie profonde d'une règle, pour l'éditer dans le tiroir sans toucher au modèle avant « Appliquer ». */
    public static EditRule copyOf(EditRule rule) {
        EditRule c = new EditRule();
        c.setType(rule.getType());
        c.setSources(new ArrayList<>(rule.getSources()));
        c.setField(copyOf(rule.getField()));
        c.setPath(rule.getPath());
        c.setList(rule.isList());
        c.setListSeparator(rule.getListSeparator());
        c.setListSorted(rule.isListSorted());
        c.setSplit(rule.getSplit());
        c.setUnit(rule.getUnit());
        c.setFormat(rule.getFormat());
        c.setValues(new java.util.LinkedHashMap<>(rule.getValues()));
        c.setConstantValue(rule.getConstantValue());
        c.setSeparator(rule.getSeparator());
        c.setLabelSeparator(rule.getLabelSeparator());
        for (EditPart p : rule.getParts()) {
            EditPart pc = new EditPart();
            pc.setLabel(p.getLabel());
            pc.setLiteralPart(p.isLiteralPart());
            pc.setLiteral(p.getLiteral());
            pc.setField(copyOf(p.getField()));
            pc.setPath(p.getPath());
            c.getParts().add(pc);
        }
        return c;
    }

    private static EditField copyOf(EditField f) {
        EditField c = new EditField();
        c.setKind(f.getKind());
        c.setKey(f.getKey());
        c.setProperty(f.getProperty());
        return c;
    }

    // ------------------------------------------------------------------ clés et chemins

    /** {@code "thesaurus|id|uri"} (uri vide si absente). */
    public static String keyOf(ConceptRef ref) {
        return ref.thesaurusId() + KEY_SEPARATOR + ref.conceptId() + KEY_SEPARATOR + (ref.uri() == null ? "" : ref.uri());
    }

    public static ConceptRef refOf(String key) {
        String[] parts = key == null ? new String[0] : key.split("\\|", 3);
        if (parts.length < 2 || parts[0].isBlank() || parts[1].isBlank()) {
            throw new IllegalArgumentException("Invalid concept key: " + key);
        }
        return new ConceptRef(parts[0], parts[1], parts.length > 2 && !parts[2].isBlank() ? parts[2] : null);
    }

    /** Navigations d'un chemin saisi à la main, séparées par des virgules. */
    public static List<String> pathOf(String path) {
        if (path == null || path.isBlank()) {
            return List.of();
        }
        return java.util.Arrays.stream(path.split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList();
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s;
    }
}
