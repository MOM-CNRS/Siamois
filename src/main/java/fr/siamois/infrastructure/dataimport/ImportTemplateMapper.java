package fr.siamois.infrastructure.dataimport;

import fr.siamois.domain.models.exporttemplate.ExportTemplateDefinition.FieldRef;
import fr.siamois.domain.models.exporttemplate.ExportTemplateDefinition.SplitOptions;
import fr.siamois.domain.models.exporttemplate.ExportTemplateDefinition.ListOptions;
import fr.siamois.domain.models.exporttemplate.ExportTemplateDefinition.ConcatPart;
import fr.siamois.domain.models.exporttemplate.ExportTemplateDefinition.ConcatRule;
import fr.siamois.domain.models.exporttemplate.ExportTemplateDefinition;
import fr.siamois.domain.models.exporttemplate.ExportTemplateDefinition.Column;
import fr.siamois.domain.models.exporttemplate.ExportTemplateDefinition.ConstantRule;
import fr.siamois.domain.models.exporttemplate.ExportTemplateDefinition.DirectRule;
import fr.siamois.domain.models.exporttemplate.ExportTemplateDefinition.NameField;
import fr.siamois.domain.models.exporttemplate.ExportTemplateDefinition.Rule;
import fr.siamois.domain.models.exporttemplate.ExportTemplateDefinition.Sheet;
import fr.siamois.domain.models.exporttemplate.ExportTemplateDefinition.Source;
import fr.siamois.domain.models.exporttemplate.ExportTemplateDefinition.TableSource;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static fr.siamois.infrastructure.dataimport.ImportSchema.EXPECTED_COLUMNS;
import static fr.siamois.infrastructure.dataimport.ImportSchema.META_SHEET;
import static fr.siamois.infrastructure.dataimport.ImportSchema.TABLE_LABELS;
import static fr.siamois.infrastructure.dataimport.ImportSchema.columnKey;
import static fr.siamois.infrastructure.dataimport.ImportSchema.tableIdOf;

/**
 * Lit un modèle d'import, qui est un modèle du langage de mapping v3 (voir {@code docs/mapping-description-langage.md})
 * lu dans le sens inverse de l'export : les sources sont les feuilles du fichier de la personne
 * ({@link TableSource}), les feuilles du modèle sont les tables SIAMOIS (leur libellé, par exemple
 * « Unité d'enregistrement »), les colonnes du modèle sont les en-têtes standard de l'import
 * ({@link ImportSchema#COLUMN_LABELS}) et chaque règle est un mapping direct d'une colonne du fichier
 * ({@link NameField}) vers cette colonne standard. Rien d'autre n'est accepté.
 *
 * <p>Un modèle d'import équivaut exactement à une feuille {@code _meta} : {@link #toSheetMetadata} produit le
 * {@link SheetMetadata} que les parseurs lisent déjà.
 */
public final class ImportTemplateMapper {

    private ImportTemplateMapper() {
        throw new UnsupportedOperationException();
    }

    /** Id du modèle « SIAMOIS standard » ; stable, il identifie le modèle d'une instance à l'autre. */
    public static final String STANDARD_ID = "siamois-import-standard";

    /** Tables lues par un import de projet, dans l'ordre du classeur modèle. */
    private static final List<String> PROJECT_TABLES = List.of(
            ImportSchema.CURRENT_PROJECT, ImportSchema.SPATIAL_UNIT, ImportSchema.SPATIAL_UNIT_REL, ImportSchema.RECORDING_UNIT,
            ImportSchema.RECORDING_REL, ImportSchema.STRATI_REL, ImportSchema.SPECIMEN, ImportSchema.PHASE,
            ImportSchema.CONTAINER, ImportSchema.DOCUMENT, ImportSchema.STUDY);

