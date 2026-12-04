package fr.siamois.dto.entity;

import java.io.Serializable;
import java.time.Instant;

/** Ligne de la liste des modèles d'import d'une institution. */
public record ImportTemplateDTO(
        Long id,
        String templateUuid,
        String name,
        String version,
        Instant createdAt,
        Instant updatedAt,
        boolean published) implements Serializable {
}
