package fr.siamois.infrastructure.database.repositories.specs;

import fr.siamois.domain.models.recordingunit.RecordingUnit;
import fr.siamois.domain.services.recordingunit.RecordingUnitHierarchy;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.jpa.domain.Specification;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** The root of a tree in a context: no parent of the unit, through the hierarchical relation's links, is in the context. */
@SuppressWarnings({"unchecked", "rawtypes"})
class RecordingUnitSpecTreeTest {

    private final Root<RecordingUnit> root = mock(Root.class, RETURNS_DEEP_STUBS);
    private final CriteriaQuery<?> query = mock(CriteriaQuery.class, RETURNS_DEEP_STUBS);
    private final CriteriaBuilder cb = mock(CriteriaBuilder.class, RETURNS_DEEP_STUBS);
    private final Predicate exists = mock(Predicate.class);
    private final Predicate notExists = mock(Predicate.class);

    @BeforeEach
    void wire() {
        RecordingUnitHierarchy hierarchy = mock(RecordingUnitHierarchy.class);
        when(hierarchy.definitionId()).thenReturn(7L);
        RecordingUnitHierarchy.use(hierarchy);
        when(cb.exists(any(Subquery.class))).thenReturn(exists);
        when(cb.not(exists)).thenReturn(notExists);
    }

    @Test
    void aUnitIsARootWhenNoParentOfItSatisfiesTheContext() {
        AtomicInteger consulted = new AtomicInteger();
        Predicate inScope = mock(Predicate.class);
        Specification<RecordingUnit> scope = (r, q, c) -> {
            consulted.incrementAndGet();
            return inScope;
        };

        Predicate result = RecordingUnitSpec.hasNoParentIn(scope).toPredicate(root, query, cb);

        assertSame(notExists, result);
        assertEquals(1, consulted.get());
        verify(cb, atLeastOnce()).and(any(Expression.class), eq(inScope));
    }

    @Test
    void aContextWithoutAPredicateStillLooksAtTheParents() {
        Specification<RecordingUnit> everything = (r, q, c) -> null;

        Predicate result = RecordingUnitSpec.hasNoParentIn(everything).toPredicate(root, query, cb);

        assertSame(notExists, result);
        verify(query).subquery(Long.class);
    }
}
