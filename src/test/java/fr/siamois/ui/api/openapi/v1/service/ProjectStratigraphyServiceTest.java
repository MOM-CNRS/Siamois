package fr.siamois.ui.api.openapi.v1.service;

import fr.siamois.domain.services.vocabulary.ConceptLabelBatchResolver;
import fr.siamois.infrastructure.database.repositories.relation.ProjectStratigraphyQueries;
import fr.siamois.infrastructure.database.repositories.relation.ProjectStratigraphyQueries.*;
import fr.siamois.ui.api.openapi.v1.resource.project.ProjectStratigraphyResource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ProjectStratigraphyServiceTest {

    @Mock
    private ProjectStratigraphyQueries queries;
    @Mock
    private ConceptLabelBatchResolver resolver;
    @InjectMocks
    private ProjectStratigraphyService service;

    @Test
    void aProjectWithoutLinksReadsNothingElse() {
        when(queries.links(1L)).thenReturn(List.of());

        ProjectStratigraphyResource result = service.stratigraphyOf(1L, "fr");

        assertThat(result.units()).isEmpty();
        assertThat(result.links()).isEmpty();
        verifyNoInteractions(resolver);
    }

    @Test
    void labelsTheTypesAndGivesEachUnitAndPlaceItsParents() {
        when(queries.links(1L)).thenReturn(List.of(new LinkRow("stratigraphy", 10L, 11L, 500L, "rec", true)));
        when(queries.units(1L)).thenReturn(List.of(
                new UnitRow(10L, "US 10", null, null, 30L, true),
                new UnitRow(11L, "US 11", null, null, null, true),
                new UnitRow(20L, "ST 1", 600L, "st", null, false)));
        when(queries.unitHierarchy(1L)).thenReturn(List.of(new Pair(10L, 20L)));
        when(queries.places(1L)).thenReturn(List.of(new PlaceRow(30L, "Sondage", null, null), new PlaceRow(31L, "Secteur 5", 700L, "sect")));
        when(queries.placeHierarchy(1L)).thenReturn(List.of(new Pair(30L, 31L)));
        when(resolver.resolveLabels(any(), eq("fr"))).thenReturn(Map.of(500L, "recouvre", 600L, "Structure"));

        ProjectStratigraphyResource result = service.stratigraphyOf(1L, "fr");

        assertThat(result.links()).containsExactly(new ProjectStratigraphyResource.Link("10", "11", "stratigraphy",
                new ProjectStratigraphyResource.TypeRef("500", "recouvre"), true));
        assertThat(result.units()).extracting(ProjectStratigraphyResource.Unit::parentIds)
                .containsExactly(List.of("20"), List.of(), List.of());
        assertThat(result.units().get(0).placeId()).isEqualTo("30");
        assertThat(result.units().get(2).type()).isEqualTo(new ProjectStratigraphyResource.TypeRef("600", "Structure"));
        // A concept with no label reads as its external id.
        assertThat(result.places().get(1).type()).isEqualTo(new ProjectStratigraphyResource.TypeRef("700", "[sect]"));
        assertThat(result.places().get(0).parentIds()).containsExactly("31");
    }
}
