package fr.siamois.infrastructure.dataimport;

import java.util.function.Function;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import fr.siamois.ui.table.definitions.SystemFieldCatalog;
import fr.siamois.dto.entity.vocabulary.ConceptDTO;
import fr.siamois.domain.services.vocabulary.FieldConfigurationService;
import fr.siamois.domain.models.settings.tableconfig.ConfigurableTable;
import fr.siamois.domain.models.form.customfield.vocabulary.CustomFieldConceptFromFieldCode;
import fr.siamois.domain.models.form.customfield.vocabulary.CustomFieldConcept;
import fr.siamois.infrastructure.database.initializer.seeder.ProjectFieldValues;
import fr.siamois.domain.models.study.Study;
import java.time.LocalDate;
import java.time.Month;
import fr.siamois.domain.models.document.Document;
import fr.siamois.domain.models.container.Container;
import fr.siamois.domain.models.misc.ImportProgress;
import fr.siamois.domain.models.phase.Phase;
import fr.siamois.domain.models.recordingunit.RecordingUnit;
import fr.siamois.domain.models.spatialunit.SpatialUnit;
import fr.siamois.domain.models.specimen.Specimen;
import fr.siamois.domain.models.vocabulary.Concept;
import fr.siamois.domain.services.vocabulary.ConceptService;
import fr.siamois.dto.entity.ActionUnitDTO;
import fr.siamois.infrastructure.database.initializer.seeder.*;
import lombok.RequiredArgsConstructor;
import org.apache.poi.ss.usermodel.*;
import org.locationtech.jts.geom.Geometry;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.function.UnaryOperator;
import java.util.*;

import static fr.siamois.infrastructure.dataimport.ExcelCellHelper.*;
import static fr.siamois.infrastructure.dataimport.ImportSchema.*;


@Service
@RequiredArgsConstructor
public class OOXMLImportService {

    private static final Map<String, CustomFieldConcept> VOCABULARY_FIELDS = vocabularyFields();
    private static final Set<String> TYPE_FIELD_CODES = ConfigurableTable.projectScopedTables().stream()
            .map(ConfigurableTable::getFieldCode)
            .filter(Objects::nonNull)
            .collect(Collectors.toSet());

    private final ThreadLocal<Long> importedProject = new ThreadLocal<>();
    /** The type of the line being read, once its term is found: a type may have lists of its own. */
    private final ThreadLocal<Long> lineType = new ThreadLocal<>();

    private FieldConfigurationService fieldConfigurationService;

    /** Absent from the unit tests of the parsers, which then resolve labels without the project's lists. */
    @Autowired(required = false)
    void setFieldConfigurationService(FieldConfigurationService fieldConfigurationService) {
        this.fieldConfigurationService = fieldConfigurationService;
    }

    private static final String HEADER_READ_ERROR_PREFIX = "Erreur lecture en-tête: ";
    public static final String PARENT = "parent";
    public static final String ENFANT = "enfant";
    public static final String TYPE_LABEL1 = "type label";
    private static final String COMMENT = "commentaire";

    private final ConceptService conceptService;

    // -------------------------------------------------------------------------
    // Sheet metadata
    // -------------------------------------------------------------------------

    public SheetMetadata readSheetMetadata(Workbook workbook) {
        return readSheetMetadata(workbook, null);
    }

    /**
     * @param imposed the mapping of an import template, which then replaces the {@code _meta} sheet of the
     *                workbook; null to read the workbook's own ({@code _meta}, else the default names)
     */
    public SheetMetadata readSheetMetadata(Workbook workbook, @Nullable SheetMetadata imposed) {
        if (imposed != null && imposed.exact()) {
            return imposed;
        }
        Sheet metaSheet = workbook.getSheet(META_SHEET);
        SheetMetadata declared;
        if (imposed != null) {
            declared = imposed;
        } else if (metaSheet == null) {
            declared = fallbackSheetMapping(workbook);
        } else {
            declared = readMetadataSheet(metaSheet);
        }
        SheetMetadata base = withWorkbookSheetNames(workbook, declared);

        Map<String, List<String>> enriched = new LinkedHashMap<>(base.tableToSheets());
        DEFAULT_SHEET_NAMES.keySet().forEach(tableId -> {
            if (!enriched.containsKey(tableId)) {
                defaultSheetName(workbook, tableId).ifPresent(name -> enriched.put(tableId, List.of(name)));
            }
        });

        Map<String, String> sheetToTableId = new HashMap<>();
        enriched.forEach((tableId, names) -> names.forEach(n -> sheetToTableId.put(n, tableId)));

        Map<String, Map<String, String>> enrichedAliases = new LinkedHashMap<>();
        enriched.values().stream().flatMap(List::stream).distinct()
                .forEach(sheetName -> enrichAliasesForSheet(workbook, sheetName, sheetToTableId, base, enrichedAliases));

        return new SheetMetadata(enriched, enrichedAliases, false, base.sheetTypes(), base.rules());
    }

    /**
     * The mapping with each sheet named as the workbook names it: a sheet is found whatever the case it is written in,
     * and the aliases and the import screen look it up by its exact name.
     */
    private SheetMetadata withWorkbookSheetNames(Workbook workbook, SheetMetadata meta) {
        UnaryOperator<String> actual = name -> {
            Sheet sheet = workbook.getSheet(name);
            return sheet == null || sheet.getSheetName() == null ? name : sheet.getSheetName();
        };
        Map<String, List<String>> tableToSheets = new LinkedHashMap<>();
        meta.tableToSheets().forEach((table, names) -> tableToSheets.put(table, names.stream().map(actual).distinct().toList()));
        Map<String, Map<String, String>> aliases = new LinkedHashMap<>();
        meta.columnAliases().forEach((name, columns) ->
                aliases.computeIfAbsent(actual.apply(name), k -> new LinkedHashMap<>()).putAll(columns));
        Map<String, String> types = new LinkedHashMap<>();
        meta.sheetTypes().forEach((name, type) -> types.put(actual.apply(name), type));
        Map<String, ColumnRules> rules = new LinkedHashMap<>();
        meta.rules().forEach((name, sheetRules) -> rules.put(actual.apply(name), sheetRules));
        return new SheetMetadata(tableToSheets, aliases, false, types, rules);
    }

    private void enrichAliasesForSheet(Workbook workbook, String sheetName, Map<String, String> sheetToTableId,
                                        SheetMetadata base, Map<String, Map<String, String>> enrichedAliases) {
        Sheet sheet = workbook.getSheet(sheetName);
        if (sheet == null) return;

        String tableId = sheetToTableId.get(sheetName);
        Set<String> expected = new HashSet<>(EXPECTED_COLUMNS.getOrDefault(tableId, List.of()));
        Map<String, String> explicit = base.columnAliases().getOrDefault(sheetName, Map.of());
        Map<String, String> full = new LinkedHashMap<>(explicit);

        for (String raw : headerCellValues(sheet.getRow(0))) {
            String norm = normalize(raw);
            String canonical = explicit.containsKey(norm) ? explicit.get(norm) : columnKey(tableId, norm);
            if (!explicit.containsKey(norm) && expected.contains(canonical)) {
                full.put(norm, canonical);
            }
        }

        if (!full.isEmpty()) enrichedAliases.put(sheetName, full);
    }

    /** The sheet a workbook has for a table when nothing maps it: under the default name, else under a former one. */
    private static Optional<String> defaultSheetName(Workbook workbook, String tableId) {
        List<String> names = new ArrayList<>();
        names.add(DEFAULT_SHEET_NAMES.get(tableId));
        names.addAll(LEGACY_SHEET_NAMES.getOrDefault(tableId, List.of()));
        return names.stream().filter(n -> n != null && workbook.getSheet(n) != null).findFirst();
    }

    /** Non-blank cell values of a header row, in column order (empty list if the row is missing). */
    private List<String> headerCellValues(Row header) {
        List<String> values = new ArrayList<>();
        if (header == null) return values;
        for (int c = 0; c < header.getLastCellNum(); c++) {
            String raw = getStringCell(header.getCell(c));
            if (raw != null && !raw.isBlank()) values.add(raw);
        }
        return values;
    }

    private SheetMetadata fallbackSheetMapping(Workbook workbook) {
        Map<String, List<String>> tableToSheets = new LinkedHashMap<>();
        DEFAULT_SHEET_NAMES.keySet().forEach(tableId ->
                defaultSheetName(workbook, tableId).ifPresent(name -> tableToSheets.put(tableId, List.of(name))));
        return new SheetMetadata(tableToSheets, Map.of());
    }

    private SheetMetadata readMetadataSheet(Sheet metaSheet) {
        Map<String, LinkedHashSet<String>> tableToSheetsTemp = new LinkedHashMap<>();
        Map<String, Map<String, String>> columnAliases = new HashMap<>();
        Map<String, String> sheetTypes = new HashMap<>();

        Row header = metaSheet.getRow(0);
        if (header == null) return new SheetMetadata(Map.of(), columnAliases);

        Map<String, Integer> colIndex = indexColumns(header);
        Integer sheetIdCol      = metaColumn(colIndex, META_TABLE, 0);
        Integer sheetNameCol    = metaColumn(colIndex, META_SHEET_NAME, 1);
        Integer aliasCol        = metaColumn(colIndex, META_COLUMN, 2);
        Integer canonicalCol    = metaColumn(colIndex, META_FIELD, 3);

        // Mapping of the sheet names if no cols defined
        if (sheetIdCol == null || sheetNameCol == null) return new SheetMetadata(Map.of(), columnAliases);

        Integer valueCol = colIndex.get(normalize(ImportSchema.META_VALUE));
        for (int r = 1; r <= metaSheet.getLastRowNum(); r++) {
            registerMetaType(metaSheet.getRow(r), sheetIdCol, sheetNameCol, canonicalCol, valueCol, sheetTypes);
            registerMetaRow(metaSheet.getRow(r), sheetIdCol, sheetNameCol, aliasCol, canonicalCol,
                    tableToSheetsTemp, columnAliases);
        }

        Map<String, List<String>> tableToSheets = new LinkedHashMap<>();
        tableToSheetsTemp.forEach((k, v) -> tableToSheets.put(k, new ArrayList<>(v)));
        return new SheetMetadata(tableToSheets, columnAliases, false, sheetTypes);
    }

