package fr.siamois.infrastructure.database.repositories.specs;

import fr.siamois.domain.models.relation.RelationEndKind;
import fr.siamois.domain.models.relation.RelationLink;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.lang.NonNull;

/**
 * Specifications of a hierarchical relation read on {@code relation_link} (EXPERIMENT lot 2, docs/mesures-hierarchie-relation.md):
 * parents = links whose target is the row, children = links whose source is the row.
 */
public final class RelationLinkSpecs {

    private static final String SOURCE_KIND = "sourceKind";
    private static final String TARGET_KIND = "targetKind";
    private static final String SOURCE_ID = "sourceId";
    private static final String TARGET_ID = "targetId";
    private static final String DEFINITION = "definition";

    private RelationLinkSpecs() {
    }

    private static <E> Subquery<Long> links(jakarta.persistence.criteria.CriteriaQuery<?> query,
                                            jakarta.persistence.criteria.CriteriaBuilder cb, Root<E> root,
                                            java.util.function.Supplier<java.util.Collection<Long>> definitionIds, RelationEndKind kind, boolean rowIsTarget,
                                            java.util.function.BiFunction<Root<RelationLink>, jakarta.persistence.criteria.CriteriaBuilder, Predicate> extra) {
        Subquery<Long> sub = query.subquery(Long.class);
        Root<RelationLink> l = sub.from(RelationLink.class);
        String rowKind = rowIsTarget ? TARGET_KIND : SOURCE_KIND;
        String rowId = rowIsTarget ? TARGET_ID : SOURCE_ID;
        String otherKind = rowIsTarget ? SOURCE_KIND : TARGET_KIND;
        Predicate p = cb.and(l.get(DEFINITION).get("id").in(definitionIds.get()),
                cb.equal(l.get(rowKind), kind), cb.equal(l.get(otherKind), kind),
                cb.equal(l.get(rowId), root.get("id")));
        if (extra != null) p = cb.and(p, extra.apply(l, cb));
        sub.select(l.get("id")).where(p);
        return sub;
    }

    /**
     * Rows linked, on a relation between two kinds of record, to the record {@code otherId} at the other end: the rows
     * are the children (rowIsChild) of the parent {@code otherId}, or the parents of the child {@code otherId}.
     */
    @NonNull
    public static <E> Specification<E> linkedTo(java.util.function.Supplier<java.util.Collection<Long>> definitionIds,
                                                RelationEndKind parentKind, RelationEndKind childKind, boolean rowIsChild, long otherId) {
        return linkedToAmong(definitionIds, parentKind, childKind, rowIsChild, java.util.List.of(otherId));
    }

    /** Rows linked, on a relation between two kinds of record, to at least one of the records {@code otherIds}. */
    @NonNull
    public static <E> Specification<E> linkedToAmong(java.util.function.Supplier<java.util.Collection<Long>> definitionIds,
                                                     RelationEndKind parentKind, RelationEndKind childKind, boolean rowIsChild,
                                                     java.util.Collection<Long> otherIds) {
        return (root, query, cb) -> {
            Subquery<Long> sub = query.subquery(Long.class);
            Root<RelationLink> l = sub.from(RelationLink.class);
            String rowId = rowIsChild ? TARGET_ID : SOURCE_ID;
            String otherIdAttribute = rowIsChild ? SOURCE_ID : TARGET_ID;
            sub.select(l.get("id")).where(cb.and(l.get(DEFINITION).get("id").in(definitionIds.get()),
                    cb.equal(l.get(SOURCE_KIND), parentKind), cb.equal(l.get(TARGET_KIND), childKind),
                    cb.equal(l.get(rowId), root.get("id")), l.get(otherIdAttribute).in(otherIds)));
            return cb.exists(sub);
        };
    }

    /** Rows that have {@code parentId} as a parent. */
    @NonNull
    public static <E> Specification<E> hasParent(java.util.function.Supplier<java.util.Collection<Long>> definitionIds, RelationEndKind kind, long parentId) {
        return (root, query, cb) -> cb.exists(links(query, cb, root, definitionIds, kind, true,
                (l, b) -> b.equal(l.get(SOURCE_ID), parentId)));
    }

    /** Rows with at least one parent whose id is in {@code parentIds}. */
    @NonNull
    public static <E> Specification<E> hasParentAmong(java.util.function.Supplier<java.util.Collection<Long>> definitionIds, RelationEndKind kind, java.util.Collection<Long> parentIds) {
        return (root, query, cb) -> cb.exists(links(query, cb, root, definitionIds, kind, true,
                (l, b) -> l.get(SOURCE_ID).in(parentIds)));
    }

