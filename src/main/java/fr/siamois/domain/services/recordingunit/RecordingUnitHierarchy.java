package fr.siamois.domain.services.recordingunit;

import fr.siamois.domain.models.relation.RelationEndKind;
import fr.siamois.domain.models.relation.RelationSide;
import fr.siamois.domain.services.relation.RelationFieldIndex;
import fr.siamois.domain.services.relation.RelationHierarchy;
import fr.siamois.domain.services.relation.RelationLinkService;
import fr.siamois.domain.services.relation.RelationLinkService.Addition;
import fr.siamois.domain.services.relation.RelationLinkService.Changes;
import fr.siamois.domain.services.relation.RelationLinkService.End;
import fr.siamois.infrastructure.database.repositories.relation.RelationTreeQueries;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * EXPERIMENT (lot 2, docs/mesures-hierarchie-relation.md): the hierarchy of the recording units ("fait partie de" /
 * "contient") on the simple hierarchical relation of {@code relation_link} whose source field is -320 (children, the
 * parent being the source) and target field -319. Reads go through {@link RelationTreeQueries}, writes through
 * {@link RelationLinkService#apply}, whose loop check replaces {@code HierarchyCycleGuard}. The old table
 * {@code recording_unit_hierarchy} is neither read nor written any more.
 */
@Component
public class RecordingUnitHierarchy extends RelationHierarchy {

    /** The system field "contient": its owner is the parent (source of the link). */
    public static final long CHILDREN_FIELD_ID = -320L;
    public static final long PARENTS_FIELD_ID = -319L;
    public static final RelationEndKind KIND = RelationEndKind.RECORDING_UNIT;

    private static final java.util.concurrent.atomic.AtomicReference<RecordingUnitHierarchy> INSTANCE =
            new java.util.concurrent.atomic.AtomicReference<>();

    public RecordingUnitHierarchy(RelationFieldIndex fieldIndex, RelationTreeQueries treeQueries, RelationLinkService linkService) {
        super(fieldIndex, treeQueries, linkService, KIND, CHILDREN_FIELD_ID,
                "The recording unit hierarchy is not defined (changelog 2026-12-04-1)",
                "Les unités d'enregistrement doivent appartenir au même projet");
    }

    @jakarta.annotation.PostConstruct
    void register() {
        INSTANCE.set(this);
    }

    /** Lets a test without Spring give the static specifications their definition. */
    public static void use(RecordingUnitHierarchy hierarchy) {
        INSTANCE.set(hierarchy);
    }

    /** For the static specifications on the system fields only (sorts, filters of the parents / children columns). */
    public static java.util.Collection<Long> systemDefinitionIdsOf() {
        return List.of(INSTANCE.get().definitionId());
    }

    /** For the static specifications: every hierarchical definition between units (the tree's). */
    public static java.util.Collection<Long> definitionIdsOf() {
        return INSTANCE.get().definitionIds();
    }

    public List<Object[]> countParents(Collection<Long> ids) {
        return treeQueries().countParents(List.of(definitionId()), KIND, ids);
    }

    public List<Object[]> countChildren(Collection<Long> ids) {
        return treeQueries().countChildren(List.of(definitionId()), KIND, ids);
    }

    public Set<Long> parentIdsOf(long childId) {
        Set<Long> out = new HashSet<>();
        for (Object[] e : systemParentEdges(List.of(childId))) out.add(((Number) e[1]).longValue());
        return out;
    }

    // ---- writes: one grouped apply per record and side ----

    public void addChild(long parentId, long childId) {
        writer().apply(new Changes(definitionId(), RelationSide.SOURCE, new End(KIND, parentId),
                List.of(new Addition(new End(KIND, childId), null, false)), List.of(), List.of()));
    }

    public void removeChild(long parentId, long childId) {
        long def = definitionId();
        Long linkId = treeQueries().linkIds(List.of(def), KIND, parentId, false).stream()
                .filter(row -> ((Number) row[1]).longValue() == childId).map(row -> ((Number) row[0]).longValue())
                .findFirst().orElseThrow(() -> new IllegalStateException("Aucune relation parent/enfant directe entre ces unités"));
        writer().apply(new Changes(def, RelationSide.SOURCE, new End(KIND, parentId), List.of(), List.of(), List.of(linkId)));
    }

}