    /** A line with a fixed value for the type of a table: every row of the sheet without a type gets it. */
    private void registerMetaType(Row row, int sheetIdCol, int sheetNameCol, Integer canonicalCol, Integer valueCol,
                                  Map<String, String> sheetTypes) {
        if (row == null || canonicalCol == null || valueCol == null) return;
        String id = getStringCellOrNull(row, sheetIdCol);
        String name = getStringCellOrNull(row, sheetNameCol);
        String field = getStringCellOrNull(row, canonicalCol);
        String value = getStringCellOrNull(row, valueCol);
        if (id == null || name == null || field == null || value == null || value.isBlank()) return;
        String tableId = tableIdOf(id);
        if (columnKey(tableId, field.trim()).equals(ImportSchema.typeKeyOf(tableId))) {
            sheetTypes.put(name.trim(), value.trim());
        }
    }

    /** A column of the mapping sheet, under its readable header or under the technical one it had before. */
    private static Integer metaColumn(Map<String, Integer> colIndex, String header, int legacyIndex) {
        Integer col = colIndex.get(normalize(header));
        return col != null ? col : colIndex.get(LEGACY_META_HEADERS.get(legacyIndex));
    }

    private void registerMetaRow(Row row, int sheetIdCol, int sheetNameCol, Integer aliasCol, Integer canonicalCol,
                                  Map<String, LinkedHashSet<String>> tableToSheetsTemp,
                                  Map<String, Map<String, String>> columnAliases) {
        String id   = row != null ? getStringCell(row, sheetIdCol) : null;
        String name = row != null ? getStringCell(row, sheetNameCol) : null;
        if (id == null || name == null) return;
        id = tableIdOf(id);
        name = name.trim();

        tableToSheetsTemp.computeIfAbsent(id, k -> new LinkedHashSet<>()).add(name);

        if (aliasCol == null || canonicalCol == null) return;
        String alias     = getStringCellOrNull(row, aliasCol);
        String canonical = getStringCellOrNull(row, canonicalCol);
        if (alias == null || alias.isBlank() || canonical == null || canonical.isBlank()) return;

        columnAliases.computeIfAbsent(name, k -> new HashMap<>())
                .put(normalize(alias.trim()), columnKey(id, canonical.trim()));
    }

    // -------------------------------------------------------------------------
    // Main entry point
    // -------------------------------------------------------------------------

    public enum ImportScope {
        ALL,
        PROJECT
    }

    public ImportResult importFromExcel(InputStream is, ImportScope scope, ActionUnitDTO actionUnitDTO) throws IOException {
        return importFromExcel(is, scope, actionUnitDTO, new ImportProgress());
    }

    public ImportResult importFromExcel(InputStream is, ImportScope scope, ActionUnitDTO actionUnitDTO, ImportProgress progress) throws IOException {
        return importFromExcel(is, scope, actionUnitDTO, progress, null);
    }

    /** @param imposedMeta the mapping of an import template, replacing the workbook's {@code _meta}; null to read it from the workbook */
    public ImportResult importFromExcel(InputStream is, ImportScope scope, ActionUnitDTO actionUnitDTO, ImportProgress progress,
                                        @Nullable SheetMetadata imposedMeta) throws IOException {
        progress.start(ImportProgress.Phase.OPENING, 0);
        // terms are looked for in the lists of the project imported into
        importedProject.set(actionUnitDTO == null ? null : actionUnitDTO.getId());
        try (Workbook workbook = WorkbookFactory.create(is)) {

            SheetMetadata chosen = readSheetMetadata(workbook, imposedMeta);
            // read before the sheet types are written into the workbook, which may add a column
            Map<String, List<String>> allSheetColumns = collectAllSheetColumns(workbook);
            SheetMetadata meta = ColumnRuleApplier.apply(workbook, chosen);
            SheetTypeFiller.fill(workbook, meta);
            List<ImportError> errors = new ArrayList<>();

            List<Sheet> institutionSheets  = scope == ImportScope.ALL ? getSheetsForTable(workbook, meta, INSTITUTION) : List.of();
            List<Sheet> personSheets       = scope == ImportScope.ALL ? getSheetsForTable(workbook, meta, PERSON) : List.of();
            List<Sheet> actionUnitSheets   = scope == ImportScope.ALL ? getSheetsForTable(workbook, meta, "action_unit") : List.of();
            List<Sheet> spatialUnitSheets  = getSheetsForTable(workbook, meta, "spatial_unit");
            List<Sheet> recordingUnitSheets = getSheetsForTable(workbook, meta, "recording_unit");
            List<Sheet> specimenSheets     = getSheetsForTable(workbook, meta, "specimen");
            List<Sheet> phaseSheets        = getSheetsForTable(workbook, meta, "phase");
            List<Sheet> containerSheets    = getSheetsForTable(workbook, meta, ImportSchema.CONTAINER);
            List<Sheet> documentSheets     = getSheetsForTable(workbook, meta, ImportSchema.DOCUMENT);
            List<Sheet> studySheets        = getSheetsForTable(workbook, meta, ImportSchema.STUDY);
            List<Sheet> recordingRelSheets = getSheetsForTable(workbook, meta, "recordingRel");
            List<Sheet> stratiRelSheets    = getSheetsForTable(workbook, meta, "stratiRel");
            List<Sheet> spatialUnitRelSheets = getSheetsForTable(workbook, meta, SPATIAL_UNIT_REL);

            int institutionRows = sumDataRows(institutionSheets);
            int personRows = sumDataRows(personSheets);
            int actionUnitRows = sumDataRows(actionUnitSheets);
            int spatialUnitRows = sumDataRows(spatialUnitSheets);
            int recordingUnitRows = sumDataRows(recordingUnitSheets);
            int specimenRows = sumDataRows(specimenSheets);
            int phaseRows = sumDataRows(phaseSheets) + sumDataRows(containerSheets) + sumDataRows(documentSheets) + sumDataRows(studySheets);
            int recordingRelRows = sumDataRows(recordingRelSheets);
            int stratiRelRows = sumDataRows(stratiRelSheets);
            int spatialUnitRelRows = sumDataRows(spatialUnitRelSheets);
            progress.start(ImportProgress.Phase.PARSING, institutionRows + personRows + actionUnitRows
                    + spatialUnitRows + recordingUnitRows + specimenRows + phaseRows + recordingRelRows + stratiRelRows
                    + spatialUnitRelRows);

            List<InstitutionSeeder.InstitutionSpec>             institutions  = new ArrayList<>();
            List<PersonSeeder.PersonSpec>                       persons       = new ArrayList<>();
            List<ActionUnitSeeder.ActionUnitSpecs>              actionUnits   = new ArrayList<>();

            if (scope == ImportScope.ALL) {
                institutions = parseInstitutions(institutionSheets, meta, errors, progress);
                persons      = parsePersons(personSheets, meta, errors, progress);
                actionUnits  = parseActionUnits(actionUnitSheets, meta, errors, progress);
            }

            List<SpatialUnitRelSeeder.SpatialUnitRelDTO>                      spatialUnitChildRels = new ArrayList<>();
            List<SpatialUnitSeeder.SpatialUnitSpecs>                          spatialUnits   = parseSpatialUnits(spatialUnitSheets, actionUnitDTO, meta, errors, progress, spatialUnitChildRels);
            List<RecordingUnitSeeder.RecordingUnitSpecs>                      recordingUnits = parseRecordingUnits(recordingUnitSheets, scope, actionUnitDTO, meta, errors, progress);
            List<SpecimenSeeder.SpecimenSpecs>                                specimenSpecs  = parseSpecimens(specimenSheets, actionUnitDTO, meta, errors, progress);
            List<PhaseSeeder.PhaseSpecs>                                      phaseSpecs     = parsePhases(phaseSheets, actionUnitDTO, meta, errors, progress);
            List<RecordingUnitRelSeeder.RecordingUnitRelDTO>                  recordingRels  = parseRecordingRels(recordingRelSheets, meta, errors, progress);
            List<RecordingUnitStratiRelSeeder.RecordingUnitStratiRelDTO>      stratiRels     = parseStratiRels(stratiRelSheets, actionUnitDTO, meta, errors, progress);
            List<SpatialUnitRelSeeder.SpatialUnitRelDTO>                      spatialUnitRels = parseSpatialUnitRels(spatialUnitRelSheets, meta, errors, progress);
            spatialUnitRels.addAll(0, spatialUnitChildRels);

            List<StudySeeder.StudySpecs> studies = parseStudies(studySheets, actionUnitDTO, meta, errors, progress);
            Map<Integer, String> studyIdentifiers = new HashMap<>();
            studies.forEach(study -> studyIdentifiers.put(study.excelRowNumber(), study.identifier()));
            List<ProjectFieldValues> fieldValues = new ArrayList<>();
            fieldValues.addAll(parseFieldValues(getSheetsForTable(workbook, meta, ImportSchema.CURRENT_PROJECT),
                    ImportSchema.CURRENT_PROJECT, meta, Map.of()));
            fieldValues.addAll(parseFieldValues(recordingUnitSheets, ImportSchema.RECORDING_UNIT, meta, Map.of()));
            fieldValues.addAll(parseFieldValues(specimenSheets, ImportSchema.SPECIMEN, meta, Map.of()));
            fieldValues.addAll(parseFieldValues(phaseSheets, ImportSchema.PHASE, meta, Map.of()));
            fieldValues.addAll(parseFieldValues(containerSheets, ImportSchema.CONTAINER, meta, Map.of()));
            fieldValues.addAll(parseFieldValues(documentSheets, ImportSchema.DOCUMENT, meta, Map.of()));
            fieldValues.addAll(parseFieldValues(studySheets, ImportSchema.STUDY, meta, studyIdentifiers));

            ImportSpecs specs = new ImportSpecs(institutions, persons, spatialUnits, actionUnits,
                    recordingUnits, specimenSpecs, phaseSpecs, recordingRels, stratiRels, spatialUnitRels,
                    parseContainers(containerSheets, actionUnitDTO, meta, errors, progress),
                    parseDocuments(documentSheets, actionUnitDTO, meta, errors, progress),
                    studies, fieldValues);

            return new ImportResult(specs, errors, chosen, allSheetColumns, workbook.getSheet(META_SHEET) != null);
        } finally {
            importedProject.remove();
            lineType.remove();
        }
    }

