package fr.siamois.domain.services.relation;

import fr.siamois.domain.models.form.customfield.CustomField;
import fr.siamois.domain.models.form.customfield.CustomFieldRelation;
import fr.siamois.domain.models.relation.RelationDefinition;
import fr.siamois.infrastructure.database.repositories.relation.RelationDefinitionRepository;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RelationFieldIndexTest {

    private final RelationDefinitionRepository repository = mock(RelationDefinitionRepository.class);
    private final RelationFieldIndex index = new RelationFieldIndex(repository);

    private static RelationDefinition definition(long id, boolean hierarchical, boolean simple, long source, long target) {
        RelationDefinition d = mock(RelationDefinition.class);
        CustomField s = new CustomFieldRelation();
        s.setId(source);
        CustomField t = new CustomFieldRelation();
        t.setId(target);
        when(d.getId()).thenReturn(id);
        when(d.isHierarchical()).thenReturn(hierarchical);
        when(d.isSimple()).thenReturn(simple);
        when(d.getSourceField()).thenReturn(s);
        when(d.getTargetField()).thenReturn(t);
        return d;
    }

    @Test
    void onlyHierarchicalSimpleDefinitionsAreListedAndTheSnapshotIsCached() {
        List<RelationDefinition> definitions = List.of(
                definition(1, true, true, 10, 11),
                definition(2, false, true, 12, 13),
                definition(3, true, false, 14, 15));
        when(repository.findAll()).thenReturn(definitions);

        assertThat(index.hierarchicalDefinitionIds()).containsExactly(1L);
        assertThat(index.sides()).containsKeys(10L, 11L, 12L, 13L, 14L, 15L);
        verify(repository, times(1)).findAll();

        index.evict();
        index.hierarchicalDefinitionIds();
        verify(repository, times(2)).findAll();
    }
}
