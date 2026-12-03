package fr.siamois.domain.services.recordingunit;

import fr.siamois.domain.models.relation.RelationSide;
import fr.siamois.domain.services.relation.RelationFieldIndex;
import fr.siamois.domain.services.relation.RelationLinkService;
import fr.siamois.infrastructure.database.repositories.relation.RelationTreeQueries;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class RecordingUnitHierarchyTest {

    private final RelationFieldIndex index = mock(RelationFieldIndex.class);
    private final RelationTreeQueries tree = mock(RelationTreeQueries.class);
    private final RecordingUnitHierarchy hierarchy = new RecordingUnitHierarchy(index, tree, mock(RelationLinkService.class));

    RecordingUnitHierarchyTest() {
        when(index.sides()).thenReturn(Map.of(RecordingUnitHierarchy.CHILDREN_FIELD_ID,
                new RelationFieldIndex.Side(7L, RelationSide.SOURCE, false, false)));
    }

    @Test
    void ancestorClosureWalksUpLevelByLevelAndVisitsEachUnitOnce() {
        // 4 and 5 have parents 2 and 3; 2 and 3 share the parent 1 (a diamond); 1 has none.
        when(tree.parentEdges(eq(Set.of(7L)), any(), any())).thenAnswer(inv -> {
            java.util.Collection<Long> ids = inv.getArgument(2);
            java.util.List<Object[]> edges = new java.util.ArrayList<>();
            Map<Long, List<Long>> parents = Map.of(4L, List.of(2L, 3L), 5L, List.of(3L), 2L, List.of(1L), 3L, List.of(1L));
            ids.forEach(id -> parents.getOrDefault(id, List.of()).forEach(p -> edges.add(new Object[]{id, p})));
            return edges;
        });

        assertThat(hierarchy.ancestorClosure(List.of(4L, 5L))).containsExactlyInAnyOrder(4L, 5L, 2L, 3L, 1L);
    }

    @Test
    void theTreeReadsTheSystemDefinitionAndEveryAdditionalHierarchicalField() {
        when(index.hierarchicalDefinitionIds()).thenReturn(Set.of(7L, 8L));

        assertThat(hierarchy.definitionIds()).containsExactlyInAnyOrder(7L, 8L);
        assertThat(hierarchy.definitionId()).isEqualTo(7L);
        hierarchy.parentEdges(List.of(1L));
        hierarchy.systemParentEdges(List.of(1L));
        org.mockito.Mockito.verify(tree).parentEdges(eq(Set.of(7L, 8L)), any(), any());
        org.mockito.Mockito.verify(tree).parentEdges(eq(List.of(7L)), any(), any());
    }

    @Test
    void ancestorClosureOfNothingIsNothing() {
        assertThat(hierarchy.ancestorClosure(List.of())).isEmpty();
    }
}
