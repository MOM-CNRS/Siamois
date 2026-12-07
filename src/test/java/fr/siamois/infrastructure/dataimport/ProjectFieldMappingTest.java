package fr.siamois.infrastructure.dataimport;

import fr.siamois.domain.services.vocabulary.ConceptService;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class ProjectFieldMappingTest {

    private static final String WEIGHT = ProjectFieldKeys.of("th338", "1398");
    private static final Map<String, List<String>> COLUMNS = Map.of("mobilier", List.of("numero", "poids"));

    private static SheetMetadata meta() {
        return ImportTemplateMapper.exactMapping(Map.of("mobilier", ImportSchema.SPECIMEN),
                Map.of("mobilier", Map.of("numero", "identifiant", "poids", WEIGHT)), COLUMNS, Set.of());
    }

    @Test
    void aProjectField_goesThroughATemplate() {
        var definition = ImportTemplateMapper.fromSheetMetadata(meta(), COLUMNS, "id", "nom", "1.0.0");

        assertThat(ImportTemplateMapper.check(definition)).isEmpty();
        assertThat(ImportTemplateMapper.toSheetMetadata(definition).columnAliases().get("mobilier"))
                .containsEntry("poids", WEIGHT);
    }

    @Test
    void aUnit_goesThroughATemplateAndIsWrittenAfterEachNumber() throws IOException {
        var rules = new ColumnRules(Map.of(), Map.of(), Map.of(), Map.of(), Map.of("poids", "g"));
        var meta = ImportTemplateMapper.exactMapping(Map.of("mobilier", ImportSchema.SPECIMEN),
                Map.of("mobilier", Map.of("numero", "identifiant", "poids", WEIGHT)), COLUMNS, Set.of(), Map.of(),
                Map.of("mobilier", rules));
        var definition = fr.siamois.domain.models.exporttemplate.ExportTemplateJson.parse(
                fr.siamois.domain.models.exporttemplate.ExportTemplateJson.toJson(
                        ImportTemplateMapper.fromSheetMetadata(meta, COLUMNS, "id", "nom", "1.0.0")));
        assertThat(ImportTemplateMapper.toSheetMetadata(definition).rules().get("mobilier").units())
                .containsEntry("poids", "g");

        try (XSSFWorkbook workbook = new XSSFWorkbook()) {
            var sheet = workbook.createSheet("mobilier");
            var head = sheet.createRow(0);
            head.createCell(0).setCellValue("numero");
            head.createCell(1).setCellValue("poids");
            var row = sheet.createRow(1);
            row.createCell(0).setCellValue("M1");
            row.createCell(1).setCellValue("0,8");

            var applied = ColumnRuleApplier.apply(workbook, meta);

            var values = new OOXMLImportService(Mockito.mock(ConceptService.class))
                    .parseFieldValues(List.of(sheet), ImportSchema.SPECIMEN, applied, Map.of());
            assertThat(values).singleElement().satisfies(line ->
                    assertThat(line.values()).containsEntry(WEIGHT, "0,8 g"));
        }
    }

    @Test
    void theProjectSheet_isReadByItsColumnNames() throws IOException {
        try (XSSFWorkbook workbook = new XSSFWorkbook()) {
            var sheet = workbook.createSheet("OA");
            var head = sheet.createRow(0);
            head.createCell(0).setCellValue("code_OA_NAT");
            head.createCell(1).setCellValue("intitule_OA");
            var row = sheet.createRow(1);
            row.createCell(0).setCellValue("0612659");
            row.createCell(1).setCellValue("Vieux Capucins");
            var meta = ImportTemplateMapper.exactMapping(Map.of("OA", ImportSchema.CURRENT_PROJECT),
                    Map.of("OA", Map.of("code_OA_NAT", "code oa", "intitule_OA", "nom")),
                    Map.of("OA", List.of("code_OA_NAT", "intitule_OA")), Set.of());

            var values = new OOXMLImportService(Mockito.mock(ConceptService.class))
                    .parseFieldValues(List.of(sheet), ImportSchema.CURRENT_PROJECT, meta, Map.of());

            assertThat(values).singleElement().satisfies(line ->
                    assertThat(line.values()).containsEntry("code oa", "0612659").containsEntry("nom", "Vieux Capucins"));
        }
    }

    @Test
    void splitListAndConcat_rewriteTheCellsAndGoThroughATemplate() throws IOException {
        var headers = List.of("nom prenom", "ville", "rue", "mots");
        var columns = Map.of("feuille", headers);
        var rules = new ColumnRules(
                Map.of("nom prenom", new ColumnRules.Split("&", List.of("responsable scientifique", "code oa"))),
                Map.of(), Map.of("commentaire", " - "));
        var listRules = new ColumnRules(rules.splits(), Map.of("mots", "/"), rules.joins());
        var meta = ImportTemplateMapper.exactMapping(Map.of("feuille", ImportSchema.CURRENT_PROJECT),
                Map.of("feuille", Map.of("ville", "commentaire", "rue", "commentaire", "mots", "sujets")),
                columns, Set.of(), Map.of(), Map.of("feuille", listRules));

        var definition = ImportTemplateMapper.fromSheetMetadata(meta, columns, "id", "nom", "1.0.0");
        assertThat(ImportTemplateMapper.check(definition)).isEmpty();
        assertThat(ImportTemplateMapper.toSheetMetadata(definition).rules().get("feuille")).isEqualTo(listRules);
        var reread = fr.siamois.domain.models.exporttemplate.ExportTemplateJson.parse(
                fr.siamois.domain.models.exporttemplate.ExportTemplateJson.toJson(definition));
        assertThat(ImportTemplateMapper.toSheetMetadata(reread).rules().get("feuille")).isEqualTo(listRules);

        try (XSSFWorkbook workbook = new XSSFWorkbook()) {
            var sheet = workbook.createSheet("feuille");
            var head = sheet.createRow(0);
            var row = sheet.createRow(1);
            var values = List.of("Fissette & Séverine", "Chartres", "Capucins", "Voirie / Fosse");
            for (int i = 0; i < headers.size(); i++) {
                head.createCell(i).setCellValue(headers.get(i));
                row.createCell(i).setCellValue(values.get(i));
            }

            var applied = ColumnRuleApplier.apply(workbook, meta);
            var line = new OOXMLImportService(Mockito.mock(ConceptService.class))
                    .parseFieldValues(List.of(sheet), ImportSchema.CURRENT_PROJECT, applied, Map.of()).get(0);

            assertThat(line.values())
                    .containsEntry("responsable scientifique", "Fissette")
                    .containsEntry("code oa", "Séverine")
                    .containsEntry("commentaire", "Chartres - Capucins")
                    .containsEntry("sujets", "Voirie;Fosse");
        }
    }

    @Test
    void personNames_takeTheirOwnSeparator() throws IOException {
        var columns = Map.of("p", List.of("auteur"));
        var meta = ImportTemplateMapper.exactMapping(Map.of("p", ImportSchema.SPECIMEN),
                Map.of("p", Map.of("auteur", "collecteurs noms")), columns, Set.of(), Map.of(),
                Map.of("p", new ColumnRules(Map.of(), Map.of("auteur", ","), Map.of())));
        try (XSSFWorkbook workbook = new XSSFWorkbook()) {
            var sheet = workbook.createSheet("p");
            sheet.createRow(0).createCell(0).setCellValue("auteur");
            sheet.createRow(1).createCell(0).setCellValue("Astruc, Juliette | Fissette, Séverine");

            ColumnRuleApplier.apply(workbook, meta);

            var names = OOXMLImportService.parsePersonNames(sheet.getRow(1).getCell(1).getStringCellValue());
            assertThat(names).extracting("firstname").containsExactly("Juliette", "Séverine");
        }
    }

    @Test
    void oneColumn_canFeedSeveralFields() throws IOException {
        var columns = Map.of("p", List.of("matiere"));
        var rules = new ColumnRules(Map.of(), Map.of(), Map.of(), Map.of("matiere", List.of("categorie label")));
        var meta = ImportTemplateMapper.exactMapping(Map.of("p", ImportSchema.SPECIMEN),
                Map.of("p", Map.of("matiere", "matiere label")), columns, Set.of(), Map.of(), Map.of("p", rules));
        var reread = ImportTemplateMapper.toSheetMetadata(
                ImportTemplateMapper.fromSheetMetadata(meta, columns, "id", "nom", "1.0.0"));
        try (XSSFWorkbook workbook = new XSSFWorkbook()) {
            var sheet = workbook.createSheet("p");
            sheet.createRow(0).createCell(0).setCellValue("matiere");
            sheet.createRow(1).createCell(0).setCellValue("métal");

            var aliases = ColumnRuleApplier.apply(workbook, reread).columnAliases().get("p");

            var read = ExcelCellHelper.indexColumns(sheet.getRow(0), aliases);
            assertThat(read).containsKeys("matiere label", "categorie label");
            assertThat(read.values().stream().map(i -> sheet.getRow(1).getCell(i).getStringCellValue())
                    .filter("métal"::equals)).hasSizeGreaterThanOrEqualTo(2);
        }
    }

    @Test
    void aTemplate_keepsItsRulesWhenTheFileIsRead_andCutsAtEitherSeparator() throws IOException {
        var columns = Map.of("p", List.of("det", "date"));
        var meta = ImportTemplateMapper.exactMapping(Map.of("p", ImportSchema.CURRENT_PROJECT), Map.of(), columns,
                Set.of(), Map.of(), Map.of("p", new ColumnRules(
                        Map.of("det", new ColumnRules.Split(",|&", List.of("code oa", "commentaire")),
                                "date", new ColumnRules.Split("&", List.of("debut terrain"))),
                        Map.of(), Map.of(), Map.of("det", List.of("nom")))));
        var imposed = ImportTemplateMapper.toSheetMetadata(
                ImportTemplateMapper.fromSheetMetadata(meta, columns, "id", "nom", "1.0.0"));

        try (XSSFWorkbook workbook = new XSSFWorkbook()) {
            var sheet = workbook.createSheet("p");
            var head = sheet.createRow(0);
            head.createCell(0).setCellValue("det");
            head.createCell(1).setCellValue("date");
            var row = sheet.createRow(1);
            row.createCell(0).setCellValue("tegula, imbrex & brique");
            row.createCell(1).setCellValue("2020 & 2021");
            var service = new OOXMLImportService(Mockito.mock(ConceptService.class));
            var read = ColumnRuleApplier.apply(workbook, service.readSheetMetadata(workbook, imposed));
            var cols = ExcelCellHelper.indexColumns(sheet.getRow(0), read.columnAliases().get("p"));

            assertThat(ExcelCellHelper.getStringCellOrNull(sheet.getRow(1), cols, "code oa")).isEqualTo("tegula");
            assertThat(ExcelCellHelper.getStringCellOrNull(sheet.getRow(1), cols, "commentaire"))
                    .isEqualTo("imbrex & brique");
            assertThat(ExcelCellHelper.getStringCellOrNull(sheet.getRow(1), cols, "nom"))
                    .isEqualTo("tegula, imbrex & brique");
            assertThat(ExcelCellHelper.getStringCellOrNull(sheet.getRow(1), cols, "debut terrain")).isEqualTo("2020");
        }
    }

    @Test
    void parseFieldValues_readsTheMappedCells() throws IOException {
        try (XSSFWorkbook workbook = new XSSFWorkbook()) {
            var sheet = workbook.createSheet("mobilier");
            var head = sheet.createRow(0);
            head.createCell(0).setCellValue("numero");
            head.createCell(1).setCellValue("poids");
            var row = sheet.createRow(1);
            row.createCell(0).setCellValue("MET_1");
            row.createCell(1).setCellValue("0,5");
            sheet.createRow(2).createCell(0).setCellValue("MET_2");

            var values = new OOXMLImportService(Mockito.mock(ConceptService.class))
                    .parseFieldValues(List.of(sheet), ImportSchema.SPECIMEN, meta(), Map.of());

            assertThat(values).singleElement().satisfies(line -> {
                assertThat(line.identifier()).isEqualTo("MET_1");
                assertThat(line.values()).containsExactly(Map.entry(WEIGHT, "0,5"));
            });
        }
    }
}
