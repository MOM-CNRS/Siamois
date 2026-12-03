package fr.siamois.domain.services.spatialunit;

import fr.siamois.domain.models.relation.RelationEndKind;
import fr.siamois.domain.models.relation.RelationSide;
import fr.siamois.domain.services.relation.RelationFieldIndex;
import fr.siamois.domain.services.relation.RelationHierarchy;
import fr.siamois.domain.services.relation.RelationLinkService;
import fr.siamois.infrastructure.database.repositories.relation.RelationTreeQueries;
import jakarta.annotation.PostConstruct;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

/**
 * The hierarchy of the places on the simple hierarchical relation of {@code relation_link} whose source field is -217
 * (children, the parent being the source) and target field -216, like the recording units' and the finds' ones.
 * A place belongs to no project: its links sit on its institution and obey the institution's rules (docs/modele-relations.md,
 * §3.5). Reads go through {@link RelationTreeQueries}, writes through {@link RelationLinkService#apply} (loop check
 * included). The old table {@code spatial_hierarchy} is neither read nor written any more.
 */
@Component
public class SpatialUnitHierarchy extends RelationHierarchy {

    /** The system field "contient": its owner is the parent (source of the link). */
    public static final long CHILDREN_FIELD_ID = -217L;
    public static final long PARENTS_FIELD_ID = -216L;
    /** "Commune" of a parcel or an address: its owner is the child (target); -219 is the commune's side, in no form. */
    public static final long COMMUNE_FIELD_ID = -218L;
    public static final long COMMUNE_CHILDREN_FIELD_ID = -219L;
    public static final RelationEndKind KIND = RelationEndKind.SPATIAL_UNIT;

    private static final AtomicReference<SpatialUnitHierarchy> INSTANCE = new AtomicReference<>();

    public SpatialUnitHierarchy(RelationFieldIndex fieldIndex, RelationTreeQueries treeQueries, RelationLinkService linkService) {
        super(fieldIndex, treeQueries, linkService, KIND, CHILDREN_FIELD_ID,
                "The places hierarchy is not defined (changelog 2026-12-06-1)",
                "Les lieux doivent appartenir à la même institution");
    }

    @PostConstruct
    void register() {
        INSTANCE.set(this);
    }

    /** Lets a test without Spring give the static specifications their definition. */
    public static void use(SpatialUnitHierarchy hierarchy) {
        INSTANCE.set(hierarchy);
    }

    /** For the static specifications: every hierarchical definition between places (the tree's). */
    public static Collection<Long> definitionIdsOf() {
        return INSTANCE.get().definitionIds();
    }

    /** The hierarchical definition of the commune of a parcel or an address (source = the commune). */
    public long communeDefinitionId() {
        RelationFieldIndex.Side side = fieldIndex().sides().get(COMMUNE_CHILDREN_FIELD_ID);
        if (side == null) {
            throw new IllegalStateException("The commune relation is not defined (changelog 2026-12-07-1)");
        }
        return side.definitionId();
    }

    /** {@code placeId -> communeId} for the places that have a commune. */
    public Map<Long, Long> communeIdsOf(Collection<Long> placeIds) {
        Map<Long, Long> out = new HashMap<>();
        for (Object[] edge : treeQueries().parentEdges(List.of(communeDefinitionId()), KIND, placeIds)) {
            out.put(((Number) edge[0]).longValue(), ((Number) edge[1]).longValue());
        }
        return out;
    }

    /** Makes the commune of the place {@code communeId}, or none when it is null. */
    public void setCommune(long placeId, Long communeId) {
        writer().replace(communeDefinitionId(), placeId, RelationSide.TARGET,
                communeId == null ? Set.of() : Set.of(communeId), true);
    }

}
