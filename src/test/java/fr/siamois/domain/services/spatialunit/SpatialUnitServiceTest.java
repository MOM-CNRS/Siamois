package fr.siamois.domain.services.spatialunit;

import fr.siamois.domain.models.ArkEntity;
import fr.siamois.domain.models.UserInfo;
import fr.siamois.domain.models.ark.Ark;
import fr.siamois.domain.models.auth.Person;
import fr.siamois.domain.models.exceptions.spatialunit.SpatialUnitAlreadyExistsException;
import fr.siamois.domain.models.exceptions.spatialunit.SpatialUnitNotFoundException;
import fr.siamois.domain.models.history.RevisionWithInfo;
import fr.siamois.domain.models.institution.Institution;
import fr.siamois.domain.models.permissions.PermissionConstants;
import fr.siamois.domain.models.recordingunit.RecordingUnit;
import fr.siamois.domain.models.settings.InstitutionSettings;
import fr.siamois.domain.models.spatialunit.SpatialUnit;
import fr.siamois.domain.models.vocabulary.Concept;
import fr.siamois.domain.services.InstitutionService;
import fr.siamois.domain.services.permissions.ProfilePermissionService;
import fr.siamois.domain.services.person.PersonService;
import fr.siamois.domain.services.vocabulary.ConceptService;
import fr.siamois.dto.FilterDTO;
import fr.siamois.dto.PlaceSuggestionDTO;
import fr.siamois.dto.entity.*;
import fr.siamois.dto.entity.vocabulary.ConceptDTO;
import fr.siamois.infrastructure.database.repositories.SpatialUnitRepository;
import fr.siamois.infrastructure.database.repositories.specs.SpatialUnitSpec;
import fr.siamois.mapper.*;
import lombok.extern.slf4j.Slf4j;
import org.junit.jupiter.api.BeforeEach;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@Slf4j
@ExtendWith(MockitoExtension.class)
class SpatialUnitServiceTest {
    private static final OffsetDateTime NOW = OffsetDateTime.of(2024, 1, 15, 12, 0, 0, 0, ZoneOffset.UTC);


    @Mock
    private fr.siamois.domain.services.SpatialContextLinks spatialContextLinks;

    @Mock
    private SpatialUnitRepository spatialUnitRepository;

    @Mock
    private PersonService personService;

    @Mock
    private ProfilePermissionService profilePermissionService;

    @Mock
    private ConceptService conceptService;

    @Mock
    private InstitutionService institutionService;

    @Mock
    private SpatialUnitMapper spatialUnitMapper;
    @Mock
    private RecordingUnitMapper recordingUnitMapper;
    @Mock
    private SpatialUnitSummaryMapper spatialUnitSummaryMapper;
    @Mock
    private InstitutionMapper institutionMapper;
    @Mock
    private ConceptMapper conceptMapper;

    @Mock
    private fr.siamois.infrastructure.database.repositories.actionunit.ActionUnitRepository actionUnitRepository;

    @Mock
    private fr.siamois.infrastructure.database.repositories.recordingunit.RecordingUnitRepository recordingUnitRepository;

    @Mock
    private fr.siamois.infrastructure.database.repositories.DocumentRepository documentRepository;

    @Mock
    private fr.siamois.domain.services.ark.ArkService arkService;

    @Mock
    private fr.siamois.domain.services.EntityLinkGuard entityLinkGuard;

    @Mock
    private SpatialUnitHierarchy hierarchy;

    @InjectMocks
    private SpatialUnitService spatialUnitService;

    SpatialUnit spatialUnit1;

    SpatialUnit spatialUnit2;

    Page<SpatialUnit> p ;
    Pageable pageable;

    SpatialUnitDTO spatialUnit1DTO;

    SpatialUnitDTO spatialUnit2DTO;

    Page<SpatialUnitDTO> pageDTO ;


    @BeforeEach
    void setUp() {
        spatialUnit1 = new SpatialUnit();
        spatialUnit2 = new SpatialUnit();
        spatialUnit1.setId(1L);
        spatialUnit2.setId(2L);
        p = new PageImpl<>(List.of(spatialUnit1, spatialUnit2));
        pageable = PageRequest.of(0, 10);
        spatialUnit1DTO = new SpatialUnitDTO();
        spatialUnit2DTO = new SpatialUnitDTO();
        spatialUnit1DTO.setId(1L);
        spatialUnit2DTO.setId(2L);
        pageDTO = new PageImpl<>(List.of(spatialUnit1DTO, spatialUnit2DTO));


    }



    @Test
    void testFindById_Success() {
        // Arrange
        SpatialUnit spatialUnit = new SpatialUnit();
        spatialUnit.setId(1L);

        // Mock the repository
        when(spatialUnitRepository.findById(1L))
                .thenReturn(Optional.of(spatialUnit));

        // Mock the mapper
        when(spatialUnitMapper.convert(spatialUnit))
                .thenReturn(spatialUnit1DTO);

        // Act
        SpatialUnitDTO actualResult = spatialUnitService.findById(1L);

        // Assert
        assertEquals(spatialUnit1DTO, actualResult);
    }

    @Test
    void findById_hydratesRecordingUnitCount() {
        SpatialUnit spatialUnit = new SpatialUnit();
        spatialUnit.setId(1L);
        SpatialUnitDTO dto = new SpatialUnitDTO();
        dto.setId(1L);

        when(spatialUnitRepository.findById(1L)).thenReturn(Optional.of(spatialUnit));
        when(spatialUnitMapper.convert(spatialUnit)).thenReturn(dto);
        when(recordingUnitRepository.countBySpatialUnitIds(List.of(1L)))
                .thenReturn(List.<Object[]>of(new Object[]{1L, 3L}));

        SpatialUnitDTO result = spatialUnitService.findById(1L);

        assertEquals(3L, result.getRecordingUnitCount());
    }


    @Test
    void testFindById_SpatialUnitNotFoundException() {
        // Arrange
        long id = 1;
        when(spatialUnitRepository.findById(id)).thenReturn(Optional.empty());

        // Act & Assert
        SpatialUnitNotFoundException exception = assertThrows(
                SpatialUnitNotFoundException.class,
                () -> spatialUnitService.findById(id)
        );

        assertEquals("SpatialUnit not found with ID: " + id, exception.getMessage());
    }

    @Test
    void testFindById_Exception() {
        // Arrange
        long id = 1;
        when(spatialUnitRepository.findById(id)).thenThrow(new RuntimeException("Database error"));

        // Act & Assert
        Exception exception = assertThrows(
                Exception.class,
                () -> spatialUnitService.findById(id)
        );

        assertEquals("Database error", exception.getMessage());
    }


    @Test
    void findAllOfInstitution_Success() {
        // Arrange
        Institution institution = new Institution();
        institution.setId(1L);

        // Mock the repository
        when(spatialUnitRepository.findAllOfInstitution(institution.getId()))
                .thenReturn(List.of(spatialUnit1, spatialUnit2));

        // Mock the mapper
        when(spatialUnitMapper.convert(spatialUnit1)).thenReturn(spatialUnit1DTO);
        when(spatialUnitMapper.convert(spatialUnit2)).thenReturn(spatialUnit2DTO);

        // Act
        List<SpatialUnitDTO> actualResult = spatialUnitService.findAllOfInstitution(institution.getId());

        // Assert
        assertEquals(List.of(spatialUnit1DTO, spatialUnit2DTO), actualResult);
    }


    @Test
    void findAllOfInstitution_Exception() {
        // Arrange
        Institution institution = new Institution();
        institution.setId(1L);
        when(spatialUnitRepository.findAllOfInstitution(institution.getId())).thenThrow(new RuntimeException("Database error"));

        // Act & Assert
        Exception exception = assertThrows(
                Exception.class,
                () -> spatialUnitService.findAllOfInstitution(institution.getId())
        );

        assertEquals("Database error", exception.getMessage());
    }

    @Test
    void save_Success() throws SpatialUnitAlreadyExistsException {
        // Arrange
        PersonDTO person = new PersonDTO();
        person.setId(1L);
        InstitutionDTO institutionDTO = new InstitutionDTO();
        institutionDTO.setId(1L);
        UserInfo userInfo = new UserInfo(institutionDTO, person, "fr");

        String name = "SpatialUnitName";
        ConceptDTO type = new ConceptDTO();
        SpatialUnitSummaryDTO parent = new SpatialUnitSummaryDTO(); parent.setId(0L);
        List<SpatialUnitSummaryDTO> parents = List.of(parent);
        SpatialUnitDTO unit = new SpatialUnitDTO();
        unit.setName(name);
        unit.setType(type);
        unit.setParents(new HashSet<>(parents));

        List<SpatialUnitSummaryDTO> children = List.of(new SpatialUnitSummaryDTO(spatialUnit2DTO));
        unit.setChildren(new HashSet<>(children));

        // Mock the repository and services
        when(institutionService.createOrGetSettingsOf(userInfo.getInstitution()))
                .thenReturn(new InstitutionSettings());
        when(conceptService.saveOrGetConcept(type))
                .thenReturn(new Concept());
        when(spatialUnitRepository.save(any(SpatialUnit.class)))
                .thenReturn(spatialUnit1);
        when(spatialUnitRepository.existsById(2L)).thenReturn(true);
        when(spatialUnitRepository.existsById(0L)).thenReturn(true);
        when(institutionService.findById(anyLong()))
                .thenReturn(institutionDTO);
        when(personService.findById(anyLong()))
                .thenReturn(new Person());


        // Mock the mappers
        when(spatialUnitMapper.convert(spatialUnit1))
                .thenReturn(spatialUnit1DTO);



        // Act
        SpatialUnitDTO result = spatialUnitService.save(userInfo, unit);

        // Assert
        assertNotNull(result);
        assertEquals(spatialUnit1DTO, result);
        verify(hierarchy).setChildren(spatialUnit1.getId(), Set.of(2L));
        verify(hierarchy).setParents(spatialUnit1.getId(), Set.of(0L));
    }

