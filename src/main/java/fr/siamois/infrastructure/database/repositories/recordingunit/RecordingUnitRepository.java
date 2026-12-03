package fr.siamois.infrastructure.database.repositories.recordingunit;


import fr.siamois.domain.models.institution.Institution;
import fr.siamois.domain.models.recordingunit.RecordingUnit;
import jakarta.transaction.Transactional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.CrudRepository;
import org.springframework.data.repository.history.RevisionRepository;
import org.springframework.data.repository.query.Param;
import org.springframework.lang.NonNull;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;

@Repository
public interface RecordingUnitRepository extends CrudRepository<RecordingUnit, Long>, RevisionRepository<RecordingUnit, Long, Long>, JpaSpecificationExecutor<RecordingUnit> {

    @Query("SELECT COUNT(s) FROM Specimen s WHERE s.recordingUnit.id = :recordingUnitId")
    Long countSpecimensByRecordingUnitId(@Param("recordingUnitId") Long recordingUnitId);

    /** The unit's stratigraphic links (order and synchrony), at either end. */
    @Query(nativeQuery = true, value = """
            SELECT COUNT(*) FROM relation_link l
            JOIN relation_definition d ON d.relation_definition_id = l.fk_relation_definition_id
             AND d.fk_source_field_id IN (-328, -330)
            WHERE (l.source_kind = 'RECORDING_UNIT' AND l.source_id = :recordingUnitId)
               OR (l.target_kind = 'RECORDING_UNIT' AND l.target_id = :recordingUnitId)
            """)
    long countStratigraphicRelationshipsByRecordingUnitId(@Param("recordingUnitId") Long recordingUnitId);
    @Query("SELECT r.id as id, COUNT(s) as cnt FROM RecordingUnit r LEFT JOIN r.specimenList s WHERE r.id IN :ids GROUP BY r.id")
    List<Object[]> countSpecimensByIds(@Param("ids") List<Long> ids);

    @Query("SELECT r.spatialUnit.id as id, COUNT(r) as cnt FROM RecordingUnit r WHERE r.spatialUnit.id IN :ids GROUP BY r.spatialUnit.id")
    List<Object[]> countBySpatialUnitIds(@Param("ids") List<Long> ids);

    /**
     * The geometry of each given unit as GeoJSON in WGS84 (for the map view), whatever SRID it was
     * stored in — PostGIS reprojects from the geometry's own SRID, which is never rewritten. Units
     * with no geometry, no SRID (0) or an SRID absent from spatial_ref_sys are left out: their
     * coordinates can't be placed on a map without guessing the system.
     */
    @Query(value = """
        SELECT ru.recording_unit_id, ST_AsGeoJSON(ST_Transform(ru.geom, 4326))
        FROM recording_unit ru
        WHERE ru.recording_unit_id IN (:ids)
          AND ru.geom IS NOT NULL
          AND ST_SRID(ru.geom) IN (SELECT srid FROM spatial_ref_sys)
        """, nativeQuery = true)
    List<Object[]> findGeoJsonWgs84ByIds(@Param("ids") Collection<Long> ids);

    /**
     * The answer of each given unit to an additional geometry field, as GeoJSON in WGS84 (the map view
     * by that column): the answer's text is read as WKT or EWKT and reprojected by PostGIS
     * ({@code geojson_wgs84_or_null}). Units whose answer is empty, unreadable, without SRID or with an
     * unknown one are left out, like {@link #findGeoJsonWgs84ByIds}.
     */
    @Query(value = """
        SELECT ranked.unit_id, ranked.geojson FROM (
            SELECT fca.fk_recording_unit_id AS unit_id, geojson_wgs84_or_null(cfa.value_as_text) AS geojson
            FROM form_config_answer fca
            JOIN custom_field_answer cfa ON cfa.fk_form_config_answer_id = fca.form_config_answer_id
            WHERE fca.fk_recording_unit_id IN (:ids)
              AND cfa.fk_custom_field_id = :fieldId
              AND cfa.value_as_text IS NOT NULL
        ) ranked
        WHERE ranked.geojson IS NOT NULL
        """, nativeQuery = true)
    List<Object[]> findAnswerGeoJsonWgs84ByIds(@Param("ids") Collection<Long> ids, @Param("fieldId") long fieldId);