    /**
     * Le modèle « SIAMOIS standard » : chaque table sur sa feuille par défaut, chaque colonne sous son en-tête
     * par défaut. C'est l'équivalent de la feuille {@code _meta} du classeur modèle, et le point de départ pour
     * en dupliquer un.
     */
    public static ExportTemplateDefinition standardTemplate() {
        List<Sheet> sheets = new ArrayList<>();
        for (String tableId : PROJECT_TABLES) {
            List<Column> columns = new ArrayList<>();
            ImportSchema.COLUMN_LABELS.getOrDefault(tableId, Map.of()).values().stream()
                    .filter(header -> !isIgnoredInProject(header))
                    .forEach(header -> columns.add(new Column(header, ExportTemplateDefinition.OutputType.TEXT,
                            List.of(new DirectRule(List.of(), new NameField(header), List.of(), null)))));
            sheets.add(new Sheet(TABLE_LABELS.get(tableId), false,
                    List.of(new TableSource(ImportSchema.DEFAULT_SHEET_NAMES.get(tableId))), List.of(), columns));
        }
        return new ExportTemplateDefinition(ExportTemplateDefinition.CURRENT_SCHEMA_VERSION, STANDARD_ID, "1.0.0",
                "SIAMOIS standard", null, sheets);
    }

    /** Les tables qu'un import de projet lit, dans l'ordre du classeur modèle. */
    public static List<String> projectTables() {
        return PROJECT_TABLES;
    }

    /**
     * Les champs qu'une colonne du fichier peut alimenter dans une table : clé interne → libellé, les colonnes du
     * modèle d'abord (en-tête par défaut, dans l'ordre du classeur), puis les anciennes colonnes d'adresse (URI) que
     * l'import lit encore. Sans les colonnes Institution et Projet, ignorées dans un import de projet.
     */
    public static Map<String, String> assignableFields(String tableId) {
        Map<String, String> labels = ImportSchema.COLUMN_LABELS.getOrDefault(tableId, Map.of());
        Map<String, String> fields = new LinkedHashMap<>();
        labels.forEach((key, header) -> {
            if (!isIgnoredInProject(header)) {
                fields.put(key, header);
            }
        });
        for (String key : EXPECTED_COLUMNS.getOrDefault(tableId, List.of())) {
            if (!fields.containsKey(key) && !labels.containsKey(key)) {
                fields.put(key, key + " (ancien format)");
            }
        }
        return fields;
    }

    /** Les colonnes d'un fichier qu'un nom habituel de la table suffit à reconnaître : en-tête d'origine → clé interne. */
    public static Map<String, String> autoRecognize(String tableId, List<String> headers) {
        Map<String, String> recognized = new LinkedHashMap<>();
        List<String> expected = EXPECTED_COLUMNS.getOrDefault(tableId, List.of());
        for (String header : headers) {
            String key = columnKey(tableId, header);
            if (expected.contains(key)) {
                recognized.put(header, key);
            }
        }
        return recognized;
    }

    /**
     * Le mapping que la personne a composé à l'écran d'import : complet, il fait foi tel quel ({@link
     * SheetMetadata#exact()}). Chaque table du projet reçoit ses feuilles (aucune, si la personne n'en a pas
     * choisi : elle n'est alors pas cherchée sous son nom par défaut). Chaque colonne d'une feuille rattachée reçoit
     * le champ choisi, ou {@link ImportSchema#IGNORED_COLUMN} si elle n'en a pas.
     *
     * @param sheetTables   nom de feuille → identifiant de table ; vide ou absent = feuille non rattachée
     * @param columnFields  nom de feuille → (en-tête dans le fichier → clé interne du champ ; vide = colonne non lue)
     * @param sheetColumns  en-têtes d'origine de chaque feuille du fichier
     * @param retabled      feuilles dont la table a changé : leurs colonnes, choisies pour l'ancienne table, sont
     *                      reconnues de nouveau par leur nom habituel
     */
    public static SheetMetadata exactMapping(Map<String, String> sheetTables, Map<String, Map<String, String>> columnFields,
                                             Map<String, List<String>> sheetColumns, java.util.Set<String> retabled) {
        return exactMapping(sheetTables, columnFields, sheetColumns, retabled, Map.of());
    }

    /** @param sheetTypes nom de feuille → type donné aux lignes sans type ; ignoré si la table n'a pas de type */
    public static SheetMetadata exactMapping(Map<String, String> sheetTables, Map<String, Map<String, String>> columnFields,
                                             Map<String, List<String>> sheetColumns, java.util.Set<String> retabled,
                                             Map<String, String> sheetTypes) {
        return exactMapping(sheetTables, columnFields, sheetColumns, retabled, sheetTypes, Map.of());
    }