    private int sumDataRows(List<Sheet> sheets) {
        int sum = 0;
        for (Sheet s : sheets) {
            sum += Math.max(0, s.getLastRowNum());
        }
        return sum;
    }

    /**
     * Raw column headers for every sheet except _meta, for display in the mapping UI.
     * Whether a column is "recognized" is decided from meta.columnAliases(), which already
     * combines explicit _meta aliases with auto-matched canonical names filtered by EXPECTED_COLUMNS.
     */
    private Map<String, List<String>> collectAllSheetColumns(Workbook workbook) {
        Map<String, List<String>> allSheetColumns = new LinkedHashMap<>();
        for (int si = 0; si < workbook.getNumberOfSheets(); si++) {
            Sheet sheet = workbook.getSheetAt(si);
            if ("_meta".equalsIgnoreCase(sheet.getSheetName())) continue;
            allSheetColumns.put(sheet.getSheetName(), rawHeaderLabels(sheet.getRow(0)));
        }
        return allSheetColumns;
    }

    private List<String> rawHeaderLabels(Row header) {
        List<String> labels = new ArrayList<>();
        if (header == null) return labels;
        for (int ci = 0; ci <= header.getLastCellNum(); ci++) {
            Cell cell = header.getCell(ci);
            if (cell != null) {
                String v = cell.toString().trim();
                if (!v.isEmpty()) labels.add(v);
            }
        }
        return labels;
    }

    private List<Sheet> getSheetsForTable(Workbook workbook, SheetMetadata meta, String tableId) {
        List<String> names = meta.tableToSheets().get(tableId);
        // a table mapped to no sheet at all (empty list) is a table the person left out: it is not looked up by name
        if (names != null) {
            return names.stream()
                    .map(workbook::getSheet)
                    .filter(Objects::nonNull)
                    .toList();
        }
        String defaultName = DEFAULT_SHEET_NAMES.get(tableId);
        if (defaultName == null) return List.of();
        Sheet s = workbook.getSheet(defaultName);
        return s != null ? List.of(s) : List.of();
    }

    // -------------------------------------------------------------------------
    // Parse methods
    // -------------------------------------------------------------------------

    public List<InstitutionSeeder.InstitutionSpec> parseInstitutions(Sheet sheet) {
        List<ImportError> errors = new ArrayList<>();
        return parseInstitutions(List.of(sheet), SheetMetadata.empty(), errors, new ImportProgress());
    }

    public List<InstitutionSeeder.InstitutionSpec> parseInstitutions(List<Sheet> sheets, SheetMetadata meta, List<ImportError> errors, ImportProgress progress) {
        List<InstitutionSeeder.InstitutionSpec> result = new ArrayList<>();
        for (Sheet sheet : sheets) {
            try {
                Row header = sheet.getRow(0);
                Map<String, Integer> cols = indexColumns(header, meta.columnAliases().getOrDefault(sheet.getSheetName(), Map.of()));
                forEachDataRow(sheet, errors, progress, row -> {
                    String name = getStringCellOrNull(row, cols, "nom");
                    if (name == null || name.isBlank()) return;
                    String description = getStringCellOrNull(row, cols, DESCRIPTION);
                    String identifier  = getStringCellOrNull(row, cols, IDENTIFIANT);
                    String adminsRaw   = getStringCellOrNull(row, cols, "email admins");
                    String thesaurus   = getStringCellOrNull(row, cols, "thesaurus");
                    List<String> adminEmails = parsePersonList(adminsRaw);
                    String vocabularyId      = extractIdtFromUri(thesaurus).orElse(null);
                    String thesaurusInstance = extractThesaurusDomain(thesaurus);
                    result.add(new InstitutionSeeder.InstitutionSpec(
                            name, description, identifier, adminEmails, thesaurusInstance, vocabularyId));
                });
            } catch (Exception e) {
                errors.add(new ImportError(sheet.getSheetName(), 0, "", HEADER_READ_ERROR_PREFIX + e.getMessage()));
            }
        }
        return result;
    }

    public List<PersonSeeder.PersonSpec> parsePersons(Sheet sheet) {
        List<ImportError> errors = new ArrayList<>();
        return parsePersons(List.of(sheet), SheetMetadata.empty(), errors, new ImportProgress());
    }

    public List<PersonSeeder.PersonSpec> parsePersons(List<Sheet> sheets, SheetMetadata meta, List<ImportError> errors, ImportProgress progress) {
        List<PersonSeeder.PersonSpec> result = new ArrayList<>();
        for (Sheet sheet : sheets) {
            try {
                Row header = sheet.getRow(0);
                Map<String, Integer> cols = indexColumns(header, meta.columnAliases().getOrDefault(sheet.getSheetName(), Map.of()));
                forEachDataRow(sheet, errors, progress, row -> {
                    String email = getStringCellOrNull(row, cols, "email");
                    if (email == null || email.isBlank()) return;
                    result.add(new PersonSeeder.PersonSpec(
                            email,
                            getStringCellOrNull(row, cols, "nom"),
                            getStringCellOrNull(row, cols, "prenom"),
                            getStringCellOrNull(row, cols, IDENTIFIANT)
                    ));
                });
            } catch (Exception e) {
                errors.add(new ImportError(sheet.getSheetName(), 0, "", HEADER_READ_ERROR_PREFIX + e.getMessage()));
            }
        }
        return result;
    }

    public List<SpatialUnitSeeder.SpatialUnitSpecs> parseSpatialUnits(Sheet sheet, ActionUnitDTO actionUnit) {
        List<ImportError> errors = new ArrayList<>();
        return parseSpatialUnits(List.of(sheet), actionUnit, SheetMetadata.empty(), errors, new ImportProgress(), new ArrayList<>());
    }

