package fr.siamois.infrastructure.database.repositories.specimen;

import fr.siamois.domain.models.specimen.Specimen;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;

/**
 * The finds read by a native query that returns their ids, then loaded as entities (the place where a find is kept is
 * read on relation_link, which a native query cannot hydrate): the default methods turn an id into the entity.
 */
class SpecimenRepositoryDefaultsTest {

    private final SpecimenRepository repository = mock(SpecimenRepository.class, CALLS_REAL_METHODS);
    private final Specimen find = new Specimen();
    private final OffsetDateTime moment = OffsetDateTime.parse("2026-12-04T10:00:00Z");

    private void loaded(long id) {
        doReturn(Optional.of(find)).when(repository).findById(id);
    }

    @Test
    void aFindIsLoadedFromItsIdentifierInItsUnitAndProject() {
        doReturn(Optional.of(5L)).when(repository)
                .findIdByFullIdentifierAndInstitutionIdAndRecordingUnitFullIdentifierAndActionUnitFullIdentifier("M1", 2L, "U1", "P1");
        loaded(5L);

        assertThat(repository.findByFullIdentifierAndInstitutionIdAndRecordingUnitFullIdentifierAndActionUnitFullIdentifier(
                "M1", 2L, "U1", "P1")).containsSame(find);
    }

    @Test
    void aFindIsLoadedFromItsIdentifierInOneOfTheInstitutions() {
        doReturn(Optional.of(6L)).when(repository).findFirstIdByFullIdentifierAndInstitutionIdIn("M1", Set.of(2L));
        loaded(6L);

        assertThat(repository.findFirstByFullIdentifierAndInstitutionIdIn("M1", Set.of(2L))).containsSame(find);
    }

    @Test
    void theFindsOfAUnitAreLoadedByCreationOrder() {
        doReturn(Optional.of(7L)).when(repository).findFirstIdInRecordingUnitCreatedAfter(3L, moment);
        doReturn(Optional.of(7L)).when(repository).findFirstIdInRecordingUnitCreatedBefore(3L, moment);
        doReturn(Optional.of(7L)).when(repository).findOldestIdInRecordingUnit(3L);
        doReturn(Optional.of(7L)).when(repository).findNewestIdInRecordingUnit(3L);
        loaded(7L);

        assertThat(repository.findFirstInRecordingUnitCreatedAfter(3L, moment)).containsSame(find);
        assertThat(repository.findFirstInRecordingUnitCreatedBefore(3L, moment)).containsSame(find);
        assertThat(repository.findOldestInRecordingUnit(3L)).containsSame(find);
        assertThat(repository.findNewestInRecordingUnit(3L)).containsSame(find);
    }

    @Test
    void noFindWhenNoIdentifierMatches() {
        doReturn(Optional.empty()).when(repository).findOldestIdInRecordingUnit(3L);

        assertThat(repository.findOldestInRecordingUnit(3L)).isEmpty();
    }
}