    @Test
    void save_withAnUnknownParent_isRejectedBeforeAnythingIsSaved() {
        InstitutionDTO institutionDTO = new InstitutionDTO();
        institutionDTO.setId(1L);
        PersonDTO person = new PersonDTO();
        person.setId(1L);
        UserInfo userInfo = new UserInfo(institutionDTO, person, "fr");
        SpatialUnitSummaryDTO parent = new SpatialUnitSummaryDTO();
        parent.setId(99L);
        SpatialUnitDTO unit = new SpatialUnitDTO();
        unit.setName("X");
        unit.setType(new ConceptDTO());
        unit.setParents(new HashSet<>(Set.of(parent)));
        when(institutionService.createOrGetSettingsOf(institutionDTO)).thenReturn(new InstitutionSettings());
        when(conceptService.saveOrGetConcept(any(ConceptDTO.class))).thenReturn(new Concept());
        when(institutionService.findById(anyLong())).thenReturn(institutionDTO);
        when(personService.findById(anyLong())).thenReturn(new Person());
        when(spatialUnitRepository.existsById(99L)).thenReturn(false);

        assertThrows(SpatialUnitNotFoundException.class, () -> spatialUnitService.save(userInfo, unit));
        verify(spatialUnitRepository, never()).save(any());
    }


    @Test
    void save_neverLooksAtTheNames_homonymousPlacesCanCoexist() throws SpatialUnitAlreadyExistsException {
        InstitutionDTO institutionDTO = new InstitutionDTO(); institutionDTO.setId(1L);
        PersonDTO person = new PersonDTO(); person.setId(1L);
        UserInfo userInfo = new UserInfo(institutionDTO, person, "fr");
        SpatialUnitDTO unit = new SpatialUnitDTO();
        unit.setName("Saint-Denis");
        unit.setType(new ConceptDTO());
        when(institutionService.createOrGetSettingsOf(institutionDTO)).thenReturn(new InstitutionSettings());
        when(conceptService.saveOrGetConcept(any(ConceptDTO.class))).thenReturn(new Concept());
        when(institutionService.findById(anyLong())).thenReturn(institutionDTO);
        when(personService.findById(anyLong())).thenReturn(new Person());
        when(spatialUnitRepository.save(any(SpatialUnit.class))).thenReturn(spatialUnit1);
        when(spatialUnitMapper.convert(any(SpatialUnit.class))).thenReturn(spatialUnit1DTO);

        spatialUnitService.save(userInfo, unit);

        verify(spatialUnitRepository, never()).findByNameAndInstitution(any(), any());
        verify(spatialUnitRepository).save(any(SpatialUnit.class));
    }


    @Test
    void findByArk() {
        // Arrange
        Ark ark = new Ark();
        SpatialUnit spatialUnit = new SpatialUnit();
        when(spatialUnitRepository.findByArk(ark)).thenReturn(Optional.of(spatialUnit));

        // Act
        Optional<SpatialUnit> result = spatialUnitService.findByArk(ark);

        // Assert
        assertTrue(result.isPresent());
        assertEquals(spatialUnit, result.get());
        verify(spatialUnitRepository, times(1)).findByArk(ark);
    }

    @Test
    void findWithoutArk() {
        // Arrange
        Institution institution = new Institution();
        institution.setId(1L);
        SpatialUnit spatialUnit = new SpatialUnit();
        when(spatialUnitRepository.findAllByArkIsNullAndCreatedByInstitution(institution))
                .thenReturn(List.of(spatialUnit));

        // Act
        List<? extends ArkEntity> result = spatialUnitService.findWithoutArk(institution);

        // Assert
        assertNotNull(result);
        assertEquals(1, result.size());
        assertEquals(spatialUnit, result.get(0));
        verify(spatialUnitRepository, times(1)).findAllByArkIsNullAndCreatedByInstitution(institution);
    }

