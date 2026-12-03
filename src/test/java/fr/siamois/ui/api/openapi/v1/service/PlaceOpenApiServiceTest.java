package fr.siamois.ui.api.openapi.v1.service;

import fr.siamois.domain.models.UserInfo;
import fr.siamois.domain.models.exceptions.spatialunit.SpatialUnitAlreadyExistsException;
import fr.siamois.domain.models.exceptions.spatialunit.SpatialUnitNotFoundException;
import fr.siamois.domain.models.permissions.PermissionConstants;
import fr.siamois.domain.models.spatialunit.SpatialUnit;
import fr.siamois.domain.models.vocabulary.Concept;
import fr.siamois.domain.services.InstitutionService;
import fr.siamois.domain.services.LangService;
import fr.siamois.domain.services.permissions.ProfilePermissionService;
import fr.siamois.domain.services.spatialunit.SpatialUnitService;
import fr.siamois.domain.services.vocabulary.ConceptService;
import fr.siamois.dto.FilterDTO;
import fr.siamois.dto.entity.*;
import fr.siamois.dto.entity.vocabulary.ConceptDTO;
import fr.siamois.infrastructure.database.repositories.specs.SpatialUnitSpec;
import fr.siamois.mapper.ConceptMapper;
import fr.siamois.ui.api.openapi.v1.mapper.PlaceOpenApiMapper;
import fr.siamois.ui.api.openapi.v1.request.place.PlaceCreateRequest;
import fr.siamois.ui.api.openapi.v1.request.place.PlacePatchRequest;
import fr.siamois.ui.api.openapi.v1.resource.concept.ResolvedConceptResource;
import fr.siamois.ui.api.openapi.v1.resource.place.PlaceResource;
import fr.siamois.ui.api.openapi.v1.response.place.PlaceCreatedResponse;
import fr.siamois.ui.api.openapi.v1.response.spatialunit.PlaceListResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import fr.siamois.ui.api.openapi.v1.generic.response.geom.GeometryDTO;
import fr.siamois.ui.api.openapi.v1.generic.response.geom.MultiPolygonDTO;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import fr.siamois.ui.api.openapi.v1.resource.form.ResourceRef;
import fr.siamois.utils.context.ExecutionContextHolder;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PlaceOpenApiServiceTest {

    private final fr.siamois.domain.services.document.DocumentService documentService = mock(fr.siamois.domain.services.document.DocumentService.class);

    private static final Set<Long> SCOPE = Set.of(10L);
    private final fr.siamois.ui.api.openapi.v1.service.ValidationOpenApiService validationOpenApiService =
            mock(fr.siamois.ui.api.openapi.v1.service.ValidationOpenApiService.class);

    @Mock
    private ProjectApiService projectApiService;
    @Mock
    private InstitutionService institutionService;
    @Mock
    private SpatialUnitService spatialUnitService;
    @Mock
    private ConceptService conceptService;
    @Mock
    private ConceptMapper conceptMapper;
    @Mock
    private ProfilePermissionService profilePermissionService;
    @Mock
    private PlaceOpenApiMapper placeOpenApiMapper;
    @Mock
    private LangService langService;

    private PlaceOpenApiService service;
    private ProjectApiCaller caller;
    private PersonDTO personDto;
    private InstitutionDTO institution;

    @BeforeEach
    void setUp() {
        // The place detail counts its projects for the fiche's tab badge.
        lenient().when(projectApiService.pageAccessibleProjects(any(), any(), any(), anyInt(), anyInt(), any(), any()))
                .thenReturn(org.springframework.data.domain.Page.empty());
        service = new PlaceOpenApiService(
                projectApiService,
                institutionService,
                spatialUnitService,
                conceptService,
                conceptMapper,
                profilePermissionService,
                placeOpenApiMapper,
                langService,
                new fr.siamois.domain.services.vocabulary.FieldTextService(
                mock(fr.siamois.infrastructure.database.repositories.vocabulary.ConceptRepository.class),
                mock(fr.siamois.infrastructure.database.repositories.vocabulary.label.ConceptLabelRepository.class),
                mock(fr.siamois.infrastructure.database.repositories.vocabulary.LocalizedConceptDataRepository.class)),
                mock(ResourceBookmarkService.class), mock(EntitySiblingsService.class), validationOpenApiService, documentService);

        personDto = new PersonDTO();
        personDto.setId(1L);
        institution = new InstitutionDTO();
        institution.setId(10L);
        caller = new ProjectApiCaller(personDto, SCOPE, List.of());
    }

    @Test
    void listByOrganization_success_setsPermissionsAndResourceUri() {
        when(institutionService.findById(10L)).thenReturn(institution);

        SpatialUnitDTO dto = new SpatialUnitDTO();
        dto.setId(5L);
        dto.setName("Cave A");
        dto.setCreatedByInstitution(institution);
        Page<SpatialUnitDTO> page = new PageImpl<>(List.of(dto), PageRequest.of(0, 50), 1);
        when(spatialUnitService.searchSpatialUnits(eq(institution), any(), any())).thenReturn(page);
        when(profilePermissionService.hasOrganizationPermission(any(UserInfo.class), eq(PermissionConstants.ORGANIZATION_MANAGE_PLACES)))
                .thenReturn(true);

        PlaceResource resource = new PlaceResource();
        resource.setResourceType("places");
        resource.setId("5");
        resource.setName("Cave A");
        when(placeOpenApiMapper.toResource(eq(dto), any())).thenReturn(resource);

        PlaceListResponse response = service.listByOrganization(caller, 10L, 0, 50, "name:asc", null, "fr");

        assertThat(response.getData()).hasSize(1);
        assertThat(response.getData().get(0).getName()).isEqualTo("Cave A");
        assertThat(response.getData().get(0).getPermissions().canEdit()).isTrue();
        assertThat(response.getData().get(0).getResourceUri()).isEqualTo("/spatial-unit/5");
        assertThat(response.getMeta().total()).isEqualTo(1L);
        verify(projectApiService).assertOrganizationInCallerScope(10L, SCOPE);
    }

    @Test
    void listByOrganization_search_filtersOnName() {
        when(institutionService.findById(10L)).thenReturn(institution);
        when(spatialUnitService.searchSpatialUnits(eq(institution), any(), any()))
                .thenReturn(new PageImpl<>(List.of(), PageRequest.of(0, 50), 0));

        service.listByOrganization(caller, 10L, 0, 50, "name:asc", "cave", "fr");

        ArgumentCaptor<FilterDTO> filter = ArgumentCaptor.forClass(FilterDTO.class);
        verify(spatialUnitService).searchSpatialUnits(eq(institution), filter.capture(), any());
        assertThat(filter.getValue().valueOfAsString(SpatialUnitSpec.NAME_FILTER)).isEqualTo("cave");
    }

    @Test
    void listByOrganization_missingOrganizationId_throws400() {
        assertThatThrownBy(() -> service.listByOrganization(caller, null, 0, 50, "name:asc", null, "fr"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode().value())
                        .isEqualTo(HttpStatus.BAD_REQUEST.value()));
    }

    @Test
    void listByOrganization_unknownOrg_throws404() {
        when(institutionService.findById(10L)).thenReturn(null);

        assertThatThrownBy(() -> service.listByOrganization(caller, 10L, 0, 50, "name:asc", null, "fr"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode().value())
                        .isEqualTo(HttpStatus.NOT_FOUND.value()));
    }

    /**
     * The map walks the flat list's own query: its search, and the page the offset falls on — never only the roots.
     */
    @Test
    void pagePlaces_isTheFlatListQueryAtTheOffset() {
        Page<SpatialUnitDTO> page = new PageImpl<>(List.of(), PageRequest.of(2, 100), 0);
        when(spatialUnitService.searchSpatialUnits(eq(institution), any(), any())).thenReturn(page);

        Page<SpatialUnitDTO> result = service.pagePlaces(institution,
                new fr.siamois.ui.api.openapi.v1.request.list.ListWindow(200, 100, "name:asc", "cave"),
                fr.siamois.dto.FieldQuery.NONE);

        assertThat(result).isSameAs(page);
        ArgumentCaptor<FilterDTO> filter = ArgumentCaptor.forClass(FilterDTO.class);
        ArgumentCaptor<PageRequest> pageable = ArgumentCaptor.forClass(PageRequest.class);
        verify(spatialUnitService).searchSpatialUnits(eq(institution), filter.capture(), pageable.capture());
        assertThat(filter.getValue().valueOfAsString(SpatialUnitSpec.NAME_FILTER)).isEqualTo("cave");
        assertThat(filter.getValue().isRootOnly()).isFalse();
        assertThat(pageable.getValue().getPageNumber()).isEqualTo(2);
        assertThat(pageable.getValue().getPageSize()).isEqualTo(100);
    }

    /**
     * The organization of an organization-wide list is checked in the caller's scope.
     */
    @Test
    void requireListOrganization_checksTheCallersScope() {
        when(institutionService.findById(10L)).thenReturn(institution);

        assertThat(service.requireListOrganization(caller, 10L)).isSameAs(institution);
        verify(projectApiService).assertOrganizationInCallerScope(10L, SCOPE);
    }

    @Test
    void createPlace_success() throws SpatialUnitAlreadyExistsException {
        PlaceCreateRequest request = new PlaceCreateRequest();
        request.setOrganizationId(10L);
        request.setName("  Rue du Temple  ");
        request.setTypeConceptId(42L);

        Concept concept = new Concept();
        ConceptDTO category = new ConceptDTO();
        category.setId(42L);
        when(institutionService.findById(10L)).thenReturn(institution);
        when(profilePermissionService.hasOrganizationPermission(any(UserInfo.class), eq(PermissionConstants.ORGANIZATION_MANAGE_PLACES))).thenReturn(true);
        when(conceptService.findById(42L)).thenReturn(Optional.of(concept));
        when(conceptMapper.convert(concept)).thenReturn(category);

        SpatialUnitDTO saved = new SpatialUnitDTO();
        saved.setId(99L);
        saved.setName("Rue du Temple");
        saved.setInseeCode("L-99");
        when(spatialUnitService.save(any(UserInfo.class), any(SpatialUnitDTO.class))).thenReturn(saved);

        PlaceCreatedResponse.PlaceCreatedItem item = service.createPlace(caller, request, "fr");

        assertThat(item.getId()).isEqualTo(99L);
        assertThat(item.getName()).isEqualTo("Rue du Temple");
        assertThat(item.getCode()).isEqualTo("L-99");

        ArgumentCaptor<SpatialUnitDTO> dtoCaptor = ArgumentCaptor.forClass(SpatialUnitDTO.class);
        verify(spatialUnitService).save(any(UserInfo.class), dtoCaptor.capture());
        assertThat(dtoCaptor.getValue().getName()).isEqualTo("Rue du Temple");
        assertThat(dtoCaptor.getValue().getType().getId()).isEqualTo(42L);
        verify(projectApiService).assertOrganizationInCallerScope(10L, SCOPE);
    }

    @Test
    void createPlace_withoutWritePermission_throws403() throws SpatialUnitAlreadyExistsException {
        PlaceCreateRequest request = new PlaceCreateRequest();
        request.setOrganizationId(10L);
        request.setName("Lieu");
        request.setTypeConceptId(42L);

        when(institutionService.findById(10L)).thenReturn(institution);
        when(profilePermissionService.hasOrganizationPermission(any(UserInfo.class), eq(PermissionConstants.ORGANIZATION_MANAGE_PLACES))).thenReturn(false);

        assertThatThrownBy(() -> service.createPlace(caller, request, "fr"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode().value())
                        .isEqualTo(HttpStatus.FORBIDDEN.value()));

        verify(spatialUnitService, never()).save(any(), any());
    }

    @Test
    void createPlace_duplicateName_throws409() throws SpatialUnitAlreadyExistsException {
        PlaceCreateRequest request = new PlaceCreateRequest();
        request.setOrganizationId(10L);
        request.setName("Doublon");
        request.setTypeConceptId(42L);

        when(institutionService.findById(10L)).thenReturn(institution);
        when(profilePermissionService.hasOrganizationPermission(any(UserInfo.class), eq(PermissionConstants.ORGANIZATION_MANAGE_PLACES))).thenReturn(true);
        Concept concept = new Concept();
        when(conceptService.findById(42L)).thenReturn(Optional.of(concept));
        when(conceptMapper.convert(concept)).thenReturn(new ConceptDTO());
        when(spatialUnitService.save(any(UserInfo.class), any(SpatialUnitDTO.class)))
                .thenThrow(new SpatialUnitAlreadyExistsException("identifier", "already exists"));

        assertThatThrownBy(() -> service.createPlace(caller, request, "fr"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode().value())
                        .isEqualTo(HttpStatus.CONFLICT.value()));
    }

    @Test
    void createPlace_missingName_throws400() {
        PlaceCreateRequest request = new PlaceCreateRequest();
        request.setOrganizationId(10L);
        request.setName("   ");
        request.setTypeConceptId(42L);

        when(institutionService.findById(10L)).thenReturn(institution);
        when(profilePermissionService.hasOrganizationPermission(any(UserInfo.class), eq(PermissionConstants.ORGANIZATION_MANAGE_PLACES))).thenReturn(true);

        assertThatThrownBy(() -> service.createPlace(caller, request, "fr"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode().value())
                        .isEqualTo(HttpStatus.BAD_REQUEST.value()));
    }

    @Test
    void updatePlace_success() throws SpatialUnitAlreadyExistsException {
        SpatialUnitDTO existing = new SpatialUnitDTO();
        existing.setId(5L);
        existing.setName("Ancien");
        existing.setCreatedByInstitution(institution);

        PlacePatchRequest patch = new PlacePatchRequest();
        patch.setName("Nouveau");
        patch.setTypeConceptId(42L);

        when(spatialUnitService.findById(5L)).thenReturn(existing);
        when(profilePermissionService.hasOrganizationPermission(any(UserInfo.class), eq(PermissionConstants.ORGANIZATION_MANAGE_PLACES))).thenReturn(true);
        Concept concept = new Concept();
        ConceptDTO category = new ConceptDTO();
        category.setId(42L);
        when(conceptService.findById(42L)).thenReturn(Optional.of(concept));
        when(conceptMapper.convert(concept)).thenReturn(category);

        SpatialUnitDTO saved = new SpatialUnitDTO();
        saved.setId(5L);
        saved.setName("Nouveau");
        saved.setInseeCode("L-5");
        when(spatialUnitService.updatePlace(any(UserInfo.class), eq(5L), eq("Nouveau"), eq(category), eq(null)))
                .thenReturn(saved);

        PlaceCreatedResponse.PlaceCreatedItem item = service.updatePlace(caller, 5L, patch, "fr");

        assertThat(item.getId()).isEqualTo(5L);
        assertThat(item.getName()).isEqualTo("Nouveau");
        verify(projectApiService).assertOrganizationInCallerScope(10L, SCOPE);
    }

    @Test
    void updatePlace_textDetails_areWrittenThroughUpdatePlaceDetails() {
        SpatialUnitDTO existing = new SpatialUnitDTO();
        existing.setId(5L);
        existing.setCreatedByInstitution(institution);
        existing.setInseeCode("75056");
        existing.setLocalityName("Paris");

        PlacePatchRequest patch = new PlacePatchRequest();
        patch.setInseeCode(null);
        patch.setLocalityName("Lyon");
        patch.setShomMapNumber("7042");
        patch.setComments("à revoir");

        when(spatialUnitService.findById(5L)).thenReturn(existing);
        when(profilePermissionService.hasOrganizationPermission(any(UserInfo.class), eq(PermissionConstants.ORGANIZATION_MANAGE_PLACES))).thenReturn(true);
        when(spatialUnitService.updatePlaceDetails(eq(5L), any())).thenAnswer(invocation -> {
            SpatialUnitDTO edited = new SpatialUnitDTO();
            edited.setId(5L);
            edited.setInseeCode("75056");
            invocation.<java.util.function.Consumer<SpatialUnitDTO>>getArgument(1).accept(edited);
            existing.setInseeCode(edited.getInseeCode());
            existing.setLocalityName(edited.getLocalityName());
            existing.setShomMapNumber(edited.getShomMapNumber());
            existing.setComments(edited.getComments());
            return edited;
        });

        service.updatePlace(caller, 5L, patch, "fr");

        assertThat(existing.getInseeCode()).isNull();
        assertThat(existing.getLocalityName()).isEqualTo("Lyon");
        assertThat(existing.getShomMapNumber()).isEqualTo("7042");
        assertThat(existing.getComments()).isEqualTo("à revoir");
    }

    @Test
    void updatePlace_withoutTextDetails_doesNotCallUpdatePlaceDetails() throws SpatialUnitAlreadyExistsException {
        SpatialUnitDTO existing = new SpatialUnitDTO();
        existing.setId(5L);
        existing.setCreatedByInstitution(institution);
        PlacePatchRequest patch = new PlacePatchRequest();
        patch.setName("Nouveau");

        when(spatialUnitService.findById(5L)).thenReturn(existing);
        when(profilePermissionService.hasOrganizationPermission(any(UserInfo.class), eq(PermissionConstants.ORGANIZATION_MANAGE_PLACES))).thenReturn(true);
        SpatialUnitDTO saved = new SpatialUnitDTO();
        saved.setId(5L);
        when(spatialUnitService.updatePlace(any(UserInfo.class), eq(5L), eq("Nouveau"), eq(null), eq(null))).thenReturn(saved);

        service.updatePlace(caller, 5L, patch, "fr");

        verify(spatialUnitService, never()).updatePlaceDetails(anyLong(), any());
    }

    @Test
    void updatePlace_geomWkt_isWrittenAsTheGeometry_keepingTheCurrentSrid() throws SpatialUnitAlreadyExistsException {
        SpatialUnitDTO existing = new SpatialUnitDTO();
        existing.setId(5L);
        existing.setCreatedByInstitution(institution);
        MultiPolygonDTO current = new MultiPolygonDTO();
        current.srid = 2154;
        existing.setGeom(current);
        PlacePatchRequest patch = new PlacePatchRequest();
        patch.setGeomWkt("MULTIPOLYGON (((0 0, 10 0, 10 10, 0 0)))");

        when(spatialUnitService.findById(5L)).thenReturn(existing);
        when(profilePermissionService.hasOrganizationPermission(any(UserInfo.class), eq(PermissionConstants.ORGANIZATION_MANAGE_PLACES))).thenReturn(true);
        SpatialUnitDTO saved = new SpatialUnitDTO();
        saved.setId(5L);
        ArgumentCaptor<GeometryDTO> written = ArgumentCaptor.forClass(GeometryDTO.class);
        when(spatialUnitService.updatePlace(any(UserInfo.class), eq(5L), isNull(), isNull(), isNull(), isNull(), eq(false),
                written.capture(), eq(true))).thenReturn(saved);

        service.updatePlace(caller, 5L, patch, "fr");

        assertThat(written.getValue()).isInstanceOf(MultiPolygonDTO.class);
        assertThat(written.getValue().srid).isEqualTo(2154);
    }

    @Test
    void updatePlace_geomWkt_blankClearsTheGeometry() throws SpatialUnitAlreadyExistsException {
        SpatialUnitDTO existing = new SpatialUnitDTO();
        existing.setId(5L);
        existing.setCreatedByInstitution(institution);
        PlacePatchRequest patch = new PlacePatchRequest();
        patch.setGeomWkt("");

        when(spatialUnitService.findById(5L)).thenReturn(existing);
        when(profilePermissionService.hasOrganizationPermission(any(UserInfo.class), eq(PermissionConstants.ORGANIZATION_MANAGE_PLACES))).thenReturn(true);
        SpatialUnitDTO saved = new SpatialUnitDTO();
        saved.setId(5L);
        when(spatialUnitService.updatePlace(any(UserInfo.class), eq(5L), isNull(), isNull(), isNull(), isNull(), eq(false),
                isNull(), eq(true))).thenReturn(saved);

        service.updatePlace(caller, 5L, patch, "fr");

        verify(spatialUnitService).updatePlace(any(UserInfo.class), eq(5L), isNull(), isNull(), isNull(), isNull(), eq(false),
                isNull(), eq(true));
    }

    @Test
    void updatePlace_geomWkt_ofAnotherShapeThanAMultiPolygon_throws400() {
        SpatialUnitDTO existing = new SpatialUnitDTO();
        existing.setId(5L);
        existing.setCreatedByInstitution(institution);
        PlacePatchRequest patch = new PlacePatchRequest();
        patch.setGeomWkt("POLYGON ((0 0, 10 0, 10 10, 0 0))");

        when(spatialUnitService.findById(5L)).thenReturn(existing);
        when(profilePermissionService.hasOrganizationPermission(any(UserInfo.class), eq(PermissionConstants.ORGANIZATION_MANAGE_PLACES))).thenReturn(true);

        assertThatThrownBy(() -> service.updatePlace(caller, 5L, patch, "fr"))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("MultiPolygon est attendue");
        verifyNoMoreInteractions(spatialUnitService);
    }

    @Test
    void updatePlace_geomWkt_unreadable_throws400() {
        SpatialUnitDTO existing = new SpatialUnitDTO();
        existing.setId(5L);
        existing.setCreatedByInstitution(institution);
        PlacePatchRequest patch = new PlacePatchRequest();
        patch.setGeomWkt("MULTIPOLYGON (((0 0");

        when(spatialUnitService.findById(5L)).thenReturn(existing);
        when(profilePermissionService.hasOrganizationPermission(any(UserInfo.class), eq(PermissionConstants.ORGANIZATION_MANAGE_PLACES))).thenReturn(true);

        assertThatThrownBy(() -> service.updatePlace(caller, 5L, patch, "fr"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode().value())
                        .isEqualTo(HttpStatus.BAD_REQUEST.value()));
    }

    @Test
    void updatePlace_notFound_throws404() {
        when(spatialUnitService.findById(99L))
                .thenThrow(new SpatialUnitNotFoundException("missing"));

        PlacePatchRequest patch = new PlacePatchRequest();
        patch.setName("X");

        assertThatThrownBy(() -> service.updatePlace(caller, 99L, patch, "fr"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode().value())
                        .isEqualTo(HttpStatus.NOT_FOUND.value()));
    }

    @Test
    void updatePlace_withoutWritePermission_throws403() {
        SpatialUnitDTO existing = new SpatialUnitDTO();
        existing.setId(5L);
        existing.setCreatedByInstitution(institution);
        when(spatialUnitService.findById(5L)).thenReturn(existing);
        when(profilePermissionService.hasOrganizationPermission(any(UserInfo.class), eq(PermissionConstants.ORGANIZATION_MANAGE_PLACES))).thenReturn(false);

        PlacePatchRequest patch = new PlacePatchRequest();
        assertThatThrownBy(() -> service.updatePlace(caller, 5L, patch, "fr"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode().value())
                        .isEqualTo(HttpStatus.FORBIDDEN.value()));
    }

    @Test
    void updatePlace_duplicateName_throws409() throws SpatialUnitAlreadyExistsException {
        SpatialUnitDTO existing = new SpatialUnitDTO();
        existing.setId(5L);
        existing.setCreatedByInstitution(institution);
        when(spatialUnitService.findById(5L)).thenReturn(existing);
        when(profilePermissionService.hasOrganizationPermission(any(UserInfo.class), eq(PermissionConstants.ORGANIZATION_MANAGE_PLACES))).thenReturn(true);

        PlacePatchRequest patch = new PlacePatchRequest();
        patch.setName("Doublon");
        when(spatialUnitService.updatePlace(any(UserInfo.class), eq(5L), eq("Doublon"), eq(null), eq(null)))
                .thenThrow(new SpatialUnitAlreadyExistsException("identifier", "exists"));

        assertThatThrownBy(() -> service.updatePlace(caller, 5L, patch, "fr"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode().value())
                        .isEqualTo(HttpStatus.CONFLICT.value()));
    }

    /**
     * A caller who may not manage places is refused (403) before any link changes (bulk actions).
     */
    @Test
    void requireEditable_withoutWritePermission_throws403() {
        SpatialUnitDTO existing = new SpatialUnitDTO();
        existing.setId(5L);
        existing.setCreatedByInstitution(institution);
        when(spatialUnitService.findById(5L)).thenReturn(existing);
        when(profilePermissionService.hasOrganizationPermission(any(UserInfo.class), eq(PermissionConstants.ORGANIZATION_MANAGE_PLACES))).thenReturn(false);

        assertThatThrownBy(() -> service.requireEditable(caller, 5L, "fr"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode().value())
                        .isEqualTo(HttpStatus.FORBIDDEN.value()));
    }

    @Test
    void deletePlace_success() {
        SpatialUnitDTO existing = new SpatialUnitDTO();
        existing.setId(5L);
        existing.setCreatedByInstitution(institution);
        when(spatialUnitService.findById(5L)).thenReturn(existing);
        when(profilePermissionService.hasOrganizationPermission(any(UserInfo.class), eq(PermissionConstants.ORGANIZATION_MANAGE_PLACES))).thenReturn(true);

        service.deletePlace(caller, 5L, "fr");

        verify(spatialUnitService).deleteIfUnused(5L, java.util.Set.of());
        verify(projectApiService).assertOrganizationInCallerScope(10L, SCOPE);
    }

    @Test
    void deletePlace_inUse_throws409() {
        SpatialUnitDTO existing = new SpatialUnitDTO();
        existing.setId(5L);
        existing.setCreatedByInstitution(institution);
        when(spatialUnitService.findById(5L)).thenReturn(existing);
        when(profilePermissionService.hasOrganizationPermission(any(UserInfo.class), eq(PermissionConstants.ORGANIZATION_MANAGE_PLACES))).thenReturn(true);
        doThrow(new IllegalStateException("Impossible de supprimer : le lieu possède des lieux enfants"))
                .when(spatialUnitService).deleteIfUnused(5L, java.util.Set.of());

        assertThatThrownBy(() -> service.deletePlace(caller, 5L, "fr"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode().value())
                        .isEqualTo(HttpStatus.CONFLICT.value()));
    }

    @Test
    void deletePlace_withoutWritePermission_throws403() {
        SpatialUnitDTO existing = new SpatialUnitDTO();
        existing.setId(5L);
        existing.setCreatedByInstitution(institution);
        when(spatialUnitService.findById(5L)).thenReturn(existing);
        when(profilePermissionService.hasOrganizationPermission(any(UserInfo.class), eq(PermissionConstants.ORGANIZATION_MANAGE_PLACES))).thenReturn(false);

        assertThatThrownBy(() -> service.deletePlace(caller, 5L, "fr"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode().value())
                        .isEqualTo(HttpStatus.FORBIDDEN.value()));

        verify(spatialUnitService, never()).deleteIfUnused(anyLong(), any());
    }

    @Test
    void createPlace_nullRequest_throws400() {
        assertThatThrownBy(() -> service.createPlace(caller, null, "fr"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode().value())
                        .isEqualTo(HttpStatus.BAD_REQUEST.value()));
    }

    @Test
    void createPlace_nullOrganizationId_throws400() {
        PlaceCreateRequest request = new PlaceCreateRequest();

        assertThatThrownBy(() -> service.createPlace(caller, request, "fr"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode().value())
                        .isEqualTo(HttpStatus.BAD_REQUEST.value()));
    }

    @Test
    void createPlace_organizationNotFound_throws404() {
        PlaceCreateRequest request = new PlaceCreateRequest();
        request.setOrganizationId(10L);
        when(institutionService.findById(10L)).thenReturn(null);

        assertThatThrownBy(() -> service.createPlace(caller, request, "fr"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode().value())
                        .isEqualTo(HttpStatus.NOT_FOUND.value()));
    }

    @Test
    void createPlace_asActionManager_success() throws SpatialUnitAlreadyExistsException {
        PlaceCreateRequest request = new PlaceCreateRequest();
        request.setOrganizationId(10L);
        request.setName("Lieu");
        request.setTypeConceptId(42L);

        when(institutionService.findById(10L)).thenReturn(institution);
        when(profilePermissionService.hasOrganizationPermission(any(UserInfo.class), eq(PermissionConstants.ORGANIZATION_MANAGE_PLACES))).thenReturn(true);
        Concept concept = new Concept();
        when(conceptService.findById(42L)).thenReturn(Optional.of(concept));
        when(conceptMapper.convert(concept)).thenReturn(new ConceptDTO());

        SpatialUnitDTO saved = new SpatialUnitDTO();
        saved.setId(1L);
        saved.setName("Lieu");
        when(spatialUnitService.save(any(UserInfo.class), any(SpatialUnitDTO.class))).thenReturn(saved);

        PlaceCreatedResponse.PlaceCreatedItem item = service.createPlace(caller, request, "fr");

        assertThat(item.getId()).isEqualTo(1L);
    }

    @Test
    void createPlace_nullName_throws400() {
        PlaceCreateRequest request = new PlaceCreateRequest();
        request.setOrganizationId(10L);
        request.setTypeConceptId(42L);

        when(institutionService.findById(10L)).thenReturn(institution);
        when(profilePermissionService.hasOrganizationPermission(any(UserInfo.class), eq(PermissionConstants.ORGANIZATION_MANAGE_PLACES))).thenReturn(true);

        assertThatThrownBy(() -> service.createPlace(caller, request, "fr"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode().value())
                        .isEqualTo(HttpStatus.BAD_REQUEST.value()));
    }

    @Test
    void createPlace_missingTypeConceptId_throws400() {
        PlaceCreateRequest request = new PlaceCreateRequest();
        request.setOrganizationId(10L);
        request.setName("Lieu");

        when(institutionService.findById(10L)).thenReturn(institution);
        when(profilePermissionService.hasOrganizationPermission(any(UserInfo.class), eq(PermissionConstants.ORGANIZATION_MANAGE_PLACES))).thenReturn(true);

        assertThatThrownBy(() -> service.createPlace(caller, request, "fr"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode().value())
                        .isEqualTo(HttpStatus.BAD_REQUEST.value()));
    }

    @Test
    void createPlace_typeNotFound_throws404() {
        PlaceCreateRequest request = new PlaceCreateRequest();
        request.setOrganizationId(10L);
        request.setName("Lieu");
        request.setTypeConceptId(99L);

        when(institutionService.findById(10L)).thenReturn(institution);
        when(profilePermissionService.hasOrganizationPermission(any(UserInfo.class), eq(PermissionConstants.ORGANIZATION_MANAGE_PLACES))).thenReturn(true);
        when(conceptService.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.createPlace(caller, request, "fr"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode().value())
                        .isEqualTo(HttpStatus.NOT_FOUND.value()));
    }

    @Test
    void createPlace_withAddress_passesAddressToSave() throws SpatialUnitAlreadyExistsException {
        PlaceCreateRequest request = new PlaceCreateRequest();
        request.setOrganizationId(10L);
        request.setName("Lieu");
        request.setTypeConceptId(42L);
        FullAddress address = new FullAddress();
        address.setCity("Paris");
        request.setAddress(address);

        when(institutionService.findById(10L)).thenReturn(institution);
        when(profilePermissionService.hasOrganizationPermission(any(UserInfo.class), eq(PermissionConstants.ORGANIZATION_MANAGE_PLACES))).thenReturn(true);
        Concept concept = new Concept();
        when(conceptService.findById(42L)).thenReturn(Optional.of(concept));
        when(conceptMapper.convert(concept)).thenReturn(new ConceptDTO());
        when(spatialUnitService.save(any(UserInfo.class), any(SpatialUnitDTO.class)))
                .thenReturn(new SpatialUnitDTO());

        service.createPlace(caller, request, "fr");

        ArgumentCaptor<SpatialUnitDTO> captor = ArgumentCaptor.forClass(SpatialUnitDTO.class);
        verify(spatialUnitService).save(any(UserInfo.class), captor.capture());
        assertThat(captor.getValue().getAddress()).isSameAs(address);
    }

    @Test
    void updatePlace_nullPatch_success() throws SpatialUnitAlreadyExistsException {
        SpatialUnitDTO existing = new SpatialUnitDTO();
        existing.setId(5L);
        existing.setName("Inchangé");
        existing.setCreatedByInstitution(institution);

        when(spatialUnitService.findById(5L)).thenReturn(existing);
        when(profilePermissionService.hasOrganizationPermission(any(UserInfo.class), eq(PermissionConstants.ORGANIZATION_MANAGE_PLACES))).thenReturn(true);
        when(spatialUnitService.updatePlace(any(UserInfo.class), eq(5L), eq(null), eq(null), eq(null)))
                .thenReturn(existing);

        PlaceCreatedResponse.PlaceCreatedItem item = service.updatePlace(caller, 5L, null, "fr");

        assertThat(item.getName()).isEqualTo("Inchangé");
    }

    @Test
    void updatePlace_typeNotFound_throws404() {
        SpatialUnitDTO existing = new SpatialUnitDTO();
        existing.setId(5L);
        existing.setCreatedByInstitution(institution);
        when(spatialUnitService.findById(5L)).thenReturn(existing);
        when(profilePermissionService.hasOrganizationPermission(any(UserInfo.class), eq(PermissionConstants.ORGANIZATION_MANAGE_PLACES))).thenReturn(true);
        when(conceptService.findById(99L)).thenReturn(Optional.empty());

        PlacePatchRequest patch = new PlacePatchRequest();
        patch.setTypeConceptId(99L);

        assertThatThrownBy(() -> service.updatePlace(caller, 5L, patch, "fr"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode().value())
                        .isEqualTo(HttpStatus.NOT_FOUND.value()));
    }

    @Test
    void updatePlace_emptyName_throws400() {
        SpatialUnitDTO existing = new SpatialUnitDTO();
        existing.setId(5L);
        existing.setCreatedByInstitution(institution);
        when(spatialUnitService.findById(5L)).thenReturn(existing);
        when(profilePermissionService.hasOrganizationPermission(any(UserInfo.class), eq(PermissionConstants.ORGANIZATION_MANAGE_PLACES))).thenReturn(true);

        PlacePatchRequest patch = new PlacePatchRequest();
        patch.setName("   ");

        assertThatThrownBy(() -> service.updatePlace(caller, 5L, patch, "fr"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode().value())
                        .isEqualTo(HttpStatus.BAD_REQUEST.value()));
    }

    @Test
    void updatePlace_withAddress_passesAddressToUpdate() throws SpatialUnitAlreadyExistsException {
        SpatialUnitDTO existing = new SpatialUnitDTO();
        existing.setId(5L);
        existing.setCreatedByInstitution(institution);
        when(spatialUnitService.findById(5L)).thenReturn(existing);
        when(profilePermissionService.hasOrganizationPermission(any(UserInfo.class), eq(PermissionConstants.ORGANIZATION_MANAGE_PLACES))).thenReturn(true);

        FullAddress address = new FullAddress();
        address.setCity("Lyon");
        PlacePatchRequest patch = new PlacePatchRequest();
        patch.setAddress(address);

        SpatialUnitDTO saved = new SpatialUnitDTO();
        saved.setId(5L);
        saved.setName("Lieu");
        when(spatialUnitService.updatePlace(any(UserInfo.class), eq(5L), eq(null), eq(null), eq(address)))
                .thenReturn(saved);

        service.updatePlace(caller, 5L, patch, "fr");

        verify(spatialUnitService).updatePlace(any(UserInfo.class), eq(5L), eq(null), eq(null), eq(address));
    }

    @Test
    void updatePlace_asActionManager_success() throws SpatialUnitAlreadyExistsException {
        SpatialUnitDTO existing = new SpatialUnitDTO();
        existing.setId(5L);
        existing.setCreatedByInstitution(institution);
        when(spatialUnitService.findById(5L)).thenReturn(existing);
        when(profilePermissionService.hasOrganizationPermission(any(UserInfo.class), eq(PermissionConstants.ORGANIZATION_MANAGE_PLACES))).thenReturn(true);
        when(spatialUnitService.updatePlace(any(UserInfo.class), eq(5L), eq(null), eq(null), eq(null)))
                .thenReturn(existing);

        PlacePatchRequest patch = new PlacePatchRequest();
        service.updatePlace(caller, 5L, patch, "fr");

        verify(spatialUnitService).updatePlace(any(UserInfo.class), eq(5L), eq(null), eq(null), eq(null));
    }

    @Test
    void updatePlace_withoutOrganization_throws400() {
        SpatialUnitDTO existing = new SpatialUnitDTO();
        existing.setId(5L);
        when(spatialUnitService.findById(5L)).thenReturn(existing);

        PlacePatchRequest patch = new PlacePatchRequest();

        assertThatThrownBy(() -> service.updatePlace(caller, 5L, patch, "fr"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode().value())
                        .isEqualTo(HttpStatus.BAD_REQUEST.value()));
    }

    @Test
    void updatePlace_organizationWithoutId_throws400() {
        SpatialUnitDTO existing = new SpatialUnitDTO();
        existing.setId(5L);
        existing.setCreatedByInstitution(new InstitutionDTO());
        when(spatialUnitService.findById(5L)).thenReturn(existing);

        PlacePatchRequest patch = new PlacePatchRequest();

        assertThatThrownBy(() -> service.updatePlace(caller, 5L, patch, "fr"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode().value())
                        .isEqualTo(HttpStatus.BAD_REQUEST.value()));
    }

    @Test
    void deletePlace_notFoundOnDelete_throws404() {
        SpatialUnitDTO existing = new SpatialUnitDTO();
        existing.setId(5L);
        existing.setCreatedByInstitution(institution);
        when(spatialUnitService.findById(5L)).thenReturn(existing);
        when(profilePermissionService.hasOrganizationPermission(any(UserInfo.class), eq(PermissionConstants.ORGANIZATION_MANAGE_PLACES))).thenReturn(true);
        doThrow(new SpatialUnitNotFoundException("missing"))
                .when(spatialUnitService).deleteIfUnused(5L, java.util.Set.of());

        assertThatThrownBy(() -> service.deletePlace(caller, 5L, "fr"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode().value())
                        .isEqualTo(HttpStatus.NOT_FOUND.value()));
    }

    @Test
    void deletePlace_asActionManager_success() {
        SpatialUnitDTO existing = new SpatialUnitDTO();
        existing.setId(5L);
        existing.setCreatedByInstitution(institution);
        when(spatialUnitService.findById(5L)).thenReturn(existing);
        when(profilePermissionService.hasOrganizationPermission(any(UserInfo.class), eq(PermissionConstants.ORGANIZATION_MANAGE_PLACES))).thenReturn(true);

        service.deletePlace(caller, 5L, "fr");

        verify(spatialUnitService).deleteIfUnused(5L, java.util.Set.of());
    }

    // --- the commune of a parcel or an address ---

    private SpatialUnitDTO placeOfTheOrganization(long id) {
        SpatialUnitDTO place = new SpatialUnitDTO();
        place.setId(id);
        place.setCreatedByInstitution(institution);
        return place;
    }

    private void editorOf(SpatialUnitDTO place) throws SpatialUnitAlreadyExistsException {
        when(spatialUnitService.findById(place.getId())).thenReturn(place);
        when(profilePermissionService.hasOrganizationPermission(any(UserInfo.class), eq(PermissionConstants.ORGANIZATION_MANAGE_PLACES)))
                .thenReturn(true);
        when(spatialUnitService.updatePlace(any(UserInfo.class), eq(place.getId()), any(), any(), any())).thenReturn(place);
    }

    @Test
    void updatePlace_communeId_setsTheCommuneAsTheCaller() throws SpatialUnitAlreadyExistsException {
        SpatialUnitDTO parcel = placeOfTheOrganization(5L);
        editorOf(parcel);
        when(spatialUnitService.findById(9L)).thenReturn(placeOfTheOrganization(9L));
        PlacePatchRequest patch = new PlacePatchRequest();
        patch.setCommuneId(9L);
        UserInfo before = new UserInfo(null, new PersonDTO(), "en");
        ExecutionContextHolder.set(before);
        doAnswer(call -> {
            assertThat(ExecutionContextHolder.get().getUser()).isSameAs(caller.person());
            return null;
        }).when(spatialUnitService).setCommune(5L, 9L);

        service.updatePlace(caller, 5L, patch, "fr");

        verify(spatialUnitService).setCommune(5L, 9L);
        assertThat(ExecutionContextHolder.get()).isSameAs(before);
        ExecutionContextHolder.set(null);
    }

    @Test
    void updatePlace_explicitNullCommuneId_removesTheCommune() throws SpatialUnitAlreadyExistsException {
        editorOf(placeOfTheOrganization(5L));
        PlacePatchRequest patch = new PlacePatchRequest();
        patch.setCommuneId(null);

        service.updatePlace(caller, 5L, patch, "fr");

        verify(spatialUnitService).setCommune(5L, null);
        verify(spatialUnitService, never()).findById(9L);
    }

    @Test
    void updatePlace_withoutCommuneId_leavesTheCommuneAlone() throws SpatialUnitAlreadyExistsException {
        editorOf(placeOfTheOrganization(5L));
        PlacePatchRequest patch = new PlacePatchRequest();
        patch.setName("Autre");

        service.updatePlace(caller, 5L, patch, "fr");

        verify(spatialUnitService, never()).setCommune(anyLong(), any());
    }

    @Test
    void updatePlace_aCommuneOfAnotherOrganization_is400() throws SpatialUnitAlreadyExistsException {
        editorOf(placeOfTheOrganization(5L));
        SpatialUnitDTO foreign = new SpatialUnitDTO();
        foreign.setId(9L);
        InstitutionDTO other = new InstitutionDTO();
        other.setId(institution.getId() + 1);
        foreign.setCreatedByInstitution(other);
        when(spatialUnitService.findById(9L)).thenReturn(foreign);
        PlacePatchRequest patch = new PlacePatchRequest();
        patch.setCommuneId(9L);

        assertThatThrownBy(() -> service.updatePlace(caller, 5L, patch, "fr"))
                .isInstanceOfSatisfying(ResponseStatusException.class, e -> assertThat(e.getStatusCode().value()).isEqualTo(400));
        verify(spatialUnitService, never()).setCommune(anyLong(), any());
    }

    @Test
    void updatePlace_aPlaceThatIsNotACommune_is400() throws SpatialUnitAlreadyExistsException {
        editorOf(placeOfTheOrganization(5L));
        when(spatialUnitService.findById(9L)).thenReturn(placeOfTheOrganization(9L));
        doThrow(new IllegalArgumentException("pas une commune")).when(spatialUnitService).setCommune(5L, 9L);
        PlacePatchRequest patch = new PlacePatchRequest();
        patch.setCommuneId(9L);

        assertThatThrownBy(() -> service.updatePlace(caller, 5L, patch, "fr"))
                .isInstanceOfSatisfying(ResponseStatusException.class, e -> assertThat(e.getStatusCode().value()).isEqualTo(400));
    }

    @Test
    void getPlaceById_answersTheCommuneAsAReference() {
        SpatialUnitDTO parcel = placeOfTheOrganization(5L);
        parcel.setName("Parcelle DA 154");
        when(spatialUnitService.findById(5L)).thenReturn(parcel);
        PlaceResource mapped = new PlaceResource();
        mapped.setResourceType("places");
        when(placeOpenApiMapper.toResource(parcel, "fr")).thenReturn(mapped);
        when(langService.localeForApiLang("fr")).thenReturn(Locale.FRENCH);
        SpatialUnitSummaryDTO commune = new SpatialUnitSummaryDTO();
        commune.setId(9L);
        commune.setName("Chartres");
        when(spatialUnitService.communesOf(List.of(5L))).thenReturn(Map.of(5L, commune));

        PlaceResource result = service.getPlaceById(caller, 5L, "fr");

        assertThat(result.getAnswers().get(String.valueOf(SpatialUnit.COMMUNE_FIELD.getId())))
                .isEqualTo(new ResourceRef("9", "places", "Chartres"));
    }

    @Test
    void getPlaceById_aPlaceWithoutCommuneAnswersNothingForIt() {
        SpatialUnitDTO parcel = placeOfTheOrganization(5L);
        when(spatialUnitService.findById(5L)).thenReturn(parcel);
        when(placeOpenApiMapper.toResource(parcel, "fr")).thenReturn(new PlaceResource());
        when(langService.localeForApiLang("fr")).thenReturn(Locale.FRENCH);

        PlaceResource result = service.getPlaceById(caller, 5L, "fr");

        assertThat(result.getAnswers()).containsEntry(String.valueOf(SpatialUnit.COMMUNE_FIELD.getId()), null);
    }

    // --- getPlaceById ---

    @Test
    void getPlaceById_success_setsAnswersFormBundleAndUri() {
        SpatialUnitDTO existing = new SpatialUnitDTO();
        existing.setId(5L);
        existing.setName("Cave A");
        existing.setInseeCode("L-5");
        existing.setPlaceNumber(3);
        existing.setCreatedByInstitution(institution);
        when(spatialUnitService.findById(5L)).thenReturn(existing);

        PlaceResource mapped = new PlaceResource();
        mapped.setResourceType("places");
        mapped.setId("5");
        mapped.setName("Cave A");
        when(placeOpenApiMapper.toResource(existing, "fr")).thenReturn(mapped);
        when(langService.localeForApiLang("fr")).thenReturn(Locale.FRENCH);
        when(profilePermissionService.hasOrganizationPermission(any(UserInfo.class), eq(PermissionConstants.ORGANIZATION_MANAGE_PLACES)))
                .thenReturn(false);

        PlaceResource result = service.getPlaceById(caller, 5L, "fr");

        assertThat(result.getFormBundle()).isNotNull();
        assertThat(result.getFields()).isNotEmpty();
        assertThat(result.getAnswers())
                .containsEntry(String.valueOf(SpatialUnit.NAME_FIELD.getId()), "Cave A")
                .containsEntry(String.valueOf(SpatialUnit.INSEE_CODE_FIELD.getId()), "L-5")
                .containsEntry(String.valueOf(SpatialUnit.PLACE_NUMBER_FIELD.getId()), 3);
        assertThat(result.getResourceUri()).isEqualTo("/spatial-unit/5");
        assertThat(result.getPermissions().canEdit()).isFalse();
        assertThat(result.getCount().getChildren()).isZero();
        assertThat(result.getCount().getProjects()).isZero();
    }

    @Test
    void getPlaceById_countsChildrenAndProjectsWithTheTabsOwnQueries() {
        SpatialUnitDTO existing = new SpatialUnitDTO();
        existing.setId(5L);
        existing.setName("Cave A");
        existing.setCreatedByInstitution(institution);
        when(spatialUnitService.findById(5L)).thenReturn(existing);
        PlaceResource mapped = new PlaceResource();
        mapped.setId("5");
        when(placeOpenApiMapper.toResource(existing, "fr")).thenReturn(mapped);
        when(langService.localeForApiLang("fr")).thenReturn(Locale.FRENCH);
        when(spatialUnitService.countSearchResultsInSpatialUnit(eq(institution), eq(existing), any())).thenReturn(4);
        when(projectApiService.pageAccessibleProjects(eq(caller), eq(institution.getId()), isNull(), eq(0), eq(1), isNull(),
                argThat(filter -> filter.conceptManyInFilters().get("spatialContext").equals(java.util.List.of(5L)))))
                .thenReturn(new org.springframework.data.domain.PageImpl<>(java.util.List.of(),
                        org.springframework.data.domain.PageRequest.of(0, 1), 7L));

        when(documentService.countLinkedTo(fr.siamois.domain.services.document.DocumentLinkKind.PLACE, 5L)).thenReturn(6L);

        PlaceResource result = service.getPlaceById(caller, 5L, "fr");

        assertThat(result.getCount().getChildren()).isEqualTo(4L);
        assertThat(result.getCount().getProjects()).isEqualTo(7L);
        assertThat(result.getCount().getDocuments()).isEqualTo(6L);
    }

    @Test
    void getPlaceById_includesTypeAnswerFromResolvedType() {
        SpatialUnitDTO existing = new SpatialUnitDTO();
        existing.setId(5L);
        existing.setCreatedByInstitution(institution);
        ConceptDTO category = new ConceptDTO();
        category.setId(42L);
        existing.setType(category);
        when(spatialUnitService.findById(5L)).thenReturn(existing);

        PlaceResource mapped = new PlaceResource();
        mapped.setResourceType("places");
        mapped.setId("5");
        ResolvedConceptResource typeRef = new ResolvedConceptResource();
        typeRef.setResourceType("concepts");
        typeRef.setId("42");
        typeRef.setResolvedLabel("Grotte");
        mapped.setType(typeRef);
        when(placeOpenApiMapper.toResource(existing, "fr")).thenReturn(mapped);
        when(langService.localeForApiLang("fr")).thenReturn(Locale.FRENCH);
        when(profilePermissionService.hasOrganizationPermission(any(UserInfo.class), eq(PermissionConstants.ORGANIZATION_MANAGE_PLACES)))
                .thenReturn(true);

        PlaceResource result = service.getPlaceById(caller, 5L, "fr");

        assertThat(result.getAnswers().get(String.valueOf(SpatialUnit.SPATIAL_UNIT_TYPE_FIELD.getId())))
                .isInstanceOf(fr.siamois.ui.api.openapi.v1.resource.form.ResourceRef.class);
        assertThat(result.getPermissions().canEdit()).isTrue();
    }

    @Test
    void getPlaceById_notFound_throws404() {
        when(spatialUnitService.findById(99L))
                .thenThrow(new SpatialUnitNotFoundException("missing"));

        assertThatThrownBy(() -> service.getPlaceById(caller, 99L, "fr"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode().value())
                        .isEqualTo(HttpStatus.NOT_FOUND.value()));
    }

    @Test
    void getPlaceById_outsideCallerScope_throws() {
        SpatialUnitDTO existing = new SpatialUnitDTO();
        existing.setId(5L);
        InstitutionDTO otherInstitution = new InstitutionDTO();
        otherInstitution.setId(999L);
        existing.setCreatedByInstitution(otherInstitution);
        when(spatialUnitService.findById(5L)).thenReturn(existing);
        doThrow(new ResponseStatusException(HttpStatus.FORBIDDEN, "Organisation hors périmètre"))
                .when(projectApiService).assertOrganizationInCallerScope(999L, SCOPE);

        assertThatThrownBy(() -> service.getPlaceById(caller, 5L, "fr"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode().value())
                        .isEqualTo(HttpStatus.FORBIDDEN.value()));
    }

    @Test
    void getPlaceById_withoutOrganization_throws400() {
        SpatialUnitDTO existing = new SpatialUnitDTO();
        existing.setId(5L);
        when(spatialUnitService.findById(5L)).thenReturn(existing);

        assertThatThrownBy(() -> service.getPlaceById(caller, 5L, "fr"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode().value())
                        .isEqualTo(HttpStatus.BAD_REQUEST.value()));
    }

    private PlaceCreateRequest linkedCreateRequest() {
        PlaceCreateRequest request = new PlaceCreateRequest();
        request.setOrganizationId(10L);
        request.setName("Cave");
        request.setTypeConceptId(42L);
        when(institutionService.findById(10L)).thenReturn(institution);
        when(profilePermissionService.hasOrganizationPermission(any(UserInfo.class), eq(PermissionConstants.ORGANIZATION_MANAGE_PLACES))).thenReturn(true);
        Concept concept = new Concept();
        when(conceptService.findById(42L)).thenReturn(Optional.of(concept));
        when(conceptMapper.convert(concept)).thenReturn(new ConceptDTO());
        return request;
    }

    private SpatialUnitDTO placeIn(long id, long institutionId, String name) {
        SpatialUnitDTO dto = new SpatialUnitDTO();
        dto.setId(id);
        dto.setName(name);
        InstitutionDTO owner = new InstitutionDTO();
        owner.setId(institutionId);
        dto.setCreatedByInstitution(owner);
        return dto;
    }

    @Test
    void createPlace_withParentPlace_createsItAsThatPlacesChild() throws SpatialUnitAlreadyExistsException {
        PlaceCreateRequest request = linkedCreateRequest();
        request.setParentPlaceId(8L);
        when(spatialUnitService.findById(8L)).thenReturn(placeIn(8L, 10L, "Site"));
        when(spatialUnitService.save(any(UserInfo.class), any(SpatialUnitDTO.class))).thenReturn(new SpatialUnitDTO());

        service.createPlace(caller, request, "fr");

        ArgumentCaptor<SpatialUnitDTO> captor = ArgumentCaptor.forClass(SpatialUnitDTO.class);
        verify(spatialUnitService).save(any(UserInfo.class), captor.capture());
        assertThat(captor.getValue().getParents()).extracting("id").containsExactly(8L);
        assertThat(captor.getValue().getChildren()).isNull();
    }

    @Test
    void createPlace_withChildPlace_createsItAsThatPlacesParent() throws SpatialUnitAlreadyExistsException {
        PlaceCreateRequest request = linkedCreateRequest();
        request.setChildPlaceId(9L);
        when(spatialUnitService.findById(9L)).thenReturn(placeIn(9L, 10L, "Fosse"));
        when(spatialUnitService.save(any(UserInfo.class), any(SpatialUnitDTO.class))).thenReturn(new SpatialUnitDTO());

        service.createPlace(caller, request, "fr");

        ArgumentCaptor<SpatialUnitDTO> captor = ArgumentCaptor.forClass(SpatialUnitDTO.class);
        verify(spatialUnitService).save(any(UserInfo.class), captor.capture());
        assertThat(captor.getValue().getChildren()).extracting("id").containsExactly(9L);
    }

    @Test
    void createPlace_linkedToAPlaceOfAnotherOrganization_throws400() throws SpatialUnitAlreadyExistsException {
        PlaceCreateRequest request = linkedCreateRequest();
        request.setParentPlaceId(8L);
        when(spatialUnitService.findById(8L)).thenReturn(placeIn(8L, 11L, "Ailleurs"));

        assertThatThrownBy(() -> service.createPlace(caller, request, "fr"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(e -> assertThat(((ResponseStatusException) e).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
        verify(spatialUnitService, never()).save(any(), any());
    }

    @Test
    void duplicatePlace_copiesFieldsAndParents_withTheFirstFreeNumberedName() throws SpatialUnitAlreadyExistsException {
        SpatialUnitDTO source = placeIn(5L, 10L, "Site");
        SpatialUnitSummaryDTO parent = new SpatialUnitSummaryDTO(placeIn(1L, 10L, "Commune"));
        source.setParents(new java.util.HashSet<>(Set.of(parent)));
        source.setChildren(new java.util.HashSet<>(Set.of(new SpatialUnitSummaryDTO(placeIn(6L, 10L, "Enfant")))));
        when(spatialUnitService.findById(5L)).thenReturn(source);
        when(profilePermissionService.hasOrganizationPermission(any(UserInfo.class), eq(PermissionConstants.ORGANIZATION_MANAGE_PLACES))).thenReturn(true);
        SpatialUnitDTO saved = placeIn(7L, 10L, "Site (2)");
        java.util.List<String> triedNames = new java.util.ArrayList<>();
        when(spatialUnitService.save(any(UserInfo.class), any(SpatialUnitDTO.class))).thenAnswer(inv -> {
            SpatialUnitDTO dto = inv.getArgument(1);
            triedNames.add(dto.getName());
            assertThat(dto.getParents()).containsExactly(parent);
            assertThat(dto.getChildren()).isNull();
            if (triedNames.size() == 1) throw new SpatialUnitAlreadyExistsException("identifier", "taken");
            return saved;
        });

        PlaceCreatedResponse.PlaceCreatedItem item = service.duplicatePlace(caller, 5L, "fr");

        assertThat(item.getId()).isEqualTo(7L);
        assertThat(triedNames).containsExactly("Site (1)", "Site (2)");
    }

    /**
     * A copy is new: it takes today's creation time, not its source's, to come first in the lists.
     */
    @Test
    void duplicatePlace_givesTheCopyTodaysCreationTime() throws SpatialUnitAlreadyExistsException {
        SpatialUnitDTO source = placeIn(5L, 10L, "Site");
        java.time.OffsetDateTime old = java.time.OffsetDateTime.parse("2000-01-01T00:00:00Z");
        source.setCreationTime(old);
        when(spatialUnitService.findById(5L)).thenReturn(source);
        when(profilePermissionService.hasOrganizationPermission(any(UserInfo.class), eq(PermissionConstants.ORGANIZATION_MANAGE_PLACES))).thenReturn(true);
        org.mockito.ArgumentCaptor<SpatialUnitDTO> copy = org.mockito.ArgumentCaptor.forClass(SpatialUnitDTO.class);
        when(spatialUnitService.save(any(UserInfo.class), copy.capture())).thenReturn(placeIn(7L, 10L, "Site (1)"));

        service.duplicatePlace(caller, 5L, "fr");

        assertThat(copy.getValue().getCreationTime()).isAfter(old);
    }

    @Test
    void duplicatePlace_withoutPlaceManagement_throws403() throws SpatialUnitAlreadyExistsException {
        when(spatialUnitService.findById(5L)).thenReturn(placeIn(5L, 10L, "Site"));
        when(profilePermissionService.hasOrganizationPermission(any(UserInfo.class), eq(PermissionConstants.ORGANIZATION_MANAGE_PLACES))).thenReturn(false);

        assertThatThrownBy(() -> service.duplicatePlace(caller, 5L, "fr"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(e -> assertThat(((ResponseStatusException) e).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN));
        verify(spatialUnitService, never()).save(any(), any());
    }

    // --- type of a place in the system thesaurus ---

    private static ConceptDTO conceptOf(String vocabularyId, String externalId) {
        fr.siamois.dto.entity.vocabulary.VocabularyDTO vocabulary = new fr.siamois.dto.entity.vocabulary.VocabularyDTO();
        vocabulary.setExternalVocabularyId(vocabularyId);
        ConceptDTO concept = new ConceptDTO();
        concept.setVocabulary(vocabulary);
        concept.setExternalId(externalId);
        return concept;
    }

    @Test
    void typeExternalIdOf_isTheConceptIdOfASystemThesaurusType() {
        SpatialUnitDTO dto = new SpatialUnitDTO();
        dto.setType(conceptOf("th338", "1164"));

        assertThat(PlaceOpenApiService.typeExternalIdOf(dto)).isEqualTo("1164");
    }

    @Test
    void typeExternalIdOf_isNullWithoutTypeOrForATypeOfAnotherThesaurus() {
        SpatialUnitDTO dto = new SpatialUnitDTO();
        assertThat(PlaceOpenApiService.typeExternalIdOf(dto)).isNull();

        dto.setType(conceptOf("th1", "1164"));
        assertThat(PlaceOpenApiService.typeExternalIdOf(dto)).isNull();

        dto.setType(new ConceptDTO());
        assertThat(PlaceOpenApiService.typeExternalIdOf(dto)).isNull();
    }

    @Test
    void getPlaceById_answersTheAddressAndParcelComponents() {
        SpatialUnitDTO existing = new SpatialUnitDTO();
        existing.setId(5L);
        existing.setName("Parcelle DA 154");
        existing.setType(conceptOf("th338", "1165"));
        existing.setAddressStreet("1 rue X");
        existing.setAddressPostcode("28000");
        existing.setAddressCity("Chartres");
        existing.setParcelSection("DA");
        existing.setParcelNumber("154");
        existing.setCreatedByInstitution(institution);
        when(spatialUnitService.findById(5L)).thenReturn(existing);
        PlaceResource mapped = new PlaceResource();
        mapped.setResourceType("places");
        mapped.setId("5");
        when(placeOpenApiMapper.toResource(existing, "fr")).thenReturn(mapped);
        when(langService.localeForApiLang("fr")).thenReturn(Locale.FRENCH);

        PlaceResource result = service.getPlaceById(caller, 5L, "fr");

        assertThat(result.getAnswers())
                .containsEntry(String.valueOf(SpatialUnit.ADDRESS_STREET_FIELD.getId()), "1 rue X")
                .containsEntry(String.valueOf(SpatialUnit.ADDRESS_POSTCODE_FIELD.getId()), "28000")
                .containsEntry(String.valueOf(SpatialUnit.ADDRESS_CITY_FIELD.getId()), "Chartres")
                .containsEntry(String.valueOf(SpatialUnit.PARCEL_SECTION_FIELD.getId()), "DA")
                .containsEntry(String.valueOf(SpatialUnit.PARCEL_NUMBER_FIELD.getId()), "154");
    }

    @Test
    void updatePlace_writesTheAddressAndParcelComponents() {
        SpatialUnitDTO existing = new SpatialUnitDTO();
        existing.setId(5L);
        existing.setCreatedByInstitution(institution);
        when(spatialUnitService.findById(5L)).thenReturn(existing);
        when(profilePermissionService.hasOrganizationPermission(any(UserInfo.class), eq(PermissionConstants.ORGANIZATION_MANAGE_PLACES))).thenReturn(true);
        SpatialUnitDTO saved = new SpatialUnitDTO();
        saved.setId(5L);
        when(spatialUnitService.updatePlaceDetails(eq(5L), any())).thenAnswer(inv -> {
            java.util.function.Consumer<SpatialUnitDTO> change = inv.getArgument(1);
            change.accept(saved);
            return saved;
        });
        PlacePatchRequest patch = new PlacePatchRequest();
        patch.setAddressStreet("1 rue X");
        patch.setAddressPostcode("28000");
        patch.setAddressCity("Chartres");
        patch.setParcelSection("DA");
        patch.setParcelNumber("154");

        service.updatePlace(caller, 5L, patch, "fr");

        assertThat(saved.getAddressStreet()).isEqualTo("1 rue X");
        assertThat(saved.getAddressPostcode()).isEqualTo("28000");
        assertThat(saved.getAddressCity()).isEqualTo("Chartres");
        assertThat(saved.getParcelSection()).isEqualTo("DA");
        assertThat(saved.getParcelNumber()).isEqualTo("154");
    }

    @Test
    void updatePlace_aStatusChangeAloneAnswersWithThePlaceIdentity() {
        SpatialUnitDTO existing = new SpatialUnitDTO();
        existing.setId(5L);
        existing.setName("Chartres");
        existing.setInseeCode("28085");
        existing.setPlaceNumber(2);
        existing.setValidationStatus(fr.siamois.domain.models.ValidationStatus.INCOMPLETE);
        existing.setCreatedByInstitution(institution);
        when(spatialUnitService.findById(5L)).thenReturn(existing);
        PlacePatchRequest patch = new PlacePatchRequest();
        patch.setValidationStatus(fr.siamois.domain.models.ValidationStatus.VALIDATED);

        PlaceCreatedResponse.PlaceCreatedItem item = service.updatePlace(caller, 5L, patch, "fr");

        assertThat(item.getId()).isEqualTo(5L);
        assertThat(item.getCode()).isEqualTo("28085");
        assertThat(item.getPlaceNumber()).isEqualTo(2);
        verify(validationOpenApiService).apply(eq(SpatialUnit.class), eq(5L), eq(fr.siamois.domain.models.ValidationStatus.VALIDATED), any());
    }
}