    /** @param rules nom de feuille → règles de ses colonnes ; ignorées pour une feuille dont la table a changé */
    public static SheetMetadata exactMapping(Map<String, String> sheetTables, Map<String, Map<String, String>> columnFields,
                                             Map<String, List<String>> sheetColumns, java.util.Set<String> retabled,
                                             Map<String, String> sheetTypes, Map<String, ColumnRules> rules) {
        Map<String, ColumnRules> kept = new HashMap<>();
        Map<String, String> types = new HashMap<>();
        Map<String, List<String>> tableToSheets = new LinkedHashMap<>();
        PROJECT_TABLES.forEach(table -> tableToSheets.put(table, new ArrayList<>()));
        Map<String, Map<String, String>> aliases = new HashMap<>();
        sheetColumns.forEach((sheet, headers) -> {
            String table = sheetTables.get(sheet);
            if (table == null || table.isBlank()) {
                return;
            }
            tableToSheets.computeIfAbsent(table, k -> new ArrayList<>()).add(sheet);
            Map<String, String> chosen = retabled.contains(sheet) ? autoRecognize(table, headers)
                    : columnFields.getOrDefault(sheet, Map.of());
            aliases.put(sheet, exactAliases(headers, chosen));
            ColumnRules sheetRules = rules.get(sheet);
            if (sheetRules != null && !sheetRules.isEmpty() && !retabled.contains(sheet)) {
                kept.put(sheet, sheetRules);
            }
            String type = sheetTypes.get(sheet);
            if (type != null && !type.isBlank() && ImportSchema.typeKeyOf(table) != null) {
                types.put(sheet, type.trim());
            }
        });
        return new SheetMetadata(tableToSheets, aliases, true, types, kept);
    }

    /** Every column of the sheet: the field chosen for it, or ignored. */
    private static Map<String, String> exactAliases(List<String> headers, Map<String, String> chosen) {
        Map<String, String> aliases = new HashMap<>();
        for (String header : headers) {
            String key = chosen.get(header);
            aliases.put(ExcelCellHelper.normalize(header), key == null || key.isBlank() ? ImportSchema.IGNORED_COLUMN : key);
        }
        return aliases;
    }

    /**
     * Le modèle qui décrit un mapping tel que l'écran d'import le montre : pour chaque feuille du fichier rattachée à
     * une table, les colonnes reconnues, sous leur en-tête d'origine. C'est le chemin inverse de
     * {@link #toSheetMetadata}.
     *
     * @param sheetColumns en-têtes d'origine de chaque feuille du fichier ({@link ImportResult#allSheetColumns()})
     */
    public static ExportTemplateDefinition fromSheetMetadata(SheetMetadata meta, Map<String, List<String>> sheetColumns,
                                                             String id, String name, String version) {
        List<Sheet> sheets = new ArrayList<>();
        for (String tableId : PROJECT_TABLES) {
            List<String> present = meta.tableToSheets().getOrDefault(tableId, List.of()).stream()
                    .map(n -> findSheet(sheetColumns, n))
                    .filter(java.util.Objects::nonNull)
                    .distinct()
                    .toList();
            if (!present.isEmpty()) {
                sheets.add(sheetOf(tableId, present, meta, sheetColumns));
            }
        }
        return new ExportTemplateDefinition(ExportTemplateDefinition.CURRENT_SCHEMA_VERSION, id, version, name, null, sheets);
    }

    private static Sheet sheetOf(String tableId, List<String> fileSheets, SheetMetadata meta,
                                 Map<String, List<String>> sheetColumns) {
        // en-tête standard → règles, dans l'ordre où les colonnes apparaissent
        Map<String, List<Rule>> rules = new LinkedHashMap<>();
        for (int i = 0; i < fileSheets.size(); i++) {
            addSheetRules(tableId, i, fileSheets.get(i), meta, sheetColumns, rules);
        }
        List<Column> columns = new ArrayList<>();
        rules.forEach((header, r) -> columns.add(new Column(header, ExportTemplateDefinition.OutputType.TEXT, r)));
        List<Rule> types = new ArrayList<>();
        for (int i = 0; i < fileSheets.size(); i++) {
            String type = meta.sheetTypes().get(fileSheets.get(i));
            if (type != null && ImportSchema.typeKeyOf(tableId) != null) {
                types.add(new ConstantRule(List.of(i), type));
            }
        }
        if (!types.isEmpty()) {
            columns.add(new Column(ImportSchema.DEFAULT_TYPE_HEADER, ExportTemplateDefinition.OutputType.TEXT, types));
        }
        List<Source> sources = fileSheets.stream().<Source>map(TableSource::new).toList();
        return new Sheet(TABLE_LABELS.get(tableId), false, sources, List.of(), columns);
    }

