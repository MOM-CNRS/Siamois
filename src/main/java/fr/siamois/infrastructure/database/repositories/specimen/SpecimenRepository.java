package fr.siamois.infrastructure.database.repositories.specimen;

import fr.siamois.domain.models.institution.Institution;
import fr.siamois.domain.models.specimen.Specimen;
import jakarta.validation.constraints.NotNull;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.history.RevisionRepository;
import org.springframework.data.repository.query.Param;

import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;


public interface SpecimenRepository extends JpaRepository<Specimen, Long>, RevisionRepository<Specimen, Long, Long>, JpaSpecificationExecutor<Specimen>, SpecimenRepositoryCustom {
    List<Specimen> findAllByArkIsNullAndCreatedByInstitution(@NotNull Institution createdByInstitution);

    List<Specimen> findByActionUnitIdAndFullIdentifier(Long actionUnitId, String fullIdentifier);

    /** Tout le mobilier d'un projet — lecture pour l'export. */
    List<Specimen> findAllByActionUnitId(Long actionUnitId);

    <T> Optional<T> findById(Long id, Class<T> type);

    long countByCreatedByInstitution(Institution institution);

    /**
     * Returns the maximum identifier given to a SPECIMEN in the context of an RECORDING UNIT
     *
     * @return The max identifier
     */
    @Query(
            nativeQuery = true,
            value = "SELECT MAX(s.identifier) " +
                    "FROM specimen s JOIN relation_link l ON l.target_kind = 'SPECIMEN' AND l.target_id = s.specimen_id "
                    + "AND l.source_kind = 'RECORDING_UNIT' AND l.source_id = :recordingUnitId "
                    + "AND l.fk_relation_definition_id = (SELECT d.relation_definition_id FROM relation_definition d "
                    + "WHERE d.fk_source_field_id = -326)"
    )
    Integer findMaxUsedIdentifierByRecordingUnit(Long recordingUnitId);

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
                    "    s.*, " + Specimen.STORAGE_PLACE_COLUMN + ", " +
                    "    rl.label_value AS c_label " +
                    "FROM specimen s " +
                    "LEFT JOIN concept c ON s.fk_specimen_type = c.concept_id " +
                    "LEFT JOIN ranked_labels rl ON c.concept_id = rl.fk_concept_id AND rl.rank = 1 " +
                    "WHERE s.fk_institution_id = :institutionId " +
                    "  AND (CAST(:fullIdentifier AS TEXT) IS NULL OR LOWER(s.full_identifier) LIKE LOWER(CONCAT('%', CAST(:fullIdentifier AS TEXT), '%'))) " +
                    "  AND (CAST(:typeIds AS BIGINT[]) IS NULL OR s.fk_specimen_type IN (:typeIds)) " +
                    "  AND (CAST(:global AS TEXT) IS NULL OR LOWER(s.full_identifier) LIKE LOWER(CONCAT('%', CAST(:global AS TEXT), '%'))  " +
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
                    "    count(s) " +
                    "FROM specimen s " +
                    "LEFT JOIN concept c ON s.fk_specimen_type = c.concept_id " +
                    "LEFT JOIN ranked_labels rl ON c.concept_id = rl.fk_concept_id AND rl.rank = 1 " +
                    "WHERE s.fk_institution_id = :institutionId " +
                    "  AND (CAST(:fullIdentifier AS TEXT) IS NULL OR LOWER(s.full_identifier) LIKE LOWER(CONCAT('%', CAST(:fullIdentifier AS TEXT), '%'))) " +
                    "  AND (CAST(:typeIds AS BIGINT[]) IS NULL OR s.fk_specimen_type IN (:typeIds)) " +
                    "  AND (CAST(:global AS TEXT) IS NULL OR LOWER(s.full_identifier) LIKE LOWER(CONCAT('%', CAST(:global AS TEXT), '%'))  " +
                    "                                     OR LOWER(rl.label_value) LIKE LOWER(CONCAT('%', CAST(:global AS TEXT), '%'))) "
    )
    Page<Specimen> findAllByInstitutionAndByFullIdentifierContainingAndByTypesAndByGlobalContaining(
            @Param("institutionId") Long institutionId,
            @Param("fullIdentifier") String fullIdentifier,
            @Param("typeIds") Long[] typeIds,
            @Param("global") String global,
            @Param("langCode") String langCode,
            Pageable pageable);

    @Query(
            value = "UPDATE specimen SET fk_specimen_type = :type WHERE specimen.specimen_id IN (:ids)",
            nativeQuery = true
    )
    @Modifying
    int updateTypeByIds(@Param("type") Long type, @Param("ids") List<Long> ids);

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
                    "    s.*, " + Specimen.STORAGE_PLACE_COLUMN + ", " +
                    "    rl.label_value AS c_label " +
                    "FROM specimen s " +
                    "LEFT JOIN concept c ON s.fk_specimen_type = c.concept_id " +
                    "LEFT JOIN ranked_labels rl ON c.concept_id = rl.fk_concept_id AND rl.rank = 1 " +
                    "WHERE EXISTS (SELECT 1 FROM relation_link ol JOIN relation_link pl ON pl.source_kind = 'RECORDING_UNIT' AND pl.source_id = ol.source_id "+
                    "AND pl.target_kind = 'SPATIAL_UNIT' AND pl.fk_relation_definition_id = (SELECT d.relation_definition_id FROM relation_definition d WHERE d.fk_source_field_id = -304) "+
                    "WHERE ol.target_kind = 'SPECIMEN' AND ol.target_id = s.specimen_id AND ol.source_kind = 'RECORDING_UNIT' "+
                    "AND ol.fk_relation_definition_id = (SELECT d.relation_definition_id FROM relation_definition d WHERE d.fk_source_field_id = -326) AND pl.target_id = :spatialUnitId) " +
                    "  AND (CAST(:fullIdentifier AS TEXT) IS NULL OR LOWER(s.full_identifier) LIKE LOWER(CONCAT('%', CAST(:fullIdentifier AS TEXT), '%'))) " +
                    "  AND (CAST(:typeIds AS BIGINT[]) IS NULL OR s.fk_specimen_type IN (:typeIds)) " +
                    "  AND (CAST(:global AS TEXT) IS NULL OR LOWER(s.full_identifier) LIKE LOWER(CONCAT('%', CAST(:global AS TEXT), '%'))  " +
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
                    "    count(s) " +
                    "FROM specimen s " +
                    "LEFT JOIN concept c ON s.fk_specimen_type = c.concept_id " +
                    "LEFT JOIN ranked_labels rl ON c.concept_id = rl.fk_concept_id AND rl.rank = 1 " +
                    "WHERE EXISTS (SELECT 1 FROM relation_link ol JOIN relation_link pl ON pl.source_kind = 'RECORDING_UNIT' AND pl.source_id = ol.source_id "+
                    "AND pl.target_kind = 'SPATIAL_UNIT' AND pl.fk_relation_definition_id = (SELECT d.relation_definition_id FROM relation_definition d WHERE d.fk_source_field_id = -304) "+
                    "WHERE ol.target_kind = 'SPECIMEN' AND ol.target_id = s.specimen_id AND ol.source_kind = 'RECORDING_UNIT' "+
                    "AND ol.fk_relation_definition_id = (SELECT d.relation_definition_id FROM relation_definition d WHERE d.fk_source_field_id = -326) AND pl.target_id = :spatialUnitId) " +
                    "  AND (CAST(:fullIdentifier AS TEXT) IS NULL OR LOWER(s.full_identifier) LIKE LOWER(CONCAT('%', CAST(:fullIdentifier AS TEXT), '%'))) " +
                    "  AND (CAST(:typeIds AS BIGINT[]) IS NULL OR s.fk_specimen_type IN (:typeIds)) " +
                    "  AND (CAST(:global AS TEXT) IS NULL OR LOWER(s.full_identifier) LIKE LOWER(CONCAT('%', CAST(:global AS TEXT), '%'))  " +
                    "                                     OR LOWER(rl.label_value) LIKE LOWER(CONCAT('%', CAST(:global AS TEXT), '%'))) "
    )
    Page<Specimen> findAllBySpatialUnitIdAndByFullIdentifierContainingAndByTypesAndByGlobalContaining(
            @Param("spatialUnitId") Long spatialUnitId,
            @Param("fullIdentifier") String fullIdentifier,
            @Param("typeIds") Long[] typeIds,
            @Param("global") String global,
            @Param("langCode") String langCode,
            Pageable pageable);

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
                    "    s.*, " + Specimen.STORAGE_PLACE_COLUMN + ", " +
                    "    rl.label_value AS c_label " +
                    "FROM specimen s " +
                    "LEFT JOIN concept c ON s.fk_specimen_type = c.concept_id " +
                    "LEFT JOIN ranked_labels rl ON c.concept_id = rl.fk_concept_id AND rl.rank = 1 " +
                    "WHERE s.fk_action_unit_id = :actionUnitId " +
                    "  AND (CAST(:fullIdentifier AS TEXT) IS NULL OR LOWER(s.full_identifier) LIKE LOWER(CONCAT('%', CAST(:fullIdentifier AS TEXT), '%'))) " +
                    "  AND (CAST(:typeIds AS BIGINT[]) IS NULL OR s.fk_specimen_type IN (:typeIds)) " +
                    "  AND (CAST(:global AS TEXT) IS NULL OR LOWER(s.full_identifier) LIKE LOWER(CONCAT('%', CAST(:global AS TEXT), '%'))  " +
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
                    "    count(s) " +
                    "FROM specimen s " +
                    "LEFT JOIN concept c ON s.fk_specimen_type = c.concept_id " +
                    "LEFT JOIN ranked_labels rl ON c.concept_id = rl.fk_concept_id AND rl.rank = 1 " +
                    "WHERE s.fk_action_unit_id = :actionUnitId " +
                    "  AND (CAST(:fullIdentifier AS TEXT) IS NULL OR LOWER(s.full_identifier) LIKE LOWER(CONCAT('%', CAST(:fullIdentifier AS TEXT), '%'))) " +
                    "  AND (CAST(:typeIds AS BIGINT[]) IS NULL OR s.fk_specimen_type IN (:typeIds)) " +
                    "  AND (CAST(:global AS TEXT) IS NULL OR LOWER(s.full_identifier) LIKE LOWER(CONCAT('%', CAST(:global AS TEXT), '%'))  " +
                    "                                     OR LOWER(rl.label_value) LIKE LOWER(CONCAT('%', CAST(:global AS TEXT), '%'))) "
    )
    Page<Specimen> findAllByActionUnitIdAndByFullIdentifierContainingAndByTypesAndByGlobalContaining(
            @Param("actionUnitId") Long actionUnitId,
            @Param("fullIdentifier") String fullIdentifier,
            @Param("typeIds") Long[] typeIds,
            @Param("global") String global,
            @Param("langCode") String langCode,
            Pageable pageable);


    @Query(
            value = "SELECT s.specimen_id " +
                    "FROM specimen s " +
                    "JOIN relation_link ol ON ol.target_kind = 'SPECIMEN' AND ol.target_id = s.specimen_id AND ol.source_kind = 'RECORDING_UNIT' " +
                    "AND ol.fk_relation_definition_id = (SELECT d.relation_definition_id FROM relation_definition d WHERE d.fk_source_field_id = -326) " +
                    "JOIN recording_unit ru ON ru.recording_unit_id = ol.source_id " +
                    "JOIN action_unit au ON ru.fk_action_unit_id = au.action_unit_id " +
                    "WHERE s.full_identifier = :fullIdentifier " +
                    "AND s.fk_institution_id = :institutionId " +
                    "AND ru.full_identifier = :recordingUnitFullIdentifier " +
                    "AND au.full_identifier = :actionUnitFullIdentifier",
            nativeQuery = true
    )
    Optional<Long> findIdByFullIdentifierAndInstitutionIdAndRecordingUnitFullIdentifierAndActionUnitFullIdentifier(
            @Param("fullIdentifier") String fullIdentifier,
            @Param("institutionId") Long institutionId,
            @Param("recordingUnitFullIdentifier") String recordingUnitFullIdentifier,
            @Param("actionUnitFullIdentifier") String actionUnitFullIdentifier
    );

    /** The find, read as an entity (a native query cannot hydrate the storage place, which is read on relation_link). */
    default Optional<Specimen> findByFullIdentifierAndInstitutionIdAndRecordingUnitFullIdentifierAndActionUnitFullIdentifier(

            String fullIdentifier,
            Long institutionId,
            String recordingUnitFullIdentifier,
            String actionUnitFullIdentifier
    ) {
        return findIdByFullIdentifierAndInstitutionIdAndRecordingUnitFullIdentifierAndActionUnitFullIdentifier(
                fullIdentifier, institutionId, recordingUnitFullIdentifier, actionUnitFullIdentifier).flatMap(this::findById);
    }

    /**
     * Bulk variant of {@link #findByFullIdentifierAndInstitutionIdAndRecordingUnitFullIdentifierAndActionUnitFullIdentifier} —
     * one query per distinct (institution, action unit) rather than one per distinct recording unit, so it stays a
     * handful of queries even when there are thousands of recording units each with a single specimen. Full entities
     * (with recordingUnit/actionUnit eagerly fetched, since the dedup key needs both) are returned rather than a
     * narrow projection, so an import re-run can merge new values onto an already-existing specimen instead of only
     * detecting that it exists.
     */
    @Query("SELECT s FROM Specimen s " +
            "JOIN FETCH s.actionUnit au " +
            "WHERE s.createdByInstitution.id = :institutionId " +
            "AND au.fullIdentifier = :actionUnitFullIdentifier")
    List<Specimen> findAllByInstitutionIdAndActionUnitFullIdentifier(
            @Param("institutionId") Long institutionId,
            @Param("actionUnitFullIdentifier") String actionUnitFullIdentifier
    );


    @Query(
            value = "SELECT s.specimen_id FROM specimen s " +
                    "JOIN institution i ON s.fk_institution_id = i.institution_id " +
                    "WHERE s.full_identifier = :fullIdentifier " +
                    "AND i.institution_id IN :institutionIds " +
                    "LIMIT 1",
            nativeQuery = true
    )
    Optional<Long> findFirstIdByFullIdentifierAndInstitutionIdIn(
            @Param("fullIdentifier") String fullIdentifier,
            @Param("institutionIds") Set<Long> institutionIds
    );

    default Optional<Specimen> findFirstByFullIdentifierAndInstitutionIdIn(String fullIdentifier, Set<Long> institutionIds) {
        return findFirstIdByFullIdentifierAndInstitutionIdIn(fullIdentifier, institutionIds).flatMap(this::findById);
    }

    @Query(
            value = "SELECT COUNT(*) FROM specimen s "+
                    "WHERE s.fk_action_unit_id = :actionUnitId",
            nativeQuery = true
    )
    Integer countByActionContext(@Param("actionUnitId") Long actionUnitId);

    /** The finds of a recording unit, read on relation_link. */
    String IN_UNIT = "FROM specimen s JOIN relation_link l ON l.target_kind = 'SPECIMEN' AND l.target_id = s.specimen_id "
            + "AND l.source_kind = 'RECORDING_UNIT' AND l.source_id = :recordingUnitId "
            + "AND l.fk_relation_definition_id = (SELECT d.relation_definition_id FROM relation_definition d "
            + "WHERE d.fk_source_field_id = -326) ";

    @Query(nativeQuery = true, value = "SELECT s.specimen_id " + IN_UNIT
            + "WHERE s.creation_time > :createdAt ORDER BY s.creation_time ASC LIMIT 1")
    Optional<Long> findFirstIdInRecordingUnitCreatedAfter(@Param("recordingUnitId") Long recordingUnitId,
                                                            @Param("createdAt") OffsetDateTime createdAt);

    default Optional<Specimen> findFirstInRecordingUnitCreatedAfter(Long recordingUnitId, OffsetDateTime createdAt) {
        return findFirstIdInRecordingUnitCreatedAfter(recordingUnitId, createdAt).flatMap(this::findById);
    }

    @Query(nativeQuery = true, value = "SELECT s.specimen_id " + IN_UNIT
            + "WHERE s.creation_time < :createdAt ORDER BY s.creation_time DESC LIMIT 1")
    Optional<Long> findFirstIdInRecordingUnitCreatedBefore(@Param("recordingUnitId") Long recordingUnitId,
                                                             @Param("createdAt") OffsetDateTime createdAt);

    default Optional<Specimen> findFirstInRecordingUnitCreatedBefore(Long recordingUnitId, OffsetDateTime createdAt) {
        return findFirstIdInRecordingUnitCreatedBefore(recordingUnitId, createdAt).flatMap(this::findById);
    }

    @Query(nativeQuery = true, value = "SELECT s.specimen_id " + IN_UNIT + "ORDER BY s.creation_time ASC LIMIT 1")
    Optional<Long> findOldestIdInRecordingUnit(@Param("recordingUnitId") Long recordingUnitId);

    default Optional<Specimen> findOldestInRecordingUnit(Long recordingUnitId) {
        return findOldestIdInRecordingUnit(recordingUnitId).flatMap(this::findById);
    }

    @Query(nativeQuery = true, value = "SELECT s.specimen_id " + IN_UNIT + "ORDER BY s.creation_time DESC LIMIT 1")
    Optional<Long> findNewestIdInRecordingUnit(@Param("recordingUnitId") Long recordingUnitId);

    default Optional<Specimen> findNewestInRecordingUnit(Long recordingUnitId) {
        return findNewestIdInRecordingUnit(recordingUnitId).flatMap(this::findById);
    }

    @Query("SELECT s FROM Specimen s WHERE s.actionUnit.id = :actionUnitId")
    List<Specimen> findFirst10ByActionUnitId(@Param("actionUnitId") Long actionUnitId);

    long countByIdIn(java.util.Collection<Long> ids);

    @Query(nativeQuery = true, value = "SELECT COUNT(*) FROM specimen_movement WHERE fk_specimen_id = :specimenId")
    long countMovementsBySpecimenId(@Param("specimenId") long specimenId);

    /**
     * The geometry of each given find as GeoJSON in WGS84 (for the map view), whatever SRID it was
     * stored in — PostGIS reprojects from the geometry's own SRID, which is never rewritten. Finds
     * with no geometry, no SRID (0) or an SRID absent from spatial_ref_sys are left out: their
     * coordinates can't be placed on a map without guessing the system.
     */
    @Query(value = """
        SELECT s.specimen_id, ST_AsGeoJSON(ST_Transform(s.geom, 4326))
        FROM specimen s
        WHERE s.specimen_id IN (:ids)
          AND s.geom IS NOT NULL
          AND ST_SRID(s.geom) IN (SELECT srid FROM spatial_ref_sys)
        """, nativeQuery = true)
    List<Object[]> findGeoJsonWgs84ByIds(@Param("ids") Collection<Long> ids);

    /**
     * The answer of each given find to an additional geometry field, as GeoJSON in WGS84 (the map view
     * by that column): the answer's text is read as WKT or EWKT and reprojected by PostGIS
     * ({@code geojson_wgs84_or_null}). Finds whose answer is empty, unreadable, without SRID or with an
     * unknown one are left out, like {@link #findGeoJsonWgs84ByIds}.
     */
    @Query(value = """
        SELECT ranked.specimen_id, ranked.geojson FROM (
            SELECT fca.fk_specimen_id AS specimen_id, geojson_wgs84_or_null(cfa.value_as_text) AS geojson
            FROM form_config_answer fca
            JOIN custom_field_answer cfa ON cfa.fk_form_config_answer_id = fca.form_config_answer_id
            WHERE fca.fk_specimen_id IN (:ids)
              AND cfa.fk_custom_field_id = :fieldId
              AND cfa.value_as_text IS NOT NULL
        ) ranked
        WHERE ranked.geojson IS NOT NULL
        """, nativeQuery = true)
    List<Object[]> findAnswerGeoJsonWgs84ByIds(@Param("ids") Collection<Long> ids, @Param("fieldId") long fieldId);
}
