package fr.siamois.infrastructure.database.repositories;

import fr.siamois.domain.models.container.Container;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

public interface ContainerRepository extends JpaRepository<Container, Long>, JpaSpecificationExecutor<Container> {

    /** Tous les conteneurs d'un projet — lecture pour l'export. */
    List<Container> findAllByActionUnitId(Long actionUnitId);

    boolean existsByActionUnitIdAndIdentifier(Long actionUnitId, String identifier);

    int countByActionUnitId(Long actionUnitId);

    List<Container> findByActionUnitIdAndIdentifier(Long actionUnitId, String identifier);

    Optional<Container> findFirstByActionUnitIdAndCreationTimeAfterOrderByCreationTimeAsc(Long actionUnitId, OffsetDateTime createdAt);

    Optional<Container> findFirstByActionUnitIdAndCreationTimeBeforeOrderByCreationTimeDesc(Long actionUnitId, OffsetDateTime createdAt);

    Optional<Container> findFirstByActionUnitIdOrderByCreationTimeAsc(Long actionUnitId);

    Optional<Container> findFirstByActionUnitIdOrderByCreationTimeDesc(Long actionUnitId);

}
