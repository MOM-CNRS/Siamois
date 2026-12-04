package fr.siamois.infrastructure.database.repositories.relation;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * The stratigraphy of a whole project, for its Harris matrix: the stratigraphic links (order, synchrony) between its
 * recording units, the units they join, the units that contain those (up the hierarchy) and the places of the linked
 * units with the places above them. Every query reads the project's links itself, so no list of ids is sent back
 * and forth whatever the size of the project.
 */
@Repository
public class ProjectStratigraphyQueries {

    private static final String WITH_RECURSIVE = "WITH RECURSIVE ";
    private static final String PROJECT = "project";

    private static final String STRATIGRAPHIC = "l.fk_action_unit_id = :project "
            + "AND l.source_kind = 'RECORDING_UNIT' AND l.target_kind = 'RECORDING_UNIT' "
            + "AND d.fk_source_field_id IN (" + RelationField.Stratigraphy.ORDER_SOURCE_FIELD + ", "
            + RelationField.Stratigraphy.SYNCHRONY_FIELD + ")";

    /** The recording units that are an end of one of the project's stratigraphic links. */
    private static final String LINKED_CTE = "linked(id) AS ("
            + "SELECT l.source_id FROM relation_link l "
            + "JOIN relation_definition d ON d.relation_definition_id = l.fk_relation_definition_id WHERE " + STRATIGRAPHIC
            + " UNION SELECT l.target_id FROM relation_link l "
            + "JOIN relation_definition d ON d.relation_definition_id = l.fk_relation_definition_id WHERE " + STRATIGRAPHIC
            + ")";

    /** Each (child, parent) pair of the hierarchy above the linked units, up to the top. */
    private static final String ABOVE_CTE = "above(child_id, parent_id) AS ("
            + "SELECT h.target_id, h.source_id FROM relation_link h JOIN linked ON linked.id = h.target_id "
            + "WHERE h.fk_relation_definition_id IN " + RelationField.HIERARCHICAL_DEFINITIONS
            + " AND h.source_kind = 'RECORDING_UNIT' AND h.target_kind = 'RECORDING_UNIT' "
            + "UNION SELECT h.target_id, h.source_id FROM relation_link h JOIN above a ON h.target_id = a.parent_id "
            + "WHERE h.fk_relation_definition_id IN " + RelationField.HIERARCHICAL_DEFINITIONS
            + " AND h.source_kind = 'RECORDING_UNIT' AND h.target_kind = 'RECORDING_UNIT'"
            + ")";

    /** A stratigraphic link reads from the more recent unit (its source) to the older one; a synchronous one either way. */
    private static final String LINKS_SQL = "SELECT CASE WHEN d.fk_source_field_id = " + RelationField.Stratigraphy.SYNCHRONY_FIELD
            + " THEN 'synchronous' ELSE 'stratigraphy' END, l.source_id, l.target_id, l.fk_qualifier_concept_id, c.external_id, "
            + "l.uncertain FROM relation_link l "
            + "JOIN relation_definition d ON d.relation_definition_id = l.fk_relation_definition_id "
            + "LEFT JOIN concept c ON c.concept_id = l.fk_qualifier_concept_id "
            + "WHERE " + STRATIGRAPHIC + " ORDER BY l.relation_link_id";

    /** The place of the unit {@code ru}, read from relation_link. */
    private static final String UNIT_PLACE = "(SELECT l.target_id FROM relation_link l WHERE l.source_kind = 'RECORDING_UNIT' "
            + "AND l.source_id = ru.recording_unit_id AND l.target_kind = 'SPATIAL_UNIT' AND l.fk_relation_definition_id = "
            + "(SELECT d.relation_definition_id FROM relation_definition d WHERE d.fk_source_field_id = -304) LIMIT 1)";

    private static final String HIERARCHY_SQL = WITH_RECURSIVE + LINKED_CTE + ", " + ABOVE_CTE
            + " SELECT child_id, parent_id FROM above ORDER BY child_id, parent_id";

    /** The linked units and the units above them: the latter are flagged as not linked when they are only containers. */
    private static final String UNITS_SQL = WITH_RECURSIVE + LINKED_CTE + ", " + ABOVE_CTE + ", "
            + "wanted(id) AS (SELECT id FROM linked UNION SELECT parent_id FROM above) "
            + "SELECT ru.recording_unit_id, ru.full_identifier, ru.fk_type, ct.external_id, " + UNIT_PLACE + ", "
            + "EXISTS (SELECT 1 FROM linked WHERE linked.id = ru.recording_unit_id) "
            + "FROM recording_unit ru JOIN wanted ON wanted.id = ru.recording_unit_id "
            + "LEFT JOIN concept ct ON ct.concept_id = ru.fk_type "
            + "ORDER BY lower(ru.full_identifier) NULLS LAST, ru.recording_unit_id";

