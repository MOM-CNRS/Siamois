package fr.siamois.domain.services.specimen;

import fr.siamois.domain.models.UserInfo;
import fr.siamois.domain.models.actionunit.ActionUnit;
import fr.siamois.domain.models.auth.Person;
import fr.siamois.domain.models.exceptions.actionunit.ActionUnitNotFoundException;
import fr.siamois.domain.models.exceptions.permission.ForbiddenOperationException;
import fr.siamois.domain.models.form.customfield.CustomField;
import fr.siamois.domain.models.institution.Institution;
import fr.siamois.domain.models.permissions.PermissionConstants;
import fr.siamois.domain.models.recordingunit.RecordingUnit;
import fr.siamois.domain.models.settings.tableconfig.ConfigurableTable;
import fr.siamois.domain.models.specimen.Specimen;
import fr.siamois.domain.models.vocabulary.Concept;
import fr.siamois.domain.services.ArkEntityService;
import fr.siamois.domain.services.EntityLinkGuard;
import fr.siamois.domain.services.form.CustomFieldAnswerService;
import fr.siamois.domain.services.identifier.EntityIdentifierGenerator;
import fr.siamois.domain.services.identifier.IdentifierGenerationSpec;
import fr.siamois.domain.services.measurement.UnitDefinitionService;
import fr.siamois.domain.services.permissions.ProfilePermissionService;
import fr.siamois.dto.FilterDTO;
import fr.siamois.dto.entity.*;
import fr.siamois.dto.entity.vocabulary.ConceptDTO;
import fr.siamois.infrastructure.database.repositories.ArkRepository;
import fr.siamois.infrastructure.database.repositories.DocumentRepository;
import fr.siamois.infrastructure.database.repositories.institution.InstitutionRepository;
import fr.siamois.infrastructure.database.repositories.person.PersonRepository;
import fr.siamois.infrastructure.database.repositories.recordingunit.RecordingUnitRepository;
import fr.siamois.infrastructure.database.repositories.specimen.SpecimenFindSortSql;
import fr.siamois.infrastructure.database.repositories.specimen.SpecimenRepository;
import fr.siamois.infrastructure.database.repositories.specs.SpecimenSpec;
import fr.siamois.infrastructure.database.repositories.specs.TextSearchSpec;
import fr.siamois.infrastructure.database.repositories.specs.ExactMatchFirst;
import fr.siamois.infrastructure.database.repositories.vocabulary.ConceptRepository;
import fr.siamois.mapper.InstitutionMapper;
import fr.siamois.mapper.SpecimenMapper;
import fr.siamois.mapper.SpecimenSummaryMapper;
import fr.siamois.ui.viewmodel.fieldanswer.CustomFieldAnswerViewModel;
import fr.siamois.utils.context.ExecutionContextHolder;
import jakarta.validation.constraints.NotNull;
import fr.siamois.dto.entity.ContainerDTO;
import fr.siamois.dto.entity.PhaseDTO;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.lang.NonNull;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.function.Consumer;
import java.util.stream.Collectors;


@Service
@RequiredArgsConstructor
public class SpecimenService implements ArkEntityService {

    private final EntityLinkGuard entityLinkGuard;
    private final SpecimenHierarchy hierarchy;
    private final fr.siamois.domain.services.PhaseLinks phaseLinks;
    private final fr.siamois.domain.services.SpecimenOriginLinks originLinks;
    private final fr.siamois.domain.services.PlaceLinks placeLinks;
    private final fr.siamois.domain.services.ContainerSpecimenLinks containerLinks;
    private final fr.siamois.infrastructure.database.repositories.PhaseRepository phaseRepository;
    private final fr.siamois.mapper.PhaseMapper phaseMapper;
    private final fr.siamois.infrastructure.database.repositories.ContainerRepository containerRepository;
    private final fr.siamois.mapper.ContainerMapper containerMapper;

    private final SpecimenRepository specimenRepository;
    private final CustomFieldAnswerService customFieldAnswerService;
    private final SpecimenMapper specimenMapper;
    private final InstitutionMapper institutionMapper;
    private final SpecimenSummaryMapper specimenSummaryMapper;
    private final DocumentRepository documentRepository;
    private final RecordingUnitRepository recordingUnitRepository;
    private final PersonRepository personRepository;
    private final ConceptRepository conceptRepository;
    private final InstitutionRepository institutionRepository;
    private final ArkRepository arkRepository;
    private final UnitDefinitionService unitDefinitionService;
    private final EntityIdentifierGenerator identifierGenerator;
    private final ProfilePermissionService profilePermissionService;


    @Override
    public List<Specimen> findWithoutArk(Institution institution) {
        return specimenRepository.findAllByArkIsNullAndCreatedByInstitution(institution);
    }

    /**
     * Generates the next identifier for a specimen based on the maximum identifier used in the recording unit.
     *
     * @param specimen the specimen for which the identifier is being generated
     * @return the next identifier to be used for the specimen
     */
    public int generateNextIdentifier(SpecimenDTO specimen) {
        // Generate next identifier
        if (specimen.getRecordingUnit() == null || specimen.getRecordingUnit().getId() == null) {
            return 1;
        }
        Integer currentMaxIdentifier = specimenRepository.findMaxUsedIdentifierByRecordingUnit(specimen.getRecordingUnit().getId());
        return ((currentMaxIdentifier == null) ? 1 : currentMaxIdentifier + 1);
    }

    private Specimen newOrGetSpecimen(Specimen specimen) {
        if (specimen.getId() != null) {
            return specimenRepository.findById(specimen.getId()).orElse(specimen);
        }
        return specimen;
    }

    private void setupChilds(Specimen specimen, Specimen managedSpecimen) {
        if (specimen.getChildren() == null) {
            return;
        }
        Set<Long> incomingIds = idsOf(specimen.getChildren());
        requireAllExist(incomingIds, "Child");
        if (managedSpecimen.getId() == null) return; // not persisted: no link yet
        hierarchy.setChildren(managedSpecimen.getId(), incomingIds);
    }