    /** Rows with at least one child whose id is in {@code childIds}. */
    @NonNull
    public static <E> Specification<E> hasChildAmong(java.util.function.Supplier<java.util.Collection<Long>> definitionIds, RelationEndKind kind, java.util.Collection<Long> childIds) {
        return (root, query, cb) -> cb.exists(links(query, cb, root, definitionIds, kind, false,
                (l, b) -> l.get(TARGET_ID).in(childIds)));
    }

    /** Rows none of whose parents satisfies {@code scope} (a Specification on {@code type}). */
    @NonNull
    public static <E> Specification<E> hasNoParentIn(Class<E> type, java.util.function.Supplier<java.util.Collection<Long>> definitionIds, RelationEndKind kind,
                                                      Specification<E> scope, String sameProjectAs) {
        return (root, query, cb) -> {
            Subquery<Long> sub = query.subquery(Long.class);
            Root<RelationLink> l = sub.from(RelationLink.class);
            Root<E> parent = sub.from(type);
            Predicate p = cb.and(l.get(DEFINITION).get("id").in(definitionIds.get()),
                    cb.equal(l.get(TARGET_KIND), kind), cb.equal(l.get(SOURCE_KIND), kind),
                    cb.equal(l.get(TARGET_ID), root.get("id")), cb.equal(l.get(SOURCE_ID), parent.get("id")));
            if (sameProjectAs != null) {
                // A link between two records of one project carries that project: reading it lets the planner use
                // the (project, definition) index instead of the whole table (52 -> 22 ms, 30 000 units).
                p = cb.and(p, cb.equal(l.get("projectId"), root.get(sameProjectAs).get("id")));
            }
            Predicate inScope = scope.toPredicate(parent, query, cb);
            if (inScope != null) p = cb.and(p, inScope);
            sub.select(l.get("id")).where(p);
            return cb.not(cb.exists(sub));
        };
    }

    /** Orders by the number of children of a kind (the rows being parents of another kind), a correlated count subquery. */
    @NonNull
    public static <E> Specification<E> orderByChildrenCountOfKind(java.util.function.Supplier<java.util.Collection<Long>> definitionIds,
                                                                 RelationEndKind parentKind, RelationEndKind childKind, Sort.Direction direction) {
        return (root, query, cb) -> {
            Subquery<Long> count = query.subquery(Long.class);
            Root<RelationLink> l = count.from(RelationLink.class);
            count.select(cb.count(l)).where(cb.and(
                    l.get(DEFINITION).get("id").in(definitionIds.get()),
                    cb.equal(l.get(SOURCE_KIND), parentKind), cb.equal(l.get(TARGET_KIND), childKind),
                    cb.equal(l.get(SOURCE_ID), root.get("id"))));
            query.orderBy(direction == Sort.Direction.ASC ? cb.asc(count) : cb.desc(count));
            return cb.conjunction();
        };
    }

    /** Rows with no parent at all. */
    @NonNull
    public static <E> Specification<E> hasNoParent(java.util.function.Supplier<java.util.Collection<Long>> definitionIds, RelationEndKind kind) {
        return (root, query, cb) -> cb.not(cb.exists(links(query, cb, root, definitionIds, kind, true, null)));
    }

    /** Orders by the number of parents (rowIsTarget) or of children, a correlated count subquery. */
    @NonNull
    public static <E> Specification<E> orderByLinkCount(java.util.function.Supplier<java.util.Collection<Long>> definitionIds, RelationEndKind kind, boolean parents, Sort.Direction direction) {
        return (root, query, cb) -> {
            Subquery<Long> count = query.subquery(Long.class);
            Root<RelationLink> l = count.from(RelationLink.class);
            count.select(cb.countDistinct(l.get(parents ? SOURCE_ID : TARGET_ID))).where(cb.and(
                    l.get(DEFINITION).get("id").in(definitionIds.get()),
                    cb.equal(l.get(parents ? TARGET_KIND : SOURCE_KIND), kind),
                    cb.equal(l.get(parents ? SOURCE_KIND : TARGET_KIND), kind),
                    cb.equal(l.get(parents ? TARGET_ID : SOURCE_ID), root.get("id"))));
            query.orderBy(direction == Sort.Direction.ASC ? cb.asc(count) : cb.desc(count));
            return cb.conjunction();
        };
    }
}