    /** Ce que les colonnes d'une feuille du fichier alimentent : une colonne, plusieurs réunies, ou une partie. */
    private static void addSheetRules(String tableId, int source, String fileSheet, SheetMetadata meta,
                                      Map<String, List<String>> sheetColumns, Map<String, List<Rule>> rules) {
        Map<String, String> aliases = meta.columnAliases().getOrDefault(fileSheet, Map.of());
        ColumnRules columnRules = meta.rules().getOrDefault(fileSheet, new ColumnRules(Map.of(), Map.of(), Map.of()));
        Map<String, List<String>> whole = new LinkedHashMap<>();
        Map<String, DirectRule> parts = new LinkedHashMap<>();
        for (String raw : sheetColumns.getOrDefault(fileSheet, List.of())) {
            String column = ExcelCellHelper.normalize(raw);
            ColumnRules.Split split = columnRules.splits().get(column);
            if (split != null) {
                addPartRules(parts, source, raw, split);
            }
            columnRules.wholeKeys(column, aliases)
                    .forEach(key -> whole.computeIfAbsent(key, k -> new ArrayList<>()).add(raw));
        }
        whole.forEach((key, raws) -> {
            Rule rule;
            if (raws.size() == 1) {
                String separator = columnRules.lists().get(ExcelCellHelper.normalize(raws.get(0)));
                rule = new DirectRule(List.of(source), new NameField(raws.get(0)), List.of(),
                        separator == null ? null : new ListOptions(separator, false), null,
                        columnRules.units().get(ExcelCellHelper.normalize(raws.get(0))));
            } else {
                rule = new ConcatRule(List.of(source),
                        raws.stream().map(raw -> new ConcatPart(null, null, new NameField(raw), List.of())).toList(),
                        columnRules.joins().getOrDefault(key, ColumnRules.defaultJoin(key)), ": ");
            }
            rules.computeIfAbsent(headerOf(tableId, key), k -> new ArrayList<>()).add(rule);
        });
        parts.forEach((key, rule) -> {
            if (!whole.containsKey(key)) {
                rules.computeIfAbsent(headerOf(tableId, key), k -> new ArrayList<>()).add(rule);
            }
        });
    }

    private static void addPartRules(Map<String, DirectRule> parts, int source, String raw, ColumnRules.Split split) {
        for (int p = 0; p < split.fields().size(); p++) {
            if (!split.fields().get(p).isEmpty()) {
                parts.putIfAbsent(split.fields().get(p), new DirectRule(List.of(source), new NameField(raw),
                        List.of(), null, new SplitOptions(split.separator(), p + 1)));
            }
        }
    }

    private static String headerOf(String tableId, String key) {
        return ImportSchema.COLUMN_LABELS.getOrDefault(tableId, Map.of()).getOrDefault(key, key);
    }

    /** Le nom de la feuille tel qu'il est dans le fichier ; POI retrouve une feuille sans tenir compte de la casse. */
    private static String findSheet(Map<String, List<String>> sheetColumns, String name) {
        return sheetColumns.keySet().stream().filter(n -> n.equalsIgnoreCase(name)).findFirst().orElse(null);
    }

    /** Les colonnes Institution et Projet sont ignorées dans un import de projet : le modèle ne les cite pas. */
    private static boolean isIgnoredInProject(String header) {
        return "Institution".equals(header) || "Projet".equals(header);
    }

    /**
     * Ce que la grammaire JSON ne peut pas voir : tables et colonnes cibles connues de l'import, sources
     * qui sont des feuilles de fichier, règles qui sont des mappings directs.
     *
     * @return les problèmes trouvés, chacun préfixé de son emplacement ; liste vide si le modèle est utilisable
     */
    public static List<String> check(ExportTemplateDefinition definition) {
        return check(definition, false);
    }