    /** The containers of the find, on relation_link: made exactly the incoming ones once the find has its id. */
    private void setupContainers(Specimen specimen, Specimen savedSpecimen) {
        if (savedSpecimen.getId() == null) return;
        Set<Long> containerIds = specimen.getContainers() == null ? Set.of() : specimen.getContainers().stream()
                .filter(c -> c != null && c.getId() != null)
                .map(fr.siamois.domain.models.container.Container::getId)
                .collect(java.util.stream.Collectors.toSet());
        containerLinks.relation().setParents(savedSpecimen.getId(), containerIds);
    }

    /** The origin unit of the find, on relation_link: made the incoming one (or none) once the find has its id. */
    private void setupOrigin(Specimen specimen, Specimen savedSpecimen) {
        if (savedSpecimen.getId() == null) return;
        RecordingUnit unit = specimen.getRecordingUnit();
        Set<Long> unitIds = unit == null || unit.getId() == null ? Set.of() : Set.of(unit.getId());
        originLinks.relation().setParents(savedSpecimen.getId(), unitIds);
        savedSpecimen.setRecordingUnit(unit);
    }

    /** The phases of the find, on relation_link: made exactly the incoming ones once the find has its id. */
    private void setupPhases(Specimen specimen, Specimen savedSpecimen) {
        if (savedSpecimen.getId() == null) return;
        Set<Long> phaseIds = specimen.getPhases() == null ? Set.of() : specimen.getPhases().stream()
                .filter(p -> p != null && p.getId() != null)
                .map(fr.siamois.domain.models.phase.Phase::getId)
                .collect(java.util.stream.Collectors.toSet());
        phaseLinks.specimens().setParents(savedSpecimen.getId(), phaseIds);
    }

    private void setupParents(Specimen specimen, Specimen managedSpecimen) {
        if (specimen.getParents() == null) {
            return;
        }
        Set<Long> incomingIds = idsOf(specimen.getParents());
        requireAllExist(incomingIds, "Parent");
        if (managedSpecimen.getId() == null) return; // not persisted: no link yet
        hierarchy.setParents(managedSpecimen.getId(), incomingIds);
    }

    private static Set<Long> idsOf(Set<Specimen> specimens) {
        return specimens.stream().filter(c -> c != null && c.getId() != null).map(Specimen::getId)
                .collect(Collectors.toSet());
    }

    private void requireAllExist(Set<Long> ids, String what) {
        if (!ids.isEmpty() && specimenRepository.countByIdIn(ids) != ids.size()) {
            throw new IllegalArgumentException(what + " not found: " + ids);
        }
    }

    private <T> void synchronizeCollection(Collection<T> managedCollection, Collection<T> newCollection) {
        if (managedCollection == null) {
            return;
        }
        if (newCollection == null || newCollection.isEmpty()) {
            managedCollection.clear();
            return;
        }
        managedCollection.retainAll(newCollection);
        for (T element : newCollection) {
            if (!managedCollection.contains(element)) {
                managedCollection.add(element);
            }
        }
    }

    private void setupOtherFields(Specimen specimen, Specimen managedSpecimen) {
        managedSpecimen.setArk(specimen.getArk());
        managedSpecimen.setDescription(specimen.getDescription());
        managedSpecimen.setCollectors(specimen.getCollectors());
        managedSpecimen.setCollectionDate(specimen.getCollectionDate());
        managedSpecimen.setWeight(unitDefinitionService.mergeMeasurementAnswer(specimen.getWeight(), managedSpecimen.getWeight()));
        managedSpecimen.setNormalizedInterpretation(specimen.getNormalizedInterpretation());
        managedSpecimen.setValidationStatus(specimen.getValidationStatus());
        managedSpecimen.setValidatedAt(specimen.getValidatedAt());
        managedSpecimen.setValidatedBy(specimen.getValidatedBy());
        managedSpecimen.setTaq(specimen.getTaq());
        managedSpecimen.setTpq(specimen.getTpq());
        managedSpecimen.setComments(specimen.getComments());
        managedSpecimen.setOtherIdentifier(specimen.getOtherIdentifier());
        managedSpecimen.setType(specimen.getType());
        managedSpecimen.setIsolationNumber(specimen.getIsolationNumber());
        managedSpecimen.setNumberOfElements(specimen.getNumberOfElements());
        managedSpecimen.setSanitaryState(specimen.getSanitaryState());
        managedSpecimen.setSanitaryAlert(specimen.getSanitaryAlert());
        managedSpecimen.setTransferStatus(specimen.getTransferStatus());
        managedSpecimen.setSelectiveConservation(specimen.getSelectiveConservation());
        managedSpecimen.setSelectiveConservationComment(specimen.getSelectiveConservationComment());
        managedSpecimen.setParticularInterest(specimen.getParticularInterest());
        managedSpecimen.setStudyPotential(specimen.getStudyPotential());
        managedSpecimen.setStudyPotentialComment(specimen.getStudyPotentialComment());
        managedSpecimen.setObjectOrLot(specimen.getObjectOrLot());
        managedSpecimen.setSamplingNature(specimen.getSamplingNature());
        managedSpecimen.setSamplingPurpose(specimen.getSamplingPurpose());
        managedSpecimen.setPreservationCondition(specimen.getPreservationCondition());
        managedSpecimen.setValidityDate(specimen.getValidityDate());
        managedSpecimen.setStoragePlace(specimen.getStoragePlace());
        managedSpecimen.setActionUnit(specimen.getActionUnit());
        if (managedSpecimen.getCreatedBy() == null) {
            managedSpecimen.setCreatedBy(specimen.getCreatedBy());
        }
        managedSpecimen.setChronologicalAttribution(specimen.getChronologicalAttribution());
    }

