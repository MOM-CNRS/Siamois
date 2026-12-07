package fr.siamois.domain.models;

import fr.siamois.domain.models.auth.Person;
import fr.siamois.domain.models.institution.Institution;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.type.SqlTypes;

import java.time.Instant;

/**
 * Ce qu'ont en commun les modèles d'export et d'import d'une institution. Les colonnes sont locales ; seule
 * {@link #definition} est la partie partageable, au format du langage de mapping v3. {@code templateUuid},
 * {@code name} et {@code version} en sont des copies pour lister sans parser : le service les resynchronise à chaque
 * écriture. Chaque modèle garde son identifiant, sa table et ses contraintes.
 */
@MappedSuperclass
@Getter
@Setter
public abstract class MappingTemplate {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "fk_institution_id", nullable = false)
    private Institution institution;

    @Column(name = "template_uuid", nullable = false, length = 100)
    private String templateUuid;

    @Column(nullable = false)
    private String name;

    @Column(nullable = false, length = 50)
    private String version;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "fk_created_by", nullable = false)
    private Person createdBy;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /** Un modèle publié est en lecture seule : seule une copie (non publiée) peut être modifiée. Donnée locale, jamais partagée. */
    @Column(name = "published", nullable = false, columnDefinition = "boolean not null default false")
    private boolean published;

    /** Partie partageable, au format du langage de mapping v3 ({@code ExportTemplateJson}). */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "definition", columnDefinition = "jsonb", nullable = false)
    private String definition;
}
