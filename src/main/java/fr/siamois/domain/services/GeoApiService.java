package fr.siamois.domain.services;

import fr.siamois.dto.PlaceSuggestionDTO;
import fr.siamois.dto.entity.vocabulary.ConceptDTO;
import fr.siamois.infrastructure.api.dto.geoapi.CommuneListResponse;
import fr.siamois.infrastructure.database.repositories.vocabulary.ConceptRepository;
import fr.siamois.mapper.ConceptMapper;
import lombok.AllArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.util.Collections;
import java.util.List;

@AllArgsConstructor
@Service
public class GeoApiService {

    private final ConceptRepository conceptRepository;
    private final ConceptMapper conceptMapper;

    private static final String BASE_URL = "https://geo.api.gouv.fr/communes";

    private final RestTemplate restTemplate;

    public List<PlaceSuggestionDTO> fetchCommunes(String input) {
        if (input == null || input.trim().length() < 3) {
            return Collections.emptyList();
        }

        URI uri = UriComponentsBuilder
                .fromHttpUrl(BASE_URL)
                .queryParam("nom", input)
                .queryParam("limit", 10)
                .build()
                .encode()
                .toUri();

        CommuneListResponse response = restTemplate.getForObject(uri, CommuneListResponse.class);

        if (response == null || response.isEmpty()) {
            return Collections.emptyList();
        }

        // On récupère le concept "Commune" (ID 417) pour typer les résultats externes
        ConceptDTO conceptDTO = conceptMapper.convert(
                conceptRepository.findConceptByExternalIdIgnoreCase("th338", "1164")
                        .orElseThrow()
        );

        return response.stream()
                .map(r -> {
                    PlaceSuggestionDTO dto = new PlaceSuggestionDTO();
                    dto.setName(r.getNom());
                    dto.setType(conceptDTO);
                    dto.setCode(r.getCode());
                    dto.setSourceName("INSEE");
                    return dto;
                })
                .toList();
    }

    /**
     * The commune an address names: the one of that name whose postcodes include the address's, searched on
     * geo.api.gouv.fr. Empty when there is none or when the name does not single one out (the service's search is
     * approximate: only a commune whose name is the address's counts).
     *
     * @param name     the city of the address
     * @param postcode the postcode of the address, which tells homonymous communes apart; may be blank
     * @return the commune, with its INSEE code
     */
    public java.util.Optional<PlaceSuggestionDTO> findCommune(String name, String postcode) {
        if (name == null || name.isBlank()) {
            return java.util.Optional.empty();
        }
        UriComponentsBuilder builder = UriComponentsBuilder.fromHttpUrl(BASE_URL).queryParam("nom", name.trim()).queryParam("limit", 10);
        if (postcode != null && !postcode.isBlank()) {
            builder.queryParam("codePostal", postcode.trim());
        }
        CommuneListResponse response = restTemplate.getForObject(builder.build().encode().toUri(), CommuneListResponse.class);
        if (response == null) {
            return java.util.Optional.empty();
        }
        String wanted = normalized(name);
        List<PlaceSuggestionDTO> named = response.stream()
                .filter(r -> r.getNom() != null && r.getCode() != null && normalized(r.getNom()).equals(wanted))
                .map(r -> {
                    PlaceSuggestionDTO dto = new PlaceSuggestionDTO();
                    dto.setName(r.getNom());
                    dto.setCode(r.getCode());
                    dto.setSourceName("INSEE");
                    return dto;
                })
                .toList();
        return named.size() == 1 ? java.util.Optional.of(named.get(0)) : java.util.Optional.empty();
    }

    /** A name without case, accents, hyphens or apostrophes: "Saint-Étienne" and "saint etienne" are the same. */
    static String normalized(String name) {
        return java.text.Normalizer.normalize(name, java.text.Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "")
                .toLowerCase(java.util.Locale.ROOT)
                .replaceAll("[^a-z0-9]", "");
    }
}