    public boolean fullIdentifierAlreadyExistInAction(SpecimenDTO specimen) {
        Long actionUnitId = specimen.getActionUnit() != null ? specimen.getActionUnit().getId() : null;
        if (actionUnitId == null) {
            // No action unit resolved on the DTO (e.g. only linked via a recording unit summary
            // that doesn't carry it) — nothing to scope the uniqueness check against.
            return false;
        }
        return specimenRepository.findByActionUnitIdAndFullIdentifier(actionUnitId, specimen.getFullIdentifier()).stream()
                .anyMatch(existing -> !Objects.equals(existing.getId(), specimen.getId()));
    }

    /**
     * Saves the specimen, then its additional (non-system) field answers — the
     * counterpart of {@code RecordingUnitService.save(RecordingUnitDTO, Map)}.
     *
     * @param dto                    the entity to save
     * @param additionalFieldAnswers answers to the type's additional fields, keyed by field
     * @return the saved entity
     */
    @Transactional
    public SpecimenDTO save(SpecimenDTO dto, Map<CustomField, CustomFieldAnswerViewModel> additionalFieldAnswers) {
        SpecimenDTO saved = save(dto);
        customFieldAnswerService.saveAdditionalFieldAnswers(saved, additionalFieldAnswers);
        return saved;
    }

    /** The place where a saved find is kept, on relation_link (none when null). */
    private void writeStoragePlace(Specimen saved, fr.siamois.domain.models.spatialunit.SpatialUnit place) {
        if (saved.getId() == null || saved.getCreatedByInstitution() == null
                || saved.getCreatedByInstitution().getId() == null) return;
        placeLinks.setSpecimenStorage(saved.getId(), place == null ? null : place.getId(),
                saved.getCreatedByInstitution().getId(), saved.getActionUnit() == null ? null : saved.getActionUnit().getId());
        saved.setStoragePlace(place);
    }

    /**
     * Saves a specimen to the repository.
     *
     * @param toSave the specimen to save
     * @return the saved specimen
     */
    public SpecimenDTO save(SpecimenDTO toSave) {
        assertWritePermission(toSave);
        // Convertir SpecimenDTO en Specimen
        Specimen specimen = specimenMapper.invertConvert(toSave);

        Specimen managedSpecimen = newOrGetSpecimen(specimen);
        setupOtherFields(specimen, managedSpecimen);
        attachManagedAssociations(specimen, managedSpecimen);
        identifierGenerator.generateIdentifierIfRequired(managedSpecimen, specimenIdentifierSpec());
        synchronizeCollection(managedSpecimen.getMaterialClass(), resolveConcepts(specimen.getMaterialClass()));
        synchronizeCollection(managedSpecimen.getMaterial(), resolveConcepts(specimen.getMaterial()));

        // Sauvegarder l'entité Specimen
        Specimen savedSpecimen = specimenRepository.save(managedSpecimen);

        // The hierarchy lives on relation_link: written once the find has its id
        setupOrigin(specimen, savedSpecimen);
        writeStoragePlace(savedSpecimen, specimen.getStoragePlace());
        setupPhases(specimen, savedSpecimen);
        setupContainers(specimen, savedSpecimen);
        setupParents(specimen, savedSpecimen);
        setupChilds(specimen, savedSpecimen);

        // Convertir l'entité sauvegardée en SpecimenDTO et la retourner
        return toDto(savedSpecimen);
    }

    /**
     * The full identifier a new specimen like {@code dto} would be given, without consuming the
     * counter — the creation form's suggestion. Its recording unit is read from the database (its
     * identifiers feed the format); nothing is written.
     */
    @Transactional(readOnly = true)
    public String suggestFullIdentifier(SpecimenDTO dto) {
        Specimen specimen = specimenMapper.invertConvert(dto);
        attachRecordingUnit(specimen, specimen);
        return identifierGenerator.suggestIdentifier(specimen, specimenIdentifierSpec()).value();
    }

    private IdentifierGenerationSpec<Specimen> specimenIdentifierSpec() {
        return IdentifierGenerationSpec.<Specimen>builder()
                .table(ConfigurableTable.MOBILIER)
                .entityName("specimen")
                .generationRequired(IdentifierGenerationSpec.whenNewWithoutIdentifier(Specimen::getId, Specimen::getFullIdentifier))
                .actionUnit(this::resolveIdentifierActionUnit)
                .typeId(specimen -> specimen.getType() == null ? null : specimen.getType().getId())
                .displayValue("NUM_PARENT", specimen -> {
                    Specimen parent = deterministicParent(specimen);
                    return parent == null ? null : parent.getIdentifier();
                })
                .displayValue("ID_PARENT", specimen -> {
                    Specimen parent = deterministicParent(specimen);
                    return parent == null ? null : parent.getFullIdentifier();
                })
                .displayValue("NUM_UE", specimen -> specimen.getRecordingUnit() == null
                        ? null : specimen.getRecordingUnit().getIdentifier())
                .displayValue("ID_UE", specimen -> specimen.getRecordingUnit() == null
                        ? null : specimen.getRecordingUnit().getFullIdentifier())
                .displayValue("ID_UA", specimen -> specimen.getActionUnit().getFullIdentifier())
                .partitionValue("PARENT_MOBILIER", specimen -> {
                    Specimen parent = deterministicParent(specimen);
                    return parent == null ? null : parent.getId();
                })
                .partitionValue("PARENT_RU", specimen -> specimen.getRecordingUnit() == null
                        ? null : specimen.getRecordingUnit().getId())
                .identifierAlreadyUsed((specimen, candidate) ->
                        specimenRepository.findByActionUnitIdAndFullIdentifier(
                                        specimen.getActionUnit().getId(), candidate).stream()
                                .anyMatch(existing -> !Objects.equals(existing.getId(), specimen.getId())))
                .numberSetter(Specimen::setIdentifier)
                .identifierSetter(Specimen::setFullIdentifier)
                .build();
    }

