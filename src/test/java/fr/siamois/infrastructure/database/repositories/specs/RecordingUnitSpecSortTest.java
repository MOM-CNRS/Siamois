package fr.siamois.infrastructure.database.repositories.specs;

import fr.siamois.domain.models.recordingunit.RecordingUnit;
import fr.siamois.domain.services.recordingunit.RecordingUnitHierarchy;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Order;
import jakarta.persistence.criteria.Root;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** The sorts by number of parents, children or finds: the first two count links of the hierarchical relation. */
@SuppressWarnings({"unchecked", "rawtypes"})
class RecordingUnitSpecSortTest {

    private final Root<RecordingUnit> root = mock(Root.class, RETURNS_DEEP_STUBS);
    private final CriteriaQuery<?> query = mock(CriteriaQuery.class, RETURNS_DEEP_STUBS);
    private final CriteriaBuilder cb = mock(CriteriaBuilder.class, RETURNS_DEEP_STUBS);

    @BeforeEach
    void definition() {
        RecordingUnitHierarchy hierarchy = mock(RecordingUnitHierarchy.class);
        when(hierarchy.definitionId()).thenReturn(7L);
        RecordingUnitHierarchy.use(hierarchy);
    }

    @Test
    void orderBySpecimenCount_ascending_setsAscOrderOnQuery() {
        var path = mock(jakarta.persistence.criteria.Path.class);
        when(root.get("specimenList")).thenReturn(path);
        Expression<Integer> size = mock(Expression.class);
        when(cb.size((jakarta.persistence.criteria.Expression<? extends java.util.Collection<?>>) any())).thenReturn(size);
        Order order = mock(Order.class);
        when(cb.asc(size)).thenReturn(order);

        RecordingUnitSpec.orderBySpecimenCount(Sort.Direction.ASC).toPredicate(root, query, cb);

        verify(query).orderBy(order);
    }

    @Test
    void orderByParentsAndChildrenCount_ordersOnACountOfTheHierarchyLinks() {
        for (boolean parents : new boolean[]{true, false}) {
            for (Sort.Direction direction : Sort.Direction.values()) {
                CriteriaBuilder b = mock(CriteriaBuilder.class, RETURNS_DEEP_STUBS);
                CriteriaQuery<?> q = mock(CriteriaQuery.class, RETURNS_DEEP_STUBS);
                Order order = mock(Order.class);
                when(b.asc(any(Expression.class))).thenReturn(order);
                when(b.desc(any(Expression.class))).thenReturn(order);

                Specification<RecordingUnit> spec = parents ? RecordingUnitSpec.orderByParentsCount(direction)
                        : RecordingUnitSpec.orderByChildrenCount(direction);
                spec.toPredicate(root, q, b);

                verify(q).orderBy(order);
                verify(q).subquery(Long.class); // the count is a correlated subquery on relation_link
                if (direction == Sort.Direction.ASC) verify(b).asc(any(Expression.class));
                else verify(b).desc(any(Expression.class));
            }
        }
    }
}
