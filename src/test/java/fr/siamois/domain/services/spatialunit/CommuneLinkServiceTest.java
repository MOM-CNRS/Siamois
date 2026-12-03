package fr.siamois.domain.services.spatialunit;

import fr.siamois.domain.models.UserInfo;
import fr.siamois.domain.services.GeoApiService;
import fr.siamois.domain.services.placesource.ExternalPlace;
import fr.siamois.domain.services.placesource.InseeCommunesProvider;
import fr.siamois.dto.PlaceSuggestionDTO;
import fr.siamois.dto.entity.InstitutionDTO;
import fr.siamois.dto.entity.PersonDTO;
import fr.siamois.dto.entity.SpatialUnitDTO;
import fr.siamois.dto.entity.SpatialUnitSummaryDTO;
import fr.siamois.dto.entity.vocabulary.ConceptDTO;
import fr.siamois.infrastructure.database.repositories.SpatialUnitRepository;
import fr.siamois.utils.context.ExecutionContextHolder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.client.RestClientException;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CommuneLinkServiceTest {

    private static final long PLACE = 5L;

    @Mock private GeoApiService geoApiService;
    @Mock private InseeCommunesProvider communeProvider;
    @Mock private SpatialUnitService spatialUnitService;
    @Mock private SpatialUnitRepository spatialUnitRepository;

    private CommuneLinkService service;
    private UserInfo info;
    private SpatialUnitDTO draft;

    @BeforeEach
    void setUp() {
        service = new CommuneLinkService(geoApiService, communeProvider, spatialUnitService, spatialUnitRepository);
        InstitutionDTO institution = new InstitutionDTO();
        institution.setId(10L);
        info = new UserInfo(institution, new PersonDTO(), "fr");
        ConceptDTO communeType = new ConceptDTO();
        communeType.setId(417L);
        draft = new SpatialUnitDTO();
        draft.setName("Paris");
        draft.setInseeCode("75056");
        draft.setType(communeType);
    }

    @AfterEach
    void clearContext() {
        ExecutionContextHolder.set(null);
    }

    private static PlaceSuggestionDTO official() {
        PlaceSuggestionDTO official = new PlaceSuggestionDTO();
        official.setName("Paris");
        official.setCode("75056");
        return official;
    }

    private void officialCommuneIsParis() {
        when(spatialUnitService.communesOf(List.of(PLACE))).thenReturn(Map.of());
        when(geoApiService.findCommune("Paris", "75004")).thenReturn(Optional.of(official()));
        when(communeProvider.draftOf(new ExternalPlace("Paris", "75056", null))).thenReturn(draft);
    }

    @Test
    void anExistingCommuneOfTheSameCodeIsLinked() throws Exception {
        officialCommuneIsParis();
        SpatialUnitDTO existing = new SpatialUnitDTO();
        existing.setId(40L);
        existing.setInseeCode("75056");
        when(spatialUnitService.findExistingForSuggestion(10L, "Paris", "75056", 417L)).thenReturn(Optional.of(existing));

        assertThat(service.linkFromAddress(info, PLACE, "Paris", "75004")).contains(40L);

        verify(spatialUnitService).setCommune(PLACE, 40L);
        verify(spatialUnitService, never()).save(any(), any());
        verify(spatialUnitRepository).lockForCreation("commune:10:75056");
    }

    @Test
    void aMissingCommuneIsCreatedThenLinked() throws Exception {
        officialCommuneIsParis();
        when(spatialUnitService.findExistingForSuggestion(any(), any(), any(), any())).thenReturn(Optional.empty());
        SpatialUnitDTO created = new SpatialUnitDTO();
        created.setId(42L);
        when(spatialUnitService.save(info, draft)).thenReturn(created);

        assertThat(service.linkFromAddress(info, PLACE, "Paris", "75004")).contains(42L);

        verify(spatialUnitService).setCommune(PLACE, 42L);
    }

    @Test
    void theCommuneIsWrittenAsTheUserOfTheCallAndTheContextIsGivenBack() throws Exception {
        officialCommuneIsParis();
        when(spatialUnitService.findExistingForSuggestion(any(), any(), any(), any())).thenReturn(Optional.empty());
        SpatialUnitDTO created = new SpatialUnitDTO();
        created.setId(42L);
        when(spatialUnitService.save(info, draft)).thenReturn(created);
        UserInfo before = new UserInfo(null, new PersonDTO(), "en");
        ExecutionContextHolder.set(before);
        org.mockito.Mockito.doAnswer(call -> {
            assertThat(ExecutionContextHolder.get()).isSameAs(info);
            return null;
        }).when(spatialUnitService).setCommune(anyLong(), any());

        service.linkFromAddress(info, PLACE, "Paris", "75004");

        assertThat(ExecutionContextHolder.get()).isSameAs(before);
    }

    @Test
    void aPlaceThatHasACommuneIsLeftAlone() {
        SpatialUnitSummaryDTO commune = new SpatialUnitSummaryDTO();
        when(spatialUnitService.communesOf(List.of(PLACE))).thenReturn(Map.of(PLACE, commune));

        assertThat(service.linkFromAddress(info, PLACE, "Paris", "75004")).isEmpty();

        verify(geoApiService, never()).findCommune(anyString(), any());
        verify(spatialUnitService, never()).setCommune(anyLong(), any());
    }

    @Test
    void aCommuneWhoseCodeCannotBeVerifiedIsNeverMatchedByNameButCreated() throws Exception {
        when(spatialUnitService.communesOf(List.of(PLACE))).thenReturn(Map.of());
        when(geoApiService.findCommune(" Saint-Denis ", null)).thenReturn(Optional.empty());
        SpatialUnitDTO uncoded = new SpatialUnitDTO();
        uncoded.setName("Saint-Denis");
        when(communeProvider.draftOf(new ExternalPlace("Saint-Denis", null, null))).thenReturn(uncoded);
        SpatialUnitDTO created = new SpatialUnitDTO();
        created.setId(43L);
        when(spatialUnitService.save(info, uncoded)).thenReturn(created);

        assertThat(service.linkFromAddress(info, PLACE, " Saint-Denis ", null)).contains(43L);

        verify(spatialUnitService, never()).findExistingForSuggestion(any(), any(), any(), any());
        verify(spatialUnitService).setCommune(PLACE, 43L);
    }

    @Test
    void anAddressWithoutCityLinksNothing() {
        when(spatialUnitService.communesOf(List.of(PLACE))).thenReturn(Map.of());
        when(geoApiService.findCommune(any(), any())).thenReturn(Optional.empty());

        assertThat(service.linkFromAddress(info, PLACE, "  ", null)).isEmpty();

        verify(spatialUnitService, never()).setCommune(anyLong(), any());
    }

    @Test
    void anUnavailableReferenceNeverFailsTheCaller() {
        when(spatialUnitService.communesOf(List.of(PLACE))).thenReturn(Map.of());
        when(geoApiService.findCommune(any(), any())).thenThrow(new RestClientException("down"));

        assertThat(service.linkFromAddress(info, PLACE, "Paris", "75004")).isEmpty();
    }
}
