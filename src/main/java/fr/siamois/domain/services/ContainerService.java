package fr.siamois.domain.services;

import fr.siamois.domain.models.UserInfo;
import fr.siamois.domain.models.container.Container;
import fr.siamois.domain.models.exceptions.actionunit.ActionUnitNotFoundException;
import fr.siamois.domain.models.exceptions.permission.ForbiddenOperationException;
import fr.siamois.domain.models.form.customfield.CustomField;
import fr.siamois.domain.models.permissions.PermissionConstants;
import fr.siamois.domain.models.settings.tableconfig.ConfigurableTable;
import fr.siamois.domain.services.form.CustomFieldAnswerService;
import fr.siamois.domain.services.identifier.EntityIdentifierGenerator;
import fr.siamois.domain.services.identifier.IdentifierGenerationSpec;
import fr.siamois.domain.services.measurement.UnitDefinitionService;
import fr.siamois.domain.services.permissions.ProfilePermissionService;
import fr.siamois.dto.FilterDTO;
import fr.siamois.dto.entity.ActionUnitDTO;
import fr.siamois.dto.entity.ActionUnitSummaryDTO;
import fr.siamois.dto.entity.ContainerDTO;
import fr.siamois.dto.entity.InstitutionDTO;
import fr.siamois.infrastructure.database.repositories.ContainerRepository;
import fr.siamois.infrastructure.database.repositories.specs.ActionUnitSpec;
import fr.siamois.infrastructure.database.repositories.specs.ContainerSpec;
import fr.siamois.infrastructure.database.repositories.specs.TextSearchSpec;
import fr.siamois.infrastructure.database.repositories.specs.ExactMatchFirst;
import fr.siamois.mapper.ContainerMapper;
import fr.siamois.ui.viewmodel.fieldanswer.CustomFieldAnswerViewModel;
import fr.siamois.utils.context.ExecutionContextHolder;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.NonNull;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.stream.Stream;

/**
 * Service for managing Containers.
 * This service provides methods to find, save, and manage Containers in the system.
 */
@Slf4j
@Service
@Transactional
@RequiredArgsConstructor
public class ContainerService {

    private final EntityLinkGuard entityLinkGuard;
    private final ContainerHierarchy hierarchy;
    private final PlaceLinks placeLinks;

    private final ContainerRepository containerRepository;
    private final CustomFieldAnswerService customFieldAnswerService;
    private final ContainerMapper containerMapper;
    private final UnitDefinitionService unitDefinitionService;
    private final EntityIdentifierGenerator identifierGenerator;
    private final ProfilePermissionService profilePermissionService;

    private Specification<Container> userFilterSpecs(FilterDTO filters) {
        // The list's per-field sort/filters (FieldQuery), then the named ones.
        Specification<Container> specs = filters.getFieldQuery().specificationFor();

        FilterDTO.FilterInfo globalFilter = filters.filterOf(ActionUnitSpec.GLOBAL_FILTER);
        FilterDTO.FilterInfo nameFilter = filters.filterOf(ContainerSpec.IDENTIFIER_FILTER);

        if (nameFilter != null && nameFilter.getType().isTextSearch()) {
            specs = specs.and(TextSearchSpec.matching(ContainerSpec.IDENTIFIER_FILTER, nameFilter));
        } else if (globalFilter != null && globalFilter.getType() == FilterDTO.FilterType.CONTAINS) {
            specs = specs.and(ContainerSpec.nameContaining(globalFilter.valueAsString()));
        }

        if (filters.containsColumn(ContainerSpec.ACTION_UNIT_FILTER)) {
            specs = specs.and(ContainerSpec.isInActionUnit(filters.valueAsIdListOf(ContainerSpec.ACTION_UNIT_FILTER)));
        }

        return specs;
    }

    private Collection<Long> resolveAncestorClosure(InstitutionDTO institutionDTO, FilterDTO filters) {
        if (filters.getAncestorClosure() != null) {
            return filters.getAncestorClosure();
        }
        Specification<Container> matchSpecs = ContainerSpec.belongsToInstitution(institutionDTO.getId())
                .and(userFilterSpecs(filters));
        List<Long> matchIds = containerRepository.findAll(matchSpecs).stream()
                .map(Container::getId)
                .toList();
        Set<Long> closure = matchIds.isEmpty()
                ? Collections.emptySet()
                : new HashSet<>(hierarchy.ancestorClosure(matchIds));
        filters.setAncestorClosure(closure);
        filters.setMatchIds(new HashSet<>(matchIds));
        return closure;
    }

    private Specification<Container> prepareSpecs(@org.jspecify.annotations.NonNull InstitutionDTO institutionDTO, @NonNull FilterDTO filters) {
        Specification<Container> base = ContainerSpec.belongsToInstitution(institutionDTO.getId());

        if (filters.isRootOnly()) {
            if (filters.hasUserFilters()) {
                Collection<Long> closure = resolveAncestorClosure(institutionDTO, filters);
                if (closure.isEmpty()) {
                    return base.and((root, q, cb) -> cb.disjunction());
                }
                return base.and(ContainerSpec.unitIsRoot()).and(ContainerSpec.idIn(closure));
            }
            return base.and(ContainerSpec.unitIsRoot());
        }

        return base.and(userFilterSpecs(filters));
    }