    @Query(value = """
        SELECT ru_id, COUNT(*) FROM (
            SELECT l.source_id AS ru_id FROM relation_link l
            JOIN relation_definition d ON d.relation_definition_id = l.fk_relation_definition_id AND d.fk_source_field_id IN (-328, -330)
            WHERE l.source_kind = 'RECORDING_UNIT' AND l.source_id IN (:ids)
            UNION ALL
            SELECT l.target_id AS ru_id FROM relation_link l
            JOIN relation_definition d ON d.relation_definition_id = l.fk_relation_definition_id AND d.fk_source_field_id IN (-328, -330)
            WHERE l.target_kind = 'RECORDING_UNIT' AND l.target_id IN (:ids)
        ) sub GROUP BY ru_id
        """, nativeQuery = true)
    List<Object[]> countRelationshipsByIds(@Param("ids") List<Long> ids);

    long countByIdIn(Collection<Long> ids);

    /**
     * Parent/child edges of a whole page of units in a single query, for in-memory grouping — avoids
     * one {@link #findParentsOf} call per row.
     */
    @Query(value = """
        SELECT h.fk_child_id AS owner_id, h.fk_parent_id AS related_id
        FROM recording_unit_hierarchy h
        WHERE h.fk_child_id IN (:childIds)
        """, nativeQuery = true)
    List<Object[]> findParentEdges(@Param("childIds") Collection<Long> childIds);

    /**
     * Parent/child edges of a whole page of units in a single query, for in-memory grouping — avoids
     * one {@link #findChildrensOf} call per row.
     */
    @Query(value = """
        SELECT h.fk_parent_id AS owner_id, h.fk_child_id AS related_id
        FROM recording_unit_hierarchy h
        WHERE h.fk_parent_id IN (:parentIds)
        """, nativeQuery = true)
    List<Object[]> findChildEdges(@Param("parentIds") Collection<Long> parentIds);

    /** How many units are below {@code unitId}, at any depth (each counted once, however many routes lead to it). */
    @Query(value = """
        WITH RECURSIVE below(id) AS (
            SELECT h.fk_child_id FROM recording_unit_hierarchy h WHERE h.fk_parent_id = :unitId
            UNION
            SELECT h.fk_child_id FROM recording_unit_hierarchy h JOIN below b ON h.fk_parent_id = b.id
        )
        SELECT COUNT(*) FROM below
        """, nativeQuery = true)
    long countDescendants(@Param("unitId") Long unitId);

    /** Same, counting only the units in {@code ids} (the matches of a search). */
    @Query(value = """
        WITH RECURSIVE below(id) AS (
            SELECT h.fk_child_id FROM recording_unit_hierarchy h WHERE h.fk_parent_id = :unitId
            UNION
            SELECT h.fk_child_id FROM recording_unit_hierarchy h JOIN below b ON h.fk_parent_id = b.id
        )
        SELECT COUNT(*) FROM below WHERE id IN (:ids)
        """, nativeQuery = true)
    long countDescendantsAmong(@Param("unitId") Long unitId, @Param("ids") Collection<Long> ids);

    @Query(value = """
        SELECT h.fk_child_id, COUNT(*)
        FROM recording_unit_hierarchy h
        WHERE h.fk_child_id IN (:ids)
        GROUP BY h.fk_child_id
        """, nativeQuery = true)
    List<Object[]> countParentsByIds(@Param("ids") Collection<Long> ids);

    @Query(value = """
        SELECT h.fk_parent_id, COUNT(*)
        FROM recording_unit_hierarchy h
        WHERE h.fk_parent_id IN (:ids)
        GROUP BY h.fk_parent_id
        """, nativeQuery = true)
    List<Object[]> countChildrenByIds(@Param("ids") Collection<Long> ids);

