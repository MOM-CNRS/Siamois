package fr.siamois.domain.services;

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

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ContainerHierarchyTest {

    private final RelationFieldIndex index = mock(RelationFieldIndex.class);
    private final RelationTreeQueries tree = mock(RelationTreeQueries.class);
    private final RelationLinkService links = mock(RelationLinkService.class);
    private final ContainerHierarchy hierarchy = new ContainerHierarchy(index, tree, links);

    ContainerHierarchyTest() {
        when(index.sides()).thenReturn(Map.of(ContainerHierarchy.CHILDREN_FIELD_ID,
                new RelationFieldIndex.Side(7L, RelationSide.SOURCE, false, false)));
        when(index.hierarchicalDefinitionIds()).thenReturn(Set.of(8L));
    }

    @AfterEach
    void clearContext() {
        ExecutionContextHolder.set(null);
    }

    @Test
    void theDefinitionsAreTheSystemOneAndEveryAdditionalHierarchicalField() {
        ContainerHierarchy.use(hierarchy);
        hierarchy.register();

        assertThat(hierarchy.definitionId()).isEqualTo(7L);
        assertThat(ContainerHierarchy.definitionIdsOf()).containsExactlyInAnyOrder(7L, 8L);
    }

    @Test
    void withoutTheSystemFieldTheHierarchyIsNotDefined() {
        when(index.sides()).thenReturn(Map.of());
        assertThatThrownBy(hierarchy::definitionId).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void theParentsAreReadOnTheSystemDefinition() {
        when(tree.parentEdges(eq(List.of(7L)), any(), eq(List.of(5L))))
                .thenReturn(List.<Object[]>of(new Object[]{5L, 2L}));

        assertThat(hierarchy.parentIdsOf(5L)).containsExactly(2L);
    }

    @Test
    void setParentReplacesTheParentOfTheContainer() {
        ExecutionContextHolder.set(new UserInfo(null, new PersonDTO(), "fr"));
        when(tree.linkIds(eq(List.of(7L)), any(), eq(5L), eq(true)))
                .thenReturn(List.<Object[]>of(new Object[]{100L, 1L}));

        hierarchy.setParent(5L, 2L);

        ArgumentCaptor<RelationLinkService.Changes> captor = ArgumentCaptor.forClass(RelationLinkService.Changes.class);
        verify(links).apply(captor.capture(), any(), any());
        assertThat(captor.getValue().side()).isEqualTo(RelationSide.TARGET);
        assertThat(captor.getValue().removeLinkIds()).containsExactly(100L);
        assertThat(captor.getValue().add()).extracting(a -> a.other().id()).containsExactly(2L);
    }

    @Test
    void setParentToNullRemovesIt() {
        ExecutionContextHolder.set(new UserInfo(null, new PersonDTO(), "fr"));
        when(tree.linkIds(eq(List.of(7L)), any(), eq(5L), eq(true)))
                .thenReturn(List.<Object[]>of(new Object[]{100L, 1L}));

        hierarchy.setParent(5L, null);

        ArgumentCaptor<RelationLinkService.Changes> captor = ArgumentCaptor.forClass(RelationLinkService.Changes.class);
        verify(links).apply(captor.capture(), any(), any());
        assertThat(captor.getValue().removeLinkIds()).containsExactly(100L);
        assertThat(captor.getValue().add()).isEmpty();
    }
}
