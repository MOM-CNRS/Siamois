package fr.siamois.domain.services;

import fr.siamois.domain.models.actionunit.ActionUnit;
import fr.siamois.domain.models.institution.Institution;
import fr.siamois.domain.models.relation.RelationEndKind;
import fr.siamois.domain.models.relation.RelationSide;
import fr.siamois.domain.models.spatialunit.SpatialUnit;
import fr.siamois.domain.services.relation.RelationFieldIndex;
import fr.siamois.domain.services.relation.RelationLinkService;
import fr.siamois.infrastructure.database.repositories.SpatialUnitRepository;
import fr.siamois.infrastructure.database.repositories.relation.RelationTreeQueries;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SpatialContextLinksTest {

    private final RelationFieldIndex index = mock(RelationFieldIndex.class);
    private final RelationTreeQueries queries = mock(RelationTreeQueries.class);
    private final SpatialUnitRepository places = mock(SpatialUnitRepository.class);
    private final SpatialContextLinks links = new SpatialContextLinks(index, queries, mock(RelationLinkService.class), places);

    @BeforeEach
    void definition() {
        when(index.sides()).thenReturn(Map.of(SpatialContextLinks.CONTEXT_FIELD_ID,
                new RelationFieldIndex.Side(9L, RelationSide.SOURCE, false, false)));
    }

    private static ActionUnit project(long id, long institutionId) {
        ActionUnit project = new ActionUnit();
        project.setId(id);
        Institution institution = new Institution();
        institution.setId(institutionId);
        project.setCreatedByInstitution(institution);
        return project;
    }

    private static SpatialUnit place(long id) {
        SpatialUnit place = new SpatialUnit();
        place.setId(id);
        return place;
    }

    @Test
    void fillGivesEachProjectItsPlacesInTwoQueries() {
        ActionUnit first = project(1, 5);
        ActionUnit second = project(2, 5);
        when(queries.pairs(eq(9L), eq(RelationEndKind.ACTION_UNIT), eq(RelationEndKind.SPATIAL_UNIT), anyCollection(), eq(false)))
                .thenReturn(List.of(new Object[]{1L, 10L}, new Object[]{1L, 11L}));
        when(places.findAllById(Set.of(10L, 11L))).thenReturn(List.of(place(10), place(11)));

        links.fill(List.of(first, second));

        assertThat(first.getSpatialContext()).extracting(SpatialUnit::getId).containsExactlyInAnyOrder(10L, 11L);
        assertThat(second.getSpatialContext()).isEmpty();
    }

    @Test
    void fillLeavesAProjectThatAlreadyHasItsContext() {
        ActionUnit loaded = project(1, 5);
        loaded.setSpatialContext(Set.of(place(10)));

        links.fill(List.of(loaded));

        verify(queries, never()).pairs(anyLong(), any(), any(), anyCollection(), eq(false));
    }

    @Test
    void replaceWritesTheLinksWithTheInstitutionAndNoProject() {
        ActionUnit project = project(1, 5);

        links.replace(project, Set.of(place(10), place(11)));

        verify(queries).replaceChildrenUnchecked(9L, RelationEndKind.ACTION_UNIT, RelationEndKind.SPATIAL_UNIT, 1L,
                Set.of(10L, 11L), 5L, null);
        assertThat(project.getSpatialContext()).hasSize(2);
    }
}
