package fr.siamois.infrastructure.database.repositories.actionunit;

import fr.siamois.domain.models.actionunit.ActionUnit;
import fr.siamois.domain.models.ark.Ark;
import fr.siamois.domain.models.institution.Institution;
import jakarta.transaction.Transactional;
import jakarta.validation.constraints.NotNull;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.CrudRepository;
import org.springframework.data.repository.history.RevisionRepository;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;

@Repository
public interface ActionUnitRepository extends CrudRepository<ActionUnit, Long>, RevisionRepository<ActionUnit, Long, Long>, JpaSpecificationExecutor<ActionUnit> {

    /**
     * Préchargement des collections {@code @ManyToMany} qu'{@code ActionUnitMapper} mappe systématiquement
     * ({@code periods}, {@code subjects}, {@code spatialContext}). Sans elles, mapper une page de liste
     * déclenche une requête par collection et par ligne.
     *
     * <p>Une méthode par collection, volontairement : un seul {@code @EntityGraph} portant les trois
     * produit un produit cartésien (périodes × sujets × unités spatiales) par projet. Trois requêtes
     * bornées valent mieux qu'une requête qui explose.</p>
     *
     * <p>À appeler dans la même transaction que le chargement de la page : les entités étant déjà gérées
     * par le contexte de persistance, ces requêtes ne font qu'initialiser leurs collections.</p>
     */
    @EntityGraph(attributePaths = "periods")
    List<ActionUnit> findWithPeriodsByIdIn(Collection<Long> ids);

    @EntityGraph(attributePaths = "subjects")
    List<ActionUnit> findWithSubjectsByIdIn(Collection<Long> ids);

    Optional<ActionUnit> findByFullIdentifier(String fullIdentifier);

    Optional<ActionUnit> findByArk(Ark ark);

    List<ActionUnit> findAllByArkIsNullAndCreatedByInstitution(@NotNull Institution createdByInstitution);

    @Query(
            value = "SELECT COUNT(*) FROM relation_link WHERE source_kind = 'ACTION_UNIT' AND target_kind = 'SPATIAL_UNIT' "
                    + "AND target_id = :spatialUnitId AND fk_relation_definition_id = (SELECT d.relation_definition_id FROM relation_definition d WHERE d.fk_source_field_id = -104)",
            nativeQuery = true
    )
    Integer countBySpatialContext(@Param("spatialUnitId") Long spatialUnitId);

    @Query(nativeQuery = true, value = "SELECT COUNT(*) FROM action_unit au WHERE EXISTS (SELECT 1 FROM relation_link l WHERE l.source_kind = 'ACTION_UNIT' AND l.target_kind = 'SPATIAL_UNIT' "
            + "AND l.source_id = au.action_unit_id AND l.target_id = :spatialUnitId AND l.fk_relation_definition_id IN (SELECT d.relation_definition_id FROM relation_definition d WHERE d.fk_source_field_id IN (-104, -108)))")
    int countByLocation(@Param("spatialUnitId") Long spatialUnitId);

    long countByCreatedByInstitutionId(Long institutionId);

    Set<ActionUnit> findByCreatedByInstitutionId(Long id);

    boolean existsByIdAndCreatedByInstitutionId(Long id, Long institutionId);

    /** Identité d'un projet, sans charger l'entité ni ses relations (listes de choix). */
    interface Summary {
        Long getId();

        String getFullIdentifier();

        String getName();
    }

    List<Summary> findSummariesByCreatedByInstitutionId(Long institutionId);

    Optional<ActionUnit> findByNameAndCreatedByInstitutionId(String name, Long institutionId);

    Optional<ActionUnit> findByIdentifierAndCreatedByInstitutionId(String identifier, Long institutionId);

    Optional<ActionUnit> findByIdentifierAndCreatedByInstitutionIdentifier(String identifier, String institutionId);

    List<ActionUnit> findAllByFullIdentifierInAndCreatedByInstitutionIdentifier(Collection<String> fullIdentifiers, String institutionId);

    // --- NEXT ---
    @Query("""
            SELECT a FROM ActionUnit a
            WHERE a.createdByInstitution.id = :instId
            AND (a.creationTime > :currentTime OR (a.creationTime = :currentTime AND a.id > :currentId))
            ORDER BY a.creationTime ASC, a.id ASC
            LIMIT 1
            """)
    Optional<ActionUnit> findNext(@Param("instId") Long instId,
                                  @Param("currentTime") OffsetDateTime currentTime,
                                  @Param("currentId") Long currentId);

    // --- PREVIOUS ---
    @Query("""
            SELECT a FROM ActionUnit a
            WHERE a.createdByInstitution.id = :instId
            AND (a.creationTime < :currentTime OR (a.creationTime = :currentTime AND a.id < :currentId))
            ORDER BY a.creationTime DESC, a.id DESC
            LIMIT 1
            """)
    Optional<ActionUnit> findPrevious(@Param("instId") Long instId,
                                      @Param("currentTime") OffsetDateTime currentTime,
                                      @Param("currentId") Long currentId);

    // --- FIRST (Le plus ancien) ---
    @Query("""
            SELECT a FROM ActionUnit a
            WHERE a.createdByInstitution.id = :instId
            ORDER BY a.creationTime ASC, a.id ASC
            LIMIT 1
            """)
    Optional<ActionUnit> findFirst(@Param("instId") Long instId);

    // --- LAST (Le plus récent) ---
    @Query("""
            SELECT a FROM ActionUnit a
            WHERE a.createdByInstitution.id = :instId
            ORDER BY a.creationTime DESC, a.id DESC
            LIMIT 1
            """)
    Optional<ActionUnit> findLast(@Param("instId") Long instId);

    @Modifying
    @Transactional
    @Query(nativeQuery = true, value = "DELETE FROM relation_link WHERE source_kind = 'ACTION_UNIT' AND source_id = :actionUnitId "
            + "AND target_kind = 'SPATIAL_UNIT' AND fk_relation_definition_id = (SELECT d.relation_definition_id FROM relation_definition d WHERE d.fk_source_field_id = -104)")
    void deleteSpatialContextLinksForActionUnit(@Param("actionUnitId") Long actionUnitId);

    @Modifying
    @Transactional
    @Query(nativeQuery = true, value = "DELETE FROM relation_link WHERE target_kind = 'SPATIAL_UNIT' AND target_id = :spatialUnitId "
            + "AND source_kind = 'ACTION_UNIT' AND fk_relation_definition_id = (SELECT d.relation_definition_id FROM relation_definition d WHERE d.fk_source_field_id = -104)")
    void deleteSpatialContextLinksForSpatialUnit(@Param("spatialUnitId") Long spatialUnitId);

    @Query("SELECT au FROM ActionUnit au JOIN FETCH au.createdBy WHERE au.createdBy.id = :personId")
    Set<ActionUnit> findAllByCreatedById(@Param("personId") Long personId);

    @Query("SELECT au FROM ActionUnit au JOIN FETCH au.createdBy JOIN FETCH au.createdByInstitution WHERE au.createdByInstitution.id = :createdByInstitutionId")
    List<ActionUnit> findAllByCreatedByInstitutionId(@Param("createdByInstitutionId") Long createdByInstitutionId);
}
