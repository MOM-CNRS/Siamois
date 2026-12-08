package fr.siamois.domain.services.exporttemplate;

import fr.siamois.domain.models.actionunit.ActionUnit;
import fr.siamois.domain.models.container.Container;
import fr.siamois.domain.models.document.Document;
import fr.siamois.domain.models.exporttemplate.ExportSubject;
import fr.siamois.domain.models.exporttemplate.ExportTechnicalSource;
import fr.siamois.domain.models.exporttemplate.ExportTemplateDefinition.*;
import fr.siamois.domain.models.phase.Phase;
import fr.siamois.domain.models.recordingunit.RecordingUnit;
import fr.siamois.domain.models.relation.RelationEndKind;
import fr.siamois.domain.models.relation.RelationLink;
import fr.siamois.domain.models.spatialunit.SpatialUnit;
import fr.siamois.domain.models.specimen.Specimen;
import fr.siamois.domain.models.study.Study;
import fr.siamois.domain.models.vocabulary.Concept;
import fr.siamois.domain.services.spatialunit.SpatialUnitHierarchy;
import fr.siamois.infrastructure.database.repositories.ContainerRepository;
import fr.siamois.infrastructure.database.repositories.DocumentRepository;
import fr.siamois.infrastructure.database.repositories.PhaseRepository;
import fr.siamois.infrastructure.database.repositories.SpatialUnitRepository;
import fr.siamois.infrastructure.database.repositories.StudyRepository;
import fr.siamois.infrastructure.database.repositories.actionunit.ActionUnitRepository;
import fr.siamois.infrastructure.database.repositories.recordingunit.RecordingUnitRepository;
import fr.siamois.infrastructure.database.repositories.relation.RelationDefinitionRepository;
import fr.siamois.infrastructure.database.repositories.relation.RelationField;
import fr.siamois.infrastructure.database.repositories.relation.RelationLinkRepository;
import fr.siamois.infrastructure.database.repositories.specimen.SpecimenRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

/**
 * Lit les lignes d'une source de feuille pour un projet : les entités du projet (filtrées par type), le
 * projet lui-même, ou une table technique du registre {@link ExportTechnicalSource}. Les lignes sont
 * toujours bornées au projet. À appeler dans une transaction (les relations sont chargées à la demande).
 */
@Service
@RequiredArgsConstructor
public class ExportSourceReader {

    private final ActionUnitRepository actionUnitRepository;
    private final RecordingUnitRepository recordingUnitRepository;
    private final SpecimenRepository specimenRepository;
    private final PhaseRepository phaseRepository;
    private final DocumentRepository documentRepository;
    private final ContainerRepository containerRepository;
    private final StudyRepository studyRepository;
    private final RelationLinkRepository relationLinkRepository;
    private final SpatialUnitRepository spatialUnitRepository;
    private final SpatialUnitHierarchy spatialUnitHierarchy;
    private final fr.siamois.domain.services.SpecimenOriginLinks originLinks;
    private final fr.siamois.domain.services.SpatialContextLinks spatialContextLinks;
    private final ExportLinks exportLinks;
    private final RelationDefinitionRepository relationDefinitionRepository;

    /**
     * @throws NoSuchElementException   si le projet n'existe pas
     * @throws IllegalArgumentException si la clé d'une source technique n'est pas dans le registre
     */
    @Transactional(readOnly = true)
    public List<ExportRow> read(Source source, Long projectId) {
        if (source instanceof ProjectSource) {
            return List.of(ExportRow.of(ExportSubject.PROJECT, project(projectId)));
        }
        if (source instanceof EntitySource entitySource) {
            return readEntities(entitySource, projectId);
        }
        if (!(source instanceof TechnicalSource technical)) {
            throw new IllegalArgumentException("Unsupported source: " + source);
        }
        ExportTechnicalSource key = ExportTechnicalSource.ofKey(technical.key())
                .orElseThrow(() -> new IllegalArgumentException("Unknown technical source: " + technical.key()));
        return readTechnical(key, projectId);
    }

    // ------------------------------------------------------------------ entités

    private List<ExportRow> readEntities(EntitySource source, Long projectId) {
        ExportSubject subject = ExportSubject.of(source.entity());
        List<?> entities = entitiesOf(subject, projectId);
        exportLinks.fill(entities);
        // A place belongs to several projects: its row carries the exported one, for the "project" navigation.
        Map<String, ExportRow> bound = subject == ExportSubject.SPATIAL_UNIT
                ? Map.of("project", ExportRow.of(ExportSubject.PROJECT, project(projectId)))
                : Map.of();
        return entities.stream()
                .filter(e -> matchesTypes(typeOf(subject, e), source.types()))
                .map(e -> new ExportRow(subject, e, bound, Map.of()))
                .toList();
    }