    @Test
    void save() {
        // Arrange
        SpatialUnitDTO spatialUnit = new SpatialUnitDTO();
        when(spatialUnitMapper.invertConvert(any(SpatialUnitDTO.class))).thenReturn(new SpatialUnit());
        when(spatialUnitRepository.save(any(SpatialUnit.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(spatialUnitMapper.convert(any(SpatialUnit.class))).thenReturn(new SpatialUnitDTO());
        // Act
        AbstractEntityDTO result = spatialUnitService.save(spatialUnit);

        // Assert
        assertNotNull(result);
        assertEquals(spatialUnit, result);
        verify(spatialUnitRepository, times(1)).save(any(SpatialUnit.class));
    }

    @Test
    void countByInstitution_success() {
        when(spatialUnitRepository.countByCreatedByInstitutionId(3L)).thenReturn(3L);
        assertEquals(3, spatialUnitService.countByInstitutionId(3L));
    }

    @Test
    void test_countChildrenByParent() {
        SpatialUnit su = new SpatialUnit();
        su.setId(1L);

        when(hierarchy.countChildren(List.of(1L))).thenReturn(List.<Object[]>of(new Object[]{1L, 1L}));

        long result = spatialUnitService.countChildrenByParent(su);

        assertEquals(1L, result);
    }

    @Test
    void test_countParentByChild() {
        SpatialUnitDTO su = new SpatialUnitDTO();
        su.setId(1L);

        when(hierarchy.countParents(List.of(1L))).thenReturn(List.<Object[]>of(new Object[]{1L, 1L}));

        long result = spatialUnitService.countParentsByChild(su);

        assertEquals(1L, result);
    }

    @Test
    void test_findRootsOf() {
        // Arrange
        SpatialUnit su1 = new SpatialUnit();
        su1.setId(1L);

        SpatialUnit su2 = new SpatialUnit();
        su2.setId(2L);

        SpatialUnit su3 = new SpatialUnit();
        su3.setId(3L);

        Institution institution = new Institution();
        institution.setId(1L);

        // Mock the repository
        when(spatialUnitRepository.findAllOfInstitution(institution.getId()))
                .thenReturn(List.of(su1, su2, su3));

        when(hierarchy.countParents(anyCollection()))
                .thenReturn(List.<Object[]>of(new Object[]{su2.getId(), 1L}, new Object[]{su3.getId(), 1L}));

        // Mock the mapper
        SpatialUnitDTO su1DTO = new SpatialUnitDTO();
        when(spatialUnitMapper.convert(su1)).thenReturn(su1DTO);

        // Act
        List<SpatialUnitDTO> roots = spatialUnitService.findRootsOf(institution.getId());

        // Assert
        assertThat(roots)
                .hasSize(1)
                .containsExactly(su1DTO);
    }


    @Test
    void test_findDirectChildrensOf() {
        SpatialUnit su1 = new SpatialUnit();
        su1.setId(1L);

        SpatialUnit su2 = new SpatialUnit();
        su2.setId(2L);

        SpatialUnit su3 = new SpatialUnit();
        su3.setId(3L);

        when(hierarchy.childIdsOf(su1.getId())).thenReturn(Set.of(2L, 3L));
        when(spatialUnitRepository.findAllByIdInOrderByCreationTimeDescIdDesc(Set.of(2L, 3L))).thenReturn(List.of(su2, su3));

        List<SpatialUnitDTO> result = spatialUnitService.findDirectChildrensOf(su1.getId());

        assertThat(result)
                .hasSize(2);
    }


    @Test
    void returnsTrue_whenUserHasCreatePlacesPermission() {
        PersonDTO person = new PersonDTO();
        person.setId(1L);
        InstitutionDTO i = new InstitutionDTO();
        i.setId(1L);
        UserInfo user = new UserInfo(i, person, "fr");

        when(profilePermissionService.hasOrganizationPermission(user, PermissionConstants.ORGANIZATION_MANAGE_PLACES)).thenReturn(true);

        assertTrue(spatialUnitService.hasCreatePermission(user));
    }

    @Test
    void returnsFalse_whenUserHasNoPermissions() {
        PersonDTO person = new PersonDTO();
        person.setId(1L);
        InstitutionDTO i = new InstitutionDTO();
        i.setId(1L);
        UserInfo user = new UserInfo(i, person, "fr");

        when(profilePermissionService.hasOrganizationPermission(user, PermissionConstants.ORGANIZATION_MANAGE_PLACES)).thenReturn(false);

        assertFalse(spatialUnitService.hasCreatePermission(user));
    }

    @Test
    void shouldReturnDirectParentsAsList() {
        // given
        Long id = 1L;
        SpatialUnit parent1 = new SpatialUnit();
        parent1.setId(1L);
        SpatialUnit parent2 = new SpatialUnit();
        when(hierarchy.parentIdsOf(id)).thenReturn(Set.of(1L));
        when(spatialUnitRepository.findAllByIdInOrderByCreationTimeDescIdDesc(Set.of(1L))).thenReturn(List.of(parent1, parent2));

        // when
        spatialUnitService.findDirectParentsOf(id);

        // then
        verify(spatialUnitRepository).findAllByIdInOrderByCreationTimeDescIdDesc(Set.of(1L));
        verifyNoMoreInteractions(spatialUnitRepository);
    }

    @Test
    void shouldReturnEmptyListWhenNoParentsFound() {
        // given
        Long id = 2L;
        when(hierarchy.parentIdsOf(id)).thenReturn(Set.of());
        when(spatialUnitRepository.findAllByIdInOrderByCreationTimeDescIdDesc(Set.of())).thenReturn(List.of());

        // when
       spatialUnitService.findDirectParentsOf(id);

        // then
        verify(spatialUnitRepository).findAllByIdInOrderByCreationTimeDescIdDesc(Set.of());
        verifyNoMoreInteractions(spatialUnitRepository);
    }

    @SuppressWarnings("unchecked")
    @Test
    void restore_shouldSaveRevisionFromHistory() {
        // GIVEN
        SpatialUnit spatialUnit = new SpatialUnit();
        RevisionWithInfo<SpatialUnit> history = mock(RevisionWithInfo.class);
        when(history.entity()).thenReturn(spatialUnit);

        // WHEN
        spatialUnitService.restore(history);

        // THEN
        ArgumentCaptor<SpatialUnit> captor = ArgumentCaptor.forClass(SpatialUnit.class);
        verify(spatialUnitRepository).save(captor.capture());

        // Vérifie que c’est bien le spatialUnit récupéré du history
        assertSame(spatialUnit, captor.getValue());
    }
    

    @Test
    void whenNoActionUnit_thenReturnsEmpty() {
        // given
        RecordingUnitDTO unit = mock(RecordingUnitDTO.class);
        when(recordingUnitMapper.invertConvert(any(RecordingUnitDTO.class))).thenReturn(new RecordingUnit());

        // when
        List<SpatialUnitSummaryDTO> result = spatialUnitService.getSpatialUnitOptionsFor(unit);

        // then
        assertThat(result).isEmpty();
        verifyNoInteractions(spatialUnitRepository);
    }


    @Test
    void existsChildrenByParentAndInstitution_shouldReturnTrue_whenChildrenExist() {
        // Arrange
        Long parentId = 1L;
        Long institutionId = 10L;
        when(hierarchy.childIdsOf(parentId)).thenReturn(Set.of(5L));
        when(spatialUnitRepository.existsByIdInAndCreatedByInstitutionId(Set.of(5L), institutionId))
                .thenReturn(true);

        // Act
        boolean result = spatialUnitService.existsChildrenByParentAndInstitution(parentId, institutionId);

        // Assert
        assertTrue(result);
        verify(spatialUnitRepository, times(1))
                .existsByIdInAndCreatedByInstitutionId(Set.of(5L), institutionId);
    }

    @Test
    void existsRootChildrenByInstitution_ShouldReturnTrue_WhenChildrenExist() {
        // Arrange
        Long institutionId = 1L;
        when(hierarchy.definitionIds()).thenReturn(Set.of(7L));
        when(spatialUnitRepository.existsRootByInstitution(institutionId, Set.of(7L)))
                .thenReturn(true);

        // Act
        boolean result = spatialUnitService.existsRootChildrenByInstitution(institutionId);

        // Assert
        assertTrue(result, "La méthode doit retourner true si des enfants existent.");
    }

    @Test
    void existsRootChildrenByParent_ShouldReturnTrue_WhenChildrenExist() {
        // Arrange
        Long spatialUnitId = 1L;
        when(hierarchy.hasChild(spatialUnitId)).thenReturn(true);

        // Act
        boolean result = spatialUnitService.existsRootChildrenByParent(spatialUnitId);

        // Assert
        assertTrue(result, "La méthode doit retourner true si des enfants existent.");
    }

    @Test
    void testFindNextByInstitution_ShouldReturnNextSpatialUnit() {
        // Arrange
        InstitutionDTO institutionDTO = new InstitutionDTO();
        institutionDTO.setId(1L);
        SpatialUnitDTO currentDTO = new SpatialUnitDTO();
        currentDTO.setCreationTime(NOW);

        SpatialUnit nextEntity = new SpatialUnit();
        SpatialUnitDTO nextDTO = new SpatialUnitDTO();

        when(spatialUnitRepository.findNext(eq(1L), any(), any()))
                .thenReturn(Optional.of(nextEntity));
        when(spatialUnitMapper.convert(nextEntity)).thenReturn(nextDTO);

        // Act
        SpatialUnitDTO result = spatialUnitService.findNextByInstitution(institutionDTO, currentDTO);

        // Assert
        assertNotNull(result);
        assertEquals(nextDTO, result);
        verify(spatialUnitRepository, never()).findFirstByCreatedByInstitutionIdOrderByCreationTimeAsc(anyLong());
    }

    @Test
    void testFindNextByInstitution_ShouldWrapAroundToOldest() {
        // Arrange
        InstitutionDTO institutionDTO = new InstitutionDTO();
        institutionDTO.setId(1L);
        SpatialUnitDTO currentDTO = new SpatialUnitDTO();

        SpatialUnit oldestEntity = new SpatialUnit();
        SpatialUnitDTO oldestDTO = new SpatialUnitDTO();

        // No "next" found
        when(spatialUnitRepository.findNext(anyLong(), any(), any()))
                .thenReturn(Optional.empty());
        // Should trigger the wrap around call
        when(spatialUnitRepository.findFirstByCreatedByInstitutionIdOrderByCreationTimeAsc(1L))
                .thenReturn(Optional.of(oldestEntity));
        when(spatialUnitMapper.convert(oldestEntity)).thenReturn(oldestDTO);

        // Act
        SpatialUnitDTO result = spatialUnitService.findNextByInstitution(institutionDTO, currentDTO);

        // Assert
        assertEquals(oldestDTO, result);
    }

    @Test
    void testFindPreviousByInstitution_ShouldReturnPreviousSpatialUnit() {
        // Arrange
        InstitutionDTO institutionDTO = new InstitutionDTO();
        institutionDTO.setId(1L);
        SpatialUnitDTO currentDTO = new SpatialUnitDTO();
        currentDTO.setCreationTime(NOW);

        SpatialUnit prevEntity = new SpatialUnit();
        SpatialUnitDTO prevDTO = new SpatialUnitDTO();

        when(spatialUnitRepository.findPrevious(eq(1L), any(), any()))
                .thenReturn(Optional.of(prevEntity));
        when(spatialUnitMapper.convert(prevEntity)).thenReturn(prevDTO);

        // Act
        SpatialUnitDTO result = spatialUnitService.findPreviousByInstitution(institutionDTO, currentDTO);

        // Assert
        assertNotNull(result);
        assertEquals(prevDTO, result);
    }

    @Test
    void testFindPreviousByInstitution_ShouldWrapAroundToMostRecent() {
        // Arrange
        InstitutionDTO institutionDTO = new InstitutionDTO();
        institutionDTO.setId(1L);
        SpatialUnitDTO currentDTO = new SpatialUnitDTO();

        SpatialUnit mostRecentEntity = new SpatialUnit();
        SpatialUnitDTO mostRecentDTO = new SpatialUnitDTO();

        // No "previous" found
        when(spatialUnitRepository.findPrevious(anyLong(), any(), any()))
                .thenReturn(Optional.empty());
        // Should trigger the wrap around call
        when(spatialUnitRepository.findFirstByCreatedByInstitutionIdOrderByCreationTimeDesc(1L))
                .thenReturn(Optional.of(mostRecentEntity));
        when(spatialUnitMapper.convert(mostRecentEntity)).thenReturn(mostRecentDTO);

        // Act
        SpatialUnitDTO result = spatialUnitService.findPreviousByInstitution(institutionDTO, currentDTO);

        // Assert
        assertEquals(mostRecentDTO, result);
    }

    @Test
    void testToggleValidated_CycleLogic() {
        // Arrange
        Long id = 1L;
        SpatialUnit unit = new SpatialUnit();
        when(spatialUnitRepository.findById(id)).thenReturn(Optional.of(unit));
        when(spatialUnitRepository.save(any(SpatialUnit.class))).thenAnswer(i -> i.getArguments()[0]);
        when(spatialUnitMapper.convert(any(SpatialUnit.class))).thenReturn(new SpatialUnitDTO());

        // 1. Incomplete -> Complete
        unit.setValidationStatus(fr.siamois.domain.models.ValidationStatus.INCOMPLETE);
        spatialUnitService.toggleValidated(id);
        assertEquals(fr.siamois.domain.models.ValidationStatus.COMPLETE, unit.getValidationStatus());

        // 2. Complete -> Validated
        spatialUnitService.toggleValidated(id);
        assertEquals(fr.siamois.domain.models.ValidationStatus.VALIDATED, unit.getValidationStatus());

        // 3. Validated -> Incomplete
        spatialUnitService.toggleValidated(id);
        assertEquals(fr.siamois.domain.models.ValidationStatus.INCOMPLETE, unit.getValidationStatus());
    }

    @Test
    void testToggleValidated_NotFound_ThrowsException() {
        // Arrange
        when(spatialUnitRepository.findById(99L)).thenReturn(Optional.empty());

        // Act & Assert
        assertThrows(fr.siamois.domain.models.exceptions.actionunit.ActionUnitNotFoundException.class,
                () -> spatialUnitService.toggleValidated(99L));
    }

    @Test
    void findTop3BySimilarity_ShouldReturnEmptyList_WhenQueryIsBlank() {
        // Arrange
        Long instId = 1L;

        // Act
        List<PlaceSuggestionDTO> resultNull = spatialUnitService.findTop3ByInstitutionIdBySimilarity(instId, null);
        List<PlaceSuggestionDTO> resultEmpty = spatialUnitService.findTop3ByInstitutionIdBySimilarity(instId, "  ");

        // Assert
        assertTrue(resultNull.isEmpty());
        assertTrue(resultEmpty.isEmpty());
        verifyNoInteractions(spatialUnitRepository);
    }

    @Test
    void findTop3BySimilarity_ShouldReturnMappedDtos_WhenResultsExist() {
        // Arrange
        Long instId = 1L;
        String query = "Paris";

        SpatialUnit unit = new SpatialUnit();
        unit.setId(100L);
        unit.setName("Paris Office");
        unit.setInseeCode("PAR-01");
        // Mock category if necessary
        unit.setType(new Concept());

        when(spatialUnitRepository.findTop3ByInstitutionIdBySimilarity(instId, query))
                .thenReturn(List.of(unit));
        when(conceptMapper.convert(any())).thenReturn(new ConceptDTO());

        // Act
        List<PlaceSuggestionDTO> results = spatialUnitService.findTop3ByInstitutionIdBySimilarity(instId, query);

        // Assert
        assertEquals(1, results.size());
        PlaceSuggestionDTO dto = results.get(0);
        assertEquals(100L, dto.getId());
        assertEquals("Paris Office", dto.getName());
        assertEquals("PAR-01", dto.getCode());
        assertEquals("SIAMOIS", dto.getSourceName());
        assertNotNull(dto.getType());
    }

    // ------------------------------------------------------------------
    // findTop3BySimilarity — null query branch
    // ------------------------------------------------------------------

    @Test
    void findTop3BySimilarity_nullQuery_returnsEmpty() {
        assertTrue(spatialUnitService.findTop3ByInstitutionIdBySimilarity(1L, null).isEmpty());
        verify(spatialUnitRepository, never()).findTop3ByInstitutionIdBySimilarity(any(), any());
    }

    // ------------------------------------------------------------------
    // Summary variants
    // ------------------------------------------------------------------

    @Test
    void findAllSummaryOfInstitution_mapsToSummaryDtos() {
        SpatialUnitSummaryDTO summary1 = new SpatialUnitSummaryDTO();
        SpatialUnitSummaryDTO summary2 = new SpatialUnitSummaryDTO();
        when(spatialUnitRepository.findAllOfInstitution(1L)).thenReturn(List.of(spatialUnit1, spatialUnit2));
        when(spatialUnitSummaryMapper.convert(spatialUnit1)).thenReturn(summary1);
        when(spatialUnitSummaryMapper.convert(spatialUnit2)).thenReturn(summary2);

        List<SpatialUnitSummaryDTO> result = spatialUnitService.findAllSummaryOfInstitution(1L);

        assertEquals(List.of(summary1, summary2), result);
    }

    @Test
    void findSummaryRootsOf_returnsOnlyOrphans() {
        SpatialUnitSummaryDTO summary = new SpatialUnitSummaryDTO();
        when(spatialUnitRepository.findAllOfInstitution(1L)).thenReturn(List.of(spatialUnit1, spatialUnit2));
        when(hierarchy.countParents(anyCollection())).thenReturn(List.<Object[]>of(new Object[]{2L, 2L}));
        when(spatialUnitSummaryMapper.convert(spatialUnit1)).thenReturn(summary);

        List<SpatialUnitSummaryDTO> result = spatialUnitService.findSummaryRootsOf(1L);

        assertEquals(List.of(summary), result);
    }

    @Test
    void findDirectChildrensSummaryOf_mapsToSummaryDtos() {
        SpatialUnitSummaryDTO summary = new SpatialUnitSummaryDTO();
        when(hierarchy.childIdsOf(7L)).thenReturn(Set.of(1L));
        when(spatialUnitRepository.findAllByIdInOrderByCreationTimeDescIdDesc(Set.of(1L))).thenReturn(List.of(spatialUnit1));
        when(spatialUnitSummaryMapper.convert(spatialUnit1)).thenReturn(summary);

        List<SpatialUnitSummaryDTO> result = spatialUnitService.findDirectChildrensSummaryOf(7L);

        assertEquals(List.of(summary), result);
    }

    // ------------------------------------------------------------------
    // existsXxx — false branches
    // ------------------------------------------------------------------

    @Test
    void existsChildrenByParentAndInstitution_returnsFalseWhenRepositoryDoes() {
        when(hierarchy.childIdsOf(1L)).thenReturn(Set.of());
        assertFalse(spatialUnitService.existsChildrenByParentAndInstitution(1L, 2L));
    }

    @Test
    void existsRootChildrenByInstitution_returnsFalseWhenRepositoryDoes() {
        when(hierarchy.definitionIds()).thenReturn(Set.of(7L));
        when(spatialUnitRepository.existsRootByInstitution(1L, Set.of(7L))).thenReturn(false);
        assertFalse(spatialUnitService.existsRootChildrenByInstitution(1L));
    }

    @Test
    void existsRootChildrenByParent_returnsFalseWhenRepositoryDoes() {
        when(hierarchy.hasChild(1L)).thenReturn(false);
        assertFalse(spatialUnitService.existsRootChildrenByParent(1L));
    }

    // ------------------------------------------------------------------
    // toggleValidated — IllegalStateException branch (validated == null)
    // ------------------------------------------------------------------

    @Test
    void toggleValidated_unknownStatus_throwsNullPointer() {
        SpatialUnit unit = new SpatialUnit();
        unit.setId(1L);
        unit.setValidationStatus(null);
        when(spatialUnitRepository.findById(1L)).thenReturn(Optional.of(unit));

        assertThrows(NullPointerException.class, () -> spatialUnitService.toggleValidated(1L));
    }

    // ------------------------------------------------------------------
    // getSpatialUnitOptionsFor — three branches
    // ------------------------------------------------------------------

    @Test
    void getSpatialUnitOptionsFor_nullActionUnit_returnsEmpty() {
        RecordingUnitDTO dto = new RecordingUnitDTO();
        when(recordingUnitMapper.invertConvert(dto)).thenReturn(new RecordingUnit());

        List<SpatialUnitSummaryDTO> result = spatialUnitService.getSpatialUnitOptionsFor(dto);

        assertTrue(result.isEmpty());
    }

    @Test
    void getSpatialUnitOptionsFor_actionUnitNotInRepository_returnsEmpty() {
        RecordingUnitDTO dto = new RecordingUnitDTO();
        RecordingUnit ru = new RecordingUnit();
        fr.siamois.domain.models.actionunit.ActionUnit au = new fr.siamois.domain.models.actionunit.ActionUnit();
        au.setId(1L);
        ru.setActionUnit(au);
        when(recordingUnitMapper.invertConvert(dto)).thenReturn(ru);
        when(actionUnitRepository.findById(1L)).thenReturn(Optional.empty());

        List<SpatialUnitSummaryDTO> result = spatialUnitService.getSpatialUnitOptionsFor(dto);

        assertTrue(result.isEmpty());
    }

    @Test
    void getSpatialUnitOptionsFor_returnsRootsAndDescendants_dedupedByInsertionOrder() {
        RecordingUnitDTO dto = new RecordingUnitDTO();
        RecordingUnit ru = new RecordingUnit();
        fr.siamois.domain.models.actionunit.ActionUnit au = new fr.siamois.domain.models.actionunit.ActionUnit();
        au.setId(1L);
        SpatialUnit root = new SpatialUnit();
        root.setId(10L);
        au.setSpatialContext(Set.of(root));
        SpatialUnit descendant = new SpatialUnit();
        descendant.setId(20L);
        ru.setActionUnit(au);

        SpatialUnitSummaryDTO rootSummary = new SpatialUnitSummaryDTO();
        rootSummary.setId(10L);
        SpatialUnitSummaryDTO descSummary = new SpatialUnitSummaryDTO();
        descSummary.setId(20L);

        when(recordingUnitMapper.invertConvert(dto)).thenReturn(ru);
        when(actionUnitRepository.findById(1L)).thenReturn(Optional.of(au));
        when(hierarchy.descendantsUpToDepth(anyCollection(), eq(10))).thenReturn(Set.of(20L));
        when(spatialUnitRepository.findAllByIdInOrderByCreationTimeDescIdDesc(Set.of(20L)))
                .thenReturn(List.of(descendant));
        when(spatialUnitSummaryMapper.convert(root)).thenReturn(rootSummary);
        when(spatialUnitSummaryMapper.convert(descendant)).thenReturn(descSummary);

        List<SpatialUnitSummaryDTO> result = spatialUnitService.getSpatialUnitOptionsFor(dto);

        assertEquals(2, result.size());
        assertEquals(10L, result.get(0).getId());
        assertEquals(20L, result.get(1).getId());
    }

    @Test
    void getSpatialUnitOptionsFor_emptyRoots_skipsDescendantLookup() {
        RecordingUnitDTO dto = new RecordingUnitDTO();
        RecordingUnit ru = new RecordingUnit();
        fr.siamois.domain.models.actionunit.ActionUnit au = new fr.siamois.domain.models.actionunit.ActionUnit();
        au.setId(1L);
        au.setSpatialContext(Collections.emptySet());
        ru.setActionUnit(au);

        when(recordingUnitMapper.invertConvert(dto)).thenReturn(ru);
        when(actionUnitRepository.findById(1L)).thenReturn(Optional.of(au));

        List<SpatialUnitSummaryDTO> result = spatialUnitService.getSpatialUnitOptionsFor(dto);

        assertTrue(result.isEmpty());
        verify(hierarchy, never()).descendantsUpToDepth(anyCollection(), anyInt());
    }

    // ------------------------------------------------------------------
    // searchSpatialUnits / countSearchResults / prepareSpecs branches
    // ------------------------------------------------------------------

    @Test
    void searchSpatialUnits_userMode_returnsMappedPage() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(1L);
        FilterDTO filters = new FilterDTO(false);

        when(spatialUnitRepository.findAll(any(Specification.class), eq(pageable))).thenReturn(p);
        when(spatialUnitMapper.convert(any(SpatialUnit.class))).thenReturn(spatialUnit1DTO);

        Page<SpatialUnitDTO> result = spatialUnitService.searchSpatialUnits(inst, filters, pageable);

        assertEquals(2, result.getContent().size());
    }

    @Test
    void searchSpatialUnits_withActionsCountSort_stripsSortFromPageable() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(1L);
        FilterDTO filters = new FilterDTO(false);
        Pageable sortedPageable = PageRequest.of(0, 10,
                org.springframework.data.domain.Sort.by(org.springframework.data.domain.Sort.Direction.ASC,
                        SpatialUnitSpec.ACTIONS_COUNT_SORT));

        ArgumentCaptor<Pageable> pageableCaptor = ArgumentCaptor.forClass(Pageable.class);
        when(spatialUnitRepository.findAll(any(Specification.class), pageableCaptor.capture())).thenReturn(p);
        when(spatialUnitMapper.convert(any(SpatialUnit.class))).thenReturn(spatialUnit1DTO);

        spatialUnitService.searchSpatialUnits(inst, filters, sortedPageable);

        assertTrue(pageableCaptor.getValue().getSort().isUnsorted());
    }

    @Test
    void searchSpatialUnits_hydratesRecordingUnitCountPerRow() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(1L);
        FilterDTO filters = new FilterDTO(false);

        SpatialUnitDTO dto1 = new SpatialUnitDTO();
        dto1.setId(1L);
        SpatialUnitDTO dto2 = new SpatialUnitDTO();
        dto2.setId(2L);

        when(spatialUnitRepository.findAll(any(Specification.class), eq(pageable))).thenReturn(p);
        when(spatialUnitMapper.convert(spatialUnit1)).thenReturn(dto1);
        when(spatialUnitMapper.convert(spatialUnit2)).thenReturn(dto2);
        when(recordingUnitRepository.countBySpatialUnitIds(List.of(1L, 2L)))
                .thenReturn(List.<Object[]>of(new Object[]{1L, 5L}));

        Page<SpatialUnitDTO> result = spatialUnitService.searchSpatialUnits(inst, filters, pageable);

        assertEquals(5L, result.getContent().get(0).getRecordingUnitCount());
        assertEquals(0L, result.getContent().get(1).getRecordingUnitCount());
    }

