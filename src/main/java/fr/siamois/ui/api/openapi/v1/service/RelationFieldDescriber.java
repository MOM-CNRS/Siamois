package fr.siamois.ui.api.openapi.v1.service;

import fr.siamois.domain.models.form.customfield.CustomField;
import fr.siamois.domain.models.relation.RelationDefinition;
import fr.siamois.domain.models.relation.RelationEndKind;
import fr.siamois.domain.models.relation.RelationSide;
import fr.siamois.domain.services.relation.RelationRuleResolver;
import fr.siamois.domain.services.relation.RelationRuleSet;
import fr.siamois.infrastructure.database.repositories.relation.RelationDefinitionRepository;
import fr.siamois.ui.api.openapi.v1.resource.form.FieldResource;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

/**
 * What a relation field links in one project, read from the rules that project follows: the project's own, else its
 * institution's, else the platform default (docs/modele-relations.md, §3.3 and §3.7). A field is a side of a
 * definition; what the API says of it (kinds it accepts, how many values it takes, whether the relation is a tree,
 * the field of the other side) is the definition's and the rules' business, so it is resolved here, per project.
 */
@Service
@RequiredArgsConstructor
public class RelationFieldDescriber {

    private final RelationDefinitionRepository definitionRepository;
    private final RelationRuleResolver ruleResolver;

    /** The relation as the project sees it, or empty when the field is a side of no definition. */
    @Transactional(readOnly = true)
    public Optional<FieldResource.Relation> describe(CustomField field, long projectId) {
        return definitionRepository.findByField(field.getId()).map(definition -> {
            RelationSide side = sideOf(definition, field.getId());
            RelationRuleSet rules = ruleResolver.rulesFor(definition, projectId);
            return describe(definition, side, rules, field.getId());
        });
    }

    static FieldResource.Relation describe(RelationDefinition definition, RelationSide side, RelationRuleSet rules,
                                           long fieldId) {
        boolean symmetric = definition.isSymmetric();
        // What the field lists is at the other end: the kinds the opposite side accepts (a symmetric relation has one).
        RelationSide otherSide = symmetric || side == RelationSide.TARGET ? RelationSide.SOURCE : RelationSide.TARGET;
        List<String> targetTypes = rules.kindsOf(symmetric ? RelationSide.SOURCE : otherSide).stream()
                .map(RelationRuleSet.AcceptedKind::kind)
                .distinct()
                .map(RelationFieldDescriber::resourceTypeOf)
                .toList();
        boolean single = symmetric ? rules.sourceUnique() || rules.targetUnique()
                : side == RelationSide.SOURCE ? rules.sourceUnique() : rules.targetUnique();
        CustomField other = symmetric ? null
                : side == RelationSide.SOURCE ? definition.getTargetField() : definition.getSourceField();
        Long mirror = other == null ? null : other.getId();
        return new FieldResource.Relation(targetTypes, !definition.isSimple(), true,
                new FieldResource.Cardinality(0, single ? 1 : null), definition.isHierarchical(),
                mirror == null || mirror == fieldId ? null : String.valueOf(mirror));
    }

    private static RelationSide sideOf(RelationDefinition definition, Long fieldId) {
        return definition.isSymmetric() || definition.getSourceField().getId().equals(fieldId)
                ? RelationSide.SOURCE : RelationSide.TARGET;
    }

    /** The API collection of a kind of record. */
    static String resourceTypeOf(RelationEndKind kind) {
        return switch (kind) {
            case ACTION_UNIT -> "projects";
            case RECORDING_UNIT -> "recording-units";
            case SPECIMEN -> "finds";
            case PHASE -> "phases";
            case CONTAINER -> "containers";
            case DOCUMENT -> "documents";
            case STUDY -> "studies";
            case SPATIAL_UNIT -> "places";
        };
    }

    /**
     * Applies the project's rules to a catalog entry, when its field is a side of a relation. What the entry already
     * says of the field itself stays: whether it is a configurable field, and, when the rules accept any kind, the
     * kinds its type implies.
     */
    public FieldResource resolve(FieldResource resource, CustomField field, long projectId) {
        if (!"RELATION".equals(resource.answerType()) || field.getId() == null) return resource;
        FieldResource.Relation base = resource.relation();
        return describe(field, projectId)
                .map(rules -> new FieldResource.Relation(
                        rules.targetTypes().isEmpty() && base != null ? base.targetTypes() : rules.targetTypes(),
                        rules.qualified(), base == null || base.configurable(), rules.cardinality(),
                        rules.hierarchical(), rules.mirrorField()))
                .map(resource::withRelation)
                .orElse(resource);
    }
}
