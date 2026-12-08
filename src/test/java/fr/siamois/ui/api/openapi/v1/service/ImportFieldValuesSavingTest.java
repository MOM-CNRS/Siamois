package fr.siamois.ui.api.openapi.v1.service;

import org.junit.jupiter.api.Test;
import fr.siamois.ui.table.definitions.SystemFieldCatalog;
import fr.siamois.domain.models.settings.tableconfig.ConfigurableTable;
import fr.siamois.domain.models.form.customfield.CustomField;
import fr.siamois.domain.models.UserInfo;
import fr.siamois.domain.models.form.customfield.basetypes.CustomFieldText;
import fr.siamois.domain.models.misc.ImportProgress;
import fr.siamois.domain.models.misc.SeedCounts;
import fr.siamois.domain.models.vocabulary.Concept;
import fr.siamois.domain.models.vocabulary.Vocabulary;
import fr.siamois.domain.services.PhaseService;
import fr.siamois.domain.services.form.CustomFieldAnswerService;
import fr.siamois.domain.services.form.EffectiveFormResolver;
import fr.siamois.dto.entity.ActionUnitDTO;
import fr.siamois.dto.entity.PhaseDTO;
import fr.siamois.infrastructure.database.initializer.seeder.ProjectFieldValues;
import fr.siamois.infrastructure.database.repositories.DocumentRepository;
import fr.siamois.infrastructure.dataimport.ImportSchema;
import fr.siamois.infrastructure.dataimport.ProjectFieldKeys;
import fr.siamois.ui.form.dto.FormUiDto;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Answers;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ImportFieldValuesSavingTest {

    @Mock private EffectiveFormResolver effectiveFormResolver;
    @Mock private FieldAnswerPatchService fieldAnswerPatchService;
    @Mock private PhaseService phaseService;
    @Mock private CustomFieldAnswerService customFieldAnswerService;
    @Mock private DocumentRepository documentRepository;
    @Mock private EntityManager entityManager;

    @InjectMocks private ImportFieldValuesWriter writer;

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void theRecordItselfIsOnlySavedWhenOneOfItsOwnFieldsIsWritten(boolean systemField) {
        ReflectionTestUtils.setField(writer, "entityManager", entityManager);
        Vocabulary vocabulary = new Vocabulary();
        vocabulary.setExternalVocabularyId("th338");
        Concept concept = new Concept();
        concept.setVocabulary(vocabulary);
        concept.setExternalId("1");
        CustomFieldText field = new CustomFieldText();
        field.setId(5L);
        field.setConcept(concept);
        field.setIsSystemField(systemField);
        FormUiDto form = mock(FormUiDto.class, Answers.RETURNS_DEEP_STUBS);
        var panel = mock(fr.siamois.ui.form.dto.CustomFormPanelUiDto.class, Answers.RETURNS_DEEP_STUBS);
        var row = mock(fr.siamois.ui.form.dto.CustomRowUiDto.class, Answers.RETURNS_DEEP_STUBS);
        var column = mock(fr.siamois.ui.form.dto.CustomColUiDto.class);
        when(form.getLayout()).thenReturn(List.of(panel));
        when(panel.getRows()).thenReturn(List.of(row));
        when(row.getColumns()).thenReturn(List.of(column));
        when(column.getField()).thenReturn(field);
        when(effectiveFormResolver.resolveEffectiveForm(any(), any(), any())).thenReturn(form);
        when(documentRepository.findPhaseIdentifiers(3L)).thenReturn(List.<Object[]>of(new Object[]{"P1", 9L}));
        PhaseDTO phase = new PhaseDTO();
        when(phaseService.findById(9L)).thenReturn(phase);
        ActionUnitDTO project = new ActionUnitDTO();
        project.setId(3L);

        writer.write(List.of(new ProjectFieldValues(ImportSchema.PHASE, "P1",
                        Map.of(ProjectFieldKeys.of("th338", "1"), "texte"), "phase", 2)),
                project, new UserInfo(null, null, "fr"), new SeedCounts(), new ImportProgress());

        // emptied before the first record is read
        var order = inOrder(entityManager, phaseService);
        order.verify(entityManager).clear();
        order.verify(phaseService).findById(9L);
        verify(phaseService, times(systemField ? 1 : 0)).save(any(PhaseDTO.class), any());
        verify(customFieldAnswerService, times(systemField ? 0 : 1)).saveAdditionalFieldAnswers(any(PhaseDTO.class), any());
    }

    @Test
    void aSystemFieldIsFoundByTheConceptOfItsDefinitionItsRowHavingNone() {
        ReflectionTestUtils.setField(writer, "entityManager", entityManager);
        CustomField definition = SystemFieldCatalog.sharedFieldsOf(ConfigurableTable.PHASE).stream()
                .filter(f -> f instanceof CustomFieldText && f.getConcept() != null)
                .findFirst().orElseThrow();
        CustomFieldText row = new CustomFieldText();
        row.setId(definition.getId());
        row.setIsSystemField(true);
        FormUiDto form = mock(FormUiDto.class);
        var panel = mock(fr.siamois.ui.form.dto.CustomFormPanelUiDto.class);
        var line = mock(fr.siamois.ui.form.dto.CustomRowUiDto.class);
        var column = mock(fr.siamois.ui.form.dto.CustomColUiDto.class);
        when(form.getLayout()).thenReturn(List.of(panel));
        when(panel.getRows()).thenReturn(List.of(line));
        when(line.getColumns()).thenReturn(List.of(column));
        when(column.getField()).thenReturn(row);
        when(effectiveFormResolver.resolveEffectiveForm(any(), any(), any())).thenReturn(form);
        when(documentRepository.findPhaseIdentifiers(3L)).thenReturn(List.<Object[]>of(new Object[]{"P1", 9L}));
        when(phaseService.findById(9L)).thenReturn(new PhaseDTO());
        ActionUnitDTO project = new ActionUnitDTO();
        project.setId(3L);
        String key = ProjectFieldKeys.of(definition.getConcept().getVocabulary().getExternalVocabularyId(),
                definition.getConcept().getExternalId());

        writer.write(List.of(new ProjectFieldValues(ImportSchema.PHASE, "P1", Map.of(key, "texte"), "phase", 2)),
                project, new UserInfo(null, null, "fr"), new SeedCounts(), new ImportProgress());

        verify(phaseService).save(any(PhaseDTO.class), any());
    }
}
