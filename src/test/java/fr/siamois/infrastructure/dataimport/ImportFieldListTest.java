package fr.siamois.infrastructure.dataimport;

import fr.siamois.infrastructure.database.initializer.seeder.ConceptSeeder;
import fr.siamois.domain.models.vocabulary.Concept;
import fr.siamois.domain.models.vocabulary.Vocabulary;
import fr.siamois.domain.services.vocabulary.ConceptService;
import fr.siamois.domain.services.vocabulary.FieldConfigurationService;
import fr.siamois.dto.entity.ActionUnitDTO;
import fr.siamois.dto.entity.InstitutionDTO;
import fr.siamois.dto.entity.vocabulary.ConceptDTO;
import fr.siamois.dto.entity.vocabulary.VocabularyDTO;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;

class ImportFieldListTest {

    @Test
    void aTerm_isReadInTheListSetUpForTheFieldOnTheLinesType() throws IOException {
        ConceptService concepts = Mockito.mock(ConceptService.class);
        FieldConfigurationService lists = Mockito.mock(FieldConfigurationService.class);
        Vocabulary vocabulary = new Vocabulary();
        vocabulary.setExternalVocabularyId("th338");
        Concept type = new Concept();
        type.setId(7L);
        type.setExternalId("1426");
        type.setVocabulary(vocabulary);
        Mockito.when(concepts.resolveConceptByLabel(eq(1L), eq(2L), anyString(), eq("Métal"))).thenReturn(type);
        ConceptDTO material = ConceptDTO.builder().externalId("99")
                .vocabulary(VocabularyDTO.builder().externalVocabularyId("th354").build()).build();
        Mockito.when(lists.findOfferedByLabel(any(), eq(2L), eq(7L), eq("fer"))).thenReturn(Optional.of(List.of(material)));
        OOXMLImportService service = new OOXMLImportService(concepts);
        ReflectionTestUtils.setField(service, "fieldConfigurationService", lists);

        InstitutionDTO institution = new InstitutionDTO();
        institution.setId(1L);
        institution.setIdentifier("i");
        ActionUnitDTO project = new ActionUnitDTO();
        project.setId(2L);
        project.setCreatedByInstitution(institution);
        project.setFullIdentifier("p");

        var bytes = new ByteArrayOutputStream();
        try (XSSFWorkbook workbook = new XSSFWorkbook()) {
            var sheet = workbook.createSheet("Mobilier");
            var head = sheet.createRow(0);
            var row = sheet.createRow(1);
            List<String> headers = List.of("identifiant", "matiere label", "categorie label", "unite d'enregistrement");
            List<String> values = List.of("M1", "fer", "Métal", "US1");
            for (int i = 0; i < headers.size(); i++) {
                head.createCell(i).setCellValue(headers.get(i));
                row.createCell(i).setCellValue(values.get(i));
            }
            workbook.write(bytes);
        }

        var result = service.importFromExcel(new ByteArrayInputStream(bytes.toByteArray()),
                OOXMLImportService.ImportScope.PROJECT, project);

        assertThat(result.errors()).isEmpty();
        assertThat(result.specs().specimenSpecs().get(0).material())
                .extracting(ConceptSeeder.ConceptKey::conceptExtId)
                .containsExactly("99");
    }
}
