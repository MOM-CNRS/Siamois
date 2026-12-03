package fr.siamois.domain.services.recordingunit;

import fr.siamois.domain.models.UserInfo;
import fr.siamois.domain.models.exceptions.HierarchyCycleException;
import fr.siamois.domain.models.relation.RelationEndKind;
import fr.siamois.domain.models.relation.RelationSide;
import fr.siamois.domain.services.relation.RelationFieldIndex;
import fr.siamois.domain.services.relation.RelationLinkException;
import fr.siamois.domain.services.relation.RelationLinkService;
import fr.siamois.domain.services.relation.RelationLinkService.Addition;
import fr.siamois.domain.services.relation.RelationLinkService.Changes;
import fr.siamois.domain.services.relation.RelationLinkService.End;
import fr.siamois.infrastructure.database.repositories.relation.RelationTreeQueries;
import fr.siamois.utils.context.ExecutionContextHolder;
import lombok.RequiredArgsConstructor;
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
@RequiredArgsConstructor
public class RecordingUnitHierarchy {

    /** The system field "contient": its owner is the parent (source of the link). */
    public static final long CHILDREN_FIELD_ID = -320L;
    public static final long PARENTS_FIELD_ID = -319L;
    public static final RelationEndKind KIND = RelationEndKind.RECORDING_UNIT;

    private static final java.util.concurrent.atomic.AtomicReference<RecordingUnitHierarchy> INSTANCE =
            new java.util.concurrent.atomic.AtomicReference<>();

    private final RelationFieldIndex fieldIndex;
    private final RelationTreeQueries treeQueries;
    private final RelationLinkService linkService;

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

    /** The system definition and every additional hierarchical field: the tree reads all of them, the source being the parent. */
    public java.util.Collection<Long> definitionIds() {
        java.util.Set<Long> ids = new java.util.HashSet<>(fieldIndex.hierarchicalDefinitionIds());
        ids.add(definitionId());
        return ids;
    }

    /** The system definition ("contient" / "fait partie de"): the one written, copied and shown in the system fields. */
    public long definitionId() {
        RelationFieldIndex.Side side = fieldIndex.sides().get(CHILDREN_FIELD_ID);
        if (side == null) {
            throw new IllegalStateException("The recording unit hierarchy is not defined (changelog 2026-12-04-1)");
        }
        return side.definitionId();
    }

    /** {@code [childId, parentId]} over every hierarchical definition: what the tree shows. */
    public List<Object[]> parentEdges(Collection<Long> childIds) {
        return treeQueries.parentEdges(definitionIds(), KIND, childIds);
    }

    /** {@code [parentId, childId]} over every hierarchical definition: what the tree shows. */
    public List<Object[]> childEdges(Collection<Long> parentIds) {
        return treeQueries.childEdges(definitionIds(), KIND, parentIds);
    }

    /** The system field's parents only ({@code [childId, parentId]}): the "parents" column of a unit. */
    public List<Object[]> systemParentEdges(Collection<Long> childIds) {
        return treeQueries.parentEdges(List.of(definitionId()), KIND, childIds);
    }

    /** The system field's children only ({@code [parentId, childId]}). */
    public List<Object[]> systemChildEdges(Collection<Long> parentIds) {
        return treeQueries.childEdges(List.of(definitionId()), KIND, parentIds);
    }

    public List<Object[]> countParents(Collection<Long> ids) {
        return treeQueries.countParents(List.of(definitionId()), KIND, ids);
    }

    public List<Object[]> countChildren(Collection<Long> ids) {
        return treeQueries.countChildren(List.of(definitionId()), KIND, ids);
    }

