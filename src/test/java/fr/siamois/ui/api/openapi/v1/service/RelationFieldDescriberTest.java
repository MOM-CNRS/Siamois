package fr.siamois.ui.api.openapi.v1.service;

import fr.siamois.domain.models.form.customfield.CustomField;
import fr.siamois.domain.models.form.customfield.CustomFieldRelation;
import fr.siamois.domain.models.relation.RelationDefinition;
import fr.siamois.domain.models.relation.RelationEndKind;
import fr.siamois.domain.models.relation.RelationKind;
import fr.siamois.domain.models.relation.RelationSide;
import fr.siamois.domain.services.relation.RelationRuleResolver;
import fr.siamois.domain.services.relation.RelationRuleSet;
import fr.siamois.domain.services.relation.RelationRuleSet.AcceptedKind;
import fr.siamois.infrastructure.database.repositories.relation.RelationDefinitionRepository;
import fr.siamois.ui.api.openapi.v1.resource.form.FieldResource;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class RelationFieldDescriberTest {

    private final RelationDefinitionRepository definitions = mock(RelationDefinitionRepository.class);
    private final RelationRuleResolver rules = mock(RelationRuleResolver.class);
    private final RelationFieldDescriber describer = new RelationFieldDescriber(definitions, rules);

    private static CustomField field(long id) {
        CustomFieldRelation f = new CustomFieldRelation();
        f.setId(id);
        return f;
    }

    private static RelationDefinition definition(boolean symmetric, boolean hierarchical, RelationKind kind) {
        RelationDefinition d = new RelationDefinition();
        d.setId(5L);
        d.setSourceField(field(10));
        d.setTargetField(symmetric ? null : field(11));
        d.setSymmetric(symmetric);
        d.setHierarchical(hierarchical);
        d.setKind(kind);
        return d;
    }

    private static RelationRuleSet rules(RelationDefinition d, boolean sourceUnique, boolean targetUnique,
                                         List<AcceptedKind> kinds) {
        return new RelationRuleSet(d, null, false, sourceUnique, targetUnique, kinds, Map.of(), List.of());
    }

    @Test
    void aSourceSideField_listsTheTargetKinds_andIsLimitedBySourceUnique() {
        RelationDefinition d = definition(false, true, RelationKind.SIMPLE);
        when(definitions.findByField(10L)).thenReturn(Optional.of(d));
        when(rules.rulesFor(d, 3L)).thenReturn(rules(d, true, false, List.of(
                new AcceptedKind(RelationSide.SOURCE, RelationEndKind.CONTAINER, null),
                new AcceptedKind(RelationSide.TARGET, RelationEndKind.SPECIMEN, null),
                new AcceptedKind(RelationSide.TARGET, RelationEndKind.SPATIAL_UNIT, null))));

        FieldResource.Relation r = describer.describe(field(10), 3L).orElseThrow();

        assertThat(r.targetTypes()).containsExactly("finds", "places");
        assertThat(r.cardinality()).isEqualTo(new FieldResource.Cardinality(0, 1));
        assertThat(r.hierarchical()).isTrue();
        assertThat(r.qualified()).isFalse();
        assertThat(r.mirrorField()).isEqualTo("11");
    }

    @Test
    void aTargetSideField_readsTheSourceKinds_andIsLimitedByTargetUnique() {
        RelationDefinition d = definition(false, false, RelationKind.COMPLEX);
        when(definitions.findByField(11L)).thenReturn(Optional.of(d));
        when(rules.rulesFor(d, 3L)).thenReturn(rules(d, false, false, List.of(
                new AcceptedKind(RelationSide.SOURCE, RelationEndKind.RECORDING_UNIT, null),
                new AcceptedKind(RelationSide.TARGET, RelationEndKind.PHASE, null))));

        FieldResource.Relation r = describer.describe(field(11), 3L).orElseThrow();

        assertThat(r.targetTypes()).containsExactly("recording-units");
        assertThat(r.cardinality()).isEqualTo(new FieldResource.Cardinality(0, null));
        assertThat(r.qualified()).isTrue();
        assertThat(r.mirrorField()).isEqualTo("10");
    }

    @Test
    void aSymmetricRelation_hasNoMirror_andEitherUniquenessLimitsIt() {
        RelationDefinition d = definition(true, false, RelationKind.SIMPLE);
        when(definitions.findByField(10L)).thenReturn(Optional.of(d));
        when(rules.rulesFor(d, 3L)).thenReturn(rules(d, false, true,
                List.of(new AcceptedKind(RelationSide.SOURCE, RelationEndKind.DOCUMENT, null))));

        FieldResource.Relation r = describer.describe(field(10), 3L).orElseThrow();

        assertThat(r.mirrorField()).isNull();
        assertThat(r.cardinality().max()).isEqualTo(1);
        assertThat(r.targetTypes()).containsExactly("documents");
    }

    @Test
    void resolve_keepsWhatTheEntryAlreadySaysOfTheField() {
        RelationDefinition d = definition(false, false, RelationKind.COMPLEX);
        when(definitions.findByField(10L)).thenReturn(Optional.of(d));
        when(rules.rulesFor(d, 3L)).thenReturn(RelationRuleSet.none(d));
        FieldResource entry = new FieldResource("10", "fields", "Antérieur", "RELATION", null, true, "anteriorRelationships",
                null, null, null, null)
                .withRelation(new FieldResource.Relation(List.of("recording-units"), true, false));

        FieldResource.Relation r = describer.resolve(entry, field(10), 3L).relation();

        assertThat(r.configurable()).isFalse();
        assertThat(r.targetTypes()).containsExactly("recording-units");
        assertThat(r.cardinality()).isEqualTo(new FieldResource.Cardinality(0, null));
    }

    @Test
    void resolve_dressesAFieldThatLinksOneTableInItsIcon() {
        RelationDefinition d = definition(false, false, RelationKind.SIMPLE);
        when(definitions.findByField(10L)).thenReturn(Optional.of(d));
        when(rules.rulesFor(d, 3L)).thenReturn(rules(d, false, false,
                List.of(new AcceptedKind(RelationSide.TARGET, RelationEndKind.SPECIMEN, null))));
        FieldResource entry = new FieldResource("10", "fields", "x", "RELATION", null, false, null, null, null,
                "bi bi-diagram-2", null);

        assertThat(describer.resolve(entry, field(10), 3L).icon()).isEqualTo("bi bi-diamond");
    }

    @Test
    void resolve_keepsTheGenericIconWhenSeveralTablesAreLinked() {
        RelationDefinition d = definition(false, false, RelationKind.SIMPLE);
        when(definitions.findByField(10L)).thenReturn(Optional.of(d));
        when(rules.rulesFor(d, 3L)).thenReturn(rules(d, false, false, List.of(
                new AcceptedKind(RelationSide.TARGET, RelationEndKind.SPECIMEN, null),
                new AcceptedKind(RelationSide.TARGET, RelationEndKind.PHASE, null))));
        FieldResource entry = new FieldResource("10", "fields", "x", "RELATION", null, false, null, null, null,
                "bi bi-diagram-2", null);

        assertThat(describer.resolve(entry, field(10), 3L).icon()).isEqualTo("bi bi-diagram-2");
    }

    @Test
    void aFieldOfNoRelationIsLeftAlone() {
        when(definitions.findByField(10L)).thenReturn(Optional.empty());
        FieldResource entry = new FieldResource("10", "fields", "x", "RELATION", null, true, null, null, null, null, null);

        assertThat(describer.resolve(entry, field(10), 3L)).isSameAs(entry);
    }
}
