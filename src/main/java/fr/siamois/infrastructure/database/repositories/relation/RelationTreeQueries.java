package fr.siamois.infrastructure.database.repositories.relation;

import fr.siamois.domain.models.relation.RelationEndKind;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;

/**
 * Tree reads on a hierarchical relation of {@code relation_link}: source = parent, target = child
 * (docs/modele-relations.md, §3.5, §7), over one or several definitions (the system one and every additional hierarchical
 * field, the source being the parent in all). Every step filters on the kind AND the definition, like
 * {@link RelationLinkQueries}, so the partial scans stay on the (kind, id, definition) indexes. EXPERIMENT of lot 2
 * (docs/mesures-hierarchie-relation.md): one type at a time, here the recording units.
 */
@Repository
public class RelationTreeQueries {

    private static final String SOURCE_KIND_PARAM = "sourceKind";
    private static final String TARGET_KIND_PARAM = "targetKind";

    @PersistenceContext
    private EntityManager entityManager;

    /** {@code [childId, parentId]} of each child. */
    public List<Object[]> parentEdges(Collection<Long> definitionIds, RelationEndKind kind, Collection<Long> childIds) {
        if (childIds.isEmpty()) return List.of();
        return rows("""
                SELECT DISTINCT l.target_id, l.source_id FROM relation_link l
                WHERE l.fk_relation_definition_id IN (:def) AND l.target_kind = :kind AND l.source_kind = :kind
                  AND l.target_id IN (:ids)""", definitionIds, kind, childIds);
    }

    /** {@code [parentId, childId]} of each parent. */
    public List<Object[]> childEdges(Collection<Long> definitionIds, RelationEndKind kind, Collection<Long> parentIds) {
        if (parentIds.isEmpty()) return List.of();
        return rows("""
                SELECT DISTINCT l.source_id, l.target_id FROM relation_link l
                WHERE l.fk_relation_definition_id IN (:def) AND l.source_kind = :kind AND l.target_kind = :kind
                  AND l.source_id IN (:ids)""", definitionIds, kind, parentIds);
    }

    /** {@code [childId, number of parents]}. */
    public List<Object[]> countParents(Collection<Long> definitionIds, RelationEndKind kind, Collection<Long> ids) {
        if (ids.isEmpty()) return List.of();
        return rows("""
                SELECT l.target_id, count(DISTINCT l.source_id) FROM relation_link l
                WHERE l.fk_relation_definition_id IN (:def) AND l.target_kind = :kind AND l.source_kind = :kind
                  AND l.target_id IN (:ids) GROUP BY l.target_id""", definitionIds, kind, ids);
    }

    /** {@code [parentId, number of children]}. */
    public List<Object[]> countChildren(Collection<Long> definitionIds, RelationEndKind kind, Collection<Long> ids) {
        if (ids.isEmpty()) return List.of();
        return rows("""
                SELECT l.source_id, count(DISTINCT l.target_id) FROM relation_link l
                WHERE l.fk_relation_definition_id IN (:def) AND l.source_kind = :kind AND l.target_kind = :kind
                  AND l.source_id IN (:ids) GROUP BY l.source_id""", definitionIds, kind, ids);
    }

    /** How many records are below the one, at any depth, each once. */
    public long countDescendants(Collection<Long> definitionIds, RelationEndKind kind, long id) {
        return ((Number) entityManager.createNativeQuery("""
                        WITH RECURSIVE below(id) AS (
                            SELECT l.target_id FROM relation_link l
                            WHERE l.fk_relation_definition_id IN (:def) AND l.source_kind = :kind AND l.source_id = :id
                              AND l.target_kind = :kind
                          UNION
                            SELECT l.target_id FROM below b
                            JOIN relation_link l ON l.source_kind = :kind AND l.source_id = b.id
                            WHERE l.fk_relation_definition_id IN (:def) AND l.target_kind = :kind
                        )
                        SELECT count(*) FROM below""")
                .setParameter("def", definitionIds).setParameter("kind", kind.name()).setParameter("id", id)
                .getSingleResult()).longValue();
    }