    @Query(
            value = "UPDATE recording_unit SET fk_type = :type WHERE recording_unit.recording_unit_id IN (:ids)",
            nativeQuery = true
    )
    @Modifying
    int updateTypeByIds(@Param("type") Long type, @Param("ids") List<Long> ids);

    List<RecordingUnit> findAllByActionUnitId(Long actionUnitId);

    long countByActionUnit_Id(Long actionUnitId);

    @Modifying
    @Transactional
    @Query(nativeQuery = true, value = "DELETE FROM recording_unit_contributors WHERE fk_recording_unit_id = :recordingUnitId")
    void deleteContributorLinksForRecordingUnit(@Param("recordingUnitId") Long recordingUnitId);

    List<RecordingUnit> findByActionUnitIdAndFullIdentifierContainingIgnoreCaseOrderByFullIdentifierAsc(Long actionUnitId, String query, org.springframework.data.domain.Pageable pageable);


    /**
     * Returns the maximum identifier given to a recording unit in the context of an action unit
     *
     * @return The max identifier
     */
    @Query(
            nativeQuery = true,
            value = "SELECT MAX(ru.identifier) " +
                    "FROM recording_unit ru where ru.fk_action_unit_id = :actionUnitId"
    )
    Integer findMaxUsedIdentifierByAction(Long actionUnitId);


    @Query(
            nativeQuery = true,
            value = "SELECT ru.* FROM recording_unit ru " +
                    "WHERE ru.fk_ark_id IS NULL AND ru.fk_institution_id = :institutionId"
    )
    List<RecordingUnit> findAllWithoutArkOfInstitution(Long institutionId);

    long countByCreatedByInstitutionId(Long institutionId);

    /**
     * Bulk version of {@link #countByCreatedByInstitutionId} : recording unit count per institution, in
     * one query instead of one per institution — used to render an institution list page's recording unit
     * count column without an N+1.
     */
    @Query("""
            SELECT ru.createdByInstitution.id, COUNT(ru)
            FROM RecordingUnit ru
            WHERE ru.createdByInstitution.id IN :institutionIds
            GROUP BY ru.createdByInstitution.id
            """)
    List<Object[]> countByCreatedByInstitutionIds(@Param("institutionIds") Collection<Long> institutionIds);

    Optional<RecordingUnit> findByIdentifierAndCreatedByInstitution(Integer identifier, Institution institution);

    @Query(
            value = "SELECT ru.* " +
                    "FROM recording_unit ru " +
                    "JOIN institution i ON ru.fk_institution_id = i.institution_id " +
                    "WHERE ru.full_identifier = :fullIdentifier " +
                    "AND i.identifier = :institutionIdentifier",
            nativeQuery = true
    )
    Optional<RecordingUnit> findByFullIdentifierAndInstitutionIdentifier(
            @Param("fullIdentifier") String fullIdentifier,
            @Param("institutionIdentifier") String institutionIdentifier
    );

    Optional<RecordingUnit> findByFullIdentifier(@NonNull String fullIdentifier);

    @Query(
            value = "SELECT ru.* FROM recording_unit ru " +
                    "JOIN institution i ON ru.fk_institution_id = i.institution_id " +
                    "WHERE ru.full_identifier = :fullIdentifier " +
                    "AND i.institution_id IN :institutionIds " +
                    "LIMIT 1",
            nativeQuery = true
    )
    Optional<RecordingUnit> findFirstByFullIdentifierAndInstitutionIdIn(
            @Param("fullIdentifier") String fullIdentifier,
            @Param("institutionIds") Set<Long> institutionIds
    );

