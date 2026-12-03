package fr.siamois.domain.services;

import fr.siamois.domain.models.vocabulary.Concept;
import fr.siamois.dto.PlaceSuggestionDTO;
import fr.siamois.dto.entity.vocabulary.ConceptDTO;
import fr.siamois.infrastructure.api.dto.geoapi.CommuneListResponse;
import fr.siamois.infrastructure.api.dto.geoapi.CommuneResponse;
import fr.siamois.infrastructure.database.repositories.vocabulary.ConceptRepository;
import fr.siamois.mapper.ConceptMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@ExtendWith(MockitoExtension.class)
class GeoApiServiceTest {

    @Mock
    private ConceptRepository conceptRepository;

    @Mock
    private ConceptMapper conceptMapper;

    @Mock
    private RestTemplate restTemplate;

    @InjectMocks
    private GeoApiService geoApiService;

    private Concept mockConcept;
    private ConceptDTO mockConceptDTO;

    @BeforeEach
    void setUp() {
        mockConcept = new Concept();
        mockConcept.setId(417L);

        mockConceptDTO = new ConceptDTO();
        mockConceptDTO.setId(45);
    }

    @Test
    void fetchCommunes_ShouldReturnEmptyList_WhenInputTooShort() {
        // Act
        List<PlaceSuggestionDTO> result = geoApiService.fetchCommunes("Pa");

        // Assert
        assertTrue(result.isEmpty());
        verifyNoInteractions(restTemplate);
    }

    @Test
    void fetchCommunes_ShouldReturnSuggestions_WhenApiResponds() {
        // Arrange
        String input = "Lyon";

        CommuneListResponse apiResponse = new CommuneListResponse();
        CommuneResponse paris = new CommuneResponse();
        paris.setNom("Paris");
        paris.setCode("75056");
        apiResponse.add(paris);

        URI uri = UriComponentsBuilder
                .fromHttpUrl("https://geo.api.gouv.fr/communes")
                .queryParam("nom", input)
                .queryParam("limit", 10)
                .build()
                .encode()
                .toUri();

        when(restTemplate.getForObject(uri, CommuneListResponse.class))
                .thenReturn(apiResponse);

        when(conceptRepository.findConceptByExternalIdIgnoreCase("th338", "1164")).thenReturn(Optional.of(mockConcept));
        when(conceptMapper.convert(mockConcept)).thenReturn(mockConceptDTO);

        // Act
        List<PlaceSuggestionDTO> result = geoApiService.fetchCommunes(input);

        // Assert
        assertNotNull(result);
        assertFalse(result.isEmpty());
        assertEquals(1, result.size());

        PlaceSuggestionDTO suggestion = result.get(0);
        assertEquals("Paris", suggestion.getName());
        assertEquals("75056", suggestion.getCode());

        verify(restTemplate).getForObject(any(URI.class), eq(CommuneListResponse.class));
    }

    @Test
    void fetchCommunes_ShouldReturnEmpty_WhenApiResponseIsNull() {
        // Arrange
        when(restTemplate.getForObject(any(URI.class), eq(CommuneListResponse.class)))
                .thenReturn(null);

        // Act
        List<PlaceSuggestionDTO> result = geoApiService.fetchCommunes("Nantes");

        // Assert
        assertTrue(result.isEmpty());
    }

    private static CommuneResponse commune(String name, String code) {
        CommuneResponse commune = new CommuneResponse();
        commune.setNom(name);
        commune.setCode(code);
        return commune;
    }

    @Test
    void findCommune_isTheOneOfThatNameAndPostcode() {
        CommuneListResponse apiResponse = new CommuneListResponse();
        apiResponse.add(commune("Saint-Denis", "93066"));
        apiResponse.add(commune("Saint-Denis-d'Anjou", "53220"));
        ArgumentCaptor<URI> uri = ArgumentCaptor.forClass(URI.class);
        when(restTemplate.getForObject(uri.capture(), eq(CommuneListResponse.class))).thenReturn(apiResponse);

        Optional<PlaceSuggestionDTO> found = geoApiService.findCommune("Saint Denis", "93200");

        assertEquals("93066", found.orElseThrow().getCode());
        assertTrue(uri.getValue().toString().contains("codePostal=93200"));
        assertTrue(uri.getValue().toString().contains("nom=Saint%20Denis"));
    }

    @Test
    void findCommune_ignoresTheAccentsAndTheCase() {
        CommuneListResponse apiResponse = new CommuneListResponse();
        apiResponse.add(commune("Saint-Étienne", "42218"));
        when(restTemplate.getForObject(any(URI.class), eq(CommuneListResponse.class))).thenReturn(apiResponse);

        assertEquals("42218", geoApiService.findCommune("SAINT ETIENNE", null).orElseThrow().getCode());
    }

    @Test
    void findCommune_isEmptyWhenNoNameMatchesOrSeveralDo() {
        CommuneListResponse approximate = new CommuneListResponse();
        approximate.add(commune("Lyon-Sud", "69999"));
        CommuneListResponse homonyms = new CommuneListResponse();
        homonyms.add(commune("Lyon", "69123"));
        homonyms.add(commune("Lyon", "00000"));
        when(restTemplate.getForObject(any(URI.class), eq(CommuneListResponse.class))).thenReturn(approximate, homonyms, null);

        assertTrue(geoApiService.findCommune("Lyon", "69000").isEmpty());
        assertTrue(geoApiService.findCommune("Lyon", null).isEmpty());
        assertTrue(geoApiService.findCommune("Lyon", null).isEmpty());
        assertTrue(geoApiService.findCommune("  ", "69000").isEmpty());
    }
}
