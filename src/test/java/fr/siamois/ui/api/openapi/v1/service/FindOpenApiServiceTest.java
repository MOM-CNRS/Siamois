package fr.siamois.ui.api.openapi.v1.service;

import fr.siamois.domain.models.auth.Person;
import fr.siamois.domain.models.form.customfield.CustomField;
import fr.siamois.domain.models.form.customfield.actionunit.CustomFieldSelectOneActionUnit;
import fr.siamois.domain.models.form.customfield.basetypes.CustomFieldDateTime;
import fr.siamois.domain.models.form.customfield.basetypes.CustomFieldInteger;
import fr.siamois.domain.models.form.customfield.basetypes.CustomFieldText;
import fr.siamois.domain.models.form.customfield.person.CustomFieldSelectOnePerson;
import fr.siamois.domain.models.form.customfield.spatialunit.CustomFieldSelectOneSpatialUnit;
import fr.siamois.domain.models.form.customfield.vocabulary.CustomFieldSelectOne;
import fr.siamois.domain.models.form.customfield.vocabulary.CustomFieldSelectOneFromFieldCode;
import fr.siamois.domain.models.settings.tableconfig.ConfigurableTable;
import fr.siamois.domain.models.vocabulary.Concept;
import fr.siamois.domain.services.form.EffectiveFormResolver;
import fr.siamois.domain.services.form.FormService;
import fr.siamois.domain.services.permissions.ProfilePermissionService;
import fr.siamois.domain.services.recordingunit.RecordingUnitService;
import fr.siamois.domain.services.specimen.SpecimenService;
import fr.siamois.dto.entity.*;
import fr.siamois.dto.entity.vocabulary.ConceptDTO;
import fr.siamois.infrastructure.database.repositories.ContainerRepository;
import fr.siamois.infrastructure.database.repositories.PhaseRepository;
import fr.siamois.infrastructure.database.repositories.SpatialUnitRepository;
import fr.siamois.infrastructure.database.repositories.actionunit.ActionUnitRepository;
import fr.siamois.infrastructure.database.repositories.person.PersonRepository;
import fr.siamois.infrastructure.database.repositories.recordingunit.RecordingUnitRepository;
import fr.siamois.infrastructure.database.repositories.specimen.SpecimenRepository;
import fr.siamois.infrastructure.database.repositories.vocabulary.ConceptRepository;
import fr.siamois.mapper.*;
import fr.siamois.ui.api.openapi.v1.exception.IdentifierConflictException;
import fr.siamois.ui.api.openapi.v1.mapper.FindOpenApiMapper;
import fr.siamois.ui.api.openapi.v1.request.find.FindCreateRequest;
import fr.siamois.ui.api.openapi.v1.request.find.FindPatchRequest;
import fr.siamois.ui.api.openapi.v1.resource.find.FindResource;
import fr.siamois.ui.api.openapi.v1.resource.form.AnswerInput;
import fr.siamois.ui.form.dto.CustomColUiDto;
import fr.siamois.ui.form.dto.CustomFormPanelUiDto;
import fr.siamois.ui.form.dto.CustomRowUiDto;
import fr.siamois.ui.form.dto.FormUiDto;
import fr.siamois.ui.viewmodel.CustomFormResponseViewModel;
import fr.siamois.ui.viewmodel.fieldanswer.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.core.convert.ConversionService;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.OffsetDateTime;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;


