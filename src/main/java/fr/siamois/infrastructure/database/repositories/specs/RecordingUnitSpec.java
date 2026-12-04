package fr.siamois.infrastructure.database.repositories.specs;

import fr.siamois.domain.models.form.customfieldanswer.basetypes.CustomFieldAnswerText;
import fr.siamois.domain.models.recordingunit.RecordingUnit;
import fr.siamois.domain.models.relation.RelationEndKind;
import fr.siamois.domain.models.relation.RelationLink;
import fr.siamois.domain.models.vocabulary.label.ConceptPrefLabel;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.lang.NonNull;

import java.time.OffsetDateTime;
import java.util.List;

public class RecordingUnitSpec {

    public static final String FULL_IDENTIFIER = "fullIdentifier";
    public static final String AUTHOR_FILTER = "author";
    public static final String MATRIX_FILTER = "matrixColor";
    public static final String ACTION_UNIT_FILTER = "actionUnit";
    public static final String SPATIAL_UNIT_FILTER = "spatialUnit";
    public static final String OPENING_DATE_FILTER = "openingDate";
    public static final String CLOSING_DATE_FILTER = "closingDate";
    public static final String CONTRIBUTORS_FILTER = "contributors";
    public static final String TYPE_FILTER = "type";
    public static final String ID_FILTER = "id";
    public static final String PARENTS_FILTER = "parents";
    public static final String CHILDREN_FILTER = "children";
    public static final String NATURE_FILTER = "nature";
    public static final String CYCLE_FILTER = "geomorphologicalCycle";
    public static final String AGENT_FILTER = "geomorphologicalAgent";
    public static final String INTERPRETATION_FILTER = "normalizedInterpretation";
    public static final String TPQ_FILTER = "tpq";
    public static final String TAQ_FILTER = "taq";
    /** Synthetic sort key: not a real JPA path, resolved via {@link #orderBySpecimenCount(Sort.Direction)}. */
    public static final String SPECIMEN_COUNT_SORT = "specimenCount";
    /** Synthetic sort key: not a real JPA path, resolved via {@link #orderByRelationshipCount(Sort.Direction)}. */
    public static final String RELATIONSHIP_COUNT_SORT = "relationshipCount";
    /** Synthetic sort key: not a real JPA path, resolved via {@link #orderByParentsCount(Sort.Direction)}. */
    public static final String PARENTS_COUNT_SORT = "parentsCount";
    /** Synthetic sort key: not a real JPA path, resolved via {@link #orderByChildrenCount(Sort.Direction)}. */
    public static final String CHILDREN_COUNT_SORT = "childrenCount";
    /** Synthetic sort key: alphabetical on the nature's label, via {@link #orderByConceptLabel}. */
    public static final String NATURE_LABEL_SORT = "natureLabel";
    /** Synthetic sort key: alphabetical on the geomorphological cycle's label, via {@link #orderByConceptLabel}. */
    public static final String CYCLE_LABEL_SORT = "geomorphologicalCycleLabel";
    /** Synthetic sort key: alphabetical on the agent's label, via {@link #orderByConceptLabel}. */
    public static final String AGENT_LABEL_SORT = "geomorphologicalAgentLabel";
    /** Synthetic sort key: alphabetical on the interpretation's label, via {@link #orderByConceptLabel}. */
    public static final String INTERPRETATION_LABEL_SORT = "normalizedInterpretationLabel";


    private RecordingUnitSpec() {
        throw new UnsupportedOperationException("Spec should never be instantiated");
    }

    @NonNull
    public static List<String> allColumns() {
        return List.of(
                FULL_IDENTIFIER,
                AUTHOR_FILTER,
                MATRIX_FILTER,
                ACTION_UNIT_FILTER,
                SPATIAL_UNIT_FILTER,
                OPENING_DATE_FILTER,
                CLOSING_DATE_FILTER,
                CONTRIBUTORS_FILTER,
                TYPE_FILTER,
                SPECIMEN_COUNT_SORT,
                RELATIONSHIP_COUNT_SORT,
                PARENTS_COUNT_SORT,
                CHILDREN_COUNT_SORT,
                NATURE_LABEL_SORT,
                CYCLE_LABEL_SORT,
                AGENT_LABEL_SORT,
                INTERPRETATION_LABEL_SORT,
                TPQ_FILTER,
                TAQ_FILTER
        );
    }

