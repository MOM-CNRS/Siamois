package fr.siamois.ui.api.openapi.v1.service;

import fr.siamois.domain.models.UserInfo;
import fr.siamois.utils.context.ExecutionContextHolder;
import fr.siamois.domain.models.exceptions.spatialunit.SpatialUnitAlreadyExistsException;
import fr.siamois.domain.models.exceptions.spatialunit.SpatialUnitNotFoundException;
import fr.siamois.domain.models.form.customfield.CustomField;
import fr.siamois.domain.models.form.customfield.spatialunit.CustomFieldSelectOneAddress;
import fr.siamois.domain.models.permissions.PermissionConstants;
import fr.siamois.domain.models.spatialunit.SpatialUnit;
import fr.siamois.domain.models.vocabulary.Concept;
import fr.siamois.domain.services.InstitutionService;
import fr.siamois.domain.services.LangService;
import fr.siamois.domain.services.document.DocumentLinkKind;
import fr.siamois.domain.services.document.DocumentService;
import fr.siamois.domain.services.permissions.ProfilePermissionService;
import fr.siamois.domain.services.spatialunit.SpatialUnitService;
import fr.siamois.domain.services.vocabulary.ConceptService;
import fr.siamois.dto.FieldQuery;
import fr.siamois.dto.FilterDTO;
import fr.siamois.dto.TreePage;
import fr.siamois.dto.entity.InstitutionDTO;
import fr.siamois.dto.entity.SpatialUnitDTO;
import fr.siamois.dto.entity.SpatialUnitSummaryDTO;
import fr.siamois.dto.entity.vocabulary.ConceptDTO;
import fr.siamois.infrastructure.database.repositories.specs.SpatialUnitSpec;
import fr.siamois.mapper.ConceptMapper;
import fr.siamois.ui.api.openapi.v1.mapper.geom.GeometryInput;
import fr.siamois.ui.api.openapi.v1.generic.response.ListMeta;
import fr.siamois.ui.api.openapi.v1.mapper.PlaceOpenApiMapper;
import fr.siamois.ui.api.openapi.v1.mapper.geom.GeometryText;
import fr.siamois.ui.api.openapi.v1.mapper.geom.InvalidGeometryTextException;
import fr.siamois.ui.api.openapi.v1.generic.response.geom.GeometryDTO;
import fr.siamois.ui.api.openapi.v1.request.list.ListWindow;
import fr.siamois.ui.api.openapi.v1.request.list.TreeRequest;
import fr.siamois.ui.api.openapi.v1.request.place.PlaceCreateRequest;
import fr.siamois.ui.api.openapi.v1.request.place.PlacePatchRequest;
import fr.siamois.ui.api.openapi.v1.request.project.ProjectListFilter;
import fr.siamois.ui.api.openapi.v1.resource.form.FieldResource;
import fr.siamois.ui.api.openapi.v1.resource.form.FormResource;
import fr.siamois.ui.api.openapi.v1.resource.form.ResourceRef;
import fr.siamois.ui.api.openapi.v1.resource.place.PlaceResource;
import fr.siamois.ui.api.openapi.v1.resource.place.PlaceResourceCounts;
import fr.siamois.ui.api.openapi.v1.resource.project.ProjectResourcePermissions;
import fr.siamois.ui.api.openapi.v1.resource.sibling.SiblingsResource;
import fr.siamois.ui.api.openapi.v1.response.place.PlaceCreatedResponse;
import fr.siamois.ui.api.openapi.v1.response.spatialunit.PlaceListResponse;
import fr.siamois.ui.form.dto.FormUiDtoLayoutJson;
import fr.siamois.ui.form.fieldsource.FieldSource;
import fr.siamois.ui.form.fieldsource.PanelFieldSource;
import fr.siamois.domain.services.vocabulary.FieldTextService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.*;

@Service
@RequiredArgsConstructor
public class PlaceOpenApiService {

    private static final int MAX_DUPLICATE_NAME_ATTEMPTS = 5;

    private final ProjectApiService projectApiService;
    private final InstitutionService institutionService;
    private final SpatialUnitService spatialUnitService;
    private final ConceptService conceptService;
    private final ConceptMapper conceptMapper;
    private final ProfilePermissionService profilePermissionService;
    private final PlaceOpenApiMapper placeOpenApiMapper;
    private final LangService langService;
    private final FieldTextService fieldTextService;
    private final ResourceBookmarkService resourceBookmarkService;
    private final EntitySiblingsService entitySiblingsService;
    private final ValidationOpenApiService validationOpenApiService;
    private final DocumentService documentService;

