package fr.siamois.domain.services;

import fr.siamois.domain.models.UserInfo;
import fr.siamois.domain.models.actionunit.ActionUnit;
import fr.siamois.domain.models.container.Container;
import fr.siamois.domain.models.permissions.PermissionConstants;
import fr.siamois.domain.models.settings.tableconfig.ConfigurableTable;
import fr.siamois.domain.models.vocabulary.Concept;
import fr.siamois.domain.services.identifier.EntityIdentifierGenerator;
import fr.siamois.domain.services.identifier.GeneratedIdentifier;
import fr.siamois.domain.services.identifier.IdentifierGenerationSpec;
import fr.siamois.domain.services.measurement.UnitDefinitionService;
import fr.siamois.domain.services.permissions.ProfilePermissionService;
import fr.siamois.dto.FilterDTO;
import fr.siamois.dto.entity.ActionUnitDTO;
import fr.siamois.dto.entity.ContainerDTO;
import fr.siamois.dto.entity.InstitutionDTO;
import fr.siamois.dto.entity.PersonDTO;
import fr.siamois.infrastructure.database.repositories.ContainerRepository;
import fr.siamois.infrastructure.database.repositories.specs.ActionUnitSpec;
import fr.siamois.infrastructure.database.repositories.specs.ContainerSpec;
import fr.siamois.mapper.ContainerMapper;
import fr.siamois.utils.context.ExecutionContextHolder;
import org.junit.jupiter.api.AfterEach;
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

import java.util.Collections;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.mockito.Mockito.anyLong;
import static org.mockito.Mockito.isNull;

@ExtendWith(MockitoExtension.class)
class ContainerServiceTest {

    @Mock
    private ContainerRepository containerRepository;

    @Mock
    private ContainerMapper containerMapper;

    @Mock
    private UnitDefinitionService unitDefinitionService;

    @Mock
    private EntityIdentifierGenerator identifierGenerator;

    @Mock
    private ProfilePermissionService profilePermissionService;

    @Mock
    private fr.siamois.domain.services.EntityLinkGuard entityLinkGuard;

    @Mock
    private fr.siamois.domain.services.ContainerHierarchy hierarchy;

    @Mock
    private fr.siamois.domain.services.form.CustomFieldAnswerService customFieldAnswerService;

    @Mock
    private fr.siamois.domain.services.PlaceLinks placeLinks;

    @InjectMocks
    private ContainerService containerService;

    private InstitutionDTO institutionDTO;
    private Pageable pageable;
    private Container container;
    private ContainerDTO containerDTO;

    @BeforeEach
    void setUp() {
        institutionDTO = new InstitutionDTO();
        institutionDTO.setId(1L);

        pageable = PageRequest.of(0, 10);

        container = new Container();
        container.setId(100L);

        containerDTO = new ContainerDTO();
        containerDTO.setId(100L);

        ExecutionContextHolder.set(new UserInfo(institutionDTO, new PersonDTO(), "fr"));
        lenient().when(profilePermissionService.hasProjectPermission(any(), any(), anyString(), anyString(), anyString())).thenReturn(true);
        lenient().when(profilePermissionService.hasDeleteEntitiesPermission(any(), any())).thenReturn(true);
    }

    @AfterEach
    void clearExecutionContext() {
        ExecutionContextHolder.clear();
    }

    @Test
    void searchContainers_WithNoFilters_ShouldReturnPagedContainers() {
        // Arrange
        FilterDTO filters = new FilterDTO();
        Page<Container> containerPage = new PageImpl<>(List.of(container));

        when(containerRepository.findAll(any(Specification.class), eq(pageable))).thenReturn(containerPage);
        when(containerMapper.convert(container)).thenReturn(containerDTO);

        // Act
        Page<ContainerDTO> result = containerService.searchContainers(institutionDTO, filters, pageable);

        // Assert
        assertNotNull(result);
        assertEquals(1, result.getTotalElements());
        assertEquals(containerDTO, result.getContent().get(0));
        verify(containerRepository).findAll(any(Specification.class), eq(pageable));
    }