    @Query(
            nativeQuery = true,
            value = "WITH ranked_labels AS ( " +
                    "    SELECT " +
                    "        l.fk_concept_id, " +
                    "        l.label_value, " +
                    "        l.lang_code, " +
                    "        ROW_NUMBER() OVER ( " +
                    "            PARTITION BY l.fk_concept_id " +
                    "            ORDER BY  " +
                    "                CASE  " +
                    "                    WHEN l.lang_code = :langCode THEN 1 " +
                    "                    WHEN l.lang_code = 'en' THEN 2 " +
                    "                    ELSE 3 " +
                    "                END " +
                    "        ) AS rank " +
                    "    FROM label l " +
                    ") " +
                    "SELECT " +
                    "    ru.*, " +
                    "    rl.label_value AS c_label " +
                    "FROM recording_unit ru " +
                    "LEFT JOIN concept c ON ru.fk_type = c.concept_id " +
                    "LEFT JOIN recording_unit_hierarchy ruh ON ru.recording_unit_id = ruh.fk_child_id " +
                    "LEFT JOIN ranked_labels rl ON c.concept_id = rl.fk_concept_id AND rl.rank = 1 " +
                    "WHERE ruh.fk_parent_id = :parentId " +
                    "  AND (CAST(:fullIdentifier AS TEXT) IS NULL OR LOWER(ru.full_identifier) LIKE LOWER(CONCAT('%', CAST(:fullIdentifier AS TEXT), '%'))) " +
                    "  AND (CAST(:typeIds AS BIGINT[]) IS NULL OR ru.fk_type IN (:typeIds)) " +
                    "  AND (CAST(:global AS TEXT) IS NULL OR LOWER(ru.full_identifier) LIKE LOWER(CONCAT('%', CAST(:global AS TEXT), '%'))  " +
                    "                                     OR LOWER(rl.label_value) LIKE LOWER(CONCAT('%', CAST(:global AS TEXT), '%'))) ",
            countQuery = "WITH ranked_labels AS ( " +
                    "    SELECT " +
                    "        l.fk_concept_id, " +
                    "        l.label_value, " +
                    "        l.lang_code, " +
                    "        ROW_NUMBER() OVER ( " +
                    "            PARTITION BY l.fk_concept_id " +
                    "            ORDER BY  " +
                    "                CASE  " +
                    "                    WHEN l.lang_code = :langCode THEN 1 " +
                    "                    WHEN l.lang_code = 'en' THEN 2 " +
                    "                    ELSE 3 " +
                    "                END " +
                    "        ) AS rank " +
                    "    FROM label l " +
                    ") " +
                    "SELECT " +
                    "    ru.*, " +
                    "    rl.label_value AS c_label " +
                    "FROM recording_unit ru " +
                    "LEFT JOIN concept c ON ru.fk_type = c.concept_id " +
                    "LEFT JOIN recording_unit_hierarchy ruh ON ru.recording_unit_id = ruh.fk_child_id " +
                    "LEFT JOIN ranked_labels rl ON c.concept_id = rl.fk_concept_id AND rl.rank = 1 " +
                    "WHERE ruh.fk_parent_id = :parentId " +
                    "  AND (CAST(:fullIdentifier AS TEXT) IS NULL OR LOWER(ru.full_identifier) LIKE LOWER(CONCAT('%', CAST(:fullIdentifier AS TEXT), '%'))) " +
                    "  AND (CAST(:typeIds AS BIGINT[]) IS NULL OR ru.fk_type IN (:typeIds)) " +
                    "  AND (CAST(:global AS TEXT) IS NULL OR LOWER(ru.full_identifier) LIKE LOWER(CONCAT('%', CAST(:global AS TEXT), '%'))  " +
                    "                                     OR LOWER(rl.label_value) LIKE LOWER(CONCAT('%', CAST(:global AS TEXT), '%'))) "
    )
    Page<RecordingUnit> findAllByParentAndByFullIdentifierContainingAndByTypesAndByGlobalContaining(@Param("parentId") Long parentId,
                                                                                                         @Param("fullIdentifier") String fullIdentifier,
                                                                                                         @Param("typeIds") Long[] typeIds,
                                                                                                         @Param("global") String global,
                                                                                                         @Param("langCode") String langCode,
                                                                                                         Pageable pageable);

    @Query(
            value = "SELECT ru.* " +
                    "FROM recording_unit ru " +
                    "JOIN action_unit au ON ru.fk_action_unit_id = au.action_unit_id " +
                    "WHERE ru.full_identifier = :fullIdentifier " +
                    "AND ru.fk_institution_id = :institutionId " +
                    "AND au.full_identifier = :actionUnitFullIdentifier",
            nativeQuery = true
    )
    Optional<RecordingUnit> findByFullIdentifierAndInstitutionIdAndActionUnitFullIdentifier(
            @Param("fullIdentifier") String fullIdentifier,
            @Param("institutionId") Long institutionId,
            @Param("actionUnitFullIdentifier") String actionUnitFullIdentifier
    );

