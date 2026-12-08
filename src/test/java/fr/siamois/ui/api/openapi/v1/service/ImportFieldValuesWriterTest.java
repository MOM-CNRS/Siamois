package fr.siamois.ui.api.openapi.v1.service;

import org.mockito.Answers;
import fr.siamois.domain.models.UserInfo;
import fr.siamois.domain.models.form.customfield.CustomField;
import fr.siamois.domain.models.form.customfield.CustomFieldRelation;
import fr.siamois.domain.models.form.customfield.basetypes.CustomFieldBoolean;
import fr.siamois.domain.models.form.customfield.basetypes.CustomFieldText;
import fr.siamois.domain.models.form.customfield.recordingunit.CustomFieldMeasurement;
import fr.siamois.domain.models.form.customfield.spatialunit.CustomFieldSelectOneSpatialUnit;
import fr.siamois.domain.models.form.customfield.vocabulary.CustomFieldSelectMultipleFromFieldCode;
import fr.siamois.domain.models.form.customfield.vocabulary.CustomFieldSelectOneFromFieldCode;
import fr.siamois.domain.models.misc.ImportProgress;
import fr.siamois.domain.models.misc.SeedCounts;
import fr.siamois.domain.models.vocabulary.Concept;
import fr.siamois.domain.models.vocabulary.Vocabulary;
import fr.siamois.domain.services.ContainerService;
import fr.siamois.domain.services.PhaseService;
import fr.siamois.domain.services.document.DocumentService;
import fr.siamois.domain.services.form.CustomFieldAnswerService;
import fr.siamois.domain.services.form.EffectiveFormResolver;
import fr.siamois.domain.services.recordingunit.RecordingUnitService;
import fr.siamois.domain.services.specimen.SpecimenService;
import fr.siamois.domain.services.study.StudyService;
import fr.siamois.domain.services.vocabulary.FieldConfigurationService;
import fr.siamois.dto.entity.*;
import fr.siamois.infrastructure.database.initializer.seeder.ProjectFieldValues;
import fr.siamois.infrastructure.database.repositories.ContainerRepository;
import fr.siamois.infrastructure.database.repositories.DocumentRepository;
import fr.siamois.infrastructure.database.repositories.StudyRepository;
import fr.siamois.infrastructure.database.repositories.vocabulary.dto.ConceptAutocompleteDTO;
import fr.siamois.infrastructure.dataimport.ImportSchema;
import fr.siamois.infrastructure.dataimport.ProjectFieldKeys;
import fr.siamois.ui.form.dto.CustomColUiDto;
import fr.siamois.ui.form.dto.CustomFormPanelUiDto;
import fr.siamois.ui.form.dto.CustomRowUiDto;
import fr.siamois.ui.form.dto.FormUiDto;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ImportFieldValuesWriterTest {

    @Mock EffectiveFormResolver formResolver;
    @Mock FieldAnswerPatchService patchService;
    @Mock FieldConfigurationService fieldConfigurationService;
    @Mock RecordingUnitService recordingUnitService;
    @Mock SpecimenService specimenService;
    @Mock PhaseService phaseService;
    @Mock ContainerService containerService;
    @Mock DocumentService documentService;
    @Mock StudyService studyService;
    @Mock CustomFieldAnswerService answerService;
    @Mock DocumentRepository documentRepository;
    @Mock ContainerRepository containerRepository;
    @Mock StudyRepository studyRepository;
    @Mock ImportPlaces places;
    @Mock EntityManager entityManager;
    @Mock ImportProgress progress;

    @Mock(answer = Answers.RETURNS_DEEP_STUBS) UserInfo userInfo;
    private final ActionUnitDTO project = new ActionUnitDTO();
    private final Map<String, Object> sent = new LinkedHashMap<>();
    private ImportFieldValuesWriter writer;

    @BeforeEach
    void setUp() throws Exception {
        project.setId(1L);
        writer = new ImportFieldValuesWriter(formResolver, patchService, fieldConfigurationService, recordingUnitService,
                specimenService, phaseService, containerService, documentService, studyService, answerService,
                documentRepository, containerRepository, studyRepository, places);
        ReflectionTestUtils.setField(writer, "entityManager", entityManager);

        FormUiDto form = form(
                field(new CustomFieldText(), 1L, "text"),
                field(new CustomFieldBoolean(), 2L, "bool"),
                field(new CustomFieldMeasurement(), 3L, "measure"),
                field(new CustomFieldSelectOneFromFieldCode(), 4L, "one"),
                field(new CustomFieldSelectMultipleFromFieldCode(), 5L, "many"),
                field(new CustomFieldSelectOneSpatialUnit(), 6L, "place"),
                field(new CustomFieldRelation(), 7L, "relation"));
        when(formResolver.resolveEffectiveForm(eq(1L), any(), any())).thenReturn(form);
        when(patchService.apply(any(), any(), anyMap(), eq(1L))).thenAnswer(call -> {
            sent.putAll(call.getArgument(2));
            return Map.of();
        });
        ConceptAutocompleteDTO term = mock(ConceptAutocompleteDTO.class, Mockito.RETURNS_DEEP_STUBS);
        when(term.getOriginalPrefLabel()).thenReturn("terme");
        when(term.getConceptLabelToDisplay().getConcept().getId()).thenReturn(42L);
        when(fieldConfigurationService.fetchAutocomplete(any(), anyString(), eq(1L), any())).thenReturn(List.of(term));
        when(places.idByName(eq("Chartres"), any())).thenReturn(8L);
        ContainerDTO container = new ContainerDTO();
        when(containerService.findById(10L)).thenReturn(container);
        fr.siamois.domain.models.container.Container entity = new fr.siamois.domain.models.container.Container();
        entity.setId(10L);
        entity.setIdentifier("C1");
        when(containerRepository.findAllByActionUnitId(1L)).thenReturn(List.of(entity));
    }

    private static CustomField field(CustomField field, Long id, String concept) {
        Vocabulary vocabulary = new Vocabulary();
        vocabulary.setExternalVocabularyId("th1");
        Concept value = new Concept();
        value.setVocabulary(vocabulary);
        value.setExternalId(concept);
        field.setId(id);
        field.setConcept(value);
        field.setIsSystemField(false);
        return field;
    }

    private static FormUiDto form(CustomField... fields) {
        CustomRowUiDto row = new CustomRowUiDto();
        row.setColumns(Arrays.stream(fields).map(field -> {
            CustomColUiDto column = new CustomColUiDto();
            column.setField(field);
            return column;
        }).toList());
        CustomFormPanelUiDto panel = new CustomFormPanelUiDto();
        panel.setRows(List.of(row));
        FormUiDto form = new FormUiDto();
        form.setLayout(List.of(panel));
        return form;
    }

    private static ProjectFieldValues line(String table, String identifier, Map<String, String> values) {
        return new ProjectFieldValues(table, identifier, values, "feuille", 2);
    }

    private static String key(String concept) {
        return ProjectFieldKeys.of("th1", concept);
    }

    @Test
    void everyKindOfValue_isSentAsTheRecordPageWould() {
        Map<String, String> values = new LinkedHashMap<>();
        values.put(key("text"), "a & b");
        values.put(key("bool"), "oui");
        values.put(key("measure"), "0,8 g");
        values.put(key("one"), "terme.");
        values.put(key("many"), "terme & terme");
        values.put(key("place"), "Chartres");
        SeedCounts counts = new SeedCounts();

        writer.write(List.of(line(ImportSchema.CONTAINER, "C1", values)), project, userInfo, counts, progress);

        assertThat(sent).containsEntry("1", "a & b").containsEntry("2", true).containsEntry("4", 42L)
                .containsEntry("5", List.of(42L, 42L)).containsEntry("6", 8L)
                .containsEntry("3", Map.of("numericValue", "0,8", "symbol", "g"));
        assertThat(counts.getWarnings()).isEmpty();
        verify(answerService).saveAdditionalFieldAnswers(any(ContainerDTO.class), anyMap());
    }

    @Test
    void valuesThatCannotBeWritten_areWarned() {
        Map<String, String> values = new LinkedHashMap<>();
        values.put(key("bool"), "peut-être");
        values.put(key("one"), "inconnu");
        values.put(key("relation"), "x");
        values.put(key("absent"), "x");
        SeedCounts counts = new SeedCounts();

        writer.write(List.of(line(ImportSchema.CONTAINER, "C1", values),
                line(ImportSchema.CONTAINER, "C404", values)), project, userInfo, counts, progress);

        assertThat(counts.getWarnings()).hasSize(5);
        verifyNoInteractions(answerService);
    }

    @Test
    void eachTable_findsItsRecords() {
        List<Object[]> rows = List.<Object[]>of(new Object[]{"X", 11L});
        when(documentRepository.findRecordingUnitIdentifiers(1L)).thenReturn(rows);
        when(documentRepository.findSpecimenIdentifiers(1L)).thenReturn(rows);
        when(documentRepository.findPhaseIdentifiers(1L)).thenReturn(rows);
        var document = new fr.siamois.domain.models.document.Document();
        document.setId(11L);
        document.setIdentifier("X");
        when(documentRepository.findAllByActionUnitId(1L)).thenReturn(List.of(document));
        var study = new fr.siamois.domain.models.study.Study();
        study.setId(11L);
        study.setIdentifier("X");
        when(studyRepository.findAllByActionUnitId(1L)).thenReturn(List.of(study));
        when(recordingUnitService.findById(11L)).thenReturn(new RecordingUnitDTO());
        when(specimenService.findAccessibleById(eq(11L), any())).thenReturn(Optional.of(new SpecimenDTO()));
        when(phaseService.findById(11L)).thenReturn(new PhaseDTO());
        when(documentService.findDtoById(11L)).thenReturn(new DocumentDTO());
        when(studyService.findById(11L)).thenReturn(new StudyDTO());
        Map<String, String> values = Map.of(key("text"), "v");
        SeedCounts counts = new SeedCounts();

        writer.write(List.of(
                line(ImportSchema.RECORDING_UNIT, "X", values), line(ImportSchema.SPECIMEN, "X", values),
                line(ImportSchema.PHASE, "X", values), line(ImportSchema.DOCUMENT, "X", values),
                line(ImportSchema.STUDY, "X", values)), project, userInfo, counts, progress);

        assertThat(counts.getWarnings()).isEmpty();
        ArgumentCaptor<Object> dtos = ArgumentCaptor.forClass(Object.class);
        verify(patchService, times(5)).apply(dtos.capture(), any(), anyMap(), eq(1L));
        assertThat(dtos.getAllValues()).hasSize(5);
    }
}