    public Page<ContainerDTO> searchContainers(InstitutionDTO institutionDTO, FilterDTO filters, Pageable pageable) {

        Specification<Container> specs = prepareSpecs(institutionDTO, filters);

        Page<Container> res = ExactMatchFirst.findAll(containerRepository, specs, pageable,
                ContainerSpec.IDENTIFIER_FILTER, filters.searchTextOf(ContainerSpec.IDENTIFIER_FILTER));

        if (filters.containsColumn(ContainerSpec.IDENTIFIER_FILTER)) {
            String nameContains = filters.valueOfAsString(ContainerSpec.IDENTIFIER_FILTER);
            log.trace("{} éléments trouvées pour {} (Page {}/{})", res.getTotalElements(), nameContains,res.getNumber() + 1, res.getTotalPages());
        }

        return res.map(containerMapper::convert);

    }

    public int countSearchResults(InstitutionDTO institutionDTO, FilterDTO filters) {
        Specification<Container> specs = prepareSpecs(institutionDTO, filters);
        return Math.toIntExact(containerRepository.count(specs));
    }

    public int countByActionContext(ActionUnitDTO actionUnit) {
        return containerRepository.countByActionUnitId(actionUnit.getId());
    }

    public boolean identifierAlreadyExistInAction(ContainerDTO container) {
        if (container.getActionUnit() == null) {
            return false;
        }
        return containerRepository.findByActionUnitIdAndIdentifier(
                        container.getActionUnit().getId(), container.getIdentifier()).stream()
                .anyMatch(existing -> !Objects.equals(existing.getId(), container.getId()));
    }

    /**
     * Saves the container, then its additional (non-system) field answers — the
     * counterpart of {@code RecordingUnitService.save(RecordingUnitDTO, Map)}.
     *
     * @param dto                    the entity to save
     * @param additionalFieldAnswers answers to the type's additional fields, keyed by field
     * @return the saved entity
     */
    @Transactional
    public ContainerDTO save(ContainerDTO dto, Map<CustomField, CustomFieldAnswerViewModel> additionalFieldAnswers) {
        ContainerDTO saved = save(dto);
        customFieldAnswerService.saveAdditionalFieldAnswers(saved, additionalFieldAnswers);
        return saved;
    }

    public ContainerDTO save(ContainerDTO dto) {
        Container entity = containerMapper.invertConvert(dto);

        UserInfo info = ExecutionContextHolder.get();
        Long actionUnitId = entity != null && entity.getActionUnit() != null ? entity.getActionUnit().getId() : null;
        if (info == null || !profilePermissionService.hasProjectPermission(info, actionUnitId,
                PermissionConstants.INSTANCE_EDIT_CONTAINERS, PermissionConstants.ORGANIZATION_EDIT_CONTAINERS,
                PermissionConstants.PROJECT_EDIT_CONTAINERS)) {
            throw new ForbiddenOperationException("You are not allowed to edit this container");
        }

        if (dto.getParentId() != null) {
            entity.setParent(containerRepository.findById(dto.getParentId())
                    .orElseThrow(() -> new IllegalArgumentException("Container parent not found: " + dto.getParentId())));
        }
        resolveUnitsOf(entity);
        identifierGenerator.generateIdentifierIfRequired(entity, containerIdentifierSpec());
        fr.siamois.domain.models.spatialunit.SpatialUnit place = entity.getSpatialUnit();
        entity = containerRepository.save(entity);
        writePlace(entity, place);
        // The parent lives on relation_link: written through the hierarchy (loop and project checks included). A DTO
        // without a parent leaves it as it is; the parents field of the fiche is what removes it.
        if (dto.getParentId() != null) {
            hierarchy.setParent(entity.getId(), dto.getParentId());
        }
        ContainerDTO saved = containerMapper.convert(entity);
        saved.setParentId(dto.getParentId());
        return saved;
    }

    /** The place of a saved container, on relation_link (none when null). */
    private void writePlace(Container saved, fr.siamois.domain.models.spatialunit.SpatialUnit place) {
        if (saved.getId() == null || saved.getCreatedByInstitution() == null) return;
        placeLinks.setContainerPlace(saved.getId(), place == null ? null : place.getId(),
                saved.getCreatedByInstitution().getId(), saved.getActionUnit() == null ? null : saved.getActionUnit().getId());
        saved.setSpatialUnit(place);
    }

    /**
     * The identifier a new container like {@code dto} would be given, without consuming the counter —
     * the creation form's suggestion. Nothing is written.
     */
    @Transactional(readOnly = true)
    public String suggestIdentifier(ContainerDTO dto) {
        return identifierGenerator.suggestIdentifier(containerMapper.invertConvert(dto), containerIdentifierSpec()).value();
    }

