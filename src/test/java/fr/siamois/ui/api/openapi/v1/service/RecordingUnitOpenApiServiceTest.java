package fr.siamois.ui.api.openapi.v1.service;

import fr.siamois.domain.models.UserInfo;
import fr.siamois.domain.models.actionunit.ActionUnit;
import fr.siamois.domain.models.auth.Person;
import fr.siamois.domain.models.exceptions.recordingunit.FailedRecordingUnitSaveException;
import fr.siamois.domain.models.form.config.ConceptState;
import fr.siamois.domain.models.form.config.FormConfig;
import fr.siamois.domain.models.form.config.VocabularyMode;
import fr.siamois.domain.models.form.customfield.CustomField;
import fr.siamois.domain.models.form.customfield.actionunit.CustomFieldSelectOneActionUnit;
import fr.siamois.domain.models.form.customfield.basetypes.CustomFieldDateTime;
import fr.siamois.domain.models.form.customfield.basetypes.CustomFieldInteger;
import fr.siamois.domain.models.form.customfield.basetypes.CustomFieldText;
import fr.siamois.domain.models.form.customfield.person.CustomFieldSelectMultiplePerson;
import fr.siamois.domain.models.form.customfield.person.CustomFieldSelectOnePerson;
import fr.siamois.domain.models.form.customfield.phase.CustomFieldSelectMultiplePhase;
import fr.siamois.domain.models.form.customfield.recordingunit.CustomFieldMeasurement;
import fr.siamois.domain.models.form.customfield.recordingunit.CustomFieldSelectOneRecordingUnit;
import fr.siamois.domain.models.form.customfield.spatialunit.CustomFieldSelectOneAddress;
import fr.siamois.domain.models.form.customfield.spatialunit.CustomFieldSelectOneSpatialUnit;
import fr.siamois.domain.models.form.customfield.vocabulary.CustomFieldSelectMultipleFromFieldCode;
import fr.siamois.domain.models.form.customfield.vocabulary.CustomFieldSelectOneFromFieldCode;
import fr.siamois.domain.models.form.measurement.UnitDefinition;
import fr.siamois.domain.models.permissions.PermissionConstants;
import fr.siamois.domain.models.phase.Phase;
import fr.siamois.domain.models.recordingunit.RecordingUnit;
import fr.siamois.domain.models.settings.tableconfig.ConfigurableTable;
import fr.siamois.domain.models.spatialunit.SpatialUnit;
import fr.siamois.domain.models.vocabulary.Concept;
import fr.siamois.domain.models.vocabulary.FieldVocabularyConfig;
import fr.siamois.domain.services.InstitutionService;
import fr.siamois.domain.services.LangService;
import fr.siamois.domain.services.actionunit.ActionUnitService;
import fr.siamois.domain.services.form.CustomFieldAnswerService;
import fr.siamois.domain.services.form.EffectiveFormResolver;
import fr.siamois.domain.services.form.FormService;
import fr.siamois.domain.services.permissions.ProfilePermissionService;
import fr.siamois.domain.services.person.PersonService;
import fr.siamois.domain.services.recordingunit.RecordingUnitService;
import fr.siamois.domain.services.settings.tableconfig.TableFieldConfigService;
import fr.siamois.domain.services.specimen.SpecimenService;
import fr.siamois.domain.services.vocabulary.ConceptDescriptionService;
import fr.siamois.domain.services.vocabulary.FieldConfigurationService;
import fr.siamois.domain.services.vocabulary.LabelService;
import fr.siamois.dto.api.AccessibleProjectForApi;
import fr.siamois.dto.entity.*;
import fr.siamois.dto.entity.vocabulary.ConceptDTO;
import fr.siamois.dto.entity.vocabulary.ConceptPrefLabelDTO;
import fr.siamois.infrastructure.database.repositories.ContainerRepository;
import fr.siamois.infrastructure.database.repositories.PhaseRepository;
import fr.siamois.infrastructure.database.repositories.SpatialUnitRepository;
import fr.siamois.infrastructure.database.repositories.actionunit.ActionUnitRepository;
import fr.siamois.infrastructure.database.repositories.person.PersonRepository;
import fr.siamois.infrastructure.database.repositories.recordingunit.RecordingUnitRepository;
import fr.siamois.infrastructure.database.repositories.specimen.SpecimenRepository;
import fr.siamois.infrastructure.database.repositories.vocabulary.ConceptRepository;
import fr.siamois.infrastructure.database.repositories.vocabulary.dto.ConceptAutocompleteDTO;
import fr.siamois.mapper.*;
import fr.siamois.ui.api.openapi.v1.exception.IdentifierConflictException;
import fr.siamois.ui.api.openapi.v1.exception.SyncRevisionConflictException;
import fr.siamois.ui.api.openapi.v1.mapper.FindOpenApiMapper;
import fr.siamois.ui.api.openapi.v1.mapper.RecordingUnitResponseMapper;
import fr.siamois.ui.api.openapi.v1.request.recordingunit.RecordingUnitCreateRequest;
import fr.siamois.ui.api.openapi.v1.request.recordingunit.RecordingUnitPatchRequest;
import fr.siamois.ui.api.openapi.v1.resource.find.FindCreateFormData;
import fr.siamois.ui.api.openapi.v1.resource.find.FindResource;
import fr.siamois.ui.api.openapi.v1.resource.form.AnswerInput;
import fr.siamois.ui.api.openapi.v1.resource.form.FieldResource;
import fr.siamois.ui.api.openapi.v1.resource.form.SelectOneFieldAnswer;
import fr.siamois.ui.api.openapi.v1.resource.form.TextFieldAnswer;
import fr.siamois.ui.api.openapi.v1.resource.project.ProjectTableColumnResource;
import fr.siamois.ui.api.openapi.v1.resource.recordingunit.RecordingUnitCreateFormData;
import fr.siamois.ui.api.openapi.v1.resource.recordingunit.RecordingUnitResource;
import fr.siamois.ui.api.openapi.v1.resource.sibling.SiblingsResource;
import fr.siamois.ui.api.openapi.v1.response.project.type.*;
import fr.siamois.ui.form.dto.CustomColUiDto;
import fr.siamois.ui.form.dto.CustomFormPanelUiDto;
import fr.siamois.ui.form.dto.CustomRowUiDto;
import fr.siamois.ui.form.dto.FormUiDto;
import fr.siamois.ui.form.fieldsource.FieldSource;
import fr.siamois.ui.table.definitions.ActionUnitTableColumnDefaults;
import fr.siamois.ui.viewmodel.CustomFormResponseViewModel;
import fr.siamois.ui.viewmodel.fieldanswer.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.convert.ConversionService;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import java.time.OffsetDateTime;
import java.util.*;

