package fr.siamois.ui.api.openapi.v1.service;

import fr.siamois.domain.models.UserInfo;
import fr.siamois.domain.models.auth.Person;
import fr.siamois.domain.models.institution.Institution;
import fr.siamois.domain.models.spatialunit.SpatialUnit;
import fr.siamois.infrastructure.database.repositories.SpatialUnitRepository;
import fr.siamois.infrastructure.database.repositories.institution.InstitutionRepository;
import fr.siamois.infrastructure.database.repositories.person.PersonRepository;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ImportPlacesTest {

    private final SpatialUnitRepository places = mock(SpatialUnitRepository.class);
    private final InstitutionRepository institutions = mock(InstitutionRepository.class);
    private final PersonRepository persons = mock(PersonRepository.class);
    private final UserInfo userInfo = mock(UserInfo.class, Mockito.RETURNS_DEEP_STUBS);
    private final ImportPlaces importPlaces = new ImportPlaces(places, institutions, persons);

    @Test
    void aMissingPlaceIsCreated_anExistingOneReused() {
        when(userInfo.getInstitution().getId()).thenReturn(1L);
        when(userInfo.getUser().getId()).thenReturn(2L);
        SpatialUnit known = new SpatialUnit();
        known.setId(5L);
        when(places.findByNameAndInstitution("Chartres", 1L)).thenReturn(Optional.of(known));
        when(places.findByNameAndInstitution("Dreux", 1L)).thenReturn(Optional.empty());
        when(institutions.findById(any())).thenReturn(Optional.of(new Institution()));
        when(persons.findById(any())).thenReturn(Optional.of(new Person()));
        when(places.save(any())).thenAnswer(call -> {
            SpatialUnit saved = call.getArgument(0);
            saved.setId(6L);
            return saved;
        });

        assertThat(importPlaces.idByName(" Chartres ", userInfo)).isEqualTo(5L);
        assertThat(importPlaces.idByName("Dreux", userInfo)).isEqualTo(6L);
        String tooLong = "x".repeat(201);
        assertThatThrownBy(() -> importPlaces.idByName(tooLong, userInfo)).isInstanceOf(IllegalStateException.class);
    }
}
