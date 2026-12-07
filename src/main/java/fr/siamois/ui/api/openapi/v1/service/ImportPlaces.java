package fr.siamois.ui.api.openapi.v1.service;

import fr.siamois.domain.models.UserInfo;
import fr.siamois.domain.models.spatialunit.SpatialUnit;
import fr.siamois.infrastructure.database.repositories.SpatialUnitRepository;
import fr.siamois.infrastructure.database.repositories.institution.InstitutionRepository;
import fr.siamois.infrastructure.database.repositories.person.PersonRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** The places an imported file names: those of the organization, created when missing, without a type. */
@Service
@RequiredArgsConstructor
public class ImportPlaces {

    private static final int MAX_NAME = 200;

    private final SpatialUnitRepository spatialUnitRepository;
    private final InstitutionRepository institutionRepository;
    private final PersonRepository personRepository;

    public Long idByName(String raw, UserInfo userInfo) {
        String name = raw.trim();
        if (name.length() > MAX_NAME) {
            throw new IllegalStateException("nom de lieu de plus de " + MAX_NAME + " caractères");
        }
        Long institutionId = userInfo.getInstitution().getId();
        return spatialUnitRepository.findByNameAndInstitution(name, institutionId)
                .orElseGet(() -> {
                    SpatialUnit place = new SpatialUnit();
                    place.setName(name);
                    place.setCreatedByInstitution(institutionRepository.findById(institutionId).orElseThrow());
                    place.setCreatedBy(personRepository.findById(userInfo.getUser().getId()).orElseThrow());
                    return spatialUnitRepository.save(place);
                })
                .getId();
    }
}
