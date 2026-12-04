package fr.siamois.infrastructure.database.repositories;

import fr.siamois.domain.models.ark.Ark;
import fr.siamois.domain.models.institution.Institution;
import fr.siamois.domain.models.spatialunit.SpatialUnit;
import jakarta.validation.constraints.NotNull;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.CrudRepository;
import org.springframework.data.repository.history.RevisionRepository;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface SpatialUnitRepository extends CrudRepository<SpatialUnit, Long>, RevisionRepository<SpatialUnit, Long, Long>, JpaSpecificationExecutor<SpatialUnit> {



    @Query(
            nativeQuery = true,
            value = """
        SELECT su.* FROM spatial_unit su 
        WHERE su.fk_institution_id = :institutionId
        ORDER BY su.creation_time DESC, su.spatial_unit_id DESC
        """
    )
    List<SpatialUnit> findAllOfInstitution(Long institutionId);

    Page<SpatialUnit> findByCreatedByInstitutionId(Long institutionId, Pageable pageable);

    /** The given places, newest first (the order the places lists show); the id tie-breaks equal creation times. */
    List<SpatialUnit> findAllByIdInOrderByCreationTimeDescIdDesc(Collection<Long> ids);

    boolean existsByIdInAndCreatedByInstitutionId(Collection<Long> ids, Long institutionId);

    /**
     * Whether the institution has a place with no parent on the given hierarchical definitions (a root of the tree).
     */
    @Query(value = """
            SELECT COUNT(1) > 0
            FROM spatial_unit su
            WHERE su.fk_institution_id = :institutionId
              AND NOT EXISTS (
                  SELECT 1 FROM relation_link l
                  WHERE l.fk_relation_definition_id IN (:definitionIds)
                    AND l.target_kind = 'SPATIAL_UNIT' AND l.source_kind = 'SPATIAL_UNIT'
                    AND l.target_id = su.spatial_unit_id
              )
            """, nativeQuery = true)
    boolean existsRootByInstitution(@Param("institutionId") Long institutionId,
                                    @Param("definitionIds") Collection<Long> definitionIds);



    @Query(
            nativeQuery = true,
            value = "SELECT su.* FROM spatial_unit su " +
                    "WHERE UPPER(su.name) = UPPER(:spatialUnitName) AND su.fk_institution_id = :institutionId " +
                    "ORDER BY su.spatial_unit_id LIMIT 1"
    )
    Optional<SpatialUnit> findByNameAndInstitution(String spatialUnitName, Long institutionId);

    /** Holds an advisory lock until the end of the transaction: serializes the creations of one commune. */
    @Query(value = "SELECT 1 FROM (SELECT pg_advisory_xact_lock(hashtextextended(:key, 0))) l", nativeQuery = true)
    int lockForCreation(@Param("key") String key);

    /** The places of a type and an institution with that name (names are not unique), oldest first. */
    @Query("SELECT su FROM SpatialUnit su WHERE UPPER(su.name) = UPPER(:name) AND su.type.id = :typeId "
            + "AND su.createdByInstitution.id = :institutionId ORDER BY su.id")
    List<SpatialUnit> findByNameTypeAndInstitution(@Param("name") String name, @Param("typeId") Long typeId,
                                                   @Param("institutionId") Long institutionId);

    Optional<SpatialUnit> findFirstByInseeCodeAndTypeIdAndCreatedByInstitutionId(String inseeCode, Long typeId, Long institutionId);

    @Query(
            nativeQuery = true,
            value = "SELECT su.* FROM spatial_unit su " +
                    "WHERE UPPER(su.name) IN (:upperNames) AND su.fk_institution_id = :institutionId"
    )
    List<SpatialUnit> findAllByNameInAndInstitution(@Param("upperNames") Collection<String> upperNames, @Param("institutionId") Long institutionId);

    Optional<SpatialUnit> findByArk(@NotNull Ark ark);

    List<SpatialUnit> findAllByArkIsNullAndCreatedByInstitution(@NotNull Institution createdByInstitution);

    long countByCreatedByInstitutionId(Long institutionId);






    Optional<SpatialUnit> findFirstByCreatedByInstitutionIdOrderByCreationTimeAsc(Long institutionId);  // oldest

    Optional<SpatialUnit> findFirstByCreatedByInstitutionIdOrderByCreationTimeDesc(Long institutionId);

    /**
     * The id tie-breaks equal creation times, so navigation is deterministic even when several
     * spatial units were created in the same instant (e.g. bulk import).
     */
    @Query(value = "SELECT * FROM spatial_unit " +
            "WHERE fk_institution_id = :institutionId " +
            "AND (creation_time, spatial_unit_id) > (:currentTime, :currentId) " +
            "ORDER BY creation_time ASC, spatial_unit_id ASC LIMIT 1", nativeQuery = true)
    Optional<SpatialUnit> findNext(@Param("institutionId") Long institutionId,
                                   @Param("currentTime") OffsetDateTime currentTime,
                                   @Param("currentId") Long currentId);

    @Query(value = "SELECT * FROM spatial_unit " +
            "WHERE fk_institution_id = :institutionId " +
            "AND (creation_time, spatial_unit_id) < (:currentTime, :currentId) " +
            "ORDER BY creation_time DESC, spatial_unit_id DESC LIMIT 1", nativeQuery = true)
    Optional<SpatialUnit> findPrevious(@Param("institutionId") Long institutionId,
                                       @Param("currentTime") OffsetDateTime currentTime,
                                       @Param("currentId") Long currentId);

    @Query(value = """
            SELECT * FROM spatial_unit
            WHERE fk_institution_id = :institutionId
            AND (
                name % :query
                OR name ILIKE %:query%
            )
            ORDER BY similarity(name, :query) DESC
            LIMIT 3
            """, nativeQuery = true)
    List<SpatialUnit> findTop3ByInstitutionIdBySimilarity(
            @Param("institutionId") Long institutionId,
            @Param("query") String query
    );





    @Query(nativeQuery = true, value = "SELECT COUNT(*) FROM relation_link l WHERE l.source_kind = 'ACTION_UNIT' AND l.target_kind = 'SPATIAL_UNIT' AND l.target_id = :spatialUnitId AND l.fk_relation_definition_id = (SELECT d.relation_definition_id FROM relation_definition d WHERE d.fk_source_field_id = -108)")
    long countAsMainLocation(@Param("spatialUnitId") Long spatialUnitId);

    @Query(nativeQuery = true, value = "SELECT COUNT(*) FROM relation_link l WHERE l.source_kind = 'CONTAINER' AND l.target_kind = 'SPATIAL_UNIT' AND l.target_id = :spatialUnitId AND l.fk_relation_definition_id = (SELECT d.relation_definition_id FROM relation_definition d WHERE d.fk_source_field_id = -603)")
    long countContainersBySpatialUnit(@Param("spatialUnitId") Long spatialUnitId);

    /**
     * The geometry of each given place as GeoJSON in WGS84 (for the map view), whatever SRID it was
     * stored in — PostGIS reprojects from the geometry's own SRID, which is never rewritten. Places
     * with no geometry, no SRID (0) or an SRID absent from spatial_ref_sys are left out: their
     * coordinates can't be placed on a map without guessing the system.
     */
    @Query(nativeQuery = true, value = """
        SELECT su.spatial_unit_id, ST_AsGeoJSON(ST_Transform(su.geom, 4326))
        FROM spatial_unit su
        WHERE su.spatial_unit_id IN (:ids)
          AND su.geom IS NOT NULL
          AND ST_SRID(su.geom) IN (SELECT srid FROM spatial_ref_sys)
        """)
    List<Object[]> findGeoJsonWgs84ByIds(@Param("ids") Collection<Long> ids);
}