    private ActionUnit resolveIdentifierActionUnit(Specimen specimen) {
        RecordingUnit recordingUnit = specimen.getRecordingUnit();
        ActionUnit actionUnit = specimen.getActionUnit();
        if (actionUnit == null && recordingUnit != null) actionUnit = recordingUnit.getActionUnit();
        specimen.setActionUnit(actionUnit);
        return actionUnit;
    }

    private static Specimen deterministicParent(Specimen specimen) {
        if (specimen.getParents() == null) return null;
        return specimen.getParents().stream()
                .filter(Objects::nonNull)
                .filter(parent -> parent.getId() != null)
                .min(Comparator.comparing(Specimen::getId))
                .orElse(null);
    }

    private void attachManagedAssociations(Specimen source, Specimen managed) {
        attachRecordingUnit(source, managed);
        if (source.getAuthors() != null) {
            managed.setAuthors(resolvePersons(source.getAuthors()));
        }
        if (source.getCollectors() != null) {
            managed.setCollectors(resolvePersons(source.getCollectors()));
        }
        attachPersonIfPresent(source.getCreatedBy(), managed::setCreatedBy);
        attachPersonIfPresent(source.getValidatedBy(), managed::setValidatedBy);
        attachInstitutionIfPresent(source.getCreatedByInstitution(), managed::setCreatedByInstitution);
        attachConceptIfPresent(source.getType(), managed::setType);
        attachConceptIfPresent(source.getNormalizedInterpretation(), managed::setNormalizedInterpretation);
        attachConceptIfPresent(source.getChronologicalAttribution(), managed::setChronologicalAttribution);
    }

    private void attachRecordingUnit(Specimen source, Specimen managed) {
        if (source.getRecordingUnit() == null || source.getRecordingUnit().getId() == null) {
            return;
        }
        Long ruId = source.getRecordingUnit().getId();
        managed.setRecordingUnit(recordingUnitRepository.findById(ruId)
                .orElseThrow(() -> new IllegalArgumentException("Recording unit not found: " + ruId)));
    }

    private void attachPersonIfPresent(Person ref, Consumer<Person> setter) {
        if (ref != null && ref.getId() != null) {
            personRepository.findById(ref.getId()).ifPresent(setter);
        }
    }

    private void attachInstitutionIfPresent(Institution ref, Consumer<Institution> setter) {
        if (ref != null && ref.getId() != null) {
            institutionRepository.findById(ref.getId()).ifPresent(setter);
        }
    }

    private void attachConceptIfPresent(Concept ref, Consumer<Concept> setter) {
        if (ref != null && ref.getId() != null) {
            setter.accept(resolveConcept(ref));
        }
    }

    private List<Person> resolvePersons(List<Person> refs) {
        List<Long> ids = refs.stream()
                .filter(Objects::nonNull)
                .map(Person::getId)
                .filter(Objects::nonNull)
                .toList();
        if (ids.isEmpty()) {
            return new ArrayList<>();
        }
        return new ArrayList<>(personRepository.findAllById(ids));
    }

    private Concept resolveConcept(Concept ref) {
        return conceptRepository.findById(ref.getId()).orElse(ref);
    }

    private Set<Concept> resolveConcepts(Set<Concept> refs) {
        if (refs == null || refs.isEmpty()) {
            return new HashSet<>();
        }
        Map<Long, Concept> byId = new LinkedHashMap<>();
        for (Concept ref : refs) {
            if (ref != null && ref.getId() != null) {
                byId.putIfAbsent(ref.getId(), resolveConcept(ref));
            }
        }
        return new HashSet<>(byId.values());
    }

    @Override
    public AbstractEntityDTO save(AbstractEntityDTO abstractEntityDTO) {
        assertWritePermission((SpecimenDTO) abstractEntityDTO);
        Specimen specimen = specimenMapper.invertConvert((SpecimenDTO) abstractEntityDTO);
        Specimen saved = specimenRepository.save(specimen);
        setupOrigin(specimen, saved);
        writeStoragePlace(saved, specimen.getStoragePlace());
        return toDto(saved);
    }

    /**
     * Checks that the current user can write the given specimen, resolving its action unit
     * through the related recording unit if it isn't directly set (mirrors {@link #resolveIdentifierActionUnit}).
     */
    private void assertWritePermission(SpecimenDTO toSave) {
        UserInfo info = ExecutionContextHolder.get();
        Long actionUnitId = toSave.getActionUnit() != null ? toSave.getActionUnit().getId() : null;
        if (actionUnitId == null && toSave.getRecordingUnit() != null && toSave.getRecordingUnit().getId() != null) {
            actionUnitId = recordingUnitRepository.findById(toSave.getRecordingUnit().getId())
                    .map(RecordingUnit::getActionUnit)
                    .map(ActionUnit::getId)
                    .orElse(null);
        }
        if (info == null || !profilePermissionService.hasProjectPermission(info, actionUnitId, PermissionConstants.PROJECT_EDIT_FINDS)) {
            throw new ForbiddenOperationException("You are not allowed to edit this specimen");
        }
    }

    /**
     * Finds a specimen by its ID.
     *
     * @param id the ID of the specimen to find
     * @return the specimen if found, or null if not found
     */
    @Transactional(readOnly = true)
    public SpecimenDTO findById(Long id) {
        Specimen specimen = specimenRepository.findById(id, Specimen.class).orElse(null);
        return specimen != null ? toDto(specimen) : null;
    }

    /**
     * Spécimen dont l'institution de rattachement est dans le périmètre donné (API OpenAPI).
     */
    @Transactional(readOnly = true)
    public Optional<SpecimenDTO> findAccessibleById(long specimenId, Set<Long> accessibleInstitutionIds) {
        if (accessibleInstitutionIds == null || accessibleInstitutionIds.isEmpty()) {
            return Optional.empty();
        }
        return resolveAccessibleById(specimenId, accessibleInstitutionIds);
    }