    /**
     * Orders by how many entities a mapped collection of the recording unit holds, via
     * {@code cb.size(...)} — no subquery needed. Not a real filtering predicate: returns a neutral
     * conjunction, the ordering is applied as a side effect on {@code query}. Callers must strip the
     * synthetic sort key from the {@code Pageable}/{@code Sort} passed to the repository, since a
     * collection size is not a real JPA-mapped path.
     *
     * @param attribute the collection attribute whose size orders the results
     * @param direction the ordering direction
     */
    @NonNull
    private static Specification<RecordingUnit> orderByCollectionSize(String attribute, Sort.Direction direction) {
        return (root, query, cb) -> {
            var countExpr = cb.size(root.get(attribute));
            query.orderBy(direction == Sort.Direction.ASC ? cb.asc(countExpr) : cb.desc(countExpr));
            return cb.conjunction();
        };
    }

    @NonNull
    public static Specification<RecordingUnit> orderBySpecimenCount(Sort.Direction direction) {
        return RelationLinkSpecs.orderByChildrenCountOfKind(fr.siamois.domain.services.SpecimenOriginLinks::definitionIds,
                fr.siamois.domain.models.relation.RelationEndKind.RECORDING_UNIT,
                fr.siamois.domain.models.relation.RelationEndKind.SPECIMEN, direction);
    }

    @NonNull
    public static Specification<RecordingUnit> orderByParentsCount(Sort.Direction direction) {
        return RelationLinkSpecs.orderByLinkCount(fr.siamois.domain.services.recordingunit.RecordingUnitHierarchy::systemDefinitionIdsOf, fr.siamois.domain.models.relation.RelationEndKind.RECORDING_UNIT, true, direction);
    }

    @NonNull
    public static Specification<RecordingUnit> orderByChildrenCount(Sort.Direction direction) {
        return RelationLinkSpecs.orderByLinkCount(fr.siamois.domain.services.recordingunit.RecordingUnitHierarchy::systemDefinitionIdsOf, fr.siamois.domain.models.relation.RelationEndKind.RECORDING_UNIT, false, direction);
    }

    @NonNull
    public static Specification<RecordingUnit> orderByConceptLabel(String attribute, String langCode, Sort.Direction direction) {
        return (root, query, cb) -> {
            Subquery<String> subquery = query.subquery(String.class);
            Root<ConceptPrefLabel> label = subquery.from(ConceptPrefLabel.class);
            subquery.select(label.get("label"));
            subquery.where(cb.and(
                    cb.equal(label.get("concept"), root.get(attribute)),
                    cb.equal(label.get("langCode"), langCode)
            ));
            query.orderBy(direction == Sort.Direction.ASC ? cb.asc(subquery) : cb.desc(subquery));
            return cb.conjunction();
        };
    }

    /**
     * Orders by the number of stratigraphic relationships involving the recording unit, as either
     * {@code unit1} or {@code unit2} — unlike {@link #orderBySpecimenCount(Sort.Direction)}, there is
     * no single mapped collection for this relation (two FK columns matched with OR), so a genuine
     * correlated {@link Subquery} with {@code COUNT} is required. Same caveats otherwise: neutral
     * conjunction predicate, ordering applied as a side effect, synthetic sort key must be stripped
     * from the {@code Pageable}/{@code Sort} passed to the repository.
     */
    @NonNull
    public static Specification<RecordingUnit> orderByRelationshipCount(Sort.Direction direction) {
        return (root, query, cb) -> {
            Subquery<Long> subquery = query.subquery(Long.class);
            Root<RelationLink> link = subquery.from(RelationLink.class);
            subquery.select(cb.count(link));
            subquery.where(
                    link.get("definition").get("sourceField").get("id").in(-328L, -330L),
                    cb.or(cb.and(cb.equal(link.get("sourceKind"), RelationEndKind.RECORDING_UNIT),
                                    cb.equal(link.get("sourceId"), root.get("id"))),
                            cb.and(cb.equal(link.get("targetKind"), RelationEndKind.RECORDING_UNIT),
                                    cb.equal(link.get("targetId"), root.get("id")))));
            query.orderBy(direction == Sort.Direction.ASC ? cb.asc(subquery) : cb.desc(subquery));
            return cb.conjunction();
        };
    }

    @NonNull
    public static Specification<RecordingUnit> recordingUnitInInstitution(long institutionId) {
        return (root, query, criteriaBuilder) -> criteriaBuilder.equal(root.get("createdByInstitution").get("id"), institutionId);
    }

