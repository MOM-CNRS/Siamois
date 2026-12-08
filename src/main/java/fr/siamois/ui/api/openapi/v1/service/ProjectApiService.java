package fr.siamois.ui.api.openapi.v1.service;

import fr.siamois.ui.api.openapi.v1.mapper.geom.GeometryInput;
import fr.siamois.ui.api.openapi.v1.request.list.SearchMode;
import fr.siamois.domain.models.UserInfo;
import fr.siamois.domain.models.actionunit.ActionUnit;
import fr.siamois.domain.models.auth.Person;
import fr.siamois.domain.models.document.Document;
import fr.siamois.domain.models.exceptions.actionunit.ActionUnitAlreadyExistsException;
import fr.siamois.domain.models.exceptions.actionunit.ActionUnitNotFoundException;
import fr.siamois.domain.models.exceptions.actionunit.FailedActionUnitSaveException;
import fr.siamois.domain.models.exceptions.actionunit.NullActionUnitIdentifierException;
import fr.siamois.domain.models.form.customfield.CustomField;
import fr.siamois.domain.models.form.customfield.basetypes.*;
import fr.siamois.domain.models.form.customfield.document.CustomFieldSelectOneDocument;
import fr.siamois.domain.models.form.customfield.person.CustomFieldSelectOnePerson;
import fr.siamois.domain.models.form.customfield.spatialunit.CustomFieldSelectOneSpatialUnit;
import fr.siamois.domain.models.form.customfield.vocabulary.CustomFieldSelectMultipleFromFieldCode;
import fr.siamois.domain.models.form.customfield.vocabulary.CustomFieldSelectOneFromFieldCode;
import fr.siamois.domain.models.permissions.PermissionConstants;
import fr.siamois.domain.models.vocabulary.Concept;
import fr.siamois.domain.services.BookmarkService;
import fr.siamois.domain.services.ContainerService;
import fr.siamois.domain.services.InstitutionService;
import fr.siamois.domain.services.PhaseService;
import fr.siamois.domain.services.actionunit.ActionUnitService;
import fr.siamois.domain.services.actionunit.ProjectTreeQuery;
import fr.siamois.domain.services.actionunit.template.ProjectTemplate;
import fr.siamois.domain.services.document.DocumentLinkKind;
import fr.siamois.domain.services.document.DocumentService;
import fr.siamois.domain.services.form.rules.FieldRulesEvaluator;
import fr.siamois.domain.services.history.HistoryAuditService;
import fr.siamois.domain.services.permissions.ProfilePermissionService;
import fr.siamois.domain.services.recordingunit.RecordingUnitService;
import fr.siamois.domain.services.spatialunit.SpatialUnitService;
import fr.siamois.domain.services.specimen.SpecimenService;
import fr.siamois.domain.services.study.StudyService;
import fr.siamois.domain.services.vocabulary.ConceptService;
import fr.siamois.dto.FieldQuery;
import fr.siamois.dto.FilterDTO;
import fr.siamois.dto.TreePage;
import fr.siamois.dto.api.AccessibleProjectForApi;
import fr.siamois.dto.api.AccessibleProjectsQuery;
import fr.siamois.dto.api.ProjectCursor;
import fr.siamois.dto.entity.*;
import fr.siamois.dto.entity.vocabulary.ConceptDTO;
import fr.siamois.infrastructure.database.repositories.specs.*;
import fr.siamois.mapper.ConceptMapper;
import fr.siamois.mapper.PersonMapper;
import fr.siamois.domain.services.person.PersonService;
import fr.siamois.ui.api.openapi.v1.OpenApiExecutionContext;
import fr.siamois.ui.api.openapi.v1.mapper.FindOpenApiMapper;
import fr.siamois.ui.api.openapi.v1.mapper.ProjectDocumentOpenApiMapper;
import fr.siamois.ui.api.openapi.v1.request.list.ListWindow;
import fr.siamois.ui.api.openapi.v1.request.list.TreeRequest;
import fr.siamois.ui.api.openapi.v1.request.project.ProjectCreateRequest;
import fr.siamois.ui.api.openapi.v1.request.project.ProjectListFilter;
import fr.siamois.ui.api.openapi.v1.request.project.ProjectPatchRequest;
import fr.siamois.ui.api.openapi.v1.request.recordingunit.FieldAnswerMaps;
import fr.siamois.ui.api.openapi.v1.request.recordingunit.RecordingUnitListFilter;
import fr.siamois.ui.api.openapi.v1.resource.document.DocumentResource;
import fr.siamois.ui.api.openapi.v1.resource.find.FindResource;
import fr.siamois.ui.api.openapi.v1.resource.form.AnswerInput;
import fr.siamois.ui.api.openapi.v1.resource.project.*;
import fr.siamois.ui.form.fieldsource.PanelFieldSource;
import fr.siamois.utils.AuthenticatedUserUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.BeanUtils;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import fr.siamois.ui.api.openapi.v1.generic.response.geom.GeometryDTO;
import fr.siamois.ui.api.openapi.v1.generic.response.geom.MultiPolygonDTO;
import fr.siamois.ui.api.openapi.v1.generic.response.geom.PolygonDTO;
import fr.siamois.ui.api.openapi.v1.mapper.geom.GeometryText;
import fr.siamois.ui.api.openapi.v1.mapper.geom.InvalidGeometryTextException;

import java.beans.PropertyDescriptor;
import java.lang.reflect.Method;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static java.lang.Long.parseLong;

/**
 * Orchestration des cas d'usage OpenAPI « projet » et listes liées : pagination, tri, périmètre institutions.
 */
@Service
@RequiredArgsConstructor
public class ProjectApiService {

    private static final String DOCUMENT_NOT_FOUND = "Document introuvable : ";

    public static final int MAX_PAGE_SIZE = 200;

    public static final String CREATION_TIME = "creationTime";
    public static final String IDENTIFIER = "identifier";
    /**
     * Synthetic sort key : ce n'est pas un chemin JPA de {@code ActionUnit} mais le nombre d'unités
     * d'enregistrement rattachées. Résolu via {@code ActionUnitSpec#orderByRecordingUnitCount}
     * et retiré du {@code Pageable} avant d'atteindre le repository.
     */
    public static final String RECORDING_UNIT_COUNT = "recordingUnitCount";

    private static final Set<String> ALLOWED_PROJECT_SORT_FIELDS = Set.of(
            "id", "name", IDENTIFIER, "fullIdentifier", "beginDate", "endDate",
            CREATION_TIME, RECORDING_UNIT_COUNT
    );

    /**
     * Subset of {@link #ALLOWED_PROJECT_SORT_FIELDS} a sibling cursor can actually walk —
     * {@code ActionUnitSpec.cursor}'s lexicographic tuple comparison silently drops a row once its
     * sort field is {@code null} (Postgres sorts NULLs LAST on ASC; the comparison does not), and
     * {@link #RECORDING_UNIT_COUNT} isn't a JPA path at all. {@code id}/{@code name}/
     * {@code creationTime} are the three {@code ActionUnit} columns declared {@code nullable = false}
     * — see {@code ActionUnit.name} and {@code TraceableEntity.creationTime}.
     */
    private static final Set<String> CURSORABLE_PROJECT_SORT_FIELDS = Set.of("id", "name", CREATION_TIME);

    // Union of the real JPA paths and RecordingUnitSpec's own synthetic sort keys
    // (specimenCount/relationshipCount/parentsCount/childrenCount, the *Label concept sorts,
    // matrixColor/tpq/taq) — RecordingUnitTableColumnDefaults' extra sortable columns all need one
    // of these. RecordingUnitSpec.allColumns() is the same list the JSF table's own filter engine
    // (RecordingUnitSortFilterService) validates filter keys against, so this can't silently drift
    // from what a f.<key> is actually allowed to be either.
    private static final Set<String> ALLOWED_RECORDING_UNIT_SORT_FIELDS = Stream.concat(
            Stream.of(CREATION_TIME, "id", IDENTIFIER, "fullIdentifier", "openingDate", "closingDate"),
            RecordingUnitSpec.allColumns().stream()
    ).collect(Collectors.toUnmodifiableSet());

    private static final Set<String> ALLOWED_ORGANIZATION_SORT_FIELDS = Set.of("id", "name", IDENTIFIER, "creationDate");

    private static final Set<String> ALLOWED_PLACE_SORT_FIELDS = Set.of("id", "name", "code", CREATION_TIME);

    /**
     * The museum and collection template reads a thesaurus that is still private on OpenTheso: it is offered, and accepted at
     * creation, only once this is switched on.
     */
    @Value("${siamois.project-templates.collection.enabled:false}")
    private boolean collectionTemplateEnabled;

    private final InstitutionService institutionService;
    private final ActionUnitService actionUnitService;
    private final RecordingUnitService recordingUnitService;
    private final SpatialUnitService spatialUnitService;
    private final DocumentService documentService;
    private final SpecimenService specimenService;
    private final ProjectDocumentOpenApiMapper projectDocumentOpenApiMapper;
    private final FindOpenApiMapper findOpenApiMapper;
    private final PersonMapper personMapper;
    private final ProfilePermissionService profilePermissionService;
    private final ConceptService conceptService;
    private final ConceptMapper conceptMapper;
    private final RecordingUnitOpenApiService recordingUnitOpenApiService;
    private final PhaseService phaseService;
    private final ContainerService containerService;
    private final StudyService studyService;
    private final BookmarkService bookmarkService;
    private final HistoryAuditService historyAuditService;
    private final ValidationOpenApiService validationOpenApiService;
    private final PersonService personService;

    private static final String ACTION_UNIT_RESOURCE_URI_PREFIX = "/action-unit/";

    /**
     * Resource URI a Project bookmark is stored under — must match JSF's own
     * {@code ActionUnitPanel.entityRessourceUri()} exactly (plan §5), not the REST {@code _links.self}
     * path, since bookmarks created from JSF and from the React main-panel share the same row.
     */
    public static String actionUnitResourceUri(Long actionUnitId) {
        return actionUnitId == null ? null : ACTION_UNIT_RESOURCE_URI_PREFIX + actionUnitId;
    }