    private List<?> entitiesOf(ExportSubject subject, Long projectId) {
        return switch (subject) {
            case RECORDING_UNIT -> recordingUnitRepository.findAllByActionUnitId(projectId);
            case SPECIMEN -> withOrigins(specimenRepository.findAllByActionUnitId(projectId));
            case PHASE -> phaseRepository.findAllByActionUnitId(projectId);
            case DOCUMENT -> documentRepository.findAllByActionUnitId(projectId);
            case CONTAINER -> containerRepository.findAllByActionUnitId(projectId);
            case STUDY -> studyRepository.findAllByActionUnitId(projectId);
            case SPATIAL_UNIT -> spatialUnitsOf(project(projectId));
            case PROJECT -> throw new IllegalArgumentException("Use the PROJECT source for the project itself");
        };
    }

    /** Nombre d'enregistrements d'une entité du projet : au total, et par type ({@link #countKey}). */
    public record SourceCounts(int total, Map<String, Integer> byType) {

        /** Lignes d'une source d'entités filtrée par types ; liste vide = tous les types. */
        public int rowsOf(List<ConceptRef> types) {
            return types.isEmpty() ? total : types.stream().mapToInt(t -> byType.getOrDefault(countKey(t), 0)).sum();
        }
    }

    /** Clé d'un type dans {@link SourceCounts#byType()} : thésaurus et concept, sans tenir compte de la casse. */
    public static String countKey(ConceptRef ref) {
        return (ref.thesaurusId() + "|" + ref.conceptId()).toLowerCase(java.util.Locale.ROOT);
    }

    /** Compte les enregistrements d'une entité du projet, par type. Le projet lui-même compte pour un. */
    @Transactional(readOnly = true)
    public SourceCounts count(ExportSubject subject, Long projectId) {
        if (subject == ExportSubject.PROJECT) {
            project(projectId);
            return new SourceCounts(1, Map.of());
        }
        List<?> entities = entitiesOf(subject, projectId);
        Map<String, Integer> byType = new HashMap<>();
        for (Object entity : entities) {
            Concept type = typeOf(subject, entity);
            if (type != null && type.getVocabulary() != null && type.getExternalId() != null) {
                byType.merge(countKey(new ConceptRef(type.getVocabulary().getExternalVocabularyId(), type.getExternalId(), null)), 1, Integer::sum);
            }
        }
        return new SourceCounts(entities.size(), byType);
    }

    /** Nombre de lignes d'une table technique pour le projet. */
    @Transactional(readOnly = true)
    public int countTechnical(ExportTechnicalSource key, Long projectId) {
        return readTechnical(key, projectId).size();
    }

    /** The finds with their origin unit (on relation_link), which the export navigates. */
    private List<Specimen> withOrigins(List<Specimen> specimens) {
        originLinks.fill(specimens);
        return specimens;
    }

    /** Lieu principal et contexte spatial du projet, avec tous leurs descendants. */
    private List<SpatialUnit> spatialUnitsOf(ActionUnit project) {
        Map<Long, SpatialUnit> found = new LinkedHashMap<>();
        Deque<SpatialUnit> toVisit = new ArrayDeque<>();
        if (project.getMainLocation() != null) toVisit.add(project.getMainLocation());
        spatialContextLinks.fill(List.of(project));
        if (project.getSpatialContext() != null) toVisit.addAll(project.getSpatialContext());
        while (!toVisit.isEmpty()) {
            SpatialUnit unit = toVisit.poll();
            if (found.putIfAbsent(unit.getId(), unit) == null) {
                Set<Long> childIds = spatialUnitHierarchy.childIdsOf(unit.getId());
                if (!childIds.isEmpty()) spatialUnitRepository.findAllById(childIds).forEach(toVisit::add);
            }
        }
        return List.copyOf(found.values());
    }

    @Nullable
    private static Concept typeOf(ExportSubject subject, Object entity) {
        return switch (subject) {
            case RECORDING_UNIT -> ((RecordingUnit) entity).getType();
            case SPECIMEN -> ((Specimen) entity).getType();
            case PHASE -> ((Phase) entity).getType();
            case DOCUMENT -> ((Document) entity).getType();
            case CONTAINER -> ((Container) entity).getType();
            case STUDY -> ((Study) entity).getType();
            case SPATIAL_UNIT -> ((SpatialUnit) entity).getType();
            case PROJECT -> null;
        };
    }

