package fr.siamois.domain.services;

import fr.siamois.domain.models.relation.RelationEndKind;
import fr.siamois.domain.services.relation.RelationBetween;
import fr.siamois.domain.services.relation.RelationFieldIndex;
import fr.siamois.domain.services.relation.RelationLinkService;
import fr.siamois.infrastructure.database.repositories.relation.RelationTreeQueries;
import jakarta.annotation.PostConstruct;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/**
 * The phases of the recording units and of the finds, on the simple hierarchical relations of {@code relation_link}
 * whose source is the phase: "contient" -511 (recording units, whose field -324 is "phases") and -512 (finds, whose
 * field -422 is "phases"). The former tables {@code recording_unit_phase} and {@code specimen_phase} are gone.
 */
@Component
public class PhaseLinks {

    public static final long RECORDING_UNITS_FIELD_ID = -511L;
    public static final long SPECIMENS_FIELD_ID = -512L;

    private static final AtomicReference<PhaseLinks> INSTANCE = new AtomicReference<>();

    private final RelationBetween recordingUnits;
    private final RelationBetween specimens;

    public PhaseLinks(RelationFieldIndex fieldIndex, RelationTreeQueries treeQueries, RelationLinkService linkService) {
        this.recordingUnits = new RelationBetween(fieldIndex, treeQueries, linkService,
                new RelationBetween.Ends(RelationEndKind.PHASE, RelationEndKind.RECORDING_UNIT, RECORDING_UNITS_FIELD_ID),
                "The phases of the recording units are not defined (changelog 2026-12-10-1)",
                "Une phase et ses unités d'enregistrement doivent appartenir au même projet");
        this.specimens = new RelationBetween(fieldIndex, treeQueries, linkService,
                new RelationBetween.Ends(RelationEndKind.PHASE, RelationEndKind.SPECIMEN, SPECIMENS_FIELD_ID),
                "The phases of the finds are not defined (changelog 2026-12-10-1)",
                "Une phase et son mobilier doivent appartenir au même projet");
    }

    @PostConstruct
    void register() {
        INSTANCE.set(this);
    }

    /** Lets a test without Spring give the static specifications their definitions. */
    public static void use(PhaseLinks links) {
        INSTANCE.set(links);
    }

    /** The phases of the recording units, the phase being the parent. */
    public RelationBetween recordingUnits() {
        return recordingUnits;
    }

    /** The phases of the finds, the phase being the parent. */
    public RelationBetween specimens() {
        return specimens;
    }

    /** For the static specifications: the definition of the recording units' phases. */
    public static Collection<Long> recordingUnitDefinitionOf() {
        return List.of(INSTANCE.get().recordingUnits.definitionId());
    }

    /** For the static specifications: the definition of the finds' phases. */
    public static Collection<Long> specimenDefinitionOf() {
        return List.of(INSTANCE.get().specimens.definitionId());
    }
}