    public void validatePagedListRequest(int offset, int limit) {
        if (offset < 0 || limit <= 0 || limit > MAX_PAGE_SIZE) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Paramètres de pagination invalides");
        }
        if (limit > 0 && offset % limit != 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "offset doit être un multiple de limit");
        }
    }

    public ProjectApiCaller requireCaller() {
        PersonDTO personDto = requirePerson();
        List<InstitutionDTO> institutions = List.copyOf(institutionService.findInstitutionsOfPerson(personDto));
        Set<Long> institutionIds = institutions.stream()
                .map(InstitutionDTO::getId)
                .filter(Objects::nonNull)
                .collect(Collectors.toUnmodifiableSet());
        return new ProjectApiCaller(personDto, institutionIds, institutions);
    }

    /**
     * The authenticated person alone, without their organizations: for a call that only needs to know
     * who asks (following a job they started), not what they may reach.
     *
     * @return the caller
     * @throws ResponseStatusException 401 when nobody is authenticated
     */
    public PersonDTO requirePerson() {
        Person person = AuthenticatedUserUtils.getAuthenticatedUser()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentification requise"));
        return personMapper.convert(person);
    }

    public void assertOrganizationInCallerScope(Long organizationId, Set<Long> accessibleInstitutionIds) {
        if (organizationId != null && !accessibleInstitutionIds.contains(organizationId)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Organisation non accessible");
        }
    }

    public InstitutionDTO requireOrganization(Long id, ProjectApiCaller caller) {
        assertOrganizationInCallerScope(id, caller.accessibleInstitutionIds());
        return caller.institutions().stream()
                .filter(inst -> id.equals(inst.getId()))
                .findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    /**
     * Une page de projets accessibles. {@code sortParam} suit la forme {@code "champ:direction"} et doit
     * appartenir à {@link #ALLOWED_PROJECT_SORT_FIELDS} — un champ inconnu est un 400, jamais un repli
     * silencieux (un repli silencieux est exactement ce qui a masqué le binding cassé de {@code ?sort=}).
     *
     * <p>Un seul critère de tri est supporté (pas de multi-tri).</p>
     */
    public Page<AccessibleProjectForApi> pageAccessibleProjects(
            ProjectApiCaller caller,
            Long organizationId,
            String search,
            int offset,
            int limit,
            String sortParam) {
        return pageAccessibleProjects(caller, organizationId, new ListWindow(offset, limit, sortParam, search),
                ProjectListFilter.EMPTY, FieldQuery.NONE);
    }

    /**
     * @param filter per-column filters (plan §3 phase 3, {@code f.<key>} query params) — already
     *               parsed and validated by {@link ProjectListFilter#parse}; {@link ProjectListFilter#EMPTY}
     *               for no filtering.
     */
    public Page<AccessibleProjectForApi> pageAccessibleProjects(
            ProjectApiCaller caller,
            Long organizationId,
            String search,
            int offset,
            int limit,
            String sortParam,
            ProjectListFilter filter) {
        return pageAccessibleProjects(caller, organizationId, new ListWindow(offset, limit, sortParam, search),
                filter, FieldQuery.NONE);
    }

    /**
     * @param window     the page, its sort and its search
     * @param fieldQuery the sort/filters on form fields (by field id) — {@link FieldQuery#NONE} for none
     */
    public Page<AccessibleProjectForApi> pageAccessibleProjects(
            ProjectApiCaller caller,
            Long organizationId,
            ListWindow window,
            ProjectListFilter filter,
            FieldQuery fieldQuery) {
        assertOrganizationInCallerScope(organizationId, caller.accessibleInstitutionIds());
        int limit = window.limit();
        int pageNumber = window.offset() / limit;
        String sortParam = window.sort();
        FilterDTO.FilterType searchType = SearchMode.fromRequest().filterType();
        if (fieldQuery.ordered()) {
            return actionUnitService.findAccessibleProjects(caller.person().getId(), caller.accessibleInstitutionIds(),
                    organizationId, AccessibleProjectsQuery.of(window.search(), PageRequest.of(pageNumber, limit))
                            .withSearchType(searchType).withFilter(filter).withFieldQuery(fieldQuery));
        }

        // recordingUnitCount n'est pas un chemin JPA : il est porté par une Specification et doit être
        // retiré du Pageable, sinon Hibernate échoue sur une propriété inconnue.
        Sort.Direction countDirection = recordingUnitCountSortDirection(sortParam);
        // Un Pageable trié écraserait l'orderBy de la Specification : le tri par nombre d'UE (et son tri
        // secondaire par id) vit entièrement dans la Specification, le Pageable reste donc non trié.
        Pageable pageable = countDirection != null
                ? PageRequest.of(pageNumber, limit)
                : PageRequest.of(pageNumber, limit, parseProjectSort(sortParam));

        return actionUnitService.findAccessibleProjects(
                caller.person().getId(),
                caller.accessibleInstitutionIds(),
                organizationId,
                AccessibleProjectsQuery.of(window.search(), pageable)
                        .withSearchType(searchType)
                        .withRecordingUnitCountOrder(countDirection)
                        .withFilter(filter)
                        .withFieldQuery(fieldQuery));
    }

    /**
     * The tree view of the accessible projects, or with {@code tree.parentId()} one project's accessible
     * children, or with {@code tree.spatialContextId()} those of one place (its "Projets" tab): a
     * {@link TreePage} (its flags, its match count) — see {@link ActionUnitService#findAccessibleProjectsTree}.
     */
    public TreePage<AccessibleProjectForApi> pageAccessibleProjectsTree(
            ProjectApiCaller caller,
            Long organizationId,
            ListWindow window,
            ProjectListFilter filter,
            FieldQuery fieldQuery,
            TreeRequest tree) {
        assertOrganizationInCallerScope(organizationId, caller.accessibleInstitutionIds());
        int pageNumber = window.offset() / window.limit();
        Sort.Direction countDirection = fieldQuery.ordered() ? null : recordingUnitCountSortDirection(window.sort());
        Pageable pageable;
        if (fieldQuery.ordered()) {
            pageable = PageRequest.of(pageNumber, window.limit());
        } else {
            pageable = countDirection != null
                    ? PageRequest.of(pageNumber, window.limit())
                    : PageRequest.of(pageNumber, window.limit(), parseProjectSort(window.sort()));
        }
        return actionUnitService.findAccessibleProjectsTree(new ProjectTreeQuery(
                caller.person().getId(), caller.accessibleInstitutionIds(), organizationId,
                tree.spatialContextId(), tree.parentId(),
                new ProjectTreeQuery.Selection(window.search(), filter, fieldQuery, pageable, countDirection)));
    }

    /**
     * What an unscoped list's create form may pick a project from ({@code GET /projects?canCreate=…}):
     * each kind's create endpoint checks this same instance / organisation / project triple.
     * A find is created on a recording unit, with that recording unit's edit right.
     */
    public enum CreatableKind {
        RECORDING_UNIT("recordingUnit", PermissionConstants.INSTANCE_EDIT_RECORDING_UNITS,
                PermissionConstants.ORGANIZATION_EDIT_RECORDING_UNITS, PermissionConstants.PROJECT_EDIT_RECORDING_UNITS),
        FIND("find", PermissionConstants.INSTANCE_EDIT_RECORDING_UNITS,
                PermissionConstants.ORGANIZATION_EDIT_RECORDING_UNITS, PermissionConstants.PROJECT_EDIT_RECORDING_UNITS),
        PHASE("phase", PermissionConstants.INSTANCE_EDIT_PHASES,
                PermissionConstants.ORGANIZATION_EDIT_PHASES, PermissionConstants.PROJECT_EDIT_PHASES),
        CONTAINER("container", PermissionConstants.INSTANCE_EDIT_CONTAINERS,
                PermissionConstants.ORGANIZATION_EDIT_CONTAINERS, PermissionConstants.PROJECT_EDIT_CONTAINERS),
        DOCUMENT("document", PermissionConstants.INSTANCE_EDIT_DOCUMENTS,
                PermissionConstants.ORGANIZATION_EDIT_DOCUMENTS, PermissionConstants.PROJECT_EDIT_DOCUMENTS),
        STUDY("study", PermissionConstants.INSTANCE_EDIT_STUDIES,
                PermissionConstants.ORGANIZATION_EDIT_STUDIES, PermissionConstants.PROJECT_EDIT_STUDIES);

        private final String key;
        private final String instanceCode;
        private final String organizationCode;
        private final String projectCode;

        CreatableKind(String key, String instanceCode, String organizationCode, String projectCode) {
            this.key = key;
            this.instanceCode = instanceCode;
            this.organizationCode = organizationCode;
            this.projectCode = projectCode;
        }

        public static CreatableKind parse(String key) {
            for (CreatableKind kind : values()) {
                if (kind.key.equals(key)) return kind;
            }
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "canCreate inconnu : " + key);
        }
    }

    /** {@code filter}, restricted to the organisation's projects in which the caller may create {@code kind}. */
    public ProjectListFilter restrictToCreatable(ProjectApiCaller caller, Long organizationId,
                                                 ProjectListFilter filter, CreatableKind kind) {
        if (organizationId == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "canCreate exige organizationId");
        }
        InstitutionDTO institution = new InstitutionDTO();
        institution.setId(organizationId);
        Set<Long> granting = profilePermissionService.actionUnitIdsGranting(
                new UserInfo(institution, caller.person(), null),
                kind.instanceCode, kind.organizationCode, kind.projectCode);
        return granting == null ? filter : filter.withIdIn(granting);
    }

    public AccessibleProjectForApi requireAccessibleProject(ProjectApiCaller caller, String projectIdOrKey) {
        AccessibleProjectForApi row = actionUnitService.findAccessibleProjectByKey(projectIdOrKey, caller.accessibleInstitutionIds());
        ActionUnitDTO project = row.actionUnit();
        if (!profilePermissionService.canViewProject(caller.person(), project.getCreatedByInstitution(), project.getId())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Projet introuvable ou non accessible");
        }
        return row;
    }

    /**
     * {@code GET /projects/{id}/siblings} — the previous/next project per
     * {@code CURSORABLE_PROJECT_SORT_FIELDS}, on the SAME accessible-projects spec as the list
     * itself ({@link ActionUnitService#findSiblingProject}), never JSF's institution-only
     * {@code ActionUnitService.findNextByInstitution} (that would leak a project id the caller
     * cannot actually open).
     *
     * @param sortParam "champ:direction", defaulting to {@code creationTime:desc} — every list's
     *                  default order — when absent. A caller wanting siblings to follow the list's own
     *                  current sort/filter passes the same params the list request used.
     */
    public ProjectSiblingsResource findSiblings(
            ProjectApiCaller caller,
            String projectIdOrKey,
            Long organizationId,
            String search,
            String sortParam,
            ProjectListFilter filter) {
        AccessibleProjectForApi current = requireAccessibleProject(caller, projectIdOrKey);
        ActionUnitDTO currentDto = current.actionUnit();

        CursorSort sort = parseCursorableProjectSort(sortParam);
        Comparable<?> currentValue = sortFieldValue(currentDto, sort.field());

        ProjectCursor cursor = new ProjectCursor(sort.field(), sort.direction(), currentValue, currentDto.getId());
        Optional<ActionUnitDTO> previous = actionUnitService.findSiblingProject(
                caller.person().getId(), caller.accessibleInstitutionIds(), organizationId, search, filter, cursor, false);
        Optional<ActionUnitDTO> next = actionUnitService.findSiblingProject(
                caller.person().getId(), caller.accessibleInstitutionIds(), organizationId, search, filter, cursor, true);

        return new ProjectSiblingsResource(
                previous.map(ProjectApiService::toSiblingResource).orElse(null),
                next.map(ProjectApiService::toSiblingResource).orElse(null));
    }

    private static ProjectSiblingResource toSiblingResource(ActionUnitDTO dto) {
        String label = (dto.getFullIdentifier() != null && !dto.getFullIdentifier().isBlank())
                ? dto.getFullIdentifier() : dto.getName();
        return new ProjectSiblingResource(String.valueOf(dto.getId()), label, actionUnitResourceUri(dto.getId()));
    }

    private record CursorSort(String field, Sort.Direction direction) {}

    /**
     * Parses {@code sort} exactly like {@link #parseProjectSort} but restricted to
     * {@link #CURSORABLE_PROJECT_SORT_FIELDS} — a field outside that set (nullable, or the
     * synthetic {@code recordingUnitCount}) is a <strong>400</strong>, never a silent fallback to
     * the default order.
     */
    private static CursorSort parseCursorableProjectSort(String sortParam) {
        if (sortParam == null || sortParam.isBlank()) {
            // Same default as every list (newest first), so "next" is the row below in the table.
            return new CursorSort(CREATION_TIME, Sort.Direction.DESC);
        }
        String[] parts = sortParam.split(":", 2);
        String property = parts[0].trim();
        if (!CURSORABLE_PROJECT_SORT_FIELDS.contains(property)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Champ de tri non utilisable pour la navigation précédent/suivant : " + property);
        }
        return new CursorSort(property, sortDirection(parts));
    }

    private static Comparable<?> sortFieldValue(ActionUnitDTO dto, String field) {
        return switch (field) {
            case "id" -> dto.getId();
            case "name" -> dto.getName();
            case CREATION_TIME -> dto.getCreationTime();
            default -> throw new IllegalStateException("Unreachable: validated by parseCursorableProjectSort");
        };
    }

    /**
     * {@code _permissions} for a single project (detail/create/patch response) — one direct check,
     * not batched, since there's only one row.
     */
    public ProjectResourcePermissions permissionsFor(ProjectApiCaller caller, AccessibleProjectForApi row) {
        ActionUnitDTO dto = row.actionUnit();
        boolean canWrite = profilePermissionService.hasActionUnitWritePermission(
                caller.person(), dto.getCreatedByInstitution(), dto.getId());
        boolean canManageSettings = dto.getCreatedByInstitution() != null
                && profilePermissionService.hasProjectSettingsPermission(
                        new UserInfo(dto.getCreatedByInstitution(), caller.person(), null), dto.getId());
        boolean canValidate = dto.getCreatedByInstitution() != null
                && profilePermissionService.hasValidatePermission(
                        new UserInfo(dto.getCreatedByInstitution(), caller.person(), null), dto.getId());
        boolean canDelete = profilePermissionService.hasDeleteProjectPermission(
                caller.person(), dto.getCreatedByInstitution(), dto.getId());
        return ProjectResourcePermissions.of(canWrite).withManageSettings(canManageSettings).withValidate(canValidate)
                .withDelete(canDelete);
    }

    /**
     * {@code _permissions} for a whole list page, batched (plan §5) — see
     * {@link ProfilePermissionService#actionUnitIdsWithWritePermission}, which is itself institution-aware
     * since a list page can span several institutions (unlike JSF's always-one-institution table views).
     */
    public Map<Long, ProjectResourcePermissions> permissionsFor(ProjectApiCaller caller, Collection<AccessibleProjectForApi> rows) {
        Map<Long, InstitutionDTO> institutionByActionUnitId = new LinkedHashMap<>();
        for (AccessibleProjectForApi row : rows) {
            Long id = row.actionUnit().getId();
            if (id != null) {
                institutionByActionUnitId.put(id, row.actionUnit().getCreatedByInstitution());
            }
        }
        Set<Long> canWriteIds = profilePermissionService.actionUnitIdsWithWritePermission(caller.person(), institutionByActionUnitId);
        Set<Long> canDeleteIds = profilePermissionService.actionUnitIdsWithDeleteProjectPermission(caller.person(), institutionByActionUnitId);
        Map<Long, ProjectResourcePermissions> result = new LinkedHashMap<>();
        for (Long id : institutionByActionUnitId.keySet()) {
            result.put(id, ProjectResourcePermissions.of(canWriteIds.contains(id)).withDelete(canDeleteIds.contains(id)));
        }
        return result;
    }

    /**
     * {@code bookmarked} for a single project — one direct check.
     */
    public boolean isBookmarked(ProjectApiCaller caller, AccessibleProjectForApi row, String lang) {
        ActionUnitDTO dto = row.actionUnit();
        String uri = actionUnitResourceUri(dto.getId());
        InstitutionDTO institution = dto.getCreatedByInstitution();
        if (uri == null || institution == null) {
            return false;
        }
        UserInfo userInfo = new UserInfo(institution, caller.person(), lang);
        return Boolean.TRUE.equals(bookmarkService.isRessourceBookmarkedByUser(userInfo, uri));
    }

    /**
     * {@code bookmarked} for a whole list page, batched (plan §5) — see
     * {@link BookmarkService#findBookmarkedResourceUris}. Grouped by institution first, same reasoning
     * as {@link #permissionsFor(ProjectApiCaller, Collection)}: a bookmark row is
     * {@code (person, institution, resourceUri)}, so the lookup itself is institution-scoped.
     */
    public Set<String> bookmarkedResourceUris(ProjectApiCaller caller, Collection<AccessibleProjectForApi> rows, String lang) {
        Map<Long, List<AccessibleProjectForApi>> rowsByInstitutionId = rows.stream()
                .filter(row -> row.actionUnit().getCreatedByInstitution() != null
                        && row.actionUnit().getCreatedByInstitution().getId() != null)
                .collect(Collectors.groupingBy(row -> row.actionUnit().getCreatedByInstitution().getId()));

        Set<String> bookmarked = new HashSet<>();
        for (List<AccessibleProjectForApi> group : rowsByInstitutionId.values()) {
            InstitutionDTO institution = group.get(0).actionUnit().getCreatedByInstitution();
            UserInfo userInfo = new UserInfo(institution, caller.person(), lang);
            Set<String> uris = group.stream()
                    .map(row -> actionUnitResourceUri(row.actionUnit().getId()))
                    .filter(Objects::nonNull)
                    .collect(Collectors.toSet());
            bookmarked.addAll(bookmarkService.findBookmarkedResourceUris(userInfo, uris));
        }
        return bookmarked;
    }

    /**
     * Crée un projet dans une organisation (gestionnaire d'institution ou d'action requis).
     */
    @Transactional
    public AccessibleProjectForApi createProject(ProjectApiCaller caller, ProjectCreateRequest request, String lang) {
        return create(caller, request, lang);
    }

    // Shared by createProject and duplicateProject: both are transactional entry points, and a call through
    // `this` to the other would skip the proxy.
    private AccessibleProjectForApi create(ProjectApiCaller caller, ProjectCreateRequest request, String lang) {
        if (request.getOrganizationId() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "organizationId est obligatoire");
        }
        assertOrganizationInCallerScope(parseLong(request.getOrganizationId()), caller.accessibleInstitutionIds());

        InstitutionDTO institution = institutionService.findById(parseLong(request.getOrganizationId()));
        if (institution == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Organisation introuvable");
        }

        UserInfo userInfo = new UserInfo(institution, caller.person(), lang);
        if (!profilePermissionService.hasActionUnitCreatePermission(userInfo)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Création de projet non autorisée");
        }

        String name = request.getName() == null ? "" : request.getName().trim();
        if (name.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "name est obligatoire");
        }
        // empty = numbered automatically by ActionUnitService.save
        String identifier = request.getIdentifier() == null ? "" : request.getIdentifier().trim();
        if (request.getTypeId() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "typeConceptId est obligatoire");
        }

        Concept typeConcept = conceptService.findById(parseLong(request.getTypeId()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Type de projet introuvable"));
        ConceptDTO typeDto = conceptMapper.convert(typeConcept);

        // todo map request dto to domain dto and use service

        ActionUnitDTO shell = new ActionUnitDTO();
        shell.setCreatedByInstitution(institution);
        shell.setCreatedBy(caller.person());
        shell.setName(name);
        shell.setIdentifier(identifier.isEmpty() ? null : identifier);
        shell.setBeginDate(request.getBeginDate());
        shell.setEndDate(request.getEndDate());
        shell.setType(typeDto);
        applyMainLocation(shell, request.getMainLocationId());
        applySpatialContext(shell, request.getSpatialContextSpatialUnitIds());

        recordingUnitOpenApiService.applySystemProjectFormFieldAnswers(
                shell, null, caller.person(), lang);

        String templateId = resolveTemplate(caller, request.getOrganizationId(), request.getTemplateId());

        try {
            ActionUnitDTO saved = actionUnitService.save(userInfo, shell, typeDto, templateId);
            return actionUnitService.findAccessibleProjectByKey(
                    String.valueOf(saved.getId()), caller.accessibleInstitutionIds());
        } catch (ActionUnitAlreadyExistsException e) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, e.getMessage(), e);
        } catch (NullActionUnitIdentifierException | FailedActionUnitSaveException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage(), e);
        }
    }

    private static final int MAX_DUPLICATE_NAME_ATTEMPTS = 100;

    /**
     * {@code POST /projects/{id}/duplicate}: a new project of the same organization and type (not its places), named
     * « name (n) », numbered automatically and configured from the source (types, fields, rules; no data, members
     * or counters). A name taken meanwhile surfaces as a 409.
     */
    @Transactional
    public AccessibleProjectForApi duplicateProject(ProjectApiCaller caller, String projectIdOrKey, String lang) {
        ActionUnitDTO source = requireAccessibleProject(caller, projectIdOrKey).actionUnit();
        return create(caller, copyRequest(source), lang);
    }

    /**
     * The duplication of a bulk action: as {@link #duplicateProject}, the copy also keeping the source's
     * places — its main location and its precise locations. Its content (units, finds…) is not copied.
     *
     * @param caller         the authenticated caller
     * @param projectIdOrKey the project to duplicate
     * @param lang           the request's language
     * @return the new project
     */
    @Transactional
    public AccessibleProjectForApi duplicateProjectWithPlaces(ProjectApiCaller caller, String projectIdOrKey, String lang) {
        ActionUnitDTO source = requireAccessibleProject(caller, projectIdOrKey).actionUnit();
        ProjectCreateRequest request = copyRequest(source);
        if (source.getMainLocation() != null && source.getMainLocation().getId() != null) {
            request.setMainLocationId(String.valueOf(source.getMainLocation().getId()));
        }
        request.setSpatialContextSpatialUnitIds(source.getSpatialContext() == null ? List.of()
                : source.getSpatialContext().stream().map(place -> String.valueOf(place.getId())).toList());
        return create(caller, request, lang);
    }

    /**
     * The creation of a copy of the project: same organization and type, configured from it, named
     * « name (n) » with the first free n.
     */
    private ProjectCreateRequest copyRequest(ActionUnitDTO source) {
        InstitutionDTO institution = source.getCreatedByInstitution();
        if (institution == null || source.getType() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Projet sans organisation ou sans type");
        }
        ProjectCreateRequest request = new ProjectCreateRequest();
        request.setOrganizationId(String.valueOf(institution.getId()));
        request.setTypeId(String.valueOf(source.getType().getId()));
        request.setTemplateId(ProjectTemplate.projectId(source.getId()));
        request.setName(freeCopyName(institution.getId(), source.getName()));
        return request;
    }

    private String freeCopyName(Long institutionId, String sourceName) {
        for (int i = 1; i <= MAX_DUPLICATE_NAME_ATTEMPTS; i++) {
            String candidate = sourceName + " (" + i + ")";
            if (!actionUnitService.projectNameExists(institutionId, candidate)) {
                return candidate;
            }
        }
        throw new ResponseStatusException(HttpStatus.CONFLICT, "Aucun nom libre pour la copie de « " + sourceName + " »");
    }

    /**
     * Validates the template chosen at creation: a project template must be a project the caller can view.
     *
     * @return the normalized template id, null for none
     */
    private String resolveTemplate(ProjectApiCaller caller, String organizationId, String templateId) {
        if (templateId == null || templateId.isBlank() || ProjectTemplate.EMPTY_ID.equals(templateId)) {
            return null;
        }
        if (ProjectTemplate.DEFAULT_ID.equals(templateId) || ProjectTemplate.KITION_ID.equals(templateId)
                || ProjectTemplate.CHARTRES_SDA_ID.equals(templateId)) {
            return templateId;
        }
        if (ProjectTemplate.COLLECTION_ID.equals(templateId)) {
            if (!collectionTemplateEnabled) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Modèle de projet inconnu");
            }
            return templateId;
        }
        if (!templateId.startsWith(ProjectTemplate.PROJECT_PREFIX)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Modèle de projet inconnu");
        }
        String sourceId = templateId.substring(ProjectTemplate.PROJECT_PREFIX.length());
        AccessibleProjectForApi source;
        try {
            source = requireAccessibleProject(caller, sourceId);
        } catch (ActionUnitNotFoundException e) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Modèle de projet introuvable", e);
        }
        InstitutionDTO sourceInstitution = source.actionUnit().getCreatedByInstitution();
        if (sourceInstitution == null || !Long.valueOf(parseLong(organizationId)).equals(sourceInstitution.getId())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Le modèle doit appartenir à la même organisation");
        }
        return templateId;
    }

    /** The starting points offered when creating a project of the organization: the default project, empty, then the projects it can copy. */
    @Transactional(readOnly = true)
    public List<ProjectTemplate> listProjectTemplates(ProjectApiCaller caller, String organizationId) {
        long orgId = parseLong(organizationId);
        assertOrganizationInCallerScope(orgId, caller.accessibleInstitutionIds());
        List<ProjectTemplate> templates = new ArrayList<>();
        templates.add(new ProjectTemplate(ProjectTemplate.DEFAULT_ID, "", ProjectTemplate.Kind.DEFAULT));
        templates.add(new ProjectTemplate(ProjectTemplate.EMPTY_ID, "", ProjectTemplate.Kind.EMPTY));
        templates.add(new ProjectTemplate(ProjectTemplate.KITION_ID, "Kition-Pervolia", ProjectTemplate.Kind.KITION));
        templates.add(new ProjectTemplate(ProjectTemplate.CHARTRES_SDA_ID, "Chartres - SDA", ProjectTemplate.Kind.CHARTRES_SDA));
        if (collectionTemplateEnabled) {
            templates.add(new ProjectTemplate(ProjectTemplate.COLLECTION_ID, "Musée et collection", ProjectTemplate.Kind.COLLECTION));
        }
        actionUnitService.findAccessibleProjects(caller.person().getId(), caller.accessibleInstitutionIds(), orgId,
                        null, PageRequest.of(0, 200, Sort.by("name")))
                .forEach(row -> templates.add(new ProjectTemplate(
                        ProjectTemplate.projectId(row.actionUnit().getId()), row.actionUnit().getName(),
                        ProjectTemplate.Kind.PROJECT)));
        return templates;
    }

    /** The identifier the next project of the organization would get; empty when it cannot be numbered. */
    @Transactional(readOnly = true)
    public Optional<String> previewNextProjectIdentifier(ProjectApiCaller caller, String organizationId, String lang) {
        long orgId = parseLong(organizationId);
        assertOrganizationInCallerScope(orgId, caller.accessibleInstitutionIds());
        InstitutionDTO institution = institutionService.findById(orgId);
        if (institution == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Organisation introuvable");
        }
        UserInfo userInfo = new UserInfo(institution, caller.person(), lang);
        if (!profilePermissionService.hasActionUnitCreatePermission(userInfo)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Création de projet non autorisée");
        }
        return actionUnitService.previewNextProjectIdentifier(userInfo);
    }

    /**
     * Mise à jour partielle d'un projet accessible, avec contrôle d'écriture ({@link ProfilePermissionService}).
     */
    @Transactional
    public AccessibleProjectForApi patchProject(
            ProjectApiCaller caller,
            String projectIdOrKey,
            ProjectPatchRequest patch,
            String lang) {
        AccessibleProjectForApi row = requireAccessibleProject(caller, projectIdOrKey);
        ActionUnitDTO dto = row.actionUnit();
        InstitutionDTO inst = dto.getCreatedByInstitution();
        if (inst == null || inst.getId() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Projet sans organisation de rattachement");
        }
        UserInfo userInfo = new UserInfo(inst, caller.person(), lang);
        boolean canEdit = profilePermissionService.hasActionUnitWritePermission(userInfo, dto);
        boolean statusChange = ValidationOpenApiService.changes(dto.getValidationStatus(), patch.getValidationStatus());
        // A validator may change the status alone without the edit right; anything else needs it.
        if (!(statusChange && patch.isStatusOnly()) && !canEdit) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Modification du projet non autorisée");
        }
        validationOpenApiService.requireAllowed(dto.getValidationStatus(), patch.getValidationStatus(), canEdit,
                profilePermissionService.hasValidatePermission(userInfo, dto.getId()));
        if (statusChange && patch.isStatusOnly()) {
            validationOpenApiService.apply(ActionUnit.class, dto.getId(), patch.getValidationStatus(), caller.person());
            return actionUnitService.findAccessibleProjectByKey(String.valueOf(dto.getId()), caller.accessibleInstitutionIds());
        }
        applyProjectPatch(dto, patch);
        if (patch.getTypeId() != null) {
            Concept concept = conceptService.findById(parseLong(patch.getTypeId()))
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Type de projet inconnu"));
            dto.setType(conceptMapper.convert(concept));
        }
        if (patch.getMainLocationId() != null) {
            applyMainLocation(dto, patch.getMainLocationId());
        }
        if (patch.getSpatialContextSpatialUnitIds() != null) {
            applySpatialContext(dto, patch.getSpatialContextSpatialUnitIds());
        }
        if (patch.isGeomPresent()) {
            requireSurface(patch.getGeom());
            dto.setGeom(GeometryInput.requireValid(patch.getGeom()));
        }
        applyAnswerPatch(dto, patch.getAnswers());
        checkAnswerRules(dto, patch.getAnswers());
        // applyAnswerPatch may have overwritten `type` (fieldId -101, valueBinding "type") via
        // reflection — save(...) takes it as its own parameter (see save's own javadoc for why),
        // so re-read it from the DTO rather than passing the now-possibly-stale local.
        ConceptDTO type = dto.getType();
        try {
            actionUnitService.save(userInfo, dto, type);
        } catch (ActionUnitAlreadyExistsException e) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, e.getMessage(), e);
        } catch (NullActionUnitIdentifierException | FailedActionUnitSaveException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage(), e);
        }
        // After the save: it writes the DTO's (old) status back onto the entity.
        validationOpenApiService.apply(ActionUnit.class, dto.getId(), patch.getValidationStatus(), caller.person());
        return actionUnitService.findAccessibleProjectByKey(String.valueOf(dto.getId()), caller.accessibleInstitutionIds());
    }

    /**
     * Supprime un projet et tout son contenu (409 s'il a des sous-projets ou si son contenu est lié à un autre projet).
     */
    @Transactional
    public void deleteProject(ProjectApiCaller caller, String projectIdOrKey, String lang) {
        AccessibleProjectForApi row = requireAccessibleProject(caller, projectIdOrKey);
        ActionUnitDTO dto = row.actionUnit();
        if (dto.getId() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Projet sans identifiant");
        }
        InstitutionDTO inst = dto.getCreatedByInstitution();
        if (inst == null || inst.getId() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Projet sans organisation de rattachement");
        }
        UserInfo userInfo = new UserInfo(inst, caller.person(), lang);
        if (!profilePermissionService.hasDeleteProjectPermission(userInfo, dto.getId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Suppression du projet non autorisée");
        }
        if (row.childActionUnitCount() > 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Impossible de supprimer : le projet contient des sous-projets");
        }
        try {
            // The domain check reads the execution context, which a token-authenticated call has no session for.
            OpenApiExecutionContext.runWithUserInfo(userInfo, () -> actionUnitService.deleteProjectWithContent(dto.getId()));
        } catch (IllegalStateException e) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, e.getMessage(), e);
        } catch (DataIntegrityViolationException e) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Impossible de supprimer : le projet est encore référencé ailleurs", e);
        }
    }

    /** A project's extent is an area: a point or a line (or a null, which clears it) has no meaning there. */
    private static void requireSurface(GeometryDTO geom) {
        if (geom != null && !(geom instanceof PolygonDTO) && !(geom instanceof MultiPolygonDTO)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "L'emprise d'un projet doit être un Polygon ou un MultiPolygon, reçu : " + geom.type);
        }
    }

    private static void applyProjectPatch(ActionUnitDTO dto, ProjectPatchRequest patch) {
        if (patch.getName() != null) {
            dto.setName(patch.getName());
        }
        if (patch.getIdentifier() != null) {
            String identifier = patch.getIdentifier().trim();
            if (!identifier.isEmpty()) {
                dto.setIdentifier(identifier);
                // A project's full identifier is its identifier (set so at creation, see
                // ActionUnitService#prepareActionUnitDtoForSave); the UI shows the full one, so
                // leaving it stale made an identifier edit look unsaved.
                dto.setFullIdentifier(identifier);
            }
        }
        if (patch.getBeginDate() != null) {
            dto.setBeginDate(patch.getBeginDate());
        }
        if (patch.getEndDate() != null) {
            dto.setEndDate(patch.getEndDate());
        }
    }

    /**
     * Applique {@code ProjectPatchRequest.answers} à {@code dto}, après les champs plats
     * ({@code applyProjectPatch}, {@code typeId}, {@code mainLocationId}, {@code spatialContextSpatialUnitIds})
     * — voir la précédence documentée sur {@link ProjectPatchRequest#getAnswers()}.
     *
     * <p>Projet n'a pas de lignes {@code CustomFieldAnswer} (voir {@code ProjectAnswersProjector}) :
     * comme en lecture, écrire une réponse est une écriture réflexive directe sur la propriété
     * {@code ActionUnitDTO} que {@code valueBinding} désigne, pas un appel au moteur de formulaire.
     * Champs pris en charge : TEXT, INTEGER, DECIMAL, DATETIME, SELECT_ONE_FROM_FIELD_CODE,
     * SELECT_MULTIPLE_FROM_FIELD_CODE, SELECT_ONE_SPATIAL_UNIT, SELECT_ONE_PERSON, GEOMETRY (l'emprise, en WKT ou
     * EWKT) — le sous-ensemble que
     * {@code ActionUnit.DETAILS_FORM} utilise réellement (pas tout le zoo de {@code CustomField}
     * que RecordingUnit doit couvrir).</p>
     */
    private void applyAnswerPatch(ActionUnitDTO dto, Map<String, AnswerInput> answers) {
        if (answers == null || answers.isEmpty()) {
            return;
        }
        for (Map.Entry<String, AnswerInput> entry : answers.entrySet()) {
            String fieldId = entry.getKey();
            CustomField field = ProjectAnswersProjector.fieldById(fieldId);
            if (field == null) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Champ de formulaire inconnu : " + fieldId);
            }
            applyOneAnswer(dto, field, fieldId, entry.getValue());
        }
    }

    private void applyOneAnswer(ActionUnitDTO dto, CustomField field, String fieldId, AnswerInput input) {
        if (field instanceof CustomFieldSelectMultipleFromFieldCode) {
            applyConceptListAnswer(dto, field, input);
            return;
        }
        if (input != null && input.isDelta()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "add/remove ne s'appliquent qu'à un champ multivalué : " + fieldId);
        }
        Object raw = input == null ? null : input.value();
        Object coerced;
        if (raw == null) {
            coerced = null;
        } else if (field instanceof CustomFieldSelectOneDocument) {
            coerced = coerceDocumentId(dto, raw);
        } else if (field instanceof CustomFieldGeometry) {
            coerced = coerceGeometryAnswer(dto, raw);
        } else {
            coerced = coerceScalarAnswer(field, raw);
        }
        writeAnswerBinding(dto, field, coerced);
    }

    private void applyConceptListAnswer(ActionUnitDTO dto, CustomField field, AnswerInput input) {
        // "values: null" veut dire "ne pas toucher" (même convention que
        // RecordingUnitPatchRequest.answers) — contrairement à "value: null" pour un champ
        // scalaire, qui veut dire "vider".
        FieldAnswerMaps.Delta delta = FieldAnswerMaps.delta(input);
        if (delta != null) {
            // add/remove: applied to what the project holds, never to what the client read.
            List<ConceptDTO> added = delta.add().stream().map(this::coerceConceptId).toList();
            writeAnswerBinding(dto, field, delta.applyTo(readConceptsBinding(dto, field), added,
                    ProjectApiService::conceptIdOf, new LinkedHashSet<>()));
        } else if (input != null && input.values() != null) {
            Set<ConceptDTO> concepts = input.values().stream()
                    .map(this::coerceConceptId)
                    .collect(Collectors.toCollection(LinkedHashSet::new));
            writeAnswerBinding(dto, field, concepts);
        }
    }

    /**
     * The details form's rules (ordering constraints between dates and depths, see
     * {@code ActionUnitDetailsForm}) for the fields this patch wrote, against the DTO once patched —
     * the counterpart of {@code FieldAnswerPatchService}'s check, which project answers don't go
     * through. Only the written fields can be refused: an incoherence already there is kept.
     */
    private static void checkAnswerRules(ActionUnitDTO dto, Map<String, AnswerInput> answers) {
        if (answers == null || answers.isEmpty()) {
            return;
        }
        List<FieldRulesEvaluator.RuledColumn> columns = ActionUnit.DETAILS_FORM.getLayout().stream()
                .flatMap(panel -> panel.getRows().stream())
                .flatMap(row -> row.getColumns().stream())
                .filter(col -> col.getField() != null && col.getField().getId() != null)
                .map(col -> new FieldRulesEvaluator.RuledColumn(col.getField().getId(), col.isRequired(), col.getRules()))
                .toList();
        Map<Long, Object> values = new HashMap<>();
        for (CustomField field : new PanelFieldSource(ActionUnit.DETAILS_FORM).getAllFields()) {
            values.put(field.getId(), ProjectAnswersProjector.readBinding(dto, field));
        }
        Map<Long, FieldRulesEvaluator.FieldState> states =
                new FieldRulesEvaluator().evaluate(columns, values::get);
        for (String key : answers.keySet()) {
            FieldRulesEvaluator.FieldState state = states.get(Long.parseLong(key));
            if (state == null) continue;
            for (FieldRulesEvaluator.Incoherence incoherence : state.incoherent()) {
                if (incoherence.kind() == FieldRulesEvaluator.IncoherenceKind.CONSTRAINT) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                            "Valeur incompatible avec le champ " + incoherence.otherFieldId() + " : " + key);
                }
            }
        }
    }

    /**
     * The project's extent written as WKT or EWKT: a WKT naming no SRID keeps the current extent's, a blank
     * text clears it, and it must be an area like the {@code geom} of the PATCH.
     */
    private static GeometryDTO coerceGeometryAnswer(ActionUnitDTO dto, Object raw) {
        Integer currentSrid = dto.getGeom() == null ? null : dto.getGeom().srid;
        GeometryDTO geometry;
        try {
            geometry = GeometryText.parse(String.valueOf(raw), currentSrid);
        } catch (InvalidGeometryTextException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage(), e);
        }
        requireSurface(geometry);
        return geometry;
    }

    private Object coerceScalarAnswer(CustomField field, Object raw) {
        if (field instanceof CustomFieldText) return String.valueOf(raw);
        if (field instanceof CustomFieldInteger) return coerceIntegerAnswer(raw);
        if (field instanceof CustomFieldDecimal) return coerceDecimalAnswer(raw);
        if (field instanceof CustomFieldDateTime) return coerceDateTimeAnswer(raw);
        if (field instanceof CustomFieldBoolean) return coerceBooleanAnswer(raw);
        if (field instanceof CustomFieldSelectOneFromFieldCode) return coerceConceptId(raw);
        if (field instanceof CustomFieldSelectOneSpatialUnit) return coerceSpatialUnitId(raw);
        if (field instanceof CustomFieldSelectOnePerson) return coercePersonId(raw);
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                "Ce champ n'est pas modifiable via l'API : " + field.getClass().getSimpleName());
    }

    private ConceptDTO coerceConceptId(Object raw) {
        long conceptId = extractLongId(raw);
        Concept concept = conceptService.findById(conceptId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Concept introuvable : " + conceptId));
        return conceptMapper.convert(concept);
    }

    /** One of the project's own documents: a document of another project is refused. */
    private DocumentSummaryDTO coerceDocumentId(ActionUnitDTO project, Object raw) {
        long documentId = extractLongId(raw);
        DocumentDTO document;
        try {
            document = documentService.findDtoById(documentId);
        } catch (RuntimeException ex) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, DOCUMENT_NOT_FOUND + documentId);
        }
        if (document == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, DOCUMENT_NOT_FOUND + documentId);
        }
        ActionUnitSummaryDTO owner = document.getActionUnit();
        if (owner == null || !Objects.equals(owner.getId(), project.getId())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Le document " + documentId + " n'appartient pas à ce projet");
        }
        return new DocumentSummaryDTO(document);
    }

    private PersonDTO coercePersonId(Object raw) {
        long personId = extractLongId(raw);
        Person person = personService.findById(personId);
        if (person == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Personne introuvable : " + personId);
        }
        return personMapper.convert(person);
    }

    private SpatialUnitSummaryDTO coerceSpatialUnitId(Object raw) {
        long placeId = extractLongId(raw);
        try {
            return new SpatialUnitSummaryDTO(spatialUnitService.findById(placeId));
        } catch (RuntimeException ex) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Lieu introuvable : " + placeId);
        }
    }

    private static Integer coerceIntegerAnswer(Object raw) {
        if (raw instanceof Number n) return n.intValue();
        try {
            return Integer.parseInt(String.valueOf(raw).trim());
        } catch (NumberFormatException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Entier attendu, reçu : " + raw);
        }
    }

    private static Boolean coerceBooleanAnswer(Object raw) {
        if (raw instanceof Boolean b) return b;
        String text = String.valueOf(raw).trim();
        if ("true".equalsIgnoreCase(text)) return Boolean.TRUE;
        if ("false".equalsIgnoreCase(text)) return Boolean.FALSE;
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Booléen attendu (true ou false), reçu : " + raw);
    }

    private static Double coerceDecimalAnswer(Object raw) {
        if (raw instanceof Number n) return n.doubleValue();
        try {
            return Double.parseDouble(String.valueOf(raw).trim());
        } catch (NumberFormatException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Nombre décimal attendu, reçu : " + raw);
        }
    }

    private static OffsetDateTime coerceDateTimeAnswer(Object raw) {
        if (raw instanceof OffsetDateTime odt) return odt;
        String value = String.valueOf(raw).trim();
        try {
            // Un champ de date envoie souvent juste le jour, sans heure ni offset (DateRenderer côté React) :
            // OffsetDateTime.parse seul le rejetterait.
            if (value.length() <= 10) {
                return LocalDate.parse(value).atStartOfDay(ZoneOffset.UTC).toOffsetDateTime();
            }
            return OffsetDateTime.parse(value);
        } catch (DateTimeParseException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Date invalide, reçu : " + raw);
        }
    }

    private static long extractLongId(Object raw) {
        if (raw instanceof Number n) {
            return n.longValue();
        }
        if (raw instanceof String s) {
            try {
                return Long.parseLong(s.trim());
            } catch (NumberFormatException ignored) {
                // falls through to the error below
            }
        }
        if (raw instanceof Map<?, ?> m) {
            Object id = m.get("id");
            if (id == null) id = m.get("resourceId");
            if (id instanceof Number n) return n.longValue();
            if (id instanceof String s) {
                try {
                    return Long.parseLong(s.trim());
                } catch (NumberFormatException ignored) {
                    // falls through to the error below
                }
            }
        }
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Identifiant numérique attendu, reçu : " + raw);
    }

    /**
     * Écrit {@code value} sur la propriété {@code ActionUnitDTO} que {@code field.getValueBinding()}
     * désigne, par réflexion — miroir en écriture de la lecture faite par
     * {@code ProjectAnswersProjector}.
     */
    @SuppressWarnings("unchecked")
    private static Collection<ConceptDTO> readConceptsBinding(ActionUnitDTO dto, CustomField field) {
        PropertyDescriptor descriptor = BeanUtils.getPropertyDescriptor(ActionUnitDTO.class, field.getValueBinding());
        Method getter = descriptor == null ? null : descriptor.getReadMethod();
        if (getter == null) return List.of();
        try {
            Object value = getter.invoke(dto);
            return value instanceof Collection<?> c ? (Collection<ConceptDTO>) c : List.of();
        } catch (ReflectiveOperationException e) {
            return List.of();
        }
    }

    /** A concept's id — a ConceptDTO the project holds, or a raw id from the request. */
    private static Long conceptIdOf(Object item) {
        return item instanceof ConceptDTO concept ? concept.getId() : extractLongId(item);
    }

    private static void writeAnswerBinding(ActionUnitDTO dto, CustomField field, Object value) {
        String binding = field.getValueBinding();
        if (binding == null || binding.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Champ sans liaison : " + field.getId());
        }
        PropertyDescriptor descriptor = BeanUtils.getPropertyDescriptor(ActionUnitDTO.class, binding);
        Method setter = descriptor == null ? null : descriptor.getWriteMethod();
        if (setter == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Champ non modifiable : " + field.getId());
        }
        try {
            setter.invoke(dto, value);
        } catch (ReflectiveOperationException | IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Valeur invalide pour " + field.getId() + " : " + e.getMessage());
        }
    }

    private void applyMainLocation(ActionUnitDTO dto, String mainLocationId) {
        if (mainLocationId == null || mainLocationId.isBlank()) {
            dto.setMainLocation(null);
            return;
        }
        long placeId = parseLong(mainLocationId.trim());
        try {
            dto.setMainLocation(new SpatialUnitSummaryDTO(spatialUnitService.findById(placeId)));
        } catch (RuntimeException ex) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Lieu introuvable: " + placeId);
        }
    }

    private void applySpatialContext(ActionUnitDTO dto, List<String> spatialContextSpatialUnitIds) {
        if (spatialContextSpatialUnitIds == null) {
            return;
        }
        LinkedHashSet<SpatialUnitSummaryDTO> context = new LinkedHashSet<>();
        for (String rawId : spatialContextSpatialUnitIds) {
            if (rawId == null || rawId.isBlank()) {
                continue;
            }
            long placeId = parseLong(rawId.trim());
            try {
                context.add(new SpatialUnitSummaryDTO(spatialUnitService.findById(placeId)));
            } catch (RuntimeException ex) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Lieu introuvable: " + placeId);
            }
        }
        dto.setSpatialContext(context);
    }

    /**
     * Institutions que l'utilisateur peut consulter.
     * Tri et pagination appliqués sur la liste déjà portée par {@link ProjectApiCaller#institutions()}
     * (chargée une seule fois lors de l'appel à {@link #requireCaller()}).
     */
    public Page<InstitutionDTO> pageAccessibleOrganizations(ProjectApiCaller caller, int offset, int limit, List<String> sortParams) {
        // Each "champ:direction" in turn, the next one breaking the ties of the previous ones.
        Sort sort = sortParams == null || sortParams.isEmpty()
                ? parseOrganizationSort(null)
                : sortParams.stream().map(ProjectApiService::parseOrganizationSort).reduce(Sort::and).orElseThrow();
        List<InstitutionDTO> sorted = sortInstitutions(caller.institutions(), sort);
        long total = sorted.size();
        int from = Math.min(offset, (int) total);
        int to = Math.min(offset + limit, (int) total);
        List<InstitutionDTO> slice = sorted.subList(from, to);
        Pageable pageable = PageRequest.of(limit > 0 ? offset / limit : 0, limit, sort);
        return new PageImpl<>(slice, pageable, total);
    }

    /**
     * @param filter per-column filters (parity with {@link #pageAccessibleProjects}'s own {@code
     *               f.<key>} support) — already parsed and validated by
     *               {@link RecordingUnitListFilter#parse}; {@link RecordingUnitListFilter#EMPTY}
     *               for no filtering.
     */
    public Page<RecordingUnitDTO> pageRecordingUnitsForProject(
            ProjectApiCaller caller,
            String projectIdOrKey,
            int offset,
            int limit,
            String sortParam,
            String search,
            RecordingUnitListFilter filter) {
        return pageRecordingUnitsForProject(caller, projectIdOrKey, new ListWindow(offset, limit, sortParam, search),
                filter, FieldQuery.NONE, TreeRequest.OFF);
    }

    /**
     * The project's recording units, or with {@code tree} their tree inside the project: the units none
     * of whose parents belongs to the project, or — with {@code tree.parentId()} — the children of that unit
     * that belong to it ({@link RecordingUnitService#findTreeInScope}).
     */
    public Page<RecordingUnitDTO> pageRecordingUnitsForProject(
            ProjectApiCaller caller,
            String projectIdOrKey,
            ListWindow window,
            RecordingUnitListFilter filter,
            FieldQuery fieldQuery,
            TreeRequest tree) {
        if (tree.parentId() != null && !tree.enabled()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "parent n'a de sens qu'avec tree=true");
        }
        // Authorization first, same order pageAccessibleProjects/requireAccessibleProject follow
        // everywhere else in this service — a caller with no access to the project must never learn
        // anything about it, including whether its sort/filter params would otherwise be valid.
        AccessibleProjectForApi row = requireAccessibleProject(caller, projectIdOrKey);
        Sort sort = sortOr(fieldQuery, window.sort(), ProjectApiService::parseRecordingUnitSort);
        FilterDTO filterDTO = filter.toFilterDTO(window.search());
        filterDTO.setFieldQuery(fieldQuery);
        if (tree.enabled()) {
            return recordingUnitService.findTreeInScope(
                    RecordingUnitSpec.recordingUnitInActionUnit(row.actionUnit().getId()),
                    window.limit(), window.offset(), sort, filterDTO, tree.parentId());
        }
        return recordingUnitService.findByActionUnitId(row.actionUnit().getId(), window.limit(), window.offset(), sort, filterDTO);
    }

    /**
     * Nombre de mobiliers du projet — un seul appel, pour {@code _counts.finds} sur le détail
     * uniquement (jamais batché sur une page de liste, qui ne l'affiche pas).
     */
    public long countFindsForProject(AccessibleProjectForApi row) {
        Integer count = specimenService.countByActionContext(row.actionUnit());
        return count == null ? 0L : count;
    }

    /**
     * Nombre de phases du projet — même pattern que {@link #countFindsForProject}, détail
     * uniquement.
     */
    public long countPhasesForProject(AccessibleProjectForApi row) {
        return phaseService.countByActionContext(row.actionUnit());
    }

    /**
     * Nombre de contenants du projet — même pattern que {@link #countPhasesForProject}, détail
     * uniquement.
     */
    public long countContainersForProject(AccessibleProjectForApi row) {
        return containerService.countByActionContext(row.actionUnit());
    }
    // See countPhasesForProject just above for the same pattern.

    /** Nombre de documents du projet — détail uniquement, même pattern que {@link #countPhasesForProject}. */
    public long countDocumentsForProject(AccessibleProjectForApi row) {
        return documentService.countByActionContext(row.actionUnit());
    }

    /** Nombre d'études du projet — détail uniquement, même pattern que {@link #countDocumentsForProject}. */
    public long countStudiesForProject(AccessibleProjectForApi row) {
        return studyService.countByActionContext(row.actionUnit());
    }

    private static final Set<String> ALLOWED_DOCUMENT_SORT_FIELDS =
            Set.of(DocumentSpec.IDENTIFIER_FILTER, "title", CREATION_TIME, "id");

    /** Same contract as {@link #parsePhaseSort} — an unknown property is a 400. */
    static Sort parseDocumentSort(String sortParam) {
        if (sortParam == null || sortParam.isBlank()) {
            return Sort.by(Sort.Direction.ASC, DocumentSpec.IDENTIFIER_FILTER).and(Sort.by(Sort.Direction.ASC, "id"));
        }
        String[] parts = sortParam.split(":", 2);
        String property = parts[0].trim();
        if (!ALLOWED_DOCUMENT_SORT_FIELDS.contains(property)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Champ de tri inconnu : " + property);
        }
        Sort primary = Sort.by(sortDirection(parts), property);
        return "id".equals(property) ? primary : primary.and(Sort.by(Sort.Direction.ASC, "id"));
    }

    /**
     * Page de documents d'un projet ({@code GET /api/v1/projects/{id}/documents}) — pendant de
     * {@link #pagePhasesForProject} : recherche libre sur {@code identifier}, tri sur une liste blanche et
     * le contrat {@code f.<clé>} par colonne.
     */
    public Page<DocumentDTO> pageDocumentsForProject(
            ProjectApiCaller caller,
            String projectIdOrKey,
            int offset,
            int limit,
            String sortParam,
            String search,
            FieldQuery fieldQuery) {
        AccessibleProjectForApi row = requireAccessibleProject(caller, projectIdOrKey);
        Sort sort = sortOr(fieldQuery, sortParam, ProjectApiService::parseDocumentSort);
        Pageable pageable = PageRequest.of(limit > 0 ? offset / limit : 0, limit, sort);
        FilterDTO filterDTO = new FilterDTO();
        filterDTO.setFieldQuery(fieldQuery);
        filterDTO.add(DocumentSpec.ACTION_UNIT_FILTER, List.of(row.actionUnit().getId()), FilterDTO.FilterType.CONTAINS);
        SearchMode.addSearch(filterDTO, DocumentSpec.IDENTIFIER_FILTER, search);
        InstitutionDTO institution = row.actionUnit().getCreatedByInstitution();
        return documentService.searchDocuments(institution, filterDTO, pageable);
    }

    /**
     * Page of the documents linked to one entity — the Documents tab of a recording unit, a find, a place, a
     * phase or a container. Same search, sort whitelist and {@code f.<key>} contract as the project's.
     * The caller's access to the entity is checked by the caller of this method.
     */
    public Page<DocumentDTO> pageDocumentsLinkedTo(
            DocumentLinkKind kind,
            long targetId,
            InstitutionDTO institution,
            ListWindow window,
            FieldQuery fieldQuery) {
        Sort sort = sortOr(fieldQuery, window.sort(), ProjectApiService::parseDocumentSort);
        int limit = window.limit();
        Pageable pageable = PageRequest.of(limit > 0 ? window.offset() / limit : 0, limit, sort);
        FilterDTO filterDTO = new FilterDTO();
        filterDTO.setFieldQuery(fieldQuery);
        SearchMode.addSearch(filterDTO, DocumentSpec.IDENTIFIER_FILTER, window.search());
        return documentService.searchDocumentsLinkedTo(institution, kind, targetId, filterDTO, pageable);
    }

    /** Whether the caller can write documents on this project — one boolean for a whole page. */
    public boolean canEditDocumentsForProject(ProjectApiCaller caller, String projectIdOrKey, String lang) {
        AccessibleProjectForApi row = requireAccessibleProject(caller, projectIdOrKey);
        InstitutionDTO institution = row.actionUnit().getCreatedByInstitution();
        UserInfo userInfo = new UserInfo(institution, caller.person(), lang);
        return profilePermissionService.hasProjectPermission(userInfo, row.actionUnit().getId(),
                PermissionConstants.INSTANCE_EDIT_DOCUMENTS,
                PermissionConstants.ORGANIZATION_EDIT_DOCUMENTS,
                PermissionConstants.PROJECT_EDIT_DOCUMENTS);
    }

    private static final Set<String> ALLOWED_CONTAINER_SORT_FIELDS =
            Set.of(ContainerSpec.IDENTIFIER_FILTER, CREATION_TIME, "id");

    /**
     * Same contract as {@link #parsePhaseSort} — an unknown property is a 400.
     */
    static Sort parseContainerSort(String sortParam) {
        if (sortParam == null || sortParam.isBlank()) {
            return Sort.by(Sort.Direction.ASC, ContainerSpec.IDENTIFIER_FILTER).and(Sort.by(Sort.Direction.ASC, "id"));
        }
        String[] parts = sortParam.split(":", 2);
        String property = parts[0].trim();
        if (!ALLOWED_CONTAINER_SORT_FIELDS.contains(property)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Champ de tri inconnu : " + property);
        }
        Sort primary = Sort.by(sortDirection(parts), property);
        return "id".equals(property) ? primary : primary.and(Sort.by(Sort.Direction.ASC, "id"));
    }

    /**
     * Page de contenants d'un projet ({@code GET /api/v1/projects/{id}/containers}) — pendant
     * réduit de {@link #pagePhasesForProject} : recherche libre sur {@code identifier} et tri sur
     * une petite liste blanche, sans le contrat {@code f.<clé>} par colonne.
     */
    public Page<ContainerDTO> pageContainersForProject(
            ProjectApiCaller caller,
            String projectIdOrKey,
            int offset,
            int limit,
            String sortParam,
            String search) {
        return pageContainersForProject(caller, projectIdOrKey, offset, limit, sortParam, search, FieldQuery.NONE);
    }

    public Page<ContainerDTO> pageContainersForProject(
            ProjectApiCaller caller,
            String projectIdOrKey,
            int offset,
            int limit,
            String sortParam,
            String search,
            FieldQuery fieldQuery) {
        AccessibleProjectForApi row = requireAccessibleProject(caller, projectIdOrKey);
        Sort sort = sortOr(fieldQuery, sortParam, ProjectApiService::parseContainerSort);
        Pageable pageable = PageRequest.of(limit > 0 ? offset / limit : 0, limit, sort);
        FilterDTO filterDTO = new FilterDTO();
        filterDTO.setFieldQuery(fieldQuery);
        filterDTO.add(ContainerSpec.ACTION_UNIT_FILTER, List.of(row.actionUnit().getId()), FilterDTO.FilterType.CONTAINS);
        SearchMode.addSearch(filterDTO, ContainerSpec.IDENTIFIER_FILTER, search);
        InstitutionDTO institution = row.actionUnit().getCreatedByInstitution();
        return containerService.searchContainers(institution, filterDTO, pageable);
    }

    /**
     * Whether the caller can write containers on this project — a single boolean for the whole
     * {@link #pageContainersForProject} page, same pattern as {@link #canEditPhasesForProject}.
     */
    public boolean canEditContainersForProject(ProjectApiCaller caller, String projectIdOrKey, String lang) {
        AccessibleProjectForApi row = requireAccessibleProject(caller, projectIdOrKey);
        InstitutionDTO institution = row.actionUnit().getCreatedByInstitution();
        UserInfo userInfo = new UserInfo(institution, caller.person(), lang);
        return profilePermissionService.hasProjectPermission(userInfo, row.actionUnit().getId(),
                PermissionConstants.INSTANCE_EDIT_CONTAINERS,
                PermissionConstants.ORGANIZATION_EDIT_CONTAINERS,
                PermissionConstants.PROJECT_EDIT_CONTAINERS);
    }

    private static final Set<String> ALLOWED_STUDY_SORT_FIELDS =
            Set.of(StudySpec.IDENTIFIER_FILTER, CREATION_TIME, "id");

    /**
     * Same contract as {@link #parseContainerSort} — an unknown property is a 400.
     */
    static Sort parseStudySort(String sortParam) {
        if (sortParam == null || sortParam.isBlank()) {
            return Sort.by(Sort.Direction.ASC, StudySpec.IDENTIFIER_FILTER).and(Sort.by(Sort.Direction.ASC, "id"));
        }
        String[] parts = sortParam.split(":", 2);
        String property = parts[0].trim();
        if (!ALLOWED_STUDY_SORT_FIELDS.contains(property)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Champ de tri inconnu : " + property);
        }
        Sort primary = Sort.by(sortDirection(parts), property);
        return "id".equals(property) ? primary : primary.and(Sort.by(Sort.Direction.ASC, "id"));
    }

    /**
     * Page d'études d'un projet ({@code GET /api/v1/projects/{id}/studies}) : recherche libre sur
     * {@code identifier} et tri sur une petite liste blanche, comme les contenants.
     */
    public Page<StudyDTO> pageStudiesForProject(
            ProjectApiCaller caller,
            String projectIdOrKey,
            int offset,
            int limit,
            String sortParam,
            String search,
            FieldQuery fieldQuery) {
        AccessibleProjectForApi row = requireAccessibleProject(caller, projectIdOrKey);
        Sort sort = sortOr(fieldQuery, sortParam, ProjectApiService::parseStudySort);
        Pageable pageable = PageRequest.of(limit > 0 ? offset / limit : 0, limit, sort);
        FilterDTO filterDTO = new FilterDTO();
        filterDTO.setFieldQuery(fieldQuery);
        filterDTO.add(StudySpec.ACTION_UNIT_FILTER, List.of(row.actionUnit().getId()), FilterDTO.FilterType.CONTAINS);
        SearchMode.addSearch(filterDTO, StudySpec.IDENTIFIER_FILTER, search);
        InstitutionDTO institution = row.actionUnit().getCreatedByInstitution();
        return studyService.searchStudies(institution, filterDTO, pageable);
    }

    /** Whether the caller can write studies on this project: one boolean for the whole page. */
    public boolean canEditStudiesForProject(ProjectApiCaller caller, String projectIdOrKey, String lang) {
        AccessibleProjectForApi row = requireAccessibleProject(caller, projectIdOrKey);
        InstitutionDTO institution = row.actionUnit().getCreatedByInstitution();
        UserInfo userInfo = new UserInfo(institution, caller.person(), lang);
        return profilePermissionService.hasProjectPermission(userInfo, row.actionUnit().getId(),
                PermissionConstants.INSTANCE_EDIT_STUDIES,
                PermissionConstants.ORGANIZATION_EDIT_STUDIES,
                PermissionConstants.PROJECT_EDIT_STUDIES);
    }

    private static final Set<String> ALLOWED_FIND_SORT_FIELDS =
            Set.of(SpecimenSpec.FULL_IDENTIFIER_FILTER, "collectionDate", CREATION_TIME, "id");

    /**
     * Same contract as {@link #parseRecordingUnitSort} — an unknown property is a 400, not a
     * silent fallback (unlike {@link #parseSortWithStableId}, which several other list endpoints
     * use and which is deliberately lenient; reusing it here would mask a client's own sort typo).
     */
    static Sort parseFindSort(String sortParam) {
        if (sortParam == null || sortParam.isBlank()) {
            return Sort.by(Sort.Direction.ASC, SpecimenSpec.FULL_IDENTIFIER_FILTER).and(Sort.by(Sort.Direction.ASC, "id"));
        }
        String[] parts = sortParam.split(":", 2);
        String property = parts[0].trim();
        if (!ALLOWED_FIND_SORT_FIELDS.contains(property)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Champ de tri inconnu : " + property);
        }
        Sort primary = Sort.by(sortDirection(parts), property);
        return "id".equals(property) ? primary : primary.and(Sort.by(Sort.Direction.ASC, "id"));
    }

    /**
     * Page de mobiliers d'un projet ({@code GET /api/v1/projects/{id}/finds}) — pendant réduit
     * de {@link #pageRecordingUnitsForProject} : recherche libre sur {@code fullIdentifier} et tri
     * sur une petite liste blanche, sans le contrat {@code f.<clé>} par colonne (pas encore
     * construit côté mobilier — voir le plan de migration React, lot Mobilier).
     */
    public Page<SpecimenDTO> pageFindsForProject(
            ProjectApiCaller caller,
            String projectIdOrKey,
            int offset,
            int limit,
            String sortParam,
            String search) {
        return pageFindsForProject(caller, projectIdOrKey, offset, limit, sortParam, search, FieldQuery.NONE);
    }

    public Page<SpecimenDTO> pageFindsForProject(
            ProjectApiCaller caller,
            String projectIdOrKey,
            int offset,
            int limit,
            String sortParam,
            String search,
            FieldQuery fieldQuery) {
        AccessibleProjectForApi row = requireAccessibleProject(caller, projectIdOrKey);
        Sort sort = sortOr(fieldQuery, sortParam, ProjectApiService::parseFindSort);
        Pageable pageable = PageRequest.of(limit > 0 ? offset / limit : 0, limit, sort);
        FilterDTO filterDTO = new FilterDTO();
        filterDTO.setFieldQuery(fieldQuery);
        SearchMode.addSearch(filterDTO, SpecimenSpec.FULL_IDENTIFIER_FILTER, search);
        InstitutionDTO institution = row.actionUnit().getCreatedByInstitution();
        return specimenService.searchSpecimenInActionUnit(institution, row.actionUnit(), filterDTO, pageable);
    }

    /**
     * Whether the caller can write finds on this project — a single boolean for the whole
     * {@link #pageFindsForProject} page, same pattern as {@link #canEditRecordingUnitsForProject}.
     */
    public boolean canEditFindsForProject(ProjectApiCaller caller, String projectIdOrKey, String lang) {
        AccessibleProjectForApi row = requireAccessibleProject(caller, projectIdOrKey);
        InstitutionDTO institution = row.actionUnit().getCreatedByInstitution();
        UserInfo userInfo = new UserInfo(institution, caller.person(), lang);
        return profilePermissionService.hasProjectPermission(userInfo, row.actionUnit().getId(),
                PermissionConstants.INSTANCE_EDIT_FINDS,
                PermissionConstants.ORGANIZATION_EDIT_FINDS,
                PermissionConstants.PROJECT_EDIT_FINDS);
    }

    /** The right to delete this project's records — one answer for a whole project-scoped list page. */
    public boolean canDeleteEntitiesForProject(ProjectApiCaller caller, String projectIdOrKey, String lang) {
        AccessibleProjectForApi row = requireAccessibleProject(caller, projectIdOrKey);
        InstitutionDTO institution = row.actionUnit().getCreatedByInstitution();
        UserInfo userInfo = new UserInfo(institution, caller.person(), lang);
        return profilePermissionService.hasDeleteEntitiesPermission(userInfo, row.actionUnit().getId());
    }

    /** The "validateur" right on this project's entities — one answer for a whole project-scoped list page. */
    public boolean canValidateForProject(ProjectApiCaller caller, String projectIdOrKey, String lang) {
        AccessibleProjectForApi row = requireAccessibleProject(caller, projectIdOrKey);
        InstitutionDTO institution = row.actionUnit().getCreatedByInstitution();
        UserInfo userInfo = new UserInfo(institution, caller.person(), lang);
        return profilePermissionService.hasValidatePermission(userInfo, row.actionUnit().getId());
    }

    public boolean canEditRecordingUnitsForProject(ProjectApiCaller caller, String projectIdOrKey, String lang) {
        AccessibleProjectForApi row = requireAccessibleProject(caller, projectIdOrKey);
        InstitutionDTO institution = row.actionUnit().getCreatedByInstitution();
        UserInfo userInfo = new UserInfo(institution, caller.person(), lang);
        return profilePermissionService.hasProjectPermission(userInfo, row.actionUnit().getId(),
                PermissionConstants.INSTANCE_EDIT_RECORDING_UNITS,
                PermissionConstants.ORGANIZATION_EDIT_RECORDING_UNITS,
                PermissionConstants.PROJECT_EDIT_RECORDING_UNITS);
    }

    /**
     * Documents rattachés au projet (unité d'action) via la table {@code action_unit_document}.
     */
    @Transactional(readOnly = true)
    public List<DocumentResource> listDocumentsForAccessibleProject(ProjectApiCaller caller, String projectIdOrKey) {
        AccessibleProjectForApi row = requireAccessibleProject(caller, projectIdOrKey);
        return toSortedDocumentResources(documentService.findForActionUnit(row.actionUnit()));
    }

    /**
     * Revision history for the fiche header (plan §4/§5), not a separate tab — thin wrapper over
     * {@link HistoryAuditService}, which is already entity-agnostic and used the same way by JSF's
     * {@code AbstractSingleEntityPanel} for every entity type, not just Project.
     */
    @Transactional(readOnly = true)
    public List<ProjectHistoryEntryResource> listHistoryForAccessibleProject(ProjectApiCaller caller, String projectIdOrKey) {
        AccessibleProjectForApi row = requireAccessibleProject(caller, projectIdOrKey);
        Long actionUnitId = row.actionUnit().getId();
        if (actionUnitId == null) {
            return List.of();
        }
        return historyAuditService.findAllRevisionForEntity(ActionUnitDTO.class, actionUnitId).stream()
                .sorted()
                .map(revision -> {
                    Person author = revision.revisionEntity().getUpdatedBy();
                    ProjectHistoryAuthorResource authorResource = author == null ? null
                            : new ProjectHistoryAuthorResource(author.getId(), author.getName(), author.getLastname());
                    return new ProjectHistoryEntryResource(
                            revision.revisionEntity().getRevId(),
                            revision.getDate(),
                            revision.revisionType().name(),
                            authorResource);
                })
                .toList();
    }

    private static final Set<String> ALLOWED_PHASE_SORT_FIELDS =
            Set.of(PhaseSpec.IDENTIFIER_FILTER, "orderNumber", "title", CREATION_TIME, "id");

    /**
     * Same contract as {@link #parseFindSort} — an unknown property is a 400.
     */
    static Sort parsePhaseSort(String sortParam) {
        if (sortParam == null || sortParam.isBlank()) {
            return Sort.by(Sort.Direction.ASC, "orderNumber").and(Sort.by(Sort.Direction.ASC, "id"));
        }
        String[] parts = sortParam.split(":", 2);
        String property = parts[0].trim();
        if (!ALLOWED_PHASE_SORT_FIELDS.contains(property)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Champ de tri inconnu : " + property);
        }
        Sort primary = Sort.by(sortDirection(parts), property);
        return "id".equals(property) ? primary : primary.and(Sort.by(Sort.Direction.ASC, "id"));
    }

    /**
     * Page de phases d'un projet ({@code GET /api/v1/projects/{id}/phases}) — pendant réduit de
     * {@link #pageFindsForProject} : recherche libre sur {@code identifier} et tri sur une petite
     * liste blanche, sans le contrat {@code f.<clé>} par colonne (voir le plan de migration React,
     * lot Phases).
     */
    public Page<PhaseDTO> pagePhasesForProject(
            ProjectApiCaller caller,
            String projectIdOrKey,
            int offset,
            int limit,
            String sortParam,
            String search) {
        return pagePhasesForProject(caller, projectIdOrKey, offset, limit, sortParam, search, FieldQuery.NONE);
    }

    public Page<PhaseDTO> pagePhasesForProject(
            ProjectApiCaller caller,
            String projectIdOrKey,
            int offset,
            int limit,
            String sortParam,
            String search,
            FieldQuery fieldQuery) {
        AccessibleProjectForApi row = requireAccessibleProject(caller, projectIdOrKey);
        Sort sort = sortOr(fieldQuery, sortParam, ProjectApiService::parsePhaseSort);
        Pageable pageable = PageRequest.of(limit > 0 ? offset / limit : 0, limit, sort);
        FilterDTO filterDTO = new FilterDTO();
        filterDTO.setFieldQuery(fieldQuery);
        filterDTO.add(PhaseSpec.ACTION_UNIT_FILTER, List.of(row.actionUnit().getId()), FilterDTO.FilterType.CONTAINS);
        SearchMode.addSearch(filterDTO, PhaseSpec.IDENTIFIER_FILTER, search);
        InstitutionDTO institution = row.actionUnit().getCreatedByInstitution();
        return phaseService.searchPhases(institution, filterDTO, pageable);
    }

    /**
     * Whether the caller can write phases on this project — a single boolean for the whole
     * {@link #pagePhasesForProject} page, same pattern as {@link #canEditFindsForProject}.
     */
    public boolean canEditPhasesForProject(ProjectApiCaller caller, String projectIdOrKey, String lang) {
        AccessibleProjectForApi row = requireAccessibleProject(caller, projectIdOrKey);
        InstitutionDTO institution = row.actionUnit().getCreatedByInstitution();
        UserInfo userInfo = new UserInfo(institution, caller.person(), lang);
        return profilePermissionService.hasProjectPermission(userInfo, row.actionUnit().getId(),
                PermissionConstants.INSTANCE_EDIT_PHASES,
                PermissionConstants.ORGANIZATION_EDIT_PHASES,
                PermissionConstants.PROJECT_EDIT_PHASES);
    }

    /**
     * Supprime une UE par sa clé primaire (recording_unit_id), avec contrôle d'écriture.
     */
    @Transactional
    public void deleteRecordingUnit(ProjectApiCaller caller, long recordingUnitId, String acceptLanguage) {
        deleteRecordingUnit(caller, recordingUnitId, Set.of(), acceptLanguage);
    }

    /**
     * Supprime une UE supprimée en même temps que d'autres : ses liens avec celles-ci ne bloquent pas.
     *
     * @param caller          l'appelant authentifié
     * @param recordingUnitId l'UE à supprimer
     * @param alongside       les UE supprimées avec elle
     * @param acceptLanguage  la langue de la requête
     */
    @Transactional
    public void deleteRecordingUnit(ProjectApiCaller caller, long recordingUnitId, Set<Long> alongside,
                                    String acceptLanguage) {
        RecordingUnitDTO dto = recordingUnitService.requireAccessibleRecordingUnitByPrimaryKey(
                recordingUnitId, caller.accessibleInstitutionIds());
        InstitutionDTO inst = dto.getCreatedByInstitution();
        if (inst == null || inst.getId() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unité d'enregistrement sans organisation");
        }
        String lang = primaryAcceptLanguage(acceptLanguage);
        UserInfo userInfo = new UserInfo(inst, caller.person(), lang);
        if (!profilePermissionService.hasDeleteEntitiesPermission(userInfo,
                dto.getActionUnit() != null ? dto.getActionUnit().getId() : null)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Suppression de l'unité non autorisée");
        }
        try {
            OpenApiExecutionContext.runWithUserInfo(userInfo, () -> recordingUnitService.deleteRecordingUnitById(recordingUnitId, alongside));
        } catch (IllegalStateException e) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, e.getMessage(), e);
        }
    }

    /**
     * Documents rattachés à une UE via la table {@code recording_unit_document}.
     */
    @Transactional(readOnly = true)
    public List<DocumentResource> listDocumentsForAccessibleRecordingUnit(ProjectApiCaller caller, String recordingUnitKey) {
        RecordingUnitDTO ru = recordingUnitService.findAccessibleRecordingUnitByKey(
                recordingUnitKey, caller.accessibleInstitutionIds(), null);
        requireRecordingUnitViewPermission(caller, ru);
        return toSortedDocumentResources(documentService.findForRecordingUnit(ru));
    }

    private List<DocumentResource> toSortedDocumentResources(List<Document> docs) {
        return docs.stream()
                .sorted(Comparator.comparing(Document::getId, Comparator.nullsLast(Long::compareTo)))
                .map(projectDocumentOpenApiMapper::toResource)
                .toList();
    }

    /**
     * The recording unit {@code recordingUnitKey} designates, if the caller can see it — same scope
     * and 404 as its detail.
     */
    @Transactional(readOnly = true)
    public RecordingUnitDTO requireViewableRecordingUnit(ProjectApiCaller caller, String recordingUnitKey) {
        RecordingUnitDTO ru = recordingUnitService.findAccessibleRecordingUnitByKey(
                recordingUnitKey, caller.accessibleInstitutionIds(), null);
        requireRecordingUnitViewPermission(caller, ru);
        return ru;
    }

    private void requireRecordingUnitViewPermission(ProjectApiCaller caller, RecordingUnitDTO ru) {
        if (!profilePermissionService.canViewRecordingUnit(caller.person(), ru)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Unité introuvable ou non accessible");
        }
    }

    /**
     * Mobiliers (spécimens) rattachés à une UE accessible, avec pagination (même périmètre que le détail UE).
     */
    @Transactional(readOnly = true)
    public Page<FindResource> pageFindsForAccessibleRecordingUnit(
            ProjectApiCaller caller,
            String recordingUnitKey,
            int offset,
            int limit,
            String sortParam,
            String acceptLanguage) {
        return pageFindsOfRecordingUnit(caller, recordingUnitKey, offset, limit, sortParam, null, acceptLanguage).page();
    }

    /**
     * One page of a recording unit's finds, plus the recording unit itself — what the caller needs to
     * compute the page's {@code _permissions} (its project) and bookmarks (its institution). {@code rows}
     * are the page's DTOs, in the same order, for the {@code ?fields=} answers projection.
     */
    public record RecordingUnitFindsPage(Page<FindResource> page, RecordingUnitDTO recordingUnit, List<SpecimenDTO> rows) {
    }

    /** Same as {@link #pageFindsForAccessibleRecordingUnit}, plus a {@code search} on fullIdentifier. */
    public RecordingUnitFindsPage pageFindsOfRecordingUnit(
            ProjectApiCaller caller,
            String recordingUnitKey,
            int offset,
            int limit,
            String sortParam,
            String search,
            String acceptLanguage) {
        return pageFindsOfRecordingUnit(caller, recordingUnitKey, new ListWindow(offset, limit, sortParam, search),
                acceptLanguage, FieldQuery.NONE);
    }

    /** Same, with sort/filters on form fields — which the specification-based search serves. */
    public RecordingUnitFindsPage pageFindsOfRecordingUnit(
            ProjectApiCaller caller,
            String recordingUnitKey,
            ListWindow window,
            String acceptLanguage,
            FieldQuery fieldQuery) {
        int limit = window.limit();
        String sortParam = window.sort();
        String search = window.search();
        RecordingUnitDTO ru = recordingUnitService.findAccessibleRecordingUnitByKey(
                recordingUnitKey, caller.accessibleInstitutionIds(), null);
        requireRecordingUnitViewPermission(caller, ru);
        InstitutionDTO institution = ru.getCreatedByInstitution();
        if (institution == null || institution.getId() == null || ru.getId() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unité d'enregistrement sans institution");
        }
        String lang = primaryAcceptLanguage(acceptLanguage);
        int pageNumber = window.offset() / limit;
        if (fieldQuery != FieldQuery.NONE) {
            FilterDTO filterDTO = new FilterDTO();
            filterDTO.setFieldQuery(fieldQuery);
            SearchMode.addSearch(filterDTO, SpecimenSpec.FULL_IDENTIFIER_FILTER, search);
            Sort sort = sortOr(fieldQuery, sortParam, ProjectApiService::parseFindSort);
            Page<SpecimenDTO> page = specimenService.searchSpecimenInRecordingUnit(
                    institution, ru, filterDTO, PageRequest.of(pageNumber, limit, sort));
            return new RecordingUnitFindsPage(page.map(findOpenApiMapper::toResource), ru, page.getContent());
        }
        Pageable pageable = PageRequest.of(pageNumber, limit);
        Page<SpecimenDTO> page = specimenService.findAllByInstitutionAndByRecordingUnitAndByFullIdentifierContainingAndByTypesAndByGlobalContaining(
                institution.getId(),
                ru.getId(),
                search != null && !search.isBlank() ? search : null,
                null,
                null,
                lang,
                sortParam,
                pageable);
        return new RecordingUnitFindsPage(page.map(findOpenApiMapper::toResource), ru, page.getContent());
    }

    /** One page of recording units scoped to something other than a project, and the project they belong to. */
    public record ScopedRecordingUnitPage(Page<RecordingUnitDTO> page, Long projectId) {
    }

    /**
     * Direct children of an accessible recording unit ({@code GET /recording-units/{id}/children}),
     * same search/sort/{@code f.*} contract as {@link #pageRecordingUnitsForProject}.
     */
    public ScopedRecordingUnitPage pageRecordingUnitChildren(
            ProjectApiCaller caller,
            String recordingUnitKey,
            int offset,
            int limit,
            String sortParam,
            String search,
            RecordingUnitListFilter filter) {
        return pageRecordingUnitChildren(caller, recordingUnitKey, new ListWindow(offset, limit, sortParam, search),
                filter, FieldQuery.NONE, TreeRequest.OFF);
    }

    /**
     * {@code tree}: the tree view's children — with a search or a filter, only those leading to a match; with
     * {@code tree.withMatchCount()}, also the number of units below that match (see
     * {@link RecordingUnitService#findChildrenOfTree}).
     */
    public ScopedRecordingUnitPage pageRecordingUnitChildren(
            ProjectApiCaller caller,
            String recordingUnitKey,
            ListWindow window,
            RecordingUnitListFilter filter,
            FieldQuery fieldQuery,
            TreeRequest tree) {
        RecordingUnitDTO parent = recordingUnitService.findAccessibleRecordingUnitByKey(
                recordingUnitKey, caller.accessibleInstitutionIds(), null);
        requireRecordingUnitViewPermission(caller, parent);
        Sort sort = sortOr(fieldQuery, window.sort(), ProjectApiService::parseRecordingUnitSort);
        FilterDTO filterDTO = filter.toFilterDTO(window.search());
        filterDTO.setFieldQuery(fieldQuery);
        Page<RecordingUnitDTO> page = tree.enabled()
                ? recordingUnitService.findChildrenOfTree(parent.getCreatedByInstitution(), parent.getId(),
                        window.limit(), window.offset(), sort, filterDTO, tree.withMatchCount())
                : recordingUnitService.findChildrenOf(parent.getId(), window.limit(), window.offset(), sort, filterDTO);
        return new ScopedRecordingUnitPage(page, parent.getActionUnit() != null ? parent.getActionUnit().getId() : null);
    }

    /**
     * Recording units of a phase ({@code GET /phases/{id}/recording-units}). The caller must have
     * checked access to the phase itself (PhaseOpenApiService#requireAccessible) — its project is
     * this page's scope.
     */
    public Page<RecordingUnitDTO> pageRecordingUnitsForPhase(
            long phaseId,
            int offset,
            int limit,
            String sortParam,
            String search,
            RecordingUnitListFilter filter) {
        return pageRecordingUnitsForPhase(phaseId, offset, limit, sortParam, search, filter, FieldQuery.NONE);
    }

    public Page<RecordingUnitDTO> pageRecordingUnitsForPhase(
            long phaseId,
            int offset,
            int limit,
            String sortParam,
            String search,
            RecordingUnitListFilter filter,
            FieldQuery fieldQuery) {
        Sort sort = sortOr(fieldQuery, sortParam, ProjectApiService::parseRecordingUnitSort);
        FilterDTO filterDTO = filter.toFilterDTO(search);
        filterDTO.setFieldQuery(fieldQuery);
        return recordingUnitService.findByPhaseId(phaseId, limit, offset, sort, filterDTO);
    }

    /**
     * The sort for a list's pageable: none when the field query orders (its specification carries
     * the order, which a pageable sort would override), the named-key parse otherwise.
     */
    static Sort sortOr(FieldQuery fieldQuery, String sortParam, java.util.function.Function<String, Sort> named) {
        return fieldQuery.ordered() ? Sort.unsorted() : named.apply(sortParam);
    }

    /**
     * Langue principale depuis l'en-tête {@code Accept-Language} (première entrée, sans qualité).
     */
    public static String primaryAcceptLanguage(String acceptLanguage) {
        if (acceptLanguage == null || acceptLanguage.isBlank()) {
            return Locale.FRENCH.getLanguage();
        }
        String first = acceptLanguage.split(",")[0].trim();
        int semi = first.indexOf(';');
        if (semi > 0) {
            first = first.substring(0, semi).trim();
        }
        int dash = first.indexOf('-');
        return (dash > 0 ? first.substring(0, dash) : first).toLowerCase(Locale.ROOT);
    }

    // ---- Sort helpers -------------------------------------------------------

    /**
     * Résolution générique d'un paramètre de tri "field:direction".
     * Si le champ n'est pas dans {@code allowedFields}, utilise {@code defaultProperty} en préservant la direction.
     */
    private static Sort parseSort(String sortParam, Set<String> allowedFields, String defaultProperty) {
        if (sortParam == null || sortParam.isBlank()) return Sort.by(Sort.Direction.ASC, defaultProperty);
        String[] parts = sortParam.split(":", 2);
        String property = allowedFields.contains(parts[0].trim()) ? parts[0].trim() : defaultProperty;
        Sort.Direction dir = parts.length > 1 && "desc".equalsIgnoreCase(parts[1].trim())
                ? Sort.Direction.DESC : Sort.Direction.ASC;
        return Sort.by(dir, property);
    }

    /**
     * Tri avec tri secondaire stable par {@code id:asc} (sauf si le tri primaire est déjà {@code id}).
     * Défaut : {@code creationTime:desc, id:desc}.
     */
    private static Sort parseSortWithStableId(String sortParam, Set<String> allowedFields) {
        Sort defaultSort = Sort.by(Sort.Direction.DESC, CREATION_TIME).and(Sort.by(Sort.Direction.DESC, "id"));
        if (sortParam == null || sortParam.isBlank()) return defaultSort;
        String[] parts = sortParam.split(":", 2);
        String property = parts[0].trim();
        if (!allowedFields.contains(property)) return defaultSort;
        Sort.Direction dir = parts.length > 1 && "desc".equalsIgnoreCase(parts[1].trim())
                ? Sort.Direction.DESC : Sort.Direction.ASC;
        Sort primary = Sort.by(dir, property);
        return "id".equals(property) ? primary : primary.and(Sort.by(Sort.Direction.ASC, "id"));
    }

    /**
     * Tri projet : défaut {@code name:asc}, tri secondaire stable {@code id:asc} (sinon la pagination
     * n'est pas déterministe quand plusieurs projets portent le même nom), et <strong>400</strong> sur
     * un champ hors {@link #ALLOWED_PROJECT_SORT_FIELDS}.
     */
    private static Sort parseProjectSort(String sortParam) {
        if (sortParam == null || sortParam.isBlank()) {
            return Sort.by(Sort.Direction.ASC, "name").and(Sort.by(Sort.Direction.ASC, "id"));
        }
        String[] parts = sortParam.split(":", 2);
        String property = parts[0].trim();
        if (!ALLOWED_PROJECT_SORT_FIELDS.contains(property)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Champ de tri inconnu : " + property);
        }
        Sort primary = Sort.by(sortDirection(parts), property);
        return "id".equals(property) ? primary : primary.and(Sort.by(Sort.Direction.ASC, "id"));
    }

    /**
     * {@code null} sauf si le tri demandé porte sur le champ synthétique {@code recordingUnitCount}.
     * Valide le champ au passage (400 sur champ inconnu), comme {@link #parseProjectSort(String)}.
     */
    private static Sort.Direction recordingUnitCountSortDirection(String sortParam) {
        if (sortParam == null || sortParam.isBlank()) return null;
        String[] parts = sortParam.split(":", 2);
        String property = parts[0].trim();
        if (!ALLOWED_PROJECT_SORT_FIELDS.contains(property)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Champ de tri inconnu : " + property);
        }
        return RECORDING_UNIT_COUNT.equals(property) ? sortDirection(parts) : null;
    }

    private static Sort.Direction sortDirection(String[] parts) {
        return parts.length > 1 && "desc".equalsIgnoreCase(parts[1].trim())
                ? Sort.Direction.DESC : Sort.Direction.ASC;
    }

    private static Sort parseOrganizationSort(String sortParam) {
        return parseSort(sortParam, ALLOWED_ORGANIZATION_SORT_FIELDS, "name");
    }

    /**
     * Tri UE : défaut {@code creationTime:desc}, tri secondaire stable {@code id:asc} (sauf champ
     * synthétique — voir la note ci-dessous), et <strong>400</strong> sur un champ hors
     * {@link #ALLOWED_RECORDING_UNIT_SORT_FIELDS}, comme {@link #parseProjectSort(String)}. Une
     * faute de frappe dans un des 10+ champs triables introduits par
     * {@code RecordingUnitTableColumnDefaults} ne doit jamais retomber silencieusement sur le tri
     * par défaut — c'est précisément ce repli silencieux qui avait masqué le bug de {@code ?sort=}
     * que {@link #parseProjectSort(String)} corrige déjà pour le projet.
     *
     * <p>Note : sur un tri synthétique (un compteur ou un libellé de concept),
     * {@code RecordingUnitSortFilterService.stripSyntheticSort} reconstruit un {@code PageRequest}
     * sans aucun tri avant d'atteindre le repository — le départage stable par {@code id} posé ici
     * est donc perdu dans ce cas précis (le tri primaire, lui, est bien appliqué en mémoire par
     * {@code applySyntheticSort}). Comportement identique à celui de JSF ; non corrigé ici.</p>
     */
    static Sort parseRecordingUnitSort(String sortParam) {
        if (sortParam == null || sortParam.isBlank()) {
            return Sort.by(Sort.Direction.DESC, CREATION_TIME).and(Sort.by(Sort.Direction.ASC, "id"));
        }
        String[] parts = sortParam.split(":", 2);
        String property = parts[0].trim();
        if (!ALLOWED_RECORDING_UNIT_SORT_FIELDS.contains(property)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Champ de tri inconnu : " + property);
        }
        Sort primary = Sort.by(sortDirection(parts), property);
        return "id".equals(property) ? primary : primary.and(Sort.by(Sort.Direction.ASC, "id"));
    }

    public static Sort parsePlaceSort(String sortParam) {
        return parseSortWithStableId(sortParam, ALLOWED_PLACE_SORT_FIELDS);
    }

    private static List<InstitutionDTO> sortInstitutions(List<InstitutionDTO> institutions, Sort sort) {
        if (institutions.isEmpty()) return List.of();
        Comparator<InstitutionDTO> cmp = sort.stream()
                .map(ProjectApiService::institutionComparator)
                .reduce(Comparator::thenComparing)
                .orElseGet(() -> institutionComparator(new Sort.Order(Sort.Direction.ASC, "name")));
        return institutions.stream().sorted(cmp).toList();
    }

    /**
     * How institutions compare on one sort order — by name for an unknown property.
     */
    private static Comparator<InstitutionDTO> institutionComparator(Sort.Order order) {
        Comparator<InstitutionDTO> cmp = switch (order.getProperty()) {
            case "id" -> Comparator.comparing(InstitutionDTO::getId, Comparator.nullsLast(Long::compareTo));
            case IDENTIFIER -> Comparator.comparing(
                    InstitutionDTO::getIdentifier, Comparator.nullsLast(String::compareToIgnoreCase));
            case "creationDate" -> Comparator.comparing(
                    InstitutionDTO::getCreationDate, Comparator.nullsLast(Comparator.naturalOrder()));
            default -> Comparator.comparing(InstitutionDTO::getName, Comparator.nullsLast(String::compareToIgnoreCase));
        };
        return order.isDescending() ? cmp.reversed() : cmp;
    }
}