    @Test
    void searchContainers_WithRootOnlyAndCachedAncestorClosure_ShouldNotQueryClosureAgain() {
        // Arrange
        FilterDTO filters = new FilterDTO();
        filters.setRootOnly(true);
        filters.add(ContainerSpec.IDENTIFIER_FILTER, "Box", FilterDTO.FilterType.CONTAINS);
        filters.setAncestorClosure(Set.of(100L, 200L));

        Page<Container> containerPage = new PageImpl<>(List.of(container));
        when(containerRepository.findAll(any(Specification.class), eq(pageable))).thenReturn(containerPage);
        when(containerMapper.convert(container)).thenReturn(containerDTO);

        // Act
        Page<ContainerDTO> result = containerService.searchContainers(institutionDTO, filters, pageable);

        // Assert
        assertNotNull(result);
        verify(hierarchy, never()).ancestorClosure(any());
        verify(containerRepository).findAll(any(Specification.class), eq(pageable));
    }

    @Test
    void searchContainers_WithRootOnlyAndNoMatches_ShouldReturnEmptyDisjunctionPage() {
        // Arrange
        FilterDTO filters = new FilterDTO();
        filters.setRootOnly(true);
        filters.add(ContainerSpec.IDENTIFIER_FILTER, "NonExistentName", FilterDTO.FilterType.CONTAINS);

        when(containerRepository.findAll(any(Specification.class))).thenReturn(Collections.emptyList());

        Page<Container> emptyPage = new PageImpl<>(Collections.emptyList());
        when(containerRepository.findAll(any(Specification.class), eq(pageable))).thenReturn(emptyPage);

        // Act
        Page<ContainerDTO> result = containerService.searchContainers(institutionDTO, filters, pageable);

        // Assert
        assertNotNull(result);
        assertTrue(result.isEmpty());
        verify(hierarchy, never()).ancestorClosure(any());
    }

    @Test
    void searchContainers_WithRootOnlyAndUserFilters_ShouldComputeClosureAndStoreInFilters() {
        // Arrange
        FilterDTO filters = new FilterDTO();
        filters.setRootOnly(true);
        filters.add(ActionUnitSpec.GLOBAL_FILTER, "Warehouse", FilterDTO.FilterType.CONTAINS);

        when(containerRepository.findAll(any(Specification.class))).thenReturn(List.of(container));
        when(hierarchy.ancestorClosure(List.of(100L))).thenReturn(List.of(100L, 50L));

        Page<Container> containerPage = new PageImpl<>(List.of(container));
        when(containerRepository.findAll(any(Specification.class), eq(pageable))).thenReturn(containerPage);
        when(containerMapper.convert(container)).thenReturn(containerDTO);

        // Act
        Page<ContainerDTO> result = containerService.searchContainers(institutionDTO, filters, pageable);

        // Assert
        assertNotNull(result);
        assertNotNull(filters.getAncestorClosure());
        assertTrue(filters.getAncestorClosure().contains(50L));
        assertTrue(filters.getMatchIds().contains(100L));

        verify(containerRepository).findAll(any(Specification.class));
        verify(hierarchy).ancestorClosure(List.of(100L));
    }

    @Test
    void countSearchResults_ShouldReturnValidCount() {
        // Arrange
        FilterDTO filters = new FilterDTO();
        filters.add("name", "Drawer", FilterDTO.FilterType.CONTAINS);

        when(containerRepository.count(any(Specification.class))).thenReturn(42L);

        // Act
        int count = containerService.countSearchResults(institutionDTO, filters);

        // Assert
        assertEquals(42, count);
        verify(containerRepository).count(any(Specification.class));
    }