    /**
     * @param draft un brouillon peut être inachevé : une table sans feuille du fichier et une colonne sans colonne
     *              du fichier ne sont alors pas des problèmes (ce qui est branché doit rester valide)
     */
    public static List<String> check(ExportTemplateDefinition definition, boolean draft) {
        List<String> problems = new ArrayList<>();
        for (Sheet sheet : definition.sheets()) {
            checkSheet(sheet, draft, problems);
        }
        return problems;
    }

    private static void checkSheet(Sheet sheet, boolean draft, List<String> problems) {
        String tableId = tableIdOf(sheet.name());
        if (!TABLE_LABELS.containsKey(tableId)) {
            problems.add(sheet.name() + " : unknown SIAMOIS table");
            return;
        }
        if (sheet.sources().isEmpty() && !draft) {
            problems.add(sheet.name() + " : no sheet of the file feeds this table");
        }
        for (int i = 0; i < sheet.sources().size(); i++) {
            checkSource(sheet, i, problems);
        }
        for (Column column : sheet.columns()) {
            checkColumn(sheet, tableId, column, draft, problems);
        }
    }

    private static void checkSource(Sheet sheet, int index, List<String> problems) {
        String where = sheet.name() + " / source " + (index + 1);
        if (!(sheet.sources().get(index) instanceof TableSource(String name))) {
            problems.add(where + " : an import template reads sheets of a file (kind TABLE) only");
        } else if (name.isBlank() || META_SHEET.equalsIgnoreCase(name.trim())) {
            problems.add(where + " : invalid sheet name '" + name + "'");
        }
    }

    private static void checkColumn(Sheet sheet, String tableId, Column column, boolean draft, List<String> problems) {
        String where = sheet.name() + " / " + column.header();
        if (ImportSchema.DEFAULT_TYPE_HEADER.equals(column.header())) {
            checkDefaultType(where, tableId, column, problems);
            return;
        }
        if (!ProjectFieldKeys.isProjectField(column.header())
                && !EXPECTED_COLUMNS.getOrDefault(tableId, List.of()).contains(columnKey(tableId, column.header()))) {
            problems.add(where + " : unknown column of this table");
        }
        if (column.rules().isEmpty() && !draft) {
            problems.add(where + " : no column of the file is mapped to it");
        }
        for (Rule rule : column.rules()) {
            if (!readsFileColumns(rule)) {
                problems.add(where + " : only a direct mapping from columns of the file is supported");
            }
        }
    }

    private static boolean readsFileColumns(Rule rule) {
        if (rule instanceof DirectRule direct) {
            return direct.field() instanceof NameField && direct.path().isEmpty();
        }
        return rule instanceof ConcatRule concat && concat.parts().stream()
                .allMatch(part -> part.field() instanceof NameField && part.path().isEmpty()
                        && part.label() == null && part.literal() == null);
    }

    /** Le type par défaut d'une feuille : une valeur fixe, pour une table qui a un type. */
    private static void checkDefaultType(String where, String tableId, Column column, List<String> problems) {
        if (ImportSchema.typeKeyOf(tableId) == null) {
            problems.add(where + " : this table has no type");
        }
        if (!column.rules().stream().allMatch(ConstantRule.class::isInstance)) {
            problems.add(where + " : only a fixed value is supported");
        }
    }

    /**
     * Le mapping que décrit le modèle, au format que lisent les parseurs. Le modèle doit avoir passé
     * {@link #check}. Les colonnes que le modèle ne cite pas restent reconnues par leur nom habituel, comme
     * pour une feuille {@code _meta} qui ne les liste pas.
     */
    public static SheetMetadata toSheetMetadata(ExportTemplateDefinition definition) {
        Map<String, List<String>> tableToSheets = new LinkedHashMap<>();
        Map<String, Map<String, String>> columnAliases = new HashMap<>();
        Map<String, String> sheetTypes = new HashMap<>();
        Map<String, ColumnRules> rules = new HashMap<>();
        for (Sheet sheet : definition.sheets()) {
            String tableId = tableIdOf(sheet.name());
            List<String> names = sheet.sources().stream().map(ImportTemplateMapper::sheetNameOf).toList();
            List<String> known = tableToSheets.computeIfAbsent(tableId, k -> new ArrayList<>());
            names.stream().filter(n -> !known.contains(n)).forEach(known::add);
            for (Column column : sheet.columns()) {
                if (ImportSchema.DEFAULT_TYPE_HEADER.equals(column.header())) {
                    addTypes(names, column, sheetTypes);
                } else {
                    addAliases(tableId, names, column, columnAliases, rules);
                }
            }
        }
        rules.forEach((sheet, sheetRules) -> splitColumnsOnlyCopy(columnAliases.get(sheet), sheetRules));
        return new SheetMetadata(tableToSheets, columnAliases, false, sheetTypes, rules);
    }