    private IdentifierGenerationSpec<Container> containerIdentifierSpec() {
        return IdentifierGenerationSpec.<Container>builder()
                .table(ConfigurableTable.CONTENANT)
                .entityName("container")
                .generationRequired(IdentifierGenerationSpec.whenNewWithoutIdentifier(Container::getId, Container::getIdentifier))
                .actionUnit(Container::getActionUnit)
                .typeId(container -> container.getType() == null ? null : container.getType().getId())
                .displayValue("NUM_PARENT", container -> container.getParent() == null
                        ? null : container.getParent().getGeneratedNumber())
                .displayValue("ID_PARENT", container -> container.getParent() == null
                        ? null : container.getParent().getIdentifier())
                .displayValue("ID_UA", container -> container.getActionUnit().getFullIdentifier())
                .partitionValue("PARENT_CONTAINER", container -> container.getParent() == null
                        ? null : container.getParent().getId())
                .identifierAlreadyUsed((container, candidate) ->
                        containerRepository.existsByActionUnitIdAndIdentifier(
                                container.getActionUnit().getId(), candidate))
                .numberSetter(Container::setGeneratedNumber)
                .identifierSetter(Container::setIdentifier)
                .build();
    }

    private void resolveUnitsOf(Container container) {
        if (container == null) return;
        Stream.of(container.getLength(), container.getWidth(), container.getHeight(), container.getWeight())
                .filter(Objects::nonNull)
                .forEach(measurement -> measurement.setUnit(unitDefinitionService.resolve(measurement.getUnit())));
    }

    public ContainerDTO findById(Long id) {
        return containerRepository.findById(id)
                .map(containerMapper::convert)
                .orElse(null);
    }

    /**
     * Find the next container created in the same action unit after the given one.
     * If there is no next, returns the oldest one (wraps around).
     *
     * @param actionUnit The action unit to find containers for
     * @param current    The current container to find the next one from
     * @return The next ContainerDTO, or the oldest one if there is no next
     */
    public ContainerDTO findNextByActionUnit(ActionUnitSummaryDTO actionUnit, ContainerDTO current) {
        return containerRepository
                .findFirstByActionUnitIdAndCreationTimeAfterOrderByCreationTimeAsc(
                        actionUnit.getId(), current.getCreationTime())
                .map(containerMapper::convert)
                .orElseGet(() -> containerRepository
                        .findFirstByActionUnitIdOrderByCreationTimeAsc(actionUnit.getId())
                        .map(containerMapper::convert)
                        .orElseThrow(() -> new ActionUnitNotFoundException("No ActionUnit found for institution " + actionUnit.getId()))
                );
    }

    /**
     * Find the previous container created in the same action unit before the given one.
     * If there is no previous, returns the most recent one (wraps around).
     *
     * @param actionUnit The action unit to find containers for
     * @param current    The current container to find the previous one from
     * @return The previous ContainerDTO, or the most recent one if there is no previous
     */
    public ContainerDTO findPreviousByActionUnit(ActionUnitSummaryDTO actionUnit, ContainerDTO current) {
        return containerRepository
                .findFirstByActionUnitIdAndCreationTimeBeforeOrderByCreationTimeDesc(
                        actionUnit.getId(), current.getCreationTime())
                .map(containerMapper::convert)
                .orElseGet(() -> containerRepository
                        .findFirstByActionUnitIdOrderByCreationTimeDesc(actionUnit.getId())
                        .map(containerMapper::convert)
                        .orElseThrow(() -> new ActionUnitNotFoundException("No ActionUnit found for institution " + actionUnit.getId()))
                );
    }


    /**
     * Supprime le contenant qui n'a aucune relation avec une autre entité.
     *
     * @throws IllegalStateException si le contenant a encore des relations
     */
    public void deleteById(long id) {
        deleteById(id, Set.of());
    }

    /**
     * Supprime un contenant supprimé en même temps que d'autres : ses liens parent / enfants avec
     * ceux-ci ne bloquent pas et sont retirés avec lui (le contenant supprimé emporte ses liens) ; toute autre relation bloque.
     *
     * @param id        le contenant à supprimer
     * @param alongside les contenants supprimés avec lui
     * @throws IllegalStateException si le contenant a encore d'autres relations
     */
    public void deleteById(long id, Set<Long> alongside) {
        Container entity = containerRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Contenant introuvable: " + id));

        UserInfo info = ExecutionContextHolder.get();
        Long actionUnitId = entity.getActionUnit() != null ? entity.getActionUnit().getId() : null;
        if (info == null || !profilePermissionService.hasDeleteEntitiesPermission(info, actionUnitId)) {
            throw new ForbiddenOperationException("You are not allowed to delete this container");
        }

        EntityLinkGuard.Kind kind = EntityLinkGuard.Kind.CONTAINER;
        entityLinkGuard.requireNoLinks(kind, id, "le contenant", alongside);

        ContainerDTO idOnly = new ContainerDTO();
        idOnly.setId(id);
        customFieldAnswerService.deleteAdditionalFieldAnswers(idOnly);
        containerRepository.delete(entity);
    }
}
