package fr.siamois.infrastructure.dataimport;

import fr.siamois.infrastructure.database.initializer.seeder.StudySeeder;
import fr.siamois.infrastructure.database.initializer.seeder.DocumentSeeder;
import fr.siamois.domain.models.misc.ImportProgress;
import fr.siamois.domain.services.vocabulary.ConceptService;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** The sheets of the containers, documents and studies, as their parsers read them. */
class DocumentStudyContainerSheetsTest {

    private final OOXMLImportService service = new OOXMLImportService(Mockito.mock(ConceptService.class));
    private final SheetMetadata meta = new SheetMetadata(Map.of(), Map.of());
    private final List<ImportError> errors = new ArrayList<>();
    private final ImportProgress progress = Mockito.mock(ImportProgress.class);

    private static Sheet sheet(XSSFWorkbook workbook, String name, String[]... rows) {
        Sheet sheet = workbook.createSheet(name);
        for (int r = 0; r < rows.length; r++) {
            Row row = sheet.createRow(r);
            for (int c = 0; c < rows[r].length; c++) {
                row.createCell(c).setCellValue(rows[r][c]);
            }
        }
        return sheet;
    }

    @Test
    void containers_keepTheLinesThatHaveAnIdentifier() throws IOException {
        try (XSSFWorkbook workbook = new XSSFWorkbook()) {
            Sheet sheet = sheet(workbook, "Contenants", new String[]{"identifiant"}, new String[]{" 5001 "}, new String[]{""});

            var containers = service.parseContainers(List.of(sheet), null, meta, errors, progress);

            assertThat(containers).extracting(spec -> spec.identifier()).containsExactly("5001");
            assertThat(errors).isEmpty();
        }
    }

    @Test
    void documents_readPersonsDatesAndLists() throws IOException {
        try (XSSFWorkbook workbook = new XSSFWorkbook()) {
            Sheet sheet = sheet(workbook, "Documents",
                    new String[]{"identifiant", "titre", "auteurs", "contributeurs", "date de realisation",
                            "nombre d'elements", "elements associes", "contenants", "commentaire"},
                    new String[]{"D1", "Plan", "Lovelace & Ada | Alan Turing", "SDA", "2020", "3", "US_1 & US_2", "C1;C2", "note"},
                    new String[]{"", "sans identifiant"});

            var documents = service.parseDocuments(List.of(sheet), null, meta, errors, progress);

            assertThat(documents).singleElement().satisfies(spec -> {
                assertThat(spec.authors()).extracting(DocumentSeeder.PersonName::lastname).containsExactly("Lovelace", "Turing");
                assertThat(spec.contributors()).extracting(DocumentSeeder.PersonName::raw).containsExactly("SDA");
                assertThat(spec.productionDate().getYear()).isEqualTo(2020);
                assertThat(spec.elements()).containsExactly("US_1", "US_2");
                assertThat(spec.containers()).containsExactly("C1", "C2");
            });
        }
    }

    @Test
    void studies_makeAnIdentifierFromTheirFirstElement() throws IOException {
        try (XSSFWorkbook workbook = new XSSFWorkbook()) {
            Sheet sheet = sheet(workbook, "Etudes",
                    new String[]{"identifiant", "elements associes", "periode traitement", "responsable traitement", "date etude"},
                    new String[]{"", "US_1", "2020 & 2021-03-04", "Ada Lovelace", "2022-01-05"},
                    new String[]{"", "US_1", " & ", "", ""},
                    new String[]{"", "", "", "", ""});

            var studies = service.parseStudies(List.of(sheet), null, meta, errors, progress);

            assertThat(studies).extracting(StudySeeder.StudySpecs::identifier).containsExactly("ETU-US_1", "ETU-US_1-2");
            assertThat(studies.get(0).treatmentStart().getYear()).isEqualTo(2020);
            assertThat(studies.get(0).treatmentEnd().getYear()).isEqualTo(2021);
            assertThat(studies.get(1).manager()).isNull();
        }
    }
}
