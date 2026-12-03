package fr.siamois.domain.services.specimen;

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
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashSet;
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
@RequiredArgsConstructor
public class SpecimenHierarchy {

    /** The system field "contient": its owner is the parent (source of the link). */
    public static final long CHILDREN_FIELD_ID = -403L;
    public static final long PARENTS_FIELD_ID = -402L;
    public static final RelationEndKind KIND = RelationEndKind.SPECIMEN;

    private static final AtomicReference<SpecimenHierarchy> INSTANCE = new AtomicReference<>();

    private final RelationFieldIndex fieldIndex;
    private final RelationTreeQueries treeQueries;
    private final RelationLinkService linkService;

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

    /** The system definition and every additional hierarchical field: the tree reads all of them, the source being the parent. */
    public Collection<Long> definitionIds() {
        Set<Long> ids = new HashSet<>(fieldIndex.hierarchicalDefinitionIds());
        ids.add(definitionId());
        return ids;
    }

    /** The system definition ("contient" / "fait partie de"): the one written, copied and shown in the system fields. */
    public long definitionId() {
        RelationFieldIndex.Side side = fieldIndex.sides().get(CHILDREN_FIELD_ID);
        if (side == null) {
            throw new IllegalStateException("The finds hierarchy is not defined (changelog 2026-12-05-1)");
        }
        return side.definitionId();
    }

    /** {@code [childId, parentId]} of the system field only: the "parents" column of a find. */
    public List<Object[]> systemParentEdges(Collection<Long> childIds) {
        return treeQueries.parentEdges(List.of(definitionId()), KIND, childIds);
    }

    /** {@code [parentId, childId]} of the system field only. */
    public List<Object[]> systemChildEdges(Collection<Long> parentIds) {
        return treeQueries.childEdges(List.of(definitionId()), KIND, parentIds);
    }

    /** {@code [childId, parentId]} over every hierarchical definition: what the tree shows. */
    public List<Object[]> parentEdges(Collection<Long> childIds) {
        return treeQueries.parentEdges(definitionIds(), KIND, childIds);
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

    public Set<Long> parentIdsOf(long childId) {
        Set<Long> out = new HashSet<>();
        for (Object[] e : systemParentEdges(List.of(childId))) out.add(((Number) e[1]).longValue());
        return out;
    }

    /** Makes the parents of {@code childId} exactly {@code parentIds}. */
    public void setParents(long childId, Set<Long> parentIds) {
        replace(childId, RelationSide.TARGET, parentIds, true);
    }

    /** Makes the children of {@code parentId} exactly {@code childIds}. */
    public void setChildren(long parentId, Set<Long> childIds) {
        replace(parentId, RelationSide.SOURCE, childIds, false);
    }

    private void replace(long ownerId, RelationSide ownerSide, Set<Long> wanted, boolean ownerIsTarget) {
        long def = definitionId();
        List<Object[]> current = treeQueries.linkIds(List.of(def), KIND, ownerId, ownerIsTarget);
        Set<Long> present = new HashSet<>();
        List<Long> remove = new ArrayList<>();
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
            if (e.getReason() == RelationLinkException.Reason.CROSS_PROJECT) throw new IllegalArgumentException("Les mobiliers doivent appartenir au même projet", e);
            if (e.getReason() == RelationLinkException.Reason.DUPLICATE) throw new IllegalStateException("Cette relation parent/enfant existe déjà", e);
            throw e;
        }
    }
}
