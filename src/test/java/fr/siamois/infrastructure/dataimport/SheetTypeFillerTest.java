package fr.siamois.infrastructure.dataimport;

import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class SheetTypeFillerTest {

    private static void row(Sheet sheet, int index, String... values) {
        Row row = sheet.createRow(index);
        for (int i = 0; i < values.length; i++) {
            row.createCell(i).setCellValue(values[i]);
        }
    }

    private static SheetMetadata meta(Map<String, String> aliases) {
        return new SheetMetadata(Map.of(ImportSchema.SPECIMEN, List.of("prelevement")),
                Map.of("prelevement", aliases), true, Map.of("prelevement", "Prélèvement"));
    }

    @Test
    void fill_addsATypeColumn_whenTheSheetHasNone() throws IOException {
        try (XSSFWorkbook workbook = new XSSFWorkbook()) {
            Sheet sheet = workbook.createSheet("prelevement");
            row(sheet, 0, "numero");
            row(sheet, 1, "1");
            row(sheet, 2, "");

            SheetTypeFiller.fill(workbook, meta(Map.of()));

            assertThat(sheet.getRow(0).getCell(1).getStringCellValue()).isEqualTo("categorie label");
            assertThat(sheet.getRow(1).getCell(1).getStringCellValue()).isEqualTo("Prélèvement");
            assertThat(sheet.getRow(2).getCell(1)).isNull();
        }
    }

    @Test
    void fill_keepsTheTypeOfARow() throws IOException {
        try (XSSFWorkbook workbook = new XSSFWorkbook()) {
            Sheet sheet = workbook.createSheet("prelevement");
            row(sheet, 0, "objet-lot", "numero");
            row(sheet, 1, "lot", "1");
            row(sheet, 2, "", "2");

            SheetTypeFiller.fill(workbook, meta(Map.of("objet-lot", "categorie label")));

            assertThat(sheet.getRow(0).getLastCellNum()).isEqualTo((short) 2);
            assertThat(sheet.getRow(1).getCell(0).getStringCellValue()).isEqualTo("lot");
            assertThat(sheet.getRow(2).getCell(0).getStringCellValue()).isEqualTo("Prélèvement");
        }
    }

    @Test
    void sheetType_goesThroughATemplate() {
        SheetMetadata meta = ImportTemplateMapper.exactMapping(Map.of("prelevement", ImportSchema.SPECIMEN),
                Map.of(), Map.of("prelevement", List.of("numero")), java.util.Set.of(),
                Map.of("prelevement", "Prélèvement"));

        var definition = ImportTemplateMapper.fromSheetMetadata(meta,
                Map.of("prelevement", List.of("numero")), "id", "nom", "1.0.0");

        assertThat(ImportTemplateMapper.check(definition, true)).isEmpty();
        assertThat(ImportTemplateMapper.toSheetMetadata(definition).sheetTypes())
                .containsEntry("prelevement", "Prélèvement");
    }
}
