package fr.siamois.ui.api.openapi.v1.response.relation;

import fr.siamois.ui.api.openapi.v1.request.relation.RelationRulesRequest;
import fr.siamois.ui.api.openapi.v1.resource.form.FieldResource;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

@Schema(description = "Les règles d'une relation et la portée d'où elles viennent")
public record RelationRulesResponse(
        Long definition,
        @Schema(description = "Portée d'origine des règles", allowableValues = {"platform", "institution", "project", "none"})
        String scope,
        @Schema(description = "Les règles appartiennent à la portée demandée (sinon elles sont héritées)") boolean own,
        boolean noCycle,
        boolean sourceUnique,
        boolean targetUnique,
        List<RelationRulesRequest.AcceptedKind> accepted,
        List<RelationRulesRequest.MirrorPair> mirrors,
        List<Long> exclusions,
        @Schema(description = "Les liens entre deux projets sont acceptés") boolean crossProject,
        @Schema(description = "Nombre de liens d'une fiche comme source de la relation") FieldResource.Cardinality source,
        @Schema(description = "Nombre de liens d'une fiche comme cible de la relation") FieldResource.Cardinality target) {

    public RelationRulesResponse(Long definition, String scope, boolean own, boolean noCycle, boolean sourceUnique,
                                 boolean targetUnique, List<RelationRulesRequest.AcceptedKind> accepted,
                                 List<RelationRulesRequest.MirrorPair> mirrors, List<Long> exclusions,
                                 boolean crossProject) {
        this(definition, scope, own, noCycle, sourceUnique, targetUnique, accepted, mirrors, exclusions, crossProject,
                new FieldResource.Cardinality(0, sourceUnique ? 1 : null),
                new FieldResource.Cardinality(0, targetUnique ? 1 : null));
    }

    public RelationRulesResponse(Long definition, String scope, boolean own, boolean noCycle, boolean sourceUnique,
                                 boolean targetUnique, List<RelationRulesRequest.AcceptedKind> accepted,
                                 List<RelationRulesRequest.MirrorPair> mirrors, List<Long> exclusions) {
        this(definition, scope, own, noCycle, sourceUnique, targetUnique, accepted, mirrors, exclusions, false);
    }
}