    @Test
    void searchContainers_WithActionUnitFilter_ShouldApplySpecAndDelegateToRepository() {
        // Arrange
        FilterDTO filters = new FilterDTO();
        filters.add(ContainerSpec.ACTION_UNIT_FILTER, List.of(7L), FilterDTO.FilterType.CONTAINS);

        Page<Container> containerPage = new PageImpl<>(List.of(container));
        when(containerRepository.findAll(any(Specification.class), eq(pageable))).thenReturn(containerPage);
        when(containerMapper.convert(container)).thenReturn(containerDTO);

        // Act
        Page<ContainerDTO> result = containerService.searchContainers(institutionDTO, filters, pageable);

        // Assert
        assertEquals(1, result.getTotalElements());
        assertSame(containerDTO, result.getContent().get(0));
        verify(containerRepository).findAll(any(Specification.class), eq(pageable));
    }

    @Test
    void countSearchResults_WithActionUnitFilter_ShouldApplySpecAndReturnCount() {
        // Arrange
        FilterDTO filters = new FilterDTO();
        filters.add(ContainerSpec.ACTION_UNIT_FILTER, List.of(7L), FilterDTO.FilterType.CONTAINS);

        when(containerRepository.count(any(Specification.class))).thenReturn(3L);

        // Act
        int count = containerService.countSearchResults(institutionDTO, filters);

        // Assert
        assertEquals(3, count);
        verify(containerRepository).count(any(Specification.class));
    }

    @Test
    void countByActionContext_delegatesToRepository() {
        // Arrange
        ActionUnitDTO actionUnit = new ActionUnitDTO();
        actionUnit.setId(9L);
        when(containerRepository.countByActionUnitId(9L)).thenReturn(5);

        // Act
        int count = containerService.countByActionContext(actionUnit);

        // Assert
        assertEquals(5, count);
        verify(containerRepository).countByActionUnitId(9L);
    }

    @Test
    void save_existingContainer_savesAndConvertsWithoutGeneratingIdentifier() {
        when(containerMapper.invertConvert(containerDTO)).thenReturn(container);
        when(containerRepository.save(container)).thenReturn(container);
        when(containerMapper.convert(container)).thenReturn(containerDTO);

        ContainerDTO result = containerService.save(containerDTO);

        assertSame(containerDTO, result);
        verify(containerRepository).save(container);
        verify(identifierGenerator).generateIdentifierIfRequired(eq(container), any());
    }

    @Test
    void save_writesThePlaceOfTheContainerOnTheLinks() {
        fr.siamois.domain.models.spatialunit.SpatialUnit place = new fr.siamois.domain.models.spatialunit.SpatialUnit();
        place.setId(66L);
        container.setSpatialUnit(place);
        fr.siamois.domain.models.institution.Institution institution = new fr.siamois.domain.models.institution.Institution();
        institution.setId(3L);
        container.setCreatedByInstitution(institution);
        when(containerMapper.invertConvert(containerDTO)).thenReturn(container);
        when(containerRepository.save(container)).thenReturn(container);
        when(containerMapper.convert(container)).thenReturn(containerDTO);

        containerService.save(containerDTO);

        verify(placeLinks).setContainerPlace(100L, 66L, 3L, null);
    }

    @Test
    void save_throwsForbidden_whenNoExecutionContext() {
        when(containerMapper.invertConvert(containerDTO)).thenReturn(container);
        ExecutionContextHolder.clear();

        assertThrows(fr.siamois.domain.models.exceptions.permission.ForbiddenOperationException.class,
                () -> containerService.save(containerDTO));

        verify(containerRepository, never()).save(any(Container.class));
    }

    @Test
    void save_throwsForbidden_whenPermissionDenied() {
        when(containerMapper.invertConvert(containerDTO)).thenReturn(container);
        when(profilePermissionService.hasProjectPermission(any(), any(), anyString(), anyString(), anyString())).thenReturn(false);

        assertThrows(fr.siamois.domain.models.exceptions.permission.ForbiddenOperationException.class,
                () -> containerService.save(containerDTO));

        verify(containerRepository, never()).save(any(Container.class));
    }

