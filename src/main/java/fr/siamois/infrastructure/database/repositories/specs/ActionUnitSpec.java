package fr.siamois.infrastructure.database.repositories.specs;

import fr.siamois.dto.FilterDTO;
import fr.siamois.domain.models.actionunit.ActionUnit;
import fr.siamois.domain.models.permissions.*;
import fr.siamois.domain.models.relation.RelationEndKind;
import fr.siamois.domain.services.SpatialContextLinks;
import fr.siamois.domain.services.actionunit.ActionUnitHierarchy;
import fr.siamois.dto.entity.InstitutionDTO;
import fr.siamois.dto.entity.PersonDTO;
import jakarta.persistence.criteria.*;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.lang.NonNull;
import org.springframework.lang.Nullable;

import java.util.Collection;
import java.util.List;

public class ActionUnitSpec {

    public static final String GLOBAL_FILTER = "global";
    public static final String NAME_FILTER = "name";
    public static final String FULL_IDENTIFIER_FILTER = "fullIdentifier";
    /** What a project search looks in — and what an exact match of it is compared to. */
    public static final List<String> PROJECT_SEARCH_ATTRIBUTES = List.of("name", "identifier", FULL_IDENTIFIER_FILTER);
    public static final String ID_FILTER = "id";
    public static final String SPATIAL_UNIT_FILTER = "mainLocation";
    public static final String SPATIAL_CONTEXT = "spatialContext";
    public static final String CREATED_BY_INSTITUTION = "createdByInstitution";
    public static final String SCOPE = "scope";
    public static final String CODE = "code";
    public static final String RECORDING_UNIT_COUNT_SORT = "recordingUnitCount";
    public static final String PROFILE = "profile";
    public static final String PERSON = "person";
    public static final String INSTITUTION = "institution";
    public static final String ACTION_UNIT = "actionUnit";

    private ActionUnitSpec() {
        throw new UnsupportedOperationException("Spec should never be instantiated");
    }

    @NonNull
    public static Specification<ActionUnit> belongsToInstitution(long institutionId) {
        return ((root, query, criteriaBuilder) -> criteriaBuilder.equal(root.get(CREATED_BY_INSTITUTION).get("id"), institutionId));
    }

    @NonNull
    public static Specification<ActionUnit> nameContaining(@Nullable String name) {
        return ((root, query, criteriaBuilder) -> {
            if (name == null || name.isBlank())
                return null;
            return criteriaBuilder.like(criteriaBuilder.lower(root.get("name")), "%" + name.toLowerCase() + "%");
        });
    }

    @NonNull
    public static Specification<ActionUnit> nameStartsWith(@Nullable String name) {
        return ((root, query, criteriaBuilder) -> {
            if (name == null || name.isBlank())
                return null;
            return criteriaBuilder.like(criteriaBuilder.lower(root.get("name")), name.toLowerCase() + "%");
        });
    }

    @NonNull
    public static Specification<ActionUnit> withEditPermission(@Nullable InstitutionDTO institutionDTO,
                                                               @Nullable PersonDTO personDTO) {
        return ((root, query, criteriaBuilder) -> {
            if (institutionDTO == null || institutionDTO.getId() == null
                    || personDTO == null || personDTO.getId() == null) {
                return criteriaBuilder.disjunction();
            }

            Long institutionId = institutionDTO.getId();
            Long personId = personDTO.getId();

            Subquery<Long> subquery = query.subquery(Long.class);
            Root<PersonProfileAssignment> assignment = subquery.from(PersonProfileAssignment.class);
            Join<PersonProfileAssignment, Profile> profile = assignment.join(PROFILE);

            subquery.select(criteriaBuilder.literal(1L)).where(
                    criteriaBuilder.equal(assignment.get(PERSON).get(ID_FILTER), personId),
                    criteriaBuilder.or(
                            criteriaBuilder.and(
                                    criteriaBuilder.equal(profile.get(SCOPE), PermissionScopeType.INSTANCE),
                                    criteriaBuilder.equal(profile.get(CODE), ProfileConstants.SUPERADMIN)),
                            criteriaBuilder.and(
                                    criteriaBuilder.equal(profile.get(SCOPE), PermissionScopeType.ORGANISATION),
                                    criteriaBuilder.equal(profile.get(CODE), ProfileConstants.ORGANIZATION_MANAGER),
                                    criteriaBuilder.equal(profile.get(INSTITUTION).get(ID_FILTER), institutionId)),
                            criteriaBuilder.and(
                                    criteriaBuilder.equal(profile.get(SCOPE), PermissionScopeType.PROJECT),
                                    criteriaBuilder.equal(profile.get(CODE), ProfileConstants.PROJECT_MEMBER),
                                    criteriaBuilder.equal(profile.get(INSTITUTION).get(ID_FILTER), institutionId),
                                    criteriaBuilder.equal(profile.get(ACTION_UNIT).get(ID_FILTER), root.get(ID_FILTER)))
                    ));

            return criteriaBuilder.exists(subquery);
        });
    }