    @Test
    void searchSpatialUnits_rootOnlyWithoutFilters_runs() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(1L);
        FilterDTO filters = new FilterDTO(true);

        when(spatialUnitRepository.findAll(any(Specification.class), eq(pageable))).thenReturn(p);
        when(spatialUnitMapper.convert(any(SpatialUnit.class))).thenReturn(spatialUnit1DTO);

        Page<SpatialUnitDTO> result = spatialUnitService.searchSpatialUnits(inst, filters, pageable);

        assertEquals(2, result.getContent().size());
    }

    @Test
    void searchSpatialUnits_rootOnlyWithFiltersAndMatches_resolvesClosure() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(1L);
        FilterDTO filters = new FilterDTO(true);
        filters.add(SpatialUnitSpec.NAME_FILTER, "x", FilterDTO.FilterType.CONTAINS);

        when(spatialUnitRepository.findAll(any(Specification.class))).thenReturn(List.of(spatialUnit1, spatialUnit2));
        when(hierarchy.ancestorClosure(anyCollection())).thenReturn(List.of(1L, 2L));
        when(spatialUnitRepository.findAll(any(Specification.class), eq(pageable))).thenReturn(p);
        when(spatialUnitMapper.convert(any(SpatialUnit.class))).thenReturn(spatialUnit1DTO);

        Page<SpatialUnitDTO> result = spatialUnitService.searchSpatialUnits(inst, filters, pageable);

        assertEquals(2, result.getContent().size());
        assertEquals(java.util.Set.of(1L, 2L), filters.getMatchIds());
    }

    @Test
    void searchSpatialUnits_rootOnlyWithFiltersNoMatches_returnsEmpty() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(1L);
        FilterDTO filters = new FilterDTO(true);
        filters.add(SpatialUnitSpec.NAME_FILTER, "nope", FilterDTO.FilterType.CONTAINS);

        when(spatialUnitRepository.findAll(any(Specification.class))).thenReturn(List.of());
        when(spatialUnitRepository.findAll(any(Specification.class), eq(pageable))).thenReturn(new PageImpl<>(List.of()));

        Page<SpatialUnitDTO> result = spatialUnitService.searchSpatialUnits(inst, filters, pageable);

        assertTrue(result.getContent().isEmpty());
        verify(hierarchy, never()).ancestorClosure(anyCollection());
    }

    @Test
    void searchSpatialUnits_rootOnlyWithoutFilters_countsTheWholeContextAsMatches() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(1L);
        FilterDTO filters = new FilterDTO(true);
        when(spatialUnitRepository.findAll(any(Specification.class), eq(pageable))).thenReturn(p);
        when(spatialUnitMapper.convert(any(SpatialUnit.class))).thenReturn(spatialUnit1DTO);
        when(spatialUnitRepository.count(any(Specification.class))).thenReturn(9L);

        Page<SpatialUnitDTO> result = spatialUnitService.searchSpatialUnits(inst, filters, pageable);

        // The page is the roots; the match count is every place, and the filter is left as it was found.
        assertEquals(9L, ((fr.siamois.dto.TreePage<SpatialUnitDTO>) result).getMatchCount());
        assertTrue(filters.isRootOnly());
    }

    @Test
    void searchSpatialUnits_rootOnlyWithFilters_countsTheMatchesAndNotTheRoots() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(1L);
        FilterDTO filters = new FilterDTO(true);
        filters.add(SpatialUnitSpec.NAME_FILTER, "x", FilterDTO.FilterType.CONTAINS);
        when(spatialUnitRepository.findAll(any(Specification.class))).thenReturn(List.of(spatialUnit1, spatialUnit2));
        when(hierarchy.ancestorClosure(anyCollection())).thenReturn(List.of(1L, 2L, 3L));
        when(spatialUnitRepository.findAll(any(Specification.class), eq(pageable))).thenReturn(p);
        when(spatialUnitMapper.convert(any(SpatialUnit.class))).thenReturn(spatialUnit1DTO);

        Page<SpatialUnitDTO> result = spatialUnitService.searchSpatialUnits(inst, filters, pageable);

        // Two places match; the third of the closure is only an ancestor leading to them.
        assertEquals(2L, ((fr.siamois.dto.TreePage<SpatialUnitDTO>) result).getMatchCount());
        verify(spatialUnitRepository, never()).count(any(Specification.class));
    }

    @Test
    void searchSpatialUnits_notRootOnly_isAPlainPage() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(1L);
        when(spatialUnitRepository.findAll(any(Specification.class), eq(pageable))).thenReturn(p);
        when(spatialUnitMapper.convert(any(SpatialUnit.class))).thenReturn(spatialUnit1DTO);

        Page<SpatialUnitDTO> result = spatialUnitService.searchSpatialUnits(inst, new FilterDTO(false), pageable);

        assertFalse(result instanceof fr.siamois.dto.TreePage);
    }

    @Test
    void searchChildrenTree_withoutAFilter_listsEveryChildOfTheParent() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(1L);
        SpatialUnitDTO parent = new SpatialUnitDTO();
        parent.setId(7L);
        when(spatialUnitRepository.findAll(any(Specification.class), eq(pageable))).thenReturn(p);
        when(spatialUnitMapper.convert(any(SpatialUnit.class))).thenReturn(spatialUnit1DTO);

        Page<SpatialUnitDTO> result = spatialUnitService.searchChildrenTree(inst, parent, new FilterDTO(true), pageable);

        assertEquals(2, result.getContent().size());
        verify(hierarchy, never()).ancestorClosure(anyCollection());
    }

    @Test
    void searchChildrenTree_withAFilter_keepsTheChildrenInTheClosure() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(1L);
        SpatialUnitDTO parent = new SpatialUnitDTO();
        parent.setId(7L);
        FilterDTO filters = new FilterDTO(true);
        filters.add(SpatialUnitSpec.NAME_FILTER, "x", FilterDTO.FilterType.CONTAINS);
        when(spatialUnitRepository.findAll(any(Specification.class))).thenReturn(List.of(spatialUnit2));
        when(hierarchy.ancestorClosure(anyCollection())).thenReturn(List.of(1L, 2L));
        when(spatialUnitRepository.findAll(any(Specification.class), eq(pageable))).thenReturn(p);
        when(spatialUnitMapper.convert(any(SpatialUnit.class))).thenReturn(spatialUnit1DTO);

        Page<SpatialUnitDTO> result = spatialUnitService.searchChildrenTree(inst, parent, filters, pageable);

        assertEquals(2, result.getContent().size());
        assertEquals(java.util.Set.of(2L), filters.getMatchIds());
    }

    @Test
    void searchChildrenTree_withAFilterThatMatchesNothing_hasNoChild() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(1L);
        SpatialUnitDTO parent = new SpatialUnitDTO();
        parent.setId(7L);
        FilterDTO filters = new FilterDTO(true);
        filters.add(SpatialUnitSpec.NAME_FILTER, "nope", FilterDTO.FilterType.CONTAINS);
        when(spatialUnitRepository.findAll(any(Specification.class))).thenReturn(List.of());
        when(spatialUnitRepository.findAll(any(Specification.class), eq(pageable))).thenReturn(new PageImpl<>(List.of()));

        Page<SpatialUnitDTO> result = spatialUnitService.searchChildrenTree(inst, parent, filters, pageable);

        assertTrue(result.getContent().isEmpty());
        verify(hierarchy, never()).ancestorClosure(anyCollection());
    }

    @Test
    void searchSpatialUnits_rootOnlyWithScopeNameFilter_appliesScopeSpecAndRuns() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(1L);
        FilterDTO filters = new FilterDTO(true);
        filters.addScopeFilter(SpatialUnitSpec.NAME_FILTER, "scoped", FilterDTO.FilterType.CONTAINS);

        when(spatialUnitRepository.findAll(any(Specification.class), eq(pageable))).thenReturn(p);
        when(spatialUnitMapper.convert(any(SpatialUnit.class))).thenReturn(spatialUnit1DTO);

        Page<SpatialUnitDTO> result = spatialUnitService.searchSpatialUnits(inst, filters, pageable);

        assertEquals(2, result.getContent().size());
    }

    @Test
    void searchSpatialUnits_rootOnlyWithScopeCategoryFilter_appliesScopeSpecAndRuns() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(1L);
        FilterDTO filters = new FilterDTO(true);
        filters.addScopeFilter(SpatialUnitSpec.TYPE_FILTER, List.of(9L), FilterDTO.FilterType.CONTAINS);

        when(spatialUnitRepository.findAll(any(Specification.class), eq(pageable))).thenReturn(p);
        when(spatialUnitMapper.convert(any(SpatialUnit.class))).thenReturn(spatialUnit1DTO);

        Page<SpatialUnitDTO> result = spatialUnitService.searchSpatialUnits(inst, filters, pageable);

        assertEquals(2, result.getContent().size());
    }

    @Test
    void searchSpatialUnits_rootOnlyWithScopeParentFilter_appliesScopeSpecAndRuns() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(1L);
        FilterDTO filters = new FilterDTO(true);
        filters.addScopeFilter(SpatialUnitSpec.PARENT_FILTER, List.of(7L), FilterDTO.FilterType.CONTAINS);

        when(spatialUnitRepository.findAll(any(Specification.class), eq(pageable))).thenReturn(p);
        when(spatialUnitMapper.convert(any(SpatialUnit.class))).thenReturn(spatialUnit1DTO);

        Page<SpatialUnitDTO> result = spatialUnitService.searchSpatialUnits(inst, filters, pageable);

        assertEquals(2, result.getContent().size());
    }

    @Test
    void searchSpatialUnits_rootOnlyWithScopeParentFilter_andUserFilterMatches_keepsScopeAcrossClosure() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(1L);
        FilterDTO filters = new FilterDTO(true);
        filters.addScopeFilter(SpatialUnitSpec.PARENT_FILTER, List.of(7L), FilterDTO.FilterType.CONTAINS);
        filters.add(SpatialUnitSpec.NAME_FILTER, "x", FilterDTO.FilterType.CONTAINS);

        when(spatialUnitRepository.findAll(any(Specification.class))).thenReturn(List.of(spatialUnit1, spatialUnit2));
        when(hierarchy.ancestorClosure(anyCollection())).thenReturn(List.of(1L, 2L));
        when(spatialUnitRepository.findAll(any(Specification.class), eq(pageable))).thenReturn(p);
        when(spatialUnitMapper.convert(any(SpatialUnit.class))).thenReturn(spatialUnit1DTO);

        Page<SpatialUnitDTO> result = spatialUnitService.searchSpatialUnits(inst, filters, pageable);

        assertEquals(2, result.getContent().size());
    }

    @Test
    void searchSpatialUnits_userModeWithCategoryFilter_runs() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(1L);
        FilterDTO filters = new FilterDTO(false);
        filters.add(SpatialUnitSpec.NAME_FILTER, "x", FilterDTO.FilterType.CONTAINS);
        filters.add(SpatialUnitSpec.TYPE_FILTER, List.of(5L, 6L), FilterDTO.FilterType.CONTAINS);

        when(spatialUnitRepository.findAll(any(Specification.class), eq(pageable)))
                .thenReturn(new PageImpl<>(List.of()));

        Page<SpatialUnitDTO> result = spatialUnitService.searchSpatialUnits(inst, filters, pageable);

        assertTrue(result.getContent().isEmpty());
    }

    @Test
    void countSearchResults_delegatesToRepository() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(1L);
        FilterDTO filters = new FilterDTO(false);
        when(spatialUnitRepository.count(any(Specification.class))).thenReturn(17L);

        assertEquals(17, spatialUnitService.countSearchResults(inst, filters));
    }

    // ------------------------------------------------------------------
    // findMatchingInInstitutionByName
    // ------------------------------------------------------------------

    @Test
    void findMatchingInInstitutionByName_returnsMappedDtos() {
        InstitutionDTO inst = new InstitutionDTO();
        inst.setId(1L);

        when(spatialUnitRepository.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(spatialUnit1)));
        when(spatialUnitMapper.convert(spatialUnit1)).thenReturn(spatialUnit1DTO);

        List<SpatialUnitDTO> result = spatialUnitService.findMatchingInInstitutionByName(inst, "q", 25);

        assertEquals(List.of(spatialUnit1DTO), result);
    }

    // ------------------------------------------------------------------
    // searchSpatialUnitsInSpatialUnit
    // ------------------------------------------------------------------

    @Test
    void searchSpatialUnitsInSpatialUnit_happyPath_delegatesAndMapsPage() {
        InstitutionDTO inst = new InstitutionDTO(); inst.setId(1L);
        SpatialUnitDTO parent = new SpatialUnitDTO(); parent.setId(5L);
        FilterDTO filters = new FilterDTO(false);

        when(spatialUnitRepository.findAll(any(Specification.class), eq(pageable))).thenReturn(p);
        when(spatialUnitMapper.convert(spatialUnit1)).thenReturn(spatialUnit1DTO);
        when(spatialUnitMapper.convert(spatialUnit2)).thenReturn(spatialUnit2DTO);

        Page<SpatialUnitDTO> result =
                spatialUnitService.searchSpatialUnitsInSpatialUnit(inst, parent, filters, pageable);

        assertEquals(2, result.getTotalElements());
        verify(spatialUnitRepository).findAll(any(Specification.class), eq(pageable));
    }

    @Test
    void searchSpatialUnitsInSpatialUnit_emptyPage_returnsEmptyAndSkipsMapper() {
        InstitutionDTO inst = new InstitutionDTO(); inst.setId(1L);
        SpatialUnitDTO parent = new SpatialUnitDTO(); parent.setId(5L);
        FilterDTO filters = new FilterDTO(false);

        when(spatialUnitRepository.findAll(any(Specification.class), eq(pageable)))
                .thenReturn(new PageImpl<>(List.of()));

        Page<SpatialUnitDTO> result =
                spatialUnitService.searchSpatialUnitsInSpatialUnit(inst, parent, filters, pageable);

        assertTrue(result.isEmpty());
        verifyNoInteractions(spatialUnitMapper);
    }

    @Test
    void searchSpatialUnitsInSpatialUnit_rootOnlyFalse_neverCallsListFindAll() {
        InstitutionDTO inst = new InstitutionDTO(); inst.setId(1L);
        SpatialUnitDTO parent = new SpatialUnitDTO(); parent.setId(5L);
        FilterDTO filters = new FilterDTO(false);
        filters.add(SpatialUnitSpec.NAME_FILTER, "site", FilterDTO.FilterType.CONTAINS);

        when(spatialUnitRepository.findAll(any(Specification.class), eq(pageable)))
                .thenReturn(new PageImpl<>(List.of()));

        spatialUnitService.searchSpatialUnitsInSpatialUnit(inst, parent, filters, pageable);

        verify(spatialUnitRepository, never()).findAll(any(Specification.class));
    }

    @Test
    void searchSpatialUnitsInSpatialUnit_rootOnlyTrue_noUserFilters_neverResolveClosure() {
        InstitutionDTO inst = new InstitutionDTO(); inst.setId(1L);
        SpatialUnitDTO parent = new SpatialUnitDTO(); parent.setId(5L);
        FilterDTO filters = new FilterDTO(true);

        when(spatialUnitRepository.findAll(any(Specification.class), eq(pageable)))
                .thenReturn(new PageImpl<>(List.of(spatialUnit1)));
        when(spatialUnitMapper.convert(spatialUnit1)).thenReturn(spatialUnit1DTO);

        spatialUnitService.searchSpatialUnitsInSpatialUnit(inst, parent, filters, pageable);

        verify(spatialUnitRepository, never()).findAll(any(Specification.class));
        verify(hierarchy, never()).ancestorClosure(anyCollection());
    }

    @Test
    void searchSpatialUnitsInSpatialUnit_rootOnlyTrue_withUserFilters_matchesFound_setsClosureAndMatchIds() {
        InstitutionDTO inst = new InstitutionDTO(); inst.setId(1L);
        SpatialUnitDTO parent = new SpatialUnitDTO(); parent.setId(5L);
        FilterDTO filters = new FilterDTO(true);
        filters.add(SpatialUnitSpec.NAME_FILTER, "fouille", FilterDTO.FilterType.CONTAINS);

        when(spatialUnitRepository.findAll(any(Specification.class)))
                .thenReturn(List.of(spatialUnit1));
        when(hierarchy.ancestorClosure(List.of(1L)))
                .thenReturn(List.of(1L, 10L));
        when(spatialUnitRepository.findAll(any(Specification.class), eq(pageable)))
                .thenReturn(new PageImpl<>(List.of(spatialUnit1)));
        when(spatialUnitMapper.convert(spatialUnit1)).thenReturn(spatialUnit1DTO);

        spatialUnitService.searchSpatialUnitsInSpatialUnit(inst, parent, filters, pageable);

        verify(spatialUnitRepository).findAll(any(Specification.class));
        verify(hierarchy).ancestorClosure(List.of(1L));
        assertThat(filters.getMatchIds()).containsExactly(1L);
        assertThat(new HashSet<>(filters.getAncestorClosure())).isEqualTo(Set.of(1L, 10L));
    }

    @Test
    void searchSpatialUnitsInSpatialUnit_rootOnlyTrue_withUserFilters_noMatches_emptyClosureNoAncestorCall() {
        InstitutionDTO inst = new InstitutionDTO(); inst.setId(1L);
        SpatialUnitDTO parent = new SpatialUnitDTO(); parent.setId(5L);
        FilterDTO filters = new FilterDTO(true);
        filters.add(SpatialUnitSpec.NAME_FILTER, "absent", FilterDTO.FilterType.CONTAINS);

        when(spatialUnitRepository.findAll(any(Specification.class)))
                .thenReturn(List.of());
        when(spatialUnitRepository.findAll(any(Specification.class), eq(pageable)))
                .thenReturn(new PageImpl<>(List.of()));

        Page<SpatialUnitDTO> result =
                spatialUnitService.searchSpatialUnitsInSpatialUnit(inst, parent, filters, pageable);

        assertTrue(result.isEmpty());
        verify(hierarchy, never()).ancestorClosure(anyCollection());
        assertTrue(filters.getAncestorClosure().isEmpty());
    }

    @Test
    void searchSpatialUnitsInSpatialUnit_cachedClosure_skipsFindAllListAndAncestorClosure() {
        InstitutionDTO inst = new InstitutionDTO(); inst.setId(1L);
        SpatialUnitDTO parent = new SpatialUnitDTO(); parent.setId(5L);
        FilterDTO filters = new FilterDTO(true);
        filters.add(SpatialUnitSpec.NAME_FILTER, "fouille", FilterDTO.FilterType.CONTAINS);
        filters.setAncestorClosure(Set.of(1L, 2L));

        when(spatialUnitRepository.findAll(any(Specification.class), eq(pageable)))
                .thenReturn(new PageImpl<>(List.of()));

        spatialUnitService.searchSpatialUnitsInSpatialUnit(inst, parent, filters, pageable);

        verify(spatialUnitRepository, never()).findAll(any(Specification.class));
        verify(hierarchy, never()).ancestorClosure(anyCollection());
    }

    @Test
    void updatePlace_success() throws SpatialUnitAlreadyExistsException {
        InstitutionDTO institution = new InstitutionDTO();
        institution.setId(10L);
        institution.setName("Org");
        UserInfo userInfo = new UserInfo(institution, new PersonDTO(), "fr");

        ConceptDTO category = new ConceptDTO();
        category.setId(42L);

        SpatialUnit existing = new SpatialUnit();
        existing.setId(5L);
        existing.setName("Ancien");

        SpatialUnitDTO dto = new SpatialUnitDTO();
        dto.setId(5L);
        dto.setName("Ancien");
        dto.setType(category);

        when(spatialUnitRepository.findById(5L)).thenReturn(Optional.of(existing));
        when(spatialUnitMapper.convert(any(SpatialUnit.class))).thenReturn(dto);
        when(spatialUnitMapper.invertConvert(any(SpatialUnitDTO.class))).thenAnswer(invocation -> {
            SpatialUnitDTO input = invocation.getArgument(0);
            SpatialUnit unit = new SpatialUnit();
            unit.setId(input.getId());
            unit.setName(input.getName());
            unit.setAddress(input.getAddress());
            return unit;
        });
        when(conceptService.saveOrGetConcept(any(ConceptDTO.class))).thenReturn(new Concept());
        when(spatialUnitRepository.save(any(SpatialUnit.class))).thenAnswer(invocation -> invocation.getArgument(0));

        SpatialUnitDTO result = spatialUnitService.updatePlace(
                userInfo, 5L, "Nouveau", null, null, 42, true);

        assertThat(result.getId()).isEqualTo(5L);
        assertThat(result.getPlaceNumber()).isEqualTo(42);
        verify(spatialUnitRepository).save(any(SpatialUnit.class));
    }

    @Test
    void updatePlaceDetails_appliesTheEditsAndSaves() {
        SpatialUnit existing = new SpatialUnit();
        existing.setId(5L);
        SpatialUnitDTO dto = new SpatialUnitDTO();
        dto.setId(5L);
        dto.setType(new ConceptDTO());
        dto.setComments("avant");

        when(spatialUnitRepository.findById(5L)).thenReturn(Optional.of(existing));
        when(spatialUnitMapper.convert(any(SpatialUnit.class))).thenReturn(dto);
        when(spatialUnitMapper.invertConvert(any(SpatialUnitDTO.class))).thenAnswer(invocation -> {
            SpatialUnitDTO input = invocation.getArgument(0);
            SpatialUnit unit = new SpatialUnit();
            unit.setId(input.getId());
            unit.setComments(input.getComments());
            return unit;
        });
        when(conceptService.saveOrGetConcept(any(ConceptDTO.class))).thenReturn(new Concept());
        when(spatialUnitRepository.save(any(SpatialUnit.class))).thenAnswer(invocation -> invocation.getArgument(0));

        spatialUnitService.updatePlaceDetails(5L, edited -> edited.setComments("après"));

        org.mockito.ArgumentCaptor<SpatialUnit> saved = org.mockito.ArgumentCaptor.forClass(SpatialUnit.class);
        verify(spatialUnitRepository).save(saved.capture());
        assertThat(saved.getValue().getComments()).isEqualTo("après");
    }

    @Test
    void updatePlace_renamingToAnExistingName_isAllowed() throws SpatialUnitAlreadyExistsException {
        InstitutionDTO institution = new InstitutionDTO();
        institution.setId(10L);
        UserInfo userInfo = new UserInfo(institution, new PersonDTO(), "fr");

        SpatialUnit existing = new SpatialUnit();
        existing.setId(5L);
        SpatialUnitDTO dto = new SpatialUnitDTO();
        dto.setId(5L);
        when(spatialUnitRepository.findById(5L)).thenReturn(Optional.of(existing));
        when(spatialUnitMapper.convert(existing)).thenReturn(dto);
        when(spatialUnitMapper.invertConvert(any(SpatialUnitDTO.class))).thenReturn(existing);
        when(spatialUnitRepository.save(existing)).thenReturn(existing);

        spatialUnitService.updatePlace(userInfo, 5L, "Doublon", null, null);

        assertEquals("Doublon", dto.getName());
        verify(spatialUnitRepository, never()).findByNameAndInstitution(any(), any());
    }

    @Test
    void deleteWhenUnused_success() {
        SpatialUnit unit = new SpatialUnit();
        unit.setId(5L);
        when(spatialUnitRepository.findById(5L)).thenReturn(Optional.of(unit));

        spatialUnitService.deleteIfUnused(5L);

        verify(entityLinkGuard).requireNoLinks(fr.siamois.domain.services.EntityLinkGuard.Kind.SPATIAL_UNIT, 5L, "le lieu", java.util.Set.of());
        verify(spatialUnitRepository).deleteById(5L);
    }

    @Test
    void deleteWhenUnused_withLinks_throws() {
        SpatialUnit unit = new SpatialUnit();
        unit.setId(5L);
        when(spatialUnitRepository.findById(5L)).thenReturn(Optional.of(unit));
        doThrow(new IllegalStateException("liens")).when(entityLinkGuard)
                .requireNoLinks(fr.siamois.domain.services.EntityLinkGuard.Kind.SPATIAL_UNIT, 5L, "le lieu", java.util.Set.of());

        assertThrows(IllegalStateException.class, () -> spatialUnitService.deleteIfUnused(5L));

        verify(spatialUnitRepository, never()).deleteById(anyLong());
    }


    // ---------- tree view flags ----------

    @Test
    void treeFlags_withoutAFilter_everyRowCountsAsAMatchAndHasChildrenWhenItHasAny() {
        when(hierarchy.parentsHavingChildren(List.of(1L, 2L), null)).thenReturn(Set.of(1L));

        SpatialUnitService.TreeFlags flags = spatialUnitService.treeFlags(List.of(1L, 2L), new fr.siamois.dto.FilterDTO(true));

        assertEquals(java.util.Set.of(1L), flags.withChildren());
        assertNull(flags.matchIds());
    }

    @Test
    void treeFlags_withAFilter_onlyChildrenInTheClosureCountAndTheMatchesAreReported() {
        fr.siamois.dto.FilterDTO filter = new fr.siamois.dto.FilterDTO(true);
        filter.add("name", "x", fr.siamois.dto.FilterDTO.FilterType.CONTAINS);
        filter.setAncestorClosure(java.util.Set.of(1L, 5L));
        filter.setMatchIds(java.util.Set.of(5L));
        when(hierarchy.parentsHavingChildren(List.of(1L, 2L), filter.getAncestorClosure()))
                .thenReturn(Set.of(1L));

        SpatialUnitService.TreeFlags flags = spatialUnitService.treeFlags(List.of(1L, 2L), filter);

        assertEquals(java.util.Set.of(1L), flags.withChildren());
        assertEquals(java.util.Set.of(5L), flags.matchIds());
        verify(hierarchy, never()).parentsHavingChildren(org.mockito.ArgumentMatchers.anyCollection(), org.mockito.ArgumentMatchers.isNull());
    }

    @Test
    void treeFlags_withAFilterThatMatchesNothing_hasNoChildrenAndDoesNotQuery() {
        fr.siamois.dto.FilterDTO filter = new fr.siamois.dto.FilterDTO(true);
        filter.add("name", "x", fr.siamois.dto.FilterDTO.FilterType.CONTAINS);
        filter.setAncestorClosure(java.util.Set.of());
        filter.setMatchIds(java.util.Set.of());

        SpatialUnitService.TreeFlags flags = spatialUnitService.treeFlags(List.of(1L), filter);

        assertTrue(flags.withChildren().isEmpty());
        verifyNoInteractions(spatialUnitRepository);
    }

    @Test
    void treeFlags_ofAnEmptyPage_doesNotQuery() {
        SpatialUnitService.TreeFlags flags = spatialUnitService.treeFlags(List.of(), new fr.siamois.dto.FilterDTO(true));

        assertTrue(flags.withChildren().isEmpty());
        verifyNoInteractions(spatialUnitRepository);
    }

    @Test
    void countMatchesBelow_withoutAFilter_countsEveryPlaceBelow() {
        when(hierarchy.countDescendants(5L)).thenReturn(9L);

        assertEquals(9L, spatialUnitService.countMatchesBelow(5L, new fr.siamois.dto.FilterDTO(true)));
    }

    @Test
    void countMatchesBelow_withAFilter_countsTheMatchesBelow() {
        fr.siamois.dto.FilterDTO filter = new fr.siamois.dto.FilterDTO(true);
        filter.add("name", "x", fr.siamois.dto.FilterDTO.FilterType.CONTAINS);
        filter.setMatchIds(java.util.Set.of(7L, 8L));
        when(hierarchy.countDescendantsAmong(5L, java.util.Set.of(7L, 8L))).thenReturn(1L);

        assertEquals(1L, spatialUnitService.countMatchesBelow(5L, filter));
    }

    @Test
    void countMatchesBelow_withAFilterThatMatchesNothing_isZeroWithoutQuerying() {
        fr.siamois.dto.FilterDTO filter = new fr.siamois.dto.FilterDTO(true);
        filter.add("name", "x", fr.siamois.dto.FilterDTO.FilterType.CONTAINS);
        filter.setMatchIds(java.util.Set.of());

        assertEquals(0L, spatialUnitService.countMatchesBelow(5L, filter));
        verifyNoInteractions(spatialUnitRepository);
    }

    @Test
    void findExistingForSuggestion_prefersThePlaceWithTheSameInseeCodeAndType() {
        SpatialUnit entity = new SpatialUnit();
        SpatialUnitDTO dto = new SpatialUnitDTO();
        dto.setId(5L);
        when(spatialUnitRepository.findFirstByInseeCodeAndTypeIdAndCreatedByInstitutionId("28085", 417L, 10L))
                .thenReturn(java.util.Optional.of(entity));
        when(spatialUnitMapper.convert(entity)).thenReturn(dto);

        assertEquals(dto, spatialUnitService.findExistingForSuggestion(10L, "Chartres", "28085", 417L).orElseThrow());
        verify(spatialUnitRepository, never()).findByNameAndInstitution(any(), any());
    }

    @Test
    void findExistingForSuggestion_aCodedSuggestionNeverFallsBackToTheName() {
        when(spatialUnitRepository.findFirstByInseeCodeAndTypeIdAndCreatedByInstitutionId("97411", 417L, 10L))
                .thenReturn(java.util.Optional.empty());

        assertTrue(spatialUnitService.findExistingForSuggestion(10L, "Saint-Denis", "97411", 417L).isEmpty());
        verify(spatialUnitRepository, never()).findByNameTypeAndInstitution(any(), any(), any());
    }

    @Test
    void findExistingForSuggestion_anUncodedPlaceIsFoundByNameAndType() {
        SpatialUnit entity = new SpatialUnit();
        SpatialUnitDTO dto = new SpatialUnitDTO();
        dto.setId(7L);
        when(spatialUnitRepository.findByNameTypeAndInstitution("12 Rue X", 500L, 10L)).thenReturn(List.of(entity));
        when(spatialUnitMapper.convert(entity)).thenReturn(dto);

        assertEquals(dto, spatialUnitService.findExistingForSuggestion(10L, "12 Rue X", null, 500L).orElseThrow());
    }

    @Test
    void setCommune_refusesAPlaceThatIsNotACommune() {
        SpatialUnit notCommune = new SpatialUnit();
        Concept type = new Concept();
        type.setExternalId("1165");
        notCommune.setType(type);
        when(spatialUnitRepository.findById(9L)).thenReturn(Optional.of(notCommune));

        assertThrows(IllegalArgumentException.class, () -> spatialUnitService.setCommune(5L, 9L));
        verify(hierarchy, never()).setCommune(anyLong(), any());
    }

    private SpatialUnit communeEntity(String name, String code) {
        SpatialUnit commune = new SpatialUnit();
        commune.setName(name);
        commune.setInseeCode(code);
        Concept type = new Concept();
        type.setExternalId(SpatialUnit.SYSTEM_THESAURUS_COMMUNE);
        commune.setType(type);
        return commune;
    }

    private SpatialUnit placeOfType(String typeExternalId, String city, String code) {
        SpatialUnit place = new SpatialUnit();
        Concept type = new Concept();
        type.setExternalId(typeExternalId);
        place.setType(type);
        place.setAddressCity(city);
        place.setInseeCode(code);
        return place;
    }

    @Test
    void setCommune_writesTheCommuneAsTheParentOfTheCommuneHierarchy() {
        when(spatialUnitRepository.findById(9L)).thenReturn(Optional.of(communeEntity("Chartres", "28085")));
        when(spatialUnitRepository.findById(5L)).thenReturn(Optional.empty());

        spatialUnitService.setCommune(5L, 9L);
        spatialUnitService.setCommune(5L, null);

        verify(hierarchy).setCommune(5L, 9L);
        verify(hierarchy).setCommune(5L, null);
    }

    @Test
    void setCommune_aParcelAlwaysTakesTheNameAndTheCodeOfItsCommune() {
        SpatialUnit parcel = placeOfType(SpatialUnit.SYSTEM_THESAURUS_PARCEL, "Ancienne", "00000");
        when(spatialUnitRepository.findById(9L)).thenReturn(Optional.of(communeEntity("Chartres", "28085")));
        when(spatialUnitRepository.findById(5L)).thenReturn(Optional.of(parcel));

        spatialUnitService.setCommune(5L, 9L);

        assertEquals("Chartres", parcel.getAddressCity());
        assertEquals("28085", parcel.getInseeCode());
        verify(spatialUnitRepository).save(parcel);
    }

    @Test
    void setCommune_anAddressKeepsItsOwnCityAndCode() {
        SpatialUnit address = placeOfType("1167", "Paris 4e", "75104");
        when(spatialUnitRepository.findById(9L)).thenReturn(Optional.of(communeEntity("Paris", "75056")));
        when(spatialUnitRepository.findById(5L)).thenReturn(Optional.of(address));

        spatialUnitService.setCommune(5L, 9L);

        assertEquals("Paris 4e", address.getAddressCity());
        assertEquals("75104", address.getInseeCode());
    }

    @Test
    void setCommune_anAddressWithoutCityOrCodeTakesThemFromItsCommune() {
        SpatialUnit address = placeOfType("1167", null, "");
        when(spatialUnitRepository.findById(9L)).thenReturn(Optional.of(communeEntity("Paris", "75056")));
        when(spatialUnitRepository.findById(5L)).thenReturn(Optional.of(address));

        spatialUnitService.setCommune(5L, 9L);

        assertEquals("Paris", address.getAddressCity());
        assertEquals("75056", address.getInseeCode());
    }

    @Test
    void communesOf_readsTheCommuneOfEachPlaceThatHasOne() {
        SpatialUnit commune = new SpatialUnit();
        commune.setId(9L);
        SpatialUnitSummaryDTO summary = new SpatialUnitSummaryDTO();
        summary.setId(9L);
        summary.setName("Chartres");
        when(hierarchy.communeIdsOf(List.of(5L, 6L))).thenReturn(Map.of(5L, 9L));
        when(spatialUnitRepository.findAllById(Set.of(9L))).thenReturn(List.of(commune));
        when(spatialUnitSummaryMapper.convert(commune)).thenReturn(summary);

        assertEquals(Map.of(5L, summary), spatialUnitService.communesOf(List.of(5L, 6L)));
        assertTrue(spatialUnitService.communesOf(List.of()).isEmpty());
    }
}
