package fr.siamois.domain.models.importtemplate;

import fr.siamois.domain.models.auth.Person;
import fr.siamois.domain.models.institution.Institution;
import jakarta.persistence.*;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.type.SqlTypes;

import java.time.Instant;

/**
 * Modèle d'import d'une institution : le mapping des feuilles et colonnes d'un fichier vers le format d'import
 * de SIAMOIS. Même forme que {@code ExportTemplate} : les colonnes sont locales, seule {@link #definition} est la
 * partie partageable, au format du langage de mapping v3 ({@code ExportTemplateJson}, lu dans le sens de l'import
 * par {@code ImportTemplateMapper}). {@code templateUuid}, {@code name} et {@code version} en sont des copies pour
 * lister sans parser : le service les resynchronise à chaque écriture.
 */
@Entity
@Table(
        name = "import_template",
        uniqueConstraints = {
                @UniqueConstraint(name = "uk_import_template_institution_uuid", columnNames = {"fk_institution_id", "template_uuid"}),
                @UniqueConstraint(name = "uk_import_template_institution_name_version",
                        columnNames = {"fk_institution_id", "name", "version"})
        })
@Getter
@Setter
@NoArgsConstructor
public class ImportTemplate {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "import_template_id")
    private Long id;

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

    /** Partie partageable, au format du langage de mapping v3. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "definition", columnDefinition = "jsonb", nullable = false)
    private String definition;
}