    private Optional<SpecimenDTO> resolveAccessibleById(long specimenId, Set<Long> accessibleInstitutionIds) {
        Specimen specimenEntity = specimenRepository.findById(specimenId, Specimen.class).orElse(null);
        if (specimenEntity == null) {
            return Optional.empty();
        }
        SpecimenDTO dto = toDto(specimenEntity);
        if (dto == null) {
            return Optional.empty();
        }
        InstitutionDTO inst = dto.getCreatedByInstitution();
        if (inst == null || inst.getId() == null || !accessibleInstitutionIds.contains(inst.getId())) {
            return Optional.empty();
        }
        return Optional.of(dto);
    }

    /**
     * Spécimen accessible par son {@code specimen_id} (seule clé de l'API) ; vide si l'identifiant n'est pas
     * numérique ou si le spécimen n'est pas dans une institution accessible.
     */
    @Transactional(readOnly = true)
    public Optional<SpecimenDTO> findAccessibleByKey(String id, Set<Long> accessibleInstitutionIds) {
        if (accessibleInstitutionIds == null || accessibleInstitutionIds.isEmpty()) {
            return Optional.empty();
        }
        String key = id == null ? "" : id.trim();
        if (key.isEmpty() || !key.chars().allMatch(Character::isDigit)) {
            return Optional.empty();
        }
        try {
            return resolveAccessibleById(Long.parseLong(key), accessibleInstitutionIds);
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }

    /**
     * Finds all specimens by institution and full identifier containing the specified string,
     *
     * @param institutionId  the ID of the institution to filter by
     * @param fullIdentifier the string to search for in the full identifier of the specimens
     * @param typeIds    the IDs of the categories to filter by
     * @param global         the global search string to filter by
     * @param langCode       the language code for localization
     * @param pageable       the pagination information
     * @return a page of specimens matching the criteria
     */
    @Transactional(readOnly = true)
    public Page<SpecimenDTO> findAllByInstitutionAndByFullIdentifierContainingAndByTypesAndByGlobalContaining(
            Long institutionId,
            String fullIdentifier,
            Long[] typeIds,
            String global,
            String langCode,
            Pageable pageable
    ) {
        Page<Specimen> specimenPage = specimenRepository.findAllByInstitutionAndByFullIdentifierContainingAndByTypesAndByGlobalContaining(
                institutionId, fullIdentifier, typeIds, global, langCode, pageable
        );

        return toDtos(specimenPage);
    }


    /**
     * Finds all specimens by institution, recording unit, full identifier containing the specified string,
     *
     * @param institutionId   the ID of the institution to filter by
     * @param recordingUnitId the ID of the recording unit to filter by
     * @param fullIdentifier  the string to search for in the full identifier of the specimens
     * @param typeIds     the IDs of the categories to filter by
     * @param global          the global search string to filter by
     * @param langCode        the language code for localization
     * @param pageable        the pagination information
     * @return a page of specimens matching the criteria
     */
    @Transactional(readOnly = true)
    public Page<SpecimenDTO> findAllByInstitutionAndByRecordingUnitAndByFullIdentifierContainingAndByTypesAndByGlobalContaining(
            Long institutionId,
            Long recordingUnitId,
            String fullIdentifier,
            Long[] typeIds,
            String global,
            String langCode,
            Pageable pageable
    ) {
        return doFindAllByInstitutionAndRecordingUnit(
                institutionId, recordingUnitId, fullIdentifier, typeIds, global, langCode, null, pageable);
    }

    @Transactional(readOnly = true)
    public Page<SpecimenDTO> findAllByInstitutionAndByRecordingUnitAndByFullIdentifierContainingAndByTypesAndByGlobalContaining(
            Long institutionId,
            Long recordingUnitId,
            String fullIdentifier,
            Long[] typeIds,
            String global,
            String langCode,
            String apiSortParam,
            Pageable pageable
    ) {
        return doFindAllByInstitutionAndRecordingUnit(
                institutionId, recordingUnitId, fullIdentifier, typeIds, global, langCode, apiSortParam, pageable);
    }

    private Page<SpecimenDTO> doFindAllByInstitutionAndRecordingUnit(
            Long institutionId,
            Long recordingUnitId,
            String fullIdentifier,
            Long[] typeIds,
            String global,
            String langCode,
            String apiSortParam,
            Pageable pageable
    ) {
        String orderBy = apiSortParam != null && !apiSortParam.isBlank()
                ? SpecimenFindSortSql.fromApiSortParam(apiSortParam)
                : SpecimenFindSortSql.fromSpringSort(pageable.getSort());
        Pageable pageWithoutSort = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize());
        return toDtos(specimenRepository
                .findAllByInstitutionAndRecordingUnitIdAndByFullIdentifierContainingAndByTypesAndByGlobalContaining(
                        institutionId, recordingUnitId, fullIdentifier, typeIds, global, langCode, orderBy,
                        pageWithoutSort));
    }


    @Transactional(readOnly = true)
    public Page<SpecimenDTO> findAllBySpatialUnitAndByFullIdentifierContainingAndByTypesAndByGlobalContaining(
            Long spatialUnitId,
            String fullIdentifier,
            Long[] typeIds,
            String global,
            String langCode,
            Pageable pageable
    ) {
        Page<Specimen> specimenPage = specimenRepository.findAllBySpatialUnitIdAndByFullIdentifierContainingAndByTypesAndByGlobalContaining(
                spatialUnitId, fullIdentifier, typeIds, global, langCode, pageable
        );

        return toDtos(specimenPage);
    }


