package fr.siamois.domain.services.form;

import fr.siamois.domain.models.form.customfield.CustomField;
import fr.siamois.domain.models.form.customfield.actionunit.CustomFieldSelectOneActionUnit;
import fr.siamois.domain.models.form.customfield.spatialunit.CustomFieldSelectMultipleSpatialUnit;
import fr.siamois.domain.models.form.customfield.spatialunit.CustomFieldSelectMultipleSpatialUnitTree;
import fr.siamois.domain.models.form.customfield.spatialunit.CustomFieldSelectOneSpatialUnit;
import fr.siamois.domain.models.relation.RelationEndKind;
import fr.siamois.infrastructure.database.repositories.relation.RelationTreeQueries;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import org.hibernate.Hibernate;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/**
 * The answers of the reference fields (a project, a place or several places picked on a form), on {@code relation_link}:
 * each such field is the source of its own simple relation, with no field on the target side, whose links start at the
 * record (a unit, a find, a phase, a container, a document or a study) that answers. The field keeps its type; the
 * picked order is the order of the links. A field created later gets its definition at its first write.
 * <p>
 * The answers are written without the permission and rule checks of the relation editor: the form already holds the
 * record's edit permission, and the place a user picks is the choice of the form.
 */
@Component
@RequiredArgsConstructor
public class ReferenceAnswerLinks {

    private static final String FIELD = "field";

    /** The institution and the project of the record that answers, one fixed query per kind of record. */
    private static final Map<RelationEndKind, String> SCOPE_SQL = Map.of(
            RelationEndKind.RECORDING_UNIT, scopeSql("recording_unit", "recording_unit_id"),
            RelationEndKind.SPECIMEN, scopeSql("specimen", "specimen_id"),
            RelationEndKind.PHASE, scopeSql("phase", "phase_id"),
            RelationEndKind.CONTAINER, scopeSql("container", "container_id"),
            RelationEndKind.DOCUMENT, scopeSql("siamois_document", "document_id"),
            RelationEndKind.STUDY, scopeSql("study", "study_id"));

    private static String scopeSql(String table, String idColumn) {
        return "SELECT fk_institution_id, fk_action_unit_id FROM public." + table + " WHERE " + idColumn + " = :id";
    }

    private static final String REFERENCE_TYPES = "('SELECT_ONE_ACTION_UNIT', 'SELECT_ONE_SPATIAL_UNIT', "
            + "'SELECT_MULTIPLE_SPATIAL_UNIT', 'SELECT_MULTIPLE_SPATIAL_UNIT_TREE')";

    @PersistenceContext
    private EntityManager entityManager;

    private final RelationTreeQueries treeQueries;

    /** Whether the answers of the field are links: a custom field of a place or project reference type. */
    public static boolean isReferenceField(CustomField field) {
        if (field == null || Boolean.TRUE.equals(field.getIsSystemField())) return false;
        Object real = Hibernate.unproxy(field);
        return real instanceof CustomFieldSelectOneActionUnit || real instanceof CustomFieldSelectOneSpatialUnit
                || real instanceof CustomFieldSelectMultipleSpatialUnit || real instanceof CustomFieldSelectMultipleSpatialUnitTree;
    }

    /** What the field points at. */
    public static RelationEndKind targetKindOf(CustomField field) {
        return Hibernate.unproxy(field) instanceof CustomFieldSelectOneActionUnit
                ? RelationEndKind.ACTION_UNIT : RelationEndKind.SPATIAL_UNIT;
    }

    /** Makes the picks of {@code field} for the record exactly {@code targetIds}, in this order. */
    public void write(CustomField field, RelationEndKind ownerKind, long ownerId, Collection<Long> targetIds) {
        RelationEndKind targetKind = targetKindOf(field);
        long definition = definitionOf(field.getId(), targetKind);
        List<?> scope = entityManager.createNativeQuery(SCOPE_SQL.get(ownerKind))
                .setParameter("id", ownerId).getResultList();
        if (scope.isEmpty()) return;
        Object[] row = (Object[]) scope.get(0);
        treeQueries.replaceChildrenUnchecked(definition, ownerKind, targetKind, ownerId, new LinkedHashSet<>(targetIds),
                ((Number) row[0]).longValue(), row[1] == null ? null : ((Number) row[1]).longValue());
    }

