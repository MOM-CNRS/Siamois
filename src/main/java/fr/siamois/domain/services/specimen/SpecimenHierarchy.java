package fr.siamois.domain.services.specimen;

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
 * The hierarchy of the finds ("fait partie de" / "contient") on the simple hierarchical relation of
 * {@code relation_link} whose source field is -403 (children, the parent being the source) and target field -402, like
 * the recording units' one (lot 2, {@code RecordingUnitHierarchy}). Reads go through {@link RelationTreeQueries}, writes
 * through {@link RelationLinkService#apply}, whose loop check replaces {@code HierarchyCycleGuard} for the finds. The old
 * table {@code specimen_hierarchy} is neither read nor written any more.
 */
@Component
public class SpecimenHierarchy extends RelationHierarchy {

    /** The system field "contient": its owner is the parent (source of the link). */
    public static final long CHILDREN_FIELD_ID = -403L;
    public static final long PARENTS_FIELD_ID = -402L;
    public static final RelationEndKind KIND = RelationEndKind.SPECIMEN;

    private static final AtomicReference<SpecimenHierarchy> INSTANCE = new AtomicReference<>();

    public SpecimenHierarchy(RelationFieldIndex fieldIndex, RelationTreeQueries treeQueries, RelationLinkService linkService) {
        super(fieldIndex, treeQueries, linkService, KIND, CHILDREN_FIELD_ID,
                "The finds hierarchy is not defined (changelog 2026-12-05-1)",
                "Les mobiliers doivent appartenir au même projet");
    }

    @PostConstruct
    void register() {
        INSTANCE.set(this);
    }

    /** Lets a test without Spring give the static specifications their definition. */
    public static void use(SpecimenHierarchy hierarchy) {
        INSTANCE.set(hierarchy);
    }

    /** For the static specifications: every hierarchical definition between finds (the tree's). */
    public static Collection<Long> definitionIdsOf() {
        return INSTANCE.get().definitionIds();
    }

    public Set<Long> parentIdsOf(long childId) {
        Set<Long> out = new HashSet<>();
        for (Object[] e : systemParentEdges(List.of(childId))) out.add(((Number) e[1]).longValue());
        return out;
    }

}
