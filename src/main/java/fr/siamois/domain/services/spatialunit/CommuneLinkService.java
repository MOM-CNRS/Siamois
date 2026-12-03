package fr.siamois.domain.services.spatialunit;

import fr.siamois.domain.models.UserInfo;
import fr.siamois.domain.services.GeoApiService;
import fr.siamois.domain.services.placesource.ExternalPlace;
import fr.siamois.domain.services.placesource.InseeCommunesProvider;
import fr.siamois.dto.PlaceSuggestionDTO;
import fr.siamois.dto.entity.SpatialUnitDTO;
import fr.siamois.infrastructure.database.repositories.SpatialUnitRepository;
import fr.siamois.utils.context.ExecutionContextHolder;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

/**
 * Links an address or a parcel to its commune when the commune can be told from the address: the commune is looked up
 * in the INSEE reference by name and postcode, then in the organization by INSEE code (else by name among the
 * communes that have no code yet) and created when it is not there. Never a reason to fail what called it: when the
 * commune cannot be told, nothing is linked.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CommuneLinkService {

    private final GeoApiService geoApiService;
    private final InseeCommunesProvider communeProvider;
    private final SpatialUnitService spatialUnitService;
    private final SpatialUnitRepository spatialUnitRepository;

    /**
     * Gives the place the commune its address names, unless it has one already.
     *
     * @param info     the user (and organization) the commune is created for
     * @param placeId  the address or the parcel
     * @param city     the city of its address
     * @param postcode the postcode of its address, which tells homonymous communes apart
     * @return the commune linked, empty when the place had one or none could be told
     */
    @Transactional
    public Optional<Long> linkFromAddress(UserInfo info, long placeId, String city, String postcode) {
        try {
            if (!spatialUnitService.communesOf(List.of(placeId)).isEmpty()) {
                return Optional.empty();
            }
            Optional<PlaceSuggestionDTO> official = geoApiService.findCommune(city, postcode);
            if (official.isEmpty()) {
                log.debug("No commune told from the address of place {} ({} {})", placeId, postcode, city);
                return Optional.empty();
            }
            long communeId = findOrCreate(info, official.get());
            UserInfo previous = ExecutionContextHolder.get();
            ExecutionContextHolder.set(info);
            try {
                spatialUnitService.setCommune(placeId, communeId);
            } finally {
                ExecutionContextHolder.set(previous);
            }
            return Optional.of(communeId);
        } catch (RuntimeException | fr.siamois.domain.models.exceptions.spatialunit.SpatialUnitAlreadyExistsException e) {
            log.warn("Commune of place {} not linked: {}", placeId, e.getMessage());
            return Optional.empty();
        }
    }

    /**
     * The commune of the organization with this INSEE code, else the one of that name that has no code yet (which
     * gets it), else a new one.
     */
    private long findOrCreate(UserInfo info, PlaceSuggestionDTO official)
            throws fr.siamois.domain.models.exceptions.spatialunit.SpatialUnitAlreadyExistsException {
        Long institutionId = info.getInstitution().getId();
        // One creation of a given commune at a time in an organization: the second finds the first's.
        spatialUnitRepository.lockForCreation("commune:" + institutionId + ":" + official.getCode());
        SpatialUnitDTO draft = communeProvider.draftOf(new ExternalPlace(official.getName(), official.getCode(), null));
        Optional<SpatialUnitDTO> existing = spatialUnitService.findExistingForSuggestion(
                institutionId, draft.getName(), draft.getInseeCode(), draft.getType().getId());
        if (existing.isPresent()) {
            SpatialUnitDTO found = existing.get();
            if (found.getInseeCode() == null || found.getInseeCode().isBlank()) {
                spatialUnitService.updatePlaceDetails(found.getId(), d -> d.setInseeCode(draft.getInseeCode()));
            }
            return found.getId();
        }
        return spatialUnitService.save(info, draft).getId();
    }
}
