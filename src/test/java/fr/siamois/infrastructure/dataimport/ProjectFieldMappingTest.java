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
