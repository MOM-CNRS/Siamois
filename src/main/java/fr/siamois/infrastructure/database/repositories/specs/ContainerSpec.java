package fr.siamois.infrastructure.database.repositories.specs;

import fr.siamois.domain.models.container.Container;
import fr.siamois.domain.models.relation.RelationEndKind;
import fr.siamois.domain.services.ContainerHierarchy;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.lang.NonNull;
import org.springframework.lang.Nullable;

import java.util.List;

public class ContainerSpec {

    public static final String GLOBAL_FILTER = "global";
    public static final String NAME_FILTER = "name";
    public static final String IDENTIFIER_FILTER = "identifier";
    public static final String ID_FILTER = "id";
    public static final String ACTION_UNIT_FILTER = "actionUnit";

    private ContainerSpec() {
        throw new UnsupportedOperationException("Spec should never be instantiated");
    }

    @NonNull
    public static Specification<Container> belongsToInstitution(long institutionId) {
        return ((root, query, criteriaBuilder) -> criteriaBuilder.equal(root.get("createdByInstitution").get("id"), institutionId));
    }

    @NonNull
    public static Specification<Container> nameContaining(@Nullable String name) {
        return ((root, query, criteriaBuilder) -> {
            if (name == null || name.isBlank())
                return null;
            return criteriaBuilder.like(criteriaBuilder.lower(root.get(IDENTIFIER_FILTER)), "%" + name.toLowerCase() + "%");
        });
    }

    public static Specification<Container> unitIsRoot() {
        return RelationLinkSpecs.hasNoParent(ContainerHierarchy::definitionIdsOf, RelationEndKind.CONTAINER);
    }

    public static Specification<Container> idIn(java.util.Collection<Long> ids) {
        return (root, query, criteriaBuilder) -> root.get("id").in(ids);
    }

    @NonNull
    public static Specification<Container> isInActionUnit(List<Long> actionUnitIds) {
        return (root, query, criteriaBuilder) -> criteriaBuilder.in(root.get(ACTION_UNIT_FILTER).get("id")).value(actionUnitIds);
    }

}
