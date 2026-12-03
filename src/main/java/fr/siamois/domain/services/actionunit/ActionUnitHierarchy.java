package fr.siamois.domain.services.actionunit;

import fr.siamois.domain.models.relation.RelationEndKind;
import fr.siamois.domain.services.relation.RelationFieldIndex;
import fr.siamois.domain.services.relation.RelationHierarchy;
import fr.siamois.domain.services.relation.RelationLinkService;
import fr.siamois.infrastructure.database.repositories.relation.RelationTreeQueries;
import jakarta.annotation.PostConstruct;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.concurrent.atomic.AtomicReference;

/**
 * The hierarchy of the projects on the simple hierarchical relation of {@code relation_link} whose source field is -142
 * (children, the parent being the source) and target field -141, like the places', the units' and the finds' ones.
 * A project is its own project: a link between two of them has none and obeys the rules of its institution, else the
 * platform default, which accepts links between projects (docs/modele-relations.md, §3.5). Reads go through
 * {@link RelationTreeQueries}, writes through {@link RelationLinkService#apply} (loop check included). The old table
 * {@code action_hierarchy} and its {@code has_childrens} flag are gone.
 */
@Component
public class ActionUnitHierarchy extends RelationHierarchy {

    /** The system field "contient": its owner is the parent (source of the link). */
    public static final long CHILDREN_FIELD_ID = -142L;
    public static final long PARENTS_FIELD_ID = -141L;
    public static final RelationEndKind KIND = RelationEndKind.ACTION_UNIT;

    private static final AtomicReference<ActionUnitHierarchy> INSTANCE = new AtomicReference<>();

    public ActionUnitHierarchy(RelationFieldIndex fieldIndex, RelationTreeQueries treeQueries, RelationLinkService linkService) {
        super(fieldIndex, treeQueries, linkService, KIND, CHILDREN_FIELD_ID,
                "The projects hierarchy is not defined (changelog 2026-12-08-1)",
                "Les projets doivent appartenir à la même institution");
    }

    @PostConstruct
    void register() {
        INSTANCE.set(this);
    }

    /** Lets a test without Spring give the static specifications their definition. */
    public static void use(ActionUnitHierarchy hierarchy) {
        INSTANCE.set(hierarchy);
    }

    /** For the static specifications: every hierarchical definition between projects (the tree's). */
    public static Collection<Long> definitionIdsOf() {
        return INSTANCE.get().definitionIds();
    }

}
