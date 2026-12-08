package fr.siamois.infrastructure.dataimport;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

class DocumentParsingTest {

    @Test
    void parseStudies_namesAStudyWithoutIdentifierAfterItsElement() throws java.io.IOException {
        try (var workbook = new org.apache.poi.xssf.usermodel.XSSFWorkbook()) {
            var sheet = workbook.createSheet("Etudes");
            sheet.createRow(0).createCell(0).setCellValue("Éléments associés");
            sheet.createRow(1).createCell(0).setCellValue("0612659_MET_1000.2");
            sheet.createRow(2).createCell(0).setCellValue("0612659_MET_1000.2");
            var service = new OOXMLImportService(org.mockito.Mockito.mock(fr.siamois.domain.services.vocabulary.ConceptService.class));
            var meta = new SheetMetadata(java.util.Map.of(), java.util.Map.of("Etudes",
                    java.util.Map.of("elements associes", "elements associes")));

            var studies = service.parseStudies(java.util.List.of(sheet), null, meta, new java.util.ArrayList<>(),
                    new fr.siamois.domain.models.misc.ImportProgress());

            assertThat(studies).extracting("identifier")
                    .containsExactly("ETU-0612659_MET_1000.2", "ETU-0612659_MET_1000.2-2");
        }
    }

    @Test
    void parsePersonNames_readsTheInventoryFormAndThePlainOne() {
        assertThat(OOXMLImportService.parsePersonNames("Le Gall & Anne | Robert Dupont | Inrap"))
                .extracting("firstname", "lastname", "raw")
                .containsExactly(tuple("Anne", "Le Gall", "Le Gall & Anne"),
                        tuple("Robert", "Dupont", "Robert Dupont"),
                        tuple(null, null, "Inrap"));
    }
}
