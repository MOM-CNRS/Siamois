package fr.siamois.domain.services.relation;

import fr.siamois.domain.models.UserInfo;
import fr.siamois.domain.models.relation.RelationEndKind;
import fr.siamois.domain.models.relation.RelationSide;
import fr.siamois.dto.entity.PersonDTO;
import fr.siamois.infrastructure.database.repositories.relation.RelationTreeQueries;
import fr.siamois.utils.context.ExecutionContextHolder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RelationBetweenTest {

    private static final long CHILDREN_FIELD = -511L;

    private final RelationFieldIndex index = mock(RelationFieldIndex.class);
    private final RelationTreeQueries tree = mock(RelationTreeQueries.class);
    private final RelationLinkService links = mock(RelationLinkService.class);
    private final RelationBetween between = new RelationBetween(index, tree, links, RelationEndKind.PHASE,
            RelationEndKind.RECORDING_UNIT, CHILDREN_FIELD, "not defined", "same project");

    RelationBetweenTest() {
        when(index.sides()).thenReturn(Map.of(CHILDREN_FIELD,
                new RelationFieldIndex.Side(7L, RelationSide.SOURCE, false, false)));
    }

    @AfterEach
    void clearContext() {
        ExecutionContextHolder.set(null);
    }

    private static List<Object[]> rows(long... pairs) {
        List<Object[]> out = new ArrayList<>();
        for (int i = 0; i < pairs.length; i += 2) out.add(new Object[]{pairs[i], pairs[i + 1]});
        return out;
    }

    @Test
    void theDefinitionIsTheOneOfTheChildrenField() {
        assertThat(between.definitionId()).isEqualTo(7L);
    }

    @Test
    void withoutTheFieldTheRelationIsNotDefined() {
        when(index.sides()).thenReturn(Map.of());
        assertThatThrownBy(between::definitionId).isInstanceOf(IllegalStateException.class).hasMessage("not defined");
    }

    @Test
    void parentsAndChildrenAreGroupedByOwner() {
        when(tree.pairs(7L, RelationEndKind.PHASE, RelationEndKind.RECORDING_UNIT, List.of(1L, 2L), true))
                .thenReturn(rows(1L, 10L, 1L, 11L, 2L, 10L));
        when(tree.pairs(7L, RelationEndKind.PHASE, RelationEndKind.RECORDING_UNIT, List.of(10L), false))
                .thenReturn(rows(10L, 1L, 10L, 2L));

        assertThat(between.parentsOf(List.of(1L, 2L))).isEqualTo(Map.of(1L, Set.of(10L, 11L), 2L, Set.of(10L)));
        assertThat(between.childrenOf(List.of(10L))).isEqualTo(Map.of(10L, Set.of(1L, 2L)));
        assertThat(between.parentIdsOf(3L)).isEmpty();
        assertThat(between.childIdsOf(10L)).containsExactlyInAnyOrder(1L, 2L);
    }

    @Test
    void setParentsAddsTheMissingAndRemovesTheSurplusOnTheChildsSide() {
        ExecutionContextHolder.set(new UserInfo(null, new PersonDTO(), "fr"));
        // the unit 1 has the phase 10 (link 100) and the phase 11 (link 101); it must have 11 and 12
        when(tree.pairLinkIds(7L, RelationEndKind.PHASE, RelationEndKind.RECORDING_UNIT, 1L, true))
                .thenReturn(rows(100L, 10L, 101L, 11L));

        between.setParents(1L, Set.of(11L, 12L));

        ArgumentCaptor<RelationLinkService.Changes> captor = ArgumentCaptor.forClass(RelationLinkService.Changes.class);
        verify(links).apply(captor.capture(), any(), any());
        RelationLinkService.Changes changes = captor.getValue();
        assertThat(changes.definitionId()).isEqualTo(7L);
        assertThat(changes.side()).isEqualTo(RelationSide.TARGET);
        assertThat(changes.owner()).isEqualTo(new RelationLinkService.End(RelationEndKind.RECORDING_UNIT, 1L));
        assertThat(changes.removeLinkIds()).containsExactly(100L);
        assertThat(changes.add()).extracting(a -> a.other().kind()).containsExactly(RelationEndKind.PHASE);
        assertThat(changes.add()).extracting(a -> a.other().id()).containsExactly(12L);
    }

    @Test
    void setChildrenWritesOnTheParentsSide() {
        ExecutionContextHolder.set(new UserInfo(null, new PersonDTO(), "fr"));
        when(tree.pairLinkIds(7L, RelationEndKind.PHASE, RelationEndKind.RECORDING_UNIT, 10L, false)).thenReturn(List.of());

        between.setChildren(10L, Set.of(1L));

        ArgumentCaptor<RelationLinkService.Changes> captor = ArgumentCaptor.forClass(RelationLinkService.Changes.class);
        verify(links).apply(captor.capture(), any(), any());
        assertThat(captor.getValue().side()).isEqualTo(RelationSide.SOURCE);
        assertThat(captor.getValue().owner()).isEqualTo(new RelationLinkService.End(RelationEndKind.PHASE, 10L));
        assertThat(captor.getValue().add()).extracting(a -> a.other().kind()).containsExactly(RelationEndKind.RECORDING_UNIT);
    }

    @Test
    void nothingIsWrittenWhenTheLinksAreAlreadyTheWantedOnes() {
        when(tree.pairLinkIds(7L, RelationEndKind.PHASE, RelationEndKind.RECORDING_UNIT, 1L, true))
                .thenReturn(rows(100L, 10L));

        between.setParents(1L, Set.of(10L));

        verify(links, never()).apply(any(), any(), any());
    }

    @Test
    void theImportWritesWithoutTheChecks() {
        between.setParentsUnchecked(1L, Set.of(10L), 5L, 6L);

        verify(tree).replaceParentsUnchecked(eq(7L), eq(RelationEndKind.PHASE), eq(RelationEndKind.RECORDING_UNIT),
                eq(1L), eq(Set.of(10L)), eq(5L), eq(6L));
        verify(links, never()).apply(any(), any(), any());
        verify(tree, never()).pairLinkIds(anyLong(), any(), any(), anyLong(), anyBoolean());
    }
}
