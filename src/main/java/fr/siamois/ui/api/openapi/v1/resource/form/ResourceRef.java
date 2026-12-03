package fr.siamois.ui.api.openapi.v1.resource.form;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import org.springframework.lang.Nullable;

import java.util.Map;

@Schema(description = "Référence vers une entité liée (concept, personne, unité, etc.)")
public record ResourceRef(
        @Schema(description = "Identifiant de l'entité référencée", example = "42")
        String resourceId,

        @Schema(description = "Type de l'entité, nom de sa collection d'API (ensemble fermé en v1)",
                allowableValues = {"concepts", "persons", "projects", "places", "recording-units",
                        "finds", "phases", "containers", "documents"},
                example = "recording-units")
        String resourceType,

        @Schema(description = "Libellé affichable de l'entité référencée")
        @Nullable String label,

        @Schema(description = "URL de la ressource référencée dans cette API ; absent pour un type sans "
                + "endpoint de détail (personne, code d'action)", example = "/api/v1/recording-units/42")
        @JsonInclude(JsonInclude.Include.NON_NULL)
        @Nullable String href,

        @Schema(description = "Ce que la relation dit de plus que sa cible — seulement pour les références "
                + "qualifiées (SELECT_MULTIPLE_STRATIGRAPHY) ; absent partout ailleurs")
        @JsonInclude(JsonInclude.Include.NON_NULL)
        @Nullable StratigraphicQualifier qualifier,

        @Schema(description = "Le lien qui porte cette valeur, quand elle vient d'un lien de relation "
                + "(relation_link) : son identifiant, son qualificatif et son incertitude. À renvoyer tel quel pour "
                + "modifier la valeur (update) ou la retirer (remove). Absent pour une valeur qui n'est pas un lien")
        @JsonInclude(JsonInclude.Include.NON_NULL)
        @Nullable Link link
) {

    /**
     * The link a value of a relation is, as the owner reads it (docs/modele-relations.md, §3.7).
     *
     * @param id        what /api/v1/relation-links modifies or deletes, and what a PATCH names to update or remove it
     * @param qualifier for a complex relation, the qualifier as the owner reads it ("recouvre" from one end, "est
     *                  recouverte par" from the other)
     * @param uncertain the link is uncertain
     */
    @Schema(description = "Le lien d'une valeur de relation, tel que la fiche qui porte le champ le lit")
    public record Link(
            @Schema(description = "Identifiant du lien", example = "12") Long id,
            @Schema(description = "Qualificatif du lien vu de la fiche qui porte le champ ; absent pour une "
                    + "relation simple") @JsonInclude(JsonInclude.Include.NON_NULL) @Nullable ResourceRef qualifier,
            @Schema(description = "Le lien est incertain") boolean uncertain
    ) {
    }

    /** A value that is not a link. */
    public ResourceRef(String resourceId, String resourceType, @Nullable String label, @Nullable String href,
                       @Nullable StratigraphicQualifier qualifier) {
        this(resourceId, resourceType, label, href, qualifier, null);
    }

    private static final String API_BASE = "/api/v1/";

    /** The API collection serving each resourceType's detail, when it isn't the resourceType itself. */
    private static final Map<String, String> DETAIL_COLLECTIONS = Map.of(
            "concepts", "concepts",
            "projects", "projects",
            "places", "places",
            "recording-units", "recording-units",
            "finds", "finds",
            "phases", "phases",
            "containers", "containers",
            "documents", "documents",
            "studies", "studies");

    /** A plain reference, its {@code href} derived from its type. */
    public ResourceRef(String resourceId, String resourceType, @Nullable String label) {
        this(resourceId, resourceType, label, hrefOf(resourceType, resourceId), null, null);
    }

    /** A qualified reference (a stratigraphic relationship), its {@code href} derived from its type. */
    public ResourceRef(String resourceId, String resourceType, @Nullable String label,
                       @Nullable StratigraphicQualifier qualifier) {
        this(resourceId, resourceType, label, hrefOf(resourceType, resourceId), qualifier, null);
    }

    /** A value that is a link of a relation: the stratigraphic qualifier is kept for the clients that read it. */
    public ResourceRef(String resourceId, String resourceType, @Nullable String label,
                       @Nullable StratigraphicQualifier qualifier, @Nullable Link link) {
        this(resourceId, resourceType, label, hrefOf(resourceType, resourceId), qualifier, link);
    }

    /** The detail URL of a resource of that type, or null for a type with no detail endpoint. */
    @Nullable
    public static String hrefOf(@Nullable String resourceType, @Nullable String resourceId) {
        String collection = resourceType == null ? null : DETAIL_COLLECTIONS.get(resourceType);
        return collection == null || resourceId == null ? null : API_BASE + collection + "/" + resourceId;
    }

    @Schema(description = "Relation stratigraphique vue depuis l'UE qui porte le champ : la référence est "
            + "l'autre UE, ceci décrit le lien")
    public record StratigraphicQualifier(
            @Schema(description = "Concept de la relation (ex. « coupe », « recouvre »)")
            @Nullable ResourceRef concept,

            @Schema(description = "Place de l'UE porteuse dans la relation stockée : unit1 ou unit2",
                    allowableValues = {"unit1", "unit2"})
            String role,

            @Schema(description = "Groupe de la relation vue depuis l'UE porteuse, déduit de role et asynchronous : "
                    + "synchronous si la relation est synchrone ; sinon posterior quand l'UE porteuse est unit1, "
                    + "anterior quand elle est unit2 — le classement des relations antérieures/postérieures/"
                    + "synchrones de la fiche", allowableValues = {"anterior", "posterior", "synchronous"})
            String position,

            @Schema(description = "Sens de lecture du concept : vrai quand il se lit depuis l'UE antérieure (unit1)")
            @Nullable Boolean conceptDirection,

            @Schema(description = "Relation asynchrone (antérieur/postérieur) ; false = synchrone")
            @Nullable Boolean asynchronous,

            @Schema(description = "Relation incertaine")
            @Nullable Boolean uncertain,

            @Schema(description = "Identifiant du lien (relation_link) : ce que /api/v1/relation-links modifie ou supprime")
            @JsonInclude(JsonInclude.Include.NON_NULL)
            @Nullable Long linkId
    ) {

        public StratigraphicQualifier(@Nullable ResourceRef concept, String role, String position,
                                      @Nullable Boolean conceptDirection, @Nullable Boolean asynchronous,
                                      @Nullable Boolean uncertain) {
            this(concept, role, position, conceptDirection, asynchronous, uncertain, null);
        }
    }
}
