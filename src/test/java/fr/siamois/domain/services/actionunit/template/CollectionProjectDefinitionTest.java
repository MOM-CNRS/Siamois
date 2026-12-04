package fr.siamois.domain.services.actionunit.template;

import fr.siamois.domain.models.relation.RelationEndKind;
import fr.siamois.domain.models.settings.tableconfig.ConfigurableTable;
import fr.siamois.domain.services.actionunit.DefaultProjectDefinition;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CollectionProjectDefinitionTest {

    private final CollectionProjectDefinition definition = new CollectionProjectDefinition();

    @Test
    void readsTheComplementaryThesaurusWithoutImportingIt() {
        assertEquals("https://thesaurus.mom.fr/?idt=th349", definition.thesaurusUrl());
        assertTrue(definition.extraFields().size() > 100);
        assertTrue(definition.extraFields().stream().allMatch(field -> field.concept() != null && field.reference().startsWith("mn")));
    }

    @Test
    void linkFieldsAreRelationsToTheirTarget() {
        CollectionProjectDefinition.RelationField loanPlace = definition.relationFields().stream()
                .filter(field -> "mn0325".equals(field.reference())).findFirst().orElseThrow();
        assertEquals(ConfigurableTable.STUDY, loanPlace.table());
        assertEquals(java.util.List.of(RelationEndKind.SPATIAL_UNIT), loanPlace.targets());
    }

    @Test
    void theFieldsTheDefaultProjectAlreadyCarriesAreNotRepeated() {
        assertTrue(definition.extraFields().stream().noneMatch(field -> field.reference().equals("mn0290")));
    }

    @Test
    void theDefaultProjectHasTheMovementTypeWithItsFieldsAndRelations() {
        DefaultProjectDefinition.Type movement = new DefaultProjectDefinition().tables().stream()
                .filter(table -> table.table() == ConfigurableTable.STUDY).flatMap(table -> table.types().stream())
                .filter(type -> "Mouvement".equals(type.label())).findFirst().orElseThrow();
        assertEquals("4291374", movement.concept());
        assertEquals(3, movement.fields().size());
        assertEquals(4, movement.relations().size());
    }
}