    @Transactional(readOnly = true)
    public Page<SpecimenDTO> findAllByActionUnitAndByFullIdentifierContainingAndByTypesAndByGlobalContaining(
            Long actionUnitId,
            String fullIdentifier,
            Long[] typeIds,
            String global,
            String langCode,
            Pageable pageable
    ) {
        Page<Specimen> specimenPage = specimenRepository.findAllByActionUnitIdAndByFullIdentifierContainingAndByTypesAndByGlobalContaining(
                actionUnitId, fullIdentifier, typeIds, global, langCode, pageable
        );

        return toDtos(specimenPage);
    }


    /**
     * Updates the type of multiple specimens in bulk.
     *
     * @param ids  the list of IDs of the specimens to update
     * @param type the new type to set for the specimens
     * @return the number of specimens updated
     */
    @Transactional
    public int bulkUpdateType(List<Long> ids, ConceptDTO type) {
        return specimenRepository.updateTypeByIds(type.getId(), ids);
    }

    /**
     * Counts the number of specimens created by a specific institution.
     *
     * @param institution the institution for which to count the specimens
     * @return the count of specimens created by the institution
     */
    public long countByInstitution(InstitutionDTO institution) {
        Institution institutionEntity = institutionMapper.invertConvert(institution);
        return specimenRepository.countByCreatedByInstitution(institutionEntity);
    }



    public Integer countByActionContext(ActionUnitDTO actionUnit) {
        return specimenRepository.countByActionContext(actionUnit.getId());
    }

    /**
     * Find the next SpecimenDTO created by a specific action after the given one.
     * If there is no next, returns the oldest one (wraps around).
     *
     * @param recordingUnit The recordingUnit to find ActionUnits for
     * @param current The current SpecimenDTO to find the next one from
     * @return The next ActionUnitDTO, or the oldest one if there is no next
     */
    public SpecimenDTO findNextByActionUnit(RecordingUnitSummaryDTO recordingUnit, SpecimenDTO current) {
        return specimenRepository
                .findFirstInRecordingUnitCreatedAfter(
                        recordingUnit.getId(), current.getCreationTime())
                .map(this::toDto)
                .orElseGet(() -> specimenRepository
                        .findOldestInRecordingUnit(recordingUnit.getId())
                        .map(this::toDto)
                        .orElseThrow(() -> new ActionUnitNotFoundException("No ActionUnit found for institution " + recordingUnit.getId()))
                );
    }

    /**
     * Find the previous SpecimenDTO created by a specific action before the given one.
     * If there is no previous, returns the most recent one (wraps around).
     *
     * @param recordingUnit The ru to find SpecimenDTO for
     * @param current The current ActionUnit to find the previous one from
     * @return The previous ActionUnitDTO, or the most recent one if there is no previous
     */
    public SpecimenDTO findPreviousByActionUnit(RecordingUnitSummaryDTO recordingUnit,
                                                SpecimenDTO current) {
        return specimenRepository
                .findFirstInRecordingUnitCreatedBefore(
                        recordingUnit.getId(), current.getCreationTime())
                .map(this::toDto)
                .orElseGet(() -> specimenRepository
                        .findNewestInRecordingUnit(recordingUnit.getId())
                        .map(this::toDto)
                        .orElseThrow(() -> new ActionUnitNotFoundException("No ActionUnit found for institution " + recordingUnit.getId()))
                );
    }

    /**
     * Toggle the validated status of an RecordingUnit.
     *
     * @param id The id of the Recording unit to toggle
     * @return The updated RecordingUnitDTO
     */
    public SpecimenDTO toggleValidated(Long id) {
        Specimen unit = specimenRepository.findById(id)
                .orElseThrow(() -> new ActionUnitNotFoundException("ActionUnit not found with id: " + id));

        unit.setValidationStatus(unit.getValidationStatus().nextInCycle());

        return toDto(specimenRepository.save(unit));
    }

    public List<SpecimenSummaryDTO> findAllByActionUnit(@NotNull Long recordingUnitId) {

        Long id = recordingUnitRepository.findById(recordingUnitId)
                .map(RecordingUnit::getActionUnit)
                .map(ActionUnit::getId)
                .orElse(null);
        return specimenRepository
                .findFirst10ByActionUnitId(id)
                .stream()
                .map(specimenSummaryMapper::convert)
                .toList();
    }

    public List<SpecimenSummaryDTO> findMatchingInInstitutionByFullIdentifier(
            InstitutionDTO institution, String query, int limit) {
        var specs = SpecimenSpec.specimenInInstitution(institution.getId())
                .and(SpecimenSpec.fullIdentifierContaining(query));
        return ExactMatchFirst.findAll(specimenRepository, specs, PageRequest.ofSize(limit), SpecimenSpec.FULL_IDENTIFIER_FILTER, query)
                .stream()
                .map(specimenSummaryMapper::convert)
                .toList();
    }

    /**
     * Supprime un mobilier supprimé en même temps que d'autres : ses liens hiérarchiques avec ceux-ci
     * ne bloquent pas et sont retirés avec lui ; toute autre relation bloque.
     *
     * @param specimenId le mobilier à supprimer
     * @param alongside  les mobiliers supprimés avec lui
     * @throws IllegalArgumentException si le spécimen n'existe pas
     * @throws IllegalStateException si la suppression est interdite (contenu bloquant)
     */
    @Transactional
    public void deleteSpecimenById(long specimenId, Set<Long> alongside) {
        Specimen specimen = specimenRepository.findById(specimenId)
                .orElseThrow(() -> new IllegalArgumentException("Mobilier introuvable: " + specimenId));

        UserInfo info = ExecutionContextHolder.get();
        ActionUnit actionUnit;
        if (specimen.getActionUnit() != null) {
            actionUnit = specimen.getActionUnit();
        } else {
            actionUnit = specimen.getRecordingUnit() != null ? specimen.getRecordingUnit().getActionUnit() : null;
        }
        Long actionUnitId = actionUnit != null ? actionUnit.getId() : null;
        if (info == null || !profilePermissionService.hasDeleteEntitiesPermission(info, actionUnitId)) {
            throw new ForbiddenOperationException("You are not allowed to delete this specimen");
        }

        entityLinkGuard.requireNoLinks(EntityLinkGuard.Kind.SPECIMEN, specimenId, "le mobilier", alongside);

        if (specimen.getAuthors() != null) {
            specimen.getAuthors().clear();
        }
        if (specimen.getCollectors() != null) {
            specimen.getCollectors().clear();
        }

        Long arkId = specimen.getArk() != null ? specimen.getArk().getInternalId() : null;
        specimenRepository.delete(specimen);

        if (arkId != null) {
            arkRepository.deleteById(arkId);
        }
    }

