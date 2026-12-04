package fr.siamois.domain.services;

import fr.siamois.domain.models.actionunit.ActionUnit;
import fr.siamois.domain.models.relation.RelationEndKind;
import fr.siamois.domain.models.spatialunit.SpatialUnit;
import fr.siamois.domain.services.relation.RelationBetween;
import fr.siamois.domain.services.relation.RelationFieldIndex;
import fr.siamois.domain.services.relation.RelationLinkService;
import fr.siamois.infrastructure.database.repositories.relation.RelationTreeQueries;
import fr.siamois.infrastructure.database.repositories.SpatialUnitRepository;
import jakarta.annotation.PostConstruct;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

/**
 * The spatial context of the projects, on the simple relation of {@code relation_link} whose source is the project:
 * "contexte spatial" -104 on the project, "projets" -220 on the place. The relation is not hierarchical and a place
 * belongs to no project, so a link carries the institution only. The former table {@code action_unit_spatial_context}
 * is gone.
 * <p>
 * A project's context is written whoever edits the project, without the permission of the place's end (a place
 * is managed by the people who manage places): it was part of the project's own data.
 */
@Component
public class SpatialContextLinks {

    public static final long CONTEXT_FIELD_ID = -104L;

    private static final AtomicReference<SpatialContextLinks> INSTANCE = new AtomicReference<>();

    private final RelationBetween relation;
    private final SpatialUnitRepository spatialUnitRepository;

    public SpatialContextLinks(RelationFieldIndex fieldIndex, RelationTreeQueries treeQueries,
                               RelationLinkService linkService, SpatialUnitRepository spatialUnitRepository) {
        this.relation = new RelationBetween(fieldIndex, treeQueries, linkService,
                new RelationBetween.Ends(RelationEndKind.ACTION_UNIT, RelationEndKind.SPATIAL_UNIT, CONTEXT_FIELD_ID),
                "The spatial context of the projects is not defined (changelog 2026-12-12-1)",
                "Un projet et son contexte spatial doivent appartenir à la même organisation");
        this.spatialUnitRepository = spatialUnitRepository;
    }

    @PostConstruct
    void register() {
        INSTANCE.set(this);
    }

    /** Lets a test without Spring give the static specifications their definition. */
    public static void use(SpatialContextLinks links) {
        INSTANCE.set(links);
    }

    /** For the static specifications: the definition of the projects' spatial context. */
    public static Collection<Long> definitionIds() {
        return List.of(INSTANCE.get().relation.definitionId());
    }

    public RelationBetween relation() {
        return relation;
    }

    /** Fills the spatial context of the projects that have none loaded, in two queries. */
    public void fill(Collection<ActionUnit> projects) {
        List<ActionUnit> toFill = projects.stream()
                .filter(p -> p != null && p.getId() != null && (p.getSpatialContext() == null || p.getSpatialContext().isEmpty()))
                .toList();
        if (toFill.isEmpty()) return;
        Map<Long, Set<Long>> placesByProject = relation.childrenOf(toFill.stream().map(ActionUnit::getId).toList());
        if (placesByProject.isEmpty()) return;
        Set<Long> placeIds = new HashSet<>();
        placesByProject.values().forEach(placeIds::addAll);
        Map<Long, SpatialUnit> places = new java.util.HashMap<>();
        spatialUnitRepository.findAllById(placeIds).forEach(place -> places.put(place.getId(), place));
        for (ActionUnit project : toFill) {
            Set<SpatialUnit> context = new HashSet<>();
            placesByProject.getOrDefault(project.getId(), Set.of()).forEach(id -> {
                if (places.get(id) != null) context.add(places.get(id));
            });
            project.setSpatialContext(context);
        }
    }

    /** Makes the spatial context of a saved project exactly {@code places}, on the entity and in relation_link. */
    public void replace(ActionUnit project, Set<SpatialUnit> places) {
        Set<Long> ids = new HashSet<>();
        places.forEach(place -> ids.add(place.getId()));
        Long institutionId = project.getCreatedByInstitution() == null ? null : project.getCreatedByInstitution().getId();
        if (institutionId == null) return;
        relation.setChildrenUnchecked(project.getId(), ids, institutionId, null);
        project.setSpatialContext(places);
    }
}
