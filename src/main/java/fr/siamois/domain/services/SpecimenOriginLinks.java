package fr.siamois.domain.services;

import fr.siamois.domain.models.recordingunit.RecordingUnit;
import fr.siamois.domain.models.relation.RelationEndKind;
import fr.siamois.domain.models.specimen.Specimen;
import fr.siamois.domain.services.relation.RelationBetween;
import fr.siamois.domain.services.relation.RelationFieldIndex;
import fr.siamois.domain.services.relation.RelationLinkService;
import fr.siamois.infrastructure.database.repositories.recordingunit.RecordingUnitRepository;
import fr.siamois.infrastructure.database.repositories.relation.RelationTreeQueries;
import jakarta.annotation.PostConstruct;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

/**
 * The recording unit a find comes from, on the simple hierarchical relation of {@code relation_link} whose source is
 * the unit: "finds" -326 on the unit, "recording unit" -401 on the find, at most one unit per find. A find no longer
 * needs one. The former column {@code specimen.fk_recording_unit_id} is gone.
 */
@Component
public class SpecimenOriginLinks {

    public static final long FINDS_FIELD_ID = -326L;

    private static final AtomicReference<SpecimenOriginLinks> INSTANCE = new AtomicReference<>();

    private final RelationBetween relation;
    private final RecordingUnitRepository recordingUnitRepository;

    public SpecimenOriginLinks(RelationFieldIndex fieldIndex, RelationTreeQueries treeQueries,
                               RelationLinkService linkService, RecordingUnitRepository recordingUnitRepository) {
        this.relation = new RelationBetween(fieldIndex, treeQueries, linkService,
                new RelationBetween.Ends(RelationEndKind.RECORDING_UNIT, RelationEndKind.SPECIMEN, FINDS_FIELD_ID),
                "The origin units of the finds are not defined (changelog 2026-12-14-1)",
                "Une unité d'enregistrement et son mobilier doivent appartenir au même projet");
        this.recordingUnitRepository = recordingUnitRepository;
    }

    @PostConstruct
    void register() {
        INSTANCE.set(this);
    }

    /** Lets a test without Spring give the static specifications their definition. */
    public static void use(SpecimenOriginLinks links) {
        INSTANCE.set(links);
    }

    /** For the static specifications: the definition of the origin units. */
    public static Collection<Long> definitionIds() {
        return List.of(INSTANCE.get().relation.definitionId());
    }

    public RelationBetween relation() {
        return relation;
    }

    /** Fills the origin unit of the finds that have none loaded, in two queries. */
    public void fill(Collection<Specimen> specimens) {
        List<Specimen> toFill = specimens.stream()
                .filter(s -> s != null && s.getId() != null && s.getRecordingUnit() == null).toList();
        if (toFill.isEmpty()) return;
        Map<Long, Set<Long>> unitsBySpecimen = relation.parentsOf(toFill.stream().map(Specimen::getId).toList());
        if (unitsBySpecimen.isEmpty()) return;
        Set<Long> unitIds = new HashSet<>();
        unitsBySpecimen.values().forEach(unitIds::addAll);
        Map<Long, RecordingUnit> units = new HashMap<>();
        recordingUnitRepository.findAllById(unitIds).forEach(u -> units.put(u.getId(), u));
        for (Specimen specimen : toFill) {
            unitsBySpecimen.getOrDefault(specimen.getId(), Set.of()).stream().findFirst()
                    .map(units::get).ifPresent(specimen::setRecordingUnit);
        }
    }

    /** The finds of a recording unit, newest first among the ids given. */
    public Set<Long> specimenIdsOf(long recordingUnitId) {
        return relation.childIdsOf(recordingUnitId);
    }
}
