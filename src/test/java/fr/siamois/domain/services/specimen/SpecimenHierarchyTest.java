package fr.siamois.domain.services.specimen;

import fr.siamois.domain.models.UserInfo;
import fr.siamois.domain.models.exceptions.HierarchyCycleException;
import fr.siamois.domain.models.relation.RelationSide;
import fr.siamois.domain.services.relation.RelationFieldIndex;
import fr.siamois.domain.services.relation.RelationLinkException;
import fr.siamois.domain.services.relation.RelationLinkService;
import fr.siamois.dto.entity.PersonDTO;
import fr.siamois.infrastructure.database.repositories.relation.RelationTreeQueries;
import fr.siamois.utils.context.ExecutionContextHolder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SpecimenHierarchyTest {

    private final RelationFieldIndex index = mock(RelationFieldIndex.class);
    private final RelationTreeQueries tree = mock(RelationTreeQueries.class);
    private final RelationLinkService links = mock(RelationLinkService.class);
    private final SpecimenHierarchy hierarchy = new SpecimenHierarchy(index, tree, links);

    SpecimenHierarchyTest() {
        when(index.sides()).thenReturn(Map.of(SpecimenHierarchy.CHILDREN_FIELD_ID,
                new RelationFieldIndex.Side(7L, RelationSide.SOURCE, false, false)));
    }

    @AfterEach
    void clearContext() {
        ExecutionContextHolder.set(null);
    }

    private void signedIn() {
        ExecutionContextHolder.set(new UserInfo(null, new PersonDTO(), "fr"));
    }

    private static List<Object[]> rows(Object[]... rows) {
        return List.of(rows);
    }

    @Test
    void theDefinitionsAreTheSystemOneAndEveryAdditionalHierarchicalField() {
        when(index.hierarchicalDefinitionIds()).thenReturn(Set.of(8L));
        SpecimenHierarchy.use(hierarchy);

        assertThat(hierarchy.definitionId()).isEqualTo(7L);
        assertThat(hierarchy.definitionIds()).containsExactlyInAnyOrder(7L, 8L);
        assertThat(SpecimenHierarchy.definitionIdsOf()).containsExactlyInAnyOrder(7L, 8L);
        hierarchy.register();
    }

    @Test
    void withoutTheSystemFieldTheHierarchyIsNotDefined() {
        when(index.sides()).thenReturn(Map.of());
        assertThatThrownBy(hierarchy::definitionId).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void ancestorClosureWalksUpLevelByLevelAndVisitsEachFindOnce() {
        when(index.hierarchicalDefinitionIds()).thenReturn(Set.of());
        // 4 and 5 have parents 2 and 3; 2 and 3 share the parent 1 (a diamond)
        when(tree.parentEdges(any(), any(), any())).thenAnswer(inv -> {
            java.util.Collection<Long> ids = inv.getArgument(2);
            Map<Long, List<Long>> parents = Map.of(4L, List.of(2L, 3L), 5L, List.of(3L), 2L, List.of(1L), 3L, List.of(1L));
            java.util.List<Object[]> edges = new java.util.ArrayList<>();
            ids.forEach(id -> parents.getOrDefault(id, List.of()).forEach(p -> edges.add(new Object[]{id, p})));
            return edges;
        });

        assertThat(hierarchy.ancestorClosure(List.of(4L, 5L))).containsExactlyInAnyOrder(4L, 5L, 2L, 3L, 1L);
        assertThat(hierarchy.ancestorClosure(List.of())).isEmpty();
    }

    @Test
    void systemEdgesAndParentIdsReadTheSystemDefinition() {
        when(tree.parentEdges(eq(List.of(7L)), any(), any())).thenReturn(rows(new Object[]{5L, 2L}, new Object[]{5L, 3L}));
        when(tree.childEdges(eq(List.of(7L)), any(), any())).thenReturn(rows(new Object[]{2L, 5L}));

        assertThat(hierarchy.parentIdsOf(5L)).containsExactlyInAnyOrder(2L, 3L);
        assertThat(hierarchy.systemChildEdges(List.of(2L))).hasSize(1);
    }

    @Test
    void setParentsAddsTheMissingAndRemovesTheSurplus() {
        signedIn();
        when(tree.linkIds(eq(List.of(7L)), any(), eq(5L), eq(true))).thenReturn(rows(new Object[]{100L, 2L}, new Object[]{101L, 3L}));

        hierarchy.setParents(5L, Set.of(3L, 4L));

        ArgumentCaptor<RelationLinkService.Changes> captor = ArgumentCaptor.forClass(RelationLinkService.Changes.class);
        verify(links).apply(captor.capture(), any(), any());
        assertThat(captor.getValue().side()).isEqualTo(RelationSide.TARGET);
        assertThat(captor.getValue().removeLinkIds()).containsExactly(100L);
        assertThat(captor.getValue().add()).extracting(a -> a.other().id()).containsExactly(4L);
    }

    @Test
    void setChildrenWithoutAnyChangeDoesNotApply() {
        signedIn();
        when(tree.linkIds(eq(List.of(7L)), any(), eq(1L), eq(false))).thenReturn(rows(new Object[]{100L, 2L}));

        hierarchy.setChildren(1L, Set.of(2L));

        verify(links, never()).apply(any(), any(), any());
    }

    @Test
    void writingWithoutAUserInTheContextFails() {
        when(tree.linkIds(any(), any(), eq(1L), eq(false))).thenReturn(List.of());
        assertThatThrownBy(() -> hierarchy.setChildren(1L, Set.of(2L))).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void linkFailuresAreTranslated() {
        signedIn();
        failWith(RelationLinkException.Reason.RULE_VIOLATION);
        assertThatThrownBy(() -> hierarchy.setChildren(1L, Set.of(2L))).isInstanceOf(HierarchyCycleException.class);
        failWith(RelationLinkException.Reason.SELF_LINK);
        assertThatThrownBy(() -> hierarchy.setChildren(1L, Set.of(2L))).isInstanceOf(IllegalArgumentException.class);
        failWith(RelationLinkException.Reason.CROSS_PROJECT);
        assertThatThrownBy(() -> hierarchy.setChildren(1L, Set.of(2L))).isInstanceOf(IllegalArgumentException.class);
        failWith(RelationLinkException.Reason.DUPLICATE);
        assertThatThrownBy(() -> hierarchy.setChildren(1L, Set.of(2L))).isInstanceOf(IllegalStateException.class);
        failWith(RelationLinkException.Reason.LINK_NOT_FOUND);
        assertThatThrownBy(() -> hierarchy.setChildren(1L, Set.of(2L))).isInstanceOf(RelationLinkException.class);
    }

    private void failWith(RelationLinkException.Reason reason) {
        org.mockito.Mockito.reset(links);
        doThrow(new RelationLinkException(reason, "x")).when(links).apply(any(), any(), any());
    }
}
