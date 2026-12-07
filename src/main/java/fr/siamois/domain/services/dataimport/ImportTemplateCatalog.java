package fr.siamois.domain.services.dataimport;

import fr.siamois.domain.models.UserInfo;
import fr.siamois.domain.models.exceptions.permission.ForbiddenOperationException;
import fr.siamois.infrastructure.dataimport.SheetMetadata;
import lombok.RequiredArgsConstructor;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * Les mappings qu'une personne peut choisir pour un import : celui du fichier (sa feuille {@code _meta}, sinon
 * les noms par défaut) ou un modèle d'import de son institution.
 */
@Service
@RequiredArgsConstructor
public class ImportTemplateCatalog {

    /** Clé du choix « le mapping du fichier » : aucun modèle imposé. */
    public static final String FROM_FILE = "";

    /**
     * Un modèle proposé : sa clé (celle que l'on garde), son libellé, et de quoi décider comment on l'enregistre de
     * nouveau (identifiant global, nom, version, publié ou brouillon).
     */
    public record Option(String key, String label, String uuid, String name, String version, boolean published) {
    }

    private final ImportTemplateService importTemplateService;

    /**
     * Les modèles de l'institution, en plus du choix « le mapping du fichier » ({@link #FROM_FILE}), que l'écran
     * ajoute. Vide pour qui ne peut pas lire les modèles de l'institution : l'import reste possible avec le mapping
     * du fichier.
     */
    public List<Option> options(UserInfo userInfo) {
        try {
            return importTemplateService.findAll(userInfo).stream()
                    .map(t -> new Option(String.valueOf(t.id()), t.name() + " (" + t.version() + ")",
                            t.templateUuid(), t.name(), t.version(), t.published()))
                    .toList();
        } catch (ForbiddenOperationException e) {
            return List.of();
        }
    }

    /**
     * Le mapping imposé par le choix.
     *
     * @return null pour « le mapping du fichier » ; sinon le mapping du modèle
     * @throws java.util.NoSuchElementException si la clé ne désigne aucun modèle de l'institution
     */
    @Nullable
    public SheetMetadata metadataOf(UserInfo userInfo, @Nullable String key) {
        if (key == null || key.equals(FROM_FILE)) {
            return null;
        }
        try {
            return importTemplateService.getSheetMetadata(userInfo, Long.valueOf(key));
        } catch (NumberFormatException e) {
            throw new java.util.NoSuchElementException("No import template " + key);
        }
    }
}
