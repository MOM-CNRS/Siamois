package fr.siamois.domain.services;

import fr.siamois.domain.models.relation.RelationEndKind;
import fr.siamois.domain.services.relation.RelationBetween;
import fr.siamois.domain.services.relation.RelationFieldIndex;
import fr.siamois.domain.services.relation.RelationLinkService;
import fr.siamois.infrastructure.database.repositories.relation.RelationTreeQueries;
import org.springframework.stereotype.Component;

import java.util.Set;

/**
 * The place of a record, on {@code relation_link}: the main location of a project (-108), the place of a recording unit
 * (-304) and the place of a container (-603). Each is a simple relation, not hierarchical, whose source is the record
 * and whose target is the place; a record has at most one. The entities read their place through a formula on these
 * links (so that every query on {@code spatialUnit} / {@code mainLocation} keeps working); the writes go through here.
 * <p>
 * A place belongs to no project and is managed by other people than the records' editors: the place of a record is
 * written without the permission of the place's end.
 */
@Component
public class PlaceLinks {

    public static final long MAIN_LOCATION_FIELD_ID = -108L;
    public static final long RECORDING_UNIT_PLACE_FIELD_ID = -304L;
    public static final long CONTAINER_PLACE_FIELD_ID = -603L;

    private static final String CROSS_PROJECT = "Un enregistrement et son lieu doivent appartenir à la même organisation";

    private final RelationBetween mainLocations;
    private final RelationBetween recordingUnits;
    private final RelationBetween containers;

    public PlaceLinks(RelationFieldIndex fieldIndex, RelationTreeQueries treeQueries, RelationLinkService linkService) {
        this.mainLocations = between(fieldIndex, treeQueries, linkService, RelationEndKind.ACTION_UNIT, MAIN_LOCATION_FIELD_ID);
        this.recordingUnits = between(fieldIndex, treeQueries, linkService, RelationEndKind.RECORDING_UNIT, RECORDING_UNIT_PLACE_FIELD_ID);
        this.containers = between(fieldIndex, treeQueries, linkService, RelationEndKind.CONTAINER, CONTAINER_PLACE_FIELD_ID);
    }

    private static RelationBetween between(RelationFieldIndex fieldIndex, RelationTreeQueries treeQueries,
                                           RelationLinkService linkService, RelationEndKind kind, long fieldId) {
        return new RelationBetween(fieldIndex, treeQueries, linkService,
                new RelationBetween.Ends(kind, RelationEndKind.SPATIAL_UNIT, fieldId),
                "The places of the records are not defined (changelog 2026-12-14-3)", CROSS_PROJECT);
    }

    /** Makes the main location of a project {@code placeId} (none when null). */
    public void setMainLocation(long projectId, Long placeId, long institutionId) {
        set(mainLocations, projectId, placeId, institutionId, null);
    }

    /** Makes the place of a recording unit {@code placeId} (none when null). */
    public void setRecordingUnitPlace(long unitId, Long placeId, long institutionId, Long projectId) {
        set(recordingUnits, unitId, placeId, institutionId, projectId);
    }

    /** Makes the place of a container {@code placeId} (none when null). */
    public void setContainerPlace(long containerId, Long placeId, long institutionId, Long projectId) {
        set(containers, containerId, placeId, institutionId, projectId);
    }

    private static void set(RelationBetween relation, long ownerId, Long placeId, long institutionId, Long projectId) {
        relation.setChildrenUnchecked(ownerId, placeId == null ? Set.of() : Set.of(placeId), institutionId, projectId);
    }
}