import org.mockito.InOrder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class RecordingUnitOpenApiServiceTest {

    private static final Set<Long> SCOPE = Set.of(10L);

    @Mock
    private RecordingUnitService recordingUnitService;
    @Mock
    private FormService formService;
    @Mock
    private fr.siamois.domain.services.form.OnTheFlyFieldService onTheFlyFieldService;
    @Mock
    private FieldConfigurationService fieldConfigurationService;
    @Mock
    private RecordingUnitResponseMapper recordingUnitResponseMapper;
    @Mock
    private ConversionService conversionService;
    @Mock
    private EffectiveFormResolver effectiveFormResolver;
    @Mock
    private ConceptMapper conceptMapper;
    @Mock
    private InstitutionService institutionService;
    @Mock
    private ConceptRepository conceptRepository;
    @Mock
    private SpecimenService specimenService;
    @Mock
    private LangService langService;
    @Mock
    private ActionUnitService actionUnitService;
    @Mock
    private ProfilePermissionService profilePermissionService;
    @Mock
    private PersonService personService;
    @Mock
    private PersonMapper personMapper;
    @Mock
    private FindOpenApiMapper findOpenApiMapper;
    @Mock
    private LabelService labelService;
    @Mock
    private ConceptDescriptionService conceptDescriptionService;
    @Mock
    private UnitDefinitionMapper unitDefinitionMapper;
    @Mock
    private PhaseRepository phaseRepository;
    @Mock
    private PhaseMapper phaseMapper;
    @Mock
    private fr.siamois.domain.services.PhaseService phaseService;
    @Mock
    private TableFieldConfigService tableFieldConfigService;

    @Mock
    private ResourceBookmarkService resourceBookmarkService;

    @Mock
    private EntitySiblingsService entitySiblingsService;

    @Mock
    private ValidationOpenApiService validationOpenApiService;

    // Real: every detail's multi-valued answers are shaped through it (relations empty here).
    @Spy
    private MultiValueAnswers multiValueAnswers = ListQueryStubs.multiValueAnswers();

    @Mock
    private CustomFieldAnswerService customFieldAnswerService;
    @Mock
    private PersonRepository personRepository;
    @Mock
    private ActionUnitRepository actionUnitRepository;
    @Mock
    private ActionUnitSummaryMapper actionUnitSummaryMapper;
    @Mock
    private SpatialUnitRepository spatialUnitRepository;
    @Mock
    private SpatialUnitSummaryMapper spatialUnitSummaryMapper;

    @Mock
    private fr.siamois.domain.services.document.DocumentService documentService;

    /** Real, over empty repositories: no concept in the database, so fields keep their own label. */
    @Spy
    private fr.siamois.domain.services.vocabulary.FieldTextService fieldTextService = new fr.siamois.domain.services.vocabulary.FieldTextService(
                mock(fr.siamois.infrastructure.database.repositories.vocabulary.ConceptRepository.class),
                mock(fr.siamois.infrastructure.database.repositories.vocabulary.label.ConceptLabelRepository.class),
                mock(fr.siamois.infrastructure.database.repositories.vocabulary.LocalizedConceptDataRepository.class));

    /** Leaves each catalog entry as it is: the relation rules are RelationFieldDescriberTest's. */
    @Mock
    private RelationFieldDescriber relationFieldDescriber;

    @InjectMocks
    private RecordingUnitOpenApiService service;

    private PersonDTO personDto;
    private RecordingUnitDTO ruDto;
    private RecordingUnit ruEntity;
    private RecordingUnitResource ruResource;

    @BeforeEach
    void setUp() {
        org.mockito.Mockito.lenient().when(relationFieldDescriber.resolve(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.anyLong()))
                .thenAnswer(inv -> inv.getArgument(0));
        org.mockito.Mockito.lenient().when(onTheFlyFieldService.withOnTheFlyFields(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any()))
                .thenAnswer(inv -> inv.getArgument(0));
        // The real coercion, over this test's own mocks: the PATCH tests below exercise it end to end.
        ReflectionTestUtils.setField(service, "fieldAnswerPatchService", new FieldAnswerPatchService(formService, mock(fr.siamois.domain.services.form.OnTheFlyFieldService.class, inv -> inv.getArgument(0)),
                conceptRepository, conceptMapper, personRepository, personMapper, actionUnitRepository,
                actionUnitSummaryMapper,                 spatialUnitRepository, spatialUnitSummaryMapper, mock(RecordingUnitRepository.class),
                mock(RecordingUnitSummaryMapper.class), phaseRepository, phaseMapper,
                mock(ContainerRepository.class), mock(ContainerMapper.class), mock(SpecimenRepository.class),
                mock(SpecimenSummaryMapper.class), unitDefinitionMapper, mock(fr.siamois.infrastructure.database.repositories.measurement.UnitDefinitionRepository.class), mock(FieldDefaultResolver.class), mock(fr.siamois.domain.services.vocabulary.FieldConfigurationService.class), null));
        ReflectionTestUtils.setField(service, "fieldAnswerWireService", new FieldAnswerWireService(formService, labelService));
        // Catalogs are decorated with each field's list capability; not what these tests are about.
        FieldQueryService fieldQueryService = mock(FieldQueryService.class);
        lenient().when(fieldQueryService.withQuery(any(), any(), any())).thenAnswer(inv -> inv.getArgument(0));
        ReflectionTestUtils.setField(service, "fieldQueryService", fieldQueryService);
        FormConfig identifierConfig = new FormConfig();
        identifierConfig.setIdentifierFormat("{NUM_UE}");
        identifierConfig.setMinCode(0);
        identifierConfig.setMaxCode(999);
        lenient().when(tableFieldConfigService.resolveIdentifierConfig(anyLong(), any(), nullable(Long.class)))
                .thenReturn(identifierConfig);
        lenient().when(profilePermissionService.canViewRecordingUnit(any(), any())).thenReturn(true);

        lenient().when(langService.localeForApiLang(any())).thenAnswer(inv -> {
            Object arg = inv.getArgument(0);
            if (arg == null || ((String) arg).isBlank()) {
                return Locale.FRENCH;
            }
            return Locale.forLanguageTag((String) arg);
        });
        lenient().when(langService.resolveMessage(any(), any())).thenAnswer(inv -> inv.getArgument(0));
        ConceptPrefLabelDTO stubLabel = new ConceptPrefLabelDTO();
        stubLabel.setLabel("stub-label");
        lenient().when(labelService.findLabelOf(any(ConceptDTO.class), any())).thenReturn(stubLabel);
        lenient().when(effectiveFormResolver.resolveEffectiveForm(any(), any(), any()))
                .thenReturn(fr.siamois.utils.TestForms.of(fr.siamois.domain.models.settings.tableconfig.ConfigurableTable.UE));

        personDto = new PersonDTO();
        personDto.setId(1L);

        ruDto = new RecordingUnitDTO();
        ruDto.setId(1026L);

        ruEntity = mock(RecordingUnit.class);
        ruResource = new RecordingUnitResource();
        ruResource.setResourceType("recording-units");
        ruResource.setId("1026");
    }

    @Test
    void buildMobileDetail_whenInstitutionNull_returnsRecordingUnitOnlyWithoutForm() {
        ruDto.setCreatedByInstitution(null);
        when(recordingUnitService.findAccessibleRecordingUnitWithEntity(eq("1026"), eq(SCOPE), isNull()))
                .thenReturn(new RecordingUnitService.AccessibleRecordingUnit(ruEntity, ruDto));
        when(recordingUnitResponseMapper.convert(ruDto)).thenReturn(ruResource);

        RecordingUnitResource data = service.buildMobileDetail("1026", personDto, SCOPE, null, "fr");

        assertThat(data.getId()).isEqualTo("1026");
        // No institution to check a write right against — treated as not editable, same as the
        // resolveMobileDetail's other early-out (institution==null skips the form entirely too).
        assertThat(data.getPermissions().canEdit()).isFalse();
        assertThat(data.getPermissions().canDelete()).isFalse();
        verifyNoInteractions(formService, conversionService, effectiveFormResolver, fieldConfigurationService, conceptMapper);
    }

    /**
     * Without the write right, the unit is not editable (bulk actions): 403.
     */
    @Test
    void requireEditable_withoutWriteRight_throws403() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(10L);
        ruDto.setCreatedByInstitution(inst);
        when(recordingUnitService.requireAccessibleRecordingUnitByPrimaryKey(1026L, SCOPE)).thenReturn(ruDto);
        when(profilePermissionService.hasRecordingUnitWritePermission(any(UserInfo.class), same(ruDto))).thenReturn(false);

        assertThatThrownBy(() -> service.requireEditable(1026L, personDto, SCOPE, "fr"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN));
    }

    /**
     * With the write right, the unit is editable.
     */
    @Test
    void requireEditable_withWriteRight_passes() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(10L);
        ruDto.setCreatedByInstitution(inst);
        when(recordingUnitService.requireAccessibleRecordingUnitByPrimaryKey(1026L, SCOPE)).thenReturn(ruDto);
        when(profilePermissionService.hasRecordingUnitWritePermission(any(UserInfo.class), same(ruDto))).thenReturn(true);

        assertThatCode(() -> service.requireEditable(1026L, personDto, SCOPE, "fr")).doesNotThrowAnyException();
    }

    /** A token request binds no user by itself: the hierarchy write needs one. */
    @Test
    void addExistingChild_writesTheHierarchyAsTheCaller() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(10L);
        ruDto.setCreatedByInstitution(inst);
        when(recordingUnitService.findAccessibleRecordingUnitWithEntity(eq("1026"), eq(SCOPE), isNull()))
                .thenReturn(new RecordingUnitService.AccessibleRecordingUnit(ruEntity, ruDto));
        when(profilePermissionService.hasRecordingUnitWritePermission(any(UserInfo.class), same(ruDto))).thenReturn(true);
        java.util.concurrent.atomic.AtomicReference<UserInfo> bound = new java.util.concurrent.atomic.AtomicReference<>();
        org.mockito.Mockito.doAnswer(invocation -> {
            bound.set(fr.siamois.utils.context.ExecutionContextHolder.get());
            return null;
        }).when(recordingUnitService).addHierarchyChild(org.mockito.ArgumentMatchers.anyLong(), eq(7L));

        service.addExistingChild("1026", 7L, personDto, SCOPE);

        assertThat(bound.get()).isNotNull();
        assertThat(bound.get().getUser()).isSameAs(personDto);
    }

    @Test
    void buildMobileDetail_setsPermissionsFromWritePermissionCheck() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(10L);
        ruDto.setCreatedByInstitution(inst);

        when(recordingUnitService.findAccessibleRecordingUnitWithEntity(eq("1026"), eq(SCOPE), isNull()))
                .thenReturn(new RecordingUnitService.AccessibleRecordingUnit(ruEntity, ruDto));
        when(recordingUnitResponseMapper.convert(ruDto)).thenReturn(ruResource);
        when(profilePermissionService.hasRecordingUnitWritePermission(any(UserInfo.class), same(ruDto)))
                .thenReturn(true);
        when(profilePermissionService.hasDeleteEntitiesPermission(any(UserInfo.class), any())).thenReturn(true);

        RecordingUnitResource data = service.buildMobileDetail("1026", personDto, SCOPE, null, "fr");

        assertThat(data.getPermissions().canEdit()).isTrue();
        assertThat(data.getPermissions().canDelete()).isTrue();
    }

    @Test
    void buildMobileDetail_deniesPermissionsWhenCallerHasNoWriteRight() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(10L);
        ruDto.setCreatedByInstitution(inst);

        when(recordingUnitService.findAccessibleRecordingUnitWithEntity(eq("1026"), eq(SCOPE), isNull()))
                .thenReturn(new RecordingUnitService.AccessibleRecordingUnit(ruEntity, ruDto));
        when(recordingUnitResponseMapper.convert(ruDto)).thenReturn(ruResource);
        when(profilePermissionService.hasRecordingUnitWritePermission(any(UserInfo.class), same(ruDto)))
                .thenReturn(false);

        RecordingUnitResource data = service.buildMobileDetail("1026", personDto, SCOPE, null, "fr");

        assertThat(data.getPermissions().canEdit()).isFalse();
        assertThat(data.getPermissions().canDelete()).isFalse();
    }


    @Test
    void buildMobileDetail_whenResourceTypeSet_resolvesLabelFromLabelService() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(10L);
        ruDto.setCreatedByInstitution(inst);
        ConceptDTO type = new ConceptDTO();
        type.setId(77L);
        ruDto.setType(type);
        ruResource.setType(new fr.siamois.ui.api.openapi.v1.resource.concept.ResolvedConceptResource());

        ConceptPrefLabelDTO label = new ConceptPrefLabelDTO();
        label.setLabel("Céramique");

        when(recordingUnitService.findAccessibleRecordingUnitWithEntity(eq("1026"), eq(SCOPE), isNull()))
                .thenReturn(new RecordingUnitService.AccessibleRecordingUnit(ruEntity, ruDto));
        when(recordingUnitResponseMapper.convert(ruDto)).thenReturn(ruResource);
        when(labelService.findLabelOf(type, "fr")).thenReturn(label);

        RecordingUnitResource data = service.buildMobileDetail("1026", personDto, SCOPE, null, "fr");

        assertThat(data.getType().getResolvedLabel()).isEqualTo("Céramique");
    }

    @Test
    void buildMobileDetail_whenFormPresent_populatesBundleLayoutJsonFieldsAndVocabularies()  {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(10L);
        ruDto.setCreatedByInstitution(inst);
        ruDto.setType(new ConceptDTO());

        CustomFieldSelectOneFromFieldCode vocabField = mock(CustomFieldSelectOneFromFieldCode.class);
        when(vocabField.getId()).thenReturn(99L);
        when(vocabField.getLabel()).thenReturn("Notation");
        when(vocabField.getHint()).thenReturn(null);
        when(vocabField.getValueBinding()).thenReturn(null);
        when(vocabField.getIsSystemField()).thenReturn(false);

        FormUiDto formUiDtoWithVocab = formUiDtoWithOneField(vocabField);

        when(recordingUnitService.findAccessibleRecordingUnitWithEntity(eq("1026"), eq(SCOPE), isNull()))
                .thenReturn(new RecordingUnitService.AccessibleRecordingUnit(ruEntity, ruDto));
        when(recordingUnitResponseMapper.convert(ruDto)).thenReturn(ruResource);
        when(effectiveFormResolver.resolveEffectiveForm(any(), any(), any())).thenReturn(formUiDtoWithVocab);

        CustomFieldAnswerTextViewModel answerVm = new CustomFieldAnswerTextViewModel();
        answerVm.setValue("hello");
        CustomFormResponseViewModel responseVm = new CustomFormResponseViewModel();
        Map<CustomField, fr.siamois.ui.viewmodel.fieldanswer.CustomFieldAnswerViewModel> answers = new HashMap<>();
        answers.put(vocabField, answerVm);
        responseVm.setAnswers(answers);

        when(formService.initOrReuseResponse(nullable(CustomFormResponseViewModel.class), eq(ruDto), any(), eq(true))).thenReturn(responseVm);
        when(formService.readAnswerValueForApi(answerVm)).thenReturn("hello");

        RecordingUnitResource data = service.buildMobileDetail("1026", personDto, SCOPE, null, "de");

        assertThat(data.getAnswers()).containsKey("99");
    }




    @Test
    void addExistingChild_linksUnitsAndReturnsRelations() {
        RecordingUnit parentEntity = new RecordingUnit();
        parentEntity.setId(5L);
        RecordingUnitDTO parentDto = new RecordingUnitDTO();
        parentDto.setId(5L);
        InstitutionDTO institution = new InstitutionDTO();
        institution.setId(10L);
        parentDto.setCreatedByInstitution(institution);
        when(recordingUnitService.findAccessibleRecordingUnitWithEntity(eq("5"), eq(SCOPE), isNull()))
                .thenReturn(new RecordingUnitService.AccessibleRecordingUnit(parentEntity, parentDto));
        when(profilePermissionService.hasRecordingUnitWritePermission(any(UserInfo.class), eq(parentDto))).thenReturn(true);
        when(recordingUnitService.requireAccessibleRecordingUnitByPrimaryKey(99L, SCOPE)).thenReturn(new RecordingUnitDTO());

        service.addExistingChild("5", 99L, personDto, SCOPE);

        verify(recordingUnitService).addHierarchyChild(5L, 99L);
    }

    @Test
    void addExistingChild_withoutWritePermission_throws403() {
        RecordingUnit parentEntity = new RecordingUnit();
        parentEntity.setId(5L);
        RecordingUnitDTO parentDto = new RecordingUnitDTO();
        parentDto.setId(5L);
        InstitutionDTO institution = new InstitutionDTO();
        institution.setId(10L);
        parentDto.setCreatedByInstitution(institution);
        when(recordingUnitService.findAccessibleRecordingUnitWithEntity(eq("5"), eq(SCOPE), isNull()))
                .thenReturn(new RecordingUnitService.AccessibleRecordingUnit(parentEntity, parentDto));
        when(profilePermissionService.hasRecordingUnitWritePermission(any(UserInfo.class), eq(parentDto))).thenReturn(false);

        assertThatThrownBy(() -> service.addExistingChild("5", 99L, personDto, SCOPE))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode().value())
                        .isEqualTo(HttpStatus.FORBIDDEN.value()));

        verify(recordingUnitService, never()).addHierarchyChild(any(Long.class), any(Long.class));
    }

    @Test
    void buildRecordingUnitCreateForm_projectWithoutOrganization_throws400() {
        ActionUnitDTO au = new ActionUnitDTO();
        au.setId(5L);
        when(actionUnitService.findAccessibleProjectByKey("5", SCOPE))
                .thenReturn(new AccessibleProjectForApi(au, 0, 0));

        assertThatThrownBy(() -> service.buildRecordingUnitCreateForm("5", 1L, personDto, SCOPE, "fr"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
    }

    @Test
    void buildRecordingUnitCreateForm_unknownType_throws404() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(10L);
        ActionUnitDTO au = new ActionUnitDTO();
        au.setId(5L);
        au.setCreatedByInstitution(inst);
        when(actionUnitService.findAccessibleProjectByKey("5", SCOPE))
                .thenReturn(new AccessibleProjectForApi(au, 0, 0));
        when(conceptRepository.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.buildRecordingUnitCreateForm("5", 99L, personDto, SCOPE, "fr"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    @Test
    void buildFindCreateForm_projectWithoutOrganization_throws400() {
        ActionUnitDTO au = new ActionUnitDTO();
        au.setId(5L);
        when(actionUnitService.findAccessibleProjectByKey("5", SCOPE))
                .thenReturn(new AccessibleProjectForApi(au, 0, 0));

        assertThatThrownBy(() -> service.buildFindCreateForm("5", 1L, personDto, SCOPE, "fr"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
    }

    @Test
    void buildFindCreateForm_unknownType_throws404() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(10L);
        ActionUnitDTO au = new ActionUnitDTO();
        au.setId(5L);
        au.setCreatedByInstitution(inst);
        when(actionUnitService.findAccessibleProjectByKey("5", SCOPE))
                .thenReturn(new AccessibleProjectForApi(au, 0, 0));
        when(conceptRepository.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.buildFindCreateForm("5", 99L, personDto, SCOPE, "fr"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    @Test
    void buildFindCreateForm_usesEffectiveFormResolverForProjectAndType() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(10L);
        ActionUnitDTO au = new ActionUnitDTO();
        au.setId(5L);
        au.setCreatedByInstitution(inst);
        when(actionUnitService.findAccessibleProjectByKey("5", SCOPE))
                .thenReturn(new AccessibleProjectForApi(au, 0, 0));

        Concept concept = new Concept();
        concept.setId(7L);
        when(conceptRepository.findById(7L)).thenReturn(Optional.of(concept));
        ConceptDTO typeDto = new ConceptDTO();
        typeDto.setId(7L);
        when(conceptMapper.convert(concept)).thenReturn(typeDto);

        FormConfig identifierConfig = new FormConfig();
        identifierConfig.setIdentifierFormat("M-{NUM_MOBILIER:000}");
        when(tableFieldConfigService.resolveIdentifierConfig(5L, ConfigurableTable.MOBILIER, 7L))
                .thenReturn(identifierConfig);

        CustomFieldText textField = new CustomFieldText();
        textField.setId(55L);
        textField.setLabel("Description");
        textField.setIsSystemField(false);
        when(effectiveFormResolver.resolveEffectiveForm(5L, ConfigurableTable.MOBILIER, 7L))
                .thenReturn(formUiDtoWithOneField(textField));

        FindCreateFormData data = service.buildFindCreateForm("5", 7L, personDto, SCOPE, "fr");

        assertThat(data.form()).isNotNull();
        assertThat(data.fields()).containsKey("55");
        assertThat(data.findType().getId()).isEqualTo("7");
    }

    @Test
    void buildRecordingUnitCreateForm_usesEffectiveFormResolverForProjectAndType() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(10L);
        ActionUnitDTO au = new ActionUnitDTO();
        au.setId(5L);
        au.setCreatedByInstitution(inst);
        when(actionUnitService.findAccessibleProjectByKey("5", SCOPE))
                .thenReturn(new AccessibleProjectForApi(au, 0, 0));

        Concept concept = new Concept();
        concept.setId(7L);
        when(conceptRepository.findById(7L)).thenReturn(Optional.of(concept));
        ConceptDTO typeDto = new ConceptDTO();
        typeDto.setId(7L);
        when(conceptMapper.convert(concept)).thenReturn(typeDto);

        FormConfig identifierConfig = new FormConfig();
        identifierConfig.setIdentifierFormat("T-{NUM_UE:000}");
        when(tableFieldConfigService.resolveIdentifierConfig(5L, ConfigurableTable.UE, 7L))
                .thenReturn(identifierConfig);

        CustomFieldText textField = new CustomFieldText();
        textField.setId(43L);
        textField.setLabel("Champ");
        textField.setIsSystemField(false);
        when(effectiveFormResolver.resolveEffectiveForm(5L, ConfigurableTable.UE, 7L))
                .thenReturn(formUiDtoWithOneField(textField));

        RecordingUnitCreateFormData data = service.buildRecordingUnitCreateForm("5", 7L, personDto, SCOPE, "fr");

        assertThat(data.form()).isNotNull();
        assertThat(data.fields()).containsKey("43");
        assertThat(data.recordingUnitType().getId()).isEqualTo("7");
    }

    @Test
    void buildProjectTypes_unknownOrganization_throws404() {
        when(institutionService.findById(10L)).thenReturn(null);

        assertThatThrownBy(() -> service.buildProjectTypes(10L, personDto, "fr"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode().value()).isEqualTo(404));
    }

    @Test
    void buildProjectTypes_returnsTheFormWithFieldConfigsAndEmptyData() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(10L);
        when(institutionService.findById(10L)).thenReturn(inst);

        CustomFieldText textField = new CustomFieldText();
        textField.setId(301L);
        textField.setLabel("Libellé projet");
        textField.setHint(null);
        textField.setValueBinding(null);
        textField.setIsSystemField(true);

        FormUiDto formUiDto = formUiDtoWithOneField(textField);
        when(conversionService.convert(ActionUnit.DETAILS_FORM, FormUiDto.class)).thenReturn(formUiDto);

        ProjectTypeListResponse response = service.buildProjectTypes(10L, personDto, "fr");

        assertThat(response.getData()).isEmpty();
        assertThat(response.getForm()).isNotNull();
        assertThat(response.getFields()).containsKey("301");
        assertThat(response.getFields().get("301").label()).isEqualTo("Libellé projet");
        assertThat(response.getFieldConfigs()).hasSize(1);
        assertThat(response.getFieldConfigs().get(0).field()).isEqualTo("301");
        assertThat(response.getFieldConfigs().get(0).active()).isTrue();
        assertThat(response.getFieldConfigs().get(0).institutionLocked()).isTrue();
    }

    /**
     * Régression : les défauts de colonnes de la liste des projets doivent venir de la même source que
     * la table JSF ({@code ActionUnitTableColumnDefaults}) — recordingUnits/status/oaCode/mainLocation/openingRate/
     * periods/subjects/scientificManager visibles par défaut, le reste disponible mais masqué.
     */
    @Test
    void buildProjectTypes_exposesTableColumnDefaultsFromTheSharedSource() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(10L);
        when(institutionService.findById(10L)).thenReturn(inst);

        CustomFieldText textField = new CustomFieldText();
        textField.setId(301L);
        textField.setLabel("Libellé projet");
        textField.setIsSystemField(true);
        FormUiDto formUiDto = formUiDtoWithOneField(textField);
        when(conversionService.convert(ActionUnit.DETAILS_FORM, FormUiDto.class)).thenReturn(formUiDto);

        ProjectTypeListResponse response = service.buildProjectTypes(10L, personDto, "fr");

        List<ProjectTableColumnResource> tableColumns = response.getTableColumns();
        assertThat(tableColumns).hasSize(ActionUnitTableColumnDefaults.columns().size());
        assertThat(tableColumns)
                .filteredOn(ProjectTableColumnResource::visible)
                .extracting(ProjectTableColumnResource::columnId)
                .containsExactlyInAnyOrder("type", "recordingUnits", "status", "oaCode", "mainLocation", "openingRate",
                        "periods", "subjects", "scientificManager");
        assertThat(tableColumns)
                .extracting(ProjectTableColumnResource::columnId)
                .doesNotHaveDuplicates();
        // L'ordre suit celui de la source unique — permet au front de rendre les colonnes dans le
        // même ordre que la table JSF sans dupliquer la liste.
        assertThat(tableColumns.get(0).order()).isZero();
        assertThat(tableColumns.get(tableColumns.size() - 1).order()).isEqualTo(tableColumns.size() - 1);
    }

    @Test
    void buildFindMobilierForm_whenNotAccessible_throws404() {
        when(specimenService.findAccessibleByKey("404", SCOPE)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.buildFindMobilierForm("404", personDto, SCOPE, "fr"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode().value()).isEqualTo(404));
    }

    @Test
    void buildFindMobilierForm_usesSpecimenSystemFormEvenWithoutTypeScopedCustomForm() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(10L);
        ConceptDTO type = new ConceptDTO();
        type.setId(3L);
        SpecimenDTO spec = new SpecimenDTO();
        spec.setId(7L);
        spec.setCreatedByInstitution(inst);
        spec.setType(type);
        FindResource expected = new FindResource();

        CustomFieldText textField = new CustomFieldText();
        textField.setId(90L);
        textField.setLabel("Matière");
        textField.setIsSystemField(false);
        FormUiDto formUiDto = formUiDtoWithOneField(textField);
        CustomFieldAnswerTextViewModel answerVm = new CustomFieldAnswerTextViewModel();
        CustomFormResponseViewModel responseVm = new CustomFormResponseViewModel();
        responseVm.setAnswers(Map.of(textField, answerVm));

        when(specimenService.findAccessibleByKey("7", SCOPE)).thenReturn(Optional.of(spec));
        when(findOpenApiMapper.toResource(spec)).thenReturn(expected);
        when(effectiveFormResolver.resolveEffectiveForm(any(), eq(ConfigurableTable.MOBILIER), any()))
                .thenReturn(formUiDto);
        when(formService.initOrReuseResponse(isNull(), same(spec), any(FieldSource.class), eq(true))).thenReturn(responseVm);
        when(formService.readAnswerValueForApi(same(answerVm))).thenReturn("silex");

        FindResource data = service.buildFindMobilierForm("7", personDto, SCOPE, "fr");

        assertThat(data).isSameAs(expected);
        assertThat(((TextFieldAnswer) data.getAnswers().get("90")).value()).isEqualTo("silex");
    }

    @Test
    void patchRecordingUnit_syncRevisionMismatch_throwsConflict() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(10L);
        ruDto.setCreatedByInstitution(inst);
        ruDto.setType(new ConceptDTO());
        when(ruEntity.getSyncRevision()).thenReturn(2L);

        when(recordingUnitService.findAccessibleRecordingUnitWithEntity(eq("1026"), eq(SCOPE), isNull()))
                .thenReturn(new RecordingUnitService.AccessibleRecordingUnit(ruEntity, ruDto));
        when(recordingUnitResponseMapper.convert(ruDto)).thenReturn(ruResource);

        RecordingUnitPatchRequest request = new RecordingUnitPatchRequest();
        request.setExpectedRevision(1L);
        request.setAnswers(Map.of());

        assertThatThrownBy(() -> service.patchRecordingUnit("1026", request, personDto, SCOPE, "fr"))
                .isInstanceOf(SyncRevisionConflictException.class)
                .satisfies(ex -> {
                    SyncRevisionConflictException conflict = (SyncRevisionConflictException) ex;
                    assertThat(conflict.getConflictData().currentRevision()).isEqualTo(2L);
                    assertThat(conflict.getConflictData().expectedRevision()).isEqualTo(1L);
                });
    }

    @Test
    void patchRecordingUnit_matchingSyncRevisionWithEmptyAnswers_returnsDetail() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(10L);
        ruDto.setCreatedByInstitution(inst);
        ruDto.setType(new ConceptDTO());
        when(ruEntity.getSyncRevision()).thenReturn(3L);

        when(recordingUnitService.findAccessibleRecordingUnitWithEntity(eq("1026"), eq(SCOPE), isNull()))
                .thenReturn(new RecordingUnitService.AccessibleRecordingUnit(ruEntity, ruDto));
        when(recordingUnitResponseMapper.convert(ruDto)).thenReturn(ruResource);
        when(profilePermissionService.hasRecordingUnitWritePermission(any(), same(ruDto))).thenReturn(true);

        RecordingUnitPatchRequest request = new RecordingUnitPatchRequest();
        request.setExpectedRevision(3L);

        RecordingUnitResource data = service.patchRecordingUnit("1026", request, personDto, SCOPE, "fr");

        assertThat(data.getId()).isEqualTo("1026");
        verify(recordingUnitService, never()).save(any());
    }

    @Test
    void patchRecordingUnit_withoutWritePermission_throws403() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(10L);
        ruDto.setCreatedByInstitution(inst);
        when(recordingUnitService.findAccessibleRecordingUnitWithEntity(eq("1026"), eq(SCOPE), isNull()))
                .thenReturn(new RecordingUnitService.AccessibleRecordingUnit(ruEntity, ruDto));
        when(profilePermissionService.hasRecordingUnitWritePermission(any(), same(ruDto))).thenReturn(false);

        RecordingUnitPatchRequest request = new RecordingUnitPatchRequest();

        assertThatThrownBy(() -> service.patchRecordingUnit("1026", request, personDto, SCOPE, "fr"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN));
    }

    @Test
    void applySystemProjectFormFieldAnswers_emptyAnswers_noOp() {
        ActionUnitDTO shell = new ActionUnitDTO();
        service.applySystemProjectFormFieldAnswers(shell, Map.of(), personDto, "fr");
        verifyNoInteractions(formService);
    }

    @Test
    void applySystemProjectFormFieldAnswers_withoutOrganization_throws400() {
        ActionUnitDTO shell = new ActionUnitDTO();
        Map<String, Object> fieldAnswers = Map.of("1", "x");
        assertThatThrownBy(() -> service.applySystemProjectFormFieldAnswers(shell, fieldAnswers, personDto, "fr"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
    }

    @Test
    void applySystemProjectFormFieldAnswers_appliesAnswersOnShell() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(10L);
        ActionUnitDTO shell = new ActionUnitDTO();
        shell.setCreatedByInstitution(inst);

        CustomFieldText textField = mock(CustomFieldText.class);
        when(textField.getId()).thenReturn(11L);
        FormUiDto formUiDto = formUiDtoWithOneField(textField);
        when(conversionService.convert(ActionUnit.NEW_UNIT_FORM, FormUiDto.class)).thenReturn(formUiDto);

        CustomFieldAnswerTextViewModel answerVm = new CustomFieldAnswerTextViewModel();
        CustomFormResponseViewModel responseVm = new CustomFormResponseViewModel();
        Map<CustomField, fr.siamois.ui.viewmodel.fieldanswer.CustomFieldAnswerViewModel> answers = new HashMap<>();
        answers.put(textField, answerVm);
        responseVm.setAnswers(answers);
        when(formService.initOrReuseResponse(isNull(), same(shell), any(FieldSource.class), eq(true))).thenReturn(responseVm);

        service.applySystemProjectFormFieldAnswers(shell, Map.of("11", "projet"), personDto, "fr");

        verify(formService).applyTypedValueToAnswer(same(answerVm), eq("projet"));
        verify(formService).updateJpaEntityFromResponse(responseVm, shell);
    }

    @Test
    void buildMobileDetail_countsTheDocumentsWhenAsked() {
        ruDto.setCreatedByInstitution(null);
        List<String> counts = List.of("documents");
        when(recordingUnitService.findAccessibleRecordingUnitWithEntity("1026", SCOPE, counts))
                .thenReturn(new RecordingUnitService.AccessibleRecordingUnit(ruEntity, ruDto));
        ruResource.setCount(new fr.siamois.ui.api.openapi.v1.resource.recordingunit.RecordingUnitResourceCounts());
        when(recordingUnitResponseMapper.convert(ruDto)).thenReturn(ruResource);
        when(documentService.countLinkedTo(fr.siamois.domain.services.document.DocumentLinkKind.RECORDING_UNIT, 1026L)).thenReturn(5L);

        RecordingUnitResource data = service.buildMobileDetail("1026", personDto, SCOPE, counts, "fr");

        assertThat(data.getCount().getDocuments()).isEqualTo(5L);
    }

    @Test
    void buildMobileDetail_doesNotCountTheDocumentsUnlessAsked() {
        ruDto.setCreatedByInstitution(null);
        when(recordingUnitService.findAccessibleRecordingUnitWithEntity(eq("1026"), eq(SCOPE), isNull()))
                .thenReturn(new RecordingUnitService.AccessibleRecordingUnit(ruEntity, ruDto));
        ruResource.setCount(new fr.siamois.ui.api.openapi.v1.resource.recordingunit.RecordingUnitResourceCounts());
        when(recordingUnitResponseMapper.convert(ruDto)).thenReturn(ruResource);

        RecordingUnitResource data = service.buildMobileDetail("1026", personDto, SCOPE, null, "fr");

        assertThat(data.getCount().getDocuments()).isNull();
        verify(documentService, never()).countLinkedTo(any(), anyLong());
    }

    @Test
    void buildFindMobilierForm_carriesTheFindsDocumentCount() {
        SpecimenDTO spec = new SpecimenDTO();
        spec.setId(1L);
        spec.setType(new ConceptDTO());
        FindResource expected = new FindResource();
        when(specimenService.findAccessibleByKey("1", SCOPE)).thenReturn(Optional.of(spec));
        when(findOpenApiMapper.toResource(spec)).thenReturn(expected);
        when(documentService.countLinkedTo(fr.siamois.domain.services.document.DocumentLinkKind.FIND, 1L)).thenReturn(2L);

        FindResource data = service.buildFindMobilierForm("1", personDto, SCOPE, "fr");

        assertThat(data.getCount().getDocuments()).isEqualTo(2L);
    }

    @Test
    void buildFindMobilierForm_withoutOrganization_returnsResourceWithEmptyAnswers() {
        SpecimenDTO spec = new SpecimenDTO();
        spec.setId(1L);
        spec.setType(new ConceptDTO());
        FindResource expected = new FindResource();
        when(specimenService.findAccessibleByKey("1", SCOPE)).thenReturn(Optional.of(spec));
        when(findOpenApiMapper.toResource(spec)).thenReturn(expected);

        FindResource data = service.buildFindMobilierForm("1", personDto, SCOPE, "fr");

        assertThat(data).isSameAs(expected);
        assertThat(data.getAnswers()).isEmpty();
    }

    @Test
    void buildFindMobilierForm_withoutType_stillUsesSpecimenSystemForm() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(10L);
        SpecimenDTO spec = new SpecimenDTO();
        spec.setId(1L);
        spec.setCreatedByInstitution(inst);
        FindResource expected = new FindResource();

        CustomFieldText textField = new CustomFieldText();
        textField.setId(91L);
        textField.setLabel("Note");
        textField.setIsSystemField(false);
        FormUiDto formUiDto = formUiDtoWithOneField(textField);
        CustomFormResponseViewModel responseVm = new CustomFormResponseViewModel();
        responseVm.setAnswers(Map.of(textField, new CustomFieldAnswerTextViewModel()));

        when(specimenService.findAccessibleByKey("1", SCOPE)).thenReturn(Optional.of(spec));
        when(findOpenApiMapper.toResource(spec)).thenReturn(expected);
        when(effectiveFormResolver.resolveEffectiveForm(any(), eq(ConfigurableTable.MOBILIER), any()))
                .thenReturn(formUiDto);
        when(formService.initOrReuseResponse(isNull(), same(spec), any(FieldSource.class), eq(true))).thenReturn(responseVm);
        when(formService.readAnswerValueForApi(any())).thenReturn(null);

        FindResource data = service.buildFindMobilierForm("1", personDto, SCOPE, "fr");

        assertThat(data).isSameAs(expected);
        assertThat(data.getAnswers()).containsKey("91");
    }

    @Test
    void createRecordingUnit_projectWithoutOrganization_throws400() {
        ActionUnitDTO au = new ActionUnitDTO();
        au.setId(5L);
        when(actionUnitService.findAccessibleProjectByKey("5", SCOPE))
                .thenReturn(new AccessibleProjectForApi(au, 0, 0));

        RecordingUnitCreateRequest request = new RecordingUnitCreateRequest();
        request.setProjectId("5");
        request.setTypeId("42");

        assertThatThrownBy(() -> service.createRecordingUnit(request, personDto, SCOPE, "fr"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
    }

    @Test
    void patchRecordingUnit_nullCurrentRevision_treatsAsZero() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(10L);
        ruDto.setCreatedByInstitution(inst);
        ruDto.setType(new ConceptDTO());
        when(ruEntity.getSyncRevision()).thenReturn(null);

        when(recordingUnitService.findAccessibleRecordingUnitWithEntity(eq("1026"), eq(SCOPE), isNull()))
                .thenReturn(new RecordingUnitService.AccessibleRecordingUnit(ruEntity, ruDto));
        when(recordingUnitResponseMapper.convert(ruDto)).thenReturn(ruResource);
        when(profilePermissionService.hasRecordingUnitWritePermission(any(), same(ruDto))).thenReturn(true);

        RecordingUnitPatchRequest request = new RecordingUnitPatchRequest();
        request.setExpectedRevision(0L);

        RecordingUnitResource data = service.patchRecordingUnit("1026", request, personDto, SCOPE, "fr");

        assertThat(data.getId()).isEqualTo("1026");
    }

    @Test
    void createRecordingUnit_missingTypeConceptId_throws400() {
        RecordingUnitCreateRequest request = new RecordingUnitCreateRequest();
        request.setProjectId("proj");

        assertThatThrownBy(() -> service.createRecordingUnit(request, personDto, SCOPE, "fr"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
    }

    @Test
    void createRecordingUnit_withoutWritePermission_throws403() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(10L);
        ActionUnitDTO au = new ActionUnitDTO();
        au.setId(5L);
        au.setCreatedByInstitution(inst);
        when(actionUnitService.findAccessibleProjectByKey("5", SCOPE))
                .thenReturn(new AccessibleProjectForApi(au, 0, 0));
        when(profilePermissionService.hasProjectPermission(any(UserInfo.class), eq(au.getId()),
                eq(PermissionConstants.INSTANCE_EDIT_RECORDING_UNITS), eq(PermissionConstants.ORGANIZATION_EDIT_RECORDING_UNITS),
                eq(PermissionConstants.PROJECT_EDIT_RECORDING_UNITS))).thenReturn(false);

        RecordingUnitCreateRequest request = new RecordingUnitCreateRequest();
        request.setProjectId("5");
        request.setTypeId("42");

        assertThatThrownBy(() -> service.createRecordingUnit(request, personDto, SCOPE, "fr"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN));
    }

    @Test
    void createRecordingUnit_unknownType_throws404() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(10L);
        ActionUnitDTO au = new ActionUnitDTO();
        au.setId(5L);
        au.setCreatedByInstitution(inst);
        when(actionUnitService.findAccessibleProjectByKey("5", SCOPE))
                .thenReturn(new AccessibleProjectForApi(au, 0, 0));
        when(profilePermissionService.hasProjectPermission(any(UserInfo.class), eq(au.getId()),
                eq(PermissionConstants.INSTANCE_EDIT_RECORDING_UNITS), eq(PermissionConstants.ORGANIZATION_EDIT_RECORDING_UNITS),
                eq(PermissionConstants.PROJECT_EDIT_RECORDING_UNITS))).thenReturn(true);
        when(conceptRepository.findById(99L)).thenReturn(Optional.empty());

        RecordingUnitCreateRequest request = new RecordingUnitCreateRequest();
        request.setProjectId("5");
        request.setTypeId("99");

        assertThatThrownBy(() -> service.createRecordingUnit(request, personDto, SCOPE, "fr"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    /** Stubs everything a successful creation in project 5 goes through; the saved UE is 3000. */
    private CustomFieldAnswerIntegerViewModel stubSuccessfulCreation() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(10L);
        ActionUnitDTO au = new ActionUnitDTO();
        au.setId(5L);
        au.setCreatedByInstitution(inst);
        when(actionUnitService.findAccessibleProjectByKey("5", SCOPE))
                .thenReturn(new AccessibleProjectForApi(au, 0, 0));
        when(profilePermissionService.hasProjectPermission(any(UserInfo.class), eq(au.getId()),
                eq(PermissionConstants.INSTANCE_EDIT_RECORDING_UNITS), eq(PermissionConstants.ORGANIZATION_EDIT_RECORDING_UNITS),
                eq(PermissionConstants.PROJECT_EDIT_RECORDING_UNITS))).thenReturn(true);

        Concept typeConcept = new Concept();
        typeConcept.setId(42L);
        ConceptDTO typeDto = new ConceptDTO();
        typeDto.setId(42L);
        when(conceptRepository.findById(42L)).thenReturn(Optional.of(typeConcept));
        when(conceptMapper.convert(typeConcept)).thenReturn(typeDto);


        // Lenient: what happens once the UE is saved is not reached by a creation rejected before (a phase
        // of another project…).
        CustomFieldInteger intField = mock(CustomFieldInteger.class, withSettings().strictness(org.mockito.quality.Strictness.LENIENT));
        when(intField.getId()).thenReturn(8L);
        when(intField.getLabel()).thenReturn("n");
        when(intField.getHint()).thenReturn(null);
        when(intField.getValueBinding()).thenReturn(null);
        when(intField.getIsSystemField()).thenReturn(false);
        FormUiDto formUiDto = formUiDtoWithOneField(intField);
        lenient().when(effectiveFormResolver.resolveEffectiveForm(any(), any(), any())).thenReturn(formUiDto);

        CustomFieldAnswerIntegerViewModel answerVm = new CustomFieldAnswerIntegerViewModel();
        CustomFormResponseViewModel responseVm = new CustomFormResponseViewModel();
        Map<CustomField, fr.siamois.ui.viewmodel.fieldanswer.CustomFieldAnswerViewModel> answers = new HashMap<>();
        answers.put(intField, answerVm);
        responseVm.setAnswers(answers);
        lenient().when(formService.initOrReuseResponse(isNull(), any(RecordingUnitDTO.class), any(FieldSource.class), eq(true)))
                .thenReturn(responseVm);

        RecordingUnitDTO saved = new RecordingUnitDTO();
        saved.setId(3000L);
        saved.setActionUnit(new ActionUnitSummaryDTO(au));
        lenient().when(recordingUnitService.save(any(RecordingUnitDTO.class))).thenReturn(saved);
        lenient().when(recordingUnitService.generateFullIdentifier(any(ActionUnitSummaryDTO.class), any())).thenReturn("RU-3000");
        lenient().when(recordingUnitService.fullIdentifierAlreadyExistInAction(saved)).thenReturn(false);

        ruDto.setCreatedByInstitution(inst);
        ruDto.setType(typeDto);
        // The detail read after the creation — not reached when the creation is rejected.
        lenient().when(recordingUnitService.findAccessibleRecordingUnitWithEntity(eq("3000"), eq(SCOPE), isNull()))
                .thenReturn(new RecordingUnitService.AccessibleRecordingUnit(ruEntity, ruDto));
        lenient().when(recordingUnitResponseMapper.convert(ruDto)).thenReturn(ruResource);
        lenient().when(formService.readAnswerValueForApi(any())).thenReturn(null);
        return answerVm;
    }

    @Test
    void suggestFullIdentifier_leavesTheSpatialUnitEmpty_asTheCreationDoes() {
        RecordingUnitDTO unit = new RecordingUnitDTO();
        ActionUnitSummaryDTO project = new ActionUnitSummaryDTO();
        project.setId(5L);
        unit.setActionUnit(project);
        when(recordingUnitService.suggestFullIdentifier(project, unit)).thenReturn("PROJ-UE1");

        assertThat(service.suggestFullIdentifier(unit, null, SCOPE)).isEqualTo("PROJ-UE1");
        assertThat(unit.getSpatialUnit()).isNull();
    }

    @Test
    void suggestFullIdentifier_withParent_setsItOnTheUnsavedUnit_withoutLinkingAnything() {
        RecordingUnitDTO unit = new RecordingUnitDTO();
        ActionUnitSummaryDTO project = new ActionUnitSummaryDTO();
        project.setId(5L);
        unit.setActionUnit(project);
        accessibleUnitInProject(12L, 5L);
        when(recordingUnitService.suggestFullIdentifier(project, unit)).thenReturn("PROJ-UE4-1");

        assertThat(service.suggestFullIdentifier(unit, 12L, SCOPE)).isEqualTo("PROJ-UE4-1");
        assertThat(unit.getParents()).singleElement().satisfies(parent -> {
            assertThat(parent.getId()).isEqualTo(12L);
            assertThat(parent.getIdentifier()).isEqualTo("4");
            assertThat(parent.getFullIdentifier()).isEqualTo("PROJ-UE4");
        });
        verify(recordingUnitService, never()).addHierarchyChild(anyLong(), anyLong());
        verify(recordingUnitService, never()).save(any(RecordingUnitDTO.class));
    }

    @Test
    void suggestFullIdentifier_withAParentOfAnotherProject_throws400() {
        RecordingUnitDTO unit = new RecordingUnitDTO();
        ActionUnitSummaryDTO project = new ActionUnitSummaryDTO();
        project.setId(5L);
        unit.setActionUnit(project);
        accessibleUnitInProject(12L, 6L);

        assertThatThrownBy(() -> service.suggestFullIdentifier(unit, 12L, SCOPE))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
    }

    private RecordingUnitCreateRequest creationRequest() {
        RecordingUnitCreateRequest request = new RecordingUnitCreateRequest();
        request.setProjectId("5");
        request.setTypeId("42");
        request.setAnswers(Map.of("8", new AnswerInput(12, null)));
        return request;
    }

    @Test
    void createRecordingUnit_success_persistsAndReturnsDetail() {
        CustomFieldAnswerIntegerViewModel answerVm = stubSuccessfulCreation();
        RecordingUnitCreateRequest request = creationRequest();

        RecordingUnitResource data = service.createRecordingUnit(request, personDto, SCOPE, "fr");

        assertThat(data.getId()).isEqualTo("1026");
        verify(formService).applyTypedValueToAnswer(same(answerVm), eq(12));
        verify(recordingUnitService, times(2)).save(any(RecordingUnitDTO.class));
    }

    /** An accessible recording unit {@code id} of project {@code projectId}, as the parent lookup returns it. */
    private RecordingUnitDTO accessibleUnitInProject(long id, Long projectId) {
        RecordingUnitDTO unit = new RecordingUnitDTO();
        unit.setId(id);
        unit.setIdentifier("4");
        unit.setFullIdentifier("PROJ-UE4");
        ActionUnitSummaryDTO project = new ActionUnitSummaryDTO();
        project.setId(projectId);
        unit.setActionUnit(project);
        when(recordingUnitService.requireAccessibleRecordingUnitByPrimaryKey(id, SCOPE)).thenReturn(unit);
        return unit;
    }

    @Test
    void createRecordingUnit_withParent_savesItWithTheParent_beforeGeneratingItsIdentifier() {
        stubSuccessfulCreation();
        accessibleUnitInProject(12L, 5L);
        RecordingUnitCreateRequest request = creationRequest();
        request.setParentRecordingUnitId(12L);
        ArgumentCaptor<RecordingUnitDTO> firstSave = ArgumentCaptor.forClass(RecordingUnitDTO.class);

        service.createRecordingUnit(request, personDto, SCOPE, "fr");

        InOrder order = inOrder(recordingUnitService);
        order.verify(recordingUnitService).save(firstSave.capture());
        order.verify(recordingUnitService).generateFullIdentifier(any(ActionUnitSummaryDTO.class), any());
        assertThat(firstSave.getAllValues().get(0).getParents())
                .extracting(RecordingUnitSummaryDTO::getId).containsExactly(12L);
        verify(recordingUnitService, never()).addHierarchyChild(anyLong(), anyLong());
    }

    @Test
    void createRecordingUnit_withAParentOfAnotherProject_throws400_beforeAnythingIsWritten() {
        stubSuccessfulCreation();
        accessibleUnitInProject(12L, 6L);
        RecordingUnitCreateRequest request = creationRequest();
        request.setParentRecordingUnitId(12L);

        assertThatThrownBy(() -> service.createRecordingUnit(request, personDto, SCOPE, "fr"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
        verify(recordingUnitService, never()).save(any(RecordingUnitDTO.class));
    }

    @Test
    void createRecordingUnit_withChild_linksTheNewUnitAsItsParent() {
        stubSuccessfulCreation();
        RecordingUnitCreateRequest request = creationRequest();
        request.setChildRecordingUnitId(13L);

        service.createRecordingUnit(request, personDto, SCOPE, "fr");

        verify(recordingUnitService).addHierarchyChild(3000L, 13L);
    }

    private PhaseDTO phaseInProject(long phaseId, Long projectId) {
        PhaseDTO phase = new PhaseDTO();
        phase.setId(phaseId);
        ActionUnitSummaryDTO project = new ActionUnitSummaryDTO();
        project.setId(projectId);
        phase.setActionUnit(project);
        return phase;
    }

    @Test
    void createRecordingUnit_withPhase_attachesItToTheUnitBeforeItIsSaved() {
        stubSuccessfulCreation();
        PhaseDTO phase = phaseInProject(21L, 5L);
        when(phaseService.findById(21L)).thenReturn(phase);
        RecordingUnitCreateRequest request = creationRequest();
        request.setPhaseId(21L);

        service.createRecordingUnit(request, personDto, SCOPE, "fr");

        ArgumentCaptor<RecordingUnitDTO> firstSave = ArgumentCaptor.forClass(RecordingUnitDTO.class);
        verify(recordingUnitService, times(2)).save(firstSave.capture());
        assertThat(firstSave.getAllValues().get(0).getPhases()).containsExactly(phase);
    }

    @Test
    void createRecordingUnit_withoutPhase_leavesThePhasesAlone() {
        stubSuccessfulCreation();

        service.createRecordingUnit(creationRequest(), personDto, SCOPE, "fr");

        ArgumentCaptor<RecordingUnitDTO> firstSave = ArgumentCaptor.forClass(RecordingUnitDTO.class);
        verify(recordingUnitService, times(2)).save(firstSave.capture());
        assertThat(firstSave.getAllValues().get(0).getPhases()).isNull();
        verifyNoInteractions(phaseService);
    }

    @Test
    void createRecordingUnit_unknownPhase_throws404_andNothingIsSaved() {
        stubSuccessfulCreation();
        when(phaseService.findById(21L)).thenReturn(null);
        RecordingUnitCreateRequest request = creationRequest();
        request.setPhaseId(21L);

        assertThatThrownBy(() -> service.createRecordingUnit(request, personDto, SCOPE, "fr"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
        verify(recordingUnitService, never()).save(any(RecordingUnitDTO.class));
    }

    @Test
    void createRecordingUnit_phaseOfAnotherProject_throws400_andNothingIsSaved() {
        stubSuccessfulCreation();
        when(phaseService.findById(21L)).thenReturn(phaseInProject(21L, 6L));
        RecordingUnitCreateRequest request = creationRequest();
        request.setPhaseId(21L);

        assertThatThrownBy(() -> service.createRecordingUnit(request, personDto, SCOPE, "fr"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
        verify(recordingUnitService, never()).save(any(RecordingUnitDTO.class));
    }

    @Test
    void createRecordingUnit_phaseWithoutProject_throws400() {
        stubSuccessfulCreation();
        PhaseDTO orphan = new PhaseDTO();
        orphan.setId(21L);
        when(phaseService.findById(21L)).thenReturn(orphan);
        RecordingUnitCreateRequest request = creationRequest();
        request.setPhaseId(21L);

        assertThatThrownBy(() -> service.createRecordingUnit(request, personDto, SCOPE, "fr"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
    }

    @Test
    void createRecordingUnit_rejectedLink_isAConflict_soTheCreationRollsBack() {
        stubSuccessfulCreation();
        RecordingUnitCreateRequest request = creationRequest();
        request.setChildRecordingUnitId(13L);
        doThrow(new IllegalStateException("cycle")).when(recordingUnitService).addHierarchyChild(3000L, 13L);

        assertThatThrownBy(() -> service.createRecordingUnit(request, personDto, SCOPE, "fr"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
    }

    @Test
    void duplicateRecordingUnit_withoutWritePermission_throws403() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(10L);
        ruDto.setCreatedByInstitution(inst);
        when(recordingUnitService.findAccessibleRecordingUnitWithEntity(eq("1026"), eq(SCOPE), isNull()))
                .thenReturn(new RecordingUnitService.AccessibleRecordingUnit(ruEntity, ruDto));
        when(profilePermissionService.hasRecordingUnitWritePermission(any(), same(ruDto))).thenReturn(false);

        assertThatThrownBy(() -> service.duplicateRecordingUnit("1026", personDto, SCOPE, "fr"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN));
        verify(recordingUnitService, never()).save(any(RecordingUnitDTO.class));
    }

    @Test
    void duplicateRecordingUnit_copiesWithoutParents_regeneratesIdentifier_andReturnsTheCopy() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(10L);
        ActionUnitDTO au = new ActionUnitDTO();
        au.setId(5L);
        au.setCreatedByInstitution(inst);

        RecordingUnitDTO source = new RecordingUnitDTO();
        source.setId(1026L);
        source.setCreatedByInstitution(inst);
        source.setActionUnit(new ActionUnitSummaryDTO(au));
        source.setDescription("Remblai");
        when(recordingUnitService.findAccessibleRecordingUnitWithEntity(eq("1026"), eq(SCOPE), isNull()))
                .thenReturn(new RecordingUnitService.AccessibleRecordingUnit(ruEntity, source));
        when(profilePermissionService.hasRecordingUnitWritePermission(any(), any(RecordingUnitDTO.class))).thenReturn(true);

        RecordingUnitDTO saved = new RecordingUnitDTO();
        saved.setId(3000L);
        saved.setActionUnit(new ActionUnitSummaryDTO(au));
        ArgumentCaptor<RecordingUnitDTO> firstSave = ArgumentCaptor.forClass(RecordingUnitDTO.class);
        when(recordingUnitService.save(firstSave.capture())).thenReturn(saved);
        when(recordingUnitService.generateFullIdentifier(any(ActionUnitSummaryDTO.class), any())).thenReturn("RU-3000");
        when(recordingUnitService.fullIdentifierAlreadyExistInAction(saved)).thenReturn(false);

        // The copy's own detail, resolved the same way GET /recording-units/{id} does.
        ruDto.setCreatedByInstitution(inst);
        when(recordingUnitService.findAccessibleRecordingUnitWithEntity(eq("3000"), eq(SCOPE), isNull()))
                .thenReturn(new RecordingUnitService.AccessibleRecordingUnit(ruEntity, ruDto));
        when(recordingUnitResponseMapper.convert(ruDto)).thenReturn(ruResource);
        when(effectiveFormResolver.resolveEffectiveForm(any(), any(), any()))
                .thenReturn(formUiDtoWithOneField(mock(CustomFieldInteger.class)));

        RecordingUnitResource data = service.duplicateRecordingUnit("1026", personDto, SCOPE, "fr");

        assertThat(data).isSameAs(ruResource);
        RecordingUnitDTO copy = firstSave.getAllValues().get(0);
        assertThat(copy).isNotSameAs(source);
        assertThat(copy.getId()).isNull();
        assertThat(copy.getDescription()).isEqualTo("Remblai");
        assertThat(copy.getParents()).isEmpty();
        assertThat(copy.getAuthor()).isSameAs(personDto);
        assertThat(copy.getCreatedBy()).isSameAs(personDto);
        assertThat(saved.getFullIdentifier()).isEqualTo("RU-3000");
        verify(recordingUnitService, times(2)).save(any(RecordingUnitDTO.class));
    }

    @Test
    void createRecordingUnit_duplicateGeneratedIdentifier_throwsConflict() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(10L);
        ActionUnitDTO au = new ActionUnitDTO();
        au.setId(5L);
        au.setCreatedByInstitution(inst);
        when(actionUnitService.findAccessibleProjectByKey("5", SCOPE))
                .thenReturn(new AccessibleProjectForApi(au, 0, 0));
        when(profilePermissionService.hasProjectPermission(any(UserInfo.class), eq(au.getId()),
                eq(PermissionConstants.INSTANCE_EDIT_RECORDING_UNITS), eq(PermissionConstants.ORGANIZATION_EDIT_RECORDING_UNITS),
                eq(PermissionConstants.PROJECT_EDIT_RECORDING_UNITS))).thenReturn(true);

        Concept typeConcept = new Concept();
        typeConcept.setId(42L);
        ConceptDTO typeDto = new ConceptDTO();
        typeDto.setId(42L);
        when(conceptRepository.findById(42L)).thenReturn(Optional.of(typeConcept));
        when(conceptMapper.convert(typeConcept)).thenReturn(typeDto);

        when(effectiveFormResolver.resolveEffectiveForm(any(), any(), any())).thenReturn(new FormUiDto());
        CustomFormResponseViewModel responseVm = new CustomFormResponseViewModel();
        responseVm.setAnswers(Map.of());
        // not reached without answers: applying an empty answer map is a no-op
        lenient().when(formService.initOrReuseResponse(isNull(), any(RecordingUnitDTO.class), any(FieldSource.class), eq(true)))
                .thenReturn(responseVm);

        RecordingUnitDTO saved = new RecordingUnitDTO();
        saved.setId(3001L);
        ActionUnitSummaryDTO savedActionUnit = new ActionUnitSummaryDTO(au);
        saved.setActionUnit(savedActionUnit);
        when(recordingUnitService.save(any(RecordingUnitDTO.class))).thenReturn(saved);
        when(recordingUnitService.generateFullIdentifier(any(ActionUnitSummaryDTO.class), any())).thenReturn("RU-3001");
        when(recordingUnitService.fullIdentifierAlreadyExistInAction(saved)).thenReturn(true);

        RecordingUnitCreateRequest request = new RecordingUnitCreateRequest();
        request.setProjectId("5");
        request.setTypeId("42");

        assertThatThrownBy(() -> service.createRecordingUnit(request, personDto, SCOPE, "fr"))
                .isInstanceOf(IdentifierConflictException.class);

        verify(recordingUnitService, times(1)).save(any(RecordingUnitDTO.class));
        verify(recordingUnitService).fullIdentifierAlreadyExistInAction(saved);
        verify(recordingUnitService, never()).findAccessibleRecordingUnitWithEntity(any(), any(), any());
    }

    @Test
    void createRecordingUnit_saveFailure_throws500() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(10L);
        ActionUnitDTO au = new ActionUnitDTO();
        au.setId(5L);
        au.setCreatedByInstitution(inst);
        when(actionUnitService.findAccessibleProjectByKey("5", SCOPE))
                .thenReturn(new AccessibleProjectForApi(au, 0, 0));
        when(profilePermissionService.hasProjectPermission(any(UserInfo.class), eq(au.getId()),
                eq(PermissionConstants.INSTANCE_EDIT_RECORDING_UNITS), eq(PermissionConstants.ORGANIZATION_EDIT_RECORDING_UNITS),
                eq(PermissionConstants.PROJECT_EDIT_RECORDING_UNITS))).thenReturn(true);
        Concept typeConcept = new Concept();
        typeConcept.setId(42L);
        ConceptDTO typeDto = new ConceptDTO();
        when(conceptRepository.findById(42L)).thenReturn(Optional.of(typeConcept));
        when(conceptMapper.convert(typeConcept)).thenReturn(typeDto);
        when(effectiveFormResolver.resolveEffectiveForm(any(), any(), any())).thenReturn(new FormUiDto());
        CustomFormResponseViewModel responseVm = new CustomFormResponseViewModel();
        responseVm.setAnswers(Map.of());
        // not reached without answers: applying an empty answer map is a no-op
        lenient().when(formService.initOrReuseResponse(isNull(), any(), any(), eq(true))).thenReturn(responseVm);
        when(recordingUnitService.save(any(RecordingUnitDTO.class)))
                .thenThrow(new FailedRecordingUnitSaveException("fail"));

        RecordingUnitCreateRequest request = new RecordingUnitCreateRequest();
        request.setProjectId("5");
        request.setTypeId("42");

        assertThatThrownBy(() -> service.createRecordingUnit(request, personDto, SCOPE, "fr"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR));
    }

    @Test
    void createRecordingUnit_customIdentifier_isUsedAsIs_andGenerationIsSkipped() {
        stubSuccessfulCreation();
        RecordingUnitCreateRequest request = creationRequest();
        request.setIdentifier("INST-PROJ-UE42");

        RecordingUnitResource data = service.createRecordingUnit(request, personDto, SCOPE, "fr");

        assertThat(data.getId()).isEqualTo("1026");
        ArgumentCaptor<RecordingUnitDTO> saves = ArgumentCaptor.forClass(RecordingUnitDTO.class);
        verify(recordingUnitService, times(2)).save(saves.capture());
        // The chosen identifier is set on the saved unit before the second save...
        assertThat(saves.getAllValues().get(1).getFullIdentifier()).isEqualTo("INST-PROJ-UE42");
        // ...its uniqueness is checked...
        verify(recordingUnitService).fullIdentifierAlreadyExistInAction(saves.getAllValues().get(1));
        // ...and the server's own generation is not even attempted.
        verify(recordingUnitService, never()).generateFullIdentifier(any(ActionUnitSummaryDTO.class), any(RecordingUnitDTO.class));
    }

    @Test
    void createRecordingUnit_customIdentifierAlreadyTaken_throwsConflict() {
        stubSuccessfulCreation();
        RecordingUnitCreateRequest request = creationRequest();
        request.setIdentifier("RU-3000");
        when(recordingUnitService.fullIdentifierAlreadyExistInAction(any(RecordingUnitDTO.class))).thenReturn(true);

        assertThatThrownBy(() -> service.createRecordingUnit(request, personDto, SCOPE, "fr"))
                .isInstanceOf(IdentifierConflictException.class);

        // The unit was saved once (the identifier is set only once it exists); the conflict rolls the rest back.
        verify(recordingUnitService, times(1)).save(any(RecordingUnitDTO.class));
        verify(recordingUnitService, never()).generateFullIdentifier(any(ActionUnitSummaryDTO.class), any(RecordingUnitDTO.class));
    }

    @Test
    void createRecordingUnit_blankIdentifier_fallsBackToGeneration() {
        stubSuccessfulCreation();
        RecordingUnitCreateRequest request = creationRequest();
        request.setIdentifier("   ");

        service.createRecordingUnit(request, personDto, SCOPE, "fr");

        verify(recordingUnitService).generateFullIdentifier(any(ActionUnitSummaryDTO.class), any());
        ArgumentCaptor<RecordingUnitDTO> saves = ArgumentCaptor.forClass(RecordingUnitDTO.class);
        verify(recordingUnitService, times(2)).save(saves.capture());
        assertThat(saves.getAllValues().get(1).getFullIdentifier()).isEqualTo("RU-3000");
    }

    @Test
    void patchRecordingUnit_withoutOrganization_throws400() {
        ruDto.setCreatedByInstitution(null);
        when(recordingUnitService.findAccessibleRecordingUnitWithEntity(eq("1026"), eq(SCOPE), isNull()))
                .thenReturn(new RecordingUnitService.AccessibleRecordingUnit(ruEntity, ruDto));

        var patchRequest = new RecordingUnitPatchRequest();
        assertThatThrownBy(() -> service.patchRecordingUnit("1026", patchRequest, personDto, SCOPE, "fr"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
    }

    @Test
    void patchRecordingUnit_withFieldAnswers_persistsAndReturnsDetail() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(10L);
        ruDto.setCreatedByInstitution(inst);
        ConceptDTO type = new ConceptDTO();
        type.setId(3L);
        ruDto.setType(type);


        CustomFieldText textField = mock(CustomFieldText.class);
        when(textField.getId()).thenReturn(15L);
        when(textField.getLabel()).thenReturn("desc");
        when(textField.getHint()).thenReturn(null);
        when(textField.getValueBinding()).thenReturn("description");
        when(textField.getIsSystemField()).thenReturn(false);
        FormUiDto formUiDto = formUiDtoWithOneField(textField);

        CustomFieldAnswerTextViewModel answerVm = new CustomFieldAnswerTextViewModel();
        CustomFormResponseViewModel responseVm = new CustomFormResponseViewModel();
        Map<CustomField, fr.siamois.ui.viewmodel.fieldanswer.CustomFieldAnswerViewModel> answers = new HashMap<>();
        answers.put(textField, answerVm);
        responseVm.setAnswers(answers);

        when(recordingUnitService.findAccessibleRecordingUnitWithEntity(eq("1026"), eq(SCOPE), isNull()))
                .thenReturn(new RecordingUnitService.AccessibleRecordingUnit(ruEntity, ruDto));
        when(profilePermissionService.hasRecordingUnitWritePermission(any(), same(ruDto))).thenReturn(true);
        when(effectiveFormResolver.resolveEffectiveForm(any(), any(), any())).thenReturn(formUiDto);
        when(formService.initOrReuseResponse(isNull(), same(ruDto), any(FieldSource.class), eq(true))).thenReturn(responseVm);
        when(recordingUnitService.save(same(ruDto), anyMap())).thenReturn(ruDto);
        when(recordingUnitResponseMapper.convert(ruDto)).thenReturn(ruResource);
        when(formService.readAnswerValueForApi(same(answerVm))).thenReturn("patched");

        RecordingUnitPatchRequest request = new RecordingUnitPatchRequest();
        request.setAnswers(Map.of("15", new AnswerInput("patched", null), "bad-key", new AnswerInput("ignored", null)));

        RecordingUnitResource data = service.patchRecordingUnit("1026", request, personDto, SCOPE, "fr");

        assertThat(data.getId()).isEqualTo("1026");
        verify(formService).applyTypedValueToAnswer(same(answerVm), eq("patched"));
        verify(recordingUnitService).save(same(ruDto), anyMap());
    }

    @Test
    void patchRecordingUnit_coercesDateTimeAndConceptAnswers() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(10L);
        ruDto.setCreatedByInstitution(inst);
        ConceptDTO type = new ConceptDTO();
        type.setId(3L);
        ruDto.setType(type);


        CustomFieldDateTime dateField = mock(CustomFieldDateTime.class);
        when(dateField.getId()).thenReturn(21L);
        when(dateField.getLabel()).thenReturn("date");
        when(dateField.getHint()).thenReturn(null);
        when(dateField.getValueBinding()).thenReturn(null);
        when(dateField.getIsSystemField()).thenReturn(false);

        CustomFieldSelectOneFromFieldCode conceptField = mock(CustomFieldSelectOneFromFieldCode.class);
        when(conceptField.getId()).thenReturn(22L);
        when(conceptField.getLabel()).thenReturn("concept");
        when(conceptField.getHint()).thenReturn(null);
        when(conceptField.getValueBinding()).thenReturn(null);
        when(conceptField.getIsSystemField()).thenReturn(false);

        FormUiDto formUiDto = new FormUiDto();
        CustomColUiDto col1 = new CustomColUiDto();
        col1.setField(dateField);
        CustomColUiDto col2 = new CustomColUiDto();
        col2.setField(conceptField);
        CustomRowUiDto row = new CustomRowUiDto();
        row.setColumns(List.of(col1, col2));
        CustomFormPanelUiDto panel = new CustomFormPanelUiDto();
        panel.setRows(List.of(row));
        formUiDto.setLayout(List.of(panel));

        CustomFieldAnswerDateTimeViewModel dateVm = new CustomFieldAnswerDateTimeViewModel();
        CustomFieldAnswerSelectOneFromFieldCodeViewModel conceptVm = new CustomFieldAnswerSelectOneFromFieldCodeViewModel();
        CustomFormResponseViewModel responseVm = new CustomFormResponseViewModel();
        Map<CustomField, fr.siamois.ui.viewmodel.fieldanswer.CustomFieldAnswerViewModel> answers = new HashMap<>();
        answers.put(dateField, dateVm);
        answers.put(conceptField, conceptVm);
        responseVm.setAnswers(answers);

        OffsetDateTime parsed = OffsetDateTime.parse("2025-05-19T10:00:00Z");
        Concept concept = new Concept();
        concept.setId(99L);
        ConceptDTO conceptDto = new ConceptDTO();
        conceptDto.setId(99L);

        when(recordingUnitService.findAccessibleRecordingUnitWithEntity(any(), any(), any()))
                .thenReturn(new RecordingUnitService.AccessibleRecordingUnit(ruEntity, ruDto));
        when(profilePermissionService.hasRecordingUnitWritePermission(any(), same(ruDto))).thenReturn(true);
        when(effectiveFormResolver.resolveEffectiveForm(any(), any(), any())).thenReturn(formUiDto);
        when(formService.initOrReuseResponse(isNull(), same(ruDto), any(FieldSource.class), eq(true))).thenReturn(responseVm);
        when(conceptRepository.findById(99L)).thenReturn(Optional.of(concept));
        when(conceptMapper.convert(concept)).thenReturn(conceptDto);
        when(recordingUnitService.save(same(ruDto), anyMap())).thenReturn(ruDto);
        when(recordingUnitResponseMapper.convert(ruDto)).thenReturn(ruResource);
        when(formService.readAnswerValueForApi(any())).thenReturn(null);

        RecordingUnitPatchRequest request = new RecordingUnitPatchRequest();
        request.setAnswers(Map.of(
                "21", new AnswerInput("2025-05-19T10:00:00Z", null),
                "22", new AnswerInput(Map.of("id", 99), null)));

        service.patchRecordingUnit("1026", request, personDto, SCOPE, "fr");

        verify(formService).applyTypedValueToAnswer(same(dateVm), eq(parsed));
        verify(formService).applyTypedValueToAnswer(same(conceptVm), eq(conceptDto));
    }

    @Test
    void patchRecordingUnit_unknownConcept_throws400() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(10L);
        ruDto.setCreatedByInstitution(inst);
        ConceptDTO type = new ConceptDTO();
        ruDto.setType(type);

        CustomFieldSelectOneFromFieldCode conceptField = mock(CustomFieldSelectOneFromFieldCode.class);
        when(conceptField.getId()).thenReturn(22L);

        CustomFieldAnswerSelectOneFromFieldCodeViewModel conceptVm = new CustomFieldAnswerSelectOneFromFieldCodeViewModel();
        CustomFormResponseViewModel responseVm = new CustomFormResponseViewModel();
        responseVm.setAnswers(Map.of(conceptField, conceptVm));

        when(recordingUnitService.findAccessibleRecordingUnitWithEntity(any(), any(), any()))
                .thenReturn(new RecordingUnitService.AccessibleRecordingUnit(ruEntity, ruDto));
        when(profilePermissionService.hasRecordingUnitWritePermission(any(), same(ruDto))).thenReturn(true);
        when(effectiveFormResolver.resolveEffectiveForm(any(), any(), any())).thenReturn(formUiDtoWithOneField(conceptField));
        when(formService.initOrReuseResponse(isNull(), any(), any(FieldSource.class), eq(true))).thenReturn(responseVm);
        when(conceptRepository.findById(404L)).thenReturn(Optional.empty());

        RecordingUnitPatchRequest request = new RecordingUnitPatchRequest();
        request.setAnswers(Map.of("22", new AnswerInput(404L, null)));

        assertThatThrownBy(() -> service.patchRecordingUnit("1026", request, personDto, SCOPE, "fr"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
    }

    @Test
    void patchRecordingUnit_saveFailure_throws500() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(10L);
        ruDto.setCreatedByInstitution(inst);
        ruDto.setType(new ConceptDTO());
        CustomFieldText textField = mock(CustomFieldText.class);
        when(textField.getId()).thenReturn(1L);
        CustomFieldAnswerTextViewModel answerVm = new CustomFieldAnswerTextViewModel();
        CustomFormResponseViewModel responseVm = new CustomFormResponseViewModel();
        responseVm.setAnswers(Map.of(textField, answerVm));

        when(recordingUnitService.findAccessibleRecordingUnitWithEntity(any(), any(), any()))
                .thenReturn(new RecordingUnitService.AccessibleRecordingUnit(ruEntity, ruDto));
        when(profilePermissionService.hasRecordingUnitWritePermission(any(), same(ruDto))).thenReturn(true);
        when(effectiveFormResolver.resolveEffectiveForm(any(), any(), any())).thenReturn(formUiDtoWithOneField(textField));
        when(formService.initOrReuseResponse(isNull(), any(), any(FieldSource.class), eq(true))).thenReturn(responseVm);
        when(recordingUnitService.save(any(RecordingUnitDTO.class), anyMap()))
                .thenThrow(new FailedRecordingUnitSaveException("err"));

        RecordingUnitPatchRequest request = new RecordingUnitPatchRequest();
        request.setAnswers(Map.of("1", new AnswerInput("x", null)));

        assertThatThrownBy(() -> service.patchRecordingUnit("1026", request, personDto, SCOPE, "fr"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR));
    }

    @Test
    void patchRecordingUnit_coercesPersonSelectOne() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(10L);
        ruDto.setCreatedByInstitution(inst);
        ConceptDTO type = new ConceptDTO();
        ruDto.setType(type);

        CustomFieldSelectOnePerson personField = mock(CustomFieldSelectOnePerson.class);
        when(personField.getId()).thenReturn(30L);
        when(personField.getLabel()).thenReturn("author");
        when(personField.getHint()).thenReturn(null);
        when(personField.getValueBinding()).thenReturn(null);
        when(personField.getIsSystemField()).thenReturn(false);

        CustomFieldAnswerSelectOnePersonViewModel personVm = new CustomFieldAnswerSelectOnePersonViewModel();
        CustomFormResponseViewModel responseVm = new CustomFormResponseViewModel();
        responseVm.setAnswers(Map.of(personField, personVm));

        Person person = new Person();
        person.setId(4L);
        PersonDTO personResult = new PersonDTO();
        personResult.setId(4L);

        when(recordingUnitService.findAccessibleRecordingUnitWithEntity(any(), any(), any()))
                .thenReturn(new RecordingUnitService.AccessibleRecordingUnit(ruEntity, ruDto));
        when(profilePermissionService.hasRecordingUnitWritePermission(any(), same(ruDto))).thenReturn(true);
        when(effectiveFormResolver.resolveEffectiveForm(any(), any(), any())).thenReturn(formUiDtoWithOneField(personField));
        when(formService.initOrReuseResponse(isNull(), same(ruDto), any(FieldSource.class), eq(true))).thenReturn(responseVm);
        when(personRepository.findById(4L)).thenReturn(Optional.ofNullable(person));
        when(personMapper.convert(person)).thenReturn(personResult);
        when(recordingUnitService.save(same(ruDto), anyMap())).thenReturn(ruDto);
        when(recordingUnitResponseMapper.convert(ruDto)).thenReturn(ruResource);
        when(formService.readAnswerValueForApi(any())).thenReturn(null);

        RecordingUnitPatchRequest request = new RecordingUnitPatchRequest();
        request.setAnswers(Map.of("30", new AnswerInput("4", null)));

        service.patchRecordingUnit("1026", request, personDto, SCOPE, "fr");

        verify(formService).applyTypedValueToAnswer(same(personVm), eq(personResult));
    }

    @Test
    void patchRecordingUnit_coercesPersonFromMapWithStringId() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(10L);
        ruDto.setCreatedByInstitution(inst);
        ConceptDTO type = new ConceptDTO();
        ruDto.setType(type);

        CustomFieldSelectOnePerson personField = mock(CustomFieldSelectOnePerson.class);
        when(personField.getId()).thenReturn(31L);

        CustomFieldAnswerSelectOnePersonViewModel personVm = new CustomFieldAnswerSelectOnePersonViewModel();
        CustomFormResponseViewModel responseVm = new CustomFormResponseViewModel();
        responseVm.setAnswers(Map.of(personField, personVm));

        Person person = new Person();
        person.setId(6L);
        PersonDTO personResult = new PersonDTO();
        personResult.setId(6L);

        when(recordingUnitService.findAccessibleRecordingUnitWithEntity(any(), any(), any()))
                .thenReturn(new RecordingUnitService.AccessibleRecordingUnit(ruEntity, ruDto));
        when(profilePermissionService.hasRecordingUnitWritePermission(any(), same(ruDto))).thenReturn(true);
        when(effectiveFormResolver.resolveEffectiveForm(any(), any(), any())).thenReturn(formUiDtoWithOneField(personField));
        when(formService.initOrReuseResponse(isNull(), same(ruDto), any(FieldSource.class), eq(true))).thenReturn(responseVm);
        when(personRepository.findById(6L)).thenReturn(Optional.ofNullable(person));
        when(personMapper.convert(person)).thenReturn(personResult);
        when(recordingUnitService.save(same(ruDto), anyMap())).thenReturn(ruDto);
        when(recordingUnitResponseMapper.convert(ruDto)).thenReturn(ruResource);
        when(formService.readAnswerValueForApi(any())).thenReturn(null);

        RecordingUnitPatchRequest request = new RecordingUnitPatchRequest();
        request.setAnswers(Map.of("31", new AnswerInput(Map.of("id", "6"), null)));

        service.patchRecordingUnit("1026", request, personDto, SCOPE, "fr");

        verify(formService).applyTypedValueToAnswer(same(personVm), eq(personResult));
    }

    @Test
    void patchRecordingUnit_unsupportedIdValue_throws400() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(10L);
        ruDto.setCreatedByInstitution(inst);
        ConceptDTO type = new ConceptDTO();
        ruDto.setType(type);

        CustomFieldSelectOnePerson personField = mock(CustomFieldSelectOnePerson.class);
        when(personField.getId()).thenReturn(32L);

        CustomFieldAnswerSelectOnePersonViewModel personVm = new CustomFieldAnswerSelectOnePersonViewModel();
        CustomFormResponseViewModel responseVm = new CustomFormResponseViewModel();
        responseVm.setAnswers(Map.of(personField, personVm));

        when(recordingUnitService.findAccessibleRecordingUnitWithEntity(any(), any(), any()))
                .thenReturn(new RecordingUnitService.AccessibleRecordingUnit(ruEntity, ruDto));
        when(profilePermissionService.hasRecordingUnitWritePermission(any(), same(ruDto))).thenReturn(true);
        when(effectiveFormResolver.resolveEffectiveForm(any(), any(), any())).thenReturn(formUiDtoWithOneField(personField));
        when(formService.initOrReuseResponse(isNull(), same(ruDto), any(FieldSource.class), eq(true))).thenReturn(responseVm);

        RecordingUnitPatchRequest request = new RecordingUnitPatchRequest();
        request.setAnswers(Map.of("32", new AnswerInput(true, null)));

        assertThatThrownBy(() -> service.patchRecordingUnit("1026", request, personDto, SCOPE, "fr"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));

        verify(formService, never()).applyTypedValueToAnswer(same(personVm), any());
    }

    @Test
    void patchRecordingUnit_personNotFound_throws400() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(10L);
        ruDto.setCreatedByInstitution(inst);
        ConceptDTO type = new ConceptDTO();
        ruDto.setType(type);

        CustomFieldSelectOnePerson personField = mock(CustomFieldSelectOnePerson.class);
        when(personField.getId()).thenReturn(35L);

        CustomFieldAnswerSelectOnePersonViewModel personVm = new CustomFieldAnswerSelectOnePersonViewModel();
        CustomFormResponseViewModel responseVm = new CustomFormResponseViewModel();
        responseVm.setAnswers(Map.of(personField, personVm));

        when(recordingUnitService.findAccessibleRecordingUnitWithEntity(any(), any(), any()))
                .thenReturn(new RecordingUnitService.AccessibleRecordingUnit(ruEntity, ruDto));
        when(profilePermissionService.hasRecordingUnitWritePermission(any(), same(ruDto))).thenReturn(true);
        when(effectiveFormResolver.resolveEffectiveForm(any(), any(), any())).thenReturn(formUiDtoWithOneField(personField));
        when(formService.initOrReuseResponse(isNull(), same(ruDto), any(FieldSource.class), eq(true))).thenReturn(responseVm);
        when(personRepository.findById(999L)).thenReturn(Optional.ofNullable(null));

        RecordingUnitPatchRequest request = new RecordingUnitPatchRequest();
        request.setAnswers(Map.of("35", new AnswerInput(999, null)));

        assertThatThrownBy(() -> service.patchRecordingUnit("1026", request, personDto, SCOPE, "fr"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));

        verify(formService, never()).applyTypedValueToAnswer(same(personVm), any());
    }

    @Test
    void patchRecordingUnit_actionUnitNotFound_throws400() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(10L);
        ruDto.setCreatedByInstitution(inst);
        ConceptDTO type = new ConceptDTO();
        ruDto.setType(type);

        CustomFieldSelectOneActionUnit auField = new CustomFieldSelectOneActionUnit();
        auField.setId(36L);
        auField.setLabel("Op liée");
        auField.setIsSystemField(false);

        CustomFieldAnswerSelectOneActionUnitViewModel auVm = new CustomFieldAnswerSelectOneActionUnitViewModel();
        CustomFormResponseViewModel responseVm = new CustomFormResponseViewModel();
        responseVm.setAnswers(Map.of(auField, auVm));

        when(recordingUnitService.findAccessibleRecordingUnitWithEntity(any(), any(), any()))
                .thenReturn(new RecordingUnitService.AccessibleRecordingUnit(ruEntity, ruDto));
        when(profilePermissionService.hasRecordingUnitWritePermission(any(), same(ruDto))).thenReturn(true);
        when(effectiveFormResolver.resolveEffectiveForm(any(), any(), any())).thenReturn(formUiDtoWithOneField(auField));
        when(formService.initOrReuseResponse(isNull(), same(ruDto), any(FieldSource.class), eq(true))).thenReturn(responseVm);
        when(actionUnitRepository.findById(998L)).thenReturn(Optional.empty());

        RecordingUnitPatchRequest request = new RecordingUnitPatchRequest();
        request.setAnswers(Map.of("36", new AnswerInput(998, null)));

        assertThatThrownBy(() -> service.patchRecordingUnit("1026", request, personDto, SCOPE, "fr"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));

        verify(formService, never()).applyTypedValueToAnswer(same(auVm), any());
    }

    @Test
    void patchRecordingUnit_coercesIntegerFromStringValue() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(10L);
        ruDto.setCreatedByInstitution(inst);
        ConceptDTO type = new ConceptDTO();
        ruDto.setType(type);

        CustomFieldInteger intField = mock(CustomFieldInteger.class);
        when(intField.getId()).thenReturn(37L);
        when(intField.getLabel()).thenReturn("n");
        when(intField.getHint()).thenReturn(null);
        when(intField.getValueBinding()).thenReturn(null);
        when(intField.getIsSystemField()).thenReturn(false);

        CustomFieldAnswerIntegerViewModel intVm = new CustomFieldAnswerIntegerViewModel();
        CustomFormResponseViewModel responseVm = new CustomFormResponseViewModel();
        responseVm.setAnswers(Map.of(intField, intVm));

        when(recordingUnitService.findAccessibleRecordingUnitWithEntity(any(), any(), any()))
                .thenReturn(new RecordingUnitService.AccessibleRecordingUnit(ruEntity, ruDto));
        when(profilePermissionService.hasRecordingUnitWritePermission(any(), same(ruDto))).thenReturn(true);
        when(effectiveFormResolver.resolveEffectiveForm(any(), any(), any())).thenReturn(formUiDtoWithOneField(intField));
        when(formService.initOrReuseResponse(isNull(), same(ruDto), any(FieldSource.class), eq(true))).thenReturn(responseVm);
        when(recordingUnitService.save(same(ruDto), anyMap())).thenReturn(ruDto);
        when(recordingUnitResponseMapper.convert(ruDto)).thenReturn(ruResource);
        when(formService.readAnswerValueForApi(any())).thenReturn(null);

        RecordingUnitPatchRequest request = new RecordingUnitPatchRequest();
        request.setAnswers(Map.of("37", new AnswerInput("12", null)));

        service.patchRecordingUnit("1026", request, personDto, SCOPE, "fr");

        verify(formService).applyTypedValueToAnswer(same(intVm), eq(12));
    }

    @Test
    void patchRecordingUnit_unsupportedDateTimeValue_isIgnored() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(10L);
        ruDto.setCreatedByInstitution(inst);
        ConceptDTO type = new ConceptDTO();
        ruDto.setType(type);

        CustomFieldDateTime dateField = mock(CustomFieldDateTime.class);
        when(dateField.getId()).thenReturn(38L);
        when(dateField.getLabel()).thenReturn("date");
        when(dateField.getHint()).thenReturn(null);
        when(dateField.getValueBinding()).thenReturn(null);
        when(dateField.getIsSystemField()).thenReturn(false);

        CustomFieldAnswerDateTimeViewModel dateVm = new CustomFieldAnswerDateTimeViewModel();
        CustomFormResponseViewModel responseVm = new CustomFormResponseViewModel();
        responseVm.setAnswers(Map.of(dateField, dateVm));

        when(recordingUnitService.findAccessibleRecordingUnitWithEntity(any(), any(), any()))
                .thenReturn(new RecordingUnitService.AccessibleRecordingUnit(ruEntity, ruDto));
        when(profilePermissionService.hasRecordingUnitWritePermission(any(), same(ruDto))).thenReturn(true);
        when(effectiveFormResolver.resolveEffectiveForm(any(), any(), any())).thenReturn(formUiDtoWithOneField(dateField));
        when(formService.initOrReuseResponse(isNull(), same(ruDto), any(FieldSource.class), eq(true))).thenReturn(responseVm);
        when(recordingUnitService.save(same(ruDto), anyMap())).thenReturn(ruDto);
        when(recordingUnitResponseMapper.convert(ruDto)).thenReturn(ruResource);
        when(formService.readAnswerValueForApi(any())).thenReturn(null);

        RecordingUnitPatchRequest request = new RecordingUnitPatchRequest();
        request.setAnswers(Map.of("38", new AnswerInput(42, null)));

        service.patchRecordingUnit("1026", request, personDto, SCOPE, "fr");

        verify(formService, never()).applyTypedValueToAnswer(same(dateVm), any());
    }

    @Test
    void patchRecordingUnit_answerForFieldAbsentFromForm_isIgnored() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(10L);
        ruDto.setCreatedByInstitution(inst);
        ConceptDTO type = new ConceptDTO();
        ruDto.setType(type);

        CustomFieldText textField = mock(CustomFieldText.class);
        when(textField.getId()).thenReturn(50L);

        CustomFieldAnswerTextViewModel textVm = new CustomFieldAnswerTextViewModel();
        CustomFormResponseViewModel responseVm = new CustomFormResponseViewModel();
        responseVm.setAnswers(Map.of(textField, textVm));

        when(recordingUnitService.findAccessibleRecordingUnitWithEntity(any(), any(), any()))
                .thenReturn(new RecordingUnitService.AccessibleRecordingUnit(ruEntity, ruDto));
        when(profilePermissionService.hasRecordingUnitWritePermission(any(), same(ruDto))).thenReturn(true);
        when(effectiveFormResolver.resolveEffectiveForm(any(), any(), any())).thenReturn(formUiDtoWithOneField(textField));
        when(formService.initOrReuseResponse(isNull(), same(ruDto), any(FieldSource.class), eq(true))).thenReturn(responseVm);
        when(recordingUnitService.save(same(ruDto), anyMap())).thenReturn(ruDto);
        when(recordingUnitResponseMapper.convert(ruDto)).thenReturn(ruResource);
        when(formService.readAnswerValueForApi(any())).thenReturn(null);

        RecordingUnitPatchRequest request = new RecordingUnitPatchRequest();
        request.setAnswers(Map.of("999", new AnswerInput("x", null)));

        service.patchRecordingUnit("1026", request, personDto, SCOPE, "fr");

        verify(formService, never()).applyTypedValueToAnswer(any(), any());
    }

    @Test
    void patchRecordingUnit_answerForFieldWithoutViewModel_isIgnored() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(10L);
        ruDto.setCreatedByInstitution(inst);
        ConceptDTO type = new ConceptDTO();
        ruDto.setType(type);

        CustomFieldText textField = mock(CustomFieldText.class);
        when(textField.getId()).thenReturn(51L);

        CustomFormResponseViewModel responseVm = new CustomFormResponseViewModel();
        responseVm.setAnswers(Map.of());

        when(recordingUnitService.findAccessibleRecordingUnitWithEntity(any(), any(), any()))
                .thenReturn(new RecordingUnitService.AccessibleRecordingUnit(ruEntity, ruDto));
        when(profilePermissionService.hasRecordingUnitWritePermission(any(), same(ruDto))).thenReturn(true);
        when(effectiveFormResolver.resolveEffectiveForm(any(), any(), any())).thenReturn(formUiDtoWithOneField(textField));
        when(formService.initOrReuseResponse(isNull(), same(ruDto), any(FieldSource.class), eq(true))).thenReturn(responseVm);
        when(recordingUnitService.save(same(ruDto), anyMap())).thenReturn(ruDto);
        when(recordingUnitResponseMapper.convert(ruDto)).thenReturn(ruResource);

        RecordingUnitPatchRequest request = new RecordingUnitPatchRequest();
        request.setAnswers(Map.of("51", new AnswerInput("x", null)));

        service.patchRecordingUnit("1026", request, personDto, SCOPE, "fr");

        verify(formService, never()).applyTypedValueToAnswer(any(), any());
    }

    private static FormUiDto formUiDtoWithOneField(CustomField field) {
        return formUiDtoWithFields(field);
    }

    private static FormUiDto formUiDtoWithFields(CustomField... fields) {
        List<CustomColUiDto> cols = new java.util.ArrayList<>();
        for (CustomField field : fields) {
            CustomColUiDto col = new CustomColUiDto();
            col.setField(field);
            cols.add(col);
        }
        CustomRowUiDto row = new CustomRowUiDto();
        row.setColumns(cols);
        CustomFormPanelUiDto panel = new CustomFormPanelUiDto();
        panel.setRows(List.of(row));
        FormUiDto ui = new FormUiDto();
        ui.setLayout(List.of(panel));
        return ui;
    }

    @Test
    void buildMobileDetail_resolvesSelectOneResourceRefs_forSpatialActionUnitAndRecordingUnit() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(10L);
        ruDto.setCreatedByInstitution(inst);
        ruDto.setType(new ConceptDTO());


        CustomFieldSelectOneSpatialUnit spatialField = new CustomFieldSelectOneSpatialUnit();
        spatialField.setId(40L);
        spatialField.setLabel("Locus");
        spatialField.setIsSystemField(false);

        CustomFieldSelectOneActionUnit actionUnitField = new CustomFieldSelectOneActionUnit();
        actionUnitField.setId(41L);
        actionUnitField.setLabel("Operation");
        actionUnitField.setIsSystemField(false);

        CustomFieldSelectOneRecordingUnit recordingUnitField = new CustomFieldSelectOneRecordingUnit();
        recordingUnitField.setId(43L);
        recordingUnitField.setLabel("Related UE");
        recordingUnitField.setIsSystemField(false);

        FormUiDto formUiDto = formUiDtoWithFields(spatialField, actionUnitField, recordingUnitField);

        CustomFieldAnswerSelectOneSpatialUnitViewModel spatialVm = new CustomFieldAnswerSelectOneSpatialUnitViewModel();
        CustomFieldAnswerSelectOneActionUnitViewModel actionUnitVm = new CustomFieldAnswerSelectOneActionUnitViewModel();
        CustomFieldAnswerSelectOneRecordingUnitViewModel recordingUnitVm = new CustomFieldAnswerSelectOneRecordingUnitViewModel();

        Map<CustomField, fr.siamois.ui.viewmodel.fieldanswer.CustomFieldAnswerViewModel> answers = new HashMap<>();
        answers.put(spatialField, spatialVm);
        answers.put(actionUnitField, actionUnitVm);
        answers.put(recordingUnitField, recordingUnitVm);
        CustomFormResponseViewModel responseVm = new CustomFormResponseViewModel();
        responseVm.setAnswers(answers);

        SpatialUnitSummaryDTO spatialValue = new SpatialUnitSummaryDTO();
        spatialValue.setId(500L);
        spatialValue.setName("Locus 1");

        ActionUnitDTO actionUnitValue = new ActionUnitDTO();
        actionUnitValue.setId(501L);
        actionUnitValue.setName("Op1");

        RecordingUnitSummaryDTO recordingUnitValue = new RecordingUnitSummaryDTO();
        recordingUnitValue.setId(503L);
        recordingUnitValue.setFullIdentifier("RU-503");

        when(recordingUnitService.findAccessibleRecordingUnitWithEntity(any(), any(), any()))
                .thenReturn(new RecordingUnitService.AccessibleRecordingUnit(ruEntity, ruDto));
        when(recordingUnitResponseMapper.convert(ruDto)).thenReturn(ruResource);
        when(effectiveFormResolver.resolveEffectiveForm(any(), any(), any())).thenReturn(formUiDto);
        when(formService.initOrReuseResponse(nullable(CustomFormResponseViewModel.class), any(), any(), eq(true))).thenReturn(responseVm);
        when(formService.readAnswerValueForApi(same(spatialVm))).thenReturn(spatialValue);
        when(formService.readAnswerValueForApi(same(actionUnitVm))).thenReturn(actionUnitValue);
        when(formService.readAnswerValueForApi(same(recordingUnitVm))).thenReturn(recordingUnitValue);

        RecordingUnitResource data = service.buildMobileDetail("1026", personDto, SCOPE, null, "fr");

        SelectOneFieldAnswer spatialAnswer = (SelectOneFieldAnswer) data.getAnswers().get("40");
        assertThat(spatialAnswer.value().resourceId()).isEqualTo("500");
        assertThat(spatialAnswer.value().resourceType()).isEqualTo("places");
        assertThat(spatialAnswer.value().label()).isEqualTo("Locus 1");

        SelectOneFieldAnswer actionUnitAnswer = (SelectOneFieldAnswer) data.getAnswers().get("41");
        assertThat(actionUnitAnswer.value().resourceId()).isEqualTo("501");
        assertThat(actionUnitAnswer.value().resourceType()).isEqualTo("projects");
        assertThat(actionUnitAnswer.value().label()).isEqualTo("Op1");

        SelectOneFieldAnswer recordingUnitAnswer = (SelectOneFieldAnswer) data.getAnswers().get("43");
        assertThat(recordingUnitAnswer.value().resourceId()).isEqualTo("503");
        assertThat(recordingUnitAnswer.value().resourceType()).isEqualTo("recording-units");
        assertThat(recordingUnitAnswer.value().label()).isEqualTo("RU-503");
    }

    @Test
    void buildMobileDetail_resolvesSelectOnePersonAndHandlesNullAndUnsupportedRefs() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(10L);
        ruDto.setCreatedByInstitution(inst);
        ruDto.setType(new ConceptDTO());


        CustomFieldSelectOnePerson personField = new CustomFieldSelectOnePerson();
        personField.setId(44L);
        personField.setLabel("Auteur");
        personField.setIsSystemField(false);

        CustomFieldSelectOneSpatialUnit nullValueField = new CustomFieldSelectOneSpatialUnit();
        nullValueField.setId(45L);
        nullValueField.setLabel("Sans valeur");
        nullValueField.setIsSystemField(false);

        CustomFieldSelectOneAddress addressField = new CustomFieldSelectOneAddress();
        addressField.setId(46L);
        addressField.setLabel("Adresse");
        addressField.setIsSystemField(false);

        FormUiDto formUiDto = formUiDtoWithFields(personField, nullValueField, addressField);

        CustomFieldAnswerSelectOnePersonViewModel personVm = new CustomFieldAnswerSelectOnePersonViewModel();
        CustomFieldAnswerSelectOneSpatialUnitViewModel nullValueVm = new CustomFieldAnswerSelectOneSpatialUnitViewModel();
        CustomFieldAnswerSelectOneAddressViewModel addressVm = new CustomFieldAnswerSelectOneAddressViewModel();

        Map<CustomField, fr.siamois.ui.viewmodel.fieldanswer.CustomFieldAnswerViewModel> answers = new HashMap<>();
        answers.put(personField, personVm);
        answers.put(nullValueField, nullValueVm);
        answers.put(addressField, addressVm);
        CustomFormResponseViewModel responseVm = new CustomFormResponseViewModel();
        responseVm.setAnswers(answers);

        PersonDTO author = new PersonDTO();
        author.setId(700L);
        author.setName("Ada");
        author.setLastname("Lovelace");

        when(recordingUnitService.findAccessibleRecordingUnitWithEntity(any(), any(), any()))
                .thenReturn(new RecordingUnitService.AccessibleRecordingUnit(ruEntity, ruDto));
        when(recordingUnitResponseMapper.convert(ruDto)).thenReturn(ruResource);
        when(effectiveFormResolver.resolveEffectiveForm(any(), any(), any())).thenReturn(formUiDto);
        when(formService.initOrReuseResponse(nullable(CustomFormResponseViewModel.class), any(), any(), eq(true))).thenReturn(responseVm);
        when(formService.readAnswerValueForApi(same(personVm))).thenReturn(author);
        when(formService.readAnswerValueForApi(same(nullValueVm))).thenReturn(null);
        when(formService.readAnswerValueForApi(same(addressVm))).thenReturn("123 rue Exemple");

        RecordingUnitResource data = service.buildMobileDetail("1026", personDto, SCOPE, null, "fr");

        SelectOneFieldAnswer personAnswer = (SelectOneFieldAnswer) data.getAnswers().get("44");
        assertThat(personAnswer.value().resourceId()).isEqualTo("700");
        assertThat(personAnswer.value().resourceType()).isEqualTo("persons");
        assertThat(personAnswer.value().label()).isEqualTo("Ada Lovelace");

        SelectOneFieldAnswer nullValueAnswer = (SelectOneFieldAnswer) data.getAnswers().get("45");
        assertThat(nullValueAnswer.value()).isNull();

        SelectOneFieldAnswer addressAnswer = (SelectOneFieldAnswer) data.getAnswers().get("46");
        assertThat(addressAnswer.value()).isNull();
    }

    @Test
    void buildMobileDetail_resolvesSelectManyPersonList_toResourceRefList() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(10L);
        ruDto.setCreatedByInstitution(inst);
        ruDto.setType(new ConceptDTO());


        CustomFieldSelectMultiplePerson personsField = new CustomFieldSelectMultiplePerson();
        personsField.setId(60L);
        personsField.setLabel("Contributeurs");
        personsField.setIsSystemField(false);

        FormUiDto formUiDto = formUiDtoWithOneField(personsField);

        CustomFieldAnswerSelectMultiplePersonViewModel personsVm = new CustomFieldAnswerSelectMultiplePersonViewModel();
        CustomFormResponseViewModel responseVm = new CustomFormResponseViewModel();
        responseVm.setAnswers(Map.of(personsField, personsVm));

        PersonDTO p1 = new PersonDTO();
        p1.setId(601L);
        p1.setName("Jean");
        p1.setLastname("Dupont");
        PersonDTO p2 = new PersonDTO();
        p2.setId(602L);
        p2.setName("Marie");
        p2.setLastname("Curie");

        when(recordingUnitService.findAccessibleRecordingUnitWithEntity(any(), any(), any()))
                .thenReturn(new RecordingUnitService.AccessibleRecordingUnit(ruEntity, ruDto));
        when(recordingUnitResponseMapper.convert(ruDto)).thenReturn(ruResource);
        when(effectiveFormResolver.resolveEffectiveForm(any(), any(), any())).thenReturn(formUiDto);
        when(formService.initOrReuseResponse(nullable(CustomFormResponseViewModel.class), any(), any(), eq(true))).thenReturn(responseVm);
        ConceptDTO conceptItem = new ConceptDTO();
        conceptItem.setId(603L);
        conceptItem.setExternalId("EXT-603");

        SpatialUnitSummaryDTO spatialItem = new SpatialUnitSummaryDTO();
        spatialItem.setId(604L);
        spatialItem.setName("Locus 604");

        RecordingUnitSummaryDTO recordingUnitItem = new RecordingUnitSummaryDTO();
        recordingUnitItem.setId(605L);
        recordingUnitItem.setFullIdentifier("RU-605");

        when(formService.readAnswerValueForApi(same(personsVm))).thenReturn(
                List.of(p1, p2, conceptItem, spatialItem, recordingUnitItem, "unsupported"));

        RecordingUnitResource data = service.buildMobileDetail("1026", personDto, SCOPE, null, "fr");

        fr.siamois.ui.api.openapi.v1.resource.form.SelectManyFieldAnswer answer =
                (fr.siamois.ui.api.openapi.v1.resource.form.SelectManyFieldAnswer) data.getAnswers().get("60");
        assertThat(answer.values()).hasSize(5);
        assertThat(answer.values().get(0).resourceId()).isEqualTo("601");
        assertThat(answer.values().get(0).resourceType()).isEqualTo("persons");
        assertThat(answer.values().get(0).label()).isEqualTo("Jean Dupont");
        assertThat(answer.values().get(2).resourceType()).isEqualTo("concepts");
        assertThat(answer.values().get(2).label()).isEqualTo("stub-label");
        assertThat(answer.values().get(3).resourceType()).isEqualTo("places");
        assertThat(answer.values().get(4).resourceType()).isEqualTo("recording-units");
        assertThat(answer.values().get(1).resourceId()).isEqualTo("602");
    }

    @Test
    void buildMobileDetail_resolvesMeasurementAnswer() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(10L);
        ruDto.setCreatedByInstitution(inst);
        ruDto.setType(new ConceptDTO());


        CustomFieldMeasurement measurementField = new CustomFieldMeasurement();
        measurementField.setId(70L);
        measurementField.setLabel("Poids");
        measurementField.setIsSystemField(false);

        FormUiDto formUiDto = formUiDtoWithOneField(measurementField);

        CustomFieldAnswerMeasurementViewModel measurementVm = new CustomFieldAnswerMeasurementViewModel();
        CustomFormResponseViewModel responseVm = new CustomFormResponseViewModel();
        responseVm.setAnswers(Map.of(measurementField, measurementVm));

        MeasurementAnswerDTO measurement = MeasurementAnswerDTO.builder()
                .numericValue(3.5)
                .normalizedValue(0.035)
                .unit(UnitDefinitionDTO.builder().symbol("cm").build())
                .build();

        when(recordingUnitService.findAccessibleRecordingUnitWithEntity(any(), any(), any()))
                .thenReturn(new RecordingUnitService.AccessibleRecordingUnit(ruEntity, ruDto));
        when(recordingUnitResponseMapper.convert(ruDto)).thenReturn(ruResource);
        when(effectiveFormResolver.resolveEffectiveForm(any(), any(), any())).thenReturn(formUiDto);
        when(formService.initOrReuseResponse(nullable(CustomFormResponseViewModel.class), any(), any(), eq(true))).thenReturn(responseVm);
        when(formService.readAnswerValueForApi(same(measurementVm))).thenReturn(measurement);

        RecordingUnitResource data = service.buildMobileDetail("1026", personDto, SCOPE, null, "fr");

        fr.siamois.ui.api.openapi.v1.resource.form.MeasurementFieldAnswer answer =
                (fr.siamois.ui.api.openapi.v1.resource.form.MeasurementFieldAnswer) data.getAnswers().get("70");
        assertThat(answer.value().numericValue()).isEqualTo(3.5);
        assertThat(answer.value().symbol()).isEqualTo("cm");
        assertThat(answer.value().normalizedValue()).isEqualTo(0.035);
    }

    @Test
    void buildMobileDetail_conceptResourceRef_usesConceptAutocompleteDisplayLabel() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(10L);
        ruDto.setCreatedByInstitution(inst);
        ruDto.setType(new ConceptDTO());

        CustomFieldSelectOneFromFieldCode conceptField = new CustomFieldSelectOneFromFieldCode();
        conceptField.setId(90L);
        conceptField.setLabel("Concept");
        conceptField.setIsSystemField(false);

        CustomFieldAnswerSelectOneFromFieldCodeViewModel conceptVm = new CustomFieldAnswerSelectOneFromFieldCodeViewModel();
        CustomFormResponseViewModel responseVm = new CustomFormResponseViewModel();
        responseVm.setAnswers(Map.of(conceptField, conceptVm));

        ConceptDTO concept = new ConceptDTO();
        concept.setId(901L);
        ConceptPrefLabelDTO displayLabel = new ConceptPrefLabelDTO();
        displayLabel.setConcept(concept);
        displayLabel.setLabel("Label affiché");
        ConceptAutocompleteDTO autocomplete = new ConceptAutocompleteDTO(
                displayLabel, "Original pref", List.of(), null, null);

        stubMobileDetailForm(formUiDtoWithOneField(conceptField), responseVm);
        when(formService.readAnswerValueForApi(same(conceptVm))).thenReturn(autocomplete);

        RecordingUnitResource data = service.buildMobileDetail("1026", personDto, SCOPE, null, "fr");

        SelectOneFieldAnswer answer = (SelectOneFieldAnswer) data.getAnswers().get("90");
        assertThat(answer.value().resourceId()).isEqualTo("901");
        assertThat(answer.value().resourceType()).isEqualTo("concepts");
        assertThat(answer.value().label()).isEqualTo("Label affiché");
        verify(labelService, never()).findLabelOf(any(ConceptDTO.class), any());
    }

    @Test
    void buildMobileDetail_conceptResourceRef_fallsBackToOriginalPrefLabelWhenDisplayBlank() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(10L);
        ruDto.setCreatedByInstitution(inst);
        ruDto.setType(new ConceptDTO());

        CustomFieldSelectOneFromFieldCode conceptField = new CustomFieldSelectOneFromFieldCode();
        conceptField.setId(91L);
        conceptField.setIsSystemField(false);

        CustomFieldAnswerSelectOneFromFieldCodeViewModel conceptVm = new CustomFieldAnswerSelectOneFromFieldCodeViewModel();
        CustomFormResponseViewModel responseVm = new CustomFormResponseViewModel();
        responseVm.setAnswers(Map.of(conceptField, conceptVm));

        ConceptDTO concept = new ConceptDTO();
        concept.setId(902L);
        ConceptPrefLabelDTO displayLabel = new ConceptPrefLabelDTO();
        displayLabel.setConcept(concept);
        displayLabel.setLabel("  ");
        ConceptAutocompleteDTO autocomplete = new ConceptAutocompleteDTO(
                displayLabel, "Original pref", List.of(), null, null);

        stubMobileDetailForm(formUiDtoWithOneField(conceptField), responseVm);
        when(formService.readAnswerValueForApi(same(conceptVm))).thenReturn(autocomplete);

        SelectOneFieldAnswer answer = (SelectOneFieldAnswer) service.buildMobileDetail("1026", personDto, SCOPE, null, "fr")
                .getAnswers().get("91");

        assertThat(answer.value().label()).isEqualTo("Original pref");
    }

    @Test
    void buildMobileDetail_conceptResourceRef_fallsBackToExternalIdWhenLabelServiceFails() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(10L);
        ruDto.setCreatedByInstitution(inst);
        ruDto.setType(new ConceptDTO());

        CustomFieldSelectOneFromFieldCode conceptField = new CustomFieldSelectOneFromFieldCode();
        conceptField.setId(92L);
        conceptField.setIsSystemField(false);

        CustomFieldAnswerSelectOneFromFieldCodeViewModel conceptVm = new CustomFieldAnswerSelectOneFromFieldCodeViewModel();
        CustomFormResponseViewModel responseVm = new CustomFormResponseViewModel();
        responseVm.setAnswers(Map.of(conceptField, conceptVm));

        ConceptDTO concept = new ConceptDTO();
        concept.setId(903L);
        concept.setExternalId("EXT-903");

        stubMobileDetailForm(formUiDtoWithOneField(conceptField), responseVm);
        when(formService.readAnswerValueForApi(same(conceptVm))).thenReturn(concept);
        when(labelService.findLabelOf(concept, "fr")).thenThrow(new RuntimeException("label lookup failed"));

        SelectOneFieldAnswer answer = (SelectOneFieldAnswer) service.buildMobileDetail("1026", personDto, SCOPE, null, "fr")
                .getAnswers().get("92");

        assertThat(answer.value().label()).isEqualTo("EXT-903");
    }

    @Test
    void buildMobileDetail_conceptResourceRef_fallsBackToExternalIdWhenLabelBlank() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(10L);
        ruDto.setCreatedByInstitution(inst);
        ruDto.setType(new ConceptDTO());

        CustomFieldSelectOneFromFieldCode conceptField = new CustomFieldSelectOneFromFieldCode();
        conceptField.setId(93L);
        conceptField.setIsSystemField(false);

        CustomFieldAnswerSelectOneFromFieldCodeViewModel conceptVm = new CustomFieldAnswerSelectOneFromFieldCodeViewModel();
        CustomFormResponseViewModel responseVm = new CustomFormResponseViewModel();
        responseVm.setAnswers(Map.of(conceptField, conceptVm));

        ConceptDTO concept = new ConceptDTO();
        concept.setId(904L);
        concept.setExternalId("EXT-904");
        ConceptPrefLabelDTO blankLabel = new ConceptPrefLabelDTO();
        blankLabel.setLabel(" ");

        stubMobileDetailForm(formUiDtoWithOneField(conceptField), responseVm);
        when(formService.readAnswerValueForApi(same(conceptVm))).thenReturn(concept);
        when(labelService.findLabelOf(concept, "fr")).thenReturn(blankLabel);

        SelectOneFieldAnswer answer = (SelectOneFieldAnswer) service.buildMobileDetail("1026", personDto, SCOPE, null, "fr")
                .getAnswers().get("93");

        assertThat(answer.value().label()).isEqualTo("EXT-904");
    }

    @Test
    void buildMobileDetail_selectOneWrongTypes_returnNullResourceRef() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(10L);
        ruDto.setCreatedByInstitution(inst);
        ruDto.setType(new ConceptDTO());


        CustomFieldSelectOnePerson personField = new CustomFieldSelectOnePerson();
        personField.setId(94L);
        personField.setIsSystemField(false);

        CustomFieldSelectOneActionUnit actionUnitField = new CustomFieldSelectOneActionUnit();
        actionUnitField.setId(95L);
        actionUnitField.setIsSystemField(false);

        CustomFieldAnswerSelectOnePersonViewModel personVm = new CustomFieldAnswerSelectOnePersonViewModel();
        CustomFieldAnswerSelectOneActionUnitViewModel actionUnitVm = new CustomFieldAnswerSelectOneActionUnitViewModel();
        CustomFormResponseViewModel responseVm = new CustomFormResponseViewModel();
        responseVm.setAnswers(Map.of(personField, personVm, actionUnitField, actionUnitVm));

        stubMobileDetailForm(formUiDtoWithFields(personField, actionUnitField), responseVm);
        when(formService.readAnswerValueForApi(same(personVm))).thenReturn("not-a-person");
        when(formService.readAnswerValueForApi(same(actionUnitVm))).thenReturn(Map.of("id", 1));

        RecordingUnitResource data = service.buildMobileDetail("1026", personDto, SCOPE, null, "fr");

        assertThat(((SelectOneFieldAnswer) data.getAnswers().get("94")).value()).isNull();
        assertThat(((SelectOneFieldAnswer) data.getAnswers().get("95")).value()).isNull();
    }

    @Test
    void buildMobileDetail_resolvesSelectManyPhaseRefs_withTitleAndIdentifierFallback() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(10L);
        ruDto.setCreatedByInstitution(inst);
        ruDto.setType(new ConceptDTO());

        CustomFieldSelectMultiplePhase phaseField = new CustomFieldSelectMultiplePhase();
        phaseField.setId(96L);
        phaseField.setIsSystemField(false);

        CustomFieldAnswerSelectMultiplePhaseViewModel phaseVm = new CustomFieldAnswerSelectMultiplePhaseViewModel();
        CustomFormResponseViewModel responseVm = new CustomFormResponseViewModel();
        responseVm.setAnswers(Map.of(phaseField, phaseVm));

        PhaseDTO withTitle = new PhaseDTO();
        withTitle.setId(801L);
        withTitle.setTitle("Titre phase");

        PhaseDTO withIdentifier = new PhaseDTO();
        withIdentifier.setId(802L);
        withIdentifier.setTitle("  ");
        withIdentifier.setIdentifier("PH-802");

        stubMobileDetailForm(formUiDtoWithOneField(phaseField), responseVm);
        when(formService.readAnswerValueForApi(same(phaseVm))).thenReturn(List.of(withTitle, withIdentifier));

        fr.siamois.ui.api.openapi.v1.resource.form.SelectManyFieldAnswer answer =
                (fr.siamois.ui.api.openapi.v1.resource.form.SelectManyFieldAnswer) service
                        .buildMobileDetail("1026", personDto, SCOPE, null, "fr")
                        .getAnswers().get("96");

        assertThat(answer.values()).hasSize(2);
        assertThat(answer.values().get(0).resourceType()).isEqualTo("phases");
        assertThat(answer.values().get(0).label()).isEqualTo("Titre phase");
        assertThat(answer.values().get(1).label()).isEqualTo("PH-802");
    }

    @Test
    void buildMobileDetail_selectManyConceptAutocomplete_singleItemAndNullRaw() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(10L);
        ruDto.setCreatedByInstitution(inst);
        ruDto.setType(new ConceptDTO());


        CustomFieldSelectMultipleFromFieldCode conceptField = new CustomFieldSelectMultipleFromFieldCode();
        conceptField.setId(97L);
        conceptField.setIsSystemField(false);

        CustomFieldSelectMultiplePerson nullField = new CustomFieldSelectMultiplePerson();
        nullField.setId(98L);
        nullField.setIsSystemField(false);

        CustomFieldAnswerSelectMultipleFromFieldCodeViewModel conceptVm =
                new CustomFieldAnswerSelectMultipleFromFieldCodeViewModel();
        CustomFieldAnswerSelectMultiplePersonViewModel nullVm = new CustomFieldAnswerSelectMultiplePersonViewModel();
        CustomFormResponseViewModel responseVm = new CustomFormResponseViewModel();
        responseVm.setAnswers(Map.of(conceptField, conceptVm, nullField, nullVm));

        ConceptDTO concept = new ConceptDTO();
        concept.setId(905L);
        ConceptPrefLabelDTO displayLabel = new ConceptPrefLabelDTO();
        displayLabel.setConcept(concept);
        displayLabel.setLabel("Concept multiple");
        ConceptAutocompleteDTO autocomplete = new ConceptAutocompleteDTO(
                displayLabel, "Alt", List.of(), null, null);

        stubMobileDetailForm(formUiDtoWithFields(conceptField, nullField), responseVm);
        when(formService.readAnswerValueForApi(same(conceptVm))).thenReturn(autocomplete);
        when(formService.readAnswerValueForApi(same(nullVm))).thenReturn(null);

        RecordingUnitResource data = service.buildMobileDetail("1026", personDto, SCOPE, null, "fr");

        fr.siamois.ui.api.openapi.v1.resource.form.SelectManyFieldAnswer conceptAnswer =
                (fr.siamois.ui.api.openapi.v1.resource.form.SelectManyFieldAnswer) data.getAnswers().get("97");
        assertThat(conceptAnswer.values()).hasSize(1);
        assertThat(conceptAnswer.values().get(0).resourceId()).isEqualTo("905");
        assertThat(conceptAnswer.values().get(0).label()).isEqualTo("Concept multiple");

        fr.siamois.ui.api.openapi.v1.resource.form.SelectManyFieldAnswer nullAnswer =
                (fr.siamois.ui.api.openapi.v1.resource.form.SelectManyFieldAnswer) data.getAnswers().get("98");
        // An unanswered multi-valued field is an empty, complete answer — never a bare null list.
        assertThat(nullAnswer.values()).isEmpty();
        assertThat(nullAnswer.total()).isZero();
        assertThat(nullAnswer.complete()).isTrue();
    }

    @Test
    void buildMobileDetail_measurementWithoutUnit_includesCommentAndNullSymbol() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(10L);
        ruDto.setCreatedByInstitution(inst);
        ruDto.setType(new ConceptDTO());

        CustomFieldMeasurement measurementField = new CustomFieldMeasurement();
        measurementField.setId(71L);
        measurementField.setIsSystemField(false);

        CustomFieldAnswerMeasurementViewModel measurementVm = new CustomFieldAnswerMeasurementViewModel();
        CustomFormResponseViewModel responseVm = new CustomFormResponseViewModel();
        responseVm.setAnswers(Map.of(measurementField, measurementVm));

        MeasurementAnswerDTO withoutUnit = MeasurementAnswerDTO.builder()
                .numericValue(2.0)
                .normalizedValue(0.02)
                .comment("note")
                .build();

        stubMobileDetailForm(formUiDtoWithOneField(measurementField), responseVm);
        when(formService.readAnswerValueForApi(same(measurementVm))).thenReturn(withoutUnit);

        fr.siamois.ui.api.openapi.v1.resource.form.MeasurementFieldAnswer answer =
                (fr.siamois.ui.api.openapi.v1.resource.form.MeasurementFieldAnswer) service
                        .buildMobileDetail("1026", personDto, SCOPE, null, "fr")
                        .getAnswers().get("71");

        assertThat(answer.value().numericValue()).isEqualTo(2.0);
        assertThat(answer.value().symbol()).isNull();
        assertThat(answer.value().comment()).isEqualTo("note");
    }

    @Test
    void buildMobileDetail_measurementInvalidRaw_returnsNullValue() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(10L);
        ruDto.setCreatedByInstitution(inst);
        ruDto.setType(new ConceptDTO());

        CustomFieldMeasurement measurementField = new CustomFieldMeasurement();
        measurementField.setId(72L);
        measurementField.setIsSystemField(false);

        CustomFieldAnswerMeasurementViewModel measurementVm = new CustomFieldAnswerMeasurementViewModel();
        CustomFormResponseViewModel responseVm = new CustomFormResponseViewModel();
        responseVm.setAnswers(Map.of(measurementField, measurementVm));

        stubMobileDetailForm(formUiDtoWithOneField(measurementField), responseVm);
        when(formService.readAnswerValueForApi(same(measurementVm))).thenReturn("not-a-measurement");

        fr.siamois.ui.api.openapi.v1.resource.form.MeasurementFieldAnswer answer =
                (fr.siamois.ui.api.openapi.v1.resource.form.MeasurementFieldAnswer) service
                        .buildMobileDetail("1026", personDto, SCOPE, null, "fr")
                        .getAnswers().get("72");

        assertThat(answer.value()).isNull();
    }

    private void stubMobileDetailForm(FormUiDto formUiDto, CustomFormResponseViewModel responseVm) {
        when(recordingUnitService.findAccessibleRecordingUnitWithEntity(any(), any(), any()))
                .thenReturn(new RecordingUnitService.AccessibleRecordingUnit(ruEntity, ruDto));
        when(recordingUnitResponseMapper.convert(ruDto)).thenReturn(ruResource);
        when(effectiveFormResolver.resolveEffectiveForm(any(), any(), any())).thenReturn(formUiDto);
        when(formService.initOrReuseResponse(nullable(CustomFormResponseViewModel.class), any(), any(), eq(true)))
                .thenReturn(responseVm);
    }

    @Test
    void buildMobileDetail_whenFormInitThrows_fallsBackToNullAnswersWithFieldMetadata() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(10L);
        ruDto.setCreatedByInstitution(inst);
        ruDto.setType(new ConceptDTO());

        CustomFieldText textField = new CustomFieldText();
        textField.setId(80L);
        textField.setLabel("Titre");
        textField.setIsSystemField(false);
        FormUiDto formUiDto = formUiDtoWithOneField(textField);

        when(recordingUnitService.findAccessibleRecordingUnitWithEntity(any(), any(), any()))
                .thenReturn(new RecordingUnitService.AccessibleRecordingUnit(ruEntity, ruDto));
        when(recordingUnitResponseMapper.convert(ruDto)).thenReturn(ruResource);
        when(effectiveFormResolver.resolveEffectiveForm(any(), any(), any())).thenReturn(formUiDto);
        when(formService.initOrReuseResponse(nullable(CustomFormResponseViewModel.class), any(), any(), eq(true)))
                .thenThrow(new RuntimeException("boom"));

        RecordingUnitResource data = service.buildMobileDetail("1026", personDto, SCOPE, null, "fr");

        assertThat(((TextFieldAnswer) data.getAnswers().get("80")).value()).isNull();
    }

    @Test
    void buildFindMobilierForm_withCustomForm_returnsAnswersFromResponse() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(10L);
        ConceptDTO type = new ConceptDTO();
        type.setId(9L);
        SpecimenDTO spec = new SpecimenDTO();
        spec.setId(8L);
        spec.setCreatedByInstitution(inst);
        spec.setType(type);
        FindResource expected = new FindResource();

        CustomFieldText textField = new CustomFieldText();
        textField.setId(90L);
        textField.setLabel("Matière");
        textField.setIsSystemField(false);
        FormUiDto formUiDto = formUiDtoWithOneField(textField);

        CustomFieldAnswerTextViewModel answerVm = new CustomFieldAnswerTextViewModel();
        CustomFormResponseViewModel responseVm = new CustomFormResponseViewModel();
        responseVm.setAnswers(Map.of(textField, answerVm));

        when(specimenService.findAccessibleByKey("8", SCOPE)).thenReturn(Optional.of(spec));
        when(findOpenApiMapper.toResource(spec)).thenReturn(expected);
        when(effectiveFormResolver.resolveEffectiveForm(any(), eq(ConfigurableTable.MOBILIER), any())).thenReturn(formUiDto);
        when(formService.initOrReuseResponse(isNull(), same(spec), any(FieldSource.class), eq(true))).thenReturn(responseVm);
        when(formService.readAnswerValueForApi(same(answerVm))).thenReturn("silex");

        FindResource data = service.buildFindMobilierForm("8", personDto, SCOPE, "fr");

        assertThat(data).isSameAs(expected);
        assertThat(((TextFieldAnswer) data.getAnswers().get("90")).value()).isEqualTo("silex");
    }

    @Test
    void buildFindMobilierForm_whenInitThrows_fallsBackToNullAnswers() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(10L);
        ConceptDTO type = new ConceptDTO();
        type.setId(9L);
        SpecimenDTO spec = new SpecimenDTO();
        spec.setId(8L);
        spec.setCreatedByInstitution(inst);
        spec.setType(type);
        FindResource expected = new FindResource();

        CustomFieldText textField = new CustomFieldText();
        textField.setId(91L);
        textField.setLabel("Matière");
        textField.setIsSystemField(false);
        FormUiDto formUiDto = formUiDtoWithOneField(textField);

        when(specimenService.findAccessibleByKey("8", SCOPE)).thenReturn(Optional.of(spec));
        when(findOpenApiMapper.toResource(spec)).thenReturn(expected);
        when(effectiveFormResolver.resolveEffectiveForm(any(), eq(ConfigurableTable.MOBILIER), any())).thenReturn(formUiDto);
        when(formService.initOrReuseResponse(isNull(), same(spec), any(FieldSource.class), eq(true)))
                .thenThrow(new RuntimeException("boom"));

        FindResource data = service.buildFindMobilierForm("8", personDto, SCOPE, "fr");

        assertThat(data).isSameAs(expected);
        assertThat(((TextFieldAnswer) data.getAnswers().get("91")).value()).isNull();
    }

    @Test
    void buildProjectRecordingUnitTypeSettings_projectWithoutOrganization_throws400() {
        ActionUnitDTO au = new ActionUnitDTO();
        au.setId(5L);
        when(actionUnitService.findAccessibleProjectByKey("5", SCOPE))
                .thenReturn(new AccessibleProjectForApi(au, 0, 0));

        assertThatThrownBy(() -> service.buildProjectRecordingUnitTypeSettings("5", personDto, SCOPE, "fr"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
    }

    @Test
    void buildProjectRecordingUnitTypeSettings_returnsEachConfiguredTypeWithItsForm() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(10L);
        ActionUnitDTO au = new ActionUnitDTO();
        au.setId(5L);
        au.setCreatedByInstitution(inst);
        when(actionUnitService.findAccessibleProjectByKey("5", SCOPE))
                .thenReturn(new AccessibleProjectForApi(au, 0, 0));
        when(effectiveFormResolver.resolveEffectiveForm(eq(5L), eq(ConfigurableTable.UE), isNull()))
                .thenReturn(new FormUiDto());

        Concept concept = new Concept();
        concept.setId(42L);
        FormConfig typedIdentifierConfig = new FormConfig();
        typedIdentifierConfig.setIdentifierFormat("T-{NUM_UE:000}");
        typedIdentifierConfig.setMinCode(10);
        typedIdentifierConfig.setMaxCode(500);
        when(tableFieldConfigService.resolveIdentifierConfig(5L, ConfigurableTable.UE, 42L))
                .thenReturn(typedIdentifierConfig);
        when(tableFieldConfigService.listConfiguredTypeConcepts(5L, ConfigurableTable.UE)).thenReturn(List.of(concept));
        ConceptDTO typeDto = new ConceptDTO();
        typeDto.setId(42L);
        when(conceptMapper.convert(concept)).thenReturn(typeDto);

        CustomFieldText field = new CustomFieldText();
        field.setId(43L);
        field.setLabel("Champ");
        field.setIsSystemField(false);
        when(effectiveFormResolver.resolveEffectiveForm(5L, ConfigurableTable.UE, 42L))
                .thenReturn(formUiDtoWithOneField(field));

        ProjectRecordingUnitTypeListResponse response =
                service.buildProjectRecordingUnitTypeSettings("5", personDto, SCOPE, "fr");

        // the catalog is the union of the types' fields
        assertThat(response.getFields()).containsOnlyKeys("43");
        assertThat(response.getData()).hasSize(1);
        assertThat(response.getData().get(0).getId()).isEqualTo("42");
        assertThat(response.getData().get(0).getIdentifierConfig().getIdentifierFormat())
                .isEqualTo("T-{NUM_UE:000}");
        assertThat(response.getData().get(0).getFields()).containsKey("43");
    }

    @Test
    void buildProjectRecordingUnitTypeSettings_typeConceptCarriesWhatAConceptSuggestionShows() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(10L);
        ActionUnitDTO au = new ActionUnitDTO();
        au.setId(5L);
        au.setCreatedByInstitution(inst);
        when(actionUnitService.findAccessibleProjectByKey("5", SCOPE))
                .thenReturn(new AccessibleProjectForApi(au, 0, 0));
        when(effectiveFormResolver.resolveEffectiveForm(eq(5L), eq(ConfigurableTable.UE), any()))
                .thenReturn(new FormUiDto());
        when(tableFieldConfigService.resolveIdentifierConfig(5L, ConfigurableTable.UE, 42L)).thenReturn(new FormConfig());

        Concept concept = new Concept();
        concept.setId(42L);
        when(tableFieldConfigService.listConfiguredTypeConcepts(5L, ConfigurableTable.UE)).thenReturn(List.of(concept));
        fr.siamois.dto.entity.vocabulary.VocabularyDTO vocabulary = new fr.siamois.dto.entity.vocabulary.VocabularyDTO();
        vocabulary.setBaseUri("https://thesaurus.mom.fr");
        vocabulary.setExternalVocabularyId("th1");
        ConceptDTO typeDto = new ConceptDTO();
        typeDto.setId(42L);
        typeDto.setExternalId("1234");
        typeDto.setVocabulary(vocabulary);
        when(conceptMapper.convert(concept)).thenReturn(typeDto);
        fr.siamois.dto.entity.vocabulary.ConceptPrefLabelDTO label = new fr.siamois.dto.entity.vocabulary.ConceptPrefLabelDTO();
        label.setConcept(typeDto);
        label.setLabel("Couche");
        label.setLangCode("fr");
        when(conceptDescriptionService.describeAll(List.of(concept), "fr")).thenReturn(Map.of(42L,
                new ConceptAutocompleteDTO(label, "Couche", List.of("US", "Strate"), "Une couche", "Unité > Dépôt")));

        ProjectRecordingUnitTypeListResponse response =
                service.buildProjectRecordingUnitTypeSettings("5", personDto, SCOPE, "fr");

        fr.siamois.ui.api.openapi.v1.resource.concept.ResolvedConceptResource typeConcept = response.getData().get(0).getConcept();
        assertThat(typeConcept.getId()).isEqualTo("42");
        assertThat(typeConcept.getResolvedLabel()).isEqualTo("Couche");
        assertThat(typeConcept.getAltLabels()).containsExactly("US", "Strate");
        assertThat(typeConcept.getDefinition()).isEqualTo("Une couche");
        assertThat(typeConcept.getParents()).isEqualTo("Unité > Dépôt");
        assertThat(typeConcept.getThesaurusUrl()).isEqualTo("https://thesaurus.mom.fr/?idc=1234&idt=th1");
    }

    @Test
    void buildProjectRecordingUnitTypeSettings_baseFieldsAreInTheCatalog() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(10L);
        ActionUnitDTO au = new ActionUnitDTO();
        au.setId(5L);
        au.setCreatedByInstitution(inst);
        when(actionUnitService.findAccessibleProjectByKey("5", SCOPE))
                .thenReturn(new AccessibleProjectForApi(au, 0, 0));

        CustomFieldText defaultField = new CustomFieldText();
        defaultField.setId(45L);
        defaultField.setLabel("Champ par défaut");
        defaultField.setIsSystemField(true);
        when(effectiveFormResolver.resolveEffectiveForm(eq(5L), eq(ConfigurableTable.UE), isNull()))
                .thenReturn(formUiDtoWithOneField(defaultField));

        when(tableFieldConfigService.listConfiguredTypeConcepts(5L, ConfigurableTable.UE)).thenReturn(List.of());

        ProjectRecordingUnitTypeListResponse response =
                service.buildProjectRecordingUnitTypeSettings("5", personDto, SCOPE, "fr");

        assertThat(response.getFields()).containsKey("45");
        assertThat(response.getData()).isEmpty();
    }

    @Test
    void buildProjectRecordingUnitTypeSettings_exposesTableColumnDefaultsFromTheSharedSource() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(10L);
        ActionUnitDTO au = new ActionUnitDTO();
        au.setId(5L);
        au.setCreatedByInstitution(inst);
        when(actionUnitService.findAccessibleProjectByKey("5", SCOPE))
                .thenReturn(new AccessibleProjectForApi(au, 0, 0));
        when(effectiveFormResolver.resolveEffectiveForm(eq(5L), eq(ConfigurableTable.UE), isNull()))
                .thenReturn(new FormUiDto());
        when(tableFieldConfigService.listConfiguredTypeConcepts(5L, ConfigurableTable.UE)).thenReturn(List.of());

        ProjectRecordingUnitTypeListResponse response =
                service.buildProjectRecordingUnitTypeSettings("5", personDto, SCOPE, "fr");

        List<fr.siamois.ui.api.openapi.v1.resource.project.ProjectTableColumnResource> tableColumns =
                response.getTableColumns();
        assertThat(tableColumns).hasSize(fr.siamois.ui.table.definitions.RecordingUnitTableColumnDefaults.columns().size());
        assertThat(tableColumns)
                .filteredOn(fr.siamois.ui.api.openapi.v1.resource.project.ProjectTableColumnResource::visible)
                .extracting(fr.siamois.ui.api.openapi.v1.resource.project.ProjectTableColumnResource::columnId)
                .containsExactlyInAnyOrder("isPartOf", "contains", "anterior", "posterior", "synchronous", "specimen", "action", "type", "phases",
                        "spatial", "author");
        assertThat(tableColumns)
                .extracting(fr.siamois.ui.api.openapi.v1.resource.project.ProjectTableColumnResource::columnId)
                .doesNotHaveDuplicates();
        assertThat(tableColumns.get(0).order()).isZero();
        assertThat(tableColumns.get(tableColumns.size() - 1).order()).isEqualTo(tableColumns.size() - 1);
    }

    @Test
    void buildProjectRecordingUnitTypeSettings_rootFieldsIsUnionOfDefaultAndPerTypeFields_typeOverrideWins() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(10L);
        ActionUnitDTO au = new ActionUnitDTO();
        au.setId(5L);
        au.setCreatedByInstitution(inst);
        when(actionUnitService.findAccessibleProjectByKey("5", SCOPE))
                .thenReturn(new AccessibleProjectForApi(au, 0, 0));

        // A field present only on the default form.
        CustomFieldText defaultOnlyField = new CustomFieldText();
        defaultOnlyField.setId(45L);
        defaultOnlyField.setLabel("Champ par défaut");
        defaultOnlyField.setIsSystemField(true);
        when(effectiveFormResolver.resolveEffectiveForm(eq(5L), eq(ConfigurableTable.UE), isNull()))
                .thenReturn(formUiDtoWithOneField(defaultOnlyField));

        Concept concept = new Concept();
        concept.setId(42L);
        when(tableFieldConfigService.listConfiguredTypeConcepts(5L, ConfigurableTable.UE)).thenReturn(List.of(concept));
        ConceptDTO typeDto = new ConceptDTO();
        typeDto.setId(42L);
        when(conceptMapper.convert(concept)).thenReturn(typeDto);

        // The same field id, relabeled by the type's own effective form — the type's version must win
        // at the root, and a field present ONLY on this type must still surface at the root.
        CustomFieldText overriddenField = new CustomFieldText();
        overriddenField.setId(45L);
        overriddenField.setLabel("Champ par défaut (redéfini par le type)");
        overriddenField.setIsSystemField(true);
        CustomFieldText typeOnlyField = new CustomFieldText();
        typeOnlyField.setId(46L);
        typeOnlyField.setLabel("Champ propre au type");
        typeOnlyField.setIsSystemField(true);
        when(effectiveFormResolver.resolveEffectiveForm(5L, ConfigurableTable.UE, 42L))
                .thenReturn(formUiDtoWithFields(overriddenField, typeOnlyField));

        ProjectRecordingUnitTypeListResponse response =
                service.buildProjectRecordingUnitTypeSettings("5", personDto, SCOPE, "fr");

        assertThat(response.getFields()).containsKey("45");
        assertThat(response.getFields()).containsKey("46");
        assertThat(response.getFields().get("45").label()).isEqualTo("Champ par défaut (redéfini par le type)");
    }

    @Test
    void buildProjectRecordingUnitTypeSettings_vocabularyFieldSaysWhereItsListComesFromPerType_andNotInTheRootCatalog() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(10L);
        ActionUnitDTO au = new ActionUnitDTO();
        au.setId(5L);
        au.setCreatedByInstitution(inst);
        when(actionUnitService.findAccessibleProjectByKey("5", SCOPE))
                .thenReturn(new AccessibleProjectForApi(au, 0, 0));
        when(effectiveFormResolver.resolveEffectiveForm(eq(5L), eq(ConfigurableTable.UE), isNull()))
                .thenReturn(new FormUiDto());

        Concept concept = new Concept();
        concept.setId(42L);
        when(tableFieldConfigService.listConfiguredTypeConcepts(5L, ConfigurableTable.UE)).thenReturn(List.of(concept));
        ConceptDTO typeDto = new ConceptDTO();
        typeDto.setId(42L);
        when(conceptMapper.convert(concept)).thenReturn(typeDto);

        CustomFieldSelectOneFromFieldCode field = new CustomFieldSelectOneFromFieldCode();
        field.setId(43L);
        field.setLabel("Matière");
        field.setIsSystemField(false);
        field.setFieldCode("SIARU.MATIERE");
        when(effectiveFormResolver.resolveEffectiveForm(5L, ConfigurableTable.UE, 42L))
                .thenReturn(formUiDtoWithOneField(field));
        when(fieldConfigurationService.describeVocabularies(List.of(field), 5L, 42L)).thenReturn(Map.of(43L,
                new FieldVocabularyConfig(FieldVocabularyConfig.Kind.BRANCH, null, 99L, null,
                        VocabularyMode.FOLLOW, Map.of(101L, ConceptState.DISABLED))));

        ProjectRecordingUnitTypeListResponse response =
                service.buildProjectRecordingUnitTypeSettings("5", personDto, SCOPE, "fr");

        FieldResource.Vocabulary vocabulary = response.getData().get(0).getFields().get("43").vocabulary();
        assertThat(vocabulary.source()).isEqualTo(new FieldResource.Source("BRANCH", null, "99", null));
        assertThat(vocabulary.mode()).isEqualTo("FOLLOW");
        assertThat(vocabulary.excludedConceptIds()).containsExactly("101");
        // the root catalog is the union of the types: a vocabulary can differ per type, so it is left out
        assertThat(response.getFields().get("43").vocabulary()).isNull();
    }

    @Test
    void buildProjectFindTypeSettings_projectWithoutOrganization_throws400() {
        ActionUnitDTO au = new ActionUnitDTO();
        au.setId(5L);
        when(actionUnitService.findAccessibleProjectByKey("5", SCOPE))
                .thenReturn(new AccessibleProjectForApi(au, 0, 0));

        assertThatThrownBy(() -> service.buildProjectFindTypeSettings("5", personDto, SCOPE, "fr"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
    }

    @Test
    void buildProjectFindTypeSettings_catalogHoldsTheBaseFields() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(10L);
        ActionUnitDTO au = new ActionUnitDTO();
        au.setId(5L);
        au.setCreatedByInstitution(inst);
        when(actionUnitService.findAccessibleProjectByKey("5", SCOPE))
                .thenReturn(new AccessibleProjectForApi(au, 0, 0));

        CustomFieldText field = new CustomFieldText();
        field.setId(44L);
        field.setLabel("Champ mobilier");
        field.setIsSystemField(true);
        when(effectiveFormResolver.resolveEffectiveForm(eq(5L), eq(ConfigurableTable.MOBILIER), isNull()))
                .thenReturn(formUiDtoWithOneField(field));

        when(tableFieldConfigService.listConfiguredTypeConcepts(5L, ConfigurableTable.MOBILIER)).thenReturn(List.of());

        ProjectFindTypeListResponse response = service.buildProjectFindTypeSettings("5", personDto, SCOPE, "fr");

        assertThat(response.getFields()).containsKey("44");
        assertThat(response.getData()).isEmpty();
    }

    @Test
    void buildProjectFindTypeSettings_returnsEachConfiguredTypeWithItsForm() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(10L);
        ActionUnitDTO au = new ActionUnitDTO();
        au.setId(5L);
        au.setCreatedByInstitution(inst);
        when(actionUnitService.findAccessibleProjectByKey("5", SCOPE))
                .thenReturn(new AccessibleProjectForApi(au, 0, 0));
        when(effectiveFormResolver.resolveEffectiveForm(eq(5L), eq(ConfigurableTable.MOBILIER), isNull()))
                .thenReturn(new FormUiDto());

        Concept concept = new Concept();
        concept.setId(42L);
        FormConfig typedIdentifierConfig = new FormConfig();
        typedIdentifierConfig.setIdentifierFormat("M-{NUM_MOBILIER:000}");
        typedIdentifierConfig.setMinCode(10);
        typedIdentifierConfig.setMaxCode(500);
        when(tableFieldConfigService.resolveIdentifierConfig(5L, ConfigurableTable.MOBILIER, 42L))
                .thenReturn(typedIdentifierConfig);
        when(tableFieldConfigService.listConfiguredTypeConcepts(5L, ConfigurableTable.MOBILIER)).thenReturn(List.of(concept));
        ConceptDTO typeDto = new ConceptDTO();
        typeDto.setId(42L);
        when(conceptMapper.convert(concept)).thenReturn(typeDto);

        CustomFieldText field = new CustomFieldText();
        field.setId(46L);
        field.setLabel("Champ mobilier");
        field.setIsSystemField(false);
        when(effectiveFormResolver.resolveEffectiveForm(5L, ConfigurableTable.MOBILIER, 42L))
                .thenReturn(formUiDtoWithOneField(field));

        ProjectFindTypeListResponse response = service.buildProjectFindTypeSettings("5", personDto, SCOPE, "fr");

        assertThat(response.getFields()).containsOnlyKeys("46");
        assertThat(response.getData()).hasSize(1);
        assertThat(response.getData().get(0).getId()).isEqualTo("42");
        assertThat(response.getData().get(0).getIdentifierConfig().getIdentifierFormat())
                .isEqualTo("M-{NUM_MOBILIER:000}");
        assertThat(response.getData().get(0).getFields()).containsKey("46");
    }

    @Test
    void buildProjectPhaseTypeSettings_projectWithoutOrganization_throws400() {
        ActionUnitDTO au = new ActionUnitDTO();
        au.setId(5L);
        when(actionUnitService.findAccessibleProjectByKey("5", SCOPE))
                .thenReturn(new AccessibleProjectForApi(au, 0, 0));

        assertThatThrownBy(() -> service.buildProjectPhaseTypeSettings("5", personDto, SCOPE, "fr"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
    }

    @Test
    void buildProjectPhaseTypeSettings_returnsEachConfiguredTypeWithItsForm() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(10L);
        ActionUnitDTO au = new ActionUnitDTO();
        au.setId(5L);
        au.setCreatedByInstitution(inst);
        when(actionUnitService.findAccessibleProjectByKey("5", SCOPE))
                .thenReturn(new AccessibleProjectForApi(au, 0, 0));

        CustomFieldText defaultField = new CustomFieldText();
        defaultField.setId(44L);
        defaultField.setLabel("Champ par défaut");
        defaultField.setIsSystemField(true);
        when(effectiveFormResolver.resolveEffectiveForm(eq(5L), eq(ConfigurableTable.PHASE), isNull()))
                .thenReturn(formUiDtoWithOneField(defaultField));

        Concept concept = new Concept();
        concept.setId(42L);
        when(tableFieldConfigService.listConfiguredTypeConcepts(5L, ConfigurableTable.PHASE)).thenReturn(List.of(concept));
        ConceptDTO typeDto = new ConceptDTO();
        typeDto.setId(42L);
        when(conceptMapper.convert(concept)).thenReturn(typeDto);
        CustomFieldText typeField = new CustomFieldText();
        typeField.setId(46L);
        typeField.setLabel("Champ du type");
        typeField.setIsSystemField(true);
        when(effectiveFormResolver.resolveEffectiveForm(5L, ConfigurableTable.PHASE, 42L))
                .thenReturn(formUiDtoWithOneField(typeField));

        ProjectPhaseTypeListResponse response = service.buildProjectPhaseTypeSettings("5", personDto, SCOPE, "fr");

        assertThat(response.getFields()).containsKey("44");
        assertThat(response.getData()).hasSize(1);
        assertThat(response.getData().get(0).getId()).isEqualTo("42");
        assertThat(response.getData().get(0).getFields()).containsKey("46");
    }

    @Test
    void buildProjectDocumentTypeSettings_projectWithoutOrganization_throws400() {
        ActionUnitDTO au = new ActionUnitDTO();
        au.setId(5L);
        when(actionUnitService.findAccessibleProjectByKey("5", SCOPE))
                .thenReturn(new AccessibleProjectForApi(au, 0, 0));

        assertThatThrownBy(() -> service.buildProjectDocumentTypeSettings("5", personDto, SCOPE, "fr"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
    }

    @Test
    void buildProjectDocumentTypeSettings_returnsEachTypeWithItsForm() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(10L);
        ActionUnitDTO au = new ActionUnitDTO();
        au.setId(5L);
        au.setCreatedByInstitution(inst);
        when(actionUnitService.findAccessibleProjectByKey("5", SCOPE))
                .thenReturn(new AccessibleProjectForApi(au, 0, 0));
        when(tableFieldConfigService.isTypeFieldConfigured(5L, ConfigurableTable.DOCUMENT)).thenReturn(true);

        CustomFieldText defaultField = new CustomFieldText();
        defaultField.setId(44L);
        defaultField.setLabel("Champ par défaut");
        defaultField.setIsSystemField(true);
        when(effectiveFormResolver.resolveEffectiveForm(eq(5L), eq(ConfigurableTable.DOCUMENT), isNull()))
                .thenReturn(formUiDtoWithOneField(defaultField));

        Concept concept = new Concept();
        concept.setId(42L);
        when(tableFieldConfigService.listConfiguredTypeConcepts(5L, ConfigurableTable.DOCUMENT)).thenReturn(List.of(concept));
        ConceptDTO typeDto = new ConceptDTO();
        typeDto.setId(42L);
        when(conceptMapper.convert(concept)).thenReturn(typeDto);
        CustomFieldText typeField = new CustomFieldText();
        typeField.setId(46L);
        typeField.setLabel("Champ de la catégorie");
        typeField.setIsSystemField(true);
        when(effectiveFormResolver.resolveEffectiveForm(5L, ConfigurableTable.DOCUMENT, 42L))
                .thenReturn(formUiDtoWithOneField(typeField));

        var response = service.buildProjectDocumentTypeSettings("5", personDto, SCOPE, "fr");

        assertThat(response.getFields()).containsKey("44");
        assertThat(response.getData()).hasSize(1);
        assertThat(response.getData().get(0).getId()).isEqualTo("42");
        assertThat(response.getData().get(0).getFields()).containsKey("46");
    }

    // Documents come before an institution's thesaurus declares the type field: no type, no stored
    // identifier format, the seed layout as the form — and no failure.
    @Test
    void buildProjectDocumentTypeSettings_withoutTheTypeField_fallsBackToTheSeedLayout() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(10L);
        ActionUnitDTO au = new ActionUnitDTO();
        au.setId(5L);
        au.setCreatedByInstitution(inst);
        when(actionUnitService.findAccessibleProjectByKey("5", SCOPE))
                .thenReturn(new AccessibleProjectForApi(au, 0, 0));
        when(tableFieldConfigService.isTypeFieldConfigured(5L, ConfigurableTable.DOCUMENT)).thenReturn(false);
        CustomFieldText seedField = new CustomFieldText();
        seedField.setId(48L);
        seedField.setLabel("Champ du modèle");
        seedField.setIsSystemField(true);
        when(effectiveFormResolver.resolveEffectiveForm(isNull(), eq(ConfigurableTable.DOCUMENT), isNull()))
                .thenReturn(formUiDtoWithOneField(seedField));

        var response = service.buildProjectDocumentTypeSettings("5", personDto, SCOPE, "fr");

        assertThat(response.getData()).isEmpty();
        assertThat(response.getFields()).containsKey("48");
        verify(tableFieldConfigService, never()).listConfiguredTypeConcepts(any(), eq(ConfigurableTable.DOCUMENT));
    }

    @Test
    void buildProjectContainerTypeSettings_projectWithoutOrganization_throws400() {
        ActionUnitDTO au = new ActionUnitDTO();
        au.setId(5L);
        when(actionUnitService.findAccessibleProjectByKey("5", SCOPE))
                .thenReturn(new AccessibleProjectForApi(au, 0, 0));

        assertThatThrownBy(() -> service.buildProjectContainerTypeSettings("5", personDto, SCOPE, "fr"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
    }

    @Test
    void buildProjectContainerTypeSettings_returnsEachConfiguredTypeWithItsForm() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(10L);
        ActionUnitDTO au = new ActionUnitDTO();
        au.setId(5L);
        au.setCreatedByInstitution(inst);
        when(actionUnitService.findAccessibleProjectByKey("5", SCOPE))
                .thenReturn(new AccessibleProjectForApi(au, 0, 0));

        CustomFieldText defaultField = new CustomFieldText();
        defaultField.setId(44L);
        defaultField.setLabel("Champ par défaut");
        defaultField.setIsSystemField(true);
        when(effectiveFormResolver.resolveEffectiveForm(eq(5L), eq(ConfigurableTable.CONTENANT), isNull()))
                .thenReturn(formUiDtoWithOneField(defaultField));

        Concept concept = new Concept();
        concept.setId(42L);
        when(tableFieldConfigService.listConfiguredTypeConcepts(5L, ConfigurableTable.CONTENANT)).thenReturn(List.of(concept));
        ConceptDTO typeDto = new ConceptDTO();
        typeDto.setId(42L);
        when(conceptMapper.convert(concept)).thenReturn(typeDto);
        CustomFieldText typeField = new CustomFieldText();
        typeField.setId(46L);
        typeField.setLabel("Champ du type");
        typeField.setIsSystemField(true);
        when(effectiveFormResolver.resolveEffectiveForm(5L, ConfigurableTable.CONTENANT, 42L))
                .thenReturn(formUiDtoWithOneField(typeField));

        ProjectContainerTypeListResponse response = service.buildProjectContainerTypeSettings("5", personDto, SCOPE, "fr");

        assertThat(response.getFields()).containsKey("44");
        assertThat(response.getData()).hasSize(1);
        assertThat(response.getData().get(0).getId()).isEqualTo("42");
        assertThat(response.getData().get(0).getFields()).containsKey("46");
    }

    @Test
    void buildProjectStudyTypeSettings_projectWithoutOrganization_throws400() {
        ActionUnitDTO au = new ActionUnitDTO();
        au.setId(5L);
        when(actionUnitService.findAccessibleProjectByKey("5", SCOPE))
                .thenReturn(new AccessibleProjectForApi(au, 0, 0));

        assertThatThrownBy(() -> service.buildProjectStudyTypeSettings("5", personDto, SCOPE, "fr"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
    }

    @Test
    void buildProjectStudyTypeSettings_returnsEachConfiguredTypeWithItsForm() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(10L);
        ActionUnitDTO au = new ActionUnitDTO();
        au.setId(5L);
        au.setCreatedByInstitution(inst);
        when(actionUnitService.findAccessibleProjectByKey("5", SCOPE))
                .thenReturn(new AccessibleProjectForApi(au, 0, 0));

        CustomFieldText defaultField = new CustomFieldText();
        defaultField.setId(-806L);
        defaultField.setLabel("Champ par défaut");
        defaultField.setIsSystemField(true);
        when(effectiveFormResolver.resolveEffectiveForm(eq(5L), eq(ConfigurableTable.STUDY), isNull()))
                .thenReturn(formUiDtoWithOneField(defaultField));

        Concept concept = new Concept();
        concept.setId(42L);
        when(tableFieldConfigService.listConfiguredTypeConcepts(5L, ConfigurableTable.STUDY)).thenReturn(List.of(concept));
        ConceptDTO typeDto = new ConceptDTO();
        typeDto.setId(42L);
        when(conceptMapper.convert(concept)).thenReturn(typeDto);
        CustomFieldText typeField = new CustomFieldText();
        typeField.setId(-807L);
        typeField.setLabel("Champ du type");
        typeField.setIsSystemField(true);
        when(effectiveFormResolver.resolveEffectiveForm(5L, ConfigurableTable.STUDY, 42L))
                .thenReturn(formUiDtoWithOneField(typeField));

        fr.siamois.ui.api.openapi.v1.response.project.type.ProjectStudyTypeListResponse response =
                service.buildProjectStudyTypeSettings("5", personDto, SCOPE, "fr");

        assertThat(response.getFields()).containsKey("-806");
        assertThat(response.getData()).hasSize(1);
        assertThat(response.getData().get(0).getId()).isEqualTo("42");
        assertThat(response.getData().get(0).getFields()).containsKey("-807");
    }

    @Test
    void addExistingParent_linksUnitsAndReturnsRelations() {
        RecordingUnit childEntity = new RecordingUnit();
        childEntity.setId(6L);
        RecordingUnitDTO childDto = new RecordingUnitDTO();
        childDto.setId(6L);
        InstitutionDTO institution = new InstitutionDTO();
        institution.setId(10L);
        childDto.setCreatedByInstitution(institution);
        when(recordingUnitService.findAccessibleRecordingUnitWithEntity(eq("6"), eq(SCOPE), isNull()))
                .thenReturn(new RecordingUnitService.AccessibleRecordingUnit(childEntity, childDto));
        when(profilePermissionService.hasRecordingUnitWritePermission(any(UserInfo.class), eq(childDto))).thenReturn(true);
        when(recordingUnitService.requireAccessibleRecordingUnitByPrimaryKey(88L, SCOPE)).thenReturn(new RecordingUnitDTO());

        service.addExistingParent("6", 88L, personDto, SCOPE);

        verify(recordingUnitService).addHierarchyChild(88L, 6L);
    }

    @Test
    void addExistingParent_withoutWritePermission_throws403() {
        RecordingUnit childEntity = new RecordingUnit();
        childEntity.setId(6L);
        RecordingUnitDTO childDto = new RecordingUnitDTO();
        childDto.setId(6L);
        InstitutionDTO institution = new InstitutionDTO();
        institution.setId(10L);
        childDto.setCreatedByInstitution(institution);
        when(recordingUnitService.findAccessibleRecordingUnitWithEntity(eq("6"), eq(SCOPE), isNull()))
                .thenReturn(new RecordingUnitService.AccessibleRecordingUnit(childEntity, childDto));
        when(profilePermissionService.hasRecordingUnitWritePermission(any(UserInfo.class), eq(childDto))).thenReturn(false);

        assertThatThrownBy(() -> service.addExistingParent("6", 88L, personDto, SCOPE))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN));

        verify(recordingUnitService, never()).addHierarchyChild(any(Long.class), any(Long.class));
    }

    @Test
    void removeExistingChild_unlinksUnits() {
        RecordingUnit parentEntity = new RecordingUnit();
        parentEntity.setId(5L);
        RecordingUnitDTO parentDto = new RecordingUnitDTO();
        parentDto.setId(5L);
        InstitutionDTO institution = new InstitutionDTO();
        institution.setId(10L);
        parentDto.setCreatedByInstitution(institution);
        when(recordingUnitService.findAccessibleRecordingUnitWithEntity(eq("5"), eq(SCOPE), isNull()))
                .thenReturn(new RecordingUnitService.AccessibleRecordingUnit(parentEntity, parentDto));
        when(profilePermissionService.hasRecordingUnitWritePermission(any(UserInfo.class), eq(parentDto))).thenReturn(true);
        when(recordingUnitService.requireAccessibleRecordingUnitByPrimaryKey(99L, SCOPE)).thenReturn(new RecordingUnitDTO());

        service.removeExistingChild("5", 99L, personDto, SCOPE);

        verify(recordingUnitService).removeHierarchyChild(5L, 99L);
    }

    @Test
    void removeExistingChild_illegalArgument_throws400() {
        RecordingUnit parentEntity = new RecordingUnit();
        parentEntity.setId(5L);
        RecordingUnitDTO parentDto = new RecordingUnitDTO();
        parentDto.setId(5L);
        InstitutionDTO institution = new InstitutionDTO();
        institution.setId(10L);
        parentDto.setCreatedByInstitution(institution);
        when(recordingUnitService.findAccessibleRecordingUnitWithEntity(eq("5"), eq(SCOPE), isNull()))
                .thenReturn(new RecordingUnitService.AccessibleRecordingUnit(parentEntity, parentDto));
        when(profilePermissionService.hasRecordingUnitWritePermission(any(UserInfo.class), eq(parentDto))).thenReturn(true);
        when(recordingUnitService.requireAccessibleRecordingUnitByPrimaryKey(99L, SCOPE)).thenReturn(new RecordingUnitDTO());
        doThrow(new IllegalArgumentException("bad")).when(recordingUnitService).removeHierarchyChild(5L, 99L);

        assertThatThrownBy(() -> service.removeExistingChild("5", 99L, personDto, SCOPE))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
    }

    @Test
    void removeExistingParent_unlinksUnits() {
        RecordingUnit childEntity = new RecordingUnit();
        childEntity.setId(6L);
        RecordingUnitDTO childDto = new RecordingUnitDTO();
        childDto.setId(6L);
        InstitutionDTO institution = new InstitutionDTO();
        institution.setId(10L);
        childDto.setCreatedByInstitution(institution);
        when(recordingUnitService.findAccessibleRecordingUnitWithEntity(eq("6"), eq(SCOPE), isNull()))
                .thenReturn(new RecordingUnitService.AccessibleRecordingUnit(childEntity, childDto));
        when(profilePermissionService.hasRecordingUnitWritePermission(any(UserInfo.class), eq(childDto))).thenReturn(true);
        when(recordingUnitService.requireAccessibleRecordingUnitByPrimaryKey(88L, SCOPE)).thenReturn(new RecordingUnitDTO());

        service.removeExistingParent("6", 88L, personDto, SCOPE);

        verify(recordingUnitService).removeHierarchyChild(88L, 6L);
    }

    @Test
    void removeExistingParent_conflict_throws409() {
        RecordingUnit childEntity = new RecordingUnit();
        childEntity.setId(6L);
        RecordingUnitDTO childDto = new RecordingUnitDTO();
        childDto.setId(6L);
        InstitutionDTO institution = new InstitutionDTO();
        institution.setId(10L);
        childDto.setCreatedByInstitution(institution);
        when(recordingUnitService.findAccessibleRecordingUnitWithEntity(eq("6"), eq(SCOPE), isNull()))
                .thenReturn(new RecordingUnitService.AccessibleRecordingUnit(childEntity, childDto));
        when(profilePermissionService.hasRecordingUnitWritePermission(any(UserInfo.class), eq(childDto))).thenReturn(true);
        when(recordingUnitService.requireAccessibleRecordingUnitByPrimaryKey(88L, SCOPE)).thenReturn(new RecordingUnitDTO());
        doThrow(new IllegalStateException("conflict")).when(recordingUnitService).removeHierarchyChild(88L, 6L);

        assertThatThrownBy(() -> service.removeExistingParent("6", 88L, personDto, SCOPE))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
    }

    @Test
    void removeExistingParent_withoutWritePermission_throws403() {
        RecordingUnit childEntity = new RecordingUnit();
        childEntity.setId(6L);
        RecordingUnitDTO childDto = new RecordingUnitDTO();
        childDto.setId(6L);
        InstitutionDTO institution = new InstitutionDTO();
        institution.setId(10L);
        childDto.setCreatedByInstitution(institution);
        when(recordingUnitService.findAccessibleRecordingUnitWithEntity(eq("6"), eq(SCOPE), isNull()))
                .thenReturn(new RecordingUnitService.AccessibleRecordingUnit(childEntity, childDto));
        when(profilePermissionService.hasRecordingUnitWritePermission(any(UserInfo.class), eq(childDto))).thenReturn(false);

        assertThatThrownBy(() -> service.removeExistingParent("6", 88L, personDto, SCOPE))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN));

        verify(recordingUnitService, never()).removeHierarchyChild(any(Long.class), any(Long.class));
    }

    @Test
    void removeExistingChild_withoutWritePermission_throws403() {
        RecordingUnit parentEntity = new RecordingUnit();
        parentEntity.setId(5L);
        RecordingUnitDTO parentDto = new RecordingUnitDTO();
        parentDto.setId(5L);
        InstitutionDTO institution = new InstitutionDTO();
        institution.setId(10L);
        parentDto.setCreatedByInstitution(institution);
        when(recordingUnitService.findAccessibleRecordingUnitWithEntity(eq("5"), eq(SCOPE), isNull()))
                .thenReturn(new RecordingUnitService.AccessibleRecordingUnit(parentEntity, parentDto));
        when(profilePermissionService.hasRecordingUnitWritePermission(any(UserInfo.class), eq(parentDto))).thenReturn(false);

        assertThatThrownBy(() -> service.removeExistingChild("5", 99L, personDto, SCOPE))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN));

        verify(recordingUnitService, never()).removeHierarchyChild(any(Long.class), any(Long.class));
    }

    @Test
    void patchRecordingUnit_coercesActionUnitSelectOne() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(10L);
        ruDto.setCreatedByInstitution(inst);
        ConceptDTO type = new ConceptDTO();
        ruDto.setType(type);

        CustomFieldSelectOneActionUnit auField = new CustomFieldSelectOneActionUnit();
        auField.setId(31L);
        auField.setLabel("Op liée");
        auField.setIsSystemField(false);

        CustomFieldAnswerSelectOneActionUnitViewModel auVm = new CustomFieldAnswerSelectOneActionUnitViewModel();
        CustomFormResponseViewModel responseVm = new CustomFormResponseViewModel();
        responseVm.setAnswers(Map.of(auField, auVm));

        ActionUnitDTO relatedAu = new ActionUnitDTO();
        relatedAu.setId(9L);

        when(recordingUnitService.findAccessibleRecordingUnitWithEntity(any(), any(), any()))
                .thenReturn(new RecordingUnitService.AccessibleRecordingUnit(ruEntity, ruDto));
        when(profilePermissionService.hasRecordingUnitWritePermission(any(), same(ruDto))).thenReturn(true);
        when(effectiveFormResolver.resolveEffectiveForm(any(), any(), any())).thenReturn(formUiDtoWithOneField(auField));
        when(formService.initOrReuseResponse(isNull(), same(ruDto), any(FieldSource.class), eq(true))).thenReturn(responseVm);
        ActionUnit relatedAuEntity = new ActionUnit();
        relatedAuEntity.setId(9L);
        when(actionUnitRepository.findById(9L)).thenReturn(Optional.of(relatedAuEntity));
        when(actionUnitSummaryMapper.convert(relatedAuEntity)).thenReturn(new ActionUnitSummaryDTO(relatedAu));
        when(recordingUnitService.save(same(ruDto), anyMap())).thenReturn(ruDto);
        when(recordingUnitResponseMapper.convert(ruDto)).thenReturn(ruResource);
        when(formService.readAnswerValueForApi(any())).thenReturn(null);

        RecordingUnitPatchRequest request = new RecordingUnitPatchRequest();
        request.setAnswers(Map.of("31", new AnswerInput("9", null)));

        service.patchRecordingUnit("1026", request, personDto, SCOPE, "fr");

        verify(formService).applyTypedValueToAnswer(same(auVm), any());
    }

    @Test
    void patchRecordingUnit_coercesSpatialUnitSelectOne() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(10L);
        ruDto.setCreatedByInstitution(inst);
        ConceptDTO type = new ConceptDTO();
        ruDto.setType(type);

        CustomFieldSelectOneSpatialUnit suField = new CustomFieldSelectOneSpatialUnit();
        suField.setId(32L);
        suField.setLabel("Localisation");
        suField.setIsSystemField(false);

        CustomFieldAnswerSelectOneSpatialUnitViewModel suVm = new CustomFieldAnswerSelectOneSpatialUnitViewModel();
        CustomFormResponseViewModel responseVm = new CustomFormResponseViewModel();
        responseVm.setAnswers(Map.of(suField, suVm));

        SpatialUnitDTO spatialUnit = new SpatialUnitDTO();
        spatialUnit.setId(77L);

        when(recordingUnitService.findAccessibleRecordingUnitWithEntity(any(), any(), any()))
                .thenReturn(new RecordingUnitService.AccessibleRecordingUnit(ruEntity, ruDto));
        when(profilePermissionService.hasRecordingUnitWritePermission(any(), same(ruDto))).thenReturn(true);
        when(effectiveFormResolver.resolveEffectiveForm(any(), any(), any())).thenReturn(formUiDtoWithOneField(suField));
        when(formService.initOrReuseResponse(isNull(), same(ruDto), any(FieldSource.class), eq(true))).thenReturn(responseVm);
        SpatialUnit spatialUnitEntity = new SpatialUnit();
        spatialUnitEntity.setId(77L);
        when(spatialUnitRepository.findById(77L)).thenReturn(Optional.of(spatialUnitEntity));
        when(spatialUnitSummaryMapper.convert(spatialUnitEntity)).thenReturn(new SpatialUnitSummaryDTO(spatialUnit));
        when(recordingUnitService.save(same(ruDto), anyMap())).thenReturn(ruDto);
        when(recordingUnitResponseMapper.convert(ruDto)).thenReturn(ruResource);
        when(formService.readAnswerValueForApi(any())).thenReturn(null);

        RecordingUnitPatchRequest request = new RecordingUnitPatchRequest();
        request.setAnswers(Map.of("32", new AnswerInput(77, null)));

        service.patchRecordingUnit("1026", request, personDto, SCOPE, "fr");

        verify(formService).applyTypedValueToAnswer(same(suVm), any());
    }

    @Test
    void patchRecordingUnit_unknownSpatialUnit_throws400() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(10L);
        ruDto.setCreatedByInstitution(inst);
        ConceptDTO type = new ConceptDTO();
        ruDto.setType(type);

        CustomFieldSelectOneSpatialUnit suField = new CustomFieldSelectOneSpatialUnit();
        suField.setId(33L);
        suField.setLabel("Localisation");
        suField.setIsSystemField(false);

        CustomFieldAnswerSelectOneSpatialUnitViewModel suVm = new CustomFieldAnswerSelectOneSpatialUnitViewModel();
        CustomFormResponseViewModel responseVm = new CustomFormResponseViewModel();
        responseVm.setAnswers(Map.of(suField, suVm));

        when(recordingUnitService.findAccessibleRecordingUnitWithEntity(any(), any(), any()))
                .thenReturn(new RecordingUnitService.AccessibleRecordingUnit(ruEntity, ruDto));
        when(profilePermissionService.hasRecordingUnitWritePermission(any(), same(ruDto))).thenReturn(true);
        when(effectiveFormResolver.resolveEffectiveForm(any(), any(), any())).thenReturn(formUiDtoWithOneField(suField));
        when(formService.initOrReuseResponse(isNull(), same(ruDto), any(FieldSource.class), eq(true))).thenReturn(responseVm);
        when(spatialUnitRepository.findById(404L)).thenReturn(Optional.empty());

        RecordingUnitPatchRequest request = new RecordingUnitPatchRequest();
        request.setAnswers(Map.of("33", new AnswerInput(404, null)));

        assertThatThrownBy(() -> service.patchRecordingUnit("1026", request, personDto, SCOPE, "fr"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));

        verify(formService, never()).applyTypedValueToAnswer(same(suVm), any());
    }

    @Test
    void patchRecordingUnit_coercesMeasurementFromNumber_appliesFieldUnit() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(10L);
        ruDto.setCreatedByInstitution(inst);
        ConceptDTO type = new ConceptDTO();
        type.setId(3L);
        ruDto.setType(type);

        CustomFieldMeasurement measurementField = new CustomFieldMeasurement();
        measurementField.setId(70L);
        UnitDefinition fieldUnit = UnitDefinition.builder().id(5L).symbol("m").build();
        measurementField.setUnit(fieldUnit);

        CustomFieldAnswerMeasurementViewModel measurementVm = new CustomFieldAnswerMeasurementViewModel();
        CustomFormResponseViewModel responseVm = new CustomFormResponseViewModel();
        responseVm.setAnswers(Map.of(measurementField, measurementVm));

        UnitDefinitionDTO unitDto = UnitDefinitionDTO.builder().id(5L).symbol("m").build();
        when(unitDefinitionMapper.convert(fieldUnit)).thenReturn(unitDto);

        when(recordingUnitService.findAccessibleRecordingUnitWithEntity(any(), any(), any()))
                .thenReturn(new RecordingUnitService.AccessibleRecordingUnit(ruEntity, ruDto));
        when(profilePermissionService.hasRecordingUnitWritePermission(any(), same(ruDto))).thenReturn(true);
        when(effectiveFormResolver.resolveEffectiveForm(any(), any(), any())).thenReturn(formUiDtoWithOneField(measurementField));
        when(formService.initOrReuseResponse(isNull(), same(ruDto), any(FieldSource.class), eq(true))).thenReturn(responseVm);
        when(recordingUnitService.save(same(ruDto), anyMap())).thenReturn(ruDto);
        when(recordingUnitResponseMapper.convert(ruDto)).thenReturn(ruResource);
        when(formService.readAnswerValueForApi(any())).thenReturn(null);

        RecordingUnitPatchRequest request = new RecordingUnitPatchRequest();
        request.setAnswers(Map.of("70", new AnswerInput(3.5, null)));

        service.patchRecordingUnit("1026", request, personDto, SCOPE, "fr");

        ArgumentCaptor<Object> valueCaptor = ArgumentCaptor.forClass(Object.class);
        verify(formService).applyTypedValueToAnswer(same(measurementVm), valueCaptor.capture());
        MeasurementAnswerDTO coerced = (MeasurementAnswerDTO) valueCaptor.getValue();
        assertThat(coerced.getNumericValue()).isEqualTo(3.5);
        assertThat(coerced.getUnit()).isSameAs(unitDto);
    }

    @Test
    void patchRecordingUnit_coercesMeasurementFromMap_stringNumericAndComment() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(10L);
        ruDto.setCreatedByInstitution(inst);
        ConceptDTO type = new ConceptDTO();
        ruDto.setType(type);

        CustomFieldMeasurement measurementField = new CustomFieldMeasurement();
        measurementField.setId(71L);

        CustomFieldAnswerMeasurementViewModel measurementVm = new CustomFieldAnswerMeasurementViewModel();
        CustomFormResponseViewModel responseVm = new CustomFormResponseViewModel();
        responseVm.setAnswers(Map.of(measurementField, measurementVm));

        when(recordingUnitService.findAccessibleRecordingUnitWithEntity(any(), any(), any()))
                .thenReturn(new RecordingUnitService.AccessibleRecordingUnit(ruEntity, ruDto));
        when(profilePermissionService.hasRecordingUnitWritePermission(any(), same(ruDto))).thenReturn(true);
        when(effectiveFormResolver.resolveEffectiveForm(any(), any(), any())).thenReturn(formUiDtoWithOneField(measurementField));
        when(formService.initOrReuseResponse(isNull(), same(ruDto), any(FieldSource.class), eq(true))).thenReturn(responseVm);
        when(recordingUnitService.save(same(ruDto), anyMap())).thenReturn(ruDto);
        when(recordingUnitResponseMapper.convert(ruDto)).thenReturn(ruResource);
        when(formService.readAnswerValueForApi(any())).thenReturn(null);

        RecordingUnitPatchRequest request = new RecordingUnitPatchRequest();
        request.setAnswers(Map.of("71", new AnswerInput(
                Map.of("numericValue", "1,25", "comment", " ok "), null)));

        service.patchRecordingUnit("1026", request, personDto, SCOPE, "fr");

        ArgumentCaptor<Object> valueCaptor = ArgumentCaptor.forClass(Object.class);
        verify(formService).applyTypedValueToAnswer(same(measurementVm), valueCaptor.capture());
        MeasurementAnswerDTO coerced = (MeasurementAnswerDTO) valueCaptor.getValue();
        assertThat(coerced.getNumericValue()).isEqualTo(1.25);
        assertThat(coerced.getComment()).isEqualTo("ok");
    }

    @Test
    void patchRecordingUnit_measurementInvalidPayload_throws400() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(10L);
        ruDto.setCreatedByInstitution(inst);
        ConceptDTO type = new ConceptDTO();
        ruDto.setType(type);

        CustomFieldMeasurement measurementField = new CustomFieldMeasurement();
        measurementField.setId(72L);

        CustomFieldAnswerMeasurementViewModel measurementVm = new CustomFieldAnswerMeasurementViewModel();
        CustomFormResponseViewModel responseVm = new CustomFormResponseViewModel();
        responseVm.setAnswers(Map.of(measurementField, measurementVm));

        when(recordingUnitService.findAccessibleRecordingUnitWithEntity(any(), any(), any()))
                .thenReturn(new RecordingUnitService.AccessibleRecordingUnit(ruEntity, ruDto));
        when(profilePermissionService.hasRecordingUnitWritePermission(any(), same(ruDto))).thenReturn(true);
        when(effectiveFormResolver.resolveEffectiveForm(any(), any(), any())).thenReturn(formUiDtoWithOneField(measurementField));
        when(formService.initOrReuseResponse(isNull(), same(ruDto), any(FieldSource.class), eq(true))).thenReturn(responseVm);

        RecordingUnitPatchRequest request = new RecordingUnitPatchRequest();
        request.setAnswers(Map.of("72", new AnswerInput("not-a-measure", null)));

        assertThatThrownBy(() -> service.patchRecordingUnit("1026", request, personDto, SCOPE, "fr"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
    }

    @Test
    void patchRecordingUnit_coercesPhaseList_loadsAndMapsPhases() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(10L);
        ruDto.setCreatedByInstitution(inst);
        ConceptDTO type = new ConceptDTO();
        ruDto.setType(type);
        ActionUnitSummaryDTO actionUnit = new ActionUnitSummaryDTO();
        actionUnit.setId(5L);
        ruDto.setActionUnit(actionUnit);

        CustomFieldSelectMultiplePhase phaseField = new CustomFieldSelectMultiplePhase();
        phaseField.setId(80L);

        CustomFieldAnswerSelectMultiplePhaseViewModel phaseVm = new CustomFieldAnswerSelectMultiplePhaseViewModel();
        CustomFormResponseViewModel responseVm = new CustomFormResponseViewModel();
        responseVm.setAnswers(Map.of(phaseField, phaseVm));

        ActionUnit au = new ActionUnit();
        au.setId(5L);
        Phase phase = new Phase();
        phase.setId(11L);
        phase.setActionUnit(au);
        PhaseDTO phaseDto = new PhaseDTO();
        phaseDto.setId(11L);

        when(recordingUnitService.findAccessibleRecordingUnitWithEntity(any(), any(), any()))
                .thenReturn(new RecordingUnitService.AccessibleRecordingUnit(ruEntity, ruDto));
        when(profilePermissionService.hasRecordingUnitWritePermission(any(), same(ruDto))).thenReturn(true);
        when(effectiveFormResolver.resolveEffectiveForm(any(), any(), any())).thenReturn(formUiDtoWithOneField(phaseField));
        when(formService.initOrReuseResponse(isNull(), same(ruDto), any(FieldSource.class), eq(true))).thenReturn(responseVm);
        when(phaseRepository.findById(11L)).thenReturn(Optional.of(phase));
        when(phaseMapper.convert(phase)).thenReturn(phaseDto);
        when(recordingUnitService.save(same(ruDto), anyMap())).thenReturn(ruDto);
        when(recordingUnitResponseMapper.convert(ruDto)).thenReturn(ruResource);
        when(formService.readAnswerValueForApi(any())).thenReturn(null);

        RecordingUnitPatchRequest request = new RecordingUnitPatchRequest();
        request.setAnswers(Map.of("80", new AnswerInput(List.of(Map.of("id", 11)), null)));

        service.patchRecordingUnit("1026", request, personDto, SCOPE, "fr");

        ArgumentCaptor<Object> valueCaptor = ArgumentCaptor.forClass(Object.class);
        verify(formService).applyTypedValueToAnswer(same(phaseVm), valueCaptor.capture());
        @SuppressWarnings("unchecked")
        Set<PhaseDTO> coerced = (Set<PhaseDTO>) valueCaptor.getValue();
        assertThat(coerced).containsExactly(phaseDto);
    }

    @Test
    void patchRecordingUnit_phaseOutsideProject_throws400() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(10L);
        ruDto.setCreatedByInstitution(inst);
        ConceptDTO type = new ConceptDTO();
        ruDto.setType(type);
        ActionUnitSummaryDTO actionUnit = new ActionUnitSummaryDTO();
        actionUnit.setId(5L);
        ruDto.setActionUnit(actionUnit);

        CustomFieldSelectMultiplePhase phaseField = new CustomFieldSelectMultiplePhase();
        phaseField.setId(81L);

        CustomFieldAnswerSelectMultiplePhaseViewModel phaseVm = new CustomFieldAnswerSelectMultiplePhaseViewModel();
        CustomFormResponseViewModel responseVm = new CustomFormResponseViewModel();
        responseVm.setAnswers(Map.of(phaseField, phaseVm));

        ActionUnit otherAu = new ActionUnit();
        otherAu.setId(99L);
        Phase phase = new Phase();
        phase.setId(12L);
        phase.setActionUnit(otherAu);

        when(recordingUnitService.findAccessibleRecordingUnitWithEntity(any(), any(), any()))
                .thenReturn(new RecordingUnitService.AccessibleRecordingUnit(ruEntity, ruDto));
        when(profilePermissionService.hasRecordingUnitWritePermission(any(), same(ruDto))).thenReturn(true);
        when(effectiveFormResolver.resolveEffectiveForm(any(), any(), any())).thenReturn(formUiDtoWithOneField(phaseField));
        when(formService.initOrReuseResponse(isNull(), same(ruDto), any(FieldSource.class), eq(true))).thenReturn(responseVm);
        when(phaseRepository.findById(12L)).thenReturn(Optional.of(phase));

        RecordingUnitPatchRequest request = new RecordingUnitPatchRequest();
        request.setAnswers(Map.of("81", new AnswerInput(List.of(12), null)));

        assertThatThrownBy(() -> service.patchRecordingUnit("1026", request, personDto, SCOPE, "fr"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
    }

    @Test
    void addExistingChild_illegalState_mapsTo409() {
        RecordingUnit parentEntity = new RecordingUnit();
        parentEntity.setId(5L);
        RecordingUnitDTO parentDto = new RecordingUnitDTO();
        parentDto.setId(5L);
        InstitutionDTO institution = new InstitutionDTO();
        institution.setId(10L);
        parentDto.setCreatedByInstitution(institution);
        when(recordingUnitService.findAccessibleRecordingUnitWithEntity(eq("5"), eq(SCOPE), isNull()))
                .thenReturn(new RecordingUnitService.AccessibleRecordingUnit(parentEntity, parentDto));
        when(profilePermissionService.hasRecordingUnitWritePermission(any(UserInfo.class), eq(parentDto))).thenReturn(true);
        when(recordingUnitService.requireAccessibleRecordingUnitByPrimaryKey(99L, SCOPE)).thenReturn(new RecordingUnitDTO());
        doThrow(new IllegalStateException("cycle")).when(recordingUnitService).addHierarchyChild(5L, 99L);

        assertThatThrownBy(() -> service.addExistingChild("5", 99L, personDto, SCOPE))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
    }

    @Test
    void addExistingChild_illegalArgument_mapsTo400() {
        RecordingUnit parentEntity = new RecordingUnit();
        parentEntity.setId(5L);
        RecordingUnitDTO parentDto = new RecordingUnitDTO();
        parentDto.setId(5L);
        InstitutionDTO institution = new InstitutionDTO();
        institution.setId(10L);
        parentDto.setCreatedByInstitution(institution);
        when(recordingUnitService.findAccessibleRecordingUnitWithEntity(eq("5"), eq(SCOPE), isNull()))
                .thenReturn(new RecordingUnitService.AccessibleRecordingUnit(parentEntity, parentDto));
        when(profilePermissionService.hasRecordingUnitWritePermission(any(UserInfo.class), eq(parentDto))).thenReturn(true);
        when(recordingUnitService.requireAccessibleRecordingUnitByPrimaryKey(99L, SCOPE)).thenReturn(new RecordingUnitDTO());
        doThrow(new IllegalArgumentException("same project")).when(recordingUnitService).addHierarchyChild(5L, 99L);

        assertThatThrownBy(() -> service.addExistingChild("5", 99L, personDto, SCOPE))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
    }

    @Test
    void addExistingParent_illegalState_mapsTo409() {
        RecordingUnit childEntity = new RecordingUnit();
        childEntity.setId(6L);
        RecordingUnitDTO childDto = new RecordingUnitDTO();
        childDto.setId(6L);
        InstitutionDTO institution = new InstitutionDTO();
        institution.setId(10L);
        childDto.setCreatedByInstitution(institution);
        when(recordingUnitService.findAccessibleRecordingUnitWithEntity(eq("6"), eq(SCOPE), isNull()))
                .thenReturn(new RecordingUnitService.AccessibleRecordingUnit(childEntity, childDto));
        when(profilePermissionService.hasRecordingUnitWritePermission(any(UserInfo.class), eq(childDto))).thenReturn(true);
        when(recordingUnitService.requireAccessibleRecordingUnitByPrimaryKey(88L, SCOPE)).thenReturn(new RecordingUnitDTO());
        doThrow(new IllegalStateException("already")).when(recordingUnitService).addHierarchyChild(88L, 6L);

        assertThatThrownBy(() -> service.addExistingParent("6", 88L, personDto, SCOPE))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
    }

    @Test
    void addExistingChild_withoutOrganization_throws400() {
        RecordingUnit parentEntity = new RecordingUnit();
        parentEntity.setId(5L);
        RecordingUnitDTO parentDto = new RecordingUnitDTO();
        parentDto.setId(5L);
        parentDto.setCreatedByInstitution(null);
        when(recordingUnitService.findAccessibleRecordingUnitWithEntity(eq("5"), eq(SCOPE), isNull()))
                .thenReturn(new RecordingUnitService.AccessibleRecordingUnit(parentEntity, parentDto));

        assertThatThrownBy(() -> service.addExistingChild("5", 99L, personDto, SCOPE))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));

        verify(recordingUnitService, never()).addHierarchyChild(anyLong(), anyLong());
    }

    @Test
    void patchRecordingUnit_blankIdentifier_throws400() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(10L);
        ruDto.setCreatedByInstitution(inst);
        when(recordingUnitService.findAccessibleRecordingUnitWithEntity(eq("1026"), eq(SCOPE), isNull()))
                .thenReturn(new RecordingUnitService.AccessibleRecordingUnit(ruEntity, ruDto));

        var request = new RecordingUnitPatchRequest();
        request.setIdentifier("  ");
        assertThatThrownBy(() -> service.patchRecordingUnit("1026", request, personDto, SCOPE, "fr"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
    }

    @Test
    void patchRecordingUnit_identifierAlreadyUsedInTheProject_throws409() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(10L);
        ruDto.setCreatedByInstitution(inst);
        when(recordingUnitService.findAccessibleRecordingUnitWithEntity(eq("1026"), eq(SCOPE), isNull()))
                .thenReturn(new RecordingUnitService.AccessibleRecordingUnit(ruEntity, ruDto));
        when(profilePermissionService.hasRecordingUnitWritePermission(any(), same(ruDto))).thenReturn(true);
        when(recordingUnitService.fullIdentifierAlreadyExistInAction(any())).thenReturn(true);

        var request = new RecordingUnitPatchRequest();
        request.setIdentifier("NEW-1");
        assertThatThrownBy(() -> service.patchRecordingUnit("1026", request, personDto, SCOPE, "fr"))
                .isInstanceOf(IdentifierConflictException.class);
    }

    @Test
    void findViewableRecordingUnit_whenVisible_returnsTheUnit() {
        when(recordingUnitService.findAccessibleRecordingUnitWithEntity("1026", SCOPE, null))
                .thenReturn(new RecordingUnitService.AccessibleRecordingUnit(ruEntity, ruDto));

        assertThat(service.findViewableRecordingUnit("1026", personDto, SCOPE)).isSameAs(ruDto);
    }

    @Test
    void findViewableRecordingUnit_whenNotVisible_throwsNotFound() {
        when(recordingUnitService.findAccessibleRecordingUnitWithEntity("1026", SCOPE, null))
                .thenReturn(new RecordingUnitService.AccessibleRecordingUnit(ruEntity, ruDto));
        when(profilePermissionService.canViewRecordingUnit(personDto, ruDto)).thenReturn(false);

        assertThatThrownBy(() -> service.findViewableRecordingUnit("1026", personDto, SCOPE))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    // ─── findViewableRecordingUnit / findSiblings ───────────────────────────────────────────────

    /**
     * A unit the caller may not see answers 404, as if it did not exist.
     */
    @Test
    void findViewableRecordingUnit_whenNotVisible_throws404() {
        when(recordingUnitService.findAccessibleRecordingUnitWithEntity("1026", SCOPE, null))
                .thenReturn(new RecordingUnitService.AccessibleRecordingUnit(ruEntity, ruDto));
        when(profilePermissionService.canViewRecordingUnit(personDto, ruDto)).thenReturn(false);

        assertThatThrownBy(() -> service.findViewableRecordingUnit("1026", personDto, SCOPE))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND))
                .hasMessageContaining("Unité introuvable ou non accessible");
    }

    /**
     * A unit outside the caller's organizations: the lookup's own 404 goes through untouched.
     */
    @Test
    void findViewableRecordingUnit_whenUnknown_propagatesTheLookupError() {
        ResponseStatusException notFound = new ResponseStatusException(HttpStatus.NOT_FOUND, "absent");
        when(recordingUnitService.findAccessibleRecordingUnitWithEntity("9999", SCOPE, null)).thenThrow(notFound);

        assertThatThrownBy(() -> service.findViewableRecordingUnit("9999", personDto, SCOPE)).isSameAs(notFound);
        verify(profilePermissionService, never()).canViewRecordingUnit(any(), any());
    }

    /**
     * The unit's key may be its full identifier as well as its id.
     */
    @Test
    void findViewableRecordingUnit_acceptsAFullIdentifier() {
        when(recordingUnitService.findAccessibleRecordingUnitWithEntity("UE-2024-001", SCOPE, null))
                .thenReturn(new RecordingUnitService.AccessibleRecordingUnit(ruEntity, ruDto));
        when(profilePermissionService.canViewRecordingUnit(personDto, ruDto)).thenReturn(true);

        assertThat(service.findViewableRecordingUnit("UE-2024-001", personDto, SCOPE)).isSameAs(ruDto);
    }

    /**
     * The siblings of a unit are those of its project.
     */
    @Test
    void findSiblings_withProject_asksForTheProjectsSiblings() {
        ActionUnitSummaryDTO project = new ActionUnitSummaryDTO();
        project.setId(77L);
        ruDto.setActionUnit(project);
        SiblingsResource siblings = new SiblingsResource(null, null);
        when(recordingUnitService.findAccessibleRecordingUnitWithEntity("1026", SCOPE, null))
                .thenReturn(new RecordingUnitService.AccessibleRecordingUnit(ruEntity, ruDto));
        when(entitySiblingsService.findSiblings(EntitySiblingsService.Kind.RECORDING_UNIT, 77L, 1026L)).thenReturn(siblings);

        assertThat(service.findSiblings("1026", personDto, SCOPE)).isSameAs(siblings);
    }

    /**
     * A unit with no project has no scope to look for siblings in.
     */
    @Test
    void findSiblings_withoutProject_passesNoScope() {
        ruDto.setActionUnit(null);
        SiblingsResource none = new SiblingsResource(null, null);
        when(recordingUnitService.findAccessibleRecordingUnitWithEntity("1026", SCOPE, null))
                .thenReturn(new RecordingUnitService.AccessibleRecordingUnit(ruEntity, ruDto));
        when(entitySiblingsService.findSiblings(EntitySiblingsService.Kind.RECORDING_UNIT, null, 1026L)).thenReturn(none);

        assertThat(service.findSiblings("1026", personDto, SCOPE)).isSameAs(none);
    }

    /**
     * No sibling is looked up for a unit the caller may not see.
     */
    @Test
    void findSiblings_whenNotVisible_throws404WithoutLookingUpSiblings() {
        when(recordingUnitService.findAccessibleRecordingUnitWithEntity("1026", SCOPE, null))
                .thenReturn(new RecordingUnitService.AccessibleRecordingUnit(ruEntity, ruDto));
        when(profilePermissionService.canViewRecordingUnit(personDto, ruDto)).thenReturn(false);

        assertThatThrownBy(() -> service.findSiblings("1026", personDto, SCOPE))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
        verifyNoInteractions(entitySiblingsService);
    }
}