    @Test
    void save_checksPermissionOnTheContainerActionUnit() {
        ContainerDTO newContainerDTO = new ContainerDTO();
        Container newContainer = new Container();
        ActionUnit actionUnit = new ActionUnit();
        actionUnit.setId(7L);
        newContainer.setActionUnit(actionUnit);
        when(containerMapper.invertConvert(newContainerDTO)).thenReturn(newContainer);
        when(containerRepository.save(newContainer)).thenReturn(newContainer);
        when(containerMapper.convert(newContainer)).thenReturn(new ContainerDTO());

        containerService.save(newContainerDTO);

        verify(profilePermissionService).hasProjectPermission(any(), eq(7L), eq(PermissionConstants.INSTANCE_EDIT_CONTAINERS),
                eq(PermissionConstants.ORGANIZATION_EDIT_CONTAINERS), eq(PermissionConstants.PROJECT_EDIT_CONTAINERS));
    }

    @Test
    void save_newContainer_resolvesParentAndGeneratesIdentifier() {
        ContainerDTO newContainerDTO = new ContainerDTO();
        newContainerDTO.setParentId(3L);
        Container newContainer = new Container();
        ActionUnit actionUnit = new ActionUnit();
        actionUnit.setId(7L);
        actionUnit.setFullIdentifier("UA-7");
        newContainer.setActionUnit(actionUnit);
        Concept type = new Concept();
        type.setId(42L);
        newContainer.setType(type);

        Container parent = new Container();
        parent.setId(3L);
        parent.setGeneratedNumber(5);
        parent.setIdentifier("CONT-005");

        ContainerDTO savedDTO = new ContainerDTO();
        savedDTO.setId(101L);
        when(containerMapper.invertConvert(newContainerDTO)).thenReturn(newContainer);
        when(containerRepository.findById(3L)).thenReturn(java.util.Optional.of(parent));
        when(identifierGenerator.generateIdentifierIfRequired(eq(newContainer), any())).thenAnswer(invocation -> {
            IdentifierGenerationSpec<Container> spec = invocation.getArgument(1);
            GeneratedIdentifier generated = new GeneratedIdentifier(6, "CONT-006");
            spec.numberSetter().accept(newContainer, generated.number());
            spec.identifierSetter().accept(newContainer, generated.value());
            return java.util.Optional.of(generated);
        });
        Container persisted = new Container();
        persisted.setId(101L);
        when(containerRepository.save(newContainer)).thenReturn(persisted);
        when(containerMapper.convert(persisted)).thenReturn(savedDTO);

        ContainerDTO result = containerService.save(newContainerDTO);

        assertSame(savedDTO, result);
        assertSame(parent, newContainer.getParent());
        // the parent is written on relation_link once the container has its id
        verify(hierarchy).setParent(101L, 3L);
        assertEquals(3L, result.getParentId());
        assertEquals(6, newContainer.getGeneratedNumber());
        assertEquals("CONT-006", newContainer.getIdentifier());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<IdentifierGenerationSpec<Container>> specCaptor = ArgumentCaptor.forClass(IdentifierGenerationSpec.class);
        verify(identifierGenerator).generateIdentifierIfRequired(eq(newContainer), specCaptor.capture());
        IdentifierGenerationSpec<Container> spec = specCaptor.getValue();
        assertEquals(ConfigurableTable.CONTENANT, spec.table());
        // Generated now: a new container carrying an identifier (generated, or chosen in the form) keeps it.
        assertFalse(spec.generationRequired().test(newContainer));
        newContainer.setIdentifier(" ");
        assertTrue(spec.generationRequired().test(newContainer));
        newContainer.setIdentifier("CONT-006");
        assertSame(actionUnit, spec.actionUnit().apply(newContainer));
        assertEquals(42L, spec.typeId().apply(newContainer));
        assertEquals(5, spec.displayValues().get("NUM_PARENT").apply(newContainer));
        assertEquals("CONT-005", spec.displayValues().get("ID_PARENT").apply(newContainer));
        assertEquals("UA-7", spec.displayValues().get("ID_UA").apply(newContainer));
        assertEquals(3L, spec.partitionValues().get("PARENT_CONTAINER").apply(newContainer));

        when(containerRepository.existsByActionUnitIdAndIdentifier(7L, "CONT-006")).thenReturn(true);
        assertTrue(spec.identifierAlreadyUsed().test(newContainer, "CONT-006"));

        assertRootContainerSpec(spec, actionUnit);
    }

