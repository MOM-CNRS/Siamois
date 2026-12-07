package fr.siamois.domain.services.specimen;

import java.util.Set;
import fr.siamois.domain.models.container.Container;
import fr.siamois.domain.models.ArkEntity;
import fr.siamois.domain.models.UserInfo;
import fr.siamois.domain.models.ValidationStatus;
import fr.siamois.domain.models.auth.Person;
import fr.siamois.domain.models.exceptions.actionunit.ActionUnitNotFoundException;
import fr.siamois.domain.models.institution.Institution;
import fr.siamois.domain.models.permissions.PermissionConstants;
import fr.siamois.domain.models.recordingunit.RecordingUnit;
import fr.siamois.domain.models.specimen.Specimen;
import fr.siamois.domain.models.form.measurement.MeasurementAnswer;
import fr.siamois.domain.models.vocabulary.Concept;
import fr.siamois.domain.services.identifier.GeneratedIdentifier;
import fr.siamois.domain.services.identifier.IdentifierGenerationSpec;
import fr.siamois.domain.services.permissions.ProfilePermissionService;
import fr.siamois.dto.FilterDTO;
import fr.siamois.dto.entity.*;
import fr.siamois.dto.entity.vocabulary.ConceptDTO;
import fr.siamois.infrastructure.database.repositories.ArkRepository;
import fr.siamois.infrastructure.database.repositories.DocumentRepository;
import fr.siamois.infrastructure.database.repositories.institution.InstitutionRepository;
import fr.siamois.infrastructure.database.repositories.person.PersonRepository;
import fr.siamois.infrastructure.database.repositories.recordingunit.RecordingUnitRepository;
import fr.siamois.infrastructure.database.repositories.specimen.SpecimenRepository;
import fr.siamois.infrastructure.database.repositories.specs.SpecimenSpec;
import fr.siamois.infrastructure.database.repositories.vocabulary.ConceptRepository;
import fr.siamois.mapper.InstitutionMapper;
import fr.siamois.mapper.SpecimenMapper;
import fr.siamois.mapper.SpecimenSummaryMapper;
import fr.siamois.utils.context.ExecutionContextHolder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.*;

