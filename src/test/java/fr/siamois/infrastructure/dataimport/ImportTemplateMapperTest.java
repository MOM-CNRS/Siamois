package fr.siamois.infrastructure.dataimport;

import fr.siamois.domain.models.exporttemplate.ExportTemplateDefinition;
import fr.siamois.domain.models.exporttemplate.ExportTemplateJson;
import fr.siamois.domain.models.misc.ImportProgress;
import fr.siamois.domain.services.vocabulary.ConceptService;
import fr.siamois.infrastructure.database.initializer.seeder.RecordingUnitSeeder;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ImportTemplateMapperTest {

    private static final String UE = "Unité d'enregistrement";

    /** Un modèle d'import : la feuille « Contextes » du fichier alimente les UE. */
    private static final String CONTEXTES = "{\"version\":3,\"id\":\"i-1\",\"templateVersion\":\"1.0.0\",\"name\":\"Fichier Chartres\","
            + "\"sources\":{\"Contextes_1\":{\"kind\":\"TABLE\",\"name\":\"Contextes\"}},"
            + "\"root_connections\":[{\"target_root\":\"" + UE + "\",\"source_topterm\":\"Contextes_1\"}],"
            + "\"schema_target\":{\"" + UE + ".Identifiant\":{\"type\":\"text\"},\"" + UE + ".Nature\":{\"type\":\"text\"}},"
            + "\"fields\":["
            + "{\"target\":\"" + UE + ".Identifiant\",\"source\":\"Contextes_1\",\"field\":\"Couche\"},"
            + "{\"target\":\"" + UE + ".Nature\",\"source\":\"Contextes_1\",\"field\":\"Matériau\"}]}";

    private static ExportTemplateDefinition parse(String json) {
        return ExportTemplateJson.parse(json);
    }

    @Test
    void check_directMappingOfFileColumns_isValid() {
        assertThat(ImportTemplateMapper.check(parse(CONTEXTES))).isEmpty();
    }

    @Test
    void toSheetMetadata_mapsSheetsAndColumnsToInternalKeys() {
        SheetMetadata meta = ImportTemplateMapper.toSheetMetadata(parse(CONTEXTES));

        assertThat(meta.tableToSheets()).containsExactly(Map.entry(ImportSchema.RECORDING_UNIT, List.of("Contextes")));
        assertThat(meta.columnAliases().get("Contextes"))
                .containsEntry("couche", "identifiant")
                .containsEntry("materiau", "nature label");
    }

    @Test
    void toSheetMetadata_isReadByTheParsers() {
        Workbook wb = new XSSFWorkbook();
        Sheet sheet = wb.createSheet("Contextes");
        Row header = sheet.createRow(0);
        header.createCell(0).setCellValue("Couche");
        header.createCell(1).setCellValue("Description");
        Row data = sheet.createRow(1);
        data.createCell(0).setCellValue("UE-12");
        data.createCell(1).setCellValue("limon");
        OOXMLImportService service = new OOXMLImportService(Mockito.mock(ConceptService.class));

        List<RecordingUnitSeeder.RecordingUnitSpecs> specs = service.parseRecordingUnits(
                List.of(sheet), OOXMLImportService.ImportScope.ALL, null,
                ImportTemplateMapper.toSheetMetadata(parse(CONTEXTES)), new ArrayList<>(), new ImportProgress());

        assertThat(specs).hasSize(1);
        assertThat(specs.get(0).fullIdentifier()).isEqualTo("UE-12");
        assertThat(specs.get(0).description()).isEqualTo("limon");
    }

    @Test
    void toSheetMetadata_sheetDeclaredWithoutColumns_isMappedByName() {
        String json = "{\"version\":3,\"id\":\"i-2\",\"templateVersion\":\"1.0.0\",\"name\":\"Feuille seule\","
                + "\"sources\":{\"Contextes_1\":{\"kind\":\"TABLE\",\"name\":\"Contextes\"}},"
                + "\"root_connections\":[{\"target_root\":\"" + UE + "\",\"source_topterm\":\"Contextes_1\"}],"
                + "\"schema_target\":{},\"fields\":[]}";

        ExportTemplateDefinition definition = parse(json);

        assertThat(ImportTemplateMapper.check(definition)).isEmpty();
        SheetMetadata meta = ImportTemplateMapper.toSheetMetadata(definition);
        assertThat(meta.tableToSheets()).containsEntry(ImportSchema.RECORDING_UNIT, List.of("Contextes"));
        assertThat(meta.columnAliases()).isEmpty();
    }

    @Test
    void toSheetMetadata_severalSheetsForOneTable_andPerSheetColumnNames() {
        String json = "{\"version\":3,\"id\":\"i-3\",\"templateVersion\":\"1.0.0\",\"name\":\"Deux feuilles\","
                + "\"sources\":{\"A_1\":{\"kind\":\"TABLE\",\"name\":\"Fouille 2023\"},\"A_2\":{\"kind\":\"TABLE\",\"name\":\"Fouille 2024\"}},"
                + "\"root_connections\":[{\"target_root\":\"" + UE + "\",\"source_topterm\":\"A_1\"},"
                + "{\"target_root\":\"" + UE + "\",\"source_topterm\":\"A_2\"}],"
                + "\"schema_target\":{\"" + UE + ".Identifiant\":{}},"
                + "\"fields\":[{\"target\":\"" + UE + ".Identifiant\",\"source\":\"A_1\",\"field\":\"N°\"},"
                + "{\"target\":\"" + UE + ".Identifiant\",\"source\":\"A_2\",\"field\":\"Numéro\"}]}";

        SheetMetadata meta = ImportTemplateMapper.toSheetMetadata(parse(json));

        assertThat(meta.tableToSheets().get(ImportSchema.RECORDING_UNIT)).containsExactly("Fouille 2023", "Fouille 2024");
        assertThat(meta.columnAliases().get("Fouille 2023")).containsOnly(Map.entry("n°", "identifiant"));
        assertThat(meta.columnAliases().get("Fouille 2024")).containsOnly(Map.entry("numero", "identifiant"));
    }

    @Test
    void check_reportsWhatAnImportCannotRead() {
        String json = "{\"version\":3,\"id\":\"i-4\",\"templateVersion\":\"1.0.0\",\"name\":\"Hors périmètre\","
                + "\"sources\":{\"UE_1\":{\"kind\":\"ENTITY\",\"entity\":\"RECORDING_UNIT\"},"
                + "\"B_1\":{\"kind\":\"TABLE\",\"name\":\"Contextes\"}},"
                + "\"root_connections\":[{\"target_root\":\"" + UE + "\",\"source_topterm\":\"UE_1\"},"
                + "{\"target_root\":\"Inconnue\",\"source_topterm\":\"B_1\"},"
                + "{\"target_root\":\"Lieu\",\"source_topterm\":\"B_1\"}],"
                + "\"schema_target\":{\"" + UE + ".Identifiant\":{},\"Lieu.Colonne inventée\":{},\"Lieu.Intitulé\":{},\"Lieu.Type\":{}},"
                + "\"fields\":[{\"target\":\"Lieu.Colonne inventée\",\"source\":\"B_1\",\"field\":\"x\"},"
                + "{\"target\":\"Lieu.Intitulé\",\"source\":\"B_1\",\"constant\":\"fixe\"}]}";

        List<String> problems = ImportTemplateMapper.check(parse(json));

        assertThat(problems).anySatisfy(p -> assertThat(p).contains(UE).contains("kind TABLE"));
        assertThat(problems).anySatisfy(p -> assertThat(p).contains("Inconnue").contains("unknown SIAMOIS table"));
        assertThat(problems).anySatisfy(p -> assertThat(p).contains("Colonne inventée").contains("unknown column"));
        assertThat(problems).anySatisfy(p -> assertThat(p).contains("Lieu / Intitulé").contains("direct mapping"));
        assertThat(problems).anySatisfy(p -> assertThat(p).contains("Lieu / Type").contains("no column of the file"));
    }

    @Test
    void standardTemplate_isValid_andSurvivesItsJson() {
        ExportTemplateDefinition standard = ImportTemplateMapper.standardTemplate();

        assertThat(ImportTemplateMapper.check(standard)).isEmpty();
        assertThat(ImportTemplateMapper.check(ExportTemplateJson.parse(ExportTemplateJson.toJson(standard)))).isEmpty();
        assertThat(ImportTemplateMapper.toSheetMetadata(ExportTemplateJson.parse(ExportTemplateJson.toJson(standard))))
                .isEqualTo(ImportTemplateMapper.toSheetMetadata(standard));
    }

    @Test
    void standardTemplate_readsAWorkbookLikeTheDefaultNamesDo() {
        Workbook wb = new XSSFWorkbook();
        Sheet sheet = wb.createSheet("Unité d'enregistrement");
        Row header = sheet.createRow(0);
        header.createCell(0).setCellValue("Identifiant");
        header.createCell(1).setCellValue("Description");
        Row data = sheet.createRow(1);
        data.createCell(0).setCellValue("UE-1");
        data.createCell(1).setCellValue("sable");
        OOXMLImportService service = new OOXMLImportService(Mockito.mock(ConceptService.class));

        SheetMetadata fromTemplate = service.readSheetMetadata(wb, ImportTemplateMapper.toSheetMetadata(ImportTemplateMapper.standardTemplate()));
        SheetMetadata fromWorkbook = service.readSheetMetadata(wb);

        assertThat(fromTemplate.tableToSheets().get(ImportSchema.RECORDING_UNIT))
                .isEqualTo(fromWorkbook.tableToSheets().get(ImportSchema.RECORDING_UNIT));
        assertThat(fromTemplate.columnAliases().get("Unité d'enregistrement"))
                .containsAllEntriesOf(fromWorkbook.columnAliases().get("Unité d'enregistrement"));
    }

    @Test
    void importedTemplate_replacesTheMetaSheetOfTheFile() throws java.io.IOException {
        Workbook wb = new XSSFWorkbook();
        Sheet sheet = wb.createSheet("Contextes");
        sheet.createRow(0).createCell(0).setCellValue("Couche");
        sheet.createRow(1).createCell(0).setCellValue("UE-7");
        Sheet meta = wb.createSheet(ImportSchema.META_SHEET);
        Row metaHeader = meta.createRow(0);
        metaHeader.createCell(0).setCellValue(ImportSchema.META_TABLE);
        metaHeader.createCell(1).setCellValue(ImportSchema.META_SHEET_NAME);
        Row metaRow = meta.createRow(1);
        metaRow.createCell(0).setCellValue("Lieu");
        metaRow.createCell(1).setCellValue("Contextes");
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        wb.write(out);
        OOXMLImportService service = new OOXMLImportService(Mockito.mock(ConceptService.class));
        SheetMetadata imposed = ImportTemplateMapper.toSheetMetadata(parse(CONTEXTES));

        ImportResult result = service.importFromExcel(new java.io.ByteArrayInputStream(out.toByteArray()),
                OOXMLImportService.ImportScope.ALL, null, new ImportProgress(), imposed);

        assertThat(result.meta().tableToSheets().get(ImportSchema.RECORDING_UNIT)).containsExactly("Contextes");
        assertThat(result.meta().tableToSheets().get(ImportSchema.SPATIAL_UNIT)).isNull();
        assertThat(result.specs().recordingUnits()).extracting(RecordingUnitSeeder.RecordingUnitSpecs::fullIdentifier)
                .containsExactly("UE-7");
    }

    @Test
    void metaSheetNamesWrittenInAnotherCase_areTheWorkbookOnes() {
        Workbook wb = new XSSFWorkbook();
        wb.createSheet("Contextes").createRow(0).createCell(0).setCellValue("Couche");
        SheetMetadata imposed = new SheetMetadata(
                Map.of(ImportSchema.RECORDING_UNIT, List.of("contextes")),
                Map.of("contextes", Map.of("couche", "identifiant")));

        SheetMetadata read = new OOXMLImportService(Mockito.mock(ConceptService.class)).readSheetMetadata(wb, imposed);

        assertThat(read.tableToSheets().get(ImportSchema.RECORDING_UNIT)).containsExactly("Contextes");
        assertThat(read.columnAliases().get("Contextes")).containsEntry("couche", "identifiant");
    }

    @Test
    void exactMapping_isReadAsIs_aSheetNamedLikeATableIsNotPickedUpUnlessChosen() throws java.io.IOException {
        Workbook wb = new XSSFWorkbook();
        Sheet sheet = wb.createSheet("Unité d'enregistrement");
        sheet.createRow(0).createCell(0).setCellValue("Identifiant");
        sheet.createRow(1).createCell(0).setCellValue("UE-9");
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        wb.write(out);
        OOXMLImportService service = new OOXMLImportService(Mockito.mock(ConceptService.class));
        // the person left that sheet without a table
        SheetMetadata exact = ImportTemplateMapper.exactMapping(
                Map.of("Unité d'enregistrement", ""), Map.of(),
                Map.of("Unité d'enregistrement", List.of("Identifiant")), java.util.Set.of());

        ImportResult result = service.importFromExcel(new java.io.ByteArrayInputStream(out.toByteArray()),
                OOXMLImportService.ImportScope.ALL, null, new ImportProgress(), exact);

        assertThat(result.specs().recordingUnits()).isEmpty();
        assertThat(result.fileHasMeta()).isFalse();
    }

    @Test
    void exactMapping_isAuthoritative_andIgnoresTheColumnsNotChosen() {
        Map<String, List<String>> cols = Map.of("Contextes", List.of("Couche", "Matériau", "Notes"));

        SheetMetadata meta = ImportTemplateMapper.exactMapping(
                Map.of("Contextes", ImportSchema.RECORDING_UNIT),
                Map.of("Contextes", Map.of("Couche", "identifiant", "Matériau", "nature label")),
                cols, java.util.Set.of());

        assertThat(meta.exact()).isTrue();
        assertThat(meta.tableToSheets().get(ImportSchema.RECORDING_UNIT)).containsExactly("Contextes");
        assertThat(meta.tableToSheets().get(ImportSchema.SPATIAL_UNIT)).isEmpty();
        assertThat(meta.columnAliases().get("Contextes"))
                .containsEntry("couche", "identifiant").containsEntry("materiau", "nature label")
                .containsEntry("notes", ImportSchema.IGNORED_COLUMN);
    }

    @Test
    void exactMapping_aSheetPutOnAnotherTable_isReadAgainByTheUsualNames() {
        Map<String, List<String>> cols = Map.of("Lieux", List.of("Nom", "Zorglub"));

        SheetMetadata meta = ImportTemplateMapper.exactMapping(
                Map.of("Lieux", ImportSchema.SPATIAL_UNIT),
                Map.of("Lieux", Map.of("Nom", "nature label")),
                cols, java.util.Set.of("Lieux"));

        assertThat(meta.columnAliases().get("Lieux").get("nom")).isEqualTo("nom");
        assertThat(meta.columnAliases().get("Lieux").get("zorglub")).isEqualTo(ImportSchema.IGNORED_COLUMN);
    }

    @Test
    void exactMapping_aSheetWithNoTable_isLeftOut() {
        SheetMetadata meta = ImportTemplateMapper.exactMapping(
                Map.of("Notes", ""), Map.of(), Map.of("Notes", List.of("A")), java.util.Set.of());

        assertThat(meta.tableToSheets().values()).allMatch(List::isEmpty);
        assertThat(meta.columnAliases()).doesNotContainKey("Notes");
    }

    @Test
    void autoRecognize_findsTheColumnsByTheirUsualName() {
        assertThat(ImportTemplateMapper.autoRecognize(ImportSchema.RECORDING_UNIT, List.of("Identifiant", "Machin")))
                .containsOnly(Map.entry("Identifiant", "identifiant"));
    }

    @Test
    void fromSheetMetadata_roundTripsWithToSheetMetadata_underTheFileHeaders() {
        SheetMetadata meta = new SheetMetadata(
                Map.of(ImportSchema.RECORDING_UNIT, List.of("Contextes", "Absente")),
                Map.of("Contextes", Map.of("couche", "identifiant", "materiau", "nature label")));
        Map<String, List<String>> fileColumns = Map.of("Contextes", List.of("Couche", "Matériau", "Notes"));

        ExportTemplateDefinition template = ImportTemplateMapper.fromSheetMetadata(meta, fileColumns, "id-1", "Chartres", "1.0.0");

        assertThat(ImportTemplateMapper.check(template)).isEmpty();
        assertThat(template.sheets()).hasSize(1);
        SheetMetadata back = ImportTemplateMapper.toSheetMetadata(ExportTemplateJson.parse(ExportTemplateJson.toJson(template)));
        assertThat(back.tableToSheets()).containsOnly(Map.entry(ImportSchema.RECORDING_UNIT, List.of("Contextes")));
        assertThat(back.columnAliases().get("Contextes"))
                .containsOnly(Map.entry("couche", "identifiant"), Map.entry("materiau", "nature label"));
        assertThat(template.version()).isEqualTo("1.0.0");
    }

    @Test
    void fromSheetMetadata_doesNotWriteTheIgnoredColumns() {
        SheetMetadata meta = new SheetMetadata(
                Map.of(ImportSchema.RECORDING_UNIT, List.of("Contextes")),
                Map.of("Contextes", Map.of("couche", "identifiant", "notes", ImportSchema.IGNORED_COLUMN)), true);

        ExportTemplateDefinition template = ImportTemplateMapper.fromSheetMetadata(
                meta, Map.of("Contextes", List.of("Couche", "Notes")), "id", "N", "1.0.0");

        assertThat(ImportTemplateMapper.toSheetMetadata(template).columnAliases().get("Contextes"))
                .containsOnly(Map.entry("couche", "identifiant"));
    }

    @Test
    void assignableFields_dropTheColumnsAProjectImportIgnores() {
        assertThat(ImportTemplateMapper.assignableFields(ImportSchema.PHASE).values())
                .contains("Identifiant", "Titre").doesNotContain("Institution", "Projet");
    }
}