    private static void assertRootContainerSpec(IdentifierGenerationSpec<Container> spec, ActionUnit actionUnit) {
        Container rootContainer = new Container();
        rootContainer.setActionUnit(actionUnit);
        assertNull(spec.typeId().apply(rootContainer));
        assertNull(spec.displayValues().get("NUM_PARENT").apply(rootContainer));
        assertNull(spec.displayValues().get("ID_PARENT").apply(rootContainer));
        assertNull(spec.partitionValues().get("PARENT_CONTAINER").apply(rootContainer));
        rootContainer.setId(99L);
        assertFalse(spec.generationRequired().test(rootContainer));
    }

    @Test
    void save_rejectsUnknownParent() {
        ContainerDTO newContainerDTO = new ContainerDTO();
        newContainerDTO.setParentId(404L);
        when(containerMapper.invertConvert(newContainerDTO)).thenReturn(new Container());
        when(containerRepository.findById(404L)).thenReturn(java.util.Optional.empty());

        assertThrows(IllegalArgumentException.class, () -> containerService.save(newContainerDTO),
                "Container parent not found: 404");
        verify(containerRepository, never()).save(any());
    }

    @Test
    void save_rejectsNewContainerWithoutActionUnit() {
        ContainerDTO newContainerDTO = new ContainerDTO();
        Container newContainer = new Container();
        when(containerMapper.invertConvert(newContainerDTO)).thenReturn(newContainer);
        when(identifierGenerator.generateIdentifierIfRequired(eq(newContainer), any())).thenCallRealMethod();

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> containerService.save(newContainerDTO));