    @NonNull
    public static Specification<RecordingUnit> recordingUnitInActionUnit(long actionUnitId) {
        return ((root, query, criteriaBuilder) -> criteriaBuilder.equal(root.get(ACTION_UNIT_FILTER).get("id"), actionUnitId));
    }

    @NonNull
    public static Specification<RecordingUnit> recordingUnitInSpatialUnit(long spatialUnitId) {
        return ((root, query, criteriaBuilder) -> criteriaBuilder.equal(root.get(SPATIAL_UNIT_FILTER).get("id"), spatialUnitId));
    }

    @NonNull
    public static Specification<RecordingUnit> recordingUnitInRecordingUnit(long id) {
        return ((root, query, criteriaBuilder) -> criteriaBuilder.equal(root.get("parent").get("id"), id));
    }

    @NonNull
    public static Specification<RecordingUnit> fullIdentifierContains(String fullIdentifier) {
        return (root, query, criteriaBuilder) -> {
            if (fullIdentifier == null || fullIdentifier.isEmpty()) {
                return null;
            }
            return criteriaBuilder.like(criteriaBuilder.lower(root.get(FULL_IDENTIFIER)), "%" + fullIdentifier.toLowerCase() + "%");
        };
    }


    @NonNull
    public static Specification<RecordingUnit> dateFieldBetween(String fieldName, OffsetDateTime from, OffsetDateTime to) {
        return (root, query, criteriaBuilder) -> {
            if (from != null && to != null) {
                return criteriaBuilder.between(root.get(fieldName), from, to);
            } else if (from != null) {
                return criteriaBuilder.greaterThanOrEqualTo(root.get(fieldName), from);
            } else if (to != null) {
                return criteriaBuilder.lessThanOrEqualTo(root.get(fieldName), to);
            }
            return null;
        };
    }

    @NonNull
    public static Specification<RecordingUnit> integerFieldBetween(String fieldName, Integer from, Integer to) {
        return (root, query, criteriaBuilder) -> {
            if (from != null && to != null) {
                return criteriaBuilder.between(root.get(fieldName), from, to);
            } else if (from != null) {
                return criteriaBuilder.greaterThanOrEqualTo(root.get(fieldName), from);
            } else if (to != null) {
                return criteriaBuilder.lessThanOrEqualTo(root.get(fieldName), to);
            }
            return null;
        };
    }

    @NonNull
    public static Specification<RecordingUnit> authorIsIn(List<Long> personsIds) {
        return (root, query, criteriaBuilder) -> criteriaBuilder.in(root.get(RecordingUnitSpec.AUTHOR_FILTER).get("id")).value(personsIds);
    }

    @NonNull
    public static Specification<RecordingUnit> matrixContains(String matrixInput) {
        return (root, query, criteriaBuilder) -> criteriaBuilder.like(criteriaBuilder.lower(root.get(RecordingUnitSpec.MATRIX_FILTER)), "%" + matrixInput.toLowerCase() + "%");
    }

    @NonNull
    public static Specification<RecordingUnit> isInSpatialUnit(List<Long> spatialUnitIds) {
        return (root, query, criteriaBuilder) -> criteriaBuilder.in(root.get(RecordingUnitSpec.SPATIAL_UNIT_FILTER).get("id")).value(spatialUnitIds);
    }

    @NonNull
    public static Specification<RecordingUnit> isInActionUnit(List<Long> actionUnitIds) {
        return (root, query, criteriaBuilder) -> criteriaBuilder.in(root.get(RecordingUnitSpec.ACTION_UNIT_FILTER).get("id")).value(actionUnitIds);
    }

    @NonNull
    public static Specification<RecordingUnit> isInContributors(List<Long> personIds) {
        return (root, query, criteriaBuilder) -> criteriaBuilder.in(root.get(RecordingUnitSpec.CONTRIBUTORS_FILTER).get("id")).value(personIds);
    }

    @NonNull
    public static Specification<RecordingUnit> conceptIsIn(String attribute, List<Long> conceptIds) {
        return (root, query, criteriaBuilder) -> criteriaBuilder.in(root.get(attribute).get("id")).value(conceptIds);
    }

    @NonNull
    public static Specification<RecordingUnit> typeIsIn(List<Long> conceptIds) {
        return conceptIsIn(TYPE_FILTER, conceptIds);
    }