    /** A split column has no field of its own: what also takes it whole is a copy, as the import screen holds it. */
    private static void splitColumnsOnlyCopy(Map<String, String> aliases, ColumnRules rules) {
        rules.splits().keySet().forEach(column -> {
            String own = aliases.put(column, ImportSchema.IGNORED_COLUMN);
            if (own != null && !ImportSchema.IGNORED_COLUMN.equals(own)) {
                rules.copies().computeIfAbsent(column, k -> new ArrayList<>()).add(0, own);
            }
        });
    }

    private static void addTypes(List<String> sheetNames, Column column, Map<String, String> sheetTypes) {
        for (Rule rule : column.rules()) {
            for (int index : targetsOf(rule, sheetNames)) {
                sheetTypes.put(sheetNames.get(index), ((ConstantRule) rule).value());
            }
        }
    }

    private static List<Integer> targetsOf(Rule rule, List<String> sheetNames) {
        return rule.sources().isEmpty()
                ? java.util.stream.IntStream.range(0, sheetNames.size()).boxed().toList()
                : rule.sources();
    }

    private static void addAliases(String tableId, List<String> sheetNames, Column column,
                                   Map<String, Map<String, String>> columnAliases, Map<String, ColumnRules> rules) {
        String key = columnKey(tableId, column.header());
        for (Rule rule : column.rules()) {
            for (int index : targetsOf(rule, sheetNames)) {
                String sheet = sheetNames.get(index);
                addAlias(rule, key, sheet, columnAliases.computeIfAbsent(sheet, k -> new HashMap<>()), rules);
            }
        }
    }

    private static void addAlias(Rule rule, String key, String sheet, Map<String, String> aliases,
                                 Map<String, ColumnRules> rules) {
        if (rule instanceof ConcatRule concat) {
            concat.parts().forEach(part -> feed(aliases, rules, sheet, fileColumn(part.field()), key));
            rulesOf(rules, sheet).joins().put(key, concat.separator());
            return;
        }
        DirectRule direct = (DirectRule) rule;
        String fileColumn = fileColumn(direct.field());
        if (direct.split() != null) {
            addSplit(rulesOf(rules, sheet), fileColumn, direct.split(), key);
            aliases.putIfAbsent(fileColumn, ImportSchema.IGNORED_COLUMN);
            return;
        }
        feed(aliases, rules, sheet, fileColumn, key);
        if (direct.list() != null) {
            rulesOf(rules, sheet).lists().put(fileColumn, direct.list().separator());
        }
        if (direct.unit() != null) {
            rulesOf(rules, sheet).units().put(fileColumn, direct.unit());
        }
    }

    /** A column already feeding another field gives the next ones a copy of its value. */
    private static void feed(Map<String, String> aliases, Map<String, ColumnRules> rules, String sheet,
                             String column, String key) {
        String current = aliases.get(column);
        if (current == null || ImportSchema.IGNORED_COLUMN.equals(current)) {
            aliases.put(column, key);
        } else if (!current.equals(key)) {
            rulesOf(rules, sheet).copies().computeIfAbsent(column, k -> new ArrayList<>()).add(key);
        }
    }

    private static String fileColumn(FieldRef field) {
        return ExcelCellHelper.normalize(((NameField) field).name());
    }

    private static ColumnRules rulesOf(Map<String, ColumnRules> rules, String sheet) {
        return rules.computeIfAbsent(sheet, k -> new ColumnRules(new HashMap<>(), new HashMap<>(), new HashMap<>()));
    }

    private static void addSplit(ColumnRules rules, String column, SplitOptions split, String key) {
        List<String> fields = rules.splits()
                .computeIfAbsent(column, k -> new ColumnRules.Split(split.separator(), new ArrayList<>()))
                .fields();
        while (fields.size() < split.part()) {
            fields.add("");
        }
        fields.set(split.part() - 1, key);
    }

    private static String sheetNameOf(Source source) {
        return ((TableSource) source).name().trim();
    }
}