    /** The places of the linked units and every place above them, with the (child, parent) pairs between them. */
    private static final String PLACES_CTE = WITH_RECURSIVE + LINKED_CTE + ", "
            + "own(id) AS (SELECT DISTINCT l.target_id FROM relation_link l JOIN linked ON linked.id = l.source_id "
            + "WHERE l.source_kind = 'RECORDING_UNIT' AND l.target_kind = 'SPATIAL_UNIT' AND l.fk_relation_definition_id = (SELECT d.relation_definition_id "
            + "FROM relation_definition d WHERE d.fk_source_field_id = -304)), "
            + "up(child_id, parent_id) AS ("
            + "SELECT h.target_id, h.source_id FROM relation_link h JOIN own ON own.id = h.target_id "
            + "WHERE h.fk_relation_definition_id IN " + RelationField.HIERARCHICAL_DEFINITIONS
            + " AND h.source_kind = 'SPATIAL_UNIT' AND h.target_kind = 'SPATIAL_UNIT' "
            + "UNION SELECT h.target_id, h.source_id FROM relation_link h JOIN up ON h.target_id = up.parent_id "
            + "WHERE h.fk_relation_definition_id IN " + RelationField.HIERARCHICAL_DEFINITIONS
            + " AND h.source_kind = 'SPATIAL_UNIT' AND h.target_kind = 'SPATIAL_UNIT'), "
            + "places(id) AS (SELECT id FROM own UNION SELECT parent_id FROM up) ";

    private static final String PLACES_SQL = PLACES_CTE
            + "SELECT su.spatial_unit_id, su.name, su.fk_concept_type_id, ct.external_id FROM spatial_unit su "
            + "JOIN places ON places.id = su.spatial_unit_id LEFT JOIN concept ct ON ct.concept_id = su.fk_concept_type_id "
            + "ORDER BY lower(su.name), su.spatial_unit_id";

    private static final String PLACE_HIERARCHY_SQL = PLACES_CTE + "SELECT child_id, parent_id FROM up ORDER BY child_id, parent_id";

    @PersistenceContext
    private EntityManager entityManager;

    /** A stratigraphic link: {@code kind} is {@code stratigraphy} (from the more recent unit to the older) or {@code synchronous}. */
    public record LinkRow(String kind, long fromId, long toId, @Nullable Long conceptId, @Nullable String conceptExternalId,
                          boolean uncertain) {
    }

    /** A recording unit: {@code linked} when it is an end of a stratigraphic link, else only a container of one. */
    public record UnitRow(long id, @Nullable String label, @Nullable Long typeId, @Nullable String typeExternalId,
                          @Nullable Long placeId, boolean linked) {
    }

    public record PlaceRow(long id, @Nullable String label, @Nullable Long typeId, @Nullable String typeExternalId) {
    }

    /** A child and its parent, in the hierarchy of recording units or of places. */
    public record Pair(long childId, long parentId) {
    }

    @Transactional(readOnly = true)
    public List<LinkRow> links(long projectId) {
        return rows(LINKS_SQL, projectId).stream().map(cols -> new LinkRow((String) cols[0], number(cols[1]), number(cols[2]),
                nullableNumber(cols[3]), (String) cols[4], Boolean.TRUE.equals(cols[5]))).toList();
    }

    @Transactional(readOnly = true)
    public List<UnitRow> units(long projectId) {
        return rows(UNITS_SQL, projectId).stream().map(cols -> new UnitRow(number(cols[0]), (String) cols[1],
                nullableNumber(cols[2]), (String) cols[3], nullableNumber(cols[4]), Boolean.TRUE.equals(cols[5]))).toList();
    }

    @Transactional(readOnly = true)
    public List<Pair> unitHierarchy(long projectId) {
        return pairs(HIERARCHY_SQL, projectId);
    }

    @Transactional(readOnly = true)
    public List<PlaceRow> places(long projectId) {
        return rows(PLACES_SQL, projectId).stream().map(cols -> new PlaceRow(number(cols[0]), (String) cols[1],
                nullableNumber(cols[2]), (String) cols[3])).toList();
    }

    @Transactional(readOnly = true)
    public List<Pair> placeHierarchy(long projectId) {
        return pairs(PLACE_HIERARCHY_SQL, projectId);
    }

    private List<Pair> pairs(String sql, long projectId) {
        return rows(sql, projectId).stream().map(cols -> new Pair(number(cols[0]), number(cols[1]))).toList();
    }

    private List<Object[]> rows(String sql, long projectId) {
        return ((List<?>) entityManager.createNativeQuery(sql).setParameter(PROJECT, projectId).getResultList()).stream()
                .map(Object[].class::cast)
                .toList();
    }

    private static long number(Object value) {
        return ((Number) value).longValue();
    }

    @Nullable
    private static Long nullableNumber(Object value) {
        return value == null ? null : ((Number) value).longValue();
    }
}
