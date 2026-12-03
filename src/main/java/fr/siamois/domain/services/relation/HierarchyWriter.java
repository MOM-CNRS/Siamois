package fr.siamois.domain.services.relation;

import fr.siamois.domain.models.UserInfo;
import fr.siamois.domain.models.exceptions.HierarchyCycleException;
import fr.siamois.domain.models.relation.RelationEndKind;
import fr.siamois.domain.models.relation.RelationSide;
import fr.siamois.domain.services.relation.RelationLinkService.Addition;
import fr.siamois.domain.services.relation.RelationLinkService.Changes;
import fr.siamois.domain.services.relation.RelationLinkService.End;
import fr.siamois.infrastructure.database.repositories.relation.RelationTreeQueries;
import fr.siamois.utils.context.ExecutionContextHolder;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Writes the hierarchy of one record kind on its system hierarchical definition, through
 * {@link RelationLinkService#apply} (permission checks and loop check included): shared by the hierarchies of the
 * recording units and of the finds, which differ only by their kind and one message.
 */
public final class HierarchyWriter {

    private final RelationTreeQueries treeQueries;
    private final RelationLinkService linkService;
    private final RelationEndKind kind;
    private final String crossProjectMessage;

    public HierarchyWriter(RelationTreeQueries treeQueries, RelationLinkService linkService, RelationEndKind kind,
                           String crossProjectMessage) {
        this.treeQueries = treeQueries;
        this.linkService = linkService;
        this.kind = kind;
        this.crossProjectMessage = crossProjectMessage;
    }

    /** Makes the links of the owner on {@code definitionId} exactly the wanted ones (the owner being the child or the parent). */
    public void replace(long definitionId, long ownerId, RelationSide ownerSide, Set<Long> wanted, boolean ownerIsTarget) {
        List<Object[]> current = treeQueries.linkIds(List.of(definitionId), kind, ownerId, ownerIsTarget);
        Set<Long> present = new HashSet<>();
        List<Long> remove = new ArrayList<>();
        for (Object[] row : current) {
            long other = ((Number) row[1]).longValue();
            present.add(other);
            if (!wanted.contains(other)) remove.add(((Number) row[0]).longValue());
        }
        List<Addition> add = wanted.stream().filter(id -> !present.contains(id))
                .map(id -> new Addition(new End(kind, id), null, false)).toList();
        if (add.isEmpty() && remove.isEmpty()) return;
        apply(new Changes(definitionId, ownerSide, new End(kind, ownerId), add, List.of(), remove));
    }

    /** Applies the changes as the user of the context, translating the link failures into the hierarchy's. */
    public void apply(Changes changes) {
        UserInfo info = ExecutionContextHolder.get();
        if (info == null) throw new IllegalStateException("No user in context: the hierarchy is written through apply, with its permission checks");
        try {
            linkService.apply(changes, info.getUser(), null);
        } catch (RelationLinkException e) {
            switch (e.getReason()) {
                case RULE_VIOLATION -> throw new HierarchyCycleException(e.getMessage());
                case SELF_LINK -> throw new IllegalArgumentException(e.getMessage(), e);
                case CROSS_PROJECT -> throw new IllegalArgumentException(crossProjectMessage, e);
                case DUPLICATE -> throw new IllegalStateException("Cette relation parent/enfant existe déjà", e);
                default -> throw e;
            }
        }
    }
}
