package fr.siamois.domain.models.importtemplate;

import fr.siamois.domain.models.MappingTemplate;
import jakarta.persistence.*;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Modèle d'import d'une institution : le mapping des feuilles et colonnes d'un fichier vers le format d'import
 * de SIAMOIS. Même forme que {@code ExportTemplate} : les colonnes sont locales, seule {@code definition} est la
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
public class ImportTemplate extends MappingTemplate {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "import_template_id")
    private Long id;
}