    /**
     * The seeds and all their ancestors, each once, level by level: one indexed edge query per level (a handful), where
     * the one-shot recursive query makes the planner read the whole of relation_link at each level (450 ms against 3 ms
     * on 300 000 units, docs/mesures-hierarchie-relation.md).
     */
    public List<Long> ancestorClosure(Collection<Long> seeds) {
        Set<Long> closure = new java.util.LinkedHashSet<>(seeds);
        Set<Long> frontier = new HashSet<>(seeds);
        while (!frontier.isEmpty()) {
            Set<Long> parents = new HashSet<>();
            for (Object[] edge : parentEdges(frontier)) parents.add(((Number) edge[1]).longValue());
            parents.removeAll(closure);
            closure.addAll(parents);
            frontier = parents;
        }
        return List.copyOf(closure);
    }

    public long countDescendants(long id) {
        return treeQueries.countDescendants(definitionIds(), KIND, id);
    }

    public long countDescendantsAmong(long id, Collection<Long> ids) {
        return treeQueries.countDescendantsAmong(definitionIds(), KIND, id, ids);
    }

    public Set<Long> parentIdsOf(long childId) {
        Set<Long> out = new HashSet<>();
        for (Object[] e : systemParentEdges(List.of(childId))) out.add(((Number) e[1]).longValue());
        return out;
    }

    // ---- writes: one grouped apply per record and side ----

    /** Makes the parents of {@code childId} exactly {@code parentIds}. */
    public void setParents(long childId, Set<Long> parentIds) {
        replace(childId, RelationSide.TARGET, parentIds, true);
    }

    /** Makes the children of {@code parentId} exactly {@code childIds}. */
    public void setChildren(long parentId, Set<Long> childIds) {
        replace(parentId, RelationSide.SOURCE, childIds, false);
    }

    public void addChild(long parentId, long childId) {
        apply(new Changes(definitionId(), RelationSide.SOURCE, new End(KIND, parentId),
                List.of(new Addition(new End(KIND, childId), null, false)), List.of(), List.of()));
    }

    public void removeChild(long parentId, long childId) {
        long def = definitionId();
        Long linkId = treeQueries.linkIds(List.of(def), KIND, parentId, false).stream()
                .filter(row -> ((Number) row[1]).longValue() == childId).map(row -> ((Number) row[0]).longValue())
                .findFirst().orElseThrow(() -> new IllegalStateException("Aucune relation parent/enfant directe entre ces unités"));
        apply(new Changes(def, RelationSide.SOURCE, new End(KIND, parentId), List.of(), List.of(), List.of(linkId)));
    }

    private void replace(long ownerId, RelationSide ownerSide, Set<Long> wanted, boolean ownerIsTarget) {
        long def = definitionId();
        List<Object[]> current = treeQueries.linkIds(List.of(def), KIND, ownerId, ownerIsTarget);
        Set<Long> present = new HashSet<>();
        List<Long> remove = new java.util.ArrayList<>();
        for (Object[] row : current) {
            long other = ((Number) row[1]).longValue();
            present.add(other);
            if (!wanted.contains(other)) remove.add(((Number) row[0]).longValue());
        }
        List<Addition> add = wanted.stream().filter(id -> !present.contains(id))
                .map(id -> new Addition(new End(KIND, id), null, false)).toList();
        if (add.isEmpty() && remove.isEmpty()) return;
        apply(new Changes(def, ownerSide, new End(KIND, ownerId), add, List.of(), remove));
    }

    private void apply(Changes changes) {
        UserInfo info = ExecutionContextHolder.get();
        if (info == null) throw new IllegalStateException("No user in context: the hierarchy is written through apply, with its permission checks");
        try {
            linkService.apply(changes, info.getUser(), null);
        } catch (RelationLinkException e) {
            if (e.getReason() == RelationLinkException.Reason.RULE_VIOLATION) throw new HierarchyCycleException(e.getMessage());
            if (e.getReason() == RelationLinkException.Reason.SELF_LINK) throw new IllegalArgumentException(e.getMessage(), e);
            if (e.getReason() == RelationLinkException.Reason.CROSS_PROJECT) throw new IllegalArgumentException("Les unités d'enregistrement doivent appartenir au même projet", e);
            if (e.getReason() == RelationLinkException.Reason.DUPLICATE) throw new IllegalStateException("Cette relation parent/enfant existe déjà", e);
            throw e;
        }
    }
}