    @Query(
            value = "SELECT ru.* " +
                    "FROM recording_unit ru " +
                    "JOIN action_unit au ON ru.fk_action_unit_id = au.action_unit_id " +
                    "WHERE ru.full_identifier IN (:fullIdentifiers) " +
                    "AND ru.fk_institution_id = :institutionId " +
                    "AND au.full_identifier = :actionUnitFullIdentifier",
            nativeQuery = true
    )
    List<RecordingUnit> findAllByFullIdentifierInAndInstitutionIdAndActionUnitFullIdentifier(
            @Param("fullIdentifiers") Collection<String> fullIdentifiers,
            @Param("institutionId") Long institutionId,
            @Param("actionUnitFullIdentifier") String actionUnitFullIdentifier
    );


    @Query(
            value = "SELECT COUNT(*) FROM recording_unit WHERE fk_spatial_unit_id = :spatialUnitId",
            nativeQuery = true
    )
    Integer countBySpatialContext(@Param("spatialUnitId") Long spatialUnitId);

    @Query(
            value = "SELECT COUNT(*) FROM recording_unit WHERE fk_action_unit_id = :actionUnitId",
            nativeQuery = true
    )
    Integer countByActionContext(@Param("actionUnitId") Long actionUnitId);

    @Query("select ru.actionUnit.id, count(ru) from RecordingUnit ru where ru.actionUnit.id in :ids group by ru.actionUnit.id")
    List<Object[]> countRecordingUnitsGroupedByActionUnitIds(@Param("ids") List<Long> ids);

    @Query(value = """
    SELECT ru.*
    FROM recording_unit ru
    WHERE ru.fk_institution_id = :institutionId
      AND NOT EXISTS (
          SELECT 1
          FROM recording_unit_hierarchy h
          WHERE h.fk_child_id = ru.recording_unit_id
      )
    ORDER BY ru.creation_time DESC, ru.recording_unit_id DESC
    """, nativeQuery = true)
    List<RecordingUnit> findRootsByInstitution(@Param("institutionId") Long institutionId);

    @Query(value = """
    SELECT ru.*
    FROM recording_unit ru
    JOIN recording_unit_hierarchy h
      ON h.fk_child_id = ru.recording_unit_id
    WHERE ru.fk_institution_id = :institutionId
      AND h.fk_parent_id = :parentId
    ORDER BY ru.creation_time DESC, ru.recording_unit_id DESC
    """, nativeQuery = true)
    List<RecordingUnit> findChildrenByParentAndInstitution(@Param("parentId") Long parentId,
                                                           @Param("institutionId") Long institutionId);

    @Query(
            nativeQuery = true,
            value = "SELECT DISTINCT su.* FROM recording_unit su " +
                    "JOIN recording_unit_hierarchy sh ON sh.fk_parent_id = su.recording_unit_id " +
                    "WHERE sh.fk_child_id = :recordingUnitId"
    )
    Set<RecordingUnit> findParentsOf(Long recordingUnitId);


    @Query(value = """
    SELECT ru.*
    FROM recording_unit ru
    WHERE ru.fk_action_unit_id = :actionId
      AND NOT EXISTS (
          SELECT 1
          FROM recording_unit_hierarchy h
          WHERE h.fk_child_id = ru.recording_unit_id
      )
    ORDER BY ru.creation_time DESC, ru.recording_unit_id DESC
    """, nativeQuery = true)
    List<RecordingUnit> findRootsByAction(@Param("actionId") Long actionId);


    @NonNull
    List<RecordingUnit> findByFullIdentifierAndActionUnitId(String fullIdentifier, Long actionUnitId);

