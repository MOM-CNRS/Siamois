package fr.siamois.ui.api.openapi.v1.resource.form;

import io.swagger.v3.oas.annotations.media.Schema;
import org.springframework.lang.Nullable;

import java.util.List;
import java.util.Map;

@Schema(description = "Définition d'un champ de formulaire")
public record FieldResource(
        @Schema(description = "Identifiant du champ (custom_field_id)", example = "3")
        String id,

        @Schema(description = "Type de ressource", example = "fields", allowableValues = {"fields"})
        String resourceType,

        @Schema(description = "Libellé affichable, résolu selon Accept-Language : celui du concept du champ dans le "
                + "thésaurus, à défaut celui du champ")
        String label,

        @Schema(description = "Type de réponse : ensemble fermé en v1, le discriminant de FieldAnswer",
                allowableValues = {"TEXT", "GEOMETRY", "INTEGER", "DECIMAL", "DATETIME", "BOOLEAN", "MEASUREMENT",
                        "SELECT_ONE", "SELECT_ONE_PERSON", "SELECT_ONE_ACTION_UNIT",
                        "SELECT_ONE_SPATIAL_UNIT", "SELECT_ONE_RECORDING_UNIT", "SELECT_ONE_DOCUMENT", "SELECT_ADDRESS",
                        "SELECT_MULTIPLE", "SELECT_MULTIPLE_PERSON",
                        "SELECT_MULTIPLE_SPATIAL_UNIT", "SELECT_MULTIPLE_SPATIAL_UNIT_TREE", "RELATION"})
        String answerType,

        @Schema(description = "Définition du champ, résolue selon Accept-Language : celle de son concept dans le "
                + "thésaurus, à défaut le texte d'aide du champ")
        @Nullable String hint,

        @Schema(description = "Vrai si le champ est un champ système (binding direct sur l'entité)")
        Boolean isSystemField,

        @Schema(description = "Nom de la propriété métier bindée si champ système (ex. openingDate)")
        @Nullable String valueBinding,

        @Schema(description = "Code de vocabulaire (ex. SIARU.CHRONO) du champ, à titre informatif : la liste de ses valeurs se lit par identifiant de champ")
        @Nullable String fieldCode,

        @Schema(description = "Vrai si un champ TEXT doit s'afficher sur plusieurs lignes "
                + "(CustomFieldText.isTextArea) ; null pour les autres types de champ")
        @Nullable Boolean isTextArea,

        @Schema(description = "Classe d'icône affichée devant le libellé du champ dans la fiche "
                + "(CustomField.getIcon)", example = "bi bi-question")
        @Nullable String icon,

        @Schema(description = "URI du concept du champ, cible du lien « Documentation » de la fiche "
                + "(CustomField.getConceptUri)")
        @Nullable String conceptUri,

        @Schema(description = "Contraintes de saisie du champ (bornes, heure, unité) ; null si aucune")
        @Nullable Constraints constraints,

        @Schema(description = "Tri et filtre de la colonne de liste du champ (clé = id du champ) ; "
                + "null si la colonne n'est ni triable ni filtrable")
        @Nullable Query query,

        @Schema(description = "Vrai si le champ n'est jamais modifiable, ni dans la fiche ni dans une liste "
                + "(colonne readOnly du formulaire de détail, ex. le projet d'une UE) ; null = modifiable")
        @Nullable Boolean readOnly,

        @Schema(description = "Règles conditionnelles du champ dans le formulaire de détail de son entité "
                + "(enabledWhen, requiredWhen, options, constraints — même langage que les colonnes du layout). "
                + "Là où une liste n'a pas de layout, c'est ce qui permet de griser une cellule ou d'en borner "
                + "la valeur ; null si le champ n'a aucune règle")
        @Nullable Map<String, Object> rules,

        @Schema(description = "D'où vient la liste d'un champ de vocabulaire, pour le projet et le type de la fiche "
                + "qui le porte : source (field code, branche ou collection du thésaurus), mode (suivre ou figé) "
                + "et état des concepts. Renseigné dans le `fields` imbriqué de chaque type, jamais dans le "
                + "catalogue `fields` racine (union des types : un même champ peut y différer d'un type à l'autre). "
                + "Les concepts eux-mêmes sont à GET /api/v1/organizations/{id}/concepts?fieldId=. "
                + "Null pour un champ qui n'est pas de vocabulaire, ou hors d'une fiche de type.")
        @Nullable Vocabulary vocabulary,

        @Schema(description = "Ce que relie un champ RELATION : types de fiches visés, valeurs qualifiées, champ "
                + "configurable (ses liens sont des relation_link). Null pour les autres champs")
        @Nullable Relation relation
) {

    /** The pre-relation shape. */
    public FieldResource(String id, String resourceType, String label, String answerType, String hint,
                         Boolean isSystemField, String valueBinding, String fieldCode, Boolean isTextArea,
                         String icon, String conceptUri, Constraints constraints, Query query, Boolean readOnly,
                         Map<String, Object> rules, Vocabulary vocabulary) {
        this(id, resourceType, label, answerType, hint, isSystemField, valueBinding, fieldCode, isTextArea,
                icon, conceptUri, constraints, query, readOnly, rules, vocabulary, null);
    }

    @Schema(description = "Description d'un champ RELATION")
    public record Relation(
            @Schema(description = "Types des fiches que le champ relie (noms de collections d'API) ; vide pour un "
                    + "champ configurable, dont les règles de la portée de la fiche décident",
                    example = "[\"recording-units\"]")
            List<String> targetTypes,
            @Schema(description = "Les valeurs portent un qualificatif (link.qualifier)")
            boolean qualified,
            @Schema(description = "Champ configurable : ses valeurs sont des liens (link.id) que le PATCH peut "
                    + "ajouter, modifier (update) et retirer (remove)")
            boolean configurable,
            @Schema(description = "Nombre de valeurs que le champ accepte, selon les règles du projet de la fiche ; "
                    + "absent quand la fiche n'est pas d'un projet ou que le champ n'a pas de règles")
            @Nullable Cardinality cardinality,
            @Schema(description = "La relation est une hiérarchie : sans boucle, ses valeurs forment un arbre")
            boolean hierarchical,
            @Schema(description = "Identifiant du champ de l'autre côté de la relation (« recouvre » ↔ « est "
                    + "recouverte par ») ; absent pour une relation symétrique ou sans champ miroir")
            @Nullable String mirrorField
    ) {
        /** What a relation known by its target alone says. */
        public Relation(List<String> targetTypes, boolean qualified, boolean configurable) {
            this(targetTypes, qualified, configurable, null, false, null);
        }
    }

    @Schema(description = "Bornes du nombre de valeurs d'un champ : de min à max, sans limite haute si max est absent")
    public record Cardinality(
            @Schema(description = "Nombre minimal de valeurs ; indicatif, jamais refusé à l'écriture", example = "0")
            int min,
            @Schema(description = "Nombre maximal de valeurs ; absent = sans limite", example = "1")
            @Nullable Integer max
    ) {
    }

    public FieldResource withIcon(@Nullable String icon) {
        return new FieldResource(id, resourceType, label, answerType, hint, isSystemField, valueBinding, fieldCode,
                isTextArea, icon, conceptUri, constraints, query, readOnly, rules, vocabulary, relation);
    }

    public FieldResource withRelation(@Nullable Relation relation) {
        return new FieldResource(id, resourceType, label, answerType, hint, isSystemField, valueBinding, fieldCode,
                isTextArea, icon, conceptUri, constraints, query, readOnly, rules, vocabulary, relation);
    }

    /** The pre-vocabulary shape. */
    public FieldResource(String id, String resourceType, String label, String answerType, String hint,
                         Boolean isSystemField, String valueBinding, String fieldCode, Boolean isTextArea,
                         String icon, String conceptUri, Constraints constraints, Query query, Boolean readOnly,
                         Map<String, Object> rules) {
        this(id, resourceType, label, answerType, hint, isSystemField, valueBinding, fieldCode, isTextArea,
                icon, conceptUri, constraints, query, readOnly, rules, null);
    }

    /** The pre-rules shape. */
    public FieldResource(String id, String resourceType, String label, String answerType, String hint,
                         Boolean isSystemField, String valueBinding, String fieldCode, Boolean isTextArea,
                         String icon, String conceptUri, Constraints constraints, Query query, Boolean readOnly) {
        this(id, resourceType, label, answerType, hint, isSystemField, valueBinding, fieldCode, isTextArea,
                icon, conceptUri, constraints, query, readOnly, null);
    }

    /** The pre-read-only shape. */
    public FieldResource(String id, String resourceType, String label, String answerType, String hint,
                         Boolean isSystemField, String valueBinding, String fieldCode, Boolean isTextArea,
                         String icon, String conceptUri, Constraints constraints, Query query) {
        this(id, resourceType, label, answerType, hint, isSystemField, valueBinding, fieldCode, isTextArea,
                icon, conceptUri, constraints, query, null, null);
    }

    /** The pre-constraints shape, for callers that have none to give. */
    public FieldResource(String id, String resourceType, String label, String answerType, String hint,
                         Boolean isSystemField, String valueBinding, String fieldCode, Boolean isTextArea,
                         String icon, String conceptUri) {
        this(id, resourceType, label, answerType, hint, isSystemField, valueBinding, fieldCode, isTextArea,
                icon, conceptUri, null, null, null, null);
    }

    /** The pre-query shape. */
    public FieldResource(String id, String resourceType, String label, String answerType, String hint,
                         Boolean isSystemField, String valueBinding, String fieldCode, Boolean isTextArea,
                         String icon, String conceptUri, Constraints constraints) {
        this(id, resourceType, label, answerType, hint, isSystemField, valueBinding, fieldCode, isTextArea,
                icon, conceptUri, constraints, null, null, null);
    }

    public FieldResource withQuery(@Nullable Query query) {
        return new FieldResource(id, resourceType, label, answerType, hint, isSystemField, valueBinding, fieldCode,
                isTextArea, icon, conceptUri, constraints, query, readOnly, rules, vocabulary, relation);
    }

    public FieldResource withReadOnly(@Nullable Boolean readOnly) {
        return new FieldResource(id, resourceType, label, answerType, hint, isSystemField, valueBinding, fieldCode,
                isTextArea, icon, conceptUri, constraints, query, readOnly, rules, vocabulary, relation);
    }

    public FieldResource withVocabulary(@Nullable Vocabulary vocabulary) {
        return new FieldResource(id, resourceType, label, answerType, hint, isSystemField, valueBinding, fieldCode,
                isTextArea, icon, conceptUri, constraints, query, readOnly, rules, vocabulary, relation);
    }

    public FieldResource withRules(@Nullable Map<String, Object> rules) {
        return new FieldResource(id, resourceType, label, answerType, hint, isSystemField, valueBinding, fieldCode,
                isTextArea, icon, conceptUri, constraints, query, readOnly, rules, vocabulary, relation);
    }

    @Schema(description = "Source, mode et état des concepts de la liste d'un champ de vocabulaire")
    public record Vocabulary(
            @Schema(description = "Ce dont la liste est tirée")
            Source source,
            @Schema(description = "FOLLOW : la liste suit sa source (un concept ajouté au thésaurus y apparaît, un concept "
                    + "retiré en sort) ; FROZEN : la liste est l'ensemble des concepts activés, la source ne l'a fait "
                    + "qu'initialiser", allowableValues = {"FOLLOW", "FROZEN"})
            String mode,
            @Schema(description = "FOLLOW : identifiants des concepts de la source désactivés pour ce champ (absents de la "
                    + "liste) ; vide si aucun. Null en FROZEN")
            @Nullable List<String> excludedConceptIds,
            @Schema(description = "FROZEN : les concepts de la liste et leur état. Null en FOLLOW")
            @Nullable List<ConceptStateEntry> concepts
    ) {
    }

    @Schema(description = "Origine de la liste d'un champ de vocabulaire : un seul des trois jeux de champs est renseigné")
    public record Source(
            @Schema(description = "FIELD_CODE : concepts configurés pour le field code ; BRANCH : sous-arbre d'un concept ; "
                    + "COLLECTION : collection du thésaurus", allowableValues = {"FIELD_CODE", "BRANCH", "COLLECTION"})
            String kind,
            @Schema(description = "FIELD_CODE : le code du champ (ex. SIARU.TYPE)") @Nullable String fieldCode,
            @Schema(description = "BRANCH : identifiant du concept racine de la branche") @Nullable String topTermConceptId,
            @Schema(description = "COLLECTION : identifiant de la collection") @Nullable String collectionId
    ) {
    }

    @Schema(description = "Un concept d'une liste figée et son état")
    public record ConceptStateEntry(
            @Schema(description = "Identifiant du concept") String id,
            @Schema(description = "ENABLED : proposé ; DISABLED : écarté ; PENDING : nouveau dans la source, pas encore "
                    + "activé (non proposé)", allowableValues = {"ENABLED", "DISABLED", "PENDING"})
            String state
    ) {
    }

    @Schema(description = "Contraintes de saisie d'un champ")
    public record Constraints(
            @Schema(description = "Borne basse (INTEGER, DECIMAL, MEASUREMENT)") @Nullable Double min,
            @Schema(description = "Borne haute (INTEGER, DECIMAL, MEASUREMENT)") @Nullable Double max,
            @Schema(description = "DATETIME : saisir aussi l'heure") @Nullable Boolean showTime,
            @Schema(description = "MEASUREMENT : symbole de l'unité par défaut du champ", example = "cm") @Nullable String unit,
            @Schema(description = "MEASUREMENT : symboles des unités que la saisie peut choisir (l'unité par défaut en "
                    + "fait partie) ; null si le champ n'a qu'une unité", example = "[\"m²\", \"ha\"]")
            @Nullable List<String> units,
            @Schema(description = "BOOLEAN : la réponse peut rester vide (trois états oui / non / sans réponse)")
            @Nullable Boolean allowNoAnswer
    ) {
        /** The shape before several units and the no-answer option. */
        public Constraints(@Nullable Double min, @Nullable Double max, @Nullable Boolean showTime, @Nullable String unit) {
            this(min, max, showTime, unit, null, null);
        }
    }

    @Schema(description = "Ce qu'une liste accepte sur la colonne du champ : sort=<id>:asc|desc, f.<id>…")
    public record Query(
            @Schema(description = "Triable (sort=<id>:asc) ; une colonne multivaluée se trie par nombre de valeurs")
            boolean sortable,
            @Schema(description = "Filtre accepté : contains (f.<id>=texte), range (f.<id>.from / f.<id>.to, "
                    + "nombres), date-range (idem, dates ISO), equals (f.<id>=true|false, oui/non), in (f.<id>=id répétable), "
                    + "presence (géométrie : f.<id>.op=empty|not_empty seulement) ; null si aucun. f.<id>.op choisit un autre opérateur",
                    allowableValues = {"contains", "range", "date-range", "equals", "in", "presence"})
            @Nullable String filterOp
    ) {
    }
}
