package fr.siamois.ui.api.openapi.v1.service;

import fr.siamois.domain.services.vocabulary.ConceptLabelBatchResolver;
import fr.siamois.dto.entity.vocabulary.ConceptDTO;
import fr.siamois.infrastructure.database.repositories.relation.ProjectStratigraphyQueries;
import fr.siamois.infrastructure.database.repositories.relation.ProjectStratigraphyQueries.Pair;
import fr.siamois.ui.api.openapi.v1.resource.project.ProjectStratigraphyResource;
import fr.siamois.ui.api.openapi.v1.resource.project.ProjectStratigraphyResource.TypeRef;
import lombok.RequiredArgsConstructor;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

/** The stratigraphy of a whole project ({@code GET /api/v1/projects/{id}/stratigraphy}): see {@link ProjectStratigraphyResource}. */
@Service
@RequiredArgsConstructor
public class ProjectStratigraphyService {

    private final ProjectStratigraphyQueries queries;
    private final ConceptLabelBatchResolver conceptLabelBatchResolver;

    @Transactional(readOnly = true)
    public ProjectStratigraphyResource stratigraphyOf(long projectId, String lang) {
        List<ProjectStratigraphyQueries.LinkRow> links = queries.links(projectId);
        if (links.isEmpty()) return new ProjectStratigraphyResource(List.of(), List.of(), List.of());
        List<ProjectStratigraphyQueries.UnitRow> units = queries.units(projectId);
        List<ProjectStratigraphyQueries.PlaceRow> places = queries.places(projectId);
        Map<Long, List<String>> unitParents = parentsByChild(queries.unitHierarchy(projectId));
        Map<Long, List<String>> placeParents = parentsByChild(queries.placeHierarchy(projectId));

        Map<Long, String> concepts = new HashMap<>();
        links.forEach(l -> addConcept(concepts, l.conceptId(), l.conceptExternalId()));
        units.forEach(u -> addConcept(concepts, u.typeId(), u.typeExternalId()));
        places.forEach(p -> addConcept(concepts, p.typeId(), p.typeExternalId()));
        Map<Long, String> labels = concepts.isEmpty() ? Map.of() : conceptLabelBatchResolver.resolveLabels(
                concepts.entrySet().stream()
                        .map(e -> ConceptDTO.builder().id(e.getKey()).externalId(e.getValue()).build())
                        .toList(), lang);

        return new ProjectStratigraphyResource(
                units.stream().map(u -> new ProjectStratigraphyResource.Unit(String.valueOf(u.id()), u.label(),
                        typeRef(u.typeId(), concepts, labels), u.placeId() == null ? null : String.valueOf(u.placeId()),
                        unitParents.getOrDefault(u.id(), List.of()), u.linked())).toList(),
                places.stream().map(p -> new ProjectStratigraphyResource.Place(String.valueOf(p.id()), p.label(),
                        typeRef(p.typeId(), concepts, labels), placeParents.getOrDefault(p.id(), List.of()))).toList(),
                links.stream().map(l -> new ProjectStratigraphyResource.Link(String.valueOf(l.fromId()),
                        String.valueOf(l.toId()), l.kind(), typeRef(l.conceptId(), concepts, labels), l.uncertain())).toList());
    }

    private static Map<Long, List<String>> parentsByChild(List<Pair> pairs) {
        Map<Long, List<String>> out = new HashMap<>();
        pairs.forEach(p -> out.computeIfAbsent(p.childId(), k -> new ArrayList<>()).add(String.valueOf(p.parentId())));
        return out;
    }

    private static void addConcept(Map<Long, String> concepts, @Nullable Long id, @Nullable String externalId) {
        if (id != null) concepts.putIfAbsent(id, externalId);
    }

    /** A concept labelled by its resolved label, or by its external id in brackets when it has none. */
    @Nullable
    private static TypeRef typeRef(@Nullable Long id, Map<Long, String> concepts, Map<Long, String> labels) {
        if (id == null) return null;
        return new TypeRef(String.valueOf(id), Objects.requireNonNullElseGet(labels.get(id), () -> "[" + concepts.get(id) + "]"));
    }
}
