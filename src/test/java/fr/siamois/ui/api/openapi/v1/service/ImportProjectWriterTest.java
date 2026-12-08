package fr.siamois.ui.api.openapi.v1.service;

import fr.siamois.domain.models.UserInfo;
import fr.siamois.domain.models.misc.SeedCounts;
import fr.siamois.domain.services.actionunit.ActionUnitService;
import fr.siamois.domain.services.vocabulary.ConceptService;
import fr.siamois.dto.entity.ActionUnitDTO;
import fr.siamois.infrastructure.database.initializer.seeder.PersonSeeder;
import fr.siamois.infrastructure.database.initializer.seeder.ProjectFieldValues;
import fr.siamois.infrastructure.database.repositories.DocumentRepository;
import fr.siamois.infrastructure.database.repositories.institution.InstitutionRepository;
import fr.siamois.infrastructure.dataimport.ImportSchema;
import fr.siamois.mapper.ConceptMapper;
import fr.siamois.mapper.DocumentSummaryMapper;
import fr.siamois.mapper.PersonMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ImportProjectWriterTest {

    private final ActionUnitService actionUnitService = Mockito.mock(ActionUnitService.class, Mockito.RETURNS_DEEP_STUBS);
    @Mock ConceptService conceptService;
    @Mock ConceptMapper conceptMapper;
    @Mock PersonSeeder personSeeder;
    @Mock PersonMapper personMapper;
    @Mock InstitutionRepository institutionRepository;
    @Mock DocumentRepository documentRepository;
    @Mock DocumentSummaryMapper documentSummaryMapper;

    private final UserInfo userInfo = Mockito.mock(UserInfo.class, Mockito.RETURNS_DEEP_STUBS);
    private final ActionUnitDTO dto = new ActionUnitDTO();
    private ImportProjectWriter writer;

    @BeforeEach
    void setUp() {
        dto.setId(1L);
        dto.setName("Ancien");
        when(userInfo.getInstitution().getId()).thenReturn(2L);
        when(actionUnitService.findAccessibleProjectByKey(any(), any()).actionUnit()).thenReturn(dto);
        when(documentRepository.findByIdentifierAndActionUnitId("D1", 1L))
                .thenReturn(Optional.of(new fr.siamois.domain.models.document.Document()));
        writer = new ImportProjectWriter(actionUnitService, conceptService, conceptMapper, personSeeder, personMapper,
                institutionRepository, documentRepository, documentSummaryMapper);
    }

    private static ProjectFieldValues line(Map<String, String> values) {
        return new ProjectFieldValues(ImportSchema.CURRENT_PROJECT, ImportSchema.CURRENT_PROJECT, values, "OA", 2);
    }

    @Test
    void oneLine_updatesTheProject() throws Exception {
        Map<String, String> values = new LinkedHashMap<>();
        values.put("nom", "Nouveau");
        values.put("type label", "Fouille");
        values.put("code oa", "0612659");
        values.put("debut terrain", "2020-01-02");
        values.put("fin terrain", "2020-02-03");
        values.put("periodes label", "Antiquité & Moyen Âge");
        values.put("sujets", "Habitat;");
        values.put("responsable scientifique", "Lovelace & Ada");
        values.put("structure rattachement", "SDA");
        values.put("facade maritime", "Manche");
        values.put("document georeferencement", "0612659_D1");
        values.put("commentaire", "Note");
        SeedCounts counts = new SeedCounts();

        writer.write(List.of(line(values)), dto, userInfo, counts);

        assertThat(counts.getWarnings()).isEmpty();
        assertThat(dto.getName()).isEqualTo("Nouveau");
        assertThat(dto.getOaCode()).isEqualTo("0612659");
        assertThat(dto.getComments()).isEqualTo("Note");
        verify(personSeeder).findOrCreateByName(Mockito.eq("Ada"), Mockito.eq("Lovelace"), any());
        verify(actionUnitService).save(userInfo, dto, dto.getType());
    }

    @Test
    void badCells_areWarnedAndLeftOut() {
        when(actionUnitService.projectNameExists(2L, "Pris")).thenReturn(true);
        Map<String, String> values = new LinkedHashMap<>();
        values.put("nom", "Pris");
        values.put("debut terrain", "hier");
        values.put("responsable scientifique", "Seul");
        values.put("document georeferencement", "inconnu");
        values.put("colonne", "x");
        SeedCounts counts = new SeedCounts();

        writer.write(List.of(line(values)), dto, userInfo, counts);
        writer.write(List.of(line(Map.of("responsable scientifique", "& Ada"))), dto, userInfo, counts);

        assertThat(counts.getWarnings()).hasSize(6);
        assertThat(dto.getName()).isEqualTo("Ancien");
    }

    @Test
    void noLineOrSeveral_changeNothing() throws Exception {
        SeedCounts counts = new SeedCounts();

        writer.write(List.of(), dto, userInfo, counts);
        writer.write(List.of(line(Map.of()), line(Map.of())), dto, userInfo, counts);

        assertThat(counts.getWarnings()).hasSize(1);
        verify(actionUnitService, never()).save(any(), any(), any());
    }
}
