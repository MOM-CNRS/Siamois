package fr.siamois.domain.models.exporttemplate;

import fr.siamois.domain.models.actionunit.ActionUnit;
import fr.siamois.domain.models.MappingTemplate;
import jakarta.persistence.*;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.*;

/**
 * Modèle d'export d'une institution. Les colonnes sont locales (institution, projet de référence,
 * auteur, dates) ; seule la colonne {@code definition} est la partie partageable, au format de
 * {@link ExportTemplateJson}. {@code templateUuid}, {@code name} et {@code version} en sont des
 * copies pour lister sans parser : le service les resynchronise à chaque écriture.
 */
@Entity
@Table(
        name = "export_template",
        uniqueConstraints = {
                @UniqueConstraint(columnNames = {"fk_institution_id", "template_uuid"}),
                @UniqueConstraint(name = "uk_export_template_institution_name_version",
                        columnNames = {"fk_institution_id", "name", "version"})
        })
@Getter
@Setter
@NoArgsConstructor
public class ExportTemplate extends MappingTemplate {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "export_template_id")
    private Long id;

    /** Projet utilisé par l'éditeur (choix des champs, aperçu) — propre à cette instance, jamais partagé. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "fk_reference_project_id")
    @OnDelete(action = OnDeleteAction.SET_NULL)
    private ActionUnit referenceProject;
}
