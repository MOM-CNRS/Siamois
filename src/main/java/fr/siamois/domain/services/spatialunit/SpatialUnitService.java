package fr.siamois.domain.services.spatialunit;

import fr.siamois.domain.models.UserInfo;
import fr.siamois.domain.models.actionunit.ActionUnit;
import fr.siamois.domain.models.ark.Ark;
import fr.siamois.domain.models.exceptions.actionunit.ActionUnitNotFoundException;
import fr.siamois.domain.models.exceptions.recordingunit.FailedRecordingUnitSaveException;
import fr.siamois.domain.models.exceptions.spatialunit.SpatialUnitAlreadyExistsException;
import fr.siamois.domain.models.exceptions.spatialunit.SpatialUnitNotFoundException;
import fr.siamois.domain.models.history.RevisionWithInfo;
import fr.siamois.domain.models.institution.Institution;
import fr.siamois.domain.models.permissions.PermissionConstants;
import fr.siamois.domain.models.recordingunit.RecordingUnit;
import fr.siamois.domain.models.settings.InstitutionSettings;
import fr.siamois.domain.models.spatialunit.SpatialUnit;
import fr.siamois.domain.models.vocabulary.Concept;
import fr.siamois.domain.services.ArkEntityService;
import fr.siamois.domain.services.EntityLinkGuard;
import fr.siamois.domain.services.InstitutionService;
import fr.siamois.domain.services.ark.ArkService;
import fr.siamois.domain.services.permissions.ProfilePermissionService;
import fr.siamois.domain.services.person.PersonService;
import fr.siamois.domain.services.vocabulary.ConceptService;
import fr.siamois.dto.FilterDTO;
import fr.siamois.dto.PlaceSuggestionDTO;
import fr.siamois.dto.TreePage;
import fr.siamois.dto.entity.*;
import fr.siamois.dto.entity.vocabulary.ConceptDTO;
import fr.siamois.infrastructure.database.repositories.DocumentRepository;
import fr.siamois.infrastructure.database.repositories.SpatialUnitRepository;
import fr.siamois.infrastructure.database.repositories.actionunit.ActionUnitRepository;
import fr.siamois.infrastructure.database.repositories.recordingunit.RecordingUnitRepository;
import fr.siamois.infrastructure.database.repositories.specs.SpatialUnitSpec;
import fr.siamois.infrastructure.database.repositories.specs.ExactMatchFirst;
import fr.siamois.mapper.*;
import fr.siamois.ui.api.openapi.v1.generic.response.geom.GeometryDTO;
import fr.siamois.ui.api.openapi.v1.mapper.geom.GeometryDtoMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.hibernate.Hibernate;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Service to manage SpatialUnit
 *
 * @author Grégory Bliault
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SpatialUnitService implements ArkEntityService {

    private final EntityLinkGuard entityLinkGuard;
    private final SpatialUnitHierarchy hierarchy;

    private final SpatialUnitRepository spatialUnitRepository;
    private final ConceptService conceptService;
    private final ArkService arkService;
    private final InstitutionService institutionService;
    private final PersonService personService;
    private final ProfilePermissionService profilePermissionService;
    private final SpatialUnitMapper spatialUnitMapper;
    private final RecordingUnitMapper recordingUnitMapper;
    private final SpatialUnitSummaryMapper spatialUnitSummaryMapper;
    private final InstitutionMapper institutionMapper;
    private final ActionUnitRepository actionUnitRepository;
    private final RecordingUnitRepository recordingUnitRepository;
    private final DocumentRepository documentRepository;
    private final ConceptMapper conceptMapper;
    private final GeometryDtoMapper geometryDtoMapper;

    /**
     * Find a spatial unit by its ID
     *
     * @param id The ID of the spatial unit
     * @return The SpatialUnit having the given ID
     * @throws SpatialUnitNotFoundException If no spatial unit are found for the given id
     * @throws RuntimeException             If the repository method returns a RuntimeException
     */
    @Transactional(readOnly = true)
    public SpatialUnitDTO findById(long id) {
        try {
            return loadDtoById(id);
        } catch (RuntimeException e) {
            log.error(e.getMessage(), e);
            throw e;
        }
    }

    private SpatialUnitDTO loadDtoById(long id) {
        SpatialUnit spatialUnit = spatialUnitRepository.findById(id)
                .orElseThrow(() -> new SpatialUnitNotFoundException("SpatialUnit not found with ID: " + id));
        Hibernate.initialize(spatialUnit);
        SpatialUnitDTO dto = spatialUnitMapper.convert(spatialUnit);
        hydrateRecordingUnitCounts(List.of(dto), List.of(id));
        return dto;
    }

    private void hydrateRecordingUnitCounts(List<SpatialUnitDTO> rows, List<Long> ids) {
        Map<Long, Long> recordingUnitCount = recordingUnitRepository.countBySpatialUnitIds(ids).stream()
                .collect(Collectors.toMap(
                        row -> ((Number) row[0]).longValue(),
                        row -> ((Number) row[1]).longValue()));

        for (SpatialUnitDTO dto : rows) {
            dto.setRecordingUnitCount(recordingUnitCount.getOrDefault(dto.getId(), 0L));
        }
    }


    /**
     * Restore a spatial unit from its history
     *
     * @param history The history of the spatial unit to restore
     */
    public void restore(RevisionWithInfo<SpatialUnit> history) {
        SpatialUnit revision = history.entity();
        spatialUnitRepository.save(revision);
    }


    /**
     * Find all spatial units of a given institution
     *
     * @param id The institution id to filter by
     * @return A list of SpatialUnit belonging to the given institution
     */
    public List<SpatialUnitDTO> findAllOfInstitution(Long id) {
        List<SpatialUnit> spatialUnits = spatialUnitRepository.findAllOfInstitution(id);
        return spatialUnits.stream()
                .map(spatialUnitMapper::convert)
                .toList();
    }

    @Transactional(readOnly = true)
    public Page<SpatialUnitDTO> findByInstitutionId(Long institutionId, int limit, int offset, Sort sort) {
        int pageNumber = limit > 0 ? offset / limit : 0;
        Pageable pageable = PageRequest.of(pageNumber, limit, sort);
        return spatialUnitRepository.findByCreatedByInstitutionId(institutionId, pageable)
                .map(spatialUnitMapper::convert);
    }

    /**
     * Find all spatial units of a given institution
     *
     * @param id The institution id to filter by
     * @return A list of SpatialUnit belonging to the given institution
     */
    public List<SpatialUnitSummaryDTO> findAllSummaryOfInstitution(Long id) {
        List<SpatialUnit> spatialUnits = spatialUnitRepository.findAllOfInstitution(id);
        return spatialUnits.stream()
                .map(spatialUnitSummaryMapper::convert)
                .toList();
    }


    private Set<Long> requireExisting(Set<Long> ids, String what) {
        for (Long id : ids) {
            if (!spatialUnitRepository.existsById(id)) {
                throw new SpatialUnitNotFoundException(what + " SpatialUnit not found with id: " + id);
            }
        }
        return ids;
    }

    private static Set<Long> idsOf(Set<SpatialUnitSummaryDTO> units) {
        return units == null ? Set.of() : units.stream().map(SpatialUnitSummaryDTO::getId).collect(Collectors.toSet());
    }

    /**
     * Save a new SpatialUnit
     *
     * @param info UserInfo containing user and institution information
     * @param su   The SpatialUnit to save
     * @return The saved SpatialUnit
     * @throws SpatialUnitAlreadyExistsException If a SpatialUnit with the same name already exists in the institution
     */
    @Transactional(rollbackFor = Exception.class)
    @CacheEvict({
            "InstitutionHasRootChildrenSU",
            "ParentHasRootChildrenSU"
    })
    public SpatialUnitDTO save(UserInfo info, SpatialUnitDTO su) throws SpatialUnitAlreadyExistsException {
        // Names are not unique: communes have homonyms (Saint-Denis in the 93 and in the 974)
        String name = su.getName();

        SpatialUnit spatialUnit = new SpatialUnit();
        spatialUnit.setName(name);
        spatialUnit.setAddress(su.getAddress());
        spatialUnit.setPlaceNumber(su.getPlaceNumber());
        spatialUnit.setInseeCode(su.getInseeCode());
        spatialUnit.setLocalityName(su.getLocalityName());
        spatialUnit.setAddressStreet(su.getAddressStreet());
        spatialUnit.setAddressPostcode(su.getAddressPostcode());
        spatialUnit.setAddressCity(su.getAddressCity());
        spatialUnit.setParcelSection(su.getParcelSection());
        spatialUnit.setParcelNumber(su.getParcelNumber());
        spatialUnit.setComments(su.getComments());
        spatialUnit.setShomMapNumber(su.getShomMapNumber());
        spatialUnit.setCreatedByInstitution(institutionMapper.invertConvert(institutionService.findById(info.getInstitution().getId())));
        spatialUnit.setCreatedBy(personService.findById(info.getUser().getId()));
        spatialUnit.setType(conceptService.saveOrGetConcept(su.getType()));
        spatialUnit.setCreationTime(OffsetDateTime.now(ZoneId.systemDefault()));
        spatialUnit.setGeom(su.getGeom() != null ? geometryDtoMapper.toMultiPolygon(su.getGeom()) : null);

        InstitutionSettings settings = institutionService.createOrGetSettingsOf(info.getInstitution());
        if (settings.hasEnabledArkConfig()) {
            Ark ark = arkService.generateAndSave(settings);
            spatialUnit.setArk(ark);
        }

        Set<Long> childIds = requireExisting(idsOf(su.getChildren()), "Child");
        Set<Long> parentIds = requireExisting(idsOf(su.getParents()), "Parent");

        spatialUnit = spatialUnitRepository.save(spatialUnit);

        // The hierarchy lives on relation_link: written once the place has its id
        if (!childIds.isEmpty()) hierarchy.setChildren(spatialUnit.getId(), childIds);
        if (!parentIds.isEmpty()) hierarchy.setParents(spatialUnit.getId(), parentIds);

        return spatialUnitMapper.convert(spatialUnit);
    }

    /**
     * Find a SpatialUnit by its Ark
     *
     * @param ark The Ark to search for
     * @return An Optional containing the SpatialUnit if found, or empty if not found
     */
    public Optional<SpatialUnit> findByArk(Ark ark) {
        return spatialUnitRepository.findByArk(ark);
    }

    /**
     * Find all SpatialUnits that do not have an Ark assigned
     *
     * @param institution the institution to search within
     * @return A list of SpatialUnit that do not have an Ark assigned
     */
    @Override
    public List<SpatialUnit> findWithoutArk(Institution institution) {
        return spatialUnitRepository.findAllByArkIsNullAndCreatedByInstitution(institution);
    }

    /**
     * Save a SpatialUnit entity
     *
     * @param toSave the {@link SpatialUnit} to save
     * @return the saved {@link SpatialUnit}
     */
    @Override
    @Transactional
    public AbstractEntityDTO save(AbstractEntityDTO toSave) {
        return persistSpatialUnitDto((SpatialUnitDTO) toSave);
    }

    private SpatialUnitDTO persistSpatialUnitDto(SpatialUnitDTO toSave) {
        try {
            SpatialUnit managedSpatialUnit;
            SpatialUnit spatialUnit = spatialUnitMapper.invertConvert(toSave);
            ConceptDTO conceptDTO = toSave.getType();

            if (spatialUnit.getId() != null) {
                Optional<SpatialUnit> optUnit = spatialUnitRepository.findById(spatialUnit.getId());
                managedSpatialUnit = optUnit.orElseGet(SpatialUnit::new);
            } else {
                managedSpatialUnit = new SpatialUnit();
            }

            managedSpatialUnit.setName(spatialUnit.getName());
            managedSpatialUnit.setValidationStatus(spatialUnit.getValidationStatus());
            managedSpatialUnit.setArk(spatialUnit.getArk());
            managedSpatialUnit.setCreatedBy(spatialUnit.getCreatedBy());
            managedSpatialUnit.setGeom(spatialUnit.getGeom());
            managedSpatialUnit.setCreatedByInstitution(spatialUnit.getCreatedByInstitution());
            managedSpatialUnit.setAddress(spatialUnit.getAddress());
            managedSpatialUnit.setPlaceNumber(spatialUnit.getPlaceNumber());
            managedSpatialUnit.setInseeCode(spatialUnit.getInseeCode());
            managedSpatialUnit.setLocalityName(spatialUnit.getLocalityName());
            managedSpatialUnit.setAddressStreet(spatialUnit.getAddressStreet());
            managedSpatialUnit.setAddressPostcode(spatialUnit.getAddressPostcode());
            managedSpatialUnit.setAddressCity(spatialUnit.getAddressCity());
            managedSpatialUnit.setParcelSection(spatialUnit.getParcelSection());
            managedSpatialUnit.setParcelNumber(spatialUnit.getParcelNumber());
            managedSpatialUnit.setComments(spatialUnit.getComments());
            managedSpatialUnit.setShomMapNumber(spatialUnit.getShomMapNumber());
            Concept type = conceptService.saveOrGetConcept(conceptDTO);
            managedSpatialUnit.setType(type);

            return spatialUnitMapper.convert(spatialUnitRepository.save(managedSpatialUnit));

        } catch (RuntimeException e) {
            throw new FailedRecordingUnitSaveException(e.getMessage());
        }
    }

    /**
     * Count the number of SpatialUnits created by a specific institution
     *
     * @param id The institution to filter by
     * @return The count of SpatialUnits created in the institution
     */
    public long countByInstitutionId(Long id) {
        return spatialUnitRepository.countByCreatedByInstitutionId(id);
    }


    /**
     * Count the number of children of a given SpatialUnit
     *
     * @param spatialUnit The SpatialUnit to count children for
     * @return The count of children for the given SpatialUnit
     */
    public long countChildrenByParent(SpatialUnit spatialUnit) {
        return hierarchy.countChildren(List.of(spatialUnit.getId())).stream()
                .mapToLong(row -> ((Number) row[1]).longValue()).sum();
    }

    /**
     * Count the number of parents of a given SpatialUnit
     *
     * @param spatialUnit The SpatialUnit to count parents for
     * @return The count of parents for the given SpatialUnit
     */
    public long countParentsByChild(SpatialUnitDTO spatialUnit) {
        return hierarchy.countParents(List.of(spatialUnit.getId())).stream()
                .mapToLong(row -> ((Number) row[1]).longValue()).sum();
    }

    /**
     * Find all root SpatialUnits of a given institution
     *
     * @param id The institution id to filter by
     * @return A list of root SpatialUnit that have no parents
     */
    public List<SpatialUnitDTO> findRootsOf(Long id) {
        return rootsOf(id).stream()
                .map(spatialUnitMapper::convert)
                .toList();
    }

    private List<SpatialUnit> rootsOf(Long institutionId) {
        List<SpatialUnit> places = spatialUnitRepository.findAllOfInstitution(institutionId);
        Set<Long> withParent = hierarchy.countParents(places.stream().map(SpatialUnit::getId).toList()).stream()
                .map(row -> ((Number) row[0]).longValue()).collect(Collectors.toSet());
        return places.stream().filter(spatialUnit -> !withParent.contains(spatialUnit.getId())).toList();
    }

    public List<SpatialUnitSummaryDTO> findSummaryRootsOf(Long id) {
        return rootsOf(id).stream()
                .map(spatialUnitSummaryMapper::convert)
                .toList();
    }

    /**
     * Find all direct children of a given SpatialUnit
     *
     * @param id The id of the SpatialUnit to find children for
     * @return A list of direct children SpatialUnitDTO of the given SpatialUnit
     */
    private List<SpatialUnit> childrenOf(Long id) {
        return spatialUnitRepository.findAllByIdInOrderByCreationTimeDescIdDesc(hierarchy.childIdsOf(id));
    }

    @Transactional(readOnly = true)
    public List<SpatialUnitDTO> findDirectChildrensOf(Long id) {
        return childrenOf(id).stream()
                .map(spatialUnitMapper::convert)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<SpatialUnitSummaryDTO> findDirectChildrensSummaryOf(Long id) {
        return childrenOf(id).stream()
                .map(spatialUnitSummaryMapper::convert)
                .toList();
    }


    /**
     * Find all direct parents of a given SpatialUnit
     *
     * @param id The ID of the SpatialUnit to find parents for
     * @return A list of direct parents SpatialUnitDTO of the given SpatialUnit
     */
    @Transactional(readOnly = true)
    public List<SpatialUnitDTO> findDirectParentsOf(Long id) {
        return spatialUnitRepository.findAllByIdInOrderByCreationTimeDescIdDesc(hierarchy.parentIdsOf(id)).stream()
                .map(spatialUnitMapper::convert)
                .toList();
    }



    /**
     * Verify if the user has the permission to create spatial units
     *
     * @param user The user to check the permission on
     * @return True if the user has sufficient permissions
     */
    public boolean hasCreatePermission(UserInfo user) {
        return profilePermissionService.hasOrganizationPermission(user, PermissionConstants.ORGANIZATION_MANAGE_PLACES);
    }

    public List<SpatialUnitSummaryDTO> getSpatialUnitOptionsFor(RecordingUnitDTO unitDTO) {
        RecordingUnit unit = recordingUnitMapper.invertConvert(unitDTO);
        Objects.requireNonNull(unit, "unit must not be null");
        if (unit.getActionUnit() == null) return List.of();

        Optional<ActionUnit> au = actionUnitRepository.findById(unit.getActionUnit().getId());

        if(au.isEmpty()) {
            return List.of();
        }

        List<SpatialUnit> roots = new ArrayList<>(au.get().getSpatialContext());
        SpatialUnit mainLocation = au.get().getMainLocation();
        if (mainLocation != null && roots.stream().noneMatch(su -> mainLocation.getId().equals(su.getId()))) {
            roots.add(0, mainLocation);
        }
        List<Long> rootIds = roots.stream()
                .map(SpatialUnit::getId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();

        List<SpatialUnit> descendants = rootIds.isEmpty()
                ? List.of()
                : spatialUnitRepository.findAllByIdInOrderByCreationTimeDescIdDesc(hierarchy.descendantsUpToDepth(rootIds, 10)).stream()
                        .sorted(Comparator.comparing(SpatialUnit::getId)).toList();

        LinkedHashMap<Long, SpatialUnitSummaryDTO> byId = new LinkedHashMap<>();
        roots.forEach(su -> byId.put(su.getId(), spatialUnitSummaryMapper.convert(su)));
        descendants.forEach(su -> byId.putIfAbsent(su.getId(), spatialUnitSummaryMapper.convert(su)));

        return new ArrayList<>(byId.values());
    }

    /**
     * Does this unit has children?
     * @param parentId The parent ID
     * @param institutionId the institution ID
     * @return True if they are children
     */
    public boolean existsChildrenByParentAndInstitution(Long parentId, Long institutionId) {
        Set<Long> childIds = hierarchy.childIdsOf(parentId);
        return !childIds.isEmpty() && spatialUnitRepository.existsByIdInAndCreatedByInstitutionId(childIds, institutionId);
    }

    /**
     * Does the institution have spatial units?
     * @param institutionId the institution ID
     * @return True if they are children
     */
    @Cacheable("InstitutionHasRootChildrenSU")
    public boolean existsRootChildrenByInstitution(Long institutionId) {
        return spatialUnitRepository.existsRootByInstitution(institutionId, hierarchy.definitionIds());
    }

    @Cacheable("ParentHasRootChildrenSU")
    public boolean existsRootChildrenByParent(Long spatialUnitId) {
        return hierarchy.hasChild(spatialUnitId);
    }

    /**
     * Find the next place created by a specific institution after the given one.
     * If there is no next, returns the oldest one (wraps around).
     *
     * @param institution The institution to find place for
     * @param current The current place to find the next one from
     * @return The next SpatialUnitDTO, or the oldest one if there is no next
     */
    public SpatialUnitDTO findNextByInstitution(InstitutionDTO institution, SpatialUnitDTO current) {
        return spatialUnitRepository
                .findNext(institution.getId(), current.getCreationTime(), current.getId())
                .map(spatialUnitMapper::convert)
                .orElseGet(() -> spatialUnitRepository
                        .findFirstByCreatedByInstitutionIdOrderByCreationTimeAsc(institution.getId())
                        .map(spatialUnitMapper::convert)
                        .orElseThrow(() -> new ActionUnitNotFoundException("No ActionUnit found for institution " + institution.getId()))
                );
    }

    /**
     * Find the previous spatial unit created by a specific institution before the given one.
     * If there is no previous, returns the most recent one (wraps around).
     *
     * @param institution The institution to find spatial unit for
     * @param current The current spatial unit to find the previous one from
     * @return The previous SpatialUnitDTO, or the most recent one if there is no previous
     */
    public SpatialUnitDTO findPreviousByInstitution(InstitutionDTO institution, SpatialUnitDTO current) {
        return spatialUnitRepository
                .findPrevious(institution.getId(), current.getCreationTime(), current.getId())
                .map(spatialUnitMapper::convert)
                .orElseGet(() -> spatialUnitRepository
                        .findFirstByCreatedByInstitutionIdOrderByCreationTimeDesc(institution.getId())
                        .map(spatialUnitMapper::convert)
                        .orElseThrow(() -> new ActionUnitNotFoundException("No ActionUnit found for institution " + institution.getId()))
                );
    }

    /**
     * Cycle the status of a spatial unit: INCOMPLETE -> COMPLETE -> VALIDATED -> INCOMPLETE.
     *
     * @param id The id of the SpatialUnit to update
     * @return The updated SpatialUnitDTO
     */
    public SpatialUnitDTO toggleValidated(Long id) {
        SpatialUnit unit = spatialUnitRepository.findById(id)
                .orElseThrow(() -> new ActionUnitNotFoundException("SpatialUnit not found with id: " + id));

        unit.setValidationStatus(unit.getValidationStatus().nextInCycle());

        return spatialUnitMapper.convert(spatialUnitRepository.save(unit));
    }



    /**
     * Recherche les 3 meilleures unités spatiales en base par similarité de nom.
     */
    public List<PlaceSuggestionDTO> findTop3ByInstitutionIdBySimilarity(Long institutionId, String query) {
        if (query == null || query.isBlank()) {
            return Collections.emptyList();
        }

        return spatialUnitRepository.findTop3ByInstitutionIdBySimilarity(institutionId, query)
                .stream()
                .map(this::mapToSuggestion)
                .toList();
    }

    /**
     * The place of the institution a suggestion already stands for: the one with the same INSEE code and category,
     * else the one with the same name (names are unique per institution).
     */
    public Optional<SpatialUnitDTO> findExistingForSuggestion(Long institutionId, String name, String inseeCode, Long typeId) {
        boolean coded = inseeCode != null && !inseeCode.isBlank();
        if (coded && typeId != null) {
            Optional<SpatialUnit> byCode = spatialUnitRepository
                    .findFirstByInseeCodeAndTypeIdAndCreatedByInstitutionId(inseeCode, typeId, institutionId);
            if (byCode.isPresent()) {
                return byCode.map(spatialUnitMapper::convert);
            }
        }
        if (coded || typeId == null) {
            // A code that finds nothing is a place that does not exist yet: names are not unique (homonymous
            // communes), they never stand for a code.
            return Optional.empty();
        }
        return spatialUnitRepository.findByNameTypeAndInstitution(name, typeId, institutionId).stream().findFirst()
                .map(spatialUnitMapper::convert);
    }

    /**
     * The commune of each of the given places (parcels and addresses), for those that have one.
     *
     * @param placeIds the places
     * @return the communes by place id
     */
    @Transactional(readOnly = true)
    public Map<Long, SpatialUnitSummaryDTO> communesOf(Collection<Long> placeIds) {
        if (placeIds == null || placeIds.isEmpty()) return Map.of();
        Map<Long, Long> communeIds = hierarchy.communeIdsOf(placeIds);
        if (communeIds.isEmpty()) return Map.of();
        Map<Long, SpatialUnitSummaryDTO> communes = new HashMap<>();
        spatialUnitRepository.findAllById(new HashSet<>(communeIds.values()))
                .forEach(c -> communes.put(c.getId(), spatialUnitSummaryMapper.convert(c)));
        Map<Long, SpatialUnitSummaryDTO> out = new HashMap<>();
        communeIds.forEach((place, commune) -> {
            SpatialUnitSummaryDTO summary = communes.get(commune);
            if (summary != null) out.put(place, summary);
        });
        return out;
    }

    /**
     * Makes {@code communeId} the commune of the place (parcel or address), or removes it when null: the commune is
     * the place's parent on the commune hierarchy. Needs a user in the execution context. The commune's name and INSEE
     * code are also kept on the place (a parcel's always, an address's when it has none), which is what the exports and
     * the searches by INSEE code read.
     *
     * @throws IllegalArgumentException when the commune is not a commune, or is in another institution
     */
    @Transactional
    @CacheEvict({"InstitutionHasRootChildrenSU", "ParentHasRootChildrenSU"})
    public void setCommune(long placeId, Long communeId) {
        SpatialUnit commune = null;
        if (communeId != null) {
            commune = spatialUnitRepository.findById(communeId)
                    .orElseThrow(() -> new IllegalArgumentException("Commune introuvable : " + communeId));
            if (commune.getType() == null || !SpatialUnit.SYSTEM_THESAURUS_COMMUNE.equals(commune.getType().getExternalId())) {
                throw new IllegalArgumentException("Le lieu " + communeId + " n'est pas une commune");
            }
        }
        hierarchy.setCommune(placeId, communeId);
        if (commune != null) {
            copyCommuneTo(placeId, commune);
        }
    }

    private void copyCommuneTo(long placeId, SpatialUnit commune) {
        spatialUnitRepository.findById(placeId).ifPresent(place -> {
            boolean parcel = place.getType() != null && SpatialUnit.SYSTEM_THESAURUS_PARCEL.equals(place.getType().getExternalId());
            if (parcel || isBlank(place.getAddressCity())) {
                place.setAddressCity(commune.getName());
            }
            if (!isBlank(commune.getInseeCode()) && (parcel || isBlank(place.getInseeCode()))) {
                place.setInseeCode(commune.getInseeCode());
            }
            spatialUnitRepository.save(place);
        });
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private PlaceSuggestionDTO mapToSuggestion(SpatialUnit entity) {
        PlaceSuggestionDTO dto = new PlaceSuggestionDTO();
        dto.setId(entity.getId());
        dto.setName(entity.getName());
        dto.setCode(entity.getInseeCode());
        if (entity.getType() != null) {
            dto.setType(conceptMapper.convert(entity.getType()));
        }
        dto.setSourceName("SIAMOIS");
        return dto;
    }

    public Page<SpatialUnitDTO> findAllByInstitutionAndByNameContainingAndByTypesAndByGlobalContaining(
            Long institutionId, String name, Long[] typeIds, String fullIdentifier, String global, String langCode, Pageable pageable) {
        Specification<SpatialUnit> specs = SpatialUnitSpec.belongsToInstitution(institutionId)
                .and(SpatialUnitSpec.nameContaining(name));
        return spatialUnitRepository.findAll(specs, pageable).map(spatialUnitMapper::convert);
    }

    public Page<SpatialUnitDTO> findAllByInstitutionAndByName(Long institutionId, String name, Pageable pageable) {
        Specification<SpatialUnit> specs = SpatialUnitSpec.belongsToInstitution(institutionId)
                .and(SpatialUnitSpec.nameContaining(name));
        return spatialUnitRepository.findAll(specs, pageable).map(spatialUnitMapper::convert);
    }

    public Page<SpatialUnitDTO> searchSpatialUnits(InstitutionDTO institutionDTO, FilterDTO filterDTO, Pageable pageable) {
        Specification<SpatialUnit> specs = prepareSpecs(institutionDTO, filterDTO);
        specs = applyCountSort(specs, pageable.getSort());
        Page<SpatialUnit> result = spatialUnitRepository.findAll(specs, stripCountSort(pageable));
        log.trace("Found {} SpatialUnits", result.getTotalElements());
        Page<SpatialUnitDTO> page = result.map(spatialUnitMapper::convert);
        hydrateRecordingUnitCountsForPage(page);
        return filterDTO.isRootOnly() ? TreePage.of(page, countMatches(institutionDTO, filterDTO)) : page;
    }

    /**
     * The entities that match, for the tree view: with a search or a filter, the match set already
     * computed to find the roots; without, every entity of the context.
     */
    private long countMatches(InstitutionDTO institutionDTO, FilterDTO filterDTO) {
        if (filterDTO.hasUserFilters() && filterDTO.getMatchIds() != null) {
            return filterDTO.getMatchIds().size();
        }
        filterDTO.setRootOnly(false);
        try {
            return countSearchResults(institutionDTO, filterDTO);
        } finally {
            filterDTO.setRootOnly(true);
        }
    }

    private void hydrateRecordingUnitCountsForPage(Page<SpatialUnitDTO> page) {
        List<Long> ids = page.getContent().stream()
                .map(SpatialUnitDTO::getId)
                .filter(Objects::nonNull)
                .toList();
        if (!ids.isEmpty()) {
            hydrateRecordingUnitCounts(page.getContent(), ids);
        }
    }

    /**
     * Composes a count-based ordering {@link Specification} when the requested sort targets a
     * synthetic (non-JPA-path) count key, e.g. {@link SpatialUnitSpec#ACTIONS_COUNT_SORT} or
     * {@link SpatialUnitSpec#RECORDING_UNIT_COUNT_SORT}.
     */
    private Specification<SpatialUnit> applyCountSort(Specification<SpatialUnit> specs, Sort sort) {
        for (Sort.Order order : sort) {
            if (SpatialUnitSpec.ACTIONS_COUNT_SORT.equals(order.getProperty())) {
                return specs.and(SpatialUnitSpec.orderByActionsCount(order.getDirection()));
            }
            if (SpatialUnitSpec.RECORDING_UNIT_COUNT_SORT.equals(order.getProperty())) {
                return specs.and(SpatialUnitSpec.orderByRecordingUnitCount(order.getDirection()));
            }
        }
        return specs;
    }

    /**
     * Strips synthetic count sort keys from the {@link Pageable} passed to the repository, since
     * they are not real JPA-mapped paths (the ordering is applied via {@link #applyCountSort} as a
     * {@link Specification} side effect instead).
     */
    private Pageable stripCountSort(Pageable pageable) {
        boolean hasCountSort = pageable.getSort().stream()
                .anyMatch(order -> SpatialUnitSpec.ACTIONS_COUNT_SORT.equals(order.getProperty())
                        || SpatialUnitSpec.RECORDING_UNIT_COUNT_SORT.equals(order.getProperty()));
        if (!hasCountSort) {
            return pageable;
        }
        return PageRequest.of(pageable.getPageNumber(), pageable.getPageSize());
    }

    public int countSearchResults(InstitutionDTO institutionDTO, FilterDTO filterDTO) {
        Specification<SpatialUnit> specs = prepareSpecs(institutionDTO, filterDTO);
        return Math.toIntExact(spatialUnitRepository.count(specs));
    }

    public Page<SpatialUnitDTO> searchSpatialUnitsInSpatialUnit(InstitutionDTO institutionDTO,
                                                                SpatialUnitDTO spatialUnitDTO,
                                                                FilterDTO filterDTO, Pageable pageable) {
        Specification<SpatialUnit> specs = prepareSpecs(institutionDTO, filterDTO);
        specs = specs.and(SpatialUnitSpec.spatialUnitInSpatialUnit(spatialUnitDTO.getId()));
        Page<SpatialUnit> result = spatialUnitRepository.findAll(specs, pageable);
        log.trace("Found {} SpatialUnits", result.getTotalElements());
        Page<SpatialUnitDTO> page = result.map(spatialUnitMapper::convert);
        hydrateRecordingUnitCountsForPage(page);
        return page;
    }

    /**
     * The children of a place in the tree view. With a search, only the children leading to a match
     * (the matches and their ancestors, as for the roots) — so a search keeps the whole path open
     * without listing the siblings that don't match. Without one, same as
     * {@link #searchSpatialUnitsInSpatialUnit}. {@code filterDTO}'s closure and match ids are set when
     * a search is active, for {@link #treeFlags}.
     */
    public Page<SpatialUnitDTO> searchChildrenTree(InstitutionDTO institutionDTO,
                                                   SpatialUnitDTO parent,
                                                   FilterDTO filterDTO, Pageable pageable) {
        Specification<SpatialUnit> specs = SpatialUnitSpec.belongsToInstitution(institutionDTO.getId())
                .and(SpatialUnitSpec.spatialUnitInSpatialUnit(parent.getId()))
                .and(filterDTO.getFieldQuery().orderingSpecificationFor());
        if (filterDTO.hasUserFilters()) {
            Collection<Long> closure = resolveAncestorClosure(institutionDTO, filterDTO);
            if (closure.isEmpty()) {
                specs = specs.and((root, q, cb) -> cb.disjunction());
            } else {
                specs = specs.and(SpatialUnitSpec.idIn(closure));
            }
        }
        specs = applyCountSort(specs, pageable.getSort());
        Page<SpatialUnit> result = spatialUnitRepository.findAll(specs, stripCountSort(pageable));
        Page<SpatialUnitDTO> page = result.map(spatialUnitMapper::convert);
        hydrateRecordingUnitCountsForPage(page);
        return page;
    }

    /**
     * What the tree needs of a page of rows: which of them have children to show (all their children,
     * or only those in the search's closure) and which actually matched the search.
     */
    public TreeFlags treeFlags(Collection<Long> pageIds, FilterDTO filterDTO) {
        if (pageIds.isEmpty()) {
            return new TreeFlags(Set.of(), null);
        }
        Collection<Long> closure = filterDTO.getAncestorClosure();
        List<Long> parents = parentsHavingChildren(pageIds, closure != null && filterDTO.hasUserFilters() ? closure : null);
        return new TreeFlags(new HashSet<>(parents), filterDTO.hasUserFilters() ? filterDTO.getMatchIds() : null);
    }

    /** Which of {@code pageIds} have children — only among {@code closure} when it is not null (a search narrowed the tree). */
    private List<Long> parentsHavingChildren(Collection<Long> pageIds, Collection<Long> closure) {
        if (closure == null) {
            return List.copyOf(hierarchy.parentsHavingChildren(pageIds, null));
        }
        return closure.isEmpty() ? List.of() : List.copyOf(hierarchy.parentsHavingChildren(pageIds, closure));
    }

    /**
     * The places below {@code parentId} (at any depth) that match: all of them without a search or a
     * filter, else those among the match set {@code filterDTO} holds.
     */
    public long countMatchesBelow(Long parentId, FilterDTO filterDTO) {
        if (!filterDTO.hasUserFilters()) {
            return hierarchy.countDescendants(parentId);
        }
        Set<Long> matchIds = filterDTO.getMatchIds();
        return matchIds == null || matchIds.isEmpty() ? 0L : hierarchy.countDescendantsAmong(parentId, matchIds);
    }

    /** {@code matchIds} is null when no search is active (every row then counts as a match). */
    public record TreeFlags(Set<Long> withChildren, Set<Long> matchIds) { }

    public int countSearchResultsInSpatialUnit(InstitutionDTO institutionDTO,
                                               SpatialUnitDTO spatialUnitDTO,
                                               FilterDTO filterDTO) {
        Specification<SpatialUnit> specs = prepareSpecs(institutionDTO, filterDTO);
        specs = specs.and(SpatialUnitSpec.spatialUnitInSpatialUnit(spatialUnitDTO.getId()));
        return Math.toIntExact(spatialUnitRepository.count(specs));
    }



    private Specification<SpatialUnit> prepareSpecs(InstitutionDTO institutionDTO, FilterDTO filterDTO) {
        Specification<SpatialUnit> base = SpatialUnitSpec.belongsToInstitution(institutionDTO.getId());

        // Tree-mode shortcut: only roots, possibly restricted to "ancestors of a match"
        if (filterDTO.isRootOnly()) {
            // Scope filters (e.g. "children of this spatial unit") are always part of the fixed
            // query context, even with no active user search — they must never be dropped in
            // root-mode, otherwise roots from other contexts leak into the tree.
            // The tree is ordered by the list's sort on a form field too, at every level.
            Specification<SpatialUnit> scoped = base.and(scopeFilterSpecs(filterDTO))
                    .and(filterDTO.getFieldQuery().orderingSpecificationFor());
            if (filterDTO.hasUserFilters()) {
                Collection<Long> closure = resolveAncestorClosure(institutionDTO, filterDTO);
                if (closure.isEmpty()) {
                    return scoped.and((root, q, cb) -> cb.disjunction()); // no match → empty
                }
                return scoped.and(SpatialUnitSpec.unitIsRoot()).and(SpatialUnitSpec.idIn(closure));
            }
            return scoped.and(SpatialUnitSpec.unitIsRoot());
        }

        return base.and(userFilterSpecs(filterDTO));
    }

    private Specification<SpatialUnit> userFilterSpecs(FilterDTO filterDTO) {
        // The list's per-field sort/filters (FieldQuery), then the named ones.
        Specification<SpatialUnit> specs = filterDTO.getFieldQuery().specificationFor();

        if (filterDTO.containsColumn(SpatialUnitSpec.NAME_FILTER)) {
            specs = specs.and(SpatialUnitSpec.nameContaining(filterDTO.valueOfAsString(SpatialUnitSpec.NAME_FILTER)));
        }

        if (filterDTO.containsColumn(SpatialUnitSpec.TYPE_FILTER)) {
            specs = specs.and(SpatialUnitSpec.typeIsIn(filterDTO.valueAsIdListOf(SpatialUnitSpec.TYPE_FILTER)));
        }

        if (filterDTO.containsColumn(SpatialUnitSpec.PARENT_FILTER)) {
            specs = specs.and(SpatialUnitSpec.isChildOf(filterDTO.valueAsIdListOf(SpatialUnitSpec.PARENT_FILTER)));
        }

        return specs;
    }

    private Specification<SpatialUnit> scopeFilterSpecs(FilterDTO filterDTO) {
        Specification<SpatialUnit> specs = Specification.where(null);
        Set<String> scopeKeys = filterDTO.getScopeFilterKeys();

        if (scopeKeys.contains(SpatialUnitSpec.NAME_FILTER) && filterDTO.containsColumn(SpatialUnitSpec.NAME_FILTER)) {
            specs = specs.and(SpatialUnitSpec.nameContaining(filterDTO.valueOfAsString(SpatialUnitSpec.NAME_FILTER)));
        }

        if (scopeKeys.contains(SpatialUnitSpec.TYPE_FILTER) && filterDTO.containsColumn(SpatialUnitSpec.TYPE_FILTER)) {
            specs = specs.and(SpatialUnitSpec.typeIsIn(filterDTO.valueAsIdListOf(SpatialUnitSpec.TYPE_FILTER)));
        }

        if (scopeKeys.contains(SpatialUnitSpec.PARENT_FILTER) && filterDTO.containsColumn(SpatialUnitSpec.PARENT_FILTER)) {
            specs = specs.and(SpatialUnitSpec.isChildOf(filterDTO.valueAsIdListOf(SpatialUnitSpec.PARENT_FILTER)));
        }

        return specs;
    }

    private Collection<Long> resolveAncestorClosure(InstitutionDTO institutionDTO, FilterDTO filterDTO) {
        if (filterDTO.getAncestorClosure() != null) {
            return filterDTO.getAncestorClosure();
        }
        Specification<SpatialUnit> matchSpecs = SpatialUnitSpec.belongsToInstitution(institutionDTO.getId())
                .and(userFilterSpecs(filterDTO));
        List<Long> matchIds = spatialUnitRepository.findAll(matchSpecs)
                .stream()
                .map(SpatialUnit::getId)
                .toList();
        Set<Long> closure = matchIds.isEmpty()
                ? Collections.emptySet()
                : new HashSet<>(hierarchy.ancestorClosure(matchIds));
        filterDTO.setAncestorClosure(closure);
        filterDTO.setMatchIds(new HashSet<>(matchIds));
        return closure;
    }

    public List<SpatialUnitDTO> findMatchingInInstitutionByName(InstitutionDTO institutionDTO, String query, int limit) {
        Specification<SpatialUnit> specs = SpatialUnitSpec.belongsToInstitution(institutionDTO.getId());
        specs = specs.and(SpatialUnitSpec.nameContaining(query));
        return ExactMatchFirst.findAll(spatialUnitRepository, specs, PageRequest.ofSize(limit), "name", query)
                .map(spatialUnitMapper::convert)
                .stream()
                .toList();
    }

    /**
     * Met à jour un lieu existant (champs null = inchangés).
     */
    @Transactional(rollbackFor = Exception.class)
    @CacheEvict({"InstitutionHasRootChildrenSU", "ParentHasRootChildrenSU"})
    public SpatialUnitDTO updatePlace(UserInfo info,
                                      long placeId,
                                      String newName,
                                      ConceptDTO newType,
                                      FullAddress newAddress) throws SpatialUnitAlreadyExistsException {
        return updatePlace(info, placeId, newName, newType, newAddress, null, false, null, false);
    }

    @CacheEvict({"InstitutionHasRootChildrenSU", "ParentHasRootChildrenSU"})
    public SpatialUnitDTO updatePlace(UserInfo info,
                                      long placeId,
                                      String newName,
                                      ConceptDTO newType,
                                      FullAddress newAddress,
                                      Integer newPlaceNumber,
                                      boolean updatePlaceNumber) throws SpatialUnitAlreadyExistsException {
        return updatePlace(info, placeId, newName, newType, newAddress, newPlaceNumber, updatePlaceNumber, null, false);
    }

    @CacheEvict({"InstitutionHasRootChildrenSU", "ParentHasRootChildrenSU"})
    public SpatialUnitDTO updatePlace(UserInfo info,
                                      long placeId,
                                      String newName,
                                      ConceptDTO newType,
                                      FullAddress newAddress,
                                      Integer newPlaceNumber,
                                      boolean updatePlaceNumber,
                                      GeometryDTO newGeom,
                                      boolean updateGeom) throws SpatialUnitAlreadyExistsException {
        SpatialUnitDTO dto = loadDtoById(placeId);

        if (newName != null) {
            dto.setName(newName.trim());
        }
        if (newType != null) {
            dto.setType(newType);
        }
        if (newAddress != null) {
            dto.setAddress(newAddress);
        }
        if (updatePlaceNumber) {
            dto.setPlaceNumber(newPlaceNumber);
        }
        if (updateGeom) {
            dto.setGeom(newGeom);
        }
        return persistSpatialUnitDto(dto);
    }

    /** Edits the plain details of a place that {@code updatePlace} has no parameter for (INSEE code, locality, SHOM map, comments). */
    @CacheEvict({"InstitutionHasRootChildrenSU", "ParentHasRootChildrenSU"})
    public SpatialUnitDTO updatePlaceDetails(long placeId, java.util.function.Consumer<SpatialUnitDTO> edits) {
        SpatialUnitDTO dto = loadDtoById(placeId);
        edits.accept(dto);
        return persistSpatialUnitDto(dto);
    }

    /**
     * Supprime un lieu s'il n'est référencé par aucune autre entité métier.
     */
    @Transactional
    @CacheEvict({"InstitutionHasRootChildrenSU", "ParentHasRootChildrenSU"})
    public void deleteIfUnused (long spatialUnitId) {
        deleteIfUnused(spatialUnitId, Set.of());
    }

    /**
     * Supprime un lieu supprimé en même temps que d'autres : ses liens hiérarchiques avec ceux-ci ne
     * bloquent pas et sont retirés avec lui ; toute autre référence bloque.
     *
     * @param spatialUnitId le lieu à supprimer
     * @param alongside     les lieux supprimés avec lui
     */
    @Transactional
    @CacheEvict({"InstitutionHasRootChildrenSU", "ParentHasRootChildrenSU"})
    public void deleteIfUnused(long spatialUnitId, Set<Long> alongside) {
        SpatialUnit spatialUnit = spatialUnitRepository.findById(spatialUnitId)
                .orElseThrow(() -> new SpatialUnitNotFoundException("SpatialUnit not found with ID: " + spatialUnitId));

        entityLinkGuard.requireNoLinks(EntityLinkGuard.Kind.SPATIAL_UNIT, spatialUnitId, "le lieu", alongside);

        spatialUnitRepository.deleteById(spatialUnitId);
    }
}