    public Page<SpecimenDTO> searchSpecimen(InstitutionDTO institutionDTO, FilterDTO filters, Pageable pageable) {
        Specification<Specimen> specs = prepareSpecs(institutionDTO, filters);

        Page<Specimen> res = findAllExactMatchFirst(specs, pageable, filters);

        return toDtos(res);
    }

    public Page<SpecimenDTO> searchSpecimenInRecordingUnit(InstitutionDTO institutionDTO,
                                                           RecordingUnitDTO recordingUnitDTO,
                                                           FilterDTO filters, Pageable pageable) {
        Specification<Specimen> specs = prepareSpecs(institutionDTO, filters);
        specs = specs.and(SpecimenSpec.specimenInRecordingUnit(recordingUnitDTO.getId()));
        Page<Specimen> res = findAllExactMatchFirst(specs, pageable, filters);

        return toDtos(res);
    }

    public Page<SpecimenDTO> searchSpecimenInActionUnit(InstitutionDTO institutionDTO,
                                                           ActionUnitDTO actionUnitDTO,
                                                           FilterDTO filters, Pageable pageable) {
        Specification<Specimen> specs = prepareSpecs(institutionDTO, filters);
        specs = specs.and(SpecimenSpec.specimenInActionUnit(actionUnitDTO.getId()));
        Page<Specimen> res = findAllExactMatchFirst(specs, pageable, filters);

        return toDtos(res);
    }

    /**
     * A page of {@code specs}, the finds whose full identifier is exactly the searched one first.
     */
    private Page<Specimen> findAllExactMatchFirst(Specification<Specimen> specs, Pageable pageable, FilterDTO filters) {
        return ExactMatchFirst.findAll(specimenRepository, specs, pageable, SpecimenSpec.FULL_IDENTIFIER_FILTER,
                filters.searchTextOf(SpecimenSpec.FULL_IDENTIFIER_FILTER));
    }

    public int countSearchResultsInActionUnit(InstitutionDTO institutionDTO,
                                              @NonNull ActionUnitDTO actionUnitDTO, FilterDTO filters) {
        Specification<Specimen> specs = prepareSpecs(institutionDTO, filters);
        specs = specs.and(SpecimenSpec.specimenInActionUnit(actionUnitDTO.getId()));
        return Math.toIntExact(specimenRepository.count(specs));
    }

    public int countSearchResultsInRecordingUnit(InstitutionDTO institutionDTO,
                                                 @NonNull RecordingUnitDTO recordingUnitDTO, FilterDTO filters) {
        Specification<Specimen> specs = prepareSpecs(institutionDTO, filters);
        specs = specs.and(SpecimenSpec.specimenInRecordingUnit(recordingUnitDTO.getId()));
        return Math.toIntExact(specimenRepository.count(specs));
    }

    public int countSearchResults(InstitutionDTO institution, FilterDTO filters) {
        Specification<Specimen> specs = prepareSpecs(institution, filters);
        return Math.toIntExact(specimenRepository.count(specs));
    }

    public Specification<Specimen> prepareSpecs(@org.springframework.lang.NonNull InstitutionDTO institution,
                                                @NonNull FilterDTO filters) {
        Specification<Specimen> base = SpecimenSpec.specimenInInstitution(institution.getId());

        if (filters.isRootOnly()) {
            if (filters.hasUserFilters()) {
                Collection<Long> closure = resolveAncestorClosure(institution, filters);
                if (closure.isEmpty()) {
                    return base.and((root, q, cb) -> cb.disjunction());
                }
                return base.and(SpecimenSpec.unitIsRoot()).and(SpecimenSpec.idIn(closure));
            }
            return base.and(SpecimenSpec.unitIsRoot());
        }

        return base.and(userFilterSpecs(filters));
    }

    public static Specification<Specimen> userFilterSpecs(@NonNull FilterDTO filters) {
        // The list's per-field sort/filters (FieldQuery), then the named ones.
        Specification<Specimen> specification = filters.getFieldQuery().specificationFor();

        if (filters.containsColumn(SpecimenSpec.ACTION_UNIT_FILTER)) {
            specification = specification.and(SpecimenSpec.isInActionUnit(filters.valueAsIdListOf(SpecimenSpec.ACTION_UNIT_FILTER)));
        }

        if (filters.containsColumn(SpecimenSpec.RECORDING_UNIT_FILTER)) {
            specification = specification.and(SpecimenSpec.isInRecordingUnit(filters.valueAsIdListOf(SpecimenSpec.RECORDING_UNIT_FILTER)));
        }

        if (filters.containsColumn(SpecimenSpec.FULL_IDENTIFIER_FILTER)) {
            specification = specification.and(TextSearchSpec.matching(SpecimenSpec.FULL_IDENTIFIER_FILTER,
                    filters.filterOf(SpecimenSpec.FULL_IDENTIFIER_FILTER)));
        }

        return specification;
    }