    /** Projects that have {@code parentId} as a parent (hierarchical links of relation_link). */
    @NonNull
    public static Specification<ActionUnit> hasParent(long parentId) {
        return RelationLinkSpecs.hasParent(ActionUnitHierarchy::definitionIdsOf, RelationEndKind.ACTION_UNIT, parentId);
    }

    /** The root of the projects' tree inside a context: none of its parents is in {@code scope}. */
    @NonNull
    public static Specification<ActionUnit> hasNoParentIn(Specification<ActionUnit> scope) {
        return RelationLinkSpecs.hasNoParentIn(ActionUnit.class, ActionUnitHierarchy::definitionIdsOf,
                RelationEndKind.ACTION_UNIT, scope, null);
    }

    @NonNull
    public static Specification<ActionUnit> fullIdentifierContaining(@Nullable String value) {
        return ((root, query, criteriaBuilder) -> {
            if (value == null || value.isBlank())
                return null;
            return criteriaBuilder.like(criteriaBuilder.lower(root.get(FULL_IDENTIFIER_FILTER)), "%" + value.toLowerCase() + "%");
        });
    }

    public static Specification<ActionUnit> unitIsRoot() {
        return RelationLinkSpecs.hasNoParent(ActionUnitHierarchy::definitionIdsOf, RelationEndKind.ACTION_UNIT);
    }

    public static Specification<ActionUnit> idIn(java.util.Collection<Long> ids) {
        return (root, query, criteriaBuilder) -> root.get("id").in(ids);
    }

    /**
     * Action units whose owning institution is one of the given ids.
     */
    @NonNull
    public static Specification<ActionUnit> institutionIdIn(@Nullable Collection<Long> institutionIds) {
        return (root, query, cb) -> {
            if (institutionIds == null || institutionIds.isEmpty()) {
                return cb.disjunction();
            }
            return root.get(CREATED_BY_INSTITUTION).get("id").in(institutionIds);
        };
    }

    /**
     * Case-insensitive match on name, identifier, or full identifier (OR).
     */
    @NonNull
    public static Specification<ActionUnit> projectSearch(@Nullable String search) {
        return projectSearch(search, FilterDTO.FilterType.CONTAINS);
    }

    /**
     * The projects whose name, identifier or full identifier ({@link #PROJECT_SEARCH_ATTRIBUTES})
     * matches {@code search}: starting with it for {@link FilterDTO.FilterType#START_WITH} (a
     * project picker), containing it otherwise (the list's search box); everything when blank.
     */
    @NonNull
    public static Specification<ActionUnit> projectSearch(@Nullable String search, @Nullable FilterDTO.FilterType type) {
        return (root, query, cb) -> {
            if (search == null || search.isBlank()) {
                return cb.conjunction();
            }
            String lowered = search.toLowerCase();
            String pattern = type == FilterDTO.FilterType.START_WITH ? lowered + "%" : "%" + lowered + "%";
            return cb.or(PROJECT_SEARCH_ATTRIBUTES.stream()
                    .map(attribute -> cb.like(cb.lower(cb.coalesce(root.get(attribute), "")), pattern))
                    .toArray(Predicate[]::new));
        };
    }

    /**
     * Action units the person is allowed to display through the profile permission
     * system: an INSTANCE- or ORGANISATION-scoped profile holding
     * {@link PermissionConstants#ORGANIZATION_ACCESS} (the latter restricted to the
     * unit's institution), or any PROJECT-scoped profile assigned on the unit itself.
     */
    @NonNull
    public static Specification<ActionUnit> visibleToPerson(Long personId) {
        return (root, query, cb) -> {
            Subquery<Long> subquery = query.subquery(Long.class);
            Root<PersonProfileAssignment> assignment = subquery.from(PersonProfileAssignment.class);
            Join<PersonProfileAssignment, Profile> profile = assignment.join(PROFILE);
            Join<Profile, Permission> permission = profile.join("permissions", JoinType.LEFT);

            subquery.select(cb.literal(1L)).where(
                    cb.equal(assignment.get(PERSON).get("id"), personId),
                    cb.or(
                            cb.and(
                                    cb.equal(profile.get(SCOPE), PermissionScopeType.INSTANCE),
                                    cb.equal(permission.get(CODE), PermissionConstants.ORGANIZATION_ACCESS)),
                            cb.and(
                                    cb.equal(profile.get(SCOPE), PermissionScopeType.ORGANISATION),
                                    cb.equal(profile.get(INSTITUTION), root.get(CREATED_BY_INSTITUTION)),
                                    cb.equal(permission.get(CODE), PermissionConstants.ORGANIZATION_ACCESS)),
                            cb.and(
                                    cb.equal(profile.get(SCOPE), PermissionScopeType.PROJECT),
                                    cb.equal(profile.get(ACTION_UNIT), root))
                    ));
            return cb.exists(subquery);
        };
    }

