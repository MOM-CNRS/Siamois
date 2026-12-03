package fr.siamois.ui.api.openapi.v1.resource.form;

import io.swagger.v3.oas.annotations.media.Schema;
import org.springframework.lang.Nullable;

import java.util.List;

@Schema(description = "Valeur à appliquer à un champ. Utiliser 'value' pour les scalaires ; pour un champ "
        + "multivalué, soit 'values' (remplace toute la liste), soit 'add'/'remove' (ajoute/retire des "
        + "valeurs, sans toucher aux autres) — les deux formes ne se combinent pas. add/remove est la seule "
        + "écriture sûre quand la valeur lue était incomplète (complete=false).")
public record AnswerInput(
        @Schema(description = "Valeur scalaire ou ID (String, Integer, ISO-8601 date, id numérique pour les références). null = vider le champ.")
        @Nullable Object value,

        @Schema(description = "Valeurs ou ID pour SELECT_MANY. [] = vider. null = ne pas toucher.")
        @Nullable List<Object> values,

        @Schema(description = "SELECT_MANY : ID à ajouter aux valeurs actuelles (ignorés s'ils y sont déjà)")
        @Nullable List<Object> add,

        @Schema(description = "SELECT_MANY : ID à retirer des valeurs actuelles (ignorés s'ils n'y sont pas). "
                + "Pour une relation, un item peut nommer son lien : { \"link\": { \"id\": 9002 } }")
        @Nullable List<Object> remove,

        @Schema(description = "RELATION : liens à modifier sans changer leur identifiant, chacun nommé par "
                + "link.id avec le qualificatif et l'incertitude voulus : { \"link\": { \"id\": 9001, "
                + "\"qualifier\": 815, \"uncertain\": true } }. Une clé absente laisse la valeur du lien")
        @Nullable List<Object> update
) {

    /** A scalar or whole-list answer. */
    public AnswerInput(@Nullable Object value, @Nullable List<Object> values) {
        this(value, values, null, null, null);
    }

    /** An answer that adds and removes values. */
    public AnswerInput(@Nullable Object value, @Nullable List<Object> values, @Nullable List<Object> add,
                       @Nullable List<Object> remove) {
        this(value, values, add, remove, null);
    }

    /** Whether this answer adds, updates or removes values rather than setting them. */
    public boolean isDelta() {
        return add != null || remove != null || update != null;
    }
}
