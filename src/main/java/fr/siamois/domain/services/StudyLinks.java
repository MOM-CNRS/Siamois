package fr.siamois.domain.services;

import fr.siamois.domain.models.relation.RelationEndKind;
import fr.siamois.domain.services.relation.RelationBetween;
import fr.siamois.domain.services.relation.RelationFieldIndex;
import fr.siamois.domain.services.relation.RelationLinkService;
import fr.siamois.infrastructure.database.repositories.relation.RelationTreeQueries;
import org.springframework.stereotype.Component;

/**
 * The recording units and the finds of a study, on the simple hierarchical relations of {@code relation_link} whose
 * source is the study: "contient" -806 (recording units, whose field -333 is "studies") and -807 (finds, whose field
 * -439 is "studies"). The former tables {@code study_recording_unit} and {@code study_specimen} are gone.
 */
@Component
public class StudyLinks {

    public static final long RECORDING_UNITS_FIELD_ID = -806L;
    public static final long SPECIMENS_FIELD_ID = -807L;

    private final RelationBetween recordingUnits;
    private final RelationBetween specimens;

    public StudyLinks(RelationFieldIndex fieldIndex, RelationTreeQueries treeQueries, RelationLinkService linkService) {
        this.recordingUnits = new RelationBetween(fieldIndex, treeQueries, linkService,
                new RelationBetween.Ends(RelationEndKind.STUDY, RelationEndKind.RECORDING_UNIT, RECORDING_UNITS_FIELD_ID),
                "The recording units of the studies are not defined (changelog 2026-12-12-1)",
                "Une étude et ses unités d'enregistrement doivent appartenir au même projet");
        this.specimens = new RelationBetween(fieldIndex, treeQueries, linkService,
                new RelationBetween.Ends(RelationEndKind.STUDY, RelationEndKind.SPECIMEN, SPECIMENS_FIELD_ID),
                "The finds of the studies are not defined (changelog 2026-12-12-1)",
                "Une étude et son mobilier doivent appartenir au même projet");
    }

    /** The recording units of the studies, the study being the parent. */
    public RelationBetween recordingUnits() {
        return recordingUnits;
    }

    /** The finds of the studies, the study being the parent. */
    public RelationBetween specimens() {
        return specimens;
    }
}