    /** Fil d'Ariane: the ancestors of one record, nearest first by depth (a path, not a closure), in one query. */
    @SuppressWarnings("unchecked")
    public List<Object[]> ancestorsWithDepth(Collection<Long> definitionIds, RelationEndKind kind, long id) {
        return entityManager.createNativeQuery("""
                        WITH RECURSIVE ascend(id, depth) AS (
                            SELECT l.source_id, 1 FROM relation_link l
                            WHERE l.fk_relation_definition_id IN (:def) AND l.target_kind = :kind AND l.target_id = :id
                              AND l.source_kind = :kind
                          UNION
                            SELECT l.source_id, a.depth + 1 FROM ascend a
                            JOIN relation_link l ON l.target_kind = :kind AND l.target_id = a.id
                            WHERE l.fk_relation_definition_id IN (:def) AND l.source_kind = :kind AND a.depth < 50
                        )
                        SELECT id, min(depth) FROM ascend GROUP BY id ORDER BY min(depth)""")
                .setParameter("def", definitionIds).setParameter("kind", kind.name()).setParameter("id", id)
                .getResultList();
    }

    @SuppressWarnings("unchecked")
    private List<Object[]> rows(String sql, Collection<Long> definitionIds, RelationEndKind kind, Collection<Long> ids) {
        return entityManager.createNativeQuery(sql)
                .setParameter("def", definitionIds).setParameter("kind", kind.name()).setParameter("ids", ids)
                .getResultList();
    }

    /** {@code [linkId, otherEndId]} of the links of the owner: as the child (ownerIsTarget) or as the parent. */
    public List<Object[]> linkIds(Collection<Long> definitionIds, RelationEndKind kind, long ownerId, boolean ownerIsTarget) {
        String sql = ownerIsTarget
                ? "SELECT l.relation_link_id, l.source_id FROM relation_link l WHERE l.fk_relation_definition_id IN (:def) "
                  + "AND l.target_kind = :kind AND l.source_kind = :kind AND l.target_id IN (:ids)"
                : "SELECT l.relation_link_id, l.target_id FROM relation_link l WHERE l.fk_relation_definition_id IN (:def) "
                  + "AND l.source_kind = :kind AND l.target_kind = :kind AND l.source_id IN (:ids)";
        return rows(sql, definitionIds, kind, List.of(ownerId));
    }

    /** Same as {@link #countDescendants}, counting only the records in {@code ids}. */
    public long countDescendantsAmong(Collection<Long> definitionIds, RelationEndKind kind, long id, Collection<Long> ids) {
        return ((Number) entityManager.createNativeQuery("""
                        WITH RECURSIVE below(id) AS (
                            SELECT l.target_id FROM relation_link l
                            WHERE l.fk_relation_definition_id IN (:def) AND l.source_kind = :kind AND l.source_id = :id
                              AND l.target_kind = :kind
                          UNION
                            SELECT l.target_id FROM below b
                            JOIN relation_link l ON l.source_kind = :kind AND l.source_id = b.id
                            WHERE l.fk_relation_definition_id IN (:def) AND l.target_kind = :kind
                        )
                        SELECT count(*) FROM below WHERE id IN (:ids)""")
                .setParameter("def", definitionIds).setParameter("kind", kind.name()).setParameter("id", id)
                .setParameter("ids", ids).getSingleResult()).longValue();
    }

    /**
     * {@code [ownerId, otherEndId]} of the links of a definition between two kinds of record, for several owners at once:
     * the owner is the target (the child) or the source (the parent).
     */
    @SuppressWarnings("unchecked")
    public List<Object[]> pairs(long definitionId, RelationEndKind sourceKind, RelationEndKind targetKind,
                                Collection<Long> ownerIds, boolean ownerIsTarget) {
        if (ownerIds.isEmpty()) return List.of();
        String sql = ownerIsTarget
                ? "SELECT DISTINCT l.target_id, l.source_id FROM relation_link l WHERE l.fk_relation_definition_id = :def "
                  + "AND l.source_kind = :sourceKind AND l.target_kind = :targetKind AND l.target_id IN (:ids)"
                : "SELECT DISTINCT l.source_id, l.target_id FROM relation_link l WHERE l.fk_relation_definition_id = :def "
                  + "AND l.source_kind = :sourceKind AND l.target_kind = :targetKind AND l.source_id IN (:ids)";
        return entityManager.createNativeQuery(sql).setParameter("def", definitionId)
                .setParameter(SOURCE_KIND_PARAM, sourceKind.name()).setParameter(TARGET_KIND_PARAM, targetKind.name())
                .setParameter("ids", ownerIds).getResultList();
    }

