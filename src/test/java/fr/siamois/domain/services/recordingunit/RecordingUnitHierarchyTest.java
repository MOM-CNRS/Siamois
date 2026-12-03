package fr.siamois.domain.services.recordingunit;

import fr.siamois.domain.models.relation.RelationSide;
import fr.siamois.domain.services.relation.RelationFieldIndex;
import fr.siamois.domain.services.relation.RelationLinkService;
import fr.siamois.infrastructure.database.repositories.relation.RelationTreeQueries;
import fr.siamois.domain.models.UserInfo;
import fr.siamois.domain.models.exceptions.HierarchyCycleException;
import fr.siamois.domain.services.relation.RelationLinkException;
import fr.siamois.dto.entity.PersonDTO;
import fr.siamois.utils.context.ExecutionContextHolder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RecordingUnitHierarchyTest {

    private final RelationFieldIndex index = mock(RelationFieldIndex.class);
    private final RelationTreeQueries tree = mock(RelationTreeQueries.class);
    private final RelationLinkService links = mock(RelationLinkService.class);
    private final RecordingUnitHierarchy hierarchy = new RecordingUnitHierarchy(index, tree, links);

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
        verify(tree).parentEdges(eq(Set.of(7L, 8L)), any(), any());
        verify(tree).parentEdges(eq(List.of(7L)), any(), any());
    }

    @Test
    void ancestorClosureOfNothingIsNothing() {
        assertThat(hierarchy.ancestorClosure(List.of())).isEmpty();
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
    void staticAccessorsGoThroughTheRegisteredInstance() {
        when(index.hierarchicalDefinitionIds()).thenReturn(Set.of(8L));
        RecordingUnitHierarchy.use(hierarchy);

        assertThat(RecordingUnitHierarchy.systemDefinitionIdsOf()).containsExactly(7L);
        assertThat(RecordingUnitHierarchy.definitionIdsOf()).containsExactlyInAnyOrder(7L, 8L);
    }

    @Test
    void registerPublishesTheInstance() {
        hierarchy.register();
        assertThat(RecordingUnitHierarchy.systemDefinitionIdsOf()).containsExactly(7L);
    }

    @Test
    void withoutTheSystemFieldTheHierarchyIsNotDefined() {
        when(index.sides()).thenReturn(Map.of());
        assertThatThrownBy(hierarchy::definitionId).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void readsAreScopedToTheSystemDefinitionOrToAllOfThem() {
        when(index.hierarchicalDefinitionIds()).thenReturn(Set.of(8L));
        hierarchy.childEdges(List.of(1L));
        hierarchy.systemChildEdges(List.of(1L));
        hierarchy.countParents(List.of(1L));
        hierarchy.countChildren(List.of(1L));
        hierarchy.countDescendants(1L);
        hierarchy.countDescendantsAmong(1L, List.of(2L));

        verify(tree).childEdges(eq(Set.of(7L, 8L)), any(), any());
        verify(tree).childEdges(eq(List.of(7L)), any(), any());
        verify(tree).countParents(eq(List.of(7L)), any(), any());
        verify(tree).countChildren(eq(List.of(7L)), any(), any());
        verify(tree).countDescendants(eq(Set.of(7L, 8L)), any(), eq(1L));
        verify(tree).countDescendantsAmong(eq(Set.of(7L, 8L)), any(), eq(1L), eq(List.of(2L)));
    }

    @Test
    void parentIdsOfReadsTheSystemParents() {
        when(tree.parentEdges(eq(List.of(7L)), any(), any())).thenReturn(rows(new Object[]{5L, 2L}, new Object[]{5L, 3L}));
        assertThat(hierarchy.parentIdsOf(5L)).containsExactlyInAnyOrder(2L, 3L);
    }

    @Test
    void setParentsAddsTheMissingAndRemovesTheSurplus() {
        signedIn();
        // child 5 has the parent 2 (link 100) and 3 (link 101); the wanted ones are 3 and 4.
        when(tree.linkIds(eq(List.of(7L)), any(), eq(5L), eq(true))).thenReturn(rows(new Object[]{100L, 2L}, new Object[]{101L, 3L}));

        hierarchy.setParents(5L, Set.of(3L, 4L));

        ArgumentCaptor<RelationLinkService.Changes> captor = ArgumentCaptor.forClass(RelationLinkService.Changes.class);
        verify(links).apply(captor.capture(), any(), any());
        RelationLinkService.Changes changes = captor.getValue();
        assertThat(changes.side()).isEqualTo(RelationSide.TARGET);
        assertThat(changes.removeLinkIds()).containsExactly(100L);
        assertThat(changes.add()).extracting(a -> a.other().id()).containsExactly(4L);
    }

    @Test
    void setChildrenWithoutAnyChangeDoesNotApply() {
        signedIn();
        when(tree.linkIds(eq(List.of(7L)), any(), eq(1L), eq(false))).thenReturn(rows(new Object[]{100L, 2L}));

        hierarchy.setChildren(1L, Set.of(2L));

        verify(links, never()).apply(any(), any(), any());
    }

    @Test
    void addChildAppliesAnAddition() {
        signedIn();
        hierarchy.addChild(1L, 2L);

        ArgumentCaptor<RelationLinkService.Changes> captor = ArgumentCaptor.forClass(RelationLinkService.Changes.class);
        verify(links).apply(captor.capture(), any(), any());
        assertThat(captor.getValue().owner().id()).isEqualTo(1L);
        assertThat(captor.getValue().add()).hasSize(1);
    }

    @Test
    void removeChildRemovesTheDirectLink() {
        signedIn();
        when(tree.linkIds(eq(List.of(7L)), any(), eq(1L), eq(false))).thenReturn(rows(new Object[]{100L, 2L}, new Object[]{101L, 3L}));

        hierarchy.removeChild(1L, 3L);

        ArgumentCaptor<RelationLinkService.Changes> captor = ArgumentCaptor.forClass(RelationLinkService.Changes.class);
        verify(links).apply(captor.capture(), any(), any());
        assertThat(captor.getValue().removeLinkIds()).containsExactly(101L);
    }

    @Test
    void removeChildOfAnUnlinkedUnitFails() {
        signedIn();
        when(tree.linkIds(any(), any(), eq(1L), eq(false))).thenReturn(List.of());
        assertThatThrownBy(() -> hierarchy.removeChild(1L, 3L)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void writingWithoutAUserInTheContextFails() {
        assertThatThrownBy(() -> hierarchy.addChild(1L, 2L)).isInstanceOf(IllegalStateException.class);
        verify(links, never()).apply(any(), any(), any());
    }

    @Test
    void linkFailuresAreTranslated() {
        signedIn();
        failWith(RelationLinkException.Reason.RULE_VIOLATION);
        assertThatThrownBy(() -> hierarchy.addChild(1L, 2L)).isInstanceOf(HierarchyCycleException.class);
        failWith(RelationLinkException.Reason.SELF_LINK);
        assertThatThrownBy(() -> hierarchy.addChild(1L, 1L)).isInstanceOf(IllegalArgumentException.class);
        failWith(RelationLinkException.Reason.CROSS_PROJECT);
        assertThatThrownBy(() -> hierarchy.addChild(1L, 2L)).isInstanceOf(IllegalArgumentException.class);
        failWith(RelationLinkException.Reason.DUPLICATE);
        assertThatThrownBy(() -> hierarchy.addChild(1L, 2L)).isInstanceOf(IllegalStateException.class);
        failWith(RelationLinkException.Reason.LINK_NOT_FOUND);
        assertThatThrownBy(() -> hierarchy.addChild(1L, 2L)).isInstanceOf(RelationLinkException.class);
    }

    private void failWith(RelationLinkException.Reason reason) {
        org.mockito.Mockito.reset(links);
        doThrow(new RelationLinkException(reason, "x")).when(links).apply(any(), any(), any());
    }
}
