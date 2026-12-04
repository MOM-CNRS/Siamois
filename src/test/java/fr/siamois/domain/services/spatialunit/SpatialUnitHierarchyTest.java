package fr.siamois.domain.services.spatialunit;

import fr.siamois.domain.models.UserInfo;
import fr.siamois.domain.models.relation.RelationSide;
import fr.siamois.domain.services.relation.RelationFieldIndex;
import fr.siamois.domain.services.relation.RelationLinkService;
import fr.siamois.dto.entity.PersonDTO;
import fr.siamois.infrastructure.database.repositories.relation.RelationTreeQueries;
import fr.siamois.utils.context.ExecutionContextHolder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SpatialUnitHierarchyTest {

    private final RelationFieldIndex index = mock(RelationFieldIndex.class);
    private final RelationTreeQueries tree = mock(RelationTreeQueries.class);
    private final RelationLinkService links = mock(RelationLinkService.class);
    private final SpatialUnitHierarchy hierarchy = new SpatialUnitHierarchy(index, tree, links);

    SpatialUnitHierarchyTest() {
        when(index.sides()).thenReturn(Map.of(SpatialUnitHierarchy.CHILDREN_FIELD_ID,
                new RelationFieldIndex.Side(7L, RelationSide.SOURCE, false, false),
                SpatialUnitHierarchy.COMMUNE_CHILDREN_FIELD_ID,
                new RelationFieldIndex.Side(9L, RelationSide.SOURCE, false, false)));
        when(index.hierarchicalDefinitionIds()).thenReturn(Set.of(8L));
    }

    @AfterEach
    void clearContext() {
        ExecutionContextHolder.set(null);
    }

    private static List<Object[]> edges(long... pairs) {
        List<Object[]> out = new ArrayList<>();
        for (int i = 0; i < pairs.length; i += 2) out.add(new Object[]{pairs[i], pairs[i + 1]});
        return out;
    }

    /** {@code [owner, other]} rows of a fake graph given as parent -> children. */
    private void graph(Map<Long, List<Long>> children) {
        when(tree.childEdges(any(), any(), any())).thenAnswer(inv -> {
            Collection<Long> ids = inv.getArgument(2);
            List<Object[]> out = new ArrayList<>();
            ids.forEach(id -> children.getOrDefault(id, List.of()).forEach(c -> out.add(new Object[]{id, c})));
            return out;
        });
        when(tree.parentEdges(any(), any(), any())).thenAnswer(inv -> {
            Collection<Long> ids = inv.getArgument(2);
            List<Object[]> out = new ArrayList<>();
            children.forEach((p, cs) -> cs.stream().filter(ids::contains).forEach(c -> out.add(new Object[]{c, p})));
            return out;
        });
    }

    @Test
    void theDefinitionsAreTheSystemOneAndEveryAdditionalHierarchicalField() {
        SpatialUnitHierarchy.use(hierarchy);
        hierarchy.register();

        assertThat(hierarchy.definitionId()).isEqualTo(7L);
        assertThat(hierarchy.definitionIds()).containsExactlyInAnyOrder(7L, 8L);
        assertThat(SpatialUnitHierarchy.definitionIdsOf()).containsExactlyInAnyOrder(7L, 8L);
    }

    @Test
    void withoutTheSystemFieldTheHierarchyIsNotDefined() {
        when(index.sides()).thenReturn(Map.of());
        assertThatThrownBy(hierarchy::definitionId).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void countsAndPresenceReadEveryDefinition() {
        when(tree.countParents(any(), any(), eq(List.of(5L)))).thenReturn(edges(5L, 2L));
        when(tree.countChildren(any(), any(), eq(List.of(5L)))).thenReturn(List.of());

        assertThat(hierarchy.hasParent(5L)).isTrue();
        assertThat(hierarchy.hasChild(5L)).isFalse();
        assertThat(hierarchy.countParents(List.of(5L))).hasSize(1);
        assertThat(hierarchy.countChildren(List.of(5L))).isEmpty();
    }

    @Test
    void ancestorClosureAndDirectNeighbours() {
        // 1 > 2 > 4, 1 > 3 > 4 (a diamond)
        graph(Map.of(1L, List.of(2L, 3L), 2L, List.of(4L), 3L, List.of(4L)));

        assertThat(hierarchy.ancestorClosure(List.of(4L))).containsExactlyInAnyOrder(4L, 2L, 3L, 1L);
        assertThat(hierarchy.parentIdsOf(4L)).containsExactlyInAnyOrder(2L, 3L);
        assertThat(hierarchy.childIdsOf(1L)).containsExactlyInAnyOrder(2L, 3L);
    }

    @Test
    void descendantsStopAtTheDepthAndTheRootsAreLeftOut() {
        // 1 > 2 > 3 > 4, and 4 > 1 (a loop)
        graph(Map.of(1L, List.of(2L), 2L, List.of(3L), 3L, List.of(4L), 4L, List.of(1L)));

        assertThat(hierarchy.descendantsUpToDepth(List.of(1L), 2)).containsExactlyInAnyOrder(2L, 3L);
        assertThat(hierarchy.descendantsUpToDepth(List.of(1L), 10)).containsExactlyInAnyOrder(2L, 3L, 4L);
    }

    @Test
    void parentsHavingChildrenCanBeNarrowedToAClosure() {
        graph(Map.of(1L, List.of(2L), 3L, List.of(4L)));

        assertThat(hierarchy.parentsHavingChildren(List.of(1L, 3L), null)).containsExactlyInAnyOrder(1L, 3L);
        assertThat(hierarchy.parentsHavingChildren(List.of(1L, 3L), Set.of(4L))).containsExactly(3L);
    }

    @Test
    void descendantCountsGoThroughTheTreeQueries() {
        when(tree.countDescendants(any(), any(), eq(1L))).thenReturn(4L);
        when(tree.countDescendantsAmong(any(), any(), eq(1L), eq(Set.of(2L)))).thenReturn(1L);

        assertThat(hierarchy.countDescendants(1L)).isEqualTo(4L);
        assertThat(hierarchy.countDescendantsAmong(1L, Set.of(2L))).isEqualTo(1L);
    }

    @Test
    void setChildrenAndSetParentsApplyOnTheSystemDefinition() {
        ExecutionContextHolder.set(new UserInfo(null, new PersonDTO(), "fr"));
        when(tree.linkIds(eq(List.of(7L)), any(), eq(1L), eq(false))).thenReturn(edges(100L, 2L));
        when(tree.linkIds(eq(List.of(7L)), any(), eq(5L), eq(true))).thenReturn(List.of());

        hierarchy.setChildren(1L, Set.of(3L));
        hierarchy.setParents(5L, Set.of(1L));

        ArgumentCaptor<RelationLinkService.Changes> captor = ArgumentCaptor.forClass(RelationLinkService.Changes.class);
        verify(links, times(2)).apply(captor.capture(), any(), any());
        assertThat(captor.getAllValues().get(0).removeLinkIds()).containsExactly(100L);
        assertThat(captor.getAllValues().get(0).side()).isEqualTo(RelationSide.SOURCE);
        assertThat(captor.getAllValues().get(1).side()).isEqualTo(RelationSide.TARGET);
    }

    @Test
    void theCommuneRelationIsADefinitionOfItsOwn() {
        assertThat(hierarchy.communeDefinitionId()).isEqualTo(9L);
    }

    @Test
    void withoutTheCommuneFieldTheRelationIsNotDefined() {
        when(index.sides()).thenReturn(Map.of());
        assertThatThrownBy(hierarchy::communeDefinitionId).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void communeIdsAreReadFromTheCommuneDefinitionOnly() {
        when(tree.parentEdges(eq(List.of(9L)), any(), any())).thenReturn(edges(5L, 1L, 6L, 2L));

        assertThat(hierarchy.communeIdsOf(List.of(5L, 6L, 7L))).isEqualTo(Map.of(5L, 1L, 6L, 2L));
    }

    @Test
    void setCommuneReplacesTheCommuneOfThePlaceOnItsDefinition() {
        ExecutionContextHolder.set(new UserInfo(null, new PersonDTO(), "fr"));
        // the place 5 has the commune 1 (link 100); it moves to the commune 2
        when(tree.linkIds(eq(List.of(9L)), any(), eq(5L), eq(true))).thenReturn(edges(100L, 1L));

        hierarchy.setCommune(5L, 2L);

        ArgumentCaptor<RelationLinkService.Changes> captor = ArgumentCaptor.forClass(RelationLinkService.Changes.class);
        verify(links).apply(captor.capture(), any(), any());
        assertThat(captor.getValue().definitionId()).isEqualTo(9L);
        assertThat(captor.getValue().side()).isEqualTo(RelationSide.TARGET);
        assertThat(captor.getValue().removeLinkIds()).containsExactly(100L);
        assertThat(captor.getValue().add()).extracting(a -> a.other().id()).containsExactly(2L);
    }

    @Test
    void setCommuneToNullRemovesIt() {
        ExecutionContextHolder.set(new UserInfo(null, new PersonDTO(), "fr"));
        when(tree.linkIds(eq(List.of(9L)), any(), eq(5L), eq(true))).thenReturn(edges(100L, 1L));

        hierarchy.setCommune(5L, null);

        ArgumentCaptor<RelationLinkService.Changes> captor = ArgumentCaptor.forClass(RelationLinkService.Changes.class);
        verify(links).apply(captor.capture(), any(), any());
        assertThat(captor.getValue().removeLinkIds()).containsExactly(100L);
        assertThat(captor.getValue().add()).isEmpty();
    }

    @Test
    void theCommuneHierarchyIsPartOfTheTree() {
        when(index.hierarchicalDefinitionIds()).thenReturn(Set.of(9L));

        assertThat(hierarchy.definitionIds()).containsExactlyInAnyOrder(7L, 9L);
    }
}