    @Query(value = """
    SELECT COUNT(1) > 0
    FROM recording_unit ru
    JOIN recording_unit_hierarchy h ON h.fk_child_id = ru.recording_unit_id
    WHERE ru.fk_institution_id = :institutionId
      AND h.fk_parent_id = :parentId
    """, nativeQuery = true)
    boolean existsChildrenByParentAndInstitution(@Param("parentId") Long parentId,
                                                 @Param("institutionId") Long institutionId);

    @Query(value = """
    SELECT COUNT(1) > 0
    FROM recording_unit ru
    WHERE ru.fk_institution_id = :institutionId
      AND NOT EXISTS (
          SELECT 1
          FROM recording_unit_hierarchy h
          WHERE h.fk_child_id = ru.recording_unit_id
      )
    """, nativeQuery = true)
    boolean existsRootChildrenByInstitution(@Param("institutionId") Long institutionId);

    @Query(value = """
    SELECT COUNT(1) > 0
    FROM recording_unit ru
    WHERE ru.fk_action_unit_id = :actionId
      AND NOT EXISTS (
          SELECT 1
          FROM recording_unit_hierarchy h
          WHERE h.fk_child_id = ru.recording_unit_id
      )
    """, nativeQuery = true)
    boolean existsRootChildrenByAction(Long actionId);

    Optional<RecordingUnit> findFirstByActionUnitIdAndCreationTimeAfterOrderByCreationTimeAsc(
            Long actionUnitId,
            OffsetDateTime createdAt);

    Optional<RecordingUnit> findFirstByActionUnitIdAndCreationTimeBeforeOrderByCreationTimeDesc(
            Long actionUnitId,
            OffsetDateTime createdAt);

    Optional<RecordingUnit> findFirstByActionUnitIdOrderByCreationTimeAsc(Long actionUnitId);  // oldest

    Optional<RecordingUnit> findFirstByActionUnitIdOrderByCreationTimeDesc(Long actionUnitId);

    @Query(nativeQuery = true, value = """
    SELECT ru.*
    FROM recording_unit ru
    JOIN recording_unit_hierarchy ruh ON ru.recording_unit_id = ruh.fk_child_id
    WHERE ruh.fk_parent_id = :parentRecordingUnitId
""")
    List<RecordingUnit> findChildrensOf(Long parentRecordingUnitId);

    @Query(value = """
            WITH RECURSIVE ascend(id) AS (
                SELECT seed FROM unnest(CAST(:seedIds AS BIGINT[])) AS seed
                UNION
                SELECT h.fk_parent_id
                FROM recording_unit_hierarchy h JOIN ascend a ON h.fk_child_id = a.id
            )
            SELECT id FROM ascend
            """, nativeQuery = true)
    List<Long> findAncestorClosure(@Param("seedIds") Long[] seedIds);

    /** Among {@code parentIds}, those having at least one child (the tree's expand arrows). */
    @Query(nativeQuery = true, value = """
            SELECT DISTINCT h.fk_parent_id
            FROM recording_unit_hierarchy h
            WHERE h.fk_parent_id IN (:parentIds)
            """)
    List<Long> findParentIdsHavingChildren(@Param("parentIds") java.util.Collection<Long> parentIds);

    /** Same, counting only the children in {@code childIds} (a search keeps the matches and their ancestors). */
    @Query(nativeQuery = true, value = """
            SELECT DISTINCT h.fk_parent_id
            FROM recording_unit_hierarchy h
            WHERE h.fk_parent_id IN (:parentIds)
              AND h.fk_child_id IN (:childIds)
            """)
    List<Long> findParentIdsHavingChildrenAmong(@Param("parentIds") java.util.Collection<Long> parentIds,
                                                @Param("childIds") java.util.Collection<Long> childIds);


    @Query("SELECT ru FROM RecordingUnit ru " +
            "WHERE ru.actionUnit.id = :actionUnitId " +
            "AND ru.fullIdentifier LIKE CONCAT(:fullIdentifier, '%') " +
            "ORDER BY ru.fullIdentifier ASC " +
            "LIMIT :limit")
    List<RecordingUnit> findByActionUnitIdAndFullIdentifierStartingWithLimited(Long actionUnitId, String fullIdentifier, int limit);
}