    @NonNull
    public static Specification<RecordingUnit> unitIsRoot() {
        return RelationLinkSpecs.hasNoParent(fr.siamois.domain.services.recordingunit.RecordingUnitHierarchy::systemDefinitionIdsOf, fr.siamois.domain.models.relation.RelationEndKind.RECORDING_UNIT);
    }

    /** The root of a tree inside a context: none of its parents is in {@code scope} (see {@link HierarchySpecs#hasNoParentIn}). */
    @NonNull
    public static Specification<RecordingUnit> hasNoParentIn(Specification<RecordingUnit> scope) {
        return RelationLinkSpecs.hasNoParentIn(RecordingUnit.class, fr.siamois.domain.services.recordingunit.RecordingUnitHierarchy::definitionIdsOf, fr.siamois.domain.models.relation.RelationEndKind.RECORDING_UNIT, scope, ACTION_UNIT_FILTER);
    }

    @NonNull
    public static Specification<RecordingUnit> idIn(java.util.Collection<Long> ids) {
        return (root, query, criteriaBuilder) -> root.get("id").in(ids);
    }

    /**
     * Recording units having one of {@code parentIds} among their parents. An {@code IN} subquery
     * rather than a join + {@code distinct}: Postgres rejects {@code distinct} together with an
     * order on an expression (synthetic sorts, sorts by field).
     */
    @NonNull
    public static Specification<RecordingUnit> isChildOf(List<Long> parentIds) {
        return RelationLinkSpecs.hasParentAmong(fr.siamois.domain.services.recordingunit.RecordingUnitHierarchy::systemDefinitionIdsOf, fr.siamois.domain.models.relation.RelationEndKind.RECORDING_UNIT, parentIds);
    }

    /** Recording units having one of {@code childIds} among their children — see {@link #isChildOf}. */
    @NonNull
    public static Specification<RecordingUnit> isParentOf(List<Long> childIds) {
        return RelationLinkSpecs.hasChildAmong(fr.siamois.domain.services.recordingunit.RecordingUnitHierarchy::systemDefinitionIdsOf, fr.siamois.domain.models.relation.RelationEndKind.RECORDING_UNIT, childIds);
    }

    /**
     * Direct children of {@code parentId} (relation_link). An {@code IN} subquery, not a
     * join, like {@link #isChildOf}: compatible with every sort.
     */
    @NonNull
    public static Specification<RecordingUnit> hasParent(long parentId) {
        return RelationLinkSpecs.hasParent(fr.siamois.domain.services.recordingunit.RecordingUnitHierarchy::definitionIdsOf, fr.siamois.domain.models.relation.RelationEndKind.RECORDING_UNIT, parentId);
    }

    /** Recording units attached to phase {@code phaseId} (recording_unit_phase), same subquery form as {@link #hasParent}. */
    @NonNull
    public static Specification<RecordingUnit> inPhase(long phaseId) {
        return RelationLinkSpecs.linkedTo(fr.siamois.domain.services.PhaseLinks::recordingUnitDefinitionOf,
                fr.siamois.domain.models.relation.RelationEndKind.PHASE,
                fr.siamois.domain.models.relation.RelationEndKind.RECORDING_UNIT, true, phaseId);
    }

    /**
     * Recording units whose own geometry is set.
     *
     * @return the specification
     */
    @NonNull
    public static Specification<RecordingUnit> hasGeometry() {
        return (root, query, cb) -> cb.isNotNull(root.get("geom"));
    }

    /**
     * Recording units with a non-blank answer to the additional text field {@code fieldId} (a geometry
     * field's WKT or EWKT, for one). An {@code EXISTS} subquery, compatible with every sort.
     *
     * @param fieldId the additional field
     * @return the specification
     */
    @NonNull
    public static Specification<RecordingUnit> hasTextAnswerTo(long fieldId) {
        return (root, query, cb) -> {
            Subquery<Integer> answers = query.subquery(Integer.class);
            Root<CustomFieldAnswerText> answer = answers.from(CustomFieldAnswerText.class);
            answers.select(cb.literal(1)).where(
                    cb.equal(answer.get("formConfigAnswer").get("recordingUnit"), root),
                    cb.equal(answer.get("customField").get("id"), fieldId),
                    cb.notEqual(cb.trim(answer.get("value")), ""));
            return cb.exists(answers);
        };
    }

}
