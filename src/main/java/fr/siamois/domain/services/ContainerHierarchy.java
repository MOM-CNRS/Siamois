package fr.siamois.domain.services;

import fr.siamois.domain.models.relation.RelationEndKind;
import fr.siamois.domain.services.relation.RelationFieldIndex;
import fr.siamois.domain.services.relation.RelationHierarchy;
import fr.siamois.domain.services.relation.RelationLinkService;
import fr.siamois.infrastructure.database.repositories.relation.RelationTreeQueries;
import jakarta.annotation.PostConstruct;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

/**
 * The hierarchy of the containers on the simple hierarchical relation of {@code relation_link} whose source field is
 * -611 (children, the parent being the source) and target field -610, like the finds' and the units' ones. A container
 * has at most one parent and both belong to one project. Reads go through {@link RelationTreeQueries}, writes through
 * {@link RelationLinkService#apply} (loop check included). The former column {@code container.fk_parent_id} is gone.
 */
@Component
public class ContainerHierarchy extends RelationHierarchy {

    /** The system field "contient": its owner is the parent (source of the link). */
    public static final long CHILDREN_FIELD_ID = -611L;
    public static final long PARENTS_FIELD_ID = -610L;
    public static final RelationEndKind KIND = RelationEndKind.CONTAINER;

    private static final AtomicReference<ContainerHierarchy> INSTANCE = new AtomicReference<>();

    public ContainerHierarchy(RelationFieldIndex fieldIndex, RelationTreeQueries treeQueries, RelationLinkService linkService) {
        super(fieldIndex, treeQueries, linkService, KIND, CHILDREN_FIELD_ID,
                "The containers hierarchy is not defined (changelog 2026-12-09-1)",
                "Les contenants doivent appartenir au même projet");
    }

    @PostConstruct
    void register() {
        INSTANCE.set(this);
    }

    /** Lets a test without Spring give the static specifications their definition. */
    public static void use(ContainerHierarchy hierarchy) {
        INSTANCE.set(hierarchy);
    }

    /** For the static specifications: every hierarchical definition between containers (the tree's). */
    public static Collection<Long> definitionIdsOf() {
        return INSTANCE.get().definitionIds();
    }

    /** The direct parents of a container on the system field. */
    @Override
    public Set<Long> parentIdsOf(long childId) {
        Set<Long> out = new HashSet<>();
        for (Object[] e : systemParentEdges(List.of(childId))) out.add(((Number) e[1]).longValue());
        return out;
    }

    /** Makes {@code parentId} the only parent of the container, or none when it is null. */
    public void setParent(long childId, Long parentId) {
        setParents(childId, parentId == null ? Set.of() : Set.of(parentId));
    }
}