    /**
     * Action units the person is a direct team member of: a PROJECT-scoped
     * profile assigned on the unit itself. Unlike {@link #visibleToPerson},
     * this excludes institution-wide access granted by INSTANCE/ORGANISATION
     * {@link PermissionConstants#ORGANIZATION_ACCESS} profiles.
     */
    @NonNull
    public static Specification<ActionUnit> hasProjectMembership(Long personId) {
        return (root, query, cb) -> {
            Subquery<Long> subquery = query.subquery(Long.class);
            Root<PersonProfileAssignment> assignment = subquery.from(PersonProfileAssignment.class);
            Join<PersonProfileAssignment, Profile> profile = assignment.join(PROFILE);

            subquery.select(cb.literal(1L)).where(
                    cb.equal(assignment.get(PERSON).get("id"), personId),
                    cb.equal(profile.get(SCOPE), PermissionScopeType.PROJECT),
                    cb.equal(profile.get(ACTION_UNIT), root));
            return cb.exists(subquery);
        };
    }

    /** The projects whose spatial context holds one of the places, read on relation_link. */
    @NonNull
    public static Specification<ActionUnit> inSpatialContext(java.util.Collection<Long> placeIds) {
        return RelationLinkSpecs.linkedToAmong(SpatialContextLinks::definitionIds,
                RelationEndKind.ACTION_UNIT, RelationEndKind.SPATIAL_UNIT, false, placeIds);
    }

    @NonNull
    public static Specification<ActionUnit> actionUnitInSpatialUnit(long spatialUnitId) {
        return isInSpatialUnit(List.of(spatialUnitId));
    }

    @NonNull
    public static Specification<ActionUnit> isInSpatialUnit(List<Long> ids) {
        return (root, query, cb) -> {
            if (ids == null || ids.isEmpty()) {
                return cb.disjunction();
            }

            return cb.or(
                    root.get(SPATIAL_UNIT_FILTER).get(ID_FILTER).in(ids),
                    inSpatialContext(ids).toPredicate(root, query, cb));
        };
    }

    /**
     * The row strictly after (or before) the given one in the effective list order —
     * {@code (sortField direction, id asc)}, exactly the order {@code ProjectApiService.parseProjectSort}
     * builds. A plain lexicographic tuple comparison: the sort field decides, {@code id} only breaks
     * a tie, which is what keeps the sequence deterministic when several units share a creation
     * instant (a bulk import) — the same reason {@code SpatialUnitRepository.findNext} carries its
     * own id tie-break.
     *
     * <p>{@code forward} walks that order as-is ("next"); {@code false} walks it reversed
     * ("previous"). A caller walking backwards must reverse the {@code Sort} it pages with too,
     * otherwise the row it gets back is the far end of the set rather than the adjacent one.</p>
     *
     * <p>{@code sortField} must be a column that is non-null for every row: Postgres orders NULLs
     * (NULLS LAST on ASC) while this comparison simply drops them, silently truncating the
     * sequence. Validating that is the caller's job — see
     * {@code ProjectApiService#CURSORABLE_PROJECT_SORT_FIELDS}.</p>
     */
    @NonNull
    public static Specification<ActionUnit> cursor(String sortField,
                                                   Sort.Direction direction,
                                                   @Nullable Comparable<?> value,
                                                   @Nullable Long currentId,
                                                   boolean forward) {
        return (root, query, cb) -> {
            if (value == null || currentId == null) {
                return cb.conjunction();
            }
            Expression<Comparable<Object>> field = root.get(sortField);
            @SuppressWarnings("unchecked")
            Comparable<Object> bound = (Comparable<Object>) value;
            // The travel direction on the sort field flips both with the sort's own direction and
            // with which way we walk; the id tie-break only flips with the latter, since id is
            // always the ASC second criterion of the effective order.
            boolean fieldAscending = (direction == Sort.Direction.ASC) == forward;
            Expression<Long> id = root.get(ID_FILTER);
            return cb.or(
                    fieldAscending ? cb.greaterThan(field, bound) : cb.lessThan(field, bound),
                    cb.and(
                            cb.equal(field, bound),
                            forward ? cb.greaterThan(id, currentId) : cb.lessThan(id, currentId)));
        };
    }

    /**
     * Orders by the number of recording units attached to the action unit, via
     * {@code cb.size(...)} on the mapped {@code recordingUnitList} collection — no subquery needed.
     * Not a real filtering predicate: returns a neutral conjunction, the ordering is applied as a
     * side effect on {@code query}. Callers must strip this synthetic sort key from the
     * {@code Pageable}/{@code Sort} passed to the repository, since {@code recordingUnitCount} is
     * not a real JPA-mapped path.
     */
    @NonNull
    public static Specification<ActionUnit> orderByRecordingUnitCount(Sort.Direction direction) {
        return (root, query, cb) -> {
            var countExpr = cb.size(root.get("recordingUnitList"));
            query.orderBy(direction == Sort.Direction.ASC ? cb.asc(countExpr) : cb.desc(countExpr), cb.asc(root.get("id")));
            return cb.conjunction();
        };
    }

}
