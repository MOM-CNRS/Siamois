package fr.siamois.infrastructure.database.repositories.specs;

import fr.siamois.domain.models.relation.RelationSide;
import fr.siamois.domain.models.spatialunit.SpatialUnit;
import fr.siamois.domain.services.SpatialContextLinks;
import fr.siamois.domain.services.relation.RelationFieldIndex;
import fr.siamois.domain.services.relation.RelationLinkService;
import fr.siamois.infrastructure.database.repositories.SpatialUnitRepository;
import fr.siamois.infrastructure.database.repositories.relation.RelationTreeQueries;
import jakarta.persistence.criteria.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;

import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SpatialUnitSpecSortTest {

    @Mock
    private Root<SpatialUnit> root;
    @Mock
    private CriteriaQuery<?> query;
    @Mock
    private CriteriaBuilder cb;
    @Mock
    private Path<List<?>> collectionPath;
    @Mock
    private Expression<Integer> sizeExpr;
    @Mock
    private Order order;

    @Test
    void orderByActionsCount_ascending_ordersByTheProjectsWhoseContextHoldsThePlace() {
        RelationFieldIndex index = mock(RelationFieldIndex.class);
        when(index.sides()).thenReturn(Map.of(SpatialContextLinks.CONTEXT_FIELD_ID,
                new RelationFieldIndex.Side(9L, RelationSide.SOURCE, false, false)));
        SpatialContextLinks.use(new SpatialContextLinks(index, mock(RelationTreeQueries.class),
                mock(RelationLinkService.class), mock(SpatialUnitRepository.class)));
        CriteriaQuery<?> deepQuery = mock(CriteriaQuery.class, RETURNS_DEEP_STUBS);
        CriteriaBuilder deepCb = mock(CriteriaBuilder.class, RETURNS_DEEP_STUBS);

        SpatialUnitSpec.orderByActionsCount(Sort.Direction.ASC).toPredicate(root, deepQuery, deepCb);

        verify(deepQuery).orderBy(any(Order.class));
        verify(deepCb).asc(any());
    }

    @Test
    void orderByRecordingUnitCount_descending_setsDescOrderOnQuery() {
        when(root.<List<?>>get("recordingUnitList")).thenReturn(collectionPath);
        when(cb.size(collectionPath)).thenReturn(sizeExpr);
        when(cb.desc(sizeExpr)).thenReturn(order);
        when(cb.conjunction()).thenReturn(null);

        Specification<SpatialUnit> spec = SpatialUnitSpec.orderByRecordingUnitCount(Sort.Direction.DESC);
        spec.toPredicate(root, query, cb);

        verify(query).orderBy(order);
        verify(cb).desc(sizeExpr);
    }
}