import static org.assertj.core.api.AssertionsForClassTypes.assertThat;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class SpecimenServiceTest {
    private static final OffsetDateTime NOW = OffsetDateTime.of(2024, 1, 15, 12, 0, 0, 0, ZoneOffset.UTC);


    @Mock
    private SpecimenRepository specimenRepository;

    @Mock
    private InstitutionMapper institutionMapper;

    @Mock
    private SpecimenMapper specimenMapper;

    @Mock
    private fr.siamois.domain.services.EntityLinkGuard entityLinkGuard;

    @Mock(answer = org.mockito.Answers.RETURNS_DEEP_STUBS)
    private fr.siamois.domain.services.PhaseLinks phaseLinks;

    @Mock(answer = org.mockito.Answers.RETURNS_DEEP_STUBS)
    private fr.siamois.domain.services.ContainerSpecimenLinks containerLinks;

    @Mock
    private fr.siamois.infrastructure.database.repositories.PhaseRepository phaseRepository;

    @Mock
    private fr.siamois.mapper.PhaseMapper phaseMapper;

    @Mock
    private fr.siamois.infrastructure.database.repositories.ContainerRepository containerRepository;

    @Mock
    private fr.siamois.mapper.ContainerMapper containerMapper;

    @Mock
    private SpecimenHierarchy hierarchy;

    @Mock(answer = org.mockito.Answers.RETURNS_DEEP_STUBS)
    private fr.siamois.domain.services.SpecimenOriginLinks originLinks;

    @Mock
    private fr.siamois.domain.services.PlaceLinks placeLinks;

    @InjectMocks
    private SpecimenService specimenService;

    @Mock
    private RecordingUnitRepository recordingUnitRepository;

    @Mock
    private PersonRepository personRepository;

    @Mock
    private ConceptRepository conceptRepository;

    @Mock
    private InstitutionRepository institutionRepository;

    @Mock
    private SpecimenSummaryMapper specimenSummaryMapper;

    @Mock
    private DocumentRepository documentRepository;

    @Mock
    private ArkRepository arkRepository;

    @Mock
    private fr.siamois.domain.services.identifier.EntityIdentifierGenerator identifierGenerator;

    @Mock
    private ProfilePermissionService profilePermissionService;

    @Mock
    private fr.siamois.domain.services.measurement.UnitDefinitionService unitDefinitionService;

    @BeforeEach
    void stubManagedAssociationLookups() {
        ExecutionContextHolder.set(new UserInfo(new InstitutionDTO(), new PersonDTO(), "fr"));
        lenient().when(profilePermissionService.hasProjectPermission(any(), any(), anyString())).thenReturn(true);
        lenient().when(profilePermissionService.hasDeleteEntitiesPermission(any(), any())).thenReturn(true);
        lenient().when(recordingUnitRepository.findById(anyLong())).thenAnswer(inv -> {
            RecordingUnit ru = new RecordingUnit();
            ru.setId(inv.getArgument(0));
            return Optional.of(ru);
        });
        lenient().when(personRepository.findById(anyLong())).thenAnswer(inv -> {
            Person p = new Person();
            p.setId(inv.getArgument(0));
            return Optional.of(p);
        });
        lenient().when(personRepository.findAllById(any())).thenAnswer(inv -> {
            Iterable<Long> ids = inv.getArgument(0);
            List<Person> people = new ArrayList<>();
            for (Long id : ids) {
                Person p = new Person();
                p.setId(id);
                people.add(p);
            }
            return people;
        });
        lenient().when(conceptRepository.findById(anyLong())).thenAnswer(inv -> {
            Long id = inv.getArgument(0);
            Concept c = new Concept();
            c.setId(id);
            // Concept.equals is based on externalId + vocabulary; keep stubs distinct by id
            c.setExternalId(String.valueOf(id));
            return Optional.of(c);
        });
        lenient().when(institutionRepository.findById(anyLong())).thenAnswer(inv -> {
            Institution i = new Institution();
            i.setId(inv.getArgument(0));
            return Optional.of(i);
        });
    }

    @AfterEach
    void clearExecutionContext() {
        ExecutionContextHolder.clear();
    }

    @Test
    void findWithoutArk() {
        Institution institution = new Institution();
        institution.setId(1L);
        Specimen specimen = new Specimen();

        when(specimenRepository.findAllByArkIsNullAndCreatedByInstitution(institution))
                .thenReturn(List.of(specimen));

        List<? extends ArkEntity> result = specimenService.findWithoutArk(institution);

        assertNotNull(result);
        assertEquals(1, result.size());
        verify(specimenRepository, times(1))
                .findAllByArkIsNullAndCreatedByInstitution(institution);
    }

    @Test
    void save_ShouldWriteTheStoragePlaceOnTheLinks() {
        SpecimenDTO specimenDTO = new SpecimenDTO();
        RecordingUnitSummaryDTO recordingUnitDTO = new RecordingUnitSummaryDTO();
        recordingUnitDTO.setId(1L);
        recordingUnitDTO.setFullIdentifier("test");
        specimenDTO.setRecordingUnit(recordingUnitDTO);

        Specimen specimen = new Specimen();
        RecordingUnit recordingUnit = new RecordingUnit();
        recordingUnit.setId(1L);
        recordingUnit.setIdentifier(10);
        recordingUnit.setFullIdentifier("test");
        fr.siamois.domain.models.actionunit.ActionUnit actionUnit = new fr.siamois.domain.models.actionunit.ActionUnit();
        actionUnit.setId(7L);
        actionUnit.setFullIdentifier("UA-7");
        recordingUnit.setActionUnit(actionUnit);
        specimen.setRecordingUnit(recordingUnit);
        specimen.setActionUnit(actionUnit);
        fr.siamois.domain.models.institution.Institution institution = new fr.siamois.domain.models.institution.Institution();
        institution.setId(4L);
        specimen.setCreatedByInstitution(institution);
        fr.siamois.domain.models.spatialunit.SpatialUnit place = new fr.siamois.domain.models.spatialunit.SpatialUnit();
        place.setId(66L);
        specimen.setStoragePlace(place);
        when(recordingUnitRepository.findById(1L)).thenReturn(Optional.of(recordingUnit));
        mockGeneratedIdentifier(specimen, 6, "test_6");
        when(specimenMapper.invertConvert(specimenDTO)).thenReturn(specimen);
        when(specimenRepository.save(specimen)).thenAnswer(i -> {
            specimen.setId(21L);
            return specimen;
        });
        when(specimenMapper.convert(specimen)).thenReturn(new SpecimenDTO());

        specimenService.save(specimenDTO);

        verify(placeLinks).setSpecimenStorage(21L, 66L, 4L, 7L);
    }

    @Test
    void save_ShouldGenerateIdentifierAndSaveSpecimen() {
        // Préparation des données
        SpecimenDTO specimenDTO = new SpecimenDTO();
        RecordingUnitSummaryDTO recordingUnitDTO = new RecordingUnitSummaryDTO();
        recordingUnitDTO.setId(1L);
        recordingUnitDTO.setFullIdentifier("test");
        specimenDTO.setRecordingUnit(recordingUnitDTO);

        Specimen specimen = new Specimen();
        RecordingUnit recordingUnit = new RecordingUnit();
        recordingUnit.setId(1L);
        recordingUnit.setIdentifier(10);
        recordingUnit.setFullIdentifier("test");
        fr.siamois.domain.models.actionunit.ActionUnit actionUnit = new fr.siamois.domain.models.actionunit.ActionUnit();
        actionUnit.setId(7L);
        actionUnit.setFullIdentifier("UA-7");
        recordingUnit.setActionUnit(actionUnit);
        specimen.setRecordingUnit(recordingUnit);
        when(recordingUnitRepository.findById(1L)).thenReturn(Optional.of(recordingUnit));

        // Mock de la génération de l'identifiant
        mockGeneratedIdentifier(specimen, 6, "test_6");

        // Mock du mapper
        when(specimenMapper.invertConvert(specimenDTO)).thenReturn(specimen);
        when(specimenRepository.save(specimen)).thenReturn(specimen);

        // Mock du DTO retourné
        SpecimenDTO savedSpecimenDTO = new SpecimenDTO();
        when(specimenMapper.convert(specimen)).thenReturn(savedSpecimenDTO);

        // Appel de la méthode
        AbstractEntityDTO result = specimenService.save(specimenDTO);

        // Vérifications
        assertNotNull(result);
        assertTrue(result instanceof SpecimenDTO);
        assertEquals(6, specimen.getIdentifier());
        assertEquals("test_6", specimen.getFullIdentifier());

        // Vérification des appels
        verify(specimenMapper, times(1)).invertConvert(specimenDTO);
        verify(specimenRepository, times(1)).save(specimen);
        verify(specimenMapper, times(1)).convert(specimen);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<IdentifierGenerationSpec<Specimen>> specCaptor =
                ArgumentCaptor.forClass(IdentifierGenerationSpec.class);
        verify(identifierGenerator).generateIdentifierIfRequired(eq(specimen), specCaptor.capture());
        IdentifierGenerationSpec<Specimen> spec = specCaptor.getValue();

        Specimen firstParent = new Specimen();
        firstParent.setId(2L);
        firstParent.setIdentifier(20);
        firstParent.setFullIdentifier("M-020");
        Specimen secondParent = new Specimen();
        secondParent.setId(5L);
        secondParent.setIdentifier(50);
        secondParent.setFullIdentifier("M-050");
        Concept category = new Concept();
        category.setId(42L);
        Specimen specSubject = new Specimen();
        specSubject.setRecordingUnit(recordingUnit);
        specSubject.setType(category);
        specSubject.setParents(new HashSet<>(List.of(secondParent, firstParent)));

        assertTrue(spec.generationRequired().test(specSubject));
        assertSame(actionUnit, spec.actionUnit().apply(specSubject));
        assertSame(actionUnit, specSubject.getActionUnit());
        assertEquals(42L, spec.typeId().apply(specSubject));
        assertEquals(20, spec.displayValues().get("NUM_PARENT").apply(specSubject));
        assertEquals("M-020", spec.displayValues().get("ID_PARENT").apply(specSubject));
        assertEquals(recordingUnit.getIdentifier(), spec.displayValues().get("NUM_UE").apply(specSubject));
        assertEquals("test", spec.displayValues().get("ID_UE").apply(specSubject));
        assertEquals(actionUnit.getFullIdentifier(), spec.displayValues().get("ID_UA").apply(specSubject));
        assertEquals(2L, spec.partitionValues().get("PARENT_MOBILIER").apply(specSubject));
        assertEquals(1L, spec.partitionValues().get("PARENT_RU").apply(specSubject));

        Specimen existing = new Specimen();
        existing.setId(99L);
        when(specimenRepository.findByActionUnitIdAndFullIdentifier(7L, "M-021"))
                .thenReturn(List.of(specSubject, existing));
        assertTrue(spec.identifierAlreadyUsed().test(specSubject, "M-021"));
        assertFalse(spec.identifierAlreadyUsed().test(specSubject, "M-022"));
        spec.numberSetter().accept(specSubject, 21);
        spec.identifierSetter().accept(specSubject, "M-021");
        assertEquals(21, specSubject.getIdentifier());
        assertEquals("M-021", specSubject.getFullIdentifier());

        Specimen missingRelations = new Specimen();
        missingRelations.setActionUnit(actionUnit);
        missingRelations.setParents(null);
        assertNull(spec.typeId().apply(missingRelations));
        assertNull(spec.displayValues().get("NUM_PARENT").apply(missingRelations));
        assertNull(spec.displayValues().get("ID_PARENT").apply(missingRelations));
        assertNull(spec.displayValues().get("NUM_UE").apply(missingRelations));
        assertNull(spec.displayValues().get("ID_UE").apply(missingRelations));
        assertNull(spec.partitionValues().get("PARENT_MOBILIER").apply(missingRelations));
        assertNull(spec.partitionValues().get("PARENT_RU").apply(missingRelations));
        missingRelations.setFullIdentifier("MANUAL");
        assertFalse(spec.generationRequired().test(missingRelations));
        missingRelations.setFullIdentifier(null);
        missingRelations.setId(100L);
        assertFalse(spec.generationRequired().test(missingRelations));
    }

    @Test
    void save_throwsForbidden_whenNoExecutionContext() {
        ExecutionContextHolder.clear();

        assertThrows(fr.siamois.domain.models.exceptions.permission.ForbiddenOperationException.class,
                () -> specimenService.save(new SpecimenDTO()));

        verify(specimenRepository, never()).save(any(Specimen.class));
    }

    @Test
    void save_throwsForbidden_whenPermissionDenied() {
        when(profilePermissionService.hasProjectPermission(any(), any(), anyString())).thenReturn(false);

        assertThrows(fr.siamois.domain.models.exceptions.permission.ForbiddenOperationException.class,
                () -> specimenService.save(new SpecimenDTO()));

        verify(specimenRepository, never()).save(any(Specimen.class));
    }

    @Test
    void save_resolvesActionUnitThroughRecordingUnit_whenNotDirectlySet() {
        SpecimenDTO specimenDTO = new SpecimenDTO();
        RecordingUnitSummaryDTO recordingUnitDTO = new RecordingUnitSummaryDTO();
        recordingUnitDTO.setId(42L);
        specimenDTO.setRecordingUnit(recordingUnitDTO);

        RecordingUnit recordingUnit = new RecordingUnit();
        recordingUnit.setId(42L);
        fr.siamois.domain.models.actionunit.ActionUnit actionUnit = new fr.siamois.domain.models.actionunit.ActionUnit();
        actionUnit.setId(9L);
        recordingUnit.setActionUnit(actionUnit);
        when(recordingUnitRepository.findById(42L)).thenReturn(Optional.of(recordingUnit));

        Specimen specimen = new Specimen();
        when(specimenMapper.invertConvert(specimenDTO)).thenReturn(specimen);
        when(specimenRepository.save(specimen)).thenReturn(specimen);
        when(specimenMapper.convert(specimen)).thenReturn(new SpecimenDTO());

        specimenService.save(specimenDTO);

        verify(profilePermissionService).hasProjectPermission(any(), eq(9L), eq(PermissionConstants.PROJECT_EDIT_FINDS));
    }

    /** The weight goes through the shared merge, onto the managed specimen's current one. */
    @Test
    void save_shouldMergeTheWeightOntoTheManagedOne() {
        SpecimenDTO specimenDTO = new SpecimenDTO();
        MeasurementAnswer managedWeight = MeasurementAnswer.builder().id(11L).numericValue(2.0).build();
        Specimen managed = new Specimen();
        managed.setId(5L);
        managed.setWeight(managedWeight);
        Specimen incoming = existingSpecimenSavedFrom(specimenDTO, managed);
        MeasurementAnswer incomingWeight = MeasurementAnswer.builder().id(11L).numericValue(4.5).build();
        incoming.setWeight(incomingWeight);
        when(unitDefinitionService.mergeMeasurementAnswer(incomingWeight, managedWeight)).thenReturn(managedWeight);

        specimenService.save(specimenDTO);

        assertSame(managedWeight, managed.getWeight());
    }

    /**
     * {@code dto} as the mapper turns it into an entity: a copy of the stored {@code managed} one,
     * linked to a recording unit of a project the caller may edit.
     */
    private Specimen existingSpecimenSavedFrom(SpecimenDTO dto, Specimen managed) {
        RecordingUnitSummaryDTO recordingUnitDTO = new RecordingUnitSummaryDTO();
        recordingUnitDTO.setId(42L);
        dto.setRecordingUnit(recordingUnitDTO);
        RecordingUnit recordingUnit = new RecordingUnit();
        recordingUnit.setId(42L);
        fr.siamois.domain.models.actionunit.ActionUnit actionUnit = new fr.siamois.domain.models.actionunit.ActionUnit();
        actionUnit.setId(9L);
        recordingUnit.setActionUnit(actionUnit);
        when(recordingUnitRepository.findById(42L)).thenReturn(Optional.of(recordingUnit));

        Specimen incoming = new Specimen();
        incoming.setId(managed.getId());
        incoming.setRecordingUnit(recordingUnit);
        when(specimenRepository.findById(managed.getId())).thenReturn(Optional.of(managed));
        when(specimenMapper.invertConvert(dto)).thenReturn(incoming);
        when(specimenRepository.save(managed)).thenReturn(managed);
        when(specimenMapper.convert(managed)).thenReturn(new SpecimenDTO());
        return incoming;
    }

    @Test
    void testFindById_found() {
        // Préparation des données
        Long specimenId = 123L;
        Specimen specimen = new Specimen();
        specimen.setId(specimenId);

        SpecimenDTO expectedDto = new SpecimenDTO();
        expectedDto.setId(specimenId);

        // Mock du repository
        when(specimenRepository.findById(specimenId, Specimen.class))
                .thenReturn(Optional.of(specimen));

        // Mock du mapper
        when(specimenMapper.convert(specimen))
                .thenReturn(expectedDto);

        // Appel de la méthode
        SpecimenDTO result = specimenService.findById(specimenId);

        // Vérifications
        assertNotNull(result);
        assertEquals(specimenId, result.getId());

        // Vérification des appels
        verify(specimenRepository, times(1))
                .findById(specimenId, Specimen.class);
        verify(specimenMapper, times(1))
                .convert(specimen);
    }


    @Test
    void testFindById_notFound() {
        // Préparation des données
        Long specimenId = 456L;

        // Mock du repository
        when(specimenRepository.findById(specimenId, Specimen.class))
                .thenReturn(Optional.empty());

        // Appel de la méthode
        SpecimenDTO result = specimenService.findById(specimenId);

        // Vérification
        assertNull(result);

        // Vérification des appels
        verify(specimenRepository, times(1))
                .findById(specimenId, Specimen.class);
    }


    @Test
    void testFindAllByInstitutionAndByFullIdentifierContainingAndByTypesAndByGlobalContaining() {
        // Préparation des données mockées
        Specimen mockSpecimen = new Specimen();
        SpecimenDTO mockSpecimenDTO = new SpecimenDTO();
        Page<Specimen> specimenPage = new PageImpl<>(List.of(mockSpecimen));

        // Mock du repository
        when(specimenRepository.findAllByInstitutionAndByFullIdentifierContainingAndByTypesAndByGlobalContaining(
                eq(1L), eq("ABC"), eq(new Long[]{1L, 2L}), eq("filter"), eq("en"), any(Pageable.class)))
                .thenReturn(specimenPage);

        // Mock du mapper
        when(specimenMapper.convert(mockSpecimen)).thenReturn(mockSpecimenDTO);

        // Appel de la méthode
        Page<SpecimenDTO> result = specimenService.findAllByInstitutionAndByFullIdentifierContainingAndByTypesAndByGlobalContaining(
                1L, "ABC", new Long[]{1L, 2L}, "filter", "en", PageRequest.of(0, 10));

        // Vérifications
        assertNotNull(result);
        assertEquals(1, result.getTotalElements());
        assertEquals(mockSpecimenDTO, result.getContent().get(0));

        // Vérification des appels
        verify(specimenRepository).findAllByInstitutionAndByFullIdentifierContainingAndByTypesAndByGlobalContaining(
                eq(1L), eq("ABC"), eq(new Long[]{1L, 2L}), eq("filter"), eq("en"), any(Pageable.class));
    }


    @Test
    void testFindAllByInstitutionAndByRecordingUnitAndByFullIdentifierContainingAndByTypesAndByGlobalContaining() {
        // 1. Préparation des données
        final Long institutionId = 1L;
        final Long recordingUnitId = 10L;
        final String fullIdentifier = "DEF";
        final Long[] typeIds = {3L};
        final String globalFilter = "global";
        final String langCode = "fr";
        final Pageable pageable = PageRequest.of(1, 5);

        Specimen mockSpecimen = new Specimen();
        SpecimenDTO mockDto = new SpecimenDTO();
        Page<Specimen> mockPage = new PageImpl<>(Collections.singletonList(mockSpecimen));

        // 2. Configuration des mocks
        when(specimenRepository.findAllByInstitutionAndRecordingUnitIdAndByFullIdentifierContainingAndByTypesAndByGlobalContaining(
                eq(institutionId), eq(recordingUnitId), eq(fullIdentifier),
                eq(typeIds), eq(globalFilter), eq(langCode), anyString(), any(Pageable.class)))
                .thenReturn(mockPage);

        when(specimenMapper.convert(mockSpecimen))
                .thenReturn(mockDto);

        // 3. Exécution du test
        Page<SpecimenDTO> result = specimenService.findAllByInstitutionAndByRecordingUnitAndByFullIdentifierContainingAndByTypesAndByGlobalContaining(
                institutionId, recordingUnitId, fullIdentifier, typeIds, globalFilter, langCode, pageable);

        // 4. Assertions
        assertNotNull(result, "La page de résultats ne doit pas être null");
        assertEquals(1, result.getTotalElements(), "La page doit contenir exactement 1 élément");
        assertEquals(mockDto, result.getContent().get(0), "Le DTO retourné doit correspondre au mock");

        // 5. Vérification des interactions
        verify(specimenRepository, times(1))
                .findAllByInstitutionAndRecordingUnitIdAndByFullIdentifierContainingAndByTypesAndByGlobalContaining(
                        eq(institutionId), eq(recordingUnitId), eq(fullIdentifier),
                        eq(typeIds), eq(globalFilter), eq(langCode),
                        eq("s.creation_time DESC, s.specimen_id ASC"), any(Pageable.class));

        verify(specimenMapper, times(1))
                .convert(mockSpecimen);
    }


    @Test
    void testBulkUpdateType() {
        ConceptDTO concept = new ConceptDTO();
        concept.setId(42L);

        when(specimenRepository.updateTypeByIds(eq(42L), anyList())).thenReturn(3);

        int updated = specimenService.bulkUpdateType(List.of(1L, 2L, 3L), concept);

        assertEquals(3, updated);
        verify(specimenRepository).updateTypeByIds(42L, List.of(1L, 2L, 3L));
    }

    @Test
    void testCountByInstitution() {
        // 1. Préparation des données
        InstitutionDTO institutionDTO = new InstitutionDTO();
        institutionDTO.setId(1L); // Ajoutez d'autres propriétés si nécessaire

        Institution institutionEntity = new Institution();
        institutionEntity.setId(1L); // Doit correspondre à l'ID du DTO

        // 2. Configuration des mocks
        when(institutionMapper.invertConvert(institutionDTO))
                .thenReturn(institutionEntity);

        when(specimenRepository.countByCreatedByInstitution(institutionEntity))
                .thenReturn(99L);

        // 3. Exécution du test
        long count = specimenService.countByInstitution(institutionDTO);

        // 4. Assertions
        assertEquals(99L, count, "Le nombre de spécimens doit être 99");

        // 5. Vérification des interactions
        verify(institutionMapper, times(1))
                .invertConvert(institutionDTO);

        verify(specimenRepository, times(1))
                .countByCreatedByInstitution(institutionEntity);
    }


    @Test
    void test_findAllBySpatialUnitAndByFullIdentifierContainingAndByTypesAndByGlobalContaining() {
        // 1. Préparation des données
        Specimen mockSpecimen = new Specimen();
        SpecimenDTO mockDto = new SpecimenDTO();
        Page<Specimen> mockPage = new PageImpl<>(List.of(mockSpecimen));

        // 2. Configuration des mocks
        when(specimenRepository.findAllBySpatialUnitIdAndByFullIdentifierContainingAndByTypesAndByGlobalContaining(
                eq(1L), eq("DEF"), eq(new Long[]{3L}), eq("global"), eq("fr"), any(Pageable.class)))
                .thenReturn(mockPage);

        when(specimenMapper.convert(mockSpecimen))
                .thenReturn(mockDto);

        // 3. Exécution du test
        Page<SpecimenDTO> result = specimenService.findAllBySpatialUnitAndByFullIdentifierContainingAndByTypesAndByGlobalContaining(
                1L, "DEF", new Long[]{3L}, "global", "fr", PageRequest.of(1, 5));

        // 4. Assertions
        assertNotNull(result);
        assertEquals(1, result.getTotalElements());
        assertEquals(mockDto, result.getContent().get(0));

        // 5. Vérification des interactions
        verify(specimenRepository, times(1))
                .findAllBySpatialUnitIdAndByFullIdentifierContainingAndByTypesAndByGlobalContaining(
                        eq(1L), eq("DEF"), eq(new Long[]{3L}), eq("global"), eq("fr"), any(Pageable.class));
        verify(specimenMapper, times(1))
                .convert(mockSpecimen);
    }

    @Test
    void test_findAllByActionUnitAndByFullIdentifierContainingAndByTypesAndByGlobalContaining() {
        // 1. Préparation des données
        Specimen mockSpecimen = new Specimen();
        SpecimenDTO mockDto = new SpecimenDTO();
        Page<Specimen> mockPage = new PageImpl<>(List.of(mockSpecimen));

        // 2. Configuration des mocks
        when(specimenRepository.findAllByActionUnitIdAndByFullIdentifierContainingAndByTypesAndByGlobalContaining(
                eq(1L), eq("DEF"), eq(new Long[]{3L}), eq("global"), eq("fr"), any(Pageable.class)))
                .thenReturn(mockPage);

        when(specimenMapper.convert(mockSpecimen))
                .thenReturn(mockDto);

        // 3. Exécution du test
        Page<SpecimenDTO> result = specimenService.findAllByActionUnitAndByFullIdentifierContainingAndByTypesAndByGlobalContaining(
                1L, "DEF", new Long[]{3L}, "global", "fr", PageRequest.of(1, 5));

        // 4. Assertions
        assertNotNull(result);
        assertEquals(1, result.getTotalElements());
        assertEquals(mockDto, result.getContent().get(0));

        // 5. Vérification des interactions
        verify(specimenRepository, times(1))
                .findAllByActionUnitIdAndByFullIdentifierContainingAndByTypesAndByGlobalContaining(
                        eq(1L), eq("DEF"), eq(new Long[]{3L}), eq("global"), eq("fr"), any(Pageable.class));
        verify(specimenMapper, times(1))
                .convert(mockSpecimen);
    }




    @Test
    void testCountByActionContext() {
        // Arrange
        ActionUnitDTO actionUnit = mock(ActionUnitDTO.class);
        when(actionUnit.getId()).thenReturn(7L);
        when(specimenRepository.countByActionContext(7L)).thenReturn(3);

        // Act
        Integer result = specimenService.countByActionContext(actionUnit);

        // Assert
        assertEquals(3, result);
        verify(actionUnit).getId();
        verify(specimenRepository).countByActionContext(7L);
        verifyNoMoreInteractions(specimenRepository);
    }

    @Test
    void testFindNextByActionUnit_ShouldReturnNextSpecimen() {
        // Arrange
        RecordingUnitSummaryDTO ruDTO = new RecordingUnitSummaryDTO();
        ruDTO.setId(1L);
        SpecimenDTO currentDTO = new SpecimenDTO();
        currentDTO.setCreationTime(NOW);

        Specimen nextSpecimen = new Specimen();
        SpecimenDTO nextDTO = new SpecimenDTO();

        when(specimenRepository.findFirstInRecordingUnitCreatedAfter(eq(1L), any()))
                .thenReturn(Optional.of(nextSpecimen));
        when(specimenMapper.convert(nextSpecimen)).thenReturn(nextDTO);

        // Act
        SpecimenDTO result = specimenService.findNextByActionUnit(ruDTO, currentDTO);

        // Assert
        assertNotNull(result);
        assertEquals(nextDTO, result);
        verify(specimenRepository, never()).findOldestInRecordingUnit(anyLong());
    }

    @Test
    void testFindNextByActionUnit_ShouldWrapAroundWhenNoNext() {
        // Arrange
        RecordingUnitSummaryDTO ruDTO = new RecordingUnitSummaryDTO();
        ruDTO.setId(1L);
        SpecimenDTO currentDTO = new SpecimenDTO();
        currentDTO.setCreationTime(NOW);

        Specimen oldestSpecimen = new Specimen();
        SpecimenDTO oldestDTO = new SpecimenDTO();

        // No next specimen found
        when(specimenRepository.findFirstInRecordingUnitCreatedAfter(eq(1L), any()))
                .thenReturn(Optional.empty());
        // Return the oldest instead
        when(specimenRepository.findOldestInRecordingUnit(1L))
                .thenReturn(Optional.of(oldestSpecimen));
        when(specimenMapper.convert(oldestSpecimen)).thenReturn(oldestDTO);

        // Act
        SpecimenDTO result = specimenService.findNextByActionUnit(ruDTO, currentDTO);

        // Assert
        assertEquals(oldestDTO, result);
    }

    @Test
    void testFindPreviousByActionUnit_ShouldReturnPreviousSpecimen() {
        // Arrange
        RecordingUnitSummaryDTO ruDTO = new RecordingUnitSummaryDTO();
        ruDTO.setId(1L);
        SpecimenDTO currentDTO = new SpecimenDTO();
        currentDTO.setCreationTime(NOW);

        Specimen prevSpecimen = new Specimen();
        SpecimenDTO prevDTO = new SpecimenDTO();

        when(specimenRepository.findFirstInRecordingUnitCreatedBefore(eq(1L), any()))
                .thenReturn(Optional.of(prevSpecimen));
        when(specimenMapper.convert(prevSpecimen)).thenReturn(prevDTO);

        // Act
        SpecimenDTO result = specimenService.findPreviousByActionUnit(ruDTO, currentDTO);

        // Assert
        assertNotNull(result);
        assertEquals(prevDTO, result);
    }

    @Test
    void testFindPreviousByActionUnit_ShouldWrapAroundWhenNoPrevious() {
        // Arrange
        RecordingUnitSummaryDTO ruDTO = new RecordingUnitSummaryDTO();
        ruDTO.setId(1L);
        SpecimenDTO currentDTO = new SpecimenDTO();

        Specimen mostRecentSpecimen = new Specimen();
        SpecimenDTO mostRecentDTO = new SpecimenDTO();

        when(specimenRepository.findFirstInRecordingUnitCreatedBefore(anyLong(), any()))
                .thenReturn(Optional.empty());
        when(specimenRepository.findNewestInRecordingUnit(1L))
                .thenReturn(Optional.of(mostRecentSpecimen));
        when(specimenMapper.convert(mostRecentSpecimen)).thenReturn(mostRecentDTO);

        // Act
        SpecimenDTO result = specimenService.findPreviousByActionUnit(ruDTO, currentDTO);

        // Assert
        assertEquals(mostRecentDTO, result);
    }

    @Test
    void testToggleValidated_IncompleteToComplete() {
        // Arrange
        Long id = 1L;
        Specimen specimen = new Specimen();
        specimen.setValidationStatus(ValidationStatus.INCOMPLETE);

        when(specimenRepository.findById(id)).thenReturn(Optional.of(specimen));
        when(specimenRepository.save(any(Specimen.class))).thenAnswer(i -> i.getArguments()[0]);
        when(specimenMapper.convert(any(Specimen.class))).thenReturn(new SpecimenDTO());

        // Act
        specimenService.toggleValidated(id);

        // Assert
        assertEquals(ValidationStatus.COMPLETE, specimen.getValidationStatus());
        verify(specimenRepository).save(specimen);
    }

    @Test
    void testToggleValidated_CompleteToValidated() {
        // Arrange
        Long id = 1L;
        Specimen specimen = new Specimen();
        specimen.setValidationStatus(ValidationStatus.COMPLETE);

        when(specimenRepository.findById(id)).thenReturn(Optional.of(specimen));
        when(specimenRepository.save(any(Specimen.class))).thenAnswer(i -> i.getArguments()[0]);
        when(specimenMapper.convert(any(Specimen.class))).thenReturn(new SpecimenDTO());

        // Act
        specimenService.toggleValidated(id);

        // Assert
        assertEquals(ValidationStatus.VALIDATED, specimen.getValidationStatus());
    }

    @Test
    void testToggleValidated_ValidatedToIncomplete() {
        // Arrange
        Long id = 1L;
        Specimen specimen = new Specimen();
        specimen.setValidationStatus(ValidationStatus.VALIDATED);

        when(specimenRepository.findById(id)).thenReturn(Optional.of(specimen));
        when(specimenRepository.save(any(Specimen.class))).thenAnswer(i -> i.getArguments()[0]);
        when(specimenMapper.convert(any(Specimen.class))).thenReturn(new SpecimenDTO());

        // Act
        specimenService.toggleValidated(id);

        // Assert
        assertEquals(ValidationStatus.INCOMPLETE, specimen.getValidationStatus());
    }

    @Test
    void testToggleValidated_NotFound_ThrowsException() {
        // Arrange
        when(specimenRepository.findById(99L)).thenReturn(Optional.empty());

        // Act & Assert
        assertThrows(ActionUnitNotFoundException.class, () -> specimenService.toggleValidated(99L));
    }

    @Test
    void save_WithPreExistingFullIdentifier_ShouldNotGenerateIdentifiers() {
        // Arrange
        SpecimenDTO dto = new SpecimenDTO();
        dto.setFullIdentifier("RU-101_SPEC-44");

        Specimen specimenEntity = new Specimen();
        specimenEntity.setId(null);
        specimenEntity.setFullIdentifier("RU-101_SPEC-44");

        when(specimenMapper.invertConvert(dto)).thenReturn(specimenEntity);
        when(specimenRepository.save(any(Specimen.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(specimenMapper.convert(any(Specimen.class))).thenReturn(dto);

        // Act
        SpecimenDTO result = specimenService.save(dto);

        // Assert
        assertNotNull(result);
        assertEquals("RU-101_SPEC-44", result.getFullIdentifier());
        verify(identifierGenerator).generateIdentifierIfRequired(eq(specimenEntity),
                argThat(spec -> !spec.generationRequired().test(specimenEntity)));
    }

    @Test
    void findAllByActionUnit_resolvesActionUnitFromRecordingUnit() {
        fr.siamois.domain.models.recordingunit.RecordingUnit ru = new fr.siamois.domain.models.recordingunit.RecordingUnit();
        fr.siamois.domain.models.actionunit.ActionUnit au = new fr.siamois.domain.models.actionunit.ActionUnit();
        au.setId(5L);
        ru.setActionUnit(au);
        when(recordingUnitRepository.findById(100L)).thenReturn(java.util.Optional.of(ru));

        Specimen specimen = new Specimen();
        specimen.setId(1L);
        when(specimenRepository.findFirst10ByActionUnitId(5L)).thenReturn(List.of(specimen));

        SpecimenSummaryDTO summary = new SpecimenSummaryDTO();
        summary.setId(1L);
        when(specimenSummaryMapper.convert(specimen)).thenReturn(summary);

        List<SpecimenSummaryDTO> result = specimenService.findAllByActionUnit(100L);

        assertEquals(1, result.size());
        assertEquals(summary, result.get(0));
        verify(specimenRepository).findFirst10ByActionUnitId(5L);
    }

    @Test
    void findAllByActionUnit_unknownRecordingUnit_returnsEmptyList() {
        when(recordingUnitRepository.findById(404L)).thenReturn(java.util.Optional.empty());
        when(specimenRepository.findFirst10ByActionUnitId(null)).thenReturn(List.of());

        List<SpecimenSummaryDTO> result = specimenService.findAllByActionUnit(404L);

        assertTrue(result.isEmpty());
    }

    @Test
    void save_WithExistingId_ShouldFetchManagedInstanceAndSyncOtherFields() {
        // Arrange
        SpecimenDTO dto = new SpecimenDTO();
        dto.setFullIdentifier("RU-12_SPEC-5");

        Specimen incomingSpecimen = new Specimen();
        incomingSpecimen.setId(9900L);
        incomingSpecimen.setDescription("Updated Description");

        Specimen managedSpecimen = new Specimen();
        managedSpecimen.setId(9900L);
        managedSpecimen.setDescription("Old Description");

        when(specimenMapper.invertConvert(dto)).thenReturn(incomingSpecimen);
        when(specimenRepository.findById(9900L)).thenReturn(Optional.of(managedSpecimen));
        when(specimenRepository.save(managedSpecimen)).thenReturn(managedSpecimen);
        when(specimenMapper.convert(managedSpecimen)).thenReturn(dto);

        // Act
        specimenService.save(dto);

        // Assert
        assertEquals("Updated Description", managedSpecimen.getDescription());
        verify(specimenRepository).findById(9900L);
        verify(specimenRepository).save(managedSpecimen);
    }

    @Test
    void save_ShouldSynchronizeConceptCollectionsCorrectly() {
        // Arrange
        SpecimenDTO dto = new SpecimenDTO();
        dto.setFullIdentifier("IDENT_SYNC");

        Concept gold = new Concept();
        gold.setId(101L);
        gold.setExternalId("101");
        Concept silver = new Concept();
        silver.setId(102L);
        silver.setExternalId("102");
        Concept bronze = new Concept();
        bronze.setId(103L);
        bronze.setExternalId("103");

        Specimen incomingSpecimen = new Specimen();
        incomingSpecimen.setId(1L);
        // User sends Gold and Silver
        incomingSpecimen.setMaterial(new java.util.HashSet<>(List.of(gold, silver)));

        Specimen managedSpecimen = new Specimen();
        managedSpecimen.setId(1L);
        // Database contains Silver and Bronze
        managedSpecimen.setMaterial(new java.util.HashSet<>(List.of(silver, bronze)));

        when(specimenMapper.invertConvert(dto)).thenReturn(incomingSpecimen);
        when(specimenRepository.findById(1L)).thenReturn(Optional.of(managedSpecimen));
        when(specimenRepository.save(managedSpecimen)).thenAnswer(i -> i.getArgument(0));
        when(specimenMapper.convert(any(Specimen.class))).thenReturn(dto);

        // Act
        specimenService.save(dto);

        // Assert
        // Silver is retained, Bronze pruned out, Gold merged in (resolved as managed refs)
        Set<Concept> results = managedSpecimen.getMaterial();
        assertTrue(results.stream().anyMatch(c -> Objects.equals(c.getId(), 102L)));
        assertTrue(results.stream().anyMatch(c -> Objects.equals(c.getId(), 101L)));
        assertFalse(results.stream().anyMatch(c -> Objects.equals(c.getId(), 103L)));
        assertEquals(2, results.size());
    }

    @Test
    void save_ShouldUpdateParentChildBidirectionalRelationships() {
        SpecimenDTO dto = new SpecimenDTO();
        dto.setFullIdentifier("IDENT_REL");

        Specimen managedSpecimen = new Specimen();
        managedSpecimen.setId(10L);
        managedSpecimen.setFullIdentifier("CHILD_10");

        // Incoming payload asks to switch to a new parent reference
        Specimen incomingSpecimen = new Specimen();
        incomingSpecimen.setId(10L);
        incomingSpecimen.setFullIdentifier("CHILD_10");
        Specimen newParentRef = new Specimen();
        newParentRef.setId(200L);
        incomingSpecimen.setParents(new java.util.HashSet<>(List.of(newParentRef)));

        when(specimenMapper.invertConvert(dto)).thenReturn(incomingSpecimen);
        when(specimenRepository.findById(10L)).thenReturn(Optional.of(managedSpecimen));
        when(specimenRepository.countByIdIn(Set.of(200L))).thenReturn(1L);
        when(specimenRepository.save(any(Specimen.class))).thenAnswer(i -> i.getArgument(0));
        when(specimenMapper.convert(any(Specimen.class))).thenReturn(dto);

        specimenService.save(dto);

        verify(hierarchy).setParents(10L, Set.of(200L));
    }

    @Test
    void save_ShouldSynchronizeChildrenListsAndPruneDroppedOnes() {
        SpecimenDTO dto = new SpecimenDTO();
        dto.setFullIdentifier("IDENT_CHILD_SYNC");

        Specimen managedSpecimen = new Specimen();
        managedSpecimen.setId(50L);
        managedSpecimen.setFullIdentifier("PARENT_50");

        Specimen incomingSpecimen = new Specimen();
        incomingSpecimen.setId(50L);
        incomingSpecimen.setFullIdentifier("PARENT_50");
        Specimen newChildRef = new Specimen();
        newChildRef.setId(502L);
        incomingSpecimen.setChildren(new java.util.HashSet<>(List.of(newChildRef)));

        when(specimenMapper.invertConvert(dto)).thenReturn(incomingSpecimen);
        when(specimenRepository.findById(50L)).thenReturn(Optional.of(managedSpecimen));
        when(specimenRepository.countByIdIn(Set.of(502L))).thenReturn(1L);
        when(specimenRepository.save(any(Specimen.class))).thenAnswer(i -> i.getArgument(0));
        when(specimenMapper.convert(any(Specimen.class))).thenReturn(dto);

        specimenService.save(dto);

        verify(hierarchy).setChildren(50L, Set.of(502L));
    }

    @Test
    void save_AbstractEntityDTO_delegatesToRepository() {
        SpecimenDTO dto = new SpecimenDTO();
        dto.setId(1L);
        Specimen entity = new Specimen();
        entity.setId(1L);
        when(specimenMapper.invertConvert(dto)).thenReturn(entity);
        when(specimenRepository.save(entity)).thenReturn(entity);
        when(specimenMapper.convert(entity)).thenReturn(dto);

        AbstractEntityDTO toSave = dto;
        AbstractEntityDTO result = specimenService.save(toSave);

        assertSame(dto, result);
        verify(specimenRepository).save(entity);
    }

    @Test
    void save_AbstractEntityDTO_throwsForbidden_whenNoExecutionContext() {
        SpecimenDTO dto = new SpecimenDTO();
        dto.setId(1L);
        ExecutionContextHolder.clear();

        assertThrows(fr.siamois.domain.models.exceptions.permission.ForbiddenOperationException.class,
                () -> specimenService.save((AbstractEntityDTO) dto));

        verify(specimenRepository, never()).save(any(Specimen.class));
    }

    @Test
    void save_AbstractEntityDTO_throwsForbidden_whenPermissionDenied() {
        SpecimenDTO dto = new SpecimenDTO();
        dto.setId(1L);
        when(profilePermissionService.hasProjectPermission(any(), any(), anyString())).thenReturn(false);

        assertThrows(fr.siamois.domain.models.exceptions.permission.ForbiddenOperationException.class,
                () -> specimenService.save((AbstractEntityDTO) dto));

        verify(specimenRepository, never()).save(any(Specimen.class));
    }

    @Test
    void generateNextIdentifier_whenMaxNull_returnsOne() {
        SpecimenDTO dto = new SpecimenDTO();
        RecordingUnitSummaryDTO ru = new RecordingUnitSummaryDTO();
        ru.setId(5L);
        dto.setRecordingUnit(ru);
        when(specimenRepository.findMaxUsedIdentifierByRecordingUnit(5L)).thenReturn(null);

        assertEquals(1, specimenService.generateNextIdentifier(dto));
    }

    @Test
    void findAccessibleById_emptyScope_returnsEmpty() {
        assertTrue(specimenService.findAccessibleById(1L, Set.of()).isEmpty());
        assertTrue(specimenService.findAccessibleById(1L, null).isEmpty());
    }

    @Test
    void findAccessibleById_notFound_returnsEmpty() {
        when(specimenRepository.findById(1L, Specimen.class)).thenReturn(Optional.empty());

        assertTrue(specimenService.findAccessibleById(1L, Set.of(10L)).isEmpty());
    }

    @Test
    void findAccessibleById_outOfScope_returnsEmpty() {
        Specimen specimen = new Specimen();
        specimen.setId(1L);
        SpecimenDTO dto = new SpecimenDTO();
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(99L);
        dto.setCreatedByInstitution(inst);
        when(specimenRepository.findById(1L, Specimen.class)).thenReturn(Optional.of(specimen));
        when(specimenMapper.convert(specimen)).thenReturn(dto);

        assertTrue(specimenService.findAccessibleById(1L, Set.of(10L)).isEmpty());
    }

    @Test
    void findAccessibleById_inScope_returnsSpecimen() {
        Specimen specimen = new Specimen();
        specimen.setId(1L);
        SpecimenDTO dto = new SpecimenDTO();
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(10L);
        dto.setCreatedByInstitution(inst);
        when(specimenRepository.findById(1L, Specimen.class)).thenReturn(Optional.of(specimen));
        when(specimenMapper.convert(specimen)).thenReturn(dto);

        Optional<SpecimenDTO> result = specimenService.findAccessibleById(1L, Set.of(10L));

        assertTrue(result.isPresent());
        assertSame(dto, result.get());
    }

    @Test
    void findAccessibleByKey_numericId_inScope() {
        Specimen specimen = new Specimen();
        specimen.setId(7L);
        SpecimenDTO dto = new SpecimenDTO();
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(10L);
        dto.setCreatedByInstitution(inst);
        when(specimenRepository.findById(7L, Specimen.class)).thenReturn(Optional.of(specimen));
        when(specimenMapper.convert(specimen)).thenReturn(dto);

        assertTrue(specimenService.findAccessibleByKey("7", Set.of(10L)).isPresent());
    }

    @Test
    void findAccessibleByKey_numericId_notFound_isEmpty() {
        when(specimenRepository.findById(123L, Specimen.class)).thenReturn(Optional.empty());

        assertTrue(specimenService.findAccessibleByKey("123", Set.of(10L)).isEmpty());
        verify(specimenRepository, never()).findFirstByFullIdentifierAndInstitutionIdIn(any(), any());
    }

    @Test
    void findAccessibleByKey_nonNumeric_isNotAKey() {
        assertTrue(specimenService.findAccessibleByKey("RU-1_2", Set.of(10L)).isEmpty());
        verifyNoInteractions(specimenRepository);
    }

    @Test
    void findAccessibleByKey_blankOrEmptyScope_returnsEmpty() {
        assertTrue(specimenService.findAccessibleByKey("", Set.of(10L)).isEmpty());
        assertTrue(specimenService.findAccessibleByKey("  ", Set.of(10L)).isEmpty());
        assertTrue(specimenService.findAccessibleByKey("1", Set.of()).isEmpty());
    }

    @Test
    void findAllByInstitutionAndRecordingUnit_withApiSortParam_usesCustomOrder() {
        Specimen specimen = new Specimen();
        SpecimenDTO dto = new SpecimenDTO();
        Page<Specimen> page = new PageImpl<>(List.of(specimen));
        when(specimenRepository.findAllByInstitutionAndRecordingUnitIdAndByFullIdentifierContainingAndByTypesAndByGlobalContaining(
                eq(1L), eq(2L), eq("x"), eq(new Long[]{}), eq("g"), eq("fr"),
                eq("s.specimen_id DESC"), any(Pageable.class))).thenReturn(page);
        when(specimenMapper.convert(specimen)).thenReturn(dto);

        Page<SpecimenDTO> result = specimenService
                .findAllByInstitutionAndByRecordingUnitAndByFullIdentifierContainingAndByTypesAndByGlobalContaining(
                        1L, 2L, "x", new Long[]{}, "g", "fr", "id:desc", PageRequest.of(0, 10));

        assertEquals(1, result.getTotalElements());
    }

    @Test
    void findNextByActionUnit_noSpecimens_throws() {
        RecordingUnitSummaryDTO ru = new RecordingUnitSummaryDTO();
        ru.setId(1L);
        SpecimenDTO current = new SpecimenDTO();
        current.setCreationTime(OffsetDateTime.now());
        when(specimenRepository.findFirstInRecordingUnitCreatedAfter(anyLong(), any()))
                .thenReturn(Optional.empty());
        when(specimenRepository.findOldestInRecordingUnit(1L))
                .thenReturn(Optional.empty());

        assertThrows(ActionUnitNotFoundException.class,
                () -> specimenService.findNextByActionUnit(ru, current));
    }

    @Test
    void findPreviousByActionUnit_noSpecimens_throws() {
        RecordingUnitSummaryDTO ru = new RecordingUnitSummaryDTO();
        ru.setId(1L);
        SpecimenDTO current = new SpecimenDTO();
        when(specimenRepository.findFirstInRecordingUnitCreatedBefore(anyLong(), any()))
                .thenReturn(Optional.empty());
        when(specimenRepository.findNewestInRecordingUnit(1L))
                .thenReturn(Optional.empty());

        assertThrows(ActionUnitNotFoundException.class,
                () -> specimenService.findPreviousByActionUnit(ru, current));
    }

    @Test
    void save_whenParentsNull_skipsParentSetup() {
        SpecimenDTO dto = new SpecimenDTO();
        dto.setFullIdentifier("X");
        Specimen incoming = new Specimen();
        incoming.setId(1L);
        incoming.setParents(null);
        Specimen managed = new Specimen();
        managed.setId(1L);
        managed.setParents(new java.util.HashSet<>());
        when(specimenMapper.invertConvert(dto)).thenReturn(incoming);
        when(specimenRepository.findById(1L)).thenReturn(Optional.of(managed));
        when(specimenRepository.save(managed)).thenReturn(managed);
        when(specimenMapper.convert(managed)).thenReturn(dto);

        specimenService.save(dto);

        verify(specimenRepository).save(managed);
    }

    @Test
    void save_whenChildrenNull_skipsChildSetup() {
        SpecimenDTO dto = new SpecimenDTO();
        dto.setFullIdentifier("X");
        Specimen incoming = new Specimen();
        incoming.setId(1L);
        incoming.setChildren(null);
        Specimen managed = new Specimen();
        managed.setId(1L);
        managed.setChildren(new java.util.HashSet<>());
        when(specimenMapper.invertConvert(dto)).thenReturn(incoming);
        when(specimenRepository.findById(1L)).thenReturn(Optional.of(managed));
        when(specimenRepository.save(managed)).thenReturn(managed);
        when(specimenMapper.convert(managed)).thenReturn(dto);

        specimenService.save(dto);

        verify(specimenRepository, never()).findById(999L);
    }

    @Test
    void save_whenParentNotFound_throws() {
        SpecimenDTO dto = new SpecimenDTO();
        dto.setFullIdentifier("X");
        Specimen incoming = new Specimen();
        incoming.setId(1L);
        Specimen parentRef = new Specimen();
        parentRef.setId(999L);
        incoming.setParents(new java.util.HashSet<>(List.of(parentRef)));
        Specimen managed = new Specimen();
        managed.setId(1L);
        managed.setParents(new java.util.HashSet<>());
        when(specimenMapper.invertConvert(dto)).thenReturn(incoming);
        when(specimenRepository.findById(1L)).thenReturn(Optional.of(managed));
        when(specimenRepository.save(any(Specimen.class))).thenAnswer(i -> i.getArgument(0));

        assertThrows(IllegalArgumentException.class, () -> specimenService.save(dto));
    }

    @Test
    void save_whenChildNotFound_throws() {
        SpecimenDTO dto = new SpecimenDTO();
        dto.setFullIdentifier("X");
        Specimen incoming = new Specimen();
        incoming.setId(1L);
        Specimen childRef = new Specimen();
        childRef.setId(888L);
        incoming.setChildren(new java.util.HashSet<>(List.of(childRef)));
        Specimen managed = new Specimen();
        managed.setId(1L);
        managed.setChildren(new java.util.HashSet<>());
        when(specimenMapper.invertConvert(dto)).thenReturn(incoming);
        when(specimenRepository.findById(1L)).thenReturn(Optional.of(managed));
        when(specimenRepository.save(any(Specimen.class))).thenAnswer(i -> i.getArgument(0));

        assertThrows(IllegalArgumentException.class, () -> specimenService.save(dto));
    }

    @Test
    void save_clearsMaterialWhenIncomingEmpty() {
        SpecimenDTO dto = new SpecimenDTO();
        dto.setFullIdentifier("X");
        Concept kept = new Concept();
        kept.setId(1L);
        Specimen incoming = new Specimen();
        incoming.setId(1L);
        incoming.setMaterial(new java.util.HashSet<>());
        Specimen managed = new Specimen();
        managed.setId(1L);
        managed.setMaterial(new java.util.HashSet<>(List.of(kept)));
        when(specimenMapper.invertConvert(dto)).thenReturn(incoming);
        when(specimenRepository.findById(1L)).thenReturn(Optional.of(managed));
        when(specimenRepository.save(managed)).thenReturn(managed);
        when(specimenMapper.convert(managed)).thenReturn(dto);

        specimenService.save(dto);

        assertTrue(managed.getMaterial().isEmpty());
    }

    @Test
    void save_setsCreatedByWhenManagedHasNone() {
        SpecimenDTO dto = new SpecimenDTO();
        dto.setFullIdentifier("X");
        Person author = new Person();
        author.setId(3L);
        Specimen incoming = new Specimen();
        incoming.setId(1L);
        incoming.setCreatedBy(author);
        Specimen managed = new Specimen();
        managed.setId(1L);
        when(specimenMapper.invertConvert(dto)).thenReturn(incoming);
        when(specimenRepository.findById(1L)).thenReturn(Optional.of(managed));
        when(specimenRepository.save(managed)).thenReturn(managed);
        when(specimenMapper.convert(managed)).thenReturn(dto);

        specimenService.save(dto);

        assertNotNull(managed.getCreatedBy());
        assertEquals(3L, managed.getCreatedBy().getId());
    }

    @Test
    void save_generateIdentifierWhenMaxIsNull() {
        SpecimenDTO dto = new SpecimenDTO();
        RecordingUnitSummaryDTO ru = new RecordingUnitSummaryDTO();
        ru.setId(1L);
        ru.setFullIdentifier("RU-1");
        dto.setRecordingUnit(ru);

        Specimen specimen = new Specimen();
        RecordingUnit recordingUnit = new RecordingUnit();
        recordingUnit.setId(1L);
        fr.siamois.domain.models.actionunit.ActionUnit actionUnit = new fr.siamois.domain.models.actionunit.ActionUnit();
        actionUnit.setId(8L);
        recordingUnit.setActionUnit(actionUnit);
        specimen.setRecordingUnit(recordingUnit);
        when(recordingUnitRepository.findById(1L)).thenReturn(Optional.of(recordingUnit));

        mockGeneratedIdentifier(specimen, 1, "RU-1_1");
        when(specimenMapper.invertConvert(dto)).thenReturn(specimen);
        when(specimenRepository.save(specimen)).thenReturn(specimen);
        when(specimenMapper.convert(specimen)).thenReturn(dto);

        specimenService.save(dto);

        assertEquals(1, specimen.getIdentifier());
        assertEquals("RU-1_1", specimen.getFullIdentifier());
    }

    @Test
    void save_synchronizesMaterialClass() {
        SpecimenDTO dto = new SpecimenDTO();
        dto.setFullIdentifier("MC");
        Concept matClass = new Concept();
        matClass.setId(50L);
        Specimen incoming = new Specimen();
        incoming.setId(1L);
        incoming.setMaterialClass(new java.util.HashSet<>(List.of(matClass)));
        Specimen managed = new Specimen();
        managed.setId(1L);
        managed.setMaterialClass(new java.util.HashSet<>());
        when(specimenMapper.invertConvert(dto)).thenReturn(incoming);
        when(specimenRepository.findById(1L)).thenReturn(Optional.of(managed));
        when(specimenRepository.save(managed)).thenReturn(managed);
        when(specimenMapper.convert(managed)).thenReturn(dto);

        specimenService.save(dto);

        assertTrue(managed.getMaterialClass().stream().anyMatch(c -> Objects.equals(c.getId(), 50L)));

    }
    // =====================================================================
    // searchSpecimen / searchSpecimenInRecordingUnit / prepareSpecs /
    // resolveAncestorClosure
    // =====================================================================

    @Nested
    class SearchAndPrepareSpecsTests {

        InstitutionDTO institution;
        RecordingUnitDTO recordingUnitDTO;
        Pageable pageable;
        Specimen specimen;
        SpecimenDTO specimenDTO;

        @BeforeEach
        void init() {
            institution = new InstitutionDTO();
            institution.setId(1L);

            recordingUnitDTO = new RecordingUnitDTO();
            recordingUnitDTO.setId(5L);

            pageable = PageRequest.of(0, 10);

            specimen = new Specimen();
            specimen.setId(100L);

            specimenDTO = new SpecimenDTO();
            specimenDTO.setId(100L);
        }

        // ------------------------------------------------------------------
        // searchSpecimen — rootOnly=false
        // ------------------------------------------------------------------

        @Test
        void searchSpecimen_noFilters_delegatesAndMapsPage() {
            FilterDTO filters = new FilterDTO(false);
            Page<Specimen> page = new PageImpl<>(List.of(specimen));

            when(specimenRepository.findAll(any(Specification.class), eq(pageable))).thenReturn(page);
            when(specimenMapper.convert(specimen)).thenReturn(specimenDTO);

            Page<SpecimenDTO> result = specimenService.searchSpecimen(institution, filters, pageable);

            assertThat(result.getTotalElements()).isEqualTo(1);
            assertThat(result.getContent().get(0)).isSameAs(specimenDTO);
            verify(specimenRepository).findAll(any(Specification.class), eq(pageable));
        }

        @Test
        void searchSpecimen_emptyPage_returnsEmptyAndSkipsMapper() {
            FilterDTO filters = new FilterDTO(false);
            when(specimenRepository.findAll(any(Specification.class), eq(pageable)))
                    .thenReturn(new PageImpl<>(List.of()));

            Page<SpecimenDTO> result = specimenService.searchSpecimen(institution, filters, pageable);

            assertTrue(result.isEmpty());
            verifyNoInteractions(specimenMapper);
        }

        @Test
        void searchSpecimen_rootOnlyFalse_neverCallsListVariantOfFindAll() {
            FilterDTO filters = new FilterDTO(false);
            filters.add(SpecimenSpec.ACTION_UNIT_FILTER, List.of(2L), FilterDTO.FilterType.EQUAL);
            when(specimenRepository.findAll(any(Specification.class), eq(pageable)))
                    .thenReturn(new PageImpl<>(List.of()));

            specimenService.searchSpecimen(institution, filters, pageable);

            // list variant (used only in closure resolution) must not be called
            verify(specimenRepository, never()).findAll(any(Specification.class));
        }

        // ------------------------------------------------------------------
        // searchSpecimenInRecordingUnit
        // ------------------------------------------------------------------

        @Test
        void searchSpecimenInRecordingUnit_happyPath_delegatesAndMapsPage() {
            FilterDTO filters = new FilterDTO(false);
            Page<Specimen> page = new PageImpl<>(List.of(specimen));

            when(specimenRepository.findAll(any(Specification.class), eq(pageable))).thenReturn(page);
            when(specimenMapper.convert(specimen)).thenReturn(specimenDTO);

            Page<SpecimenDTO> result = specimenService.searchSpecimenInRecordingUnit(
                    institution, recordingUnitDTO, filters, pageable);

            assertThat(result.getTotalElements()).isEqualTo(1);
            assertThat(result.getContent().get(0)).isSameAs(specimenDTO);
            verify(specimenRepository).findAll(any(Specification.class), eq(pageable));
        }

        @Test
        void searchSpecimenInRecordingUnit_emptyPage_returnsEmpty() {
            FilterDTO filters = new FilterDTO(false);
            when(specimenRepository.findAll(any(Specification.class), eq(pageable)))
                    .thenReturn(new PageImpl<>(List.of()));

            Page<SpecimenDTO> result = specimenService.searchSpecimenInRecordingUnit(
                    institution, recordingUnitDTO, filters, pageable);

            assertTrue(result.isEmpty());
        }

        // ------------------------------------------------------------------
        // prepareSpecs — rootOnly=true, no user filters
        // ------------------------------------------------------------------

        @Test
        void prepareSpecs_rootOnlyTrue_noUserFilters_doesNotResolveClosureAndCallsPageVariant() {
            FilterDTO filters = new FilterDTO(true);
            // No user filters → hasUserFilters() == false
            Page<Specimen> page = new PageImpl<>(List.of(specimen));
            when(specimenRepository.findAll(any(Specification.class), eq(pageable))).thenReturn(page);
            when(specimenMapper.convert(specimen)).thenReturn(specimenDTO);

            specimenService.searchSpecimen(institution, filters, pageable);

            // list findAll (closure resolution) must NOT be called
            verify(specimenRepository, never()).findAll(any(Specification.class));
            verifyNoInteractions(recordingUnitRepository);
        }

        // ------------------------------------------------------------------
        // prepareSpecs — rootOnly=true, user filters, matches found
        // ------------------------------------------------------------------

        @Test
        void prepareSpecs_rootOnlyTrue_withUserFilters_matchesFound_setsClosureAndMatchIds() {
            FilterDTO filters = new FilterDTO(true);
            filters.add(SpecimenSpec.ACTION_UNIT_FILTER, List.of(2L), FilterDTO.FilterType.EQUAL);

            specimen.setId(100L);
            when(specimenRepository.findAll(any(Specification.class)))
                    .thenReturn(List.of(specimen));
            when(hierarchy.ancestorClosure(List.of(100L)))
                    .thenReturn(List.of(100L, 200L));
            when(specimenRepository.findAll(any(Specification.class), eq(pageable)))
                    .thenReturn(new PageImpl<>(List.of(specimen)));
            when(specimenMapper.convert(specimen)).thenReturn(specimenDTO);

            specimenService.searchSpecimen(institution, filters, pageable);

            verify(specimenRepository).findAll(any(Specification.class));
            verify(hierarchy).ancestorClosure(List.of(100L));
            assertThat(filters.getAncestorClosure()).isNotNull();
            assertEquals(Set.of(100L), filters.getMatchIds());
        }

        @Test
        void prepareSpecs_rootOnlyTrue_withUserFilters_matchesFound_closureStoredInFilters() {
            FilterDTO filters = new FilterDTO(true);
            filters.add(SpecimenSpec.ACTION_UNIT_FILTER, List.of(3L), FilterDTO.FilterType.EQUAL);

            Specimen s1 = new Specimen(); s1.setId(10L);
            Specimen s2 = new Specimen(); s2.setId(20L);

            when(specimenRepository.findAll(any(Specification.class)))
                    .thenReturn(List.of(s1, s2));
            when(hierarchy.ancestorClosure(anyCollection()))
                    .thenReturn(List.of(10L, 20L, 30L));
            when(specimenRepository.findAll(any(Specification.class), eq(pageable)))
                    .thenReturn(new PageImpl<>(List.of()));

            specimenService.searchSpecimen(institution, filters, pageable);

            assertThat(new HashSet<>(filters.getAncestorClosure()))
                    .isEqualTo(new HashSet<>(Set.of(10L, 20L, 30L)));
            assertThat(filters.getMatchIds()).isEqualTo(Set.of(10L, 20L));
        }

        // ------------------------------------------------------------------
        // prepareSpecs — rootOnly=true, user filters, no matches
        // ------------------------------------------------------------------

        @Test
        void prepareSpecs_rootOnlyTrue_withUserFilters_noMatches_emptyClosureNoAncestorCall() {
            FilterDTO filters = new FilterDTO(true);
            filters.add(SpecimenSpec.ACTION_UNIT_FILTER, List.of(99L), FilterDTO.FilterType.EQUAL);

            when(specimenRepository.findAll(any(Specification.class)))
                    .thenReturn(Collections.emptyList());
            when(specimenRepository.findAll(any(Specification.class), eq(pageable)))
                    .thenReturn(new PageImpl<>(List.of()));

            Page<SpecimenDTO> result = specimenService.searchSpecimen(institution, filters, pageable);

            verify(hierarchy, never()).ancestorClosure(any());
            assertTrue(result.isEmpty());
            assertThat(filters.getAncestorClosure()).isNotNull();
            assertTrue(filters.getAncestorClosure().isEmpty());
        }

        // ------------------------------------------------------------------
        // resolveAncestorClosure — cached closure is reused
        // ------------------------------------------------------------------

        @Test
        void resolveAncestorClosure_whenClosureAlreadyCached_reusesItWithoutQueryingRepos() {
            FilterDTO filters = new FilterDTO(true);
            filters.add(SpecimenSpec.ACTION_UNIT_FILTER, List.of(2L), FilterDTO.FilterType.EQUAL);
            // Pre-populate closure so the cache branch is taken
            filters.setAncestorClosure(Set.of(55L, 66L));

            when(specimenRepository.findAll(any(Specification.class), eq(pageable)))
                    .thenReturn(new PageImpl<>(List.of()));

            specimenService.searchSpecimen(institution, filters, pageable);

            // list-variant and ancestor-closure query must NOT be called
            verify(specimenRepository, never()).findAll(any(Specification.class));
            verifyNoInteractions(recordingUnitRepository);
        }
    }

    @Test
    void generateNextIdentifier_whenMaxPresent_returnsMaxPlusOne() {
        SpecimenDTO dto = new SpecimenDTO();
        RecordingUnitSummaryDTO ru = new RecordingUnitSummaryDTO();
        ru.setId(5L);
        dto.setRecordingUnit(ru);
        when(specimenRepository.findMaxUsedIdentifierByRecordingUnit(5L)).thenReturn(7);

        assertEquals(8, specimenService.generateNextIdentifier(dto));
    }

    @Test
    void searchSpecimenInActionUnit_delegatesAndMapsPage() {
        InstitutionDTO institution = new InstitutionDTO();
        institution.setId(1L);
        ActionUnitDTO actionUnit = new ActionUnitDTO();
        actionUnit.setId(3L);
        FilterDTO filters = new FilterDTO(false);
        Pageable pageable = PageRequest.of(0, 10);

        Specimen specimen = new Specimen();
        SpecimenDTO dto = new SpecimenDTO();
        when(specimenRepository.findAll(any(Specification.class), eq(pageable)))
                .thenReturn(new PageImpl<>(List.of(specimen)));
        when(specimenMapper.convert(specimen)).thenReturn(dto);

        Page<SpecimenDTO> result = specimenService.searchSpecimenInActionUnit(
                institution, actionUnit, filters, pageable);

        assertEquals(1, result.getTotalElements());
        assertSame(dto, result.getContent().get(0));
        verify(specimenRepository).findAll(any(Specification.class), eq(pageable));
    }

    @Test
    void countSearchResults_delegatesToRepositoryCount() {
        InstitutionDTO institution = new InstitutionDTO();
        institution.setId(1L);
        FilterDTO filters = new FilterDTO(false);
        when(specimenRepository.count(any(Specification.class))).thenReturn(17L);

        assertEquals(17, specimenService.countSearchResults(institution, filters));
    }

    @Test
    void countSearchResultsInActionUnit_delegatesToRepositoryCount() {
        InstitutionDTO institution = new InstitutionDTO();
        institution.setId(1L);
        ActionUnitDTO actionUnit = new ActionUnitDTO();
        actionUnit.setId(3L);
        FilterDTO filters = new FilterDTO(false);
        when(specimenRepository.count(any(Specification.class))).thenReturn(4L);

        assertEquals(4, specimenService.countSearchResultsInActionUnit(institution, actionUnit, filters));
    }

    @Test
    void countSearchResultsInRecordingUnit_delegatesToRepositoryCount() {
        InstitutionDTO institution = new InstitutionDTO();
        institution.setId(1L);
        RecordingUnitDTO recordingUnit = new RecordingUnitDTO();
        recordingUnit.setId(9L);
        FilterDTO filters = new FilterDTO(false);
        when(specimenRepository.count(any(Specification.class))).thenReturn(2L);

        assertEquals(2, specimenService.countSearchResultsInRecordingUnit(institution, recordingUnit, filters));
    }

    // =====================================================================
    // Missing branches: authors/collectors, attach institution/concept,
    // synchronize null, overflow key, unknown status, recording-unit filter
    // =====================================================================

    private SpecimenDTO saveDtoWithFullId(String fullId) {
        SpecimenDTO dto = new SpecimenDTO();
        dto.setFullIdentifier(fullId);
        return dto;
    }

    @Test
    void save_resolvesAuthorsAndCollectors_viaPersonRepository() {
        SpecimenDTO dto = saveDtoWithFullId("AU-COL");
        Person authorRef = new Person();
        authorRef.setId(11L);
        Person collectorRef = new Person();
        collectorRef.setId(22L);
        Person nullIdPerson = new Person();

        Specimen incoming = new Specimen();
        incoming.setId(1L);
        incoming.setAuthors(Arrays.asList(authorRef, null, nullIdPerson));
        incoming.setCollectors(List.of(collectorRef));

        Specimen managed = new Specimen();
        managed.setId(1L);

        when(specimenMapper.invertConvert(dto)).thenReturn(incoming);
        when(specimenRepository.findById(1L)).thenReturn(Optional.of(managed));
        when(specimenRepository.save(managed)).thenReturn(managed);
        when(specimenMapper.convert(managed)).thenReturn(dto);

        specimenService.save(dto);

        assertEquals(1, managed.getAuthors().size());
        assertEquals(11L, managed.getAuthors().get(0).getId());
        assertEquals(1, managed.getCollectors().size());
        assertEquals(22L, managed.getCollectors().get(0).getId());
        verify(personRepository).findAllById(List.of(11L));
        verify(personRepository).findAllById(List.of(22L));
    }

    @Test
    void save_authorsWithOnlyNullEntries_setsEmptyAuthorsList() {
        SpecimenDTO dto = saveDtoWithFullId("EMPTY-AUTH");
        Specimen incoming = new Specimen();
        incoming.setId(1L);
        incoming.setAuthors(Arrays.asList(null, new Person()));
        Specimen managed = new Specimen();
        managed.setId(1L);
        managed.setAuthors(new ArrayList<>(List.of(new Person())));

        when(specimenMapper.invertConvert(dto)).thenReturn(incoming);
        when(specimenRepository.findById(1L)).thenReturn(Optional.of(managed));
        when(specimenRepository.save(managed)).thenReturn(managed);
        when(specimenMapper.convert(managed)).thenReturn(dto);

        specimenService.save(dto);

        assertNotNull(managed.getAuthors());
        assertTrue(managed.getAuthors().isEmpty());
    }

    @Test
    void save_attachesInstitutionAndConceptsWhenIdsPresent() {
        SpecimenDTO dto = saveDtoWithFullId("INST-CONCEPT");
        Institution instRef = new Institution();
        instRef.setId(77L);
        Concept category = new Concept();
        category.setId(8L);
        category.setExternalId("8");
        Concept chrono = new Concept();
        chrono.setId(9L);
        chrono.setExternalId("9");
        Concept interpretation = new Concept();
        interpretation.setId(10L);
        interpretation.setExternalId("10");

        Specimen incoming = new Specimen();
        incoming.setId(1L);
        incoming.setCreatedByInstitution(instRef);
        incoming.setType(category);
        incoming.setChronologicalAttribution(new java.util.HashSet<>(java.util.Set.of(chrono)));
        incoming.setNormalizedInterpretation(interpretation);

        Specimen managed = new Specimen();
        managed.setId(1L);

        when(specimenMapper.invertConvert(dto)).thenReturn(incoming);
        when(specimenRepository.findById(1L)).thenReturn(Optional.of(managed));
        when(specimenRepository.save(managed)).thenReturn(managed);
        when(specimenMapper.convert(managed)).thenReturn(dto);

        specimenService.save(dto);

        assertNotNull(managed.getCreatedByInstitution());
        assertEquals(77L, managed.getCreatedByInstitution().getId());
        assertEquals(8L, managed.getType().getId());
        assertEquals(9L, managed.getChronologicalAttribution().iterator().next().getId());
        assertEquals(10L, managed.getNormalizedInterpretation().getId());
        verify(institutionRepository).findById(77L);
        verify(conceptRepository).findById(8L);
        verify(conceptRepository).findById(9L);
        verify(conceptRepository).findById(10L);
    }

    @Test
    void save_clearsThePhaseLinksWhenIncomingNull() {
        SpecimenDTO dto = saveDtoWithFullId("NULL-PHASES");
        Specimen incoming = new Specimen();
        incoming.setId(1L);
        incoming.setPhases(null);
        Specimen managed = new Specimen();
        managed.setId(1L);

        when(specimenMapper.invertConvert(dto)).thenReturn(incoming);
        when(specimenRepository.findById(1L)).thenReturn(Optional.of(managed));
        when(specimenRepository.save(managed)).thenReturn(managed);
        when(specimenMapper.convert(managed)).thenReturn(dto);

        specimenService.save(dto);

        verify(phaseLinks.specimens()).setParents(1L, Set.of());
    }

    @Test
    void save_writesTheIncomingContainersOnTheRelation() {
        SpecimenDTO dto = saveDtoWithFullId("CONTAINERS");
        Specimen incoming = new Specimen();
        incoming.setId(1L);
        Container container = new Container();
        container.setId(9L);
        incoming.setContainers(new HashSet<>(Set.of(container)));
        Specimen managed = new Specimen();
        managed.setId(1L);

        when(specimenMapper.invertConvert(dto)).thenReturn(incoming);
        when(specimenRepository.findById(1L)).thenReturn(Optional.of(managed));
        when(specimenRepository.save(managed)).thenReturn(managed);
        when(specimenMapper.convert(managed)).thenReturn(dto);

        specimenService.save(dto);

        verify(containerLinks.relation()).setParents(1L, Set.of(9L));
    }

    @Test
    void aFindReadAloneCarriesItsPhasesAndContainersFromTheRelations() {
        Specimen entity = new Specimen();
        entity.setId(1L);
        SpecimenDTO dto = new SpecimenDTO();
        dto.setId(1L);
        fr.siamois.domain.models.phase.Phase phase = new fr.siamois.domain.models.phase.Phase();
        phase.setId(4L);
        Container container = new Container();
        container.setId(9L);
        fr.siamois.dto.entity.PhaseDTO phaseDto = new fr.siamois.dto.entity.PhaseDTO();
        phaseDto.setId(4L);
        fr.siamois.dto.entity.ContainerDTO containerDto = new fr.siamois.dto.entity.ContainerDTO();
        containerDto.setId(9L);
        when(specimenRepository.findById(1L, Specimen.class)).thenReturn(Optional.of(entity));
        when(specimenMapper.convert(entity)).thenReturn(dto);
        when(phaseLinks.specimens().parentsOf(List.of(1L))).thenReturn(java.util.Map.of(1L, Set.of(4L)));
        when(containerLinks.relation().parentsOf(List.of(1L))).thenReturn(java.util.Map.of(1L, Set.of(9L)));
        when(phaseRepository.findAllById(Set.of(4L))).thenReturn(List.of(phase));
        when(containerRepository.findAllById(Set.of(9L))).thenReturn(List.of(container));
        when(phaseMapper.convert(phase)).thenReturn(phaseDto);
        when(containerMapper.convert(container)).thenReturn(containerDto);

        SpecimenDTO result = specimenService.findById(1L);

        assertEquals(Set.of(phaseDto), result.getPhases());
        assertEquals(Set.of(containerDto), result.getContainers());
    }

    @Test
    void save_writesTheIncomingPhasesOnTheRelation() {
        SpecimenDTO dto = saveDtoWithFullId("PHASES");
        Specimen incoming = new Specimen();
        incoming.setId(1L);
        fr.siamois.domain.models.phase.Phase phase = new fr.siamois.domain.models.phase.Phase();
        phase.setId(4L);
        incoming.setPhases(new HashSet<>(Set.of(phase)));
        Specimen managed = new Specimen();
        managed.setId(1L);

        when(specimenMapper.invertConvert(dto)).thenReturn(incoming);
        when(specimenRepository.findById(1L)).thenReturn(Optional.of(managed));
        when(specimenRepository.save(managed)).thenReturn(managed);
        when(specimenMapper.convert(managed)).thenReturn(dto);

        specimenService.save(dto);

        verify(phaseLinks.specimens()).setParents(1L, Set.of(4L));
    }

    @Test
    void save_childrenEmptyIncoming_removesAllManagedChildren() {
        SpecimenDTO dto = saveDtoWithFullId("CLEAR-CHILDREN");
        Specimen obsolete = new Specimen();
        obsolete.setId(501L);
        obsolete.setFullIdentifier("C-501");

        Specimen managed = new Specimen();
        managed.setId(50L);
        managed.setChildren(new HashSet<>(Set.of(obsolete)));

        Specimen incoming = new Specimen();
        incoming.setId(50L);
        incoming.setChildren(new HashSet<>());

        when(specimenMapper.invertConvert(dto)).thenReturn(incoming);
        when(specimenRepository.findById(50L)).thenReturn(Optional.of(managed));
        when(specimenRepository.save(managed)).thenReturn(managed);
        when(specimenMapper.convert(managed)).thenReturn(dto);

        specimenService.save(dto);

        verify(hierarchy).setChildren(50L, Set.of());
    }

    @Test
    void save_generatesIdentifierWhenFullIdentifierAndIdentifierAreNull() {
        SpecimenDTO dto = new SpecimenDTO();
        RecordingUnitSummaryDTO ru = new RecordingUnitSummaryDTO();
        ru.setId(3L);
        ru.setFullIdentifier("RU-3");
        dto.setRecordingUnit(ru);
        dto.setIdentifier(null);
        dto.setFullIdentifier(null);

        Specimen specimen = new Specimen();
        RecordingUnit recordingUnit = new RecordingUnit();
        recordingUnit.setId(3L);
        fr.siamois.domain.models.actionunit.ActionUnit actionUnit = new fr.siamois.domain.models.actionunit.ActionUnit();
        actionUnit.setId(9L);
        recordingUnit.setActionUnit(actionUnit);
        specimen.setRecordingUnit(recordingUnit);
        when(recordingUnitRepository.findById(3L)).thenReturn(Optional.of(recordingUnit));

        mockGeneratedIdentifier(specimen, 5, "RU-3_5");
        when(specimenMapper.invertConvert(dto)).thenReturn(specimen);
        when(specimenRepository.save(specimen)).thenReturn(specimen);
        when(specimenMapper.convert(specimen)).thenReturn(dto);

        specimenService.save(dto);

        assertEquals(5, specimen.getIdentifier());
        assertEquals("RU-3_5", specimen.getFullIdentifier());
    }

    @Test
    void findAccessibleByKey_digitOverflow_isEmpty() {
        Set<Long> scope = Set.of(10L);

        assertTrue(specimenService.findAccessibleByKey("9223372036854775808", scope).isEmpty());
        verifyNoInteractions(specimenRepository);
    }

    @Test
    void toggleValidated_cancelled_reentersTheCycleAtIncomplete() {
        // The validated column is NOT NULL: the only status outside the JSF cycle is CANCELLED.
        Specimen specimen = new Specimen();
        specimen.setValidationStatus(ValidationStatus.CANCELLED);
        when(specimenRepository.findById(1L)).thenReturn(Optional.of(specimen));
        when(specimenRepository.save(specimen)).thenReturn(specimen);

        specimenService.toggleValidated(1L);

        assertEquals(ValidationStatus.INCOMPLETE, specimen.getValidationStatus());
    }

    @Test
    void userFilterSpecs_withRecordingUnitFilter_isAppliedInSearch() {
        FilterDTO filters = new FilterDTO(false);
        filters.add(SpecimenSpec.RECORDING_UNIT_FILTER, List.of(5L, 6L), FilterDTO.FilterType.EQUAL);

        assertNotNull(SpecimenService.userFilterSpecs(filters));

        InstitutionDTO institution = new InstitutionDTO();
        institution.setId(1L);
        when(specimenRepository.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of()));

        specimenService.searchSpecimen(institution, filters, PageRequest.of(0, 10));

        verify(specimenRepository).findAll(any(Specification.class), any(Pageable.class));
    }

    @Test
    void findMatchingInInstitutionByFullIdentifier_mapsSummaries() {
        InstitutionDTO institution = new InstitutionDTO();
        institution.setId(10L);
        Specimen specimen = new Specimen();
        specimen.setId(3L);
        SpecimenSummaryDTO summary = new SpecimenSummaryDTO();
        summary.setId(3L);

        when(specimenRepository.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(specimen)));
        when(specimenSummaryMapper.convert(specimen)).thenReturn(summary);

        List<SpecimenSummaryDTO> result =
                specimenService.findMatchingInInstitutionByFullIdentifier(institution, "AB-1", 5);

        assertEquals(1, result.size());
        assertSame(summary, result.get(0));
        verify(specimenRepository).findAll(any(Specification.class), eq(PageRequest.ofSize(5)));
        verify(specimenSummaryMapper).convert(specimen);
    }

    private void mockGeneratedIdentifier(Specimen specimen, int number, String identifier) {
        when(identifierGenerator.generateIdentifierIfRequired(eq(specimen), any())).thenAnswer(invocation -> {
            IdentifierGenerationSpec<Specimen> spec = invocation.getArgument(1);
            GeneratedIdentifier generated = new GeneratedIdentifier(number, identifier);
            spec.numberSetter().accept(specimen, number);
            spec.identifierSetter().accept(specimen, identifier);
            return Optional.of(generated);
        });
    }

    @Test
    @SuppressWarnings("unchecked")
    void suggestFullIdentifier_readsTheRecordingUnit_andPeeksWithoutWriting() {
        fr.siamois.dto.entity.SpecimenDTO dto = new fr.siamois.dto.entity.SpecimenDTO();
        Specimen entity = new Specimen();
        RecordingUnit unitRef = new RecordingUnit();
        unitRef.setId(42L);
        entity.setRecordingUnit(unitRef);
        RecordingUnit managedUnit = new RecordingUnit();
        managedUnit.setId(42L);
        managedUnit.setFullIdentifier("UE-42");
        when(specimenMapper.invertConvert(dto)).thenReturn(entity);
        when(recordingUnitRepository.findById(42L)).thenReturn(java.util.Optional.of(managedUnit));
        when(identifierGenerator.suggestIdentifier(eq(entity), any())).thenReturn(new GeneratedIdentifier(1, "UE-42-M1"));

        assertEquals("UE-42-M1", specimenService.suggestFullIdentifier(dto));

        // The unit's identifiers feed the format: the managed unit replaces the mapped reference.
        assertSame(managedUnit, entity.getRecordingUnit());
        ArgumentCaptor<IdentifierGenerationSpec<Specimen>> specCaptor = ArgumentCaptor.forClass(IdentifierGenerationSpec.class);
        verify(identifierGenerator).suggestIdentifier(eq(entity), specCaptor.capture());
        assertEquals(fr.siamois.domain.models.settings.tableconfig.ConfigurableTable.MOBILIER, specCaptor.getValue().table());
        assertEquals("UE-42", specCaptor.getValue().displayValues().get("ID_UE").apply(entity));
        verify(specimenRepository, never()).save(any());
    }

    /**
     * The copy gets the source's parents, containers and phases, never its children.
     */
    @Test
    void copyRelations_copiesParentsContainersAndPhases_notChildren() {
        Specimen source = new Specimen();
        source.setId(1L);
        Specimen copy = new Specimen();
        copy.setId(2L);
        when(hierarchy.parentIdsOf(1L)).thenReturn(Set.of(3L));
        when(specimenRepository.findById(1L)).thenReturn(Optional.of(source));
        when(specimenRepository.findById(2L)).thenReturn(Optional.of(copy));

        specimenService.copyRelations(1L, 2L);

        verify(hierarchy).setParents(2L, Set.of(3L));
        verify(hierarchy, never()).setChildren(anyLong(), any());
        verify(containerLinks.relation()).setParents(2L, containerLinks.relation().parentIdsOf(1L));
        verify(phaseLinks.specimens()).setParents(2L, phaseLinks.specimens().parentIdsOf(1L));
        verify(specimenRepository).save(copy);
    }

    @Test
    void findById_hydratesParentsAndChildrenFromTheRelationLinks() {
        Specimen entity = new Specimen();
        entity.setId(1L);
        SpecimenDTO dto = new SpecimenDTO();
        dto.setId(1L);
        Specimen parent = new Specimen();
        parent.setId(2L);
        parent.setFullIdentifier("P");
        Specimen child = new Specimen();
        child.setId(3L);
        child.setFullIdentifier("C");
        SpecimenSummaryDTO parentSummary = new SpecimenSummaryDTO();
        parentSummary.setId(2L);
        parentSummary.setFullIdentifier("P");
        SpecimenSummaryDTO childSummary = new SpecimenSummaryDTO();
        childSummary.setId(3L);
        childSummary.setFullIdentifier("C");
        when(specimenRepository.findById(1L, Specimen.class)).thenReturn(Optional.of(entity));
        when(specimenMapper.convert(entity)).thenReturn(dto);
        when(hierarchy.systemParentEdges(List.of(1L))).thenReturn(List.<Object[]>of(new Object[]{1L, 2L}));
        when(hierarchy.systemChildEdges(List.of(1L))).thenReturn(List.<Object[]>of(new Object[]{1L, 3L}));
        when(specimenRepository.findAllById(any())).thenReturn(List.of(parent, child));
        when(specimenSummaryMapper.convert(parent)).thenReturn(parentSummary);
        when(specimenSummaryMapper.convert(child)).thenReturn(childSummary);

        SpecimenDTO found = specimenService.findById(1L);

        assertEquals(Set.of(parentSummary), found.getParents());
        assertEquals(Set.of(childSummary), found.getChildren());
    }
}