    private long definitionOf(Long fieldId, RelationEndKind targetKind) {
        Object id = entityManager.createNativeQuery("SELECT public.ensure_reference_field_definition(:field, :kind)")
                .setParameter(FIELD, fieldId).setParameter("kind", targetKind.name()).getSingleResult();
        return ((Number) id).longValue();
    }

    /** The picks of one record: {@code fieldId -> target ids}, in the picked order. */
    public Map<Long, List<Long>> read(RelationEndKind ownerKind, long ownerId) {
        return read(ownerKind, List.of(ownerId), null).getOrDefault(ownerId, Map.of());
    }

    /**
     * The picks of several records, in one query: {@code ownerId -> fieldId -> target ids}, in the picked order.
     *
     * @param fieldIds the fields to read, or null for every reference field
     */
    public Map<Long, Map<Long, List<Long>>> read(RelationEndKind ownerKind, Collection<Long> ownerIds, Collection<Long> fieldIds) {
        Map<Long, Map<Long, List<Long>>> out = new HashMap<>();
        if (ownerIds == null || ownerIds.isEmpty() || (fieldIds != null && fieldIds.isEmpty())) return out;
        String sql = "SELECT l.source_id, d.fk_source_field_id, l.target_id FROM relation_link l "
                + "JOIN relation_definition d ON d.relation_definition_id = l.fk_relation_definition_id "
                + "JOIN custom_field f ON f.custom_field_id = d.fk_source_field_id "
                + "WHERE l.source_kind = :kind AND l.source_id IN (:owners) AND NOT f.is_system_field "
                + "AND f.answer_type IN " + REFERENCE_TYPES
                + (fieldIds == null ? "" : " AND d.fk_source_field_id IN (:fields)") + " ORDER BY l.relation_link_id";
        var query = entityManager.createNativeQuery(sql).setParameter("kind", ownerKind.name())
                .setParameter("owners", new ArrayList<>(ownerIds));
        if (fieldIds != null) query.setParameter("fields", new ArrayList<>(fieldIds));
        for (Object raw : query.getResultList()) {
            Object[] row = (Object[]) raw;
            out.computeIfAbsent(((Number) row[0]).longValue(), k -> new HashMap<>())
                    .computeIfAbsent(((Number) row[1]).longValue(), k -> new ArrayList<>())
                    .add(((Number) row[2]).longValue());
        }
        return out;
    }

    /** Drops the links and the definition of a field that is deleted. */
    public void forget(long fieldId) {
        entityManager.createNativeQuery("DELETE FROM relation_link WHERE fk_relation_definition_id IN "
                + "(SELECT relation_definition_id FROM relation_definition WHERE fk_source_field_id = :field "
                + "AND fk_target_field_id IS NULL)").setParameter(FIELD, fieldId).executeUpdate();
        entityManager.createNativeQuery("DELETE FROM relation_definition WHERE fk_source_field_id = :field "
                + "AND fk_target_field_id IS NULL").setParameter(FIELD, fieldId).executeUpdate();
    }

    /** How many records of the project answer the field. */
    public long countAnswers(long fieldId, long projectId) {
        return ((Number) entityManager.createNativeQuery("SELECT count(DISTINCT l.source_kind || l.source_id) FROM relation_link l "
                        + "JOIN relation_definition d ON d.relation_definition_id = l.fk_relation_definition_id "
                        + "WHERE d.fk_source_field_id = :field AND l.fk_action_unit_id = :project")
                .setParameter(FIELD, fieldId).setParameter("project", projectId).getSingleResult()).longValue();
    }
}