    /** Liste de types vide = tous les types ; sinon le type de l'entité doit en faire partie. */
    static boolean matchesTypes(@Nullable Concept type, List<ConceptRef> types) {
        if (types.isEmpty()) {
            return true;
        }
        if (type == null || type.getVocabulary() == null || type.getExternalId() == null) {
            return false;
        }
        return types.stream().anyMatch(ref ->
                type.getExternalId().equalsIgnoreCase(ref.conceptId())
                        && ref.thesaurusId().equalsIgnoreCase(type.getVocabulary().getExternalVocabularyId()));
    }

    // ------------------------------------------------------------------ tables techniques

    private List<ExportRow> readTechnical(ExportTechnicalSource key, Long projectId) {
        List<RecordingUnit> units = recordingUnitRepository.findAllByActionUnitId(projectId);
        Map<Long, RecordingUnit> byId = new HashMap<>();
        units.forEach(unit -> byId.put(unit.getId(), unit));
        if (byId.isEmpty()) {
            return List.of();
        }
        return switch (key) {
            case RECORDING_UNIT_HIERARCHY -> hierarchyRows(byId, projectId);
            case PHASE_MEMBERSHIP -> phaseRows(byId, projectId);
            case STRATIGRAPHIC_RELATIONSHIP -> stratigraphicRows(byId);
        };
    }

    /** The hierarchy of the units, one row per link: its source is the parent. */
    private List<ExportRow> hierarchyRows(Map<Long, RecordingUnit> units, Long projectId) {
        return linksOf(RelationField.Hierarchy.CHILDREN_FIELD, projectId).stream()
                .filter(link -> link.getSourceKind() == RelationEndKind.RECORDING_UNIT
                        && units.containsKey(link.getSourceId()) && units.containsKey(link.getTargetId()))
                .map(link -> ExportRow.technical(
                        Map.of("parent", ExportRow.of(ExportSubject.RECORDING_UNIT, units.get(link.getSourceId())),
                                "child", ExportRow.of(ExportSubject.RECORDING_UNIT, units.get(link.getTargetId()))),
                        Map.of()))
                .toList();
    }

    /** The units of the phases, one row per link: its source is the phase. */
    private List<ExportRow> phaseRows(Map<Long, RecordingUnit> units, Long projectId) {
        Map<Long, String> phases = new HashMap<>();
        phaseRepository.findAllByActionUnitId(projectId).forEach(phase -> phases.put(phase.getId(), phase.getIdentifier()));
        return linksOf(RelationField.Phases.UNITS_FIELD, projectId).stream()
                .filter(link -> phases.get(link.getSourceId()) != null && units.containsKey(link.getTargetId()))
                .map(link -> ExportRow.technical(
                        Map.of("unit", ExportRow.of(ExportSubject.RECORDING_UNIT, units.get(link.getTargetId()))),
                        Map.of("phaseIdentifier", phases.get(link.getSourceId()))))
                .toList();
    }

    private List<RelationLink> linksOf(long sourceFieldId, Long projectId) {
        return relationDefinitionRepository.findByField(sourceFieldId)
                .map(definition -> relationLinkRepository.findOfProjects(definition.getId(), List.of(projectId)))
                .orElseGet(List::of);
    }

    /**
     * The stratigraphy of the units, one row per link, in the shape of the former table: unit1 the anterior unit and
     * unit2 the posterior one for an order link (the qualifier as the posterior unit reads it), the pair in its stored
     * order for a synchrony link.
     */
    private List<ExportRow> stratigraphicRows(Map<Long, RecordingUnit> byId) {
        return relationLinkRepository.findStratigraphicFromSources(byId.keySet()).stream()
                .filter(link -> byId.containsKey(link.getTargetId()))
                .map(link -> toRow(link, byId))
                .toList();
    }

    private static ExportRow toRow(RelationLink link, Map<Long, RecordingUnit> units) {
        boolean asynchronous = link.getDefinition().getSourceField().getId() == RelationField.Stratigraphy.ORDER_SOURCE_FIELD;
        // The qualifier is stored as the link's source reads it (the posterior unit of an order): the row is read
        // "unit1 qualifier unit2", so unit1 is the source.
        RecordingUnit unit1 = units.get(link.getSourceId());
        RecordingUnit unit2 = units.get(link.getTargetId());
        Map<String, Object> values = new HashMap<>();
        if (link.getQualifier() != null) values.put("relationType", link.getQualifier());
        values.put("asynchronous", asynchronous);
        values.put("uncertain", link.isUncertain());
        return ExportRow.technical(
                Map.of("unit1", ExportRow.of(ExportSubject.RECORDING_UNIT, unit1),
                        "unit2", ExportRow.of(ExportSubject.RECORDING_UNIT, unit2)),
                values);
    }

    ActionUnit project(Long projectId) {
        return actionUnitRepository.findById(projectId)
                .orElseThrow(() -> new NoSuchElementException("Project " + projectId + " not found"));
    }
}