    /** {@code [linkId, otherEndId]} of the links of one owner on a definition between two kinds of record. */
    @SuppressWarnings("unchecked")
    public List<Object[]> pairLinkIds(long definitionId, RelationEndKind sourceKind, RelationEndKind targetKind,
                                      long ownerId, boolean ownerIsTarget) {
        String sql = ownerIsTarget
                ? "SELECT l.relation_link_id, l.source_id FROM relation_link l WHERE l.fk_relation_definition_id = :def "
                  + "AND l.source_kind = :sourceKind AND l.target_kind = :targetKind AND l.target_id = :id"
                : "SELECT l.relation_link_id, l.target_id FROM relation_link l WHERE l.fk_relation_definition_id = :def "
                  + "AND l.source_kind = :sourceKind AND l.target_kind = :targetKind AND l.source_id = :id";
        return entityManager.createNativeQuery(sql).setParameter("def", definitionId)
                .setParameter(SOURCE_KIND_PARAM, sourceKind.name()).setParameter(TARGET_KIND_PARAM, targetKind.name())
                .setParameter("id", ownerId).getResultList();
    }

    /**
     * Makes the parents of one child exactly {@code parentIds} on a definition between two kinds of record, without the
     * checks of {@code RelationLinkService.apply}: for the import, which the caller does not go through. The links
     * carry the institution and the project of the child.
     */
    public void replaceParentsUnchecked(long definitionId, RelationEndKind sourceKind, RelationEndKind targetKind,
                                        long childId, Collection<Long> parentIds, long institutionId, Long projectId) {
        replaceUnchecked(definitionId, sourceKind, targetKind, childId, true, parentIds, new Scope(institutionId, projectId));
    }

    /**
     * Makes the children of {@code parentId} exactly {@code childIds}, without the permission and rule checks (the
     * seeders, the import and the project's spatial context write as they wrote the former join table). The links carry
     * the institution and, when it is not null, the project.
     */
    public void replaceChildrenUnchecked(long definitionId, RelationEndKind sourceKind, RelationEndKind targetKind,
                                         long parentId, Collection<Long> childIds, long institutionId, Long projectId) {
        replaceUnchecked(definitionId, sourceKind, targetKind, parentId, false, childIds, new Scope(institutionId, projectId));
    }

    /** The institution and the project (null for none) the links of an unchecked write carry. */
    private record Scope(long institutionId, Long projectId) {
    }

    private void replaceUnchecked(long definitionId, RelationEndKind sourceKind, RelationEndKind targetKind,
                                  long ownerId, boolean ownerIsTarget, Collection<Long> otherIds, Scope scope) {
        entityManager.createNativeQuery("DELETE FROM relation_link WHERE fk_relation_definition_id = :def "
                        + "AND source_kind = :sourceKind AND target_kind = :targetKind AND "
                        + (ownerIsTarget ? "target_id" : "source_id") + " = :owner")
                .setParameter("def", definitionId).setParameter(SOURCE_KIND_PARAM, sourceKind.name())
                .setParameter(TARGET_KIND_PARAM, targetKind.name()).setParameter("owner", ownerId).executeUpdate();
        for (Long otherId : otherIds) {
            entityManager.createNativeQuery("INSERT INTO relation_link (fk_relation_definition_id, fk_institution_id, "
                            + "fk_action_unit_id, source_kind, source_id, target_kind, target_id, uncertain, simple) "
                            + "VALUES (:def, :institution, :project, :sourceKind, :source, :targetKind, :target, false, true) "
                            + "ON CONFLICT DO NOTHING")
                    .setParameter("def", definitionId).setParameter("institution", scope.institutionId())
                    .setParameter("project", scope.projectId()).setParameter(SOURCE_KIND_PARAM, sourceKind.name())
                    .setParameter("source", ownerIsTarget ? otherId : ownerId)
                    .setParameter(TARGET_KIND_PARAM, targetKind.name())
                    .setParameter("target", ownerIsTarget ? ownerId : otherId).executeUpdate();
        }
    }
}
