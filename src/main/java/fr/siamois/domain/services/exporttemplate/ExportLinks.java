package fr.siamois.domain.services.exporttemplate;

import fr.siamois.domain.models.container.Container;
import fr.siamois.domain.models.phase.Phase;
import fr.siamois.domain.models.recordingunit.RecordingUnit;
import fr.siamois.domain.models.spatialunit.SpatialUnit;
import fr.siamois.domain.models.specimen.Specimen;
import fr.siamois.domain.models.study.Study;
import fr.siamois.domain.services.ContainerSpecimenLinks;
import fr.siamois.domain.services.PhaseLinks;
import fr.siamois.domain.services.StudyLinks;
import fr.siamois.domain.services.relation.RelationBetween;
import fr.siamois.domain.services.relation.RelationFieldIndex;
import fr.siamois.domain.services.relation.RelationLinkService;
import fr.siamois.infrastructure.database.repositories.ContainerRepository;
import fr.siamois.infrastructure.database.repositories.PhaseRepository;
import fr.siamois.infrastructure.database.repositories.SpatialUnitRepository;
import fr.siamois.infrastructure.database.repositories.recordingunit.RecordingUnitRepository;
import fr.siamois.domain.models.relation.RelationEndKind;
import fr.siamois.infrastructure.database.repositories.relation.RelationTreeQueries;
import fr.siamois.infrastructure.database.repositories.specimen.SpecimenRepository;
import org.springframework.data.repository.CrudRepository;
import org.springframework.stereotype.Component;

import java.util.*;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.ToLongFunction;
import java.util.stream.Collectors;

/**
 * Fills the links the entities do not map (they live on {@code relation_link}) before an export reads them: without
 * this their columns come out empty.
 */
@Component
public class ExportLinks {

    private static final long SPECIMEN_PARCELS_FIELD_ID = -440L;

    private final ContainerSpecimenLinks containerLinks;
    private final PhaseLinks phaseLinks;
    private final StudyLinks studyLinks;
    private final RelationBetween parcels;
    private final ContainerRepository containerRepository;
    private final PhaseRepository phaseRepository;
    private final RecordingUnitRepository recordingUnitRepository;
    private final SpecimenRepository specimenRepository;
    private final SpatialUnitRepository spatialUnitRepository;

    public ExportLinks(ContainerSpecimenLinks containerLinks, PhaseLinks phaseLinks, StudyLinks studyLinks,
                       RelationFieldIndex fieldIndex, RelationTreeQueries treeQueries, RelationLinkService linkService,
                       ContainerRepository containerRepository, PhaseRepository phaseRepository,
                       RecordingUnitRepository recordingUnitRepository, SpecimenRepository specimenRepository,
                       SpatialUnitRepository spatialUnitRepository) {
        this.containerLinks = containerLinks;
        this.phaseLinks = phaseLinks;
        this.studyLinks = studyLinks;
        this.parcels = new RelationBetween(fieldIndex, treeQueries, linkService,
                new RelationBetween.Ends(RelationEndKind.SPECIMEN, RelationEndKind.SPATIAL_UNIT, SPECIMEN_PARCELS_FIELD_ID),
                "The parcels of the finds are not defined (changelog 2026-12-18-2)",
                "Un mobilier et ses parcelles doivent appartenir à la même organisation");
        this.containerRepository = containerRepository;
        this.phaseRepository = phaseRepository;
        this.recordingUnitRepository = recordingUnitRepository;
        this.specimenRepository = specimenRepository;
        this.spatialUnitRepository = spatialUnitRepository;
    }

    /** Entities of one kind, as the export reads them. */
    public void fill(List<?> entities) {
        List<Specimen> specimens = only(entities, Specimen.class);
        List<RecordingUnit> units = only(entities, RecordingUnit.class);
        List<Study> studies = only(entities, Study.class);

        attach(specimens, Specimen::getId, containerLinks.relation()::parentsOf,
                containerRepository, Container::getId, Specimen::setContainers);
        attach(specimens, Specimen::getId, phaseLinks.specimens()::parentsOf,
                phaseRepository, Phase::getId, Specimen::setPhases);
        attach(specimens, Specimen::getId, parcels::childrenOf,
                spatialUnitRepository, SpatialUnit::getId, Specimen::setParcels);
        attach(units, RecordingUnit::getId, phaseLinks.recordingUnits()::parentsOf,
                phaseRepository, Phase::getId, RecordingUnit::setPhases);
        attach(studies, Study::getId, studyLinks.specimens()::childrenOf,
                specimenRepository, Specimen::getId, Study::setSpecimens);
        attach(studies, Study::getId, studyLinks.recordingUnits()::childrenOf,
                recordingUnitRepository, RecordingUnit::getId, Study::setRecordingUnits);
    }

    private static <T> List<T> only(List<?> entities, Class<T> type) {
        return entities.stream().filter(type::isInstance).map(type::cast).toList();
    }

    private static <O, L> void attach(List<O> owners, Function<O, Long> ownerId,
                                      Function<Collection<Long>, Map<Long, Set<Long>>> linksOf,
                                      CrudRepository<L, Long> repository, ToLongFunction<L> linkedId,
                                      BiConsumer<O, Set<L>> set) {
        if (owners.isEmpty()) {
            return;
        }
        Map<Long, Set<Long>> links = linksOf.apply(owners.stream().map(ownerId).toList());
        Set<Long> ids = links.values().stream().flatMap(Set::stream).collect(Collectors.toSet());
        Map<Long, L> linked = new HashMap<>();
        repository.findAllById(ids).forEach(entity -> linked.put(linkedId.applyAsLong(entity), entity));
        owners.forEach(owner -> set.accept(owner, links.getOrDefault(ownerId.apply(owner), Set.of()).stream()
                .map(linked::get)
                .filter(Objects::nonNull)
                .collect(Collectors.toCollection(LinkedHashSet::new))));
    }
}
