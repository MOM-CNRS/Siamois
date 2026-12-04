package fr.siamois.domain.services.relation;

import fr.siamois.domain.models.relation.RelationEndKind;
import fr.siamois.domain.models.relation.RelationSide;
import fr.siamois.domain.services.relation.RelationLinkService.Addition;
import fr.siamois.domain.services.relation.RelationLinkService.Changes;
import fr.siamois.domain.services.relation.RelationLinkService.End;
import fr.siamois.infrastructure.database.repositories.relation.RelationTreeQueries;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A system relation between two kinds of record on {@code relation_link}, the parent being the source: a phase contains
 * recording units and finds, a container contains finds. The source field "contient" (owned by the parent) names the
 * simple hierarchical definition. Reads go through {@link RelationTreeQueries}, writes through
 * {@link RelationLinkService#apply} (permission checks included), where the two records must belong to one project.
 */
public class RelationBetween {

    private final RelationFieldIndex fieldIndex;
    private final RelationTreeQueries treeQueries;
    private final HierarchyWriter writer;
    private final RelationEndKind parentKind;
    private final RelationEndKind childKind;
    private final long childrenFieldId;
    private final String undefinedMessage;

    /** The two kinds of record of the relation, and the "contient" field (owned by the parent) that names it. */
    public record Ends(RelationEndKind parentKind, RelationEndKind childKind, long childrenFieldId) {
    }

    public RelationBetween(RelationFieldIndex fieldIndex, RelationTreeQueries treeQueries, RelationLinkService linkService,
                           Ends ends, String undefinedMessage, String crossProjectMessage) {
        this.fieldIndex = fieldIndex;
        this.treeQueries = treeQueries;
        this.parentKind = ends.parentKind();
        this.childKind = ends.childKind();
        this.childrenFieldId = ends.childrenFieldId();
        this.writer = new HierarchyWriter(treeQueries, linkService, parentKind, crossProjectMessage);
        this.undefinedMessage = undefinedMessage;
    }

    /** The definition of the relation. */
    public long definitionId() {
        RelationFieldIndex.Side side = fieldIndex.sides().get(childrenFieldId);
        if (side == null) {
            throw new IllegalStateException(undefinedMessage);
        }
        return side.definitionId();
    }

    /** The parents of each child: {@code childId -> parentIds}, only for the children that have some. */
    public Map<Long, Set<Long>> parentsOf(Collection<Long> childIds) {
        return group(treeQueries.pairs(definitionId(), parentKind, childKind, childIds, true));
    }

    /** The children of each parent: {@code parentId -> childIds}, only for the parents that have some. */
    public Map<Long, Set<Long>> childrenOf(Collection<Long> parentIds) {
        return group(treeQueries.pairs(definitionId(), parentKind, childKind, parentIds, false));
    }

    public Set<Long> parentIdsOf(long childId) {
        return parentsOf(List.of(childId)).getOrDefault(childId, Set.of());
    }

    public Set<Long> childIdsOf(long parentId) {
        return childrenOf(List.of(parentId)).getOrDefault(parentId, Set.of());
    }

    /** Makes the parents of the child exactly {@code parentIds}. */
    public void setParents(long childId, Set<Long> parentIds) {
        replace(childId, childKind, RelationSide.TARGET, parentKind, parentIds, true);
    }

    /** Makes the children of the parent exactly {@code childIds}. */
    public void setChildren(long parentId, Set<Long> childIds) {
        replace(parentId, parentKind, RelationSide.SOURCE, childKind, childIds, false);
    }

    /**
     * Makes the parents of the child exactly {@code parentIds} without the permission and rule checks: the import
     * writes what its file says, as it wrote the former join table.
     */
    public void setParentsUnchecked(long childId, Set<Long> parentIds, long institutionId, Long projectId) {
        treeQueries.replaceParentsUnchecked(definitionId(), parentKind, childKind, childId, parentIds, institutionId, projectId);
    }

    /**
     * Makes the children of the parent exactly {@code childIds} without the permission and rule checks: what a
     * kind of record that holds no project of its own (a place) is given by the records that use it.
     */
    public void setChildrenUnchecked(long parentId, Set<Long> childIds, long institutionId, Long projectId) {
        treeQueries.replaceChildrenUnchecked(definitionId(), parentKind, childKind, parentId, childIds, institutionId, projectId);
    }

    private void replace(long ownerId, RelationEndKind ownerKind, RelationSide ownerSide, RelationEndKind otherKind,
                         Set<Long> wanted, boolean ownerIsTarget) {
        long definitionId = definitionId();
        Set<Long> present = new HashSet<>();
        List<Long> remove = new ArrayList<>();
        for (Object[] row : treeQueries.pairLinkIds(definitionId, parentKind, childKind, ownerId, ownerIsTarget)) {
            long other = ((Number) row[1]).longValue();
            present.add(other);
            if (!wanted.contains(other)) remove.add(((Number) row[0]).longValue());
        }
        List<Addition> add = wanted.stream().filter(id -> !present.contains(id))
                .map(id -> new Addition(new End(otherKind, id), null, false)).toList();
        if (add.isEmpty() && remove.isEmpty()) return;
        writer.apply(new Changes(definitionId, ownerSide, new End(ownerKind, ownerId), add, List.of(), remove));
    }

    private static Map<Long, Set<Long>> group(List<Object[]> rows) {
        Map<Long, Set<Long>> out = new HashMap<>();
        for (Object[] row : rows) {
            out.computeIfAbsent(((Number) row[0]).longValue(), k -> new HashSet<>()).add(((Number) row[1]).longValue());
        }
        return out;
    }
}
