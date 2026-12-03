package fr.siamois.domain.services.relation;

import fr.siamois.domain.models.relation.RelationEndKind;
import fr.siamois.domain.models.relation.RelationSide;
import fr.siamois.infrastructure.database.repositories.relation.RelationTreeQueries;

import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * What the hierarchies of the record kinds (units, finds, places, projects) share: a system field "contient" (the
 * parent being the source of the link) that names the simple hierarchical relation of {@code relation_link}, the
 * reads of the tree over every hierarchical definition of the kind, and the writes of the system definition through
 * {@link RelationLinkService#apply} (permission and loop checks included). A kind adds its own fields and queries.
 */
public abstract class RelationHierarchy {

    private final RelationFieldIndex fieldIndex;
    private final RelationTreeQueries treeQueries;
    private final RelationLinkService linkService;
    private final RelationEndKind kind;
    private final long childrenFieldId;
    private final String undefinedMessage;
    private final String crossProjectMessage;

    protected RelationHierarchy(RelationFieldIndex fieldIndex, RelationTreeQueries treeQueries,
                                RelationLinkService linkService, RelationEndKind kind, long childrenFieldId,
                                String undefinedMessage, String crossProjectMessage) {
        this.fieldIndex = fieldIndex;
        this.treeQueries = treeQueries;
        this.linkService = linkService;
        this.kind = kind;
        this.childrenFieldId = childrenFieldId;
        this.undefinedMessage = undefinedMessage;
        this.crossProjectMessage = crossProjectMessage;
    }

    /** The system definition and every additional hierarchical field: the tree reads all of them, the source being the parent. */
    public Collection<Long> definitionIds() {
        Set<Long> ids = new HashSet<>(fieldIndex.hierarchicalDefinitionIds());
        ids.add(definitionId());
        return ids;
    }

    /** The system definition ("contient" / "fait partie de"): the one written. */
    public long definitionId() {
        RelationFieldIndex.Side side = fieldIndex.sides().get(childrenFieldId);
        if (side == null) {
            throw new IllegalStateException(undefinedMessage);
        }
        return side.definitionId();
    }

    /** {@code [childId, parentId]} over every hierarchical definition: what the tree shows. */
    public List<Object[]> parentEdges(Collection<Long> childIds) {
        return treeQueries.parentEdges(definitionIds(), kind, childIds);
    }

    /** {@code [parentId, childId]} over every hierarchical definition: what the tree shows. */
    public List<Object[]> childEdges(Collection<Long> parentIds) {
        return treeQueries.childEdges(definitionIds(), kind, parentIds);
    }

    /** {@code [childId, parentId]} of the system field only: the "parents" column. */
    public List<Object[]> systemParentEdges(Collection<Long> childIds) {
        return treeQueries.parentEdges(List.of(definitionId()), kind, childIds);
    }

    /** {@code [parentId, childId]} of the system field only. */
    public List<Object[]> systemChildEdges(Collection<Long> parentIds) {
        return treeQueries.childEdges(List.of(definitionId()), kind, parentIds);
    }

    /**
     * The seeds and all their ancestors, each once, level by level: one indexed edge query per level (a handful), where
     * the one-shot recursive query makes the planner read the whole of relation_link at each level (450 ms against 3 ms
     * on 300 000 units, docs/mesures-hierarchie-relation.md).
     */
    public List<Long> ancestorClosure(Collection<Long> seeds) {
        Set<Long> closure = new LinkedHashSet<>(seeds);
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
        return treeQueries.countDescendants(definitionIds(), kind, id);
    }

    public long countDescendantsAmong(long id, Collection<Long> ids) {
        return treeQueries.countDescendantsAmong(definitionIds(), kind, id, ids);
    }

    /** {@code [ownerId, number of parents]}, only for the records that have some. */
    public List<Object[]> countParents(Collection<Long> ids) {
        return treeQueries().countParents(definitionIds(), kind(), ids);
    }

    /** {@code [ownerId, number of children]}, only for the records that have some. */
    public List<Object[]> countChildren(Collection<Long> ids) {
        return treeQueries().countChildren(definitionIds(), kind(), ids);
    }

    public boolean hasParent(long id) {
        return !countParents(List.of(id)).isEmpty();
    }

    public boolean hasChild(long id) {
        return !countChildren(List.of(id)).isEmpty();
    }

    /** The ids among {@code parentIds} that have a child, only among {@code among} when it is not null. */
    public Set<Long> parentsHavingChildren(Collection<Long> parentIds, Collection<Long> among) {
        Set<Long> out = new HashSet<>();
        for (Object[] edge : childEdges(parentIds)) {
            if (among == null || among.contains(((Number) edge[1]).longValue())) out.add(((Number) edge[0]).longValue());
        }
        return out;
    }

    /** The records below the roots, at most {@code maxDepth} levels down, each once (the roots themselves left out). */
    public Set<Long> descendantsUpToDepth(Collection<Long> rootIds, int maxDepth) {
        Set<Long> seen = new LinkedHashSet<>();
        Set<Long> frontier = new HashSet<>(rootIds);
        for (int depth = 0; depth < maxDepth && !frontier.isEmpty(); depth++) {
            Set<Long> next = new HashSet<>();
            for (Object[] edge : childEdges(frontier)) {
                long child = ((Number) edge[1]).longValue();
                if (!rootIds.contains(child) && seen.add(child)) next.add(child);
            }
            frontier = next;
        }
        return seen;
    }

    /** The direct parents of a record, over every hierarchical definition. */
    public Set<Long> parentIdsOf(long childId) {
        Set<Long> out = new HashSet<>();
        for (Object[] e : parentEdges(List.of(childId))) out.add(((Number) e[1]).longValue());
        return out;
    }

    /** The direct children of a record, over every hierarchical definition. */
    public Set<Long> childIdsOf(long parentId) {
        Set<Long> out = new HashSet<>();
        for (Object[] e : childEdges(List.of(parentId))) out.add(((Number) e[1]).longValue());
        return out;
    }

    /** Makes the parents of {@code childId} exactly {@code parentIds} on the system field. */
    public void setParents(long childId, Set<Long> parentIds) {
        writer().replace(definitionId(), childId, RelationSide.TARGET, parentIds, true);
    }

    /** Makes the children of {@code parentId} exactly {@code childIds} on the system field. */
    public void setChildren(long parentId, Set<Long> childIds) {
        writer().replace(definitionId(), parentId, RelationSide.SOURCE, childIds, false);
    }

    protected RelationFieldIndex fieldIndex() {
        return fieldIndex;
    }

    protected RelationTreeQueries treeQueries() {
        return treeQueries;
    }

    protected RelationEndKind kind() {
        return kind;
    }

    protected HierarchyWriter writer() {
        return new HierarchyWriter(treeQueries, linkService, kind, crossProjectMessage);
    }
}