    /**
     * {@code GET /api/v1/places?organizationId=…} — the React counterpart of JSF's
     * SpatialUnitListPanel. Places have no project, so unlike the other organization-wide lists
     * there is no per-project visibility rule and {@code _permissions} is one boolean for the page
     * ({@code ORGANIZATION_MANAGE_PLACES}, same as {@code SpatialUnitPanel#canUserEditUnit}).
     */
    @Transactional(readOnly = true)
    public PlaceListResponse listByOrganization(ProjectApiCaller caller,
                                              Long organizationId,
                                              int offset,
                                              int limit,
                                              String sortParam,
                                              String search,
                                              String lang) {
        return listByOrganizationInternal(caller, organizationId, new ListWindow(offset, limit, sortParam, search), lang,
                FieldQuery.NONE, null, TreeRequest.OFF);
    }

    /**
     * {@code tree}: the tree view of the list — the roots (places with no parent), or, with a search or a
     * filter, the roots leading to a match, each flagged {@code hasChildren}/{@code match}. The children are
     * fetched one parent at a time ({@link #listChildren} with a tree).
     */
    @Transactional(readOnly = true)
    public PlaceListResponse listByOrganization(ProjectApiCaller caller, Long organizationId, ListWindow window,
                                                String lang, FieldQuery fieldQuery, String fieldsParam, TreeRequest tree) {
        return listByOrganizationInternal(caller, organizationId, window, lang, fieldQuery, fieldsParam, tree);
    }

    private PlaceListResponse listByOrganizationInternal(ProjectApiCaller caller, Long organizationId, ListWindow window,
                                                         String lang, FieldQuery fieldQuery, String fieldsParam,
                                                         TreeRequest tree) {
        InstitutionDTO institution = requireListOrganization(caller, organizationId);
        FilterDTO filter = placeFilter(fieldQuery, window.search());
        filter.setRootOnly(tree.enabled());
        Page<SpatialUnitDTO> page = searchPlaces(institution, window, fieldQuery, filter);

        return toListResponse(caller, institution, page, lang, window, fieldsParam, tree.enabled() ? filter : null);
    }

    /**
     * The organization an organization-wide place list is asked for, checked in the caller's scope.
     *
     * @param caller         the authenticated caller
     * @param organizationId the {@code organizationId} parameter
     * @return the organization
     * @throws ResponseStatusException 400 when absent, 403 when out of scope, 404 when unknown
     */
    public InstitutionDTO requireListOrganization(ProjectApiCaller caller, Long organizationId) {
        if (organizationId == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "organizationId est obligatoire");
        }
        projectApiService.assertOrganizationInCallerScope(organizationId, caller.accessibleInstitutionIds());

