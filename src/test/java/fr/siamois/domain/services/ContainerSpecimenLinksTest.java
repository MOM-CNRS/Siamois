package fr.siamois.domain.services;

import fr.siamois.domain.models.relation.RelationSide;
import fr.siamois.domain.services.relation.RelationBetween;
import fr.siamois.domain.services.relation.RelationFieldIndex;
import fr.siamois.domain.services.relation.RelationLinkService;
import fr.siamois.infrastructure.database.repositories.relation.RelationTreeQueries;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ContainerSpecimenLinksTest {

    private final RelationFieldIndex index = mock(RelationFieldIndex.class);
    private final ContainerSpecimenLinks links =
            new ContainerSpecimenLinks(index, mock(RelationTreeQueries.class), mock(RelationLinkService.class));

    @Test
    void theRelationIsTheOneOfTheContainersFindsField() {
        when(index.sides()).thenReturn(Map.of(ContainerSpecimenLinks.SPECIMENS_FIELD_ID,
                new RelationFieldIndex.Side(5L, RelationSide.SOURCE, false, false)));

        assertThat(links.relation().definitionId()).isEqualTo(5L);
    }

    @Test
    void withoutTheFieldTheRelationIsNotDefined() {
        when(index.sides()).thenReturn(Map.of());
        RelationBetween relation = links.relation();

        assertThatThrownBy(relation::definitionId).isInstanceOf(IllegalStateException.class);
    }
}
