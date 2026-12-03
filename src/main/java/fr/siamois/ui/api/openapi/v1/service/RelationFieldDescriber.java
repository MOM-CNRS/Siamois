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

import java.util.Arrays;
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
        return describeWithin(field, projectId);
    }

    private Optional<FieldResource.Relation> describeWithin(CustomField field, long projectId) {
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
        RelationRuleSet.Limits limits = rules.limitsOf(side);
        CustomField other = otherFieldOf(definition, side);
        Long mirror = other == null ? null : other.getId();
        return new FieldResource.Relation(targetTypes, !definition.isSimple(), true,
                new FieldResource.Cardinality(limits.min(), limits.max()), definition.isHierarchical(),
                mirror == null || mirror == fieldId ? null : String.valueOf(mirror));
    }

    private static CustomField otherFieldOf(RelationDefinition definition, RelationSide side) {
        if (definition.isSymmetric()) return null;
        return side == RelationSide.SOURCE ? definition.getTargetField() : definition.getSourceField();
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
    @Transactional(readOnly = true)
    public FieldResource resolve(FieldResource resource, CustomField field, long projectId) {
        if (!"RELATION".equals(resource.answerType()) || field.getId() == null) return resource;
        FieldResource.Relation base = resource.relation();
        return describeWithin(field, projectId)
                .map(rules -> new FieldResource.Relation(
                        rules.targetTypes().isEmpty() && base != null ? base.targetTypes() : rules.targetTypes(),
                        rules.qualified(), base == null || base.configurable(), rules.cardinality(),
                        rules.hierarchical(), rules.mirrorField()))
                .map(relation -> iconed(resource.withRelation(relation), relation))
                .orElse(resource);
    }

    /** The icon of a table's panels, which a field shows when it links that table alone. */
    static String iconOf(RelationEndKind kind) {
        return switch (kind) {
            case ACTION_UNIT -> "bi bi-arrow-down-square";
            case RECORDING_UNIT -> "bi bi-pencil-square";
            case SPECIMEN -> "bi bi-diamond";
            case PHASE -> "bi bi-layers";
            case CONTAINER -> "bi bi-box-seam";
            case DOCUMENT -> "bi bi-file-earmark-text";
            case STUDY -> "bi bi-clipboard-data";
            case SPATIAL_UNIT -> "bi bi-geo-alt";
        };
    }

    /** A field that links one table alone wears that table's icon. */
    private static FieldResource iconed(FieldResource resource, FieldResource.Relation relation) {
        if (relation.targetTypes().size() != 1) return resource;
        return Arrays.stream(RelationEndKind.values())
                .filter(kind -> resourceTypeOf(kind).equals(relation.targetTypes().get(0)))
                .findFirst()
                .map(kind -> resource.withIcon(iconOf(kind)))
                .orElse(resource);
    }
}