        InstitutionDTO institution = institutionService.findById(organizationId);
        if (institution == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Organisation introuvable");
        }
        return institution;
    }

    /**
     * One page of an organization's flat place list, as rows — the very query of {@link #listByOrganization}
     * (search, sort and field filters), for the map view to walk.
     *
     * @param institution the organization, already checked ({@link #requireListOrganization})
     * @param window      the page, sort and search
     * @param fieldQuery  the field filters and sort
     * @return the page of places
     */
    @Transactional(readOnly = true)
    public Page<SpatialUnitDTO> pagePlaces(InstitutionDTO institution, ListWindow window, FieldQuery fieldQuery) {
        return searchPlaces(institution, window, fieldQuery, placeFilter(fieldQuery, window.search()));
    }

    private Page<SpatialUnitDTO> searchPlaces(InstitutionDTO institution, ListWindow window, FieldQuery fieldQuery,
                                              FilterDTO filter) {
        Sort sort = ProjectApiService.sortOr(fieldQuery, window.sort(), ProjectApiService::parsePlaceSort);
        return spatialUnitService.searchSpatialUnits(institution, filter, pageRequest(window, sort));
    }

    /**
     * Child places of an accessible place ({@code GET /places/{id}/children}, the place fiche's "Lieux" tab)
     * — same contract and row enrichment as {@link #listByOrganization}. Direct children, or with a tree
     * the tree view: with a search, only the children leading to a match; for the
     * tree of everything below a place (its "Lieux" tab), {@code tree.withMatchCount()} also counts the places
     * below it that match in {@code meta.matchCount}.
     */
    @Transactional(readOnly = true)
    public PlaceListResponse listChildren(ProjectApiCaller caller, long placeId, ListWindow window, String lang,
                                          FieldQuery fieldQuery, String fieldsParam, TreeRequest tree) {
        return listChildrenInternal(caller, placeId, window, lang, fieldQuery, fieldsParam, tree);
    }

    private PlaceListResponse listChildrenInternal(ProjectApiCaller caller, long placeId, ListWindow window, String lang,
                                                   FieldQuery fieldQuery, String fieldsParam, TreeRequest tree) {
        SpatialUnitDTO parent = requireAccessiblePlace(caller, placeId);
        InstitutionDTO institution = parent.getCreatedByInstitution();
        Sort sort = ProjectApiService.sortOr(fieldQuery, window.sort(), ProjectApiService::parsePlaceSort);
        FilterDTO filter = placeFilter(fieldQuery, window.search());
        PageRequest pageable = pageRequest(window, sort);
        Page<SpatialUnitDTO> page = tree.enabled()
                ? spatialUnitService.searchChildrenTree(institution, parent, filter, pageable)
                : spatialUnitService.searchSpatialUnitsInSpatialUnit(institution, parent, filter, pageable);
        if (tree.enabled() && tree.withMatchCount()) {
            page = TreePage.of(page, spatialUnitService.countMatchesBelow(parent.getId(), filter));
        }
        return toListResponse(caller, institution, page, lang, window, fieldsParam, tree.enabled() ? filter : null);
    }

    /** The places' search (on the name) and the list's sort and filters on form fields, as a filter. */
    private static FilterDTO placeFilter(FieldQuery fieldQuery, String search) {
        FilterDTO filter = new FilterDTO();
        filter.setFieldQuery(fieldQuery);
        if (search != null && !search.isBlank()) {
            filter.add(SpatialUnitSpec.NAME_FILTER, search, FilterDTO.FilterType.CONTAINS);
        }
        return filter;
    }

    private static PageRequest pageRequest(ListWindow window, Sort sort) {
        return PageRequest.of(window.limit() > 0 ? window.offset() / window.limit() : 0, window.limit(), sort);
    }

    /** The access check every place-scoped endpoint starts with (404 / 403 when out of scope). */
    public SpatialUnitDTO requireAccessible(ProjectApiCaller caller, long placeId) {
        return requireAccessiblePlace(caller, placeId);
    }

    private PlaceListResponse toListResponse(ProjectApiCaller caller, InstitutionDTO institution,
                                             Page<SpatialUnitDTO> page, String lang, ListWindow window,
                                             String fieldsParam, FilterDTO treeFilter) {
        Set<String> requested = requestedFieldIds(fieldsParam);
        SpatialUnitService.TreeFlags flags = treeFilter == null ? null : spatialUnitService.treeFlags(
                page.getContent().stream().map(SpatialUnitDTO::getId).filter(java.util.Objects::nonNull).toList(), treeFilter);
        // The commune is read for the page at once, and only when a column asks for it.
        Map<Long, SpatialUnitSummaryDTO> communes = requested != null
                && requested.contains(String.valueOf(SpatialUnit.COMMUNE_FIELD.getId()))
                ? spatialUnitService.communesOf(page.getContent().stream().map(SpatialUnitDTO::getId)
                        .filter(java.util.Objects::nonNull).toList())
                : Map.of();
        UserInfo userInfo = new UserInfo(institution, caller.person(), lang);
        ProjectResourcePermissions permissions = ProjectResourcePermissions.of(
                profilePermissionService.hasOrganizationPermission(userInfo, PermissionConstants.ORGANIZATION_MANAGE_PLACES))
                .withValidate(profilePermissionService.hasPlaceValidatePermission(userInfo))
                // A place belongs to no project: it is deleted with the right that manages the places.
                .withDelete(profilePermissionService.hasOrganizationPermission(userInfo, PermissionConstants.ORGANIZATION_MANAGE_PLACES));

        var resources = page.getContent().stream()
                .map(dto -> {
                    PlaceResource resource = placeOpenApiMapper.toResource(dto, lang);
                    resource.setPermissions(permissions);
                    if (flags != null) {
                        resource.setHasChildren(flags.withChildren().contains(dto.getId()));
                        resource.setMatch(flags.matchIds() == null || flags.matchIds().contains(dto.getId()));
                    }
                    if (dto.getId() != null) {
                        resource.setResourceUri("/spatial-unit/" + dto.getId());
                    }
                    if (requested != null) {
                        // Only the columns asked for, as on every other list's `fields=`.
                        Map<String, Object> answers = new LinkedHashMap<>(buildPlaceAnswers(dto, resource.getType()));
                        putCommune(answers, communes.get(dto.getId()));
                        answers.keySet().retainAll(requested);
                        resource.setAnswers(answers);
                    }
                    return resource;
                })
                .toList();

        resourceBookmarkService.markBookmarked(caller.person(), institution, resources, lang);
        ListMeta meta = ListMeta.of(page, window.limit(), window.offset());
        return new PlaceListResponse(resources, meta);
    }

    /**
     * Détail d'un lieu ({@code GET /api/v1/places/{id}}), pour la fiche React du lot "Lieux" —
     * jusqu'ici cet endpoint était un stub 501 (rien d'autre ne l'appelait ; la liste/le formulaire
     * de création passent par {@link #listByOrganization}/{@link #createPlace}, qui n'en ont pas
     * besoin). {@code SpatialUnit} n'a pas de catalogue de types configurable (absent de
     * {@code ConfigurableTable}) : pas de {@code GET .../place-types} séparé — le layout et le
     * catalogue de champs de {@link SpatialUnit#DETAILS_FORM} (statique, jamais résolu par type)
     * sont attachés directement à cette réponse.
     *
     * <p>{@code answers} ne couvre pas le champ adresse ({@code CustomFieldSelectOneAddress}) :
     * {@code FullAddress} est un objet composite sans équivalent {@link ResourceRef} simple, et
     * rien ne l'édite encore côté React (la fiche saute ce champ — voir PlaceFicheTab.tsx). Un
     * gap connu, pas un oubli.</p>
     */
    @Transactional(readOnly = true)
    public PlaceResource getPlaceById(ProjectApiCaller caller, long placeId, String lang) {
        SpatialUnitDTO dto = requireAccessiblePlace(caller, placeId);
        PlaceResource resource = placeOpenApiMapper.toResource(dto, lang);

        Locale locale = langService.localeForApiLang(lang);
        FieldSource fieldSource = new PanelFieldSource(SpatialUnit.DETAILS_FORM);
        resource.setFormBundle(new FormResource(FormUiDtoLayoutJson.serialize(
                SpatialUnit.detailsFormFor(typeExternalIdOf(dto)).getLayout())));
        resource.setFields(buildPlaceFieldsMetadataOnly(fieldSource, locale));
        // resource.getType() is already the resolved concept ref (placeOpenApiMapper.toResource
        // above) — reused here rather than re-resolving the same label a second time.
        Map<String, Object> answers = buildPlaceAnswers(dto, resource.getType());
        putCommune(answers, spatialUnitService.communesOf(List.of(placeId)).get(placeId));
        resource.setAnswers(answers);

        InstitutionDTO institution = dto.getCreatedByInstitution();
        UserInfo userInfo = new UserInfo(institution, caller.person(), lang);
        boolean canEdit = profilePermissionService.hasOrganizationPermission(userInfo, PermissionConstants.ORGANIZATION_MANAGE_PLACES);
        resource.setPermissions(ProjectResourcePermissions.of(canEdit)
                .withValidate(profilePermissionService.hasPlaceValidatePermission(userInfo))
                .withDelete(canEdit));
        if (dto.getId() != null) {
            resource.setResourceUri("/spatial-unit/" + dto.getId());
        }
        resourceBookmarkService.markBookmarked(caller.person(), institution, resource, lang);
        // Detail only: the fiche's tab badges, counted with the very queries the tabs themselves
        // page with (GET /places/{id}/children and /projects) so a badge never disagrees with its tab.
        long children = spatialUnitService.countSearchResultsInSpatialUnit(institution, dto, new FilterDTO());
        long projects = projectApiService.pageAccessibleProjects(caller, institution.getId(), null, 0, 1, null,
                ProjectListFilter.EMPTY.withSpatialContext(dto.getId())).getTotalElements();
        resource.setCount(new PlaceResourceCounts(children, projects, null,
                documentService.countLinkedTo(DocumentLinkKind.PLACE, dto.getId())));
        return resource;
    }

    /** External id, in the system thesaurus, of the place's type; null when it has none or is from another thesaurus. */
    static String typeExternalIdOf(SpatialUnitDTO dto) {
        if (dto.getType() == null || dto.getType().getVocabulary() == null
                || !SpatialUnit.SPATIAL_UNIT_TYPE_CONCEPT.getVocabulary().getExternalVocabularyId()
                .equals(dto.getType().getVocabulary().getExternalVocabularyId())) {
            return null;
        }
        return dto.getType().getExternalId();
    }

    /**
     * Valeurs brutes des champs système de {@link SpatialUnit#DETAILS_FORM}, indexées par id de
     * champ — même convention que {@code PhaseResource}/{@code ContainerResource}.answers (aucune
     * ligne {@code CustomFieldAnswer} pour un lieu). Le champ adresse est délibérément absent (voir
     * {@link #getPlaceById}'s own javadoc).
     */
    private Map<String, Object> buildPlaceAnswers(SpatialUnitDTO dto,
                                                   fr.siamois.ui.api.openapi.v1.resource.concept.ResolvedConceptResource resolvedType) {
        Map<String, Object> answers = new LinkedHashMap<>();
        answers.put(String.valueOf(SpatialUnit.NAME_FIELD.getId()), dto.getName());
        answers.put(String.valueOf(SpatialUnit.PLACE_NUMBER_FIELD.getId()), dto.getPlaceNumber());
        answers.put(String.valueOf(SpatialUnit.INSEE_CODE_FIELD.getId()), dto.getInseeCode());
        answers.put(String.valueOf(SpatialUnit.LOCALITY_NAME_FIELD.getId()), dto.getLocalityName());
        answers.put(String.valueOf(SpatialUnit.SHOM_MAP_NUMBER_FIELD.getId()), dto.getShomMapNumber());
        answers.put(String.valueOf(SpatialUnit.ADDRESS_STREET_FIELD.getId()), dto.getAddressStreet());
        answers.put(String.valueOf(SpatialUnit.ADDRESS_POSTCODE_FIELD.getId()), dto.getAddressPostcode());
        answers.put(String.valueOf(SpatialUnit.ADDRESS_CITY_FIELD.getId()), dto.getAddressCity());
        answers.put(String.valueOf(SpatialUnit.PARCEL_SECTION_FIELD.getId()), dto.getParcelSection());
        answers.put(String.valueOf(SpatialUnit.PARCEL_NUMBER_FIELD.getId()), dto.getParcelNumber());
        answers.put(String.valueOf(SpatialUnit.COMMENTS_FIELD.getId()), dto.getComments());
        answers.put(String.valueOf(SpatialUnit.GEOM_FIELD.getId()), GeometryText.of(dto.getGeom()));
        if (dto.getType() != null && resolvedType != null) {
            answers.put(String.valueOf(SpatialUnit.SPATIAL_UNIT_TYPE_FIELD.getId()),
                    new ResourceRef(resolvedType.getId(), "concepts", resolvedType.getResolvedLabel()));
        }
        return answers;
    }

    /** The commune of the place, as a reference to it (null when it has none), under the commune field. */
    private static void putCommune(Map<String, Object> answers, SpatialUnitSummaryDTO commune) {
        answers.put(String.valueOf(SpatialUnit.COMMUNE_FIELD.getId()),
                commune == null ? null : new ResourceRef(String.valueOf(commune.getId()), "places", commune.getName()));
    }

    /**
     * The place details form's fields a list can show as a column: all of them but the address, a
     * composite with no list value (the fiche skips it too, see {@link #getPlaceById}).
     */
    public static List<CustomField> listableFields() {
        return new PanelFieldSource(SpatialUnit.DETAILS_FORM).getAllFields().stream()
                .filter(field -> field != null && field.getId() != null && !(field instanceof CustomFieldSelectOneAddress))
                .toList();
    }

    /**
     * The field ids a {@code fields=} parameter asks for: {@code null} when it is absent (no
     * projection), every listable field for {@code all}, else the listed ids that exist (unknown
     * ones are ignored, like the other lists).
     */
    static Set<String> requestedFieldIds(String fieldsParam) {
        if (fieldsParam == null || fieldsParam.isBlank()) return null;
        Set<String> known = listableFields().stream()
                .map(field -> String.valueOf(field.getId()))
                .collect(java.util.stream.Collectors.toCollection(LinkedHashSet::new));
        String value = fieldsParam.trim();
        if ("all".equalsIgnoreCase(value)) return known;
        Set<String> requested = new LinkedHashSet<>();
        for (String raw : value.split(",")) {
            String id = raw.trim();
            if (known.contains(id)) requested.add(id);
        }
        return requested;
    }

    private Map<String, FieldResource> buildPlaceFieldsMetadataOnly(FieldSource fieldSource, Locale locale) {
        Map<String, FieldResource> fields = new LinkedHashMap<>();
        for (CustomField field : fieldSource.getAllFields()) {
            if (field == null || field.getId() == null) continue;
            fields.put(String.valueOf(field.getId()), toPlaceFieldResource(field, locale));
        }
        return fields;
    }

    private FieldResource toPlaceFieldResource(CustomField field, Locale locale) {
        FieldTextService.FieldTexts texts = fieldTextService.resolve(field, locale.getLanguage(),
                langService.resolveMessage(field.getLabel(), locale),
                langService.resolveMessage(field.getHint(), locale));
        return FieldAnswerWireService.fieldResourceOf(field, texts.label(), texts.definition());
    }

    @Transactional
    public PlaceCreatedResponse.PlaceCreatedItem createPlace(ProjectApiCaller caller,
                                                             PlaceCreateRequest request,
                                                             String lang) {
        if (request == null || request.getOrganizationId() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "organizationId est obligatoire");
        }
        projectApiService.assertOrganizationInCallerScope(
                request.getOrganizationId(), caller.accessibleInstitutionIds());

        InstitutionDTO institution = institutionService.findById(request.getOrganizationId());
        if (institution == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Organisation introuvable");
        }

        UserInfo userInfo = new UserInfo(institution, caller.person(), lang);
        if (!profilePermissionService.hasOrganizationPermission(userInfo, PermissionConstants.ORGANIZATION_MANAGE_PLACES)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Création de lieu non autorisée");
        }

        String name = request.getName() == null ? "" : request.getName().trim();
        if (name.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "name est obligatoire");
        }
        if (request.getTypeConceptId() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "typeConceptId est obligatoire");
        }

        Concept typeConcept = conceptService.findById(request.getTypeConceptId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Type de lieu introuvable"));
        ConceptDTO category = conceptMapper.convert(typeConcept);

        SpatialUnitDTO toSave = new SpatialUnitDTO();
        toSave.setName(name);
        toSave.setType(category);
        toSave.setPlaceNumber(request.getPlaceNumber());
        toSave.setGeom(GeometryInput.requireMultiPolygon(request.getGeom()));
        if (request.getAddress() != null) {
            toSave.setAddress(request.getAddress());
        }
        // JSF's "nouvel enfant / nouveau parent" row actions: SpatialUnitService.save links them.
        if (request.getParentPlaceId() != null) {
            toSave.setParents(new HashSet<>(Set.of(requireLinkablePlace(caller, request.getParentPlaceId(), institution))));
        }
        if (request.getChildPlaceId() != null) {
            toSave.setChildren(new HashSet<>(Set.of(requireLinkablePlace(caller, request.getChildPlaceId(), institution))));
        }

        try {
            SpatialUnitDTO saved = spatialUnitService.save(userInfo, toSave);
            return new PlaceCreatedResponse.PlaceCreatedItem(
                    saved.getId(), saved.getName(), saved.getInseeCode(), saved.getPlaceNumber());
        } catch (SpatialUnitAlreadyExistsException e) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, e.getMessage(), e);
        }
    }

    @Transactional
    public PlaceCreatedResponse.PlaceCreatedItem updatePlace(ProjectApiCaller caller,
                                                             long placeId,
                                                             PlacePatchRequest patchRequest,
                                                             String lang) {
        final PlacePatchRequest patch = patchRequest == null ? new PlacePatchRequest() : patchRequest;
        SpatialUnitDTO dto = requireAccessiblePlace(caller, placeId);
        InstitutionDTO institution = dto.getCreatedByInstitution();
        UserInfo userInfo = new UserInfo(institution, caller.person(), lang);
        boolean geomChange = patch.isGeomPresent() || patch.isGeomWktPresent();
        boolean fieldsChange = patch.getName() != null || patch.getTypeConceptId() != null || patch.getAddress() != null
                || patch.isPlaceNumberPresent() || geomChange || patch.isTextDetailsPresent() || patch.isCommuneIdPresent();
        boolean statusChange = ValidationOpenApiService.changes(dto.getValidationStatus(), patch.getValidationStatus());
        // A validator may change the status alone without the edit right; anything else needs it.
        if (fieldsChange || !statusChange) {
            requirePlaceWritePermission(caller, dto, lang, "Modification de lieu non autorisée");
        }
        validationOpenApiService.requireAllowed(dto.getValidationStatus(), patch.getValidationStatus(),
                profilePermissionService.hasOrganizationPermission(userInfo, PermissionConstants.ORGANIZATION_MANAGE_PLACES),
                profilePermissionService.hasPlaceValidatePermission(userInfo));
        if (!fieldsChange && statusChange) {
            validationOpenApiService.apply(SpatialUnit.class, placeId, patch.getValidationStatus(), caller.person());
            return new PlaceCreatedResponse.PlaceCreatedItem(dto.getId(), dto.getName(), dto.getInseeCode(), dto.getPlaceNumber());
        }

        ConceptDTO category = null;
        if (patch.getTypeConceptId() != null) {
            Concept typeConcept = conceptService.findById(patch.getTypeConceptId())
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Type de lieu introuvable"));
            category = conceptMapper.convert(typeConcept);
        }

        if (patch.getName() != null && patch.getName().trim().isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "name ne peut pas être vide");
        }

        GeometryDTO newGeom = GeometryInput.requireMultiPolygon(
                patch.isGeomPresent() ? patch.getGeom() : geometryOfText(patch.getGeomWkt(), dto.getGeom()));
        try {
            SpatialUnitDTO saved = (patch.isPlaceNumberPresent() || geomChange)
                    ? spatialUnitService.updatePlace(userInfo, placeId, patch.getName(), category, patch.getAddress(),
                            patch.getPlaceNumber(), patch.isPlaceNumberPresent(),
                            newGeom, geomChange)
                    : spatialUnitService.updatePlace(userInfo, placeId, patch.getName(), category, patch.getAddress());
            if (patch.isTextDetailsPresent()) {
                saved = spatialUnitService.updatePlaceDetails(placeId, details -> applyTextDetails(details, patch));
            }
            if (patch.isCommuneIdPresent()) {
                setCommune(userInfo, placeId, patch.getCommuneId(), institution);
            }
            // After the save: it writes the entity's previous status back.
            validationOpenApiService.apply(SpatialUnit.class, placeId, patch.getValidationStatus(), caller.person());
            return new PlaceCreatedResponse.PlaceCreatedItem(
                    saved.getId(), saved.getName(), saved.getInseeCode(), saved.getPlaceNumber());
        } catch (SpatialUnitAlreadyExistsException e) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, e.getMessage(), e);
        }
    }

    /** Writes the commune of the place as the caller, who is the user the hierarchy checks its permissions for. */
    private void setCommune(UserInfo userInfo, long placeId, Long communeId, InstitutionDTO institution) {
        if (communeId != null) {
            SpatialUnitDTO commune = spatialUnitService.findById(communeId);
            if (commune.getCreatedByInstitution() == null
                    || !institution.getId().equals(commune.getCreatedByInstitution().getId())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "La commune doit appartenir à la même organisation");
            }
        }
        UserInfo previous = ExecutionContextHolder.get();
        ExecutionContextHolder.set(userInfo);
        try {
            spatialUnitService.setCommune(placeId, communeId);
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage(), e);
        } finally {
            ExecutionContextHolder.set(previous);
        }
    }

    /**
     * The geometry a place's {@code geomWkt} stands for: a WKT naming no SRID keeps the current geometry's,
     * a null or blank text clears it.
     */
    private static GeometryDTO geometryOfText(String text, GeometryDTO current) {
        try {
            return GeometryText.parse(text, current == null ? null : current.srid);
        } catch (InvalidGeometryTextException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage(), e);
        }
    }

    /**
     * Fails with 403 unless the caller may edit the place: the same right its PATCH requires. What a
     * bulk action checks before changing an element's relations.
     *
     * @param caller  the authenticated caller
     * @param placeId the place's id
     * @param lang    the request's language
     */
    @Transactional(readOnly = true)
    public void requireEditable(ProjectApiCaller caller, long placeId, String lang) {
        requirePlaceWritePermission(caller, requireAccessiblePlace(caller, placeId), lang, "Modification de lieu non autorisée");
    }

    /** Writes the plain text details the patch carries (an explicit null clears one). */
    private static void applyTextDetails(SpatialUnitDTO dto, PlacePatchRequest patch) {
        if (patch.isInseeCodePresent()) dto.setInseeCode(patch.getInseeCode());
        if (patch.isLocalityNamePresent()) dto.setLocalityName(patch.getLocalityName());
        if (patch.isAddressStreetPresent()) dto.setAddressStreet(patch.getAddressStreet());
        if (patch.isAddressPostcodePresent()) dto.setAddressPostcode(patch.getAddressPostcode());
        if (patch.isAddressCityPresent()) dto.setAddressCity(patch.getAddressCity());
        if (patch.isParcelSectionPresent()) dto.setParcelSection(patch.getParcelSection());
        if (patch.isParcelNumberPresent()) dto.setParcelNumber(patch.getParcelNumber());
        if (patch.isShomMapNumberPresent()) dto.setShomMapNumber(patch.getShomMapNumber());
        if (patch.isCommentsPresent()) dto.setComments(patch.getComments());
    }

    @Transactional
    public void deletePlace(ProjectApiCaller caller, long placeId, String lang) {
        deletePlace(caller, placeId, Set.of(), lang);
    }

    /**
     * Supprime un lieu supprimé en même temps que d'autres : ses liens avec ceux-ci ne bloquent pas.
     *
     * @param caller    l'appelant authentifié
     * @param placeId   le lieu à supprimer
     * @param alongside les lieux supprimés avec lui
     * @param lang      la langue de la requête
     */
    @Transactional
    public void deletePlace(ProjectApiCaller caller, long placeId, Set<Long> alongside, String lang) {
        SpatialUnitDTO dto = requireAccessiblePlace(caller, placeId);
        requirePlaceWritePermission(caller, dto, lang, "Suppression de lieu non autorisée");
        try {
            spatialUnitService.deleteIfUnused(placeId, alongside);
        } catch (IllegalStateException e) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, e.getMessage(), e);
        } catch (SpatialUnitNotFoundException e) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Lieu introuvable");
        }
    }

    private SpatialUnitDTO requireAccessiblePlace(ProjectApiCaller caller, long placeId) {
        SpatialUnitDTO dto;
        try {
            dto = spatialUnitService.findById(placeId);
        } catch (SpatialUnitNotFoundException e) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Lieu introuvable");
        }
        InstitutionDTO institution = dto.getCreatedByInstitution();
        if (institution == null || institution.getId() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Lieu sans organisation de rattachement");
        }
        projectApiService.assertOrganizationInCallerScope(institution.getId(), caller.accessibleInstitutionIds());
        return dto;
    }

    /** A place the new one may be linked to: accessible, and in the organization it is created in. */
    private SpatialUnitSummaryDTO requireLinkablePlace(ProjectApiCaller caller, long placeId, InstitutionDTO institution) {
        SpatialUnitDTO related = requireAccessiblePlace(caller, placeId);
        if (!institution.getId().equals(related.getCreatedByInstitution().getId())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Le lieu lié doit appartenir à la même organisation");
        }
        return new SpatialUnitSummaryDTO(related);
    }

    /**
     * Duplique un lieu ({@code POST /api/v1/places/{id}/duplicate}) — même copie que l'action de ligne
     * JSF ({@code SpatialUnitTableViewModel.duplicateRow}) : mêmes champs et mêmes parents, sans les
     * enfants, nommée « nom (n) » avec le premier n libre (5 essais).
     */
    @Transactional
    public PlaceCreatedResponse.PlaceCreatedItem duplicatePlace(ProjectApiCaller caller, long placeId, String lang) {
        SpatialUnitDTO source = requireAccessiblePlace(caller, placeId);
        requirePlaceWritePermission(caller, source, lang, "Duplication de lieu non autorisée");
        UserInfo userInfo = new UserInfo(source.getCreatedByInstitution(), caller.person(), lang);

        SpatialUnitDTO copy = new SpatialUnitDTO(source);
        copy.setId(null);
        // A copy is new: it comes first in the lists, which show the newest first.
        copy.setCreationTime(OffsetDateTime.now(ZoneId.systemDefault()));
        copy.setChildren(null);
        copy.setParents(source.getParents() == null ? null : new HashSet<>(source.getParents()));
        for (int i = 1; i <= MAX_DUPLICATE_NAME_ATTEMPTS; i++) {
            copy.setName(source.getName() + " (" + i + ")");
            try {
                SpatialUnitDTO saved = spatialUnitService.save(userInfo, copy);
                return new PlaceCreatedResponse.PlaceCreatedItem(
                        saved.getId(), saved.getName(), saved.getInseeCode(), saved.getPlaceNumber());
            } catch (SpatialUnitAlreadyExistsException e) {
                // name taken: try the next suffix
            }
        }
        throw new ResponseStatusException(HttpStatus.CONFLICT, "Aucun nom libre pour la copie de « " + source.getName() + " »");
    }

    private void requirePlaceWritePermission(ProjectApiCaller caller,
                                             SpatialUnitDTO dto,
                                             String lang,
                                             String forbiddenMessage) {
        InstitutionDTO institution = dto.getCreatedByInstitution();
        UserInfo userInfo = new UserInfo(institution, caller.person(), lang);
        if (!profilePermissionService.hasOrganizationPermission(userInfo, PermissionConstants.ORGANIZATION_MANAGE_PLACES)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, forbiddenMessage);
        }
    }

    /** Previous/next place in the same organization ({@code GET /api/v1/places/{id}/siblings}). */
    @Transactional(readOnly = true)
    public SiblingsResource findSiblings(ProjectApiCaller caller, long placeId) {
        SpatialUnitDTO dto = requireAccessiblePlace(caller, placeId);
        return entitySiblingsService.findSiblings(EntitySiblingsService.Kind.PLACE,
                dto.getCreatedByInstitution().getId(), dto.getId());
    }
}
