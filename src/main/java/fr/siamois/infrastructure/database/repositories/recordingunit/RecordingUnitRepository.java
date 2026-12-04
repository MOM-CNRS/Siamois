package fr.siamois.infrastructure.database.repositories.recordingunit;


import fr.siamois.domain.models.institution.Institution;
import fr.siamois.domain.models.recordingunit.RecordingUnit;
import jakarta.transaction.Transactional;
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

    @Query(nativeQuery = true, value = "SELECT COUNT(*) FROM relation_link l WHERE l.source_kind = 'RECORDING_UNIT' "
            + "AND l.target_kind = 'SPECIMEN' AND l.source_id = :recordingUnitId AND l.fk_relation_definition_id = "
            + "(SELECT d.relation_definition_id FROM relation_definition d WHERE d.fk_source_field_id = -326)")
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
    @Query(nativeQuery = true, value = "SELECT l.source_id AS id, COUNT(*) AS cnt FROM relation_link l "
            + "WHERE l.source_kind = 'RECORDING_UNIT' AND l.target_kind = 'SPECIMEN' AND l.source_id IN (:ids) "
            + "AND l.fk_relation_definition_id = "
            + "(SELECT d.relation_definition_id FROM relation_definition d WHERE d.fk_source_field_id = -326) "
            + "GROUP BY l.source_id")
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
            value = "SELECT COUNT(*) FROM relation_link l WHERE l.source_kind = 'RECORDING_UNIT' AND l.target_kind = 'SPATIAL_UNIT' AND l.target_id = :spatialUnitId AND l.fk_relation_definition_id = (SELECT d.relation_definition_id FROM relation_definition d WHERE d.fk_source_field_id = -304)",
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


    @NonNull
    List<RecordingUnit> findByFullIdentifierAndActionUnitId(String fullIdentifier, Long actionUnitId);

    Optional<RecordingUnit> findFirstByActionUnitIdAndCreationTimeAfterOrderByCreationTimeAsc(
            Long actionUnitId,
            OffsetDateTime createdAt);

    Optional<RecordingUnit> findFirstByActionUnitIdAndCreationTimeBeforeOrderByCreationTimeDesc(
            Long actionUnitId,
            OffsetDateTime createdAt);

    Optional<RecordingUnit> findFirstByActionUnitIdOrderByCreationTimeAsc(Long actionUnitId);  // oldest

    Optional<RecordingUnit> findFirstByActionUnitIdOrderByCreationTimeDesc(Long actionUnitId);


    @Query("SELECT ru FROM RecordingUnit ru " +
            "WHERE ru.actionUnit.id = :actionUnitId " +
            "AND ru.fullIdentifier LIKE CONCAT(:fullIdentifier, '%') " +
            "ORDER BY ru.fullIdentifier ASC " +
            "LIMIT :limit")
    List<RecordingUnit> findByActionUnitIdAndFullIdentifierStartingWithLimited(Long actionUnitId, String fullIdentifier, int limit);
}