        assertEquals("An action unit is required to generate a container identifier", exception.getMessage());
        verify(containerRepository, never()).save(any());
    }

    @Test
    void save_rejectsMissingMappedContainer() {
        ContainerDTO newContainerDTO = new ContainerDTO();
        when(containerMapper.invertConvert(newContainerDTO)).thenReturn(null);
        when(identifierGenerator.generateIdentifierIfRequired(isNull(), any())).thenCallRealMethod();

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> containerService.save(newContainerDTO));

        assertEquals("A container is required to generate an identifier", exception.getMessage());
        verify(containerRepository, never()).save(any());
    }

    @Test
    void findNextByActionUnit_hasNext_returnsConvertedNext() {
        fr.siamois.dto.entity.ActionUnitSummaryDTO action = new fr.siamois.dto.entity.ActionUnitSummaryDTO();
        action.setId(10L);
        java.time.OffsetDateTime now = java.time.OffsetDateTime.now();
        containerDTO.setCreationTime(now);

        Container next = new Container();
        next.setId(2L);
        ContainerDTO nextDto = new ContainerDTO();

        when(containerRepository.findFirstByActionUnitIdAndCreationTimeAfterOrderByCreationTimeAsc(10L, now))
                .thenReturn(java.util.Optional.of(next));
        when(containerMapper.convert(next)).thenReturn(nextDto);

        ContainerDTO result = containerService.findNextByActionUnit(action, containerDTO);

        assertSame(nextDto, result);
        verify(containerRepository, never()).findFirstByActionUnitIdOrderByCreationTimeAsc(anyLong());
    }

    @Test
    void findNextByActionUnit_noNext_wrapsToOldest() {
        fr.siamois.dto.entity.ActionUnitSummaryDTO action = new fr.siamois.dto.entity.ActionUnitSummaryDTO();
        action.setId(10L);
        java.time.OffsetDateTime now = java.time.OffsetDateTime.now();
        containerDTO.setCreationTime(now);

        Container oldest = new Container();
        oldest.setId(3L);
        ContainerDTO oldestDto = new ContainerDTO();

        when(containerRepository.findFirstByActionUnitIdAndCreationTimeAfterOrderByCreationTimeAsc(10L, now))
                .thenReturn(java.util.Optional.empty());
        when(containerRepository.findFirstByActionUnitIdOrderByCreationTimeAsc(10L))
                .thenReturn(java.util.Optional.of(oldest));
        when(containerMapper.convert(oldest)).thenReturn(oldestDto);

        ContainerDTO result = containerService.findNextByActionUnit(action, containerDTO);

        assertSame(oldestDto, result);
    }

    @Test
    void findPreviousByActionUnit_hasPrevious_returnsConvertedPrevious() {
        fr.siamois.dto.entity.ActionUnitSummaryDTO action = new fr.siamois.dto.entity.ActionUnitSummaryDTO();
        action.setId(10L);
        java.time.OffsetDateTime now = java.time.OffsetDateTime.now();
        containerDTO.setCreationTime(now);

        Container previous = new Container();
        previous.setId(4L);
        ContainerDTO previousDto = new ContainerDTO();

        when(containerRepository.findFirstByActionUnitIdAndCreationTimeBeforeOrderByCreationTimeDesc(10L, now))
                .thenReturn(java.util.Optional.of(previous));
        when(containerMapper.convert(previous)).thenReturn(previousDto);

        ContainerDTO result = containerService.findPreviousByActionUnit(action, containerDTO);

        assertSame(previousDto, result);
        verify(containerRepository, never()).findFirstByActionUnitIdOrderByCreationTimeDesc(anyLong());
    }

    @Test
    void findPreviousByActionUnit_noPrevious_wrapsToMostRecent() {
        fr.siamois.dto.entity.ActionUnitSummaryDTO action = new fr.siamois.dto.entity.ActionUnitSummaryDTO();
        action.setId(10L);
        java.time.OffsetDateTime now = java.time.OffsetDateTime.now();
        containerDTO.setCreationTime(now);

        Container mostRecent = new Container();
        mostRecent.setId(5L);
        ContainerDTO mostRecentDto = new ContainerDTO();

        when(containerRepository.findFirstByActionUnitIdAndCreationTimeBeforeOrderByCreationTimeDesc(10L, now))
                .thenReturn(java.util.Optional.empty());
        when(containerRepository.findFirstByActionUnitIdOrderByCreationTimeDesc(10L))
                .thenReturn(java.util.Optional.of(mostRecent));
        when(containerMapper.convert(mostRecent)).thenReturn(mostRecentDto);

        ContainerDTO result = containerService.findPreviousByActionUnit(action, containerDTO);

        assertSame(mostRecentDto, result);
    }

    @Test
    void deleteById_unlinked_deletesEntityAndAnswers() {
        Container target = new Container();
        target.setId(4L);
        fr.siamois.domain.models.actionunit.ActionUnit au = new fr.siamois.domain.models.actionunit.ActionUnit();
        au.setId(9L);
        target.setActionUnit(au);
        when(containerRepository.findById(4L)).thenReturn(java.util.Optional.of(target));
        when(profilePermissionService.hasDeleteEntitiesPermission(any(), eq(9L))).thenReturn(true);

        containerService.deleteById(4L);

        verify(entityLinkGuard).requireNoLinks(fr.siamois.domain.services.EntityLinkGuard.Kind.CONTAINER, 4L, "le contenant", java.util.Set.of());
        verify(customFieldAnswerService).deleteAdditionalFieldAnswers(any(ContainerDTO.class));
        verify(containerRepository).delete(target);
    }

    @Test
    void deleteById_linked_throwsAndDeletesNothing() {
        Container target = new Container();
        target.setId(4L);
        fr.siamois.domain.models.actionunit.ActionUnit au = new fr.siamois.domain.models.actionunit.ActionUnit();
        au.setId(9L);
        target.setActionUnit(au);
        when(containerRepository.findById(4L)).thenReturn(java.util.Optional.of(target));
        when(profilePermissionService.hasDeleteEntitiesPermission(any(), eq(9L))).thenReturn(true);
        doThrow(new IllegalStateException("liens")).when(entityLinkGuard)
                .requireNoLinks(fr.siamois.domain.services.EntityLinkGuard.Kind.CONTAINER, 4L, "le contenant", java.util.Set.of());

        org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class, () -> containerService.deleteById(4L));

        verify(containerRepository, never()).delete(any(Container.class));
    }

    @Test
    void deleteById_alongside_asksTheGuardAboutTheSelectionAndDeletes() {
        fr.siamois.domain.models.actionunit.ActionUnit au = new fr.siamois.domain.models.actionunit.ActionUnit();
        au.setId(9L);
        Container target = new Container();
        target.setId(4L);
        target.setActionUnit(au);
        when(containerRepository.findById(4L)).thenReturn(java.util.Optional.of(target));
        when(profilePermissionService.hasDeleteEntitiesPermission(any(), eq(9L))).thenReturn(true);
        java.util.Set<Long> selection = java.util.Set.of(4L, 5L);

        containerService.deleteById(4L, selection);

        verify(entityLinkGuard).requireNoLinks(fr.siamois.domain.services.EntityLinkGuard.Kind.CONTAINER, 4L, "le contenant", selection);
        verify(containerRepository).delete(target);
    }

    @Test
    void deleteById_withoutPermission_throwsForbidden() {
        Container target = new Container();
        target.setId(4L);
        fr.siamois.domain.models.actionunit.ActionUnit au = new fr.siamois.domain.models.actionunit.ActionUnit();
        au.setId(9L);
        target.setActionUnit(au);
        when(containerRepository.findById(4L)).thenReturn(java.util.Optional.of(target));
        when(profilePermissionService.hasDeleteEntitiesPermission(any(), eq(9L))).thenReturn(false);

        org.junit.jupiter.api.Assertions.assertThrows(
                fr.siamois.domain.models.exceptions.permission.ForbiddenOperationException.class,
                () -> containerService.deleteById(4L));

        verify(containerRepository, never()).delete(any(Container.class));
    }

    @Test
    @SuppressWarnings("unchecked")
    void suggestIdentifier_peeksForTheMappedNewEntity_withoutWritingAnything() {
        fr.siamois.dto.entity.ContainerDTO dto = new fr.siamois.dto.entity.ContainerDTO();
        fr.siamois.domain.models.container.Container entity = new fr.siamois.domain.models.container.Container();
        when(containerMapper.invertConvert(dto)).thenReturn(entity);
        when(identifierGenerator.suggestIdentifier(org.mockito.ArgumentMatchers.eq(entity), org.mockito.ArgumentMatchers.any()))
                .thenReturn(new fr.siamois.domain.services.identifier.GeneratedIdentifier(3, "SUGGESTED-3"));

        org.junit.jupiter.api.Assertions.assertEquals("SUGGESTED-3", containerService.suggestIdentifier(dto));

        ArgumentCaptor<fr.siamois.domain.services.identifier.IdentifierGenerationSpec<fr.siamois.domain.models.container.Container>> specCaptor = ArgumentCaptor.forClass(fr.siamois.domain.services.identifier.IdentifierGenerationSpec.class);
        verify(identifierGenerator).suggestIdentifier(org.mockito.ArgumentMatchers.eq(entity), specCaptor.capture());
        // Same spec as the save's generation, so the suggestion is what the creation would allocate.
        org.junit.jupiter.api.Assertions.assertEquals(fr.siamois.domain.models.settings.tableconfig.ConfigurableTable.CONTENANT, specCaptor.getValue().table());
        verify(identifierGenerator, never()).generateIdentifierIfRequired(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
        verify(containerRepository, never()).save(org.mockito.ArgumentMatchers.any());
    }
}