    public List<SpatialUnitSeeder.SpatialUnitSpecs> parseSpatialUnits(List<Sheet> sheets, ActionUnitDTO actionUnit, SheetMetadata meta,
                                                                       List<ImportError> errors, ImportProgress progress,
                                                                       List<SpatialUnitRelSeeder.SpatialUnitRelDTO> childRelsOut) {
        Map<String, SpatialUnitSeeder.SpatialUnitSpecs> specsByName = new LinkedHashMap<>();

        for (Sheet sheet : sheets) {
            try {
                Map<String, Integer> cols = indexColumns(sheet.getRow(0), meta.columnAliases().getOrDefault(sheet.getSheetName(), Map.of()));
                forEachDataRow(sheet, errors, progress, row -> parseSpatialRow(row, cols, actionUnit, specsByName, childRelsOut));
            } catch (Exception e) {
                errors.add(new ImportError(sheet.getSheetName(), 0, "", HEADER_READ_ERROR_PREFIX + e.getMessage()));
            }
        }
        return new ArrayList<>(specsByName.values());
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private void parseSpatialRow(Row row, Map<String, Integer> cols, ActionUnitDTO actionUnit,
                                  Map<String, SpatialUnitSeeder.SpatialUnitSpecs> specsByName,
                                  List<SpatialUnitRelSeeder.SpatialUnitRelDTO> childRelsOut) {
        String name = getStringCellOrNull(row, cols, "nom");
        if (name == null || name.isBlank()) return;

        String institution = actionUnit != null ? actionUnit.getCreatedByInstitution().getIdentifier() : getStringCellOrNull(row, cols, INSTITUTION);
        Long institutionDbId = actionUnit != null ? actionUnit.getCreatedByInstitution().getId() : null;
        String enfantsRaw  = getStringCellOrNull(row, cols, "enfants");

        ConceptSeeder.ConceptKey typeKey = conceptKeyFromColumnOrLabel(row, cols, "uri type", TYPE_LABEL1,
                SpatialUnit.TYPE_FIELD_CODE, institutionDbId);

        SpatialUnitSeeder.SpatialUnitSpecs spec = new SpatialUnitSeeder.SpatialUnitSpecs(
                name,
                typeKey != null ? typeKey.vocabularyExtId() : null,
                typeKey != null ? typeKey.conceptExtId() : null,
                SIAMOIS_SYSTEM,
                institution,
                new SpatialUnitSeeder.Details(
                        blankToNull(getStringCellOrNull(row, cols, "code insee")),
                        blankToNull(getStringCellOrNull(row, cols, "lieu-dit")),
                        blankToNull(getStringCellOrNull(row, cols, "rue")),
                        blankToNull(getStringCellOrNull(row, cols, "code postal")),
                        blankToNull(getStringCellOrNull(row, cols, "commune")),
                        blankToNull(getStringCellOrNull(row, cols, "section cadastrale")),
                        blankToNull(getStringCellOrNull(row, cols, "numero parcelle")),
                        blankToNull(getStringCellOrNull(row, cols, "numero carte shom")),
                        blankToNull(getStringCellOrNull(row, cols, "commentaires")))
        );
        specsByName.put(name, spec);

        if (enfantsRaw != null && !enfantsRaw.isBlank()) {
            Arrays.stream(enfantsRaw.split("&&"))
                    .map(String::trim)
                    .filter(s -> !s.isBlank())
                    .forEach(child -> childRelsOut.add(new SpatialUnitRelSeeder.SpatialUnitRelDTO(name, child)));
        }
    }

    public List<SpatialUnitRelSeeder.SpatialUnitRelDTO> parseSpatialUnitRels(List<Sheet> sheets, SheetMetadata meta, List<ImportError> errors, ImportProgress progress) {
        List<SpatialUnitRelSeeder.SpatialUnitRelDTO> specs = new ArrayList<>();
        for (Sheet sheet : sheets) {
            try {
                Map<String, Integer> cols = indexRequiredColumns(sheet, meta, PARENT, ENFANT);
                if (cols == null) continue;
                forEachDataRow(sheet, errors, progress, row -> parseRowToSpatialUnitRel(row, cols).ifPresent(specs::add));
            } catch (Exception e) {
                errors.add(new ImportError(sheet.getSheetName(), 0, "", HEADER_READ_ERROR_PREFIX + e.getMessage()));
            }
        }
        return specs;
    }

    private Optional<SpatialUnitRelSeeder.SpatialUnitRelDTO> parseRowToSpatialUnitRel(Row row, Map<String, Integer> cols) {
        String parent = getStringCellOrNull(row, cols, PARENT);
        String child  = getStringCellOrNull(row, cols, ENFANT);
        if (parent == null || parent.isBlank()) return Optional.empty();
        if (child  == null || child.isBlank())  return Optional.empty();
        return Optional.of(new SpatialUnitRelSeeder.SpatialUnitRelDTO(parent, child));
    }

    public List<RecordingUnitRelSeeder.RecordingUnitRelDTO> parseRecordingRels(Sheet sheet) {
        if (sheet == null) return List.of();
        List<ImportError> errors = new ArrayList<>();
        return parseRecordingRels(List.of(sheet), SheetMetadata.empty(), errors, new ImportProgress());
    }

    public List<RecordingUnitRelSeeder.RecordingUnitRelDTO> parseRecordingRels(List<Sheet> sheets, SheetMetadata meta, List<ImportError> errors, ImportProgress progress) {
        List<RecordingUnitRelSeeder.RecordingUnitRelDTO> specs = new ArrayList<>();
        for (Sheet sheet : sheets) {
            try {
                Map<String, Integer> cols = indexRequiredColumns(sheet, meta, PARENT, ENFANT);
                if (cols == null) continue;
                forEachDataRow(sheet, errors, progress, row -> parseRowToRecordingRel(row, cols).ifPresent(specs::add));
            } catch (Exception e) {
                errors.add(new ImportError(sheet.getSheetName(), 0, "", HEADER_READ_ERROR_PREFIX + e.getMessage()));
            }
        }
        return specs;
    }

    private Optional<RecordingUnitRelSeeder.RecordingUnitRelDTO> parseRowToRecordingRel(Row row, Map<String, Integer> cols) {
        String parent = getStringCellOrNull(row, cols, PARENT);
        String child  = getStringCellOrNull(row, cols, ENFANT);
        if (parent == null || parent.isBlank()) return Optional.empty();
        if (child  == null || child.isBlank())  return Optional.empty();
        return Optional.of(new RecordingUnitRelSeeder.RecordingUnitRelDTO(parent, child));
    }

    /**
     * Indexes a sheet's header columns and returns null if the header is missing or any
     * required column isn't present — a single guard for the "sheet not usable" case.
     */
    private Map<String, Integer> indexRequiredColumns(Sheet sheet, SheetMetadata meta, String... requiredColumns) {
        Row header = sheet.getRow(0);
        if (header == null) return null;
        Map<String, Integer> cols = indexColumns(header, meta.columnAliases().getOrDefault(sheet.getSheetName(), Map.of()));
        for (String required : requiredColumns) {
            if (cols.get(required) == null) return null;
        }
        return cols;
    }

    public List<RecordingUnitStratiRelSeeder.RecordingUnitStratiRelDTO> parseStratiRels(Sheet sheet) {
        return parseStratiRels(sheet, null);
    }

    public List<RecordingUnitStratiRelSeeder.RecordingUnitStratiRelDTO> parseStratiRels(Sheet sheet, @Nullable ActionUnitDTO actionUnit) {
        if (sheet == null) return List.of();
        List<ImportError> errors = new ArrayList<>();
        return parseStratiRels(List.of(sheet), actionUnit, SheetMetadata.empty(), errors, new ImportProgress());
    }

    public List<RecordingUnitStratiRelSeeder.RecordingUnitStratiRelDTO> parseStratiRels(List<Sheet> sheets, @Nullable ActionUnitDTO actionUnit,
                                                                                          SheetMetadata meta, List<ImportError> errors, ImportProgress progress) {
        Long institutionDbId = actionUnit != null ? actionUnit.getCreatedByInstitution().getId() : null;
        List<RecordingUnitStratiRelSeeder.RecordingUnitStratiRelDTO> specs = new ArrayList<>();
        for (Sheet sheet : sheets) {
            try {
                Map<String, Integer> cols = indexRequiredColumns(sheet, meta, "us1", "us2");
                if (cols == null) continue;
                forEachDataRow(sheet, errors, progress, row -> parseRowToStratiRel(row, cols, institutionDbId).ifPresent(specs::add));
            } catch (Exception e) {
                errors.add(new ImportError(sheet.getSheetName(), 0, "", HEADER_READ_ERROR_PREFIX + e.getMessage()));
            }
        }
        return specs;
    }

    private Optional<RecordingUnitStratiRelSeeder.RecordingUnitStratiRelDTO> parseRowToStratiRel(Row row, Map<String, Integer> cols, @Nullable Long institutionDbId) {
        String us1 = getStringCellOrNull(row, cols, "us1");
        String us2 = getStringCellOrNull(row, cols, "us2");
        if (us1 == null || us1.isBlank()) return Optional.empty();
        if (us2 == null || us2.isBlank()) return Optional.empty();
        ConceptSeeder.ConceptKey relKey = conceptKeyFromColumnOrLabel(row, cols, "relation", "relation label",
                RecordingUnit.STRATI_FIELD_CODE, institutionDbId);
        String direction  = getStringCellOrNull(row, cols, "direction vocabulaire");
        String asynchrone = getStringCellOrNull(row, cols, "asynchrone");
        String incertain  = getStringCellOrNull(row, cols, "incertain");
        return Optional.of(new RecordingUnitStratiRelSeeder.RecordingUnitStratiRelDTO(
                us1, us2, relKey,
                "True".equals(direction),
                "True".equals(asynchrone),
                "True".equals(incertain),
                row.getRowNum() + 1));
    }

    public List<ActionUnitSeeder.ActionUnitSpecs> parseActionUnits(Sheet sheet) {
        if (sheet == null || sheet.getRow(0) == null) return List.of();
        List<ImportError> errors = new ArrayList<>();
        return parseActionUnits(List.of(sheet), SheetMetadata.empty(), errors, new ImportProgress());
    }

    public List<ActionUnitSeeder.ActionUnitSpecs> parseActionUnits(List<Sheet> sheets, SheetMetadata meta, List<ImportError> errors, ImportProgress progress) {
        List<ActionUnitSeeder.ActionUnitSpecs> result = new ArrayList<>();
        for (Sheet sheet : sheets) {
            try {
                if (sheet.getRow(0) == null) continue;
                Map<String, Integer> cols = indexColumns(sheet.getRow(0), meta.columnAliases().getOrDefault(sheet.getSheetName(), Map.of()));
                forEachDataRow(sheet, errors, progress, row -> parseRowToActionUnit(row, cols).ifPresent(result::add));
            } catch (Exception e) {
                errors.add(new ImportError(sheet.getSheetName(), 0, "", HEADER_READ_ERROR_PREFIX + e.getMessage()));
            }
        }
        return result;
    }

    private Optional<ActionUnitSeeder.ActionUnitSpecs> parseRowToActionUnit(Row row, Map<String, Integer> cols) {
        String name       = getStringCellOrNull(row, cols, "nom");
        String identifier = getStringCellOrNull(row, cols, IDENTIFIANT);

        if ((name == null || name.isBlank()) && (identifier == null || identifier.isBlank())) {
            return Optional.empty();
        }

        String typeUri       = getStringCellOrNull(row, cols, TYPE_URI);
        String createur      = getStringCellOrNull(row, cols, "createur");
        String institution   = getStringCellOrNull(row, cols, INSTITUTION);
        String contexteRaw   = getStringCellOrNull(row, cols, "contexte spatiale");

        String typeConceptId    = extractIdcFromUri(typeUri).orElse(null);
        String typeVocabularyId = extractIdtFromUri(typeUri).orElse(null);

        OffsetDateTime beginDate = parseOptionalDate(row, cols, "date debut");
        OffsetDateTime endDate   = parseOptionalDate(row, cols, "date fin");
        String mainLoc  = getStringCellOrNull(row, cols, "localisation principale");

        Set<SpatialUnitSeeder.SpatialUnitKey> spatialContextKeys = parseSpatialNames(contexteRaw);

        String fullIdentifier = identifier != null ? identifier : name;

        return Optional.of(new ActionUnitSeeder.ActionUnitSpecs(
                fullIdentifier,
                name,
                identifier,
                typeVocabularyId,
                typeConceptId,
                createur,
                institution,
                beginDate,
                endDate,
                spatialContextKeys,
                new SpatialUnitSeeder.SpatialUnitKey(mainLoc)
        ));
    }

    private OffsetDateTime parseOptionalDate(Row row, Map<String, Integer> cols, String key) {
        try {
            Integer col = cols.get(key);
            return col != null ? parseOffsetDateTime(row.getCell(col)) : null;
        } catch (Exception e) {
            throw new IllegalStateException("[colonne '" + columnLabel(key) + "'] : " + e.getMessage(), e);
        }
    }

    public List<RecordingUnitSeeder.RecordingUnitSpecs> parseRecordingUnits(Sheet sheet, ImportScope scope, ActionUnitDTO actionUnit) {
        if (sheet == null || sheet.getRow(0) == null) return List.of();
        List<ImportError> errors = new ArrayList<>();
        return parseRecordingUnits(List.of(sheet), scope, actionUnit, SheetMetadata.empty(), errors, new ImportProgress());
    }

    public List<RecordingUnitSeeder.RecordingUnitSpecs> parseRecordingUnits(List<Sheet> sheets, ImportScope scope, ActionUnitDTO actionUnit, SheetMetadata meta, List<ImportError> errors, ImportProgress progress) {
        List<RecordingUnitSeeder.RecordingUnitSpecs> result = new ArrayList<>();
        for (Sheet sheet : sheets) {
            try {
                if (sheet.getRow(0) == null) continue;
                Map<String, Integer> cols = indexColumns(sheet.getRow(0), meta.columnAliases().getOrDefault(sheet.getSheetName(), Map.of()));
                forEachDataRow(sheet, errors, progress, typeLabelReader(cols, TYPE_LABEL1), row ->
                        parseRowToRecordingUnit(row, cols, scope == ImportScope.PROJECT ? actionUnit : null).ifPresent(result::add));
            } catch (Exception e) {
                errors.add(new ImportError(sheet.getSheetName(), 0, "", HEADER_READ_ERROR_PREFIX + e.getMessage()));
            }
        }
        return result;
    }

    private Optional<RecordingUnitSeeder.RecordingUnitSpecs> parseRowToRecordingUnit(
            Row row, Map<String, Integer> cols,
            @Nullable ActionUnitDTO actionUnit) {
        String identStr    = getStringCellOrNull(row, cols, IDENTIFIANT);
        String description = getStringCellOrNull(row, cols, DESCRIPTION);

        if ((identStr == null || identStr.isBlank()) && (description == null || description.isBlank())) {
            return Optional.empty();
        }

        Integer identifier = parseIntegerSafe(identStr);

        Long institutionDbId = actionUnit != null ? actionUnit.getCreatedByInstitution().getId() : null;
        ConceptSeeder.ConceptKey type           = conceptKeyFromColumnOrLabel(row, cols, TYPE_URI, TYPE_LABEL1,
                RecordingUnit.TYPE_FIELD_CODE, institutionDbId);
        ConceptSeeder.ConceptKey nature         = conceptKeyFromColumnOrLabel(row, cols, "nature uri", "nature label",
                RecordingUnit.NATURE_FIELD_CODE, institutionDbId);
        ConceptSeeder.ConceptKey geomorphCycle  = conceptKeyFromColumnOrLabel(row, cols, "cycle uri", "cycle label",
                RecordingUnit.GEOMORPHO_CYCLE_FIELD_CODE, institutionDbId);
        ConceptSeeder.ConceptKey geomorphAgent  = conceptKeyFromColumnOrLabel(row, cols, "agent uri", "agent label",
                RecordingUnit.GEOMORPHO_AGENT_FIELD_CODE, institutionDbId);
        ConceptSeeder.ConceptKey interpretation = conceptKeyFromColumnOrLabel(row, cols, "interpretation uri", "interpretation label",
                RecordingUnit.INTERPRETATION_FIELD_CODE, institutionDbId);

        String authorEmail  = getStringCellOrNull(row, cols, "author email");
        String institutionId = actionUnit != null ? actionUnit.getCreatedByInstitution().getIdentifier() : getStringCellOrNull(row, cols, INSTITUTION);
        List<String> excavators = parsePersonList(getStringCellOrNull(row, cols, "contributeurs email"));

        OffsetDateTime beginDate = parseOptionalDate(row, cols, "date d'ouverture");
        OffsetDateTime endDate   = parseOptionalDate(row, cols, "date de fermeture");

        OffsetDateTime creationTime = OffsetDateTime.now(ZoneOffset.UTC);
        String createdBy = SIAMOIS_SYSTEM;

        SpatialUnitSeeder.SpatialUnitKey spatialKey = parseOptionalSpatialUnit(row, cols, "unite spatiale");
        ActionUnitSeeder.ActionUnitKey actionKey    = actionUnit != null ? new ActionUnitSeeder.ActionUnitKey(
                actionUnit.getFullIdentifier(),
                actionUnit.getCreatedByInstitution().getIdentifier())
                : parseOptionalActionUnit(row, cols, "unite d'action", "");

        String matrixColor   = getStringCellOrNull(row, cols.get("couleur de la matrice"));
        String matrixTexture = getStringCellOrNull(row, cols.get("texture de la matrice"));
        String matrixComp    = getStringCellOrNull(row, cols.get("composition de la matrice"));

        List<String> phaseIdentifiers = parsePersonList(getStringCellOrNull(row, cols, "phases"));

        String comments = getStringCellOrNull(row, cols, COMMENT);
        Integer taq = getIntegerCellOrNull(row, cols, "taq");
        Integer tpq = getIntegerCellOrNull(row, cols, "tpq");

        Geometry geometry = parseOptionalGeometry(row, cols, "geometrie");

        ConceptSeeder.ConceptKey erosionShape = conceptKeyFromColumnOrLabel(row, cols, "erosion forme uri", "erosion forme label",
                RecordingUnit.EROSION_SHAPE_FIELD_CODE, institutionDbId);
        ConceptSeeder.ConceptKey erosionOrientation = conceptKeyFromColumnOrLabel(row, cols, "erosion orientation uri", "erosion orientation label",
                RecordingUnit.EROSION_ORIENTATION_FIELD_CODE, institutionDbId);
        ConceptSeeder.ConceptKey erosionProfile = conceptKeyFromColumnOrLabel(row, cols, "erosion profil uri", "erosion profil label",
                RecordingUnit.EROSION_PROFILE_FIELD_CODE, institutionDbId);
        Set<ConceptSeeder.ConceptKey> chronologicalAttribution = conceptKeySetFromUriAndLabelColumns(row, cols, "chronologie uri", "chronologie label",
                RecordingUnit.CHRONOLOGICAL_ATTRIBUTION_FIELD_CODE, institutionDbId);

        return Optional.of(new RecordingUnitSeeder.RecordingUnitSpecs(
                identStr,
                identifier,
                type,
                nature,
                geomorphCycle,
                geomorphAgent,
                interpretation,
                authorEmail,
                institutionId,
                authorEmail,   // author
                createdBy,
                excavators,
                creationTime,
                beginDate,
                endDate,
                spatialKey,
                actionKey,
                description,
                matrixColor,
                matrixComp,
                matrixTexture,
                phaseIdentifiers,
                comments,
                taq,
                tpq,
                erosionShape,
                erosionOrientation,
                erosionProfile,
                chronologicalAttribution,
                geometry,
                row.getRowNum() + 1
        ));
    }

    private Geometry parseOptionalGeometry(Row row, Map<String, Integer> cols, String key) {
        try {
            return ImportGeometry.parse(getStringCellOrNull(row, cols, key));
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("[colonne '" + columnLabel(key) + "'] : " + e.getMessage(), e);
        }
    }

    private SpatialUnitSeeder.SpatialUnitKey parseOptionalSpatialUnit(Row row, Map<String, Integer> cols, String key) {
        try {
            String name = getStringCellOrNull(row, cols, key);
            return (name == null || name.isBlank()) ? null : new SpatialUnitSeeder.SpatialUnitKey(name.trim());
        } catch (Exception e) {
            throw new IllegalStateException("[colonne '" + columnLabel(key) + "'] : " + e.getMessage(), e);
        }
    }

    private ActionUnitSeeder.ActionUnitKey parseOptionalActionUnit(Row row, Map<String, Integer> cols, String key, String institutionIdentifier) {
        try {
            String ident = getStringCellOrNull(row, cols, key);
            return (ident == null || ident.isBlank()) ? null : new ActionUnitSeeder.ActionUnitKey(ident.trim(), institutionIdentifier);
        } catch (Exception e) {
            throw new IllegalStateException("[colonne '" + columnLabel(key) + "'] : " + e.getMessage(), e);
        }
    }

    private RecordingUnitSeeder.RecordingUnitKey parseRecordingUnitKey(Row row, Map<String, Integer> cols, ActionUnitDTO actionUnit) {
        String ruStr = getStringCellOrNull(row, cols, "unite d'enregistrement");
        if (ruStr == null || ruStr.isBlank()) return null;
        String actionFullId = actionUnit != null ? actionUnit.getFullIdentifier() : "";
        return new RecordingUnitSeeder.RecordingUnitKey(ruStr, actionFullId);
    }

    public List<SpecimenSeeder.SpecimenSpecs> parseSpecimens(Sheet sheet, ActionUnitDTO actionUnit) {
        if (sheet == null) return List.of();
        List<ImportError> errors = new ArrayList<>();
        return parseSpecimens(List.of(sheet), actionUnit, SheetMetadata.empty(), errors, new ImportProgress());
    }

    public List<SpecimenSeeder.SpecimenSpecs> parseSpecimens(List<Sheet> sheets, ActionUnitDTO actionUnit, SheetMetadata meta, List<ImportError> errors, ImportProgress progress) {
        List<SpecimenSeeder.SpecimenSpecs> result = new ArrayList<>();
        for (Sheet sheet : sheets) {
            try {
                Row header = sheet.getRow(0);
                if (header == null) continue;
                Map<String, Integer> cols = indexColumns(header, meta.columnAliases().getOrDefault(sheet.getSheetName(), Map.of()));
                forEachDataRow(sheet, errors, progress, typeLabelReader(cols, "categorie label"),
                        row -> parseRowToSpecimen(row, cols, actionUnit).ifPresent(result::add));
            } catch (Exception e) {
                errors.add(new ImportError(sheet.getSheetName(), 0, "", HEADER_READ_ERROR_PREFIX + e.getMessage()));
            }
        }
        return result;
    }

    private Optional<SpecimenSeeder.SpecimenSpecs> parseRowToSpecimen(Row row, Map<String, Integer> cols, ActionUnitDTO actionUnit) {
        String identStr = getStringCellOrNull(row, cols, IDENTIFIANT);
        if (identStr == null || identStr.isBlank()) return Optional.empty();

        Long institutionDbId = actionUnit != null ? actionUnit.getCreatedByInstitution().getId() : null;
        String institutionId = actionUnit != null ? actionUnit.getCreatedByInstitution().getIdentifier() : getStringCellOrNull(row, cols, INSTITUTION);
        String auteurFiche   = getStringCellOrNull(row, cols, "auteur fiche email");
        List<String> authors = (auteurFiche == null || auteurFiche.isBlank()) ? List.of() : List.of(auteurFiche.trim());

        ConceptSeeder.ConceptKey category = conceptKeyFromColumnOrLabelWithLegacy(row, cols, "categorie uri", "categorie", "categorie label",
                Specimen.TYPE_FIELD, institutionDbId);
        Set<ConceptSeeder.ConceptKey> material = conceptKeySetFromUriAndLabelColumns(row, cols,
                cols.containsKey("matiere uri") ? "matiere uri" : "matiere", "matiere label",
                Specimen.MATIERE_FIELD, institutionDbId);
        ConceptSeeder.ConceptKey interpretation = conceptKeyFromColumnOrLabelWithLegacy(row, cols, "designation uri", "designation", "designation label",
                Specimen.INTERPRETATION_FIELD, institutionDbId);
        Set<ConceptSeeder.ConceptKey> chronologicalAttribution = conceptKeySetFromUriAndLabelColumns(row, cols, "chronologie uri", "chronologie label",
                Specimen.CHRONOLOGICAL_ATTRIBUTION_FIELD, institutionDbId);
        ConceptSeeder.ConceptKey sanitaryState = conceptKeyFromColumnOrLabel(row, cols, "etat sanitaire uri", "etat sanitaire label",
                Specimen.SANITARY_STATE_FIELD, institutionDbId);
        Set<ConceptSeeder.ConceptKey> materialClass = conceptKeySetFromUriAndLabelColumns(row, cols, "classe matiere uri", "classe matiere label",
                Specimen.CLASS_FIELD, institutionDbId);

        String description = getStringCellOrNull(row, cols, DESCRIPTION);
        String comments = getStringCellOrNull(row, cols, COMMENT);
        String isolationNumber = getStringCellOrNull(row, cols, "numero isolat");
        Integer taq = getIntegerCellOrNull(row, cols, "taq");
        Integer tpq = getIntegerCellOrNull(row, cols, "tpq");
        String otherIdentifier = getStringCellOrNull(row, cols, "autre identifiant");
        Integer numberOfElements = getIntegerCellOrNull(row, cols, "nombre d'elements");
        OffsetDateTime collectionDate = parseOptionalDate(row, cols, "date de collecte");

        return Optional.of(new SpecimenSeeder.SpecimenSpecs(
                identStr,
                parseIntegerSafe(identStr),
                material,
                category,
                interpretation,
                SIAMOIS_SYSTEM,
                institutionId,
                authors,
                parsePersonList(getStringCellOrNull(row, cols, "collecteurs emails")),
                OffsetDateTime.now(ZoneOffset.UTC),
                parseRecordingUnitKey(row, cols, actionUnit),
                description,
                comments,
                isolationNumber,
                taq,
                tpq,
                otherIdentifier,
                chronologicalAttribution,
                numberOfElements,
                collectionDate,
                sanitaryState,
                materialClass,
                row.getRowNum() + 1,
                parseContainerList(getStringCellOrNull(row, cols, ImportSchema.KEY_CONTAINERS)),
                parsePersonNames(getStringCellOrNull(row, cols, "collecteurs noms"))
        ));
    }

    public List<PhaseSeeder.PhaseSpecs> parsePhases(Sheet sheet, ActionUnitDTO actionUnit) {
        if (sheet == null) return List.of();
        List<ImportError> errors = new ArrayList<>();
        return parsePhases(List.of(sheet), actionUnit, SheetMetadata.empty(), errors, new ImportProgress());
    }

    public List<PhaseSeeder.PhaseSpecs> parsePhases(List<Sheet> sheets, ActionUnitDTO actionUnit, SheetMetadata meta, List<ImportError> errors, ImportProgress progress) {
        List<PhaseSeeder.PhaseSpecs> result = new ArrayList<>();
        for (Sheet sheet : sheets) {
            try {
                Row header = sheet.getRow(0);
                if (header == null) continue;
                Map<String, Integer> cols = indexColumns(header, meta.columnAliases().getOrDefault(sheet.getSheetName(), Map.of()));

                Long institutionDbId = actionUnit != null ? actionUnit.getCreatedByInstitution().getId() : null;
                forEachDataRow(sheet, errors, progress, typeLabelReader(cols, TYPE_LABEL1), row -> {
                    String identifier = getStringCellOrNull(row, cols, IDENTIFIANT);
                    if (identifier == null || identifier.isBlank()) return;

                    String title       = getStringCellOrNull(row, cols, "titre");
                    ConceptSeeder.ConceptKey type = conceptKeyFromColumnOrLabel(row, cols, TYPE_URI, TYPE_LABEL1,
                            Phase.TYPE_FIELD, institutionDbId);
                    String description  = getStringCellOrNull(row, cols, DESCRIPTION);
                    Integer orderNumber = getIntegerCellOrNull(row, cols, "ordre");
                    Integer lowerBound  = getIntegerCellOrNull(row, cols, "borne inferieure");
                    Integer upperBound  = getIntegerCellOrNull(row, cols, "borne superieure");
                    String authorEmail  = getStringCellOrNull(row, cols, "auteur");

                    ActionUnitSeeder.ActionUnitKey actionKey = actionUnit != null
                            ? new ActionUnitSeeder.ActionUnitKey(
                                    actionUnit.getFullIdentifier(),
                                    actionUnit.getCreatedByInstitution().getIdentifier())
                            : new ActionUnitSeeder.ActionUnitKey(
                                    getStringCellOrNull(row, cols, "projet"),
                                    getStringCellOrNull(row, cols, INSTITUTION));

                    Set<ConceptSeeder.ConceptKey> periods = conceptKeySetFromUriAndLabelColumns(row, cols,
                            "periodes uri", "periodes label", Phase.PERIOD_FIELD, institutionDbId);
                    Set<ConceptSeeder.ConceptKey> keywords = conceptKeySetFromUriAndLabelColumns(row, cols,
                            "mots cles uri", "mots cles label", Phase.KEYWORD_FIELD, institutionDbId);

                    result.add(new PhaseSeeder.PhaseSpecs(
                            identifier, title, type, description, orderNumber, lowerBound, upperBound, authorEmail, actionKey,
                            periods, keywords, row.getRowNum() + 1));
                });
            } catch (Exception e) {
                errors.add(new ImportError(sheet.getSheetName(), 0, "", HEADER_READ_ERROR_PREFIX + e.getMessage()));
            }
        }
        return result;
    }

    public List<ContainerSeeder.ContainerSpecs> parseContainers(List<Sheet> sheets, ActionUnitDTO actionUnit, SheetMetadata meta,
                                                                List<ImportError> errors, ImportProgress progress) {
        List<ContainerSeeder.ContainerSpecs> result = new ArrayList<>();
        Long institutionDbId = actionUnit != null ? actionUnit.getCreatedByInstitution().getId() : null;
        for (Sheet sheet : sheets) {
            try {
                Map<String, Integer> cols = indexRequiredColumns(sheet, meta, IDENTIFIANT);
                if (cols == null) continue;
                forEachDataRow(sheet, errors, progress, typeLabelReader(cols, TYPE_LABEL1), row -> {
                    String identifier = getStringCellOrNull(row, cols, IDENTIFIANT);
                    if (identifier == null || identifier.isBlank()) return;
                    result.add(new ContainerSeeder.ContainerSpecs(identifier.trim(),
                            conceptKeyFromColumnOrLabel(row, cols, TYPE_URI, TYPE_LABEL1, Container.TYPE_FIELD, institutionDbId),
                            row.getRowNum() + 1));
                });
            } catch (Exception e) {
                errors.add(new ImportError(sheet.getSheetName(), 0, "", HEADER_READ_ERROR_PREFIX + e.getMessage()));
            }
        }
        return result;
    }

    public List<DocumentSeeder.DocumentSpecs> parseDocuments(List<Sheet> sheets, ActionUnitDTO actionUnit, SheetMetadata meta,
                                                             List<ImportError> errors, ImportProgress progress) {
        List<DocumentSeeder.DocumentSpecs> result = new ArrayList<>();
        Long institutionDbId = actionUnit != null ? actionUnit.getCreatedByInstitution().getId() : null;
        for (Sheet sheet : sheets) {
            try {
                Map<String, Integer> cols = indexRequiredColumns(sheet, meta, IDENTIFIANT);
                if (cols == null) continue;
                forEachDataRow(sheet, errors, progress, typeLabelReader(cols, TYPE_LABEL1),
                        row -> parseRowToDocument(row, cols, institutionDbId).ifPresent(result::add));
            } catch (Exception e) {
                errors.add(new ImportError(sheet.getSheetName(), 0, "", HEADER_READ_ERROR_PREFIX + e.getMessage()));
            }
        }
        return result;
    }

    private Optional<DocumentSeeder.DocumentSpecs> parseRowToDocument(Row row, Map<String, Integer> cols, Long institutionDbId) {
        String identifier = getStringCellOrNull(row, cols, IDENTIFIANT);
        if (identifier == null || identifier.isBlank()) return Optional.empty();

        ConceptSeeder.ConceptKey type = conceptKeyFromColumnOrLabel(row, cols, TYPE_URI, TYPE_LABEL1, Document.TYPE_FIELD, institutionDbId);
        Set<ConceptSeeder.ConceptKey> natures = new LinkedHashSet<>();
        for (String label : parseContainerList(getStringCellOrNull(row, cols, "nature support"))) {
            natures.add(conceptKeyOfLabel(label, "nature support", Document.NATURE_FIELD_CODE, institutionDbId));
        }
        return Optional.of(new DocumentSeeder.DocumentSpecs(
                identifier.trim(),
                getStringCellOrNull(row, cols, "titre"),
                type,
                conceptKeyFromColumnOrLabel(row, cols, "categorie document uri", "categorie document label", Document.CATEGORY_FIELD, institutionDbId),
                getStringCellOrNull(row, cols, DESCRIPTION),
                natures,
                getStringCellOrNull(row, cols, "format"),
                parsePersonNames(getStringCellOrNull(row, cols, "auteurs")),
                parsePersonNames(getStringCellOrNull(row, cols, "contributeurs")),
                getStringCellOrNull(row, cols, "editeur"),
                parseDateOrYear(row, cols, "date de realisation"),
                getIntegerCellOrNull(row, cols, "nombre d'elements"),
                parseContainerList(getStringCellOrNull(row, cols, "elements associes")),
                parseContainerList(getStringCellOrNull(row, cols, ImportSchema.KEY_CONTAINERS)),
                getStringCellOrNull(row, cols, COMMENT),
                row.getRowNum() + 1));
    }

    private ConceptSeeder.ConceptKey conceptKeyOfLabel(String label, String column, String fieldCode, Long institutionId) {
        try {
            return resolveLabel(institutionId, fieldCode, label);
        } catch (Exception e) {
            throw new VocabularyResolutionException(fieldCode, "[colonne '" + columnLabel(column) + "'] : " + e.getMessage(), e);
        }
    }

    /** A full date, or a year alone (read as its first day). */
    private OffsetDateTime parseDateOrYear(Row row, Map<String, Integer> cols, String key) {
        String raw = getStringCellOrNull(row, cols, key);
        if (raw != null && raw.matches("\\d{4}")) {
            return LocalDate.of(Integer.parseInt(raw), Month.JANUARY, 1).atStartOfDay().atOffset(ZoneOffset.UTC);
        }
        return parseOptionalDate(row, cols, key);
    }

    /**
     * The persons of a cell, separated by « | » or « ; ». « Nom &amp; Prénom », as the national inventory writes them,
     * else « Prénom Nom ».
     */
    static List<DocumentSeeder.PersonName> parsePersonNames(String raw) {
        if (raw == null || raw.isBlank()) return List.of();
        List<DocumentSeeder.PersonName> names = new ArrayList<>();
        for (String part : raw.split("[|;]")) {
            String text = part.trim();
            if (text.isEmpty()) continue;
            int and = text.indexOf('&');
            int space = text.lastIndexOf(' ');
            String first = null;
            String last = null;
            if (and >= 0) {
                last = text.substring(0, and).trim();
                first = text.substring(and + 1).trim();
            } else if (space > 0) {
                first = text.substring(0, space).trim();
                last = text.substring(space + 1).trim();
            }
            boolean complete = first != null && !first.isEmpty() && !last.isEmpty();
            names.add(new DocumentSeeder.PersonName(complete ? first : null, complete ? last : null, text));
        }
        return names;
    }

    public List<StudySeeder.StudySpecs> parseStudies(List<Sheet> sheets, ActionUnitDTO actionUnit, SheetMetadata meta,
                                                     List<ImportError> errors, ImportProgress progress) {
        List<StudySeeder.StudySpecs> result = new ArrayList<>();
        Long institutionDbId = actionUnit != null ? actionUnit.getCreatedByInstitution().getId() : null;
        Map<String, Integer> generated = new HashMap<>();
        for (Sheet sheet : sheets) {
            try {
                Row header = sheet.getRow(0);
                if (header == null) continue;
                Map<String, Integer> cols = indexColumns(header, meta.columnAliases().getOrDefault(sheet.getSheetName(), Map.of()));
                forEachDataRow(sheet, errors, progress, typeLabelReader(cols, TYPE_LABEL1),
                        row -> parseRowToStudy(row, cols, institutionDbId, generated).ifPresent(result::add));
            } catch (Exception e) {
                errors.add(new ImportError(sheet.getSheetName(), 0, "", HEADER_READ_ERROR_PREFIX + e.getMessage()));
            }
        }
        return result;
    }

    private Optional<StudySeeder.StudySpecs> parseRowToStudy(Row row, Map<String, Integer> cols, Long institutionDbId,
                                                             Map<String, Integer> generated) {
        String identifier = getStringCellOrNull(row, cols, IDENTIFIANT);
        List<String> elements = parseContainerList(getStringCellOrNull(row, cols, "elements associes"));
        if (identifier == null || identifier.isBlank()) {
            if (elements.isEmpty()) return Optional.empty();
            identifier = studyIdentifier(elements.get(0), generated);
        }
        String period = getStringCellOrNull(row, cols, "periode traitement");
        String[] bounds = period == null ? new String[0] : period.split("&");
        List<DocumentSeeder.PersonName> managers = parsePersonNames(getStringCellOrNull(row, cols, "responsable traitement"));

        return Optional.of(new StudySeeder.StudySpecs(
                identifier.trim(),
                conceptKeyFromColumnOrLabel(row, cols, TYPE_URI, TYPE_LABEL1, Study.TYPE_FIELD, institutionDbId),
                parseDateOrYear(row, cols, "date etude"),
                getStringCellOrNull(row, cols, "code rapport"),
                bounds.length > 0 ? parseBound(bounds[0]) : null,
                bounds.length > 1 ? parseBound(bounds[1]) : null,
                getStringCellOrNull(row, cols, "lieu traitement"),
                managers.isEmpty() ? null : managers.get(0),
                getStringCellOrNull(row, cols, "identifiant traitement"),
                elements,
                getStringCellOrNull(row, cols, COMMENT),
                row.getRowNum() + 1));
    }

    /**
     * The identifier of a study whose line has none, made of the first element it is about, so that importing the same
     * file again updates it instead of creating another one.
     */
    private static String studyIdentifier(String element, Map<String, Integer> generated) {
        int rank = generated.merge(element, 1, Integer::sum);
        return "ETU-" + element + (rank > 1 ? "-" + rank : "");
    }

    /** One end of a period: a full date or a year. */
    private static OffsetDateTime parseBound(String raw) {
        String text = raw.trim();
        if (text.isEmpty()) return null;
        try {
            LocalDate date = text.matches("\\d{4}") ? LocalDate.of(Integer.parseInt(text), Month.JANUARY, 1) : LocalDate.parse(text);
            return date.atStartOfDay().atOffset(ZoneOffset.UTC);
        } catch (java.time.format.DateTimeParseException e) {
            throw new IllegalStateException("[colonne 'Période du traitement'] : date illisible '" + text + "'", e);
        }
    }

    /**
     * The cells mapped to fields of the project, per record.
     *
     * @param identifiersByRow row number → identifier, for the lines that have none of their own
     */
    List<ProjectFieldValues> parseFieldValues(List<Sheet> sheets, String tableId, SheetMetadata meta,
                                              Map<Integer, String> identifiersByRow) {
        List<ProjectFieldValues> result = new ArrayList<>();
        sheets.stream()
                .filter(sheet -> sheet.getRow(0) != null)
                .forEach(sheet -> addFieldValues(sheet, tableId, meta, identifiersByRow, result));
        return result;
    }

    private void addFieldValues(Sheet sheet, String tableId, SheetMetadata meta, Map<Integer, String> identifiersByRow,
                                List<ProjectFieldValues> result) {
        Map<String, Integer> cols = indexColumns(sheet.getRow(0),
                meta.columnAliases().getOrDefault(sheet.getSheetName(), Map.of()));
        boolean project = ImportSchema.CURRENT_PROJECT.equals(tableId);
        List<String> keys = cols.keySet().stream()
                .filter(key -> project ? ImportSchema.EXPECTED_COLUMNS.get(tableId).contains(key)
                        : ProjectFieldKeys.isProjectField(key))
                .toList();
        for (int r = 1; !keys.isEmpty() && r <= sheet.getLastRowNum(); r++) {
            Row row = sheet.getRow(r);
            if (row != null) {
                String identifier = project ? tableId : identifierOf(row, cols, identifiersByRow);
                Map<String, String> values = writtenValues(row, cols, keys);
                if (identifier != null && !values.isEmpty()) {
                    result.add(new ProjectFieldValues(tableId, identifier.trim(), values, sheet.getSheetName(), r + 1));
                }
            }
        }
    }

    /** The line's identifier, or the one that was made for it when the file gives none. */
    private String identifierOf(Row row, Map<String, Integer> cols, Map<Integer, String> identifiersByRow) {
        String identifier = getStringCellOrNull(row, cols, IDENTIFIANT);
        return identifier == null || identifier.isBlank() ? identifiersByRow.get(row.getRowNum() + 1) : identifier;
    }

    private Map<String, String> writtenValues(Row row, Map<String, Integer> cols, List<String> keys) {
        Map<String, String> values = new LinkedHashMap<>();
        for (String key : keys) {
            String value = cellAsWritten(row, cols, key);
            if (value != null && !value.isBlank()) values.put(key, value.trim());
        }
        return values;
    }

    /** The text of a cell; a date cell as {@code AAAA-MM-JJ}. */
    private String cellAsWritten(Row row, Map<String, Integer> cols, String key) {
        org.apache.poi.ss.usermodel.Cell cell = row.getCell(cols.get(key));
        if (cell != null && cell.getCellType() == org.apache.poi.ss.usermodel.CellType.NUMERIC
                && org.apache.poi.ss.usermodel.DateUtil.isCellDateFormatted(cell)) {
            return cell.getLocalDateTimeCellValue().toLocalDate().toString();
        }
        return getStringCellOrNull(row, cols, key);
    }

    /** The containers of a cell, separated by « & » as the national inventory writes them, or by « ; ». */
    static List<String> parseContainerList(String raw) {
        if (raw == null || raw.isBlank()) return List.of();
        return Arrays.stream(raw.split("[&;]")).map(String::trim).filter(v -> !v.isEmpty()).distinct().toList();
    }

    // -------------------------------------------------------------------------
    // URI helpers
    // -------------------------------------------------------------------------

    public String extractThesaurusDomain(String thesaurus) {
        if (thesaurus == null) return null;
        int idx = thesaurus.indexOf("?");
        if (idx < 0) {
            return thesaurus;
        }
        if (idx == 0) {
            return null;
        }
        return thesaurus.substring(0, idx - 1);
    }

    public Optional<String> extractIdtFromUri(String uri) {
        return extractQueryParam(uri, "idt=");
    }

    public Optional<String> extractIdcFromUri(String uri) {
        return extractQueryParam(uri, "idc=");
    }

    private Optional<String> extractQueryParam(String uri, String paramKey) {
        if (uri == null) return Optional.empty();
        int idx = uri.indexOf(paramKey);
        if (idx < 0) throw new IllegalStateException("URL de concept " + uri + " invalide");
        String sub = uri.substring(idx + paramKey.length());
        int amp = sub.indexOf('&');
        if (amp >= 0) sub = sub.substring(0, amp);
        return Optional.of(URLDecoder.decode(sub, StandardCharsets.UTF_8));
    }

    public ConceptSeeder.ConceptKey conceptKeyFromUri(String uri) {
        if (uri == null || uri.isBlank()) {
            return null;
        }
        String conceptId = extractIdcFromUri(uri).orElse(null);
        String vocabId   = extractIdtFromUri(uri).orElse(null);
        if (conceptId == null && vocabId == null) {
            return null;
        }
        return new ConceptSeeder.ConceptKey(vocabId, conceptId);
    }

    /** Reads the type label of a row, for the vocabulary errors of that row; {@code null} when it has none or cannot be read. */
    private static java.util.function.Function<Row, String> typeLabelReader(Map<String, Integer> cols, String labelKey) {
        return row -> {
            try {
                String label = getStringCellOrNull(row, cols, labelKey);
                return label == null || label.isBlank() ? null : label.trim();
            } catch (RuntimeException e) {
                return null;
            }
        };
    }

    /**
     * Reads a column's cell and parses it as a concept URI, tagging any failure — cell read
     * or URI parsing — with the column name so it surfaces correctly in the validation UI.
     */
    private ConceptSeeder.ConceptKey conceptKeyFromColumn(Row row, Map<String, Integer> cols, String key) {
        String raw = getStringCellOrNull(row, cols, key);
        try {
            return conceptKeyFromUri(raw);
        } catch (Exception e) {
            throw new IllegalStateException("[colonne '" + columnLabel(key) + "'] : " + e.getMessage(), e);
        }
    }

    /**
     * Resolves a concept from either a URI column or, if the URI is blank, a label column matched
     * against the institution's configured thesaurus for the given field code. The URI column
     * always wins when present — the label is only consulted as a fallback.
     */
    private ConceptSeeder.ConceptKey conceptKeyFromColumnOrLabel(Row row, Map<String, Integer> cols, String uriKey, String labelKey,
                                                                  String fieldCode, Long institutionId) {
        String uri = getStringCellOrNull(row, cols, uriKey);
        String label = getStringCellOrNull(row, cols, labelKey);
        if (uri != null && !uri.isBlank()) {
            ConceptSeeder.ConceptKey key = conceptKeyFromColumn(row, cols, uriKey);
            if (key == null) return null;
            // The label column may carry a human-readable hint even though the URI won the resolution —
            // keep it on the key purely so a later "concept not found" error can show it, not for lookups.
            return (label == null || label.isBlank()) ? key
                    : new ConceptSeeder.ConceptKey(key.vocabularyExtId(), key.conceptExtId(), label);
        }
        if (label == null || label.isBlank()) return null;
        if (institutionId == null) {
            throw new IllegalStateException("[colonne '" + columnLabel(labelKey) + "'] : résolution par label indisponible hors contexte projet");
        }
        try {
            return resolveLabel(institutionId, fieldCode, label);
        } catch (Exception e) {
            throw new VocabularyResolutionException(fieldCode, "[colonne '" + columnLabel(labelKey) + "'] : " + e.getMessage(), e);
        }
    }

    /**
     * Same as {@link #conceptKeyFromColumnOrLabel}, but also accepts a legacy single-column header
     * (pre-URI/label split) as a fallback source for the URI, so historical workbooks built before
     * that split keep working unchanged.
     */
    private ConceptSeeder.ConceptKey conceptKeyFromColumnOrLabelWithLegacy(Row row, Map<String, Integer> cols, String uriKey,
                                                                             String legacyUriKey, String labelKey,
                                                                             String fieldCode, Long institutionId) {
        String effectiveUriKey = cols.containsKey(uriKey) ? uriKey : legacyUriKey;
        return conceptKeyFromColumnOrLabel(row, cols, effectiveUriKey, labelKey, fieldCode, institutionId);
    }

    /**
     * Resolves a multi-valued concept column pair to a set of concept keys: a ';'/','-separated list
     * of URIs from {@code uriKey} plus a ';'/','-separated list of labels from {@code labelKey}
     * (each label resolved against the institution's thesaurus for the given field code), unioned
     * into one set — the list-column equivalent of {@link #conceptKeyFromColumnOrLabel}.
     */
    private Set<ConceptSeeder.ConceptKey> conceptKeySetFromUriAndLabelColumns(Row row, Map<String, Integer> cols,
                                                                                String uriKey, String labelKey,
                                                                                String fieldCode, Long institutionId) {
        Set<ConceptSeeder.ConceptKey> result = new LinkedHashSet<>();

        String uriRaw = getStringCellOrNull(row, cols, uriKey);
        for (String uri : parsePersonList(uriRaw)) {
            try {
                ConceptSeeder.ConceptKey key = conceptKeyFromUri(uri);
                if (key != null) result.add(key);
            } catch (Exception e) {
                throw new IllegalStateException("[colonne '" + columnLabel(uriKey) + "'] : " + e.getMessage(), e);
            }
        }

        String labelRaw = getStringCellOrNull(row, cols, labelKey);
        List<String> labels = parsePersonList(labelRaw);
        if (!labels.isEmpty() && institutionId == null) {
            throw new IllegalStateException("[colonne '" + columnLabel(labelKey) + "'] : résolution par label indisponible hors contexte projet");
        }
        for (String label : labels) {
            try {
                result.add(resolveLabel(institutionId, fieldCode, label));
            } catch (Exception e) {
                throw new VocabularyResolutionException(fieldCode, "[colonne '" + columnLabel(labelKey) + "'] : " + e.getMessage(), e);
            }
        }

        return result;
    }

    /** Every line starts without a known type. */
    private void forEachDataRow(Sheet sheet, List<ImportError> errors, ImportProgress progress, Consumer<Row> consumer) {
        forEachDataRow(sheet, errors, progress, row -> null, consumer);
    }

    private void forEachDataRow(Sheet sheet, List<ImportError> errors, ImportProgress progress,
                                Function<Row, String> typeLabelOf, Consumer<Row> consumer) {
        ExcelCellHelper.forEachDataRow(sheet, errors, progress, typeLabelOf, row -> {
            lineType.remove();
            consumer.accept(row);
        });
    }

    /** The term in the list set up for the field: on the project and the line's type, else where its code is read. */
    private ConceptSeeder.ConceptKey resolveLabel(Long institutionId, String fieldCode, String label) {
        try {
            return resolveExactLabel(institutionId, fieldCode, label);
        } catch (IllegalStateException e) {
            // a cell written as a sentence, whose term has no full stop
            if (!label.endsWith(".")) throw e;
            return resolveExactLabel(institutionId, fieldCode, label.substring(0, label.length() - 1).trim());
        }
    }

    private ConceptSeeder.ConceptKey resolveExactLabel(Long institutionId, String fieldCode, String label) {
        Long project = importedProject.get();
        if (project == null) {
            return keyOf(conceptService.resolveConceptByLabel(institutionId, fieldCode, label), label);
        }
        boolean isType = TYPE_FIELD_CODES.contains(fieldCode);
        CustomFieldConcept field = isType ? null : VOCABULARY_FIELDS.get(fieldCode);
        if (field != null && fieldConfigurationService != null) {
            Optional<List<ConceptDTO>> offered =
                    fieldConfigurationService.findOfferedByLabel(field, project, lineType.get(), label);
            if (offered.isPresent()) {
                if (offered.get().size() != 1) {
                    throw new IllegalStateException(offered.get().isEmpty()
                            ? "Concept '" + label + "' introuvable dans la liste du champ"
                            : "Label '" + label + "' ambigu dans la liste du champ");
                }
                ConceptDTO found = offered.get().get(0);
                return new ConceptSeeder.ConceptKey(found.getVocabulary().getExternalVocabularyId(), found.getExternalId(), label);
            }
        }
        Concept concept = conceptService.resolveConceptByLabel(institutionId, project, fieldCode, label);
        if (isType) {
            lineType.set(concept.getId());
        }
        return keyOf(concept, label);
    }

    private static ConceptSeeder.ConceptKey keyOf(Concept concept, String label) {
        return new ConceptSeeder.ConceptKey(concept.getVocabulary().getExternalVocabularyId(), concept.getExternalId(), label);
    }

    private static Map<String, CustomFieldConcept> vocabularyFields() {
        Map<String, CustomFieldConcept> fields = new HashMap<>();
        for (ConfigurableTable table : ConfigurableTable.projectScopedTables()) {
            SystemFieldCatalog.specsOf(table).stream()
                    .map(spec -> spec.field())
                    .filter(CustomFieldConceptFromFieldCode.class::isInstance)
                    .map(CustomFieldConceptFromFieldCode.class::cast)
                    .filter(field -> field.getFieldCode() != null)
                    .forEach(field -> fields.putIfAbsent(field.getFieldCode(), field));
        }
        return Map.copyOf(fields);
    }

}