@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class FindOpenApiServiceTest {

    private static final Set<Long> SCOPE = Set.of(10L);
    private static final String LANG = "fr";

    @Mock
    private SpecimenService specimenService;
    @Mock
    private RecordingUnitService recordingUnitService;
    @Mock
    private FormService formService;
    @Mock
    private ConceptRepository conceptRepository;
    @Mock
    private ConceptMapper conceptMapper;
    @Mock
    private ConversionService conversionService;
    @Mock
    private ProfilePermissionService profilePermissionService;
    @Mock
    private PersonRepository personRepository;
    @Mock
    private PersonMapper personMapper;
    @Mock
    private ActionUnitRepository actionUnitRepository;
    @Mock
    private ActionUnitSummaryMapper actionUnitSummaryMapper;
    @Mock
    private SpatialUnitRepository spatialUnitRepository;
    @Mock
    private SpatialUnitSummaryMapper spatialUnitSummaryMapper;
    @Mock
    private EffectiveFormResolver effectiveFormResolver;

    private FieldAnswerPatchService fieldAnswerPatchService;
    @Mock
    private FindOpenApiMapper findOpenApiMapper;

    private FindOpenApiService service;

    private PersonDTO personDto;
    private InstitutionDTO institution;
    private RecordingUnitDTO recordingUnit;
    private ConceptDTO typeDto;
    private FindResource findResource;

    @BeforeEach
    void setUp() {
        fieldAnswerPatchService = new FieldAnswerPatchService(formService, mock(fr.siamois.domain.services.form.OnTheFlyFieldService.class, inv -> inv.getArgument(0)), conceptRepository, conceptMapper,
                personRepository, personMapper, actionUnitRepository, actionUnitSummaryMapper,
                                spatialUnitRepository, spatialUnitSummaryMapper,
                mock(RecordingUnitRepository.class), mock(RecordingUnitSummaryMapper.class),
                mock(PhaseRepository.class), mock(PhaseMapper.class),
                mock(ContainerRepository.class), mock(ContainerMapper.class),
                mock(SpecimenRepository.class), mock(SpecimenSummaryMapper.class),
                mock(UnitDefinitionMapper.class), mock(fr.siamois.infrastructure.database.repositories.measurement.UnitDefinitionRepository.class), mock(FieldDefaultResolver.class), mock(fr.siamois.domain.services.vocabulary.FieldConfigurationService.class), null);
        service = new FindOpenApiService(
                specimenService,
                recordingUnitService,
                conceptRepository,
                conceptMapper,
                profilePermissionService,
                findOpenApiMapper, mock(ResourceBookmarkService.class), mock(EntitySiblingsService.class),
                mock(fr.siamois.ui.api.openapi.v1.service.ValidationOpenApiService.class),
                fieldAnswerPatchService, effectiveFormResolver);

        personDto = new PersonDTO();
        personDto.setId(1L);

        institution = new InstitutionDTO();
        institution.setId(10L);

        recordingUnit = new RecordingUnitDTO();
        recordingUnit.setId(42L);
        recordingUnit.setCreatedByInstitution(institution);

        typeDto = new ConceptDTO();
        typeDto.setId(3L);

        findResource = new FindResource();
        findResource.setResourceType("finds");
        findResource.setId("99");
        lenient().when(findOpenApiMapper.toResource(any(SpecimenDTO.class))).thenReturn(findResource);
        lenient().when(findOpenApiMapper.toResource(isNull())).thenReturn(findResource);
        lenient().when(profilePermissionService.hasRecordingUnitWritePermission(any(), any(RecordingUnitDTO.class))).thenReturn(true);
        lenient().when(profilePermissionService.hasDeleteEntitiesPermission(any(), any())).thenReturn(true);
    }

    // --- createFind ---

    @Test
    void createFind_blankRecordingUnitId_throws400() {
        FindCreateRequest request = new FindCreateRequest();
        request.setRecordingUnitId("  ");
        request.setTypeId("3");

        assertThatThrownBy(() -> service.createFind(request, personDto, SCOPE, LANG))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
    }

    @Test
    void createFind_blankSpecimenTypeConceptId_throws400() {
        FindCreateRequest request = createRequest("UE-1", null);

        assertThatThrownBy(() -> service.createFind(request, personDto, SCOPE, LANG))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
    }

    @Test
    void createFind_recordingUnitWithoutInstitution_throws400() {
        recordingUnit.setCreatedByInstitution(null);
        when(recordingUnitService.findAccessibleRecordingUnitByKey("UE-1", SCOPE, null)).thenReturn(recordingUnit);
        stubTypeConcept();

        var request = createRequest("UE-1", "3");
        assertThatThrownBy(() -> service.createFind(request, personDto, SCOPE, LANG))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(ex -> ((ResponseStatusException) ex).getReason())
                .isEqualTo("UE sans organisation");
    }

    @Test
    void createFind_recordingUnitWithInstitutionWithoutId_throws400() {
        InstitutionDTO instWithoutId = new InstitutionDTO();
        recordingUnit.setCreatedByInstitution(instWithoutId);
        when(recordingUnitService.findAccessibleRecordingUnitByKey("UE-1", SCOPE, null)).thenReturn(recordingUnit);
        stubTypeConcept();

        var request = createRequest("UE-1", "3");
        assertThatThrownBy(() -> service.createFind(request, personDto, SCOPE, LANG))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(ex -> ((ResponseStatusException) ex).getReason())
                .isEqualTo("UE sans organisation");
    }

    @Test
    void createFind_withoutWritePermission_throws403() {
        when(recordingUnitService.findAccessibleRecordingUnitByKey("UE-1", SCOPE, null)).thenReturn(recordingUnit);
        stubTypeConcept();
        when(profilePermissionService.hasRecordingUnitWritePermission(any(), any(RecordingUnitDTO.class))).thenReturn(false);

        var request = createRequest("UE-1", "3");
        assertThatThrownBy(() -> service.createFind(request, personDto, SCOPE, LANG))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN));
    }

    @Test
    void createFind_typeConceptNotFound_throws404() {
        when(recordingUnitService.findAccessibleRecordingUnitByKey("UE-1", SCOPE, null)).thenReturn(recordingUnit);
        when(conceptRepository.findById(3L)).thenReturn(Optional.empty());

        var request = createRequest("UE-1", "3");
        assertThatThrownBy(() -> service.createFind(request, personDto, SCOPE, LANG))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    @Test
    void createFind_withEmptyFieldAnswers_appliesSpecimenSystemFormAndSaves() {
        when(recordingUnitService.findAccessibleRecordingUnitByKey("UE-1", SCOPE, null)).thenReturn(recordingUnit);
        stubTypeConcept();

        FormUiDto formUi = new FormUiDto();
        formUi.setLayout(List.of());
        CustomFormResponseViewModel responseVm = new CustomFormResponseViewModel();
        responseVm.setAnswers(new HashMap<>());

        when(effectiveFormResolver.resolveEffectiveForm(any(), eq(ConfigurableTable.MOBILIER), anyLong())).thenReturn(formUi);
        lenient().when(formService.initOrReuseResponse(isNull(), any(SpecimenDTO.class), any(), eq(true))).thenReturn(responseVm);

        SpecimenDTO saved = new SpecimenDTO();
        saved.setId(99L);
        when(specimenService.save(any(SpecimenDTO.class), anyMap())).thenReturn(saved);

        FindResource result = service.createFind(createRequest("UE-1", "3"), personDto, SCOPE, LANG);

        assertThat(result).isSameAs(findResource);
        verify(effectiveFormResolver).resolveEffectiveForm(any(), eq(ConfigurableTable.MOBILIER), anyLong());
        // No answers: nothing to apply, the form response is not even built.
        verify(formService, never()).updateJpaEntityFromResponse(any(), any());
        verify(specimenService).save(any(SpecimenDTO.class), anyMap());
    }

    @Test
    void createFind_withCustomForm_appliesFieldAnswersAndSaves() {
        when(recordingUnitService.findAccessibleRecordingUnitByKey("UE-1", SCOPE, null)).thenReturn(recordingUnit);
        stubTypeConcept();

        CustomFieldInteger intField = integerField(1L);
        CustomFieldText textField = textField(2L);
        FormUiDto formUi = formUiDtoWithFields(intField, textField);
        CustomFormResponseViewModel responseVm = new CustomFormResponseViewModel();
        Map<CustomField, CustomFieldAnswerViewModel> answers = new HashMap<>();
        answers.put(intField, new CustomFieldAnswerIntegerViewModel());
        answers.put(textField, new CustomFieldAnswerTextViewModel());
        responseVm.setAnswers(answers);

        when(effectiveFormResolver.resolveEffectiveForm(any(), eq(ConfigurableTable.MOBILIER), anyLong())).thenReturn(formUi);
        when(formService.initOrReuseResponse(isNull(), any(SpecimenDTO.class), any(), eq(true))).thenReturn(responseVm);

        SpecimenDTO saved = new SpecimenDTO();
        saved.setId(99L);
        when(specimenService.save(any(SpecimenDTO.class), anyMap())).thenReturn(saved);

        FindCreateRequest request = createRequest("UE-1", "3");
        request.setFieldAnswers(Map.of(
                "1", new AnswerInput(7, null),
                "2", new AnswerInput("note", null),
                "not-a-number", new AnswerInput("oops", null),
                "999", new AnswerInput(1, null)));

        FindResource result = service.createFind(request, personDto, SCOPE, LANG);

        assertThat(result).isSameAs(findResource);
        verify(formService).applyTypedValueToAnswer(any(), eq(7));
        verify(formService).applyTypedValueToAnswer(any(), eq("note"));
        verify(formService).updateJpaEntityFromResponse(same(responseVm), any(SpecimenDTO.class));
        verify(specimenService).save(any(SpecimenDTO.class), anyMap());
    }

    @Test
    void createFind_withCustomForm_nullFieldAnswers_usesEmptyMap() {
        when(recordingUnitService.findAccessibleRecordingUnitByKey("UE-1", SCOPE, null)).thenReturn(recordingUnit);
        stubTypeConcept();

        FormUiDto formUi = new FormUiDto();
        formUi.setLayout(List.of());
        CustomFormResponseViewModel responseVm = new CustomFormResponseViewModel();
        responseVm.setAnswers(new HashMap<>());

        when(effectiveFormResolver.resolveEffectiveForm(any(), eq(ConfigurableTable.MOBILIER), anyLong())).thenReturn(formUi);
        lenient().when(formService.initOrReuseResponse(isNull(), any(SpecimenDTO.class), any(), eq(true))).thenReturn(responseVm);
        when(specimenService.save(any(SpecimenDTO.class), anyMap())).thenAnswer(inv -> inv.getArgument(0));

        FindCreateRequest request = createRequest("UE-1", "3");
        request.setFieldAnswers(null);

        service.createFind(request, personDto, SCOPE, LANG);

        // No answers: nothing to apply, the form response is not even built.
        verify(formService, never()).updateJpaEntityFromResponse(any(), any());
    }

    @Test
    void createFind_mergesAnswersWhenViewModelUsesDifferentFieldInstanceWithSameId() {
        when(recordingUnitService.findAccessibleRecordingUnitByKey("UE-1", SCOPE, null)).thenReturn(recordingUnit);
        stubTypeConcept();

        CustomFieldInteger fieldLayout = integerField(5L);
        CustomFieldInteger fieldDb = integerField(5L);
        FormUiDto formUi = formUiDtoWithFields(fieldLayout);

        CustomFieldAnswerIntegerViewModel answerVm = new CustomFieldAnswerIntegerViewModel();
        CustomFormResponseViewModel responseVm = new CustomFormResponseViewModel();
        responseVm.setAnswers(new HashMap<>(Map.of(fieldDb, answerVm)));

        when(effectiveFormResolver.resolveEffectiveForm(any(), eq(ConfigurableTable.MOBILIER), anyLong())).thenReturn(formUi);
        when(formService.initOrReuseResponse(isNull(), any(SpecimenDTO.class), any(), eq(true))).thenReturn(responseVm);
        when(specimenService.save(any(SpecimenDTO.class), anyMap())).thenAnswer(inv -> inv.getArgument(0));

        FindCreateRequest request = createRequest("UE-1", "3");
        request.setFieldAnswers(Map.of("5", new AnswerInput(42, null)));

        service.createFind(request, personDto, SCOPE, LANG);

        verify(formService).applyTypedValueToAnswer(same(answerVm), eq(42));
    }

    @Test
    void createFind_coercesAllSupportedFieldTypes() {
        when(recordingUnitService.findAccessibleRecordingUnitByKey("UE-1", SCOPE, null)).thenReturn(recordingUnit);
        stubTypeConcept();

        CustomFieldInteger intField = integerField(1L);
        CustomFieldText textField = textField(2L);
        CustomFieldDateTime dtField = dateTimeField(3L);
        CustomFieldSelectOneFromFieldCode conceptField = conceptField(4L);
        CustomFieldSelectOnePerson personField = personField(5L);
        CustomFieldSelectOneActionUnit projectField = projectField(6L);
        CustomFieldSelectOneSpatialUnit suField = spatialField(7L);
        CustomFieldSelectOne unsupported = unsupportedField(8L);

        FormUiDto formUi = formUiDtoWithFields(
                intField, textField, dtField, conceptField, personField, projectField, suField, unsupported);

        CustomFormResponseViewModel responseVm = new CustomFormResponseViewModel();
        Map<CustomField, CustomFieldAnswerViewModel> answers = new HashMap<>();
        answers.put(intField, new CustomFieldAnswerIntegerViewModel());
        answers.put(textField, new CustomFieldAnswerTextViewModel());
        answers.put(dtField, new fr.siamois.ui.viewmodel.fieldanswer.CustomFieldAnswerDateTimeViewModel());
        answers.put(conceptField, new CustomFieldAnswerSelectOneFromFieldCodeViewModel());
        answers.put(personField, new CustomFieldAnswerSelectOnePersonViewModel());
        answers.put(projectField, new CustomFieldAnswerSelectOneActionUnitViewModel());
        answers.put(suField, new CustomFieldAnswerSelectOneSpatialUnitViewModel());
        answers.put(unsupported, new CustomFieldAnswerTextViewModel());
        responseVm.setAnswers(answers);

        when(effectiveFormResolver.resolveEffectiveForm(any(), eq(ConfigurableTable.MOBILIER), anyLong())).thenReturn(formUi);
        when(formService.initOrReuseResponse(isNull(), any(SpecimenDTO.class), any(), eq(true))).thenReturn(responseVm);
        when(specimenService.save(any(SpecimenDTO.class), anyMap())).thenAnswer(inv -> inv.getArgument(0));

        Concept conceptEntity = new Concept();
        conceptEntity.setId(100L);
        when(conceptRepository.findById(100L)).thenReturn(Optional.of(conceptEntity));
        ConceptDTO conceptDto = new ConceptDTO();
        conceptDto.setId(100L);
        when(conceptMapper.convert(conceptEntity)).thenReturn(conceptDto);

        Person personEntity = new Person();
        personEntity.setId(8L);
        when(personRepository.findById(8L)).thenReturn(Optional.of(personEntity));
        PersonDTO personAnswer = new PersonDTO();
        personAnswer.setId(8L);
        when(personMapper.convert(personEntity)).thenReturn(personAnswer);

        ActionUnitDTO au = new ActionUnitDTO();
        au.setId(20L);
        au.setName("Projet");
        au.setIdentifier("P1");
        au.setFullIdentifier("ORG-P1");
        au.setType(typeDto);
        au.setBeginDate(OffsetDateTime.parse("2024-01-01T00:00:00Z"));
        au.setEndDate(OffsetDateTime.parse("2024-12-31T00:00:00Z"));
        fr.siamois.domain.models.actionunit.ActionUnit auEntity = new fr.siamois.domain.models.actionunit.ActionUnit();
        auEntity.setId(20L);
        when(actionUnitRepository.findById(20L)).thenReturn(Optional.of(auEntity));
        when(actionUnitSummaryMapper.convert(auEntity)).thenReturn(new ActionUnitSummaryDTO(au));

        SpatialUnitDTO su = new SpatialUnitDTO();
        su.setId(30L);
        su.setName("Zone A");
        fr.siamois.domain.models.spatialunit.SpatialUnit suEntity = new fr.siamois.domain.models.spatialunit.SpatialUnit();
        suEntity.setId(30L);
        when(spatialUnitRepository.findById(30L)).thenReturn(Optional.of(suEntity));
        when(spatialUnitSummaryMapper.convert(suEntity)).thenReturn(new SpatialUnitSummaryDTO(su));

        OffsetDateTime odt = OffsetDateTime.parse("2025-06-01T10:15:30Z");
        FindCreateRequest request = createRequest("UE-1", "3");
        request.setFieldAnswers(Map.of(
                "1", new AnswerInput("15", null),
                "2", new AnswerInput(123, null),
                "3", new AnswerInput(odt, null),
                "4", new AnswerInput(Map.of("id", "100"), null),
                "5", new AnswerInput("8", null),
                "6", new AnswerInput(20L, null),
                "7", new AnswerInput(Map.of("id", 30), null),
                "8", new AnswerInput("ignored", null)
        ));

        service.createFind(request, personDto, SCOPE, LANG);

        verify(formService).applyTypedValueToAnswer(any(), eq(15));
        verify(formService).applyTypedValueToAnswer(any(), eq("123"));
        verify(formService).applyTypedValueToAnswer(any(), eq(odt));
        verify(formService).applyTypedValueToAnswer(any(), eq(conceptDto));
        verify(formService).applyTypedValueToAnswer(any(), eq(personAnswer));
        verify(formService).applyTypedValueToAnswer(
                any(CustomFieldAnswerSelectOneActionUnitViewModel.class),
                org.mockito.ArgumentMatchers.argThat(v ->
                        v instanceof ActionUnitSummaryDTO s && Long.valueOf(20L).equals(s.getId())));
    }

    @Test
    void createFind_invalidIntegerValue_skipsField() {
        when(recordingUnitService.findAccessibleRecordingUnitByKey("UE-1", SCOPE, null)).thenReturn(recordingUnit);
        stubTypeConcept();

        CustomFieldInteger intField = integerField(1L);
        FormUiDto formUi = formUiDtoWithFields(intField);
        CustomFormResponseViewModel responseVm = responseWith(intField, new CustomFieldAnswerIntegerViewModel());

        when(effectiveFormResolver.resolveEffectiveForm(any(), eq(ConfigurableTable.MOBILIER), anyLong())).thenReturn(formUi);
        when(formService.initOrReuseResponse(isNull(), any(SpecimenDTO.class), any(), eq(true))).thenReturn(responseVm);
        when(specimenService.save(any(SpecimenDTO.class), anyMap())).thenAnswer(inv -> inv.getArgument(0));

        FindCreateRequest request = createRequest("UE-1", "3");
        request.setFieldAnswers(Map.of("1", new AnswerInput("not-a-number", null)));

        service.createFind(request, personDto, SCOPE, LANG);

        verify(formService, never()).applyTypedValueToAnswer(any(), any());
    }

    @Test
    void createFind_fieldWithoutViewModel_skipsApply() {
        when(recordingUnitService.findAccessibleRecordingUnitByKey("UE-1", SCOPE, null)).thenReturn(recordingUnit);
        stubTypeConcept();

        CustomFieldInteger withVm = integerField(1L);
        CustomFieldInteger withoutVm = integerField(2L);
        FormUiDto formUi = formUiDtoWithFields(withVm, withoutVm);
        CustomFormResponseViewModel responseVm = responseWith(withVm, new CustomFieldAnswerIntegerViewModel());

        when(effectiveFormResolver.resolveEffectiveForm(any(), eq(ConfigurableTable.MOBILIER), anyLong())).thenReturn(formUi);
        when(formService.initOrReuseResponse(isNull(), any(SpecimenDTO.class), any(), eq(true))).thenReturn(responseVm);
        when(specimenService.save(any(SpecimenDTO.class), anyMap())).thenAnswer(inv -> inv.getArgument(0));

        FindCreateRequest request = createRequest("UE-1", "3");
        request.setFieldAnswers(Map.of("1", new AnswerInput(1, null), "2", new AnswerInput(2, null)));

        service.createFind(request, personDto, SCOPE, LANG);

        verify(formService, times(1)).applyTypedValueToAnswer(any(), eq(1));
    }

    @Test
    void createFind_datetimeStringAndNullIntegerValue() {
        when(recordingUnitService.findAccessibleRecordingUnitByKey("UE-1", SCOPE, null)).thenReturn(recordingUnit);
        stubTypeConcept();

        CustomFieldDateTime dtField = dateTimeField(10L);
        CustomFieldInteger intField = integerField(11L);
        FormUiDto formUi = formUiDtoWithFields(dtField, intField);

        CustomFieldAnswerIntegerViewModel intVm = new CustomFieldAnswerIntegerViewModel();
        CustomFormResponseViewModel responseVm = responseWith(dtField,
                new fr.siamois.ui.viewmodel.fieldanswer.CustomFieldAnswerDateTimeViewModel());
        responseVm.getAnswers().put(intField, intVm);

        when(effectiveFormResolver.resolveEffectiveForm(any(), eq(ConfigurableTable.MOBILIER), anyLong())).thenReturn(formUi);
        when(formService.initOrReuseResponse(isNull(), any(SpecimenDTO.class), any(), eq(true))).thenReturn(responseVm);
        when(specimenService.save(any(SpecimenDTO.class), anyMap())).thenAnswer(inv -> inv.getArgument(0));

        FindCreateRequest request = createRequest("UE-1", "3");
        Map<String, Object> fieldAnswers = new HashMap<>();
        fieldAnswers.put("10", new AnswerInput("2025-01-02T08:00:00Z", null));
        fieldAnswers.put("11", new AnswerInput(null, null));
        request.setFieldAnswers(fieldAnswers);

        service.createFind(request, personDto, SCOPE, LANG);

        verify(formService).applyTypedValueToAnswer(any(), eq(OffsetDateTime.parse("2025-01-02T08:00:00Z")));
        verify(formService).applyTypedValueToAnswer(same(intVm), isNull());
    }

    @Test
    void createFind_invalidDatetimeFormat_skipsValue() {
        when(recordingUnitService.findAccessibleRecordingUnitByKey("UE-1", SCOPE, null)).thenReturn(recordingUnit);
        stubTypeConcept();

        CustomFieldDateTime dtField = dateTimeField(10L);
        FormUiDto formUi = formUiDtoWithFields(dtField);
        CustomFormResponseViewModel responseVm = responseWith(dtField,
                new fr.siamois.ui.viewmodel.fieldanswer.CustomFieldAnswerDateTimeViewModel());

        when(effectiveFormResolver.resolveEffectiveForm(any(), eq(ConfigurableTable.MOBILIER), anyLong())).thenReturn(formUi);
        when(formService.initOrReuseResponse(isNull(), any(SpecimenDTO.class), any(), eq(true))).thenReturn(responseVm);
        when(specimenService.save(any(SpecimenDTO.class), anyMap())).thenAnswer(inv -> inv.getArgument(0));

        FindCreateRequest request = createRequest("UE-1", "3");
        request.setFieldAnswers(Map.of("10", new AnswerInput("not-a-date", null)));

        service.createFind(request, personDto, SCOPE, LANG);

        verify(formService, never()).applyTypedValueToAnswer(any(), any());
    }

    @Test
    void createFind_conceptNotFound_throws400() {
        when(recordingUnitService.findAccessibleRecordingUnitByKey("UE-1", SCOPE, null)).thenReturn(recordingUnit);
        stubTypeConcept();

        CustomFieldSelectOneFromFieldCode conceptField = conceptField(4L);
        FormUiDto formUi = formUiDtoWithFields(conceptField);
        CustomFormResponseViewModel responseVm = responseWith(conceptField,
                new CustomFieldAnswerSelectOneFromFieldCodeViewModel());

        when(effectiveFormResolver.resolveEffectiveForm(any(), eq(ConfigurableTable.MOBILIER), anyLong())).thenReturn(formUi);
        when(formService.initOrReuseResponse(isNull(), any(SpecimenDTO.class), any(), eq(true))).thenReturn(responseVm);
        when(conceptRepository.findById(404L)).thenReturn(Optional.empty());

        FindCreateRequest request = createRequest("UE-1", "3");
        request.setFieldAnswers(Map.of("4", new AnswerInput(404L, null)));

        assertThatThrownBy(() -> service.createFind(request, personDto, SCOPE, LANG))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
    }

    @Test
    void createFind_personNotFound_throws400() {
        when(recordingUnitService.findAccessibleRecordingUnitByKey("UE-1", SCOPE, null)).thenReturn(recordingUnit);
        stubTypeConcept();

        CustomFieldSelectOnePerson personField = personField(5L);
        FormUiDto formUi = formUiDtoWithFields(personField);
        CustomFormResponseViewModel responseVm = responseWith(personField, new CustomFieldAnswerSelectOnePersonViewModel());

        when(effectiveFormResolver.resolveEffectiveForm(any(), eq(ConfigurableTable.MOBILIER), anyLong())).thenReturn(formUi);
        when(formService.initOrReuseResponse(isNull(), any(SpecimenDTO.class), any(), eq(true))).thenReturn(responseVm);
        when(personRepository.findById(99L)).thenReturn(Optional.empty());

        FindCreateRequest request = createRequest("UE-1", "3");
        request.setFieldAnswers(Map.of("5", new AnswerInput(99L, null)));

        assertThatThrownBy(() -> service.createFind(request, personDto, SCOPE, LANG))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(ex -> ((ResponseStatusException) ex).getReason())
                .asString()
                .contains("Personne introuvable");
    }

    @Test
    void createFind_projectNotFound_throws400() {
        when(recordingUnitService.findAccessibleRecordingUnitByKey("UE-1", SCOPE, null)).thenReturn(recordingUnit);
        stubTypeConcept();

        CustomFieldSelectOneActionUnit projectField = projectField(6L);
        FormUiDto formUi = formUiDtoWithFields(projectField);
        CustomFormResponseViewModel responseVm = responseWith(projectField, new CustomFieldAnswerSelectOneActionUnitViewModel());

        when(effectiveFormResolver.resolveEffectiveForm(any(), eq(ConfigurableTable.MOBILIER), anyLong())).thenReturn(formUi);
        when(formService.initOrReuseResponse(isNull(), any(SpecimenDTO.class), any(), eq(true))).thenReturn(responseVm);
        when(actionUnitRepository.findById(77L)).thenReturn(Optional.empty());

        FindCreateRequest request = createRequest("UE-1", "3");
        request.setFieldAnswers(Map.of("6", new AnswerInput(77L, null)));

        assertThatThrownBy(() -> service.createFind(request, personDto, SCOPE, LANG))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(ex -> ((ResponseStatusException) ex).getReason())
                .asString()
                .contains("Projet introuvable");
    }

    @Test
    void createFind_spatialUnitNotFound_throws400() {
        when(recordingUnitService.findAccessibleRecordingUnitByKey("UE-1", SCOPE, null)).thenReturn(recordingUnit);
        stubTypeConcept();

        CustomFieldSelectOneSpatialUnit suField = spatialField(7L);
        FormUiDto formUi = formUiDtoWithFields(suField);
        CustomFormResponseViewModel responseVm = responseWith(suField, new CustomFieldAnswerSelectOneSpatialUnitViewModel());

        when(effectiveFormResolver.resolveEffectiveForm(any(), eq(ConfigurableTable.MOBILIER), anyLong())).thenReturn(formUi);
        when(formService.initOrReuseResponse(isNull(), any(SpecimenDTO.class), any(), eq(true))).thenReturn(responseVm);
        when(spatialUnitRepository.findById(55L)).thenReturn(Optional.empty());

        FindCreateRequest request = createRequest("UE-1", "3");
        request.setFieldAnswers(Map.of("7", new AnswerInput(55L, null)));

        assertThatThrownBy(() -> service.createFind(request, personDto, SCOPE, LANG))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(ex -> ((ResponseStatusException) ex).getReason())
                .asString()
                .contains("Unité spatiale introuvable");
    }

    @Test
    void createFind_invalidConceptIdFormat_throws400() {
        when(recordingUnitService.findAccessibleRecordingUnitByKey("UE-1", SCOPE, null)).thenReturn(recordingUnit);
        stubTypeConcept();

        CustomFieldSelectOneFromFieldCode conceptField = conceptField(4L);
        FormUiDto formUi = formUiDtoWithFields(conceptField);
        CustomFormResponseViewModel responseVm = responseWith(conceptField,
                new CustomFieldAnswerSelectOneFromFieldCodeViewModel());

        when(effectiveFormResolver.resolveEffectiveForm(any(), eq(ConfigurableTable.MOBILIER), anyLong())).thenReturn(formUi);
        when(formService.initOrReuseResponse(isNull(), any(SpecimenDTO.class), any(), eq(true))).thenReturn(responseVm);

        FindCreateRequest request = createRequest("UE-1", "3");
        request.setFieldAnswers(Map.of("4", new AnswerInput(Map.of(), null)));

        assertThatThrownBy(() -> service.createFind(request, personDto, SCOPE, LANG))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(ex -> ((ResponseStatusException) ex).getReason())
                .asString()
                .contains("concept");
    }

    @Test
    void createFind_nullAnswersOnResponse_skipsMerge() {
        when(recordingUnitService.findAccessibleRecordingUnitByKey("UE-1", SCOPE, null)).thenReturn(recordingUnit);
        stubTypeConcept();

        FormUiDto formUi = formUiDtoWithFields(integerField(1L));
        CustomFormResponseViewModel responseVm = new CustomFormResponseViewModel();
        responseVm.setAnswers(null);

        when(effectiveFormResolver.resolveEffectiveForm(any(), eq(ConfigurableTable.MOBILIER), anyLong())).thenReturn(formUi);
        when(formService.initOrReuseResponse(isNull(), any(SpecimenDTO.class), any(), eq(true))).thenReturn(responseVm);
        when(specimenService.save(any(SpecimenDTO.class), anyMap())).thenAnswer(inv -> inv.getArgument(0));

        FindCreateRequest request = createRequest("UE-1", "3");
        request.setFieldAnswers(Map.of("1", new AnswerInput(1, null)));

        service.createFind(request, personDto, SCOPE, LANG);

        verify(formService, never()).applyTypedValueToAnswer(any(), any());
    }

    // --- patchFind ---

    @Test
    void patchFind_notFound_throws404() {
        when(specimenService.findAccessibleById(99L, SCOPE)).thenReturn(Optional.empty());

        var patchRequest = new FindPatchRequest();
        assertThatThrownBy(() -> service.patchFind(99L, patchRequest, personDto, SCOPE, LANG))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    @Test
    void patchFind_withoutInstitution_throws400() {
        SpecimenDTO specimen = accessibleSpecimen();
        specimen.setCreatedByInstitution(null);
        when(specimenService.findAccessibleById(7L, SCOPE)).thenReturn(Optional.of(specimen));

        var patchRequest = new FindPatchRequest();
        assertThatThrownBy(() -> service.patchFind(7L, patchRequest, personDto, SCOPE, LANG))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(ex -> ((ResponseStatusException) ex).getReason())
                .isEqualTo("Mobilier sans organisation");
    }

    @Test
    void patchFind_institutionWithoutId_throws400() {
        SpecimenDTO specimen = accessibleSpecimen();
        specimen.setCreatedByInstitution(new InstitutionDTO());
        when(specimenService.findAccessibleById(7L, SCOPE)).thenReturn(Optional.of(specimen));

        var patchRequest = new FindPatchRequest();
        assertThatThrownBy(() -> service.patchFind(7L, patchRequest, personDto, SCOPE, LANG))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(ex -> ((ResponseStatusException) ex).getReason())
                .isEqualTo("Mobilier sans organisation");
    }

    @Test
    void patchFind_withoutRecordingUnit_throws400() {
        SpecimenDTO specimen = accessibleSpecimen();
        specimen.setRecordingUnit(null);
        when(specimenService.findAccessibleById(7L, SCOPE)).thenReturn(Optional.of(specimen));

        var patchRequest = new FindPatchRequest();
        assertThatThrownBy(() -> service.patchFind(7L, patchRequest, personDto, SCOPE, LANG))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(ex -> ((ResponseStatusException) ex).getReason())
                .isEqualTo("Mobilier sans unité d'enregistrement");
    }

    /**
     * Without the parent recording unit's write right, the find is not editable (bulk actions).
     */
    @Test
    void requireEditable_withoutWritePermission_throws403() {
        SpecimenDTO specimen = accessibleSpecimen();
        when(specimenService.findAccessibleById(7L, SCOPE)).thenReturn(Optional.of(specimen));
        when(recordingUnitService.requireAccessibleRecordingUnitByPrimaryKey(42L, SCOPE)).thenReturn(recordingUnit);
        when(profilePermissionService.hasRecordingUnitWritePermission(any(), any(RecordingUnitDTO.class))).thenReturn(false);

        assertThatThrownBy(() -> service.requireEditable(7L, personDto, SCOPE, LANG))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN));
    }

    /**
     * With the parent recording unit's write right, the find is editable.
     */
    @Test
    void requireEditable_withWritePermission_passes() {
        SpecimenDTO specimen = accessibleSpecimen();
        when(specimenService.findAccessibleById(7L, SCOPE)).thenReturn(Optional.of(specimen));
        when(recordingUnitService.requireAccessibleRecordingUnitByPrimaryKey(42L, SCOPE)).thenReturn(recordingUnit);
        when(profilePermissionService.hasRecordingUnitWritePermission(any(), any(RecordingUnitDTO.class))).thenReturn(true);

        assertThatCode(() -> service.requireEditable(7L, personDto, SCOPE, LANG)).doesNotThrowAnyException();
    }

    @Test
    void patchFind_withoutWritePermission_throws403() {
        SpecimenDTO specimen = accessibleSpecimen();
        when(specimenService.findAccessibleById(7L, SCOPE)).thenReturn(Optional.of(specimen));
        when(recordingUnitService.requireAccessibleRecordingUnitByPrimaryKey(42L, SCOPE)).thenReturn(recordingUnit);
        when(profilePermissionService.hasRecordingUnitWritePermission(any(), any(RecordingUnitDTO.class))).thenReturn(false);

        var patchRequest = new FindPatchRequest();
        assertThatThrownBy(() -> service.patchFind(7L, patchRequest, personDto, SCOPE, LANG))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN));
    }

    @Test
    void patchFind_emptyFieldAnswers_returnsWithoutSave() {
        SpecimenDTO specimen = accessibleSpecimen();
        when(specimenService.findAccessibleById(7L, SCOPE)).thenReturn(Optional.of(specimen));
        when(recordingUnitService.requireAccessibleRecordingUnitByPrimaryKey(42L, SCOPE)).thenReturn(recordingUnit);

        FindPatchRequest request = new FindPatchRequest();
        request.setFieldAnswers(Map.of());

        FindResource result = service.patchFind(7L, request, personDto, SCOPE, LANG);

        assertThat(result).isSameAs(findResource);
        verify(specimenService, never()).save(any());
        verify(findOpenApiMapper).toResource(same(specimen));
    }

    @Test
    void patchFind_withoutSpecimenType_stillAppliesSystemForm() {
        SpecimenDTO specimen = accessibleSpecimen();
        specimen.setType(null);
        when(specimenService.findAccessibleById(7L, SCOPE)).thenReturn(Optional.of(specimen));
        when(recordingUnitService.requireAccessibleRecordingUnitByPrimaryKey(42L, SCOPE)).thenReturn(recordingUnit);

        CustomFieldText textField = textField(2L);
        FormUiDto formUi = formUiDtoWithFields(textField);
        CustomFormResponseViewModel responseVm = responseWith(textField, new CustomFieldAnswerTextViewModel());

        when(effectiveFormResolver.resolveEffectiveForm(any(), eq(ConfigurableTable.MOBILIER), any())).thenReturn(formUi);
        when(formService.initOrReuseResponse(isNull(), same(specimen), any(), eq(true))).thenReturn(responseVm);
        when(specimenService.save(same(specimen), anyMap())).thenReturn(specimen);

        FindPatchRequest request = new FindPatchRequest();
        request.setFieldAnswers(Map.of("2", new AnswerInput("updated", null)));

        FindResource result = service.patchFind(7L, request, personDto, SCOPE, LANG);

        assertThat(result).isSameAs(findResource);
        verify(effectiveFormResolver).resolveEffectiveForm(any(), eq(ConfigurableTable.MOBILIER), any());
        verify(specimenService).save(same(specimen), anyMap());
    }

    @Test
    void patchFind_geomOnly_setsGeomAndSaves() {
        SpecimenDTO specimen = accessibleSpecimen();
        when(specimenService.findAccessibleById(7L, SCOPE)).thenReturn(Optional.of(specimen));
        when(recordingUnitService.requireAccessibleRecordingUnitByPrimaryKey(42L, SCOPE)).thenReturn(recordingUnit);
        when(effectiveFormResolver.resolveEffectiveForm(any(), eq(ConfigurableTable.MOBILIER), any()))
                .thenReturn(formUiDtoWithFields(textField(2L)));
        when(specimenService.save(same(specimen), anyMap())).thenReturn(specimen);

        fr.siamois.ui.api.openapi.v1.generic.response.geom.PointDTO point =
                new fr.siamois.ui.api.openapi.v1.generic.response.geom.PointDTO();
        point.coordinates = new double[]{1, 2};
        FindPatchRequest request = new FindPatchRequest();
        request.setGeom(point);

        service.patchFind(7L, request, personDto, SCOPE, LANG);

        assertThat(specimen.getGeom()).isSameAs(point);
        verify(specimenService).save(same(specimen), anyMap());
    }

    @Test
    void patchFind_geomWithAnUnclosedRing_throws400AndDoesNotSave() {
        SpecimenDTO specimen = accessibleSpecimen();
        when(specimenService.findAccessibleById(7L, SCOPE)).thenReturn(Optional.of(specimen));
        when(recordingUnitService.requireAccessibleRecordingUnitByPrimaryKey(42L, SCOPE)).thenReturn(recordingUnit);

        fr.siamois.ui.api.openapi.v1.generic.response.geom.PolygonDTO polygon =
                new fr.siamois.ui.api.openapi.v1.generic.response.geom.PolygonDTO();
        polygon.coordinates = new double[][][]{{{0, 0}, {10, 0}, {10, 10}, {0, 5}}};
        FindPatchRequest request = new FindPatchRequest();
        request.setGeom(polygon);

        assertThatThrownBy(() -> service.patchFind(7L, request, personDto, SCOPE, LANG))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(e -> assertThat(((ResponseStatusException) e).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST))
                .hasMessageContaining("doit se refermer");
        verify(specimenService, never()).save(any(), anyMap());
    }

    @Test
    void patchFind_explicitNullGeom_clearsGeom() {
        SpecimenDTO specimen = accessibleSpecimen();
        specimen.setGeom(new fr.siamois.ui.api.openapi.v1.generic.response.geom.PointDTO());
        when(specimenService.findAccessibleById(7L, SCOPE)).thenReturn(Optional.of(specimen));
        when(recordingUnitService.requireAccessibleRecordingUnitByPrimaryKey(42L, SCOPE)).thenReturn(recordingUnit);
        when(effectiveFormResolver.resolveEffectiveForm(any(), eq(ConfigurableTable.MOBILIER), any()))
                .thenReturn(formUiDtoWithFields(textField(2L)));
        when(specimenService.save(same(specimen), anyMap())).thenReturn(specimen);

        FindPatchRequest request = new FindPatchRequest();
        request.setGeom(null);

        service.patchFind(7L, request, personDto, SCOPE, LANG);

        assertThat(specimen.getGeom()).isNull();
        verify(specimenService).save(same(specimen), anyMap());
    }

    @Test
    void patchFind_withFieldAnswers_updatesAndSaves() {
        SpecimenDTO specimen = accessibleSpecimen();
        when(specimenService.findAccessibleById(7L, SCOPE)).thenReturn(Optional.of(specimen));
        when(recordingUnitService.requireAccessibleRecordingUnitByPrimaryKey(42L, SCOPE)).thenReturn(recordingUnit);

        CustomFieldText textField = textField(2L);
        FormUiDto formUi = formUiDtoWithFields(textField);
        CustomFormResponseViewModel responseVm = responseWith(textField, new CustomFieldAnswerTextViewModel());

        when(effectiveFormResolver.resolveEffectiveForm(any(), eq(ConfigurableTable.MOBILIER), any())).thenReturn(formUi);
        when(formService.initOrReuseResponse(isNull(), same(specimen), any(), eq(true))).thenReturn(responseVm);
        when(specimenService.save(same(specimen), anyMap())).thenReturn(specimen);

        FindPatchRequest request = new FindPatchRequest();
        request.setFieldAnswers(Map.of("2", new AnswerInput("updated", null)));

        FindResource result = service.patchFind(7L, request, personDto, SCOPE, LANG);

        assertThat(result).isSameAs(findResource);
        verify(formService).applyTypedValueToAnswer(any(), eq("updated"));
        verify(formService).updateJpaEntityFromResponse(same(responseVm), same(specimen));
        verify(specimenService).save(same(specimen), anyMap());
    }

    @Test
    void patchFind_nullFieldAnswers_returnsWithoutSave() {
        SpecimenDTO specimen = accessibleSpecimen();
        when(specimenService.findAccessibleById(7L, SCOPE)).thenReturn(Optional.of(specimen));
        when(recordingUnitService.requireAccessibleRecordingUnitByPrimaryKey(42L, SCOPE)).thenReturn(recordingUnit);

        FindPatchRequest request = new FindPatchRequest();
        request.setFieldAnswers(null);

        service.patchFind(7L, request, personDto, SCOPE, LANG);

        verify(specimenService, never()).save(any());
    }

    // --- duplicateFind ---

    @Test
    void duplicateFind_notFound_throws404() {
        when(specimenService.findAccessibleById(7L, SCOPE)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.duplicateFind(7L, personDto, SCOPE, LANG))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    @Test
    void duplicateFind_withoutWritePermission_throws403_andSavesNothing() {
        when(specimenService.findAccessibleById(7L, SCOPE)).thenReturn(Optional.of(accessibleSpecimen()));
        when(recordingUnitService.requireAccessibleRecordingUnitByPrimaryKey(42L, SCOPE)).thenReturn(recordingUnit);
        when(profilePermissionService.hasRecordingUnitWritePermission(any(), any(RecordingUnitDTO.class))).thenReturn(false);

        assertThatThrownBy(() -> service.duplicateFind(7L, personDto, SCOPE, LANG))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN));
        verify(specimenService, never()).save(any(SpecimenDTO.class));
    }

    @Test
    void duplicateFind_savesANewFindOnTheSameRecordingUnit_madeByTheCaller() {
        SpecimenDTO source = accessibleSpecimen();
        source.setId(7L);
        source.setFullIdentifier("UE1-7");
        source.setDescription("silex taillé");
        when(specimenService.findAccessibleById(7L, SCOPE)).thenReturn(Optional.of(source));
        when(recordingUnitService.requireAccessibleRecordingUnitByPrimaryKey(42L, SCOPE)).thenReturn(recordingUnit);
        when(profilePermissionService.hasRecordingUnitWritePermission(any(), any(RecordingUnitDTO.class))).thenReturn(true);
        SpecimenDTO saved = new SpecimenDTO();
        saved.setId(8L);
        when(specimenService.save(any(SpecimenDTO.class))).thenReturn(saved);

        service.duplicateFind(7L, personDto, SCOPE, LANG);

        ArgumentCaptor<SpecimenDTO> copy = ArgumentCaptor.forClass(SpecimenDTO.class);
        verify(specimenService).save(copy.capture());
        assertThat(copy.getValue().getId()).isNull();
        assertThat(copy.getValue().getFullIdentifier()).isNull();
        assertThat(copy.getValue().getDescription()).isEqualTo("silex taillé");
        assertThat(copy.getValue().getRecordingUnit()).isSameAs(source.getRecordingUnit());
        assertThat(copy.getValue().getCreatedBy()).isSameAs(personDto);
        assertThat(copy.getValue().getAuthors()).containsExactly(personDto);
    }

    // --- deleteFind ---

    @Test
    void deleteFind_notFound_throws404() {
        when(specimenService.findAccessibleById(7L, SCOPE)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.deleteFind(7L, personDto, SCOPE, LANG))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    @Test
    void deleteFind_withoutInstitution_throws400() {
        SpecimenDTO specimen = accessibleSpecimen();
        specimen.setCreatedByInstitution(null);
        when(specimenService.findAccessibleById(7L, SCOPE)).thenReturn(Optional.of(specimen));

        assertThatThrownBy(() -> service.deleteFind(7L, personDto, SCOPE, LANG))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(ex -> ((ResponseStatusException) ex).getReason())
                .isEqualTo("Mobilier sans organisation");
    }

    @Test
    void deleteFind_withoutRecordingUnit_throws400() {
        SpecimenDTO specimen = accessibleSpecimen();
        specimen.setRecordingUnit(new RecordingUnitSummaryDTO());
        specimen.getRecordingUnit().setId(null);
        when(specimenService.findAccessibleById(7L, SCOPE)).thenReturn(Optional.of(specimen));

        assertThatThrownBy(() -> service.deleteFind(7L, personDto, SCOPE, LANG))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(ex -> ((ResponseStatusException) ex).getReason())
                .isEqualTo("Mobilier sans unité d'enregistrement");
    }

    @Test
    void deleteFind_withoutDeletePermission_throws403() {
        SpecimenDTO specimen = accessibleSpecimen();
        when(specimenService.findAccessibleById(7L, SCOPE)).thenReturn(Optional.of(specimen));
        when(recordingUnitService.requireAccessibleRecordingUnitByPrimaryKey(42L, SCOPE)).thenReturn(recordingUnit);
        when(profilePermissionService.hasDeleteEntitiesPermission(any(), any())).thenReturn(false);

        assertThatThrownBy(() -> service.deleteFind(7L, personDto, SCOPE, LANG))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN));
    }

    @Test
    void deleteFind_success_deletesSpecimen() {
        SpecimenDTO specimen = accessibleSpecimen();
        when(specimenService.findAccessibleById(7L, SCOPE)).thenReturn(Optional.of(specimen));
        when(recordingUnitService.requireAccessibleRecordingUnitByPrimaryKey(42L, SCOPE)).thenReturn(recordingUnit);

        service.deleteFind(7L, personDto, SCOPE, LANG);

        verify(specimenService).deleteSpecimenById(7L, java.util.Set.of());
    }

    @Test
    void deleteFind_illegalState_throws409() {
        SpecimenDTO specimen = accessibleSpecimen();
        when(specimenService.findAccessibleById(7L, SCOPE)).thenReturn(Optional.of(specimen));
        when(recordingUnitService.requireAccessibleRecordingUnitByPrimaryKey(42L, SCOPE)).thenReturn(recordingUnit);
        doThrow(new IllegalStateException("lié")).when(specimenService).deleteSpecimenById(7L, java.util.Set.of());

        assertThatThrownBy(() -> service.deleteFind(7L, personDto, SCOPE, LANG))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
    }

    @Test
    void deleteFind_illegalArgument_throws404() {
        SpecimenDTO specimen = accessibleSpecimen();
        when(specimenService.findAccessibleById(7L, SCOPE)).thenReturn(Optional.of(specimen));
        when(recordingUnitService.requireAccessibleRecordingUnitByPrimaryKey(42L, SCOPE)).thenReturn(recordingUnit);
        doThrow(new IllegalArgumentException("absent")).when(specimenService).deleteSpecimenById(7L, java.util.Set.of());

        assertThatThrownBy(() -> service.deleteFind(7L, personDto, SCOPE, LANG))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    // --- helpers ---

    private void stubTypeConcept() {
        Concept concept = new Concept();
        concept.setId(3L);
        when(conceptRepository.findById(3L)).thenReturn(Optional.of(concept));
        when(conceptMapper.convert(concept)).thenReturn(typeDto);
    }

    private static FindCreateRequest createRequest(String ruKey, String typeConceptId) {
        FindCreateRequest request = new FindCreateRequest();
        request.setRecordingUnitId(ruKey);
        request.setTypeId(typeConceptId);
        return request;
    }

    private SpecimenDTO accessibleSpecimen() {
        SpecimenDTO specimen = new SpecimenDTO();
        specimen.setId(7L);
        specimen.setCreatedByInstitution(institution);
        specimen.setType(typeDto);
        RecordingUnitSummaryDTO ruSum = new RecordingUnitSummaryDTO();
        ruSum.setId(42L);
        specimen.setRecordingUnit(ruSum);
        return specimen;
    }

    private static CustomFormResponseViewModel responseWith(CustomField field, CustomFieldAnswerViewModel vm) {
        CustomFormResponseViewModel responseVm = new CustomFormResponseViewModel();
        responseVm.setAnswers(new HashMap<>(Map.of(field, vm)));
        return responseVm;
    }

    private static CustomFieldInteger integerField(long id) {
        CustomFieldInteger f = new CustomFieldInteger();
        f.setId(id);
        return f;
    }

    private static CustomFieldText textField(long id) {
        CustomFieldText f = new CustomFieldText();
        f.setId(id);
        return f;
    }

    private static CustomFieldDateTime dateTimeField(long id) {
        CustomFieldDateTime f = new CustomFieldDateTime();
        f.setId(id);
        return f;
    }

    private static CustomFieldSelectOneFromFieldCode conceptField(long id) {
        CustomFieldSelectOneFromFieldCode f = new CustomFieldSelectOneFromFieldCode();
        f.setId(id);
        return f;
    }

    private static CustomFieldSelectOnePerson personField(long id) {
        CustomFieldSelectOnePerson f = new CustomFieldSelectOnePerson();
        f.setId(id);
        return f;
    }

    private static CustomFieldSelectOneActionUnit projectField(long id) {
        CustomFieldSelectOneActionUnit f = new CustomFieldSelectOneActionUnit();
        f.setId(id);
        return f;
    }

    private static CustomFieldSelectOneSpatialUnit spatialField(long id) {
        CustomFieldSelectOneSpatialUnit f = new CustomFieldSelectOneSpatialUnit();
        f.setId(id);
        return f;
    }

    private static CustomFieldSelectOne unsupportedField(long id) {
        CustomFieldSelectOne f = new CustomFieldSelectOne();
        f.setId(id);
        return f;
    }

    private static FormUiDto formUiDtoWithFields(CustomField... fields) {
        List<CustomColUiDto> columns = new java.util.ArrayList<>();
        for (CustomField field : fields) {
            CustomColUiDto col = new CustomColUiDto();
            col.setField(field);
            columns.add(col);
        }
        CustomRowUiDto row = new CustomRowUiDto();
        row.setColumns(columns);
        CustomFormPanelUiDto panel = new CustomFormPanelUiDto();
        panel.setRows(List.of(row));
        FormUiDto ui = new FormUiDto();
        ui.setLayout(List.of(panel));
        return ui;
    }

    @Test
    void patchFind_blankIdentifier_throws400() {
        SpecimenDTO specimen = accessibleSpecimen();
        when(specimenService.findAccessibleById(7L, SCOPE)).thenReturn(Optional.of(specimen));
        when(recordingUnitService.requireAccessibleRecordingUnitByPrimaryKey(42L, SCOPE)).thenReturn(recordingUnit);

        FindPatchRequest request = new FindPatchRequest();
        request.setIdentifier("  ");
        assertThatThrownBy(() -> service.patchFind(7L, request, personDto, SCOPE, LANG))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
    }

    @Test
    void patchFind_identifierAlreadyUsedInTheProject_throws409() {
        SpecimenDTO specimen = accessibleSpecimen();
        when(specimenService.findAccessibleById(7L, SCOPE)).thenReturn(Optional.of(specimen));
        when(recordingUnitService.requireAccessibleRecordingUnitByPrimaryKey(42L, SCOPE)).thenReturn(recordingUnit);
        when(profilePermissionService.hasRecordingUnitWritePermission(any(), any(RecordingUnitDTO.class))).thenReturn(true);
        when(specimenService.fullIdentifierAlreadyExistInAction(any())).thenReturn(true);

        FindPatchRequest request = new FindPatchRequest();
        request.setIdentifier("NEW-1");
        assertThatThrownBy(() -> service.patchFind(7L, request, personDto, SCOPE, LANG))
                .isInstanceOf(IdentifierConflictException.class);
        verify(specimenService, never()).save(any());
    }

    // --- identifier chosen in the creation form / suggested ---

    private void stubEmptyCreationForm() {
        FormUiDto formUi = new FormUiDto();
        formUi.setLayout(List.of());
        when(effectiveFormResolver.resolveEffectiveForm(any(), eq(ConfigurableTable.MOBILIER), anyLong())).thenReturn(formUi);
        SpecimenDTO saved = new SpecimenDTO();
        saved.setId(99L);
        when(specimenService.save(any(SpecimenDTO.class), anyMap())).thenReturn(saved);
    }

    @Test
    void createFind_chosenIdentifier_isSavedWithTheProject_onceCheckedFree() {
        ActionUnitSummaryDTO project = new ActionUnitSummaryDTO();
        project.setId(7L);
        recordingUnit.setActionUnit(project);
        when(recordingUnitService.findAccessibleRecordingUnitByKey("UE-1", SCOPE, null)).thenReturn(recordingUnit);
        stubTypeConcept();
        stubEmptyCreationForm();
        FindCreateRequest request = createRequest("UE-1", "3");
        request.setIdentifier(" UE1-M7 ");

        service.createFind(request, personDto, SCOPE, LANG);

        ArgumentCaptor<SpecimenDTO> captor = ArgumentCaptor.forClass(SpecimenDTO.class);
        verify(specimenService).save(captor.capture(), anyMap());
        // Set before the save, so the service skips its generation — which otherwise sets the project.
        assertThat(captor.getValue().getFullIdentifier()).isEqualTo("UE1-M7");
        assertThat(captor.getValue().getActionUnit()).isSameAs(project);
        verify(specimenService).fullIdentifierAlreadyExistInAction(captor.getValue());
    }

    @Test
    void createFind_chosenIdentifierAlreadyTaken_throws409WithoutSaving() {
        when(recordingUnitService.findAccessibleRecordingUnitByKey("UE-1", SCOPE, null)).thenReturn(recordingUnit);
        stubTypeConcept();
        when(specimenService.fullIdentifierAlreadyExistInAction(any(SpecimenDTO.class))).thenReturn(true);
        FindCreateRequest request = createRequest("UE-1", "3");
        request.setIdentifier("TAKEN");

        assertThatThrownBy(() -> service.createFind(request, personDto, SCOPE, LANG))
                .isInstanceOf(IdentifierConflictException.class);
        verify(specimenService, never()).save(any(SpecimenDTO.class), anyMap());
    }

    @Test
    void createFind_withoutIdentifier_leavesItToTheServer() {
        when(recordingUnitService.findAccessibleRecordingUnitByKey("UE-1", SCOPE, null)).thenReturn(recordingUnit);
        stubTypeConcept();
        stubEmptyCreationForm();

        service.createFind(createRequest("UE-1", "3"), personDto, SCOPE, LANG);

        ArgumentCaptor<SpecimenDTO> captor = ArgumentCaptor.forClass(SpecimenDTO.class);
        verify(specimenService).save(captor.capture(), anyMap());
        assertThat(captor.getValue().getFullIdentifier()).isNull();
        verify(specimenService, never()).fullIdentifierAlreadyExistInAction(any(SpecimenDTO.class));
    }

    @Test
    void suggestIdentifier_suggestsForANewFindOfTheTypeOnTheUnit_inTheCallersContext() {
        when(recordingUnitService.findAccessibleRecordingUnitByKey("UE-1", SCOPE, null)).thenReturn(recordingUnit);
        stubTypeConcept();
        when(specimenService.suggestFullIdentifier(any(SpecimenDTO.class))).thenAnswer(invocation -> {
            // The identifier format is read in the caller's context (the unit's organization, their language).
            fr.siamois.domain.models.UserInfo current = fr.siamois.utils.context.ExecutionContextHolder.get();
            assertThat(current.getInstitution()).isSameAs(institution);
            assertThat(current.getUser()).isSameAs(personDto);
            return "UE1-M1";
        });

        String suggested = service.suggestIdentifier("UE-1", "3", personDto, SCOPE, LANG);

        assertThat(suggested).isEqualTo("UE1-M1");
        ArgumentCaptor<SpecimenDTO> captor = ArgumentCaptor.forClass(SpecimenDTO.class);
        verify(specimenService).suggestFullIdentifier(captor.capture());
        assertThat(captor.getValue().getId()).isNull();
        assertThat(captor.getValue().getRecordingUnit().getId()).isEqualTo(42L);
        assertThat(captor.getValue().getType()).isSameAs(typeDto);
        // A suggestion writes nothing — and needs no edit right.
        verify(specimenService, never()).save(any(SpecimenDTO.class));
        verify(profilePermissionService, never()).hasRecordingUnitWritePermission(any(), any(RecordingUnitDTO.class));
    }

    @Test
    void suggestIdentifier_unitWithoutOrganization_throws400() {
        recordingUnit.setCreatedByInstitution(null);
        when(recordingUnitService.findAccessibleRecordingUnitByKey("UE-1", SCOPE, null)).thenReturn(recordingUnit);

        assertThatThrownBy(() -> service.suggestIdentifier("UE-1", "3", personDto, SCOPE, LANG))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
        verify(specimenService, never()).suggestFullIdentifier(any(SpecimenDTO.class));
    }

    @Test
    void suggestIdentifier_unknownType_throws404() {
        when(recordingUnitService.findAccessibleRecordingUnitByKey("UE-1", SCOPE, null)).thenReturn(recordingUnit);
        when(conceptRepository.findById(3L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.suggestIdentifier("UE-1", "3", personDto, SCOPE, LANG))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    /**
     * A find of the caller's organizations, by id or full identifier, is returned as resolved.
     */
    @Test
    void findViewableFind_whenAccessible_returnsTheFind() {
        SpecimenDTO find = new SpecimenDTO();
        find.setId(7L);
        when(specimenService.findAccessibleByKey("7", SCOPE)).thenReturn(java.util.Optional.of(find));
        when(specimenService.findAccessibleByKey("MOB-007", SCOPE)).thenReturn(java.util.Optional.of(find));

        assertThat(service.findViewableFind("7", SCOPE)).isSameAs(find);
        assertThat(service.findViewableFind("MOB-007", SCOPE)).isSameAs(find);
    }

    /**
     * A find that does not exist, or is out of the caller's organizations, answers 404.
     */
    @Test
    void findViewableFind_whenNotAccessible_throws404() {
        when(specimenService.findAccessibleByKey("9999", SCOPE)).thenReturn(java.util.Optional.empty());

        assertThatThrownBy(() -> service.findViewableFind("9999", SCOPE))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("Mobilier introuvable ou hors périmètre")
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    /**
     * With no accessible organization, nothing is visible.
     */
    @Test
    void findViewableFind_withoutAnyOrganization_throws404() {
        when(specimenService.findAccessibleByKey("7", Set.of())).thenReturn(java.util.Optional.empty());

        assertThatThrownBy(() -> service.findViewableFind("7", Set.of()))
                .isInstanceOf(ResponseStatusException.class);
    }
}