    private Collection<Long> resolveAncestorClosure(InstitutionDTO institution, FilterDTO filters) {
        if (filters.getAncestorClosure() != null) {
            return filters.getAncestorClosure();
        }
        Specification<Specimen> matchSpecs = SpecimenSpec
                .specimenInInstitution(institution.getId())
                .and(userFilterSpecs(filters));

        List<Long> matchIds = specimenRepository.findAll(matchSpecs)
                .stream()
                .map(Specimen::getId)
                .toList();
        Set<Long> closure = matchIds.isEmpty()
                ? Collections.emptySet()
                : new HashSet<>(hierarchy.ancestorClosure(matchIds));
        filters.setAncestorClosure(closure);
        filters.setMatchIds(new HashSet<>(matchIds));
        return closure;
    }

    /**
     * Donne à une copie les relations de son mobilier source : ses parents, ses contenants et ses phases.
     * Pas ses enfants : dupliquer un parent ne duplique pas la hiérarchie en dessous.
     *
     * @param sourceId le mobilier dupliqué
     * @param copyId   sa copie
     */
    @Transactional
    public void copyRelations(long sourceId, long copyId) {
        Specimen source = requireSpecimenEntity(sourceId);
        Specimen copy = requireSpecimenEntity(copyId);
        hierarchy.setParents(copyId, hierarchy.parentIdsOf(sourceId));
        originLinks.relation().setParents(copyId, originLinks.relation().parentIdsOf(sourceId));
        containerLinks.relation().setParents(copyId, containerLinks.relation().parentIdsOf(sourceId));
        phaseLinks.specimens().setParents(copyId, phaseLinks.specimens().parentIdsOf(sourceId));
        specimenRepository.save(copy);
    }

    /**
     * The find with this id, or an error.
     */
    private Specimen requireSpecimenEntity(long id) {
        return specimenRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Mobilier introuvable: " + id));
    }

    /** A find as a DTO, its parents and children read on relation_link. */
    private SpecimenDTO toDto(Specimen specimen) {
        originLinks.fill(List.of(specimen));
        SpecimenDTO dto = specimenMapper.convert(specimen);
        if (dto != null) hydrateHierarchy(List.of(dto));
        return dto;
    }

    /** A page of finds as DTOs: the parents and children of the whole page in two queries. */
    private Page<SpecimenDTO> toDtos(Page<Specimen> page) {
        originLinks.fill(page.getContent());
        Page<SpecimenDTO> out = page.map(specimenMapper::convert);
        hydrateHierarchy(out.getContent());
        return out;
    }

    private void hydrateHierarchy(List<SpecimenDTO> dtos) {
        List<Long> ids = dtos.stream().filter(Objects::nonNull).map(SpecimenDTO::getId).filter(Objects::nonNull).toList();
        if (ids.isEmpty()) return;
        Map<Long, Set<Long>> parents = groupByOwner(hierarchy.systemParentEdges(ids));
        Map<Long, Set<Long>> children = groupByOwner(hierarchy.systemChildEdges(ids));
        Set<Long> related = new HashSet<>();
        parents.values().forEach(related::addAll);
        children.values().forEach(related::addAll);
        Map<Long, SpecimenSummaryDTO> summaries = new HashMap<>();
        if (!related.isEmpty()) {
            specimenRepository.findAllById(related).forEach(sp -> summaries.put(sp.getId(), specimenSummaryMapper.convert(sp)));
        }
        for (SpecimenDTO dto : dtos) {
            if (dto == null || dto.getId() == null) continue;
            dto.setParents(summariesOf(parents.get(dto.getId()), summaries));
            dto.setChildren(summariesOf(children.get(dto.getId()), summaries));
        }
        hydratePhasesAndContainers(dtos, ids);
    }

    /** The phases and the containers of the finds, read on relation_link (they are no property of the entity). */
    private void hydratePhasesAndContainers(List<SpecimenDTO> dtos, List<Long> ids) {
        Map<Long, Set<Long>> phases = phaseLinks.specimens().parentsOf(ids);
        Map<Long, Set<Long>> containers = containerLinks.relation().parentsOf(ids);
        Map<Long, PhaseDTO> phaseById = new HashMap<>();
        phaseRepository.findAllById(idsOf(phases)).forEach(p -> phaseById.put(p.getId(), phaseMapper.convert(p)));
        Map<Long, ContainerDTO> containerById = new HashMap<>();
        containerRepository.findAllById(idsOf(containers)).forEach(c -> containerById.put(c.getId(), containerMapper.convert(c)));
        for (SpecimenDTO dto : dtos) {
            if (dto == null || dto.getId() == null) continue;
            dto.setPhases(resolved(phases.get(dto.getId()), phaseById));
            dto.setContainers(resolved(containers.get(dto.getId()), containerById));
        }
    }

    private static Set<Long> idsOf(Map<Long, Set<Long>> byOwner) {
        Set<Long> all = new HashSet<>();
        byOwner.values().forEach(all::addAll);
        return all;
    }

    private static <T> Set<T> resolved(Set<Long> ids, Map<Long, T> byId) {
        Set<T> out = new HashSet<>();
        if (ids != null) ids.forEach(id -> { if (byId.get(id) != null) out.add(byId.get(id)); });
        return out;
    }

    private static Set<SpecimenSummaryDTO> summariesOf(Set<Long> ids, Map<Long, SpecimenSummaryDTO> summaries) {
        Set<SpecimenSummaryDTO> out = new HashSet<>();
        if (ids != null) ids.forEach(id -> { if (summaries.get(id) != null) out.add(summaries.get(id)); });
        return out;
    }

    /** {@code [ownerId, otherId]} rows grouped by owner. */
    private static Map<Long, Set<Long>> groupByOwner(List<Object[]> edges) {
        Map<Long, Set<Long>> out = new HashMap<>();
        for (Object[] edge : edges) {
            out.computeIfAbsent(((Number) edge[0]).longValue(), k -> new HashSet<>()).add(((Number) edge[1]).longValue());
        }
        return out;
    }
}
