package fr.siamois.domain.services;

import fr.siamois.domain.models.relation.RelationEndKind;
import fr.siamois.domain.services.relation.RelationBetween;
import fr.siamois.domain.services.relation.RelationFieldIndex;
import fr.siamois.domain.services.relation.RelationLinkService;
import fr.siamois.infrastructure.database.repositories.relation.RelationTreeQueries;
import org.springframework.stereotype.Component;

/**
 * The finds in containers, on the simple hierarchical relation of {@code relation_link} whose source is the container:
 * "contient" -609 on the container, "contenants" -421 on the find. The former table {@code specimen_container} is gone.
 */
@Component
public class ContainerSpecimenLinks {

    public static final long SPECIMENS_FIELD_ID = -609L;

    private final RelationBetween relation;

    public ContainerSpecimenLinks(RelationFieldIndex fieldIndex, RelationTreeQueries treeQueries, RelationLinkService linkService) {
        this.relation = new RelationBetween(fieldIndex, treeQueries, linkService,
                new RelationBetween.Ends(RelationEndKind.CONTAINER, RelationEndKind.SPECIMEN, SPECIMENS_FIELD_ID),
                "The finds in containers are not defined (changelog 2026-12-11-1)",
                "Un contenant et son mobilier doivent appartenir au même projet");
    }

    /** The containers of the finds, the container being the parent. */
    public RelationBetween relation() {
        return relation;
    }
}
