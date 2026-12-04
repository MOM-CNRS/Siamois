package fr.siamois.infrastructure.database.repositories;

import fr.siamois.domain.models.phase.Phase;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.CrudRepository;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;

@Repository
public interface PhaseRepository extends CrudRepository<Phase, Long>, JpaSpecificationExecutor<Phase> {
    /** Toutes les phases d'un projet — lecture pour l'export. */
    List<Phase> findAllByActionUnitId(Long actionUnitId);

    boolean existsByActionUnitIdAndIdentifier(Long actionUnitId, String identifier);

    int countByActionUnitId(Long actionUnitId);

    Optional<Phase> findByIdentifierAndActionUnitId(String identifier, Long actionUnitId);

    Optional<Phase> findFirstByActionUnitIdAndCreationTimeAfterOrderByCreationTimeAsc(Long actionUnitId, OffsetDateTime createdAt);

    Optional<Phase> findFirstByActionUnitIdAndCreationTimeBeforeOrderByCreationTimeDesc(Long actionUnitId, OffsetDateTime createdAt);

    Optional<Phase> findFirstByActionUnitIdOrderByCreationTimeAsc(Long actionUnitId);

    Optional<Phase> findFirstByActionUnitIdOrderByCreationTimeDesc(Long actionUnitId);

    List<Phase> findAllByIdentifierInAndActionUnitId(Collection<String> identifiers, Long actionUnitId);
  
    @Query(nativeQuery = true, value = "SELECT p.* " +
            "FROM phase p " +
            "JOIN relation_link rup ON rup.source_kind = 'PHASE' AND rup.source_id = p.phase_id " +
            "AND rup.target_kind = 'RECORDING_UNIT' " +
            "JOIN relation_definition d ON d.relation_definition_id = rup.fk_relation_definition_id AND d.fk_source_field_id = -511 " +
            "WHERE rup.target_id = :ruId")
    Set<Phase> findByRecordingUnitId(Long ruId);

    /**
     * Recording-unit/phase edges of a whole page of units in a single query, for in-memory
     * grouping — avoids one {@link #findByRecordingUnitId} call per row.
     */
    @Query(nativeQuery = true, value = "SELECT rup.target_id AS owner_id, rup.source_id AS related_id " +
            "FROM relation_link rup " +
            "JOIN relation_definition d ON d.relation_definition_id = rup.fk_relation_definition_id AND d.fk_source_field_id = -511 " +
            "WHERE rup.source_kind = 'PHASE' AND rup.target_kind = 'RECORDING_UNIT' AND rup.target_id IN (:ruIds)")
    List<Object[]> findPhaseEdges(@Param("ruIds") Collection<Long> ruIds);
}
