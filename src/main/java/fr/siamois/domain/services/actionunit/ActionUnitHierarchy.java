package fr.siamois.domain.services.actionunit;

import fr.siamois.domain.models.relation.RelationEndKind;
import fr.siamois.domain.models.relation.RelationSide;
import fr.siamois.domain.services.relation.HierarchyWriter;
import fr.siamois.domain.services.relation.RelationFieldIndex;
import fr.siamois.domain.services.relation.RelationLinkService;
import fr.siamois.infrastructure.database.repositories.relation.RelationTreeQueries;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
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
@RequiredArgsConstructor
public class ActionUnitHierarchy {

    /** The system field "contient": its owner is the parent (source of the link). */
    public static final long CHILDREN_FIELD_ID = -142L;
    public static final long PARENTS_FIELD_ID = -141L;
    public static final RelationEndKind KIND = RelationEndKind.ACTION_UNIT;

    private static final AtomicReference<ActionUnitHierarchy> INSTANCE = new AtomicReference<>();

    private final RelationFieldIndex fieldIndex;
    private final RelationTreeQueries treeQueries;
    private final RelationLinkService linkService;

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

    /** The system definition and every additional hierarchical field: the tree reads all of them, the source being the parent. */
    public Collection<Long> definitionIds() {
        Set<Long> ids = new HashSet<>(fieldIndex.hierarchicalDefinitionIds());
        ids.add(definitionId());
        return ids;
    }

    /** The system definition ("contient" / "fait partie de"): the one written. */
    public long definitionId() {
        RelationFieldIndex.Side side = fieldIndex.sides().get(CHILDREN_FIELD_ID);
        if (side == null) {
            throw new IllegalStateException("The projects hierarchy is not defined (changelog 2026-12-08-1)");
        }
        return side.definitionId();
    }

    /** {@code [childId, parentId]} over every hierarchical definition. */
    public List<Object[]> parentEdges(Collection<Long> childIds) {
        return treeQueries.parentEdges(definitionIds(), KIND, childIds);
    }

    /** {@code [parentId, childId]} over every hierarchical definition. */
    public List<Object[]> childEdges(Collection<Long> parentIds) {
        return treeQueries.childEdges(definitionIds(), KIND, parentIds);
    }

    /** {@code [projectId, number of parents]}, only for the projects that have some. */
    public List<Object[]> countParents(Collection<Long> ids) {
        return treeQueries.countParents(definitionIds(), KIND, ids);
    }

    /** {@code [projectId, number of children]}, only for the projects that have some. */
    public List<Object[]> countChildren(Collection<Long> ids) {
        return treeQueries.countChildren(definitionIds(), KIND, ids);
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

    /** The seeds and all their ancestors, each once, level by level (one indexed edge query per level). */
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

    /** The projects below the roots, at most {@code maxDepth} levels down, each once (the roots themselves left out). */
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

    public long countDescendants(long id) {
        return treeQueries.countDescendants(definitionIds(), KIND, id);
    }

    public long countDescendantsAmong(long id, Collection<Long> ids) {
        return treeQueries.countDescendantsAmong(definitionIds(), KIND, id, ids);
    }

    /** The direct parents of a project, over every hierarchical definition. */
    public Set<Long> parentIdsOf(long childId) {
        Set<Long> out = new HashSet<>();
        for (Object[] e : parentEdges(List.of(childId))) out.add(((Number) e[1]).longValue());
        return out;
    }

    /** The direct children of a project, over every hierarchical definition. */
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

    private HierarchyWriter writer() {
        return new HierarchyWriter(treeQueries, linkService, KIND, "Les projets doivent appartenir à la même institution");
    }
}
