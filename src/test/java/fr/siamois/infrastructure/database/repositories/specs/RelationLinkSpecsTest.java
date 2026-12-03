package fr.siamois.infrastructure.database.repositories.specs;

import fr.siamois.domain.models.recordingunit.RecordingUnit;
import fr.siamois.domain.models.relation.RelationEndKind;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;

import java.util.List;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

@SuppressWarnings({"unchecked", "rawtypes"})
class RelationLinkSpecsTest {

    private final CriteriaBuilder cb = mock(CriteriaBuilder.class, RETURNS_DEEP_STUBS);
    private final CriteriaQuery<?> query = mock(CriteriaQuery.class, RETURNS_DEEP_STUBS);
    private final Root<RecordingUnit> root = mock(Root.class, RETURNS_DEEP_STUBS);
    private final Supplier<java.util.Collection<Long>> definitions = () -> List.of(7L, 8L);
    private final RelationEndKind kind = RelationEndKind.RECORDING_UNIT;

    private void build(Specification<RecordingUnit> spec) {
        spec.toPredicate(root, (CriteriaQuery) query, cb);
    }

    @Test
    void parentAndChildPredicatesAreBuiltOnEveryDefinition() {
        build(RelationLinkSpecs.hasParent(definitions, kind, 3L));
        build(RelationLinkSpecs.hasParentAmong(definitions, kind, List.of(3L, 4L)));
        build(RelationLinkSpecs.hasChildAmong(definitions, kind, List.of(3L)));
        build(RelationLinkSpecs.hasNoParent(definitions, kind));
        verify(cb, org.mockito.Mockito.atLeast(4)).exists(any());
    }

    @Test
    void hasNoParentInScopesTheParentsAndOptionallyTheProject() {
        Specification<RecordingUnit> scope = (r, q, b) -> mock(Predicate.class);
        Specification<RecordingUnit> noScope = (r, q, b) -> null;

        build(RelationLinkSpecs.hasNoParentIn(RecordingUnit.class, definitions, kind, scope, "fkProject"));
        build(RelationLinkSpecs.hasNoParentIn(RecordingUnit.class, definitions, kind, noScope, null));
        verify(cb, org.mockito.Mockito.atLeast(2)).not(any());
    }

    @Test
    void orderByLinkCountSortsInBothDirections() {
        for (boolean parents : new boolean[]{true, false}) {
            for (Sort.Direction direction : Sort.Direction.values()) {
                Specification<RecordingUnit> spec = RelationLinkSpecs.orderByLinkCount(definitions, kind, parents, direction);
                assertThat(spec.toPredicate(root, (CriteriaQuery) query, cb)).isNotNull();
            }
        }
        verify(query, org.mockito.Mockito.atLeast(4)).orderBy(any(jakarta.persistence.criteria.Order.class));
    }
}
