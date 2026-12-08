package fr.siamois.infrastructure.database.initializer.seeder;

import fr.siamois.domain.models.actionunit.ActionUnit;
import fr.siamois.domain.models.auth.Person;
import fr.siamois.domain.models.misc.ImportProgress;
import fr.siamois.domain.models.misc.SeedCounts;
import fr.siamois.domain.models.study.Study;
import fr.siamois.domain.models.vocabulary.Concept;
import fr.siamois.domain.services.StudyLinks;
import fr.siamois.domain.services.relation.RelationBetween;
import fr.siamois.infrastructure.database.repositories.DocumentRepository;
import fr.siamois.infrastructure.database.repositories.StudyRepository;
import fr.siamois.infrastructure.database.repositories.actionunit.ActionUnitRepository;
import fr.siamois.infrastructure.database.repositories.vocabulary.ConceptRepository;
import fr.siamois.infrastructure.dataimport.ImportSchema;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.*;

/**
 * The studies and treatments of an imported project, with their recording units and finds. A name that matches nothing
 * does not stop the import: it is kept in the comments.
 */
@Service
@RequiredArgsConstructor
public class StudySeeder {

    private final StudyRepository studyRepository;
    private final DocumentRepository documentRepository;
    private final ActionUnitRepository actionUnitRepository;
    private final ConceptRepository conceptRepository;
    private final ConceptSeeder conceptSeeder;
    private final PersonSeeder personSeeder;
    private final StudyLinks studyLinks;

    public record StudySpecs(String identifier, ConceptSeeder.ConceptKey type, OffsetDateTime studyDate,
                             String reportCode, OffsetDateTime treatmentStart, OffsetDateTime treatmentEnd,
                             String treatmentPlace, DocumentSeeder.PersonName manager, String treatmentIdentifier,
                             List<String> elements, String comments, Integer excelRowNumber) {
    }

    /** What the lines of a seed share. */
    private record Context(ActionUnit project, Person importer, ElementNames units, ElementNames finds,
                           Map<ConceptSeeder.ConceptKey, Concept> concepts) {
    }

    public void seed(List<StudySpecs> specs, Long projectId, ImportProgress progress, SeedCounts seedCounts) {
        if (specs.isEmpty()) return;

        ActionUnit project = actionUnitRepository.findById(projectId)
                .orElseThrow(() -> new IllegalStateException("Projet introuvable"));
        Context context = new Context(project,
                personSeeder.resolveCached(new HashMap<>(), ImportSchema.SIAMOIS_SYSTEM, project.getCreatedByInstitution()),
                new ElementNames(documentRepository.findRecordingUnitIdentifiers(projectId)),
                new ElementNames(documentRepository.findSpecimenIdentifiers(projectId)),
                new HashMap<>());
        Map<String, Study> existing = new HashMap<>();
        studyRepository.findAllByActionUnitId(projectId).forEach(s -> existing.put(s.getIdentifier(), s));

        Set<String> seen = new HashSet<>();
        int created = 0;
        int updated = 0;
        for (StudySpecs spec : specs) {
            if (!seen.add(spec.identifier())) continue;
            Study study = existing.get(spec.identifier());
            if (study == null) {
                study = new Study();
                study.setIdentifier(spec.identifier());
                study.setActionUnit(project);
                study.setCreatedByInstitution(project.getCreatedByInstitution());
                study.setCreatedBy(ImportActor.creatorOr(context::importer));
                created++;
            } else {
                updated++;
            }
            write(spec, study, context);
        }
        progress.advance(specs.size());
        seedCounts.recordCounts(ImportSchema.STUDY, created, updated, specs.size() - created - updated);
    }

    /** Writes what the line says; an empty cell leaves what the study already has, and links are only added. */
    private void write(StudySpecs spec, Study study, Context context) {
        try {
            set(concept(spec.type(), context), study::setType);
            set(spec.studyDate(), study::setStudyDate);
            set(spec.reportCode(), study::setReportCode);
            set(spec.treatmentStart(), study::setTreatmentStart);
            set(spec.treatmentEnd(), study::setTreatmentEnd);
            set(spec.treatmentPlace(), study::setTreatmentPlace);
            set(spec.treatmentIdentifier(), study::setTreatmentIdentifier);

            List<String> unknown = new ArrayList<>();
            DocumentSeeder.PersonName manager = spec.manager();
            if (manager != null && manager.lastname() != null) {
                study.setTreatmentManager(personSeeder.findOrCreateByName(manager.firstname(), manager.lastname(),
                        context.project().getCreatedByInstitution()));
            } else if (manager != null) {
                unknown.add(manager.raw());
            }
            Set<Long> units = new LinkedHashSet<>();
            Set<Long> finds = new LinkedHashSet<>();
            for (String name : spec.elements()) {
                Set<Long> foundUnits = context.units().find(name);
                Set<Long> foundFinds = context.finds().find(name);
                units.addAll(foundUnits);
                finds.addAll(foundFinds);
                if (foundUnits.isEmpty() && foundFinds.isEmpty()) unknown.add(name);
            }
            set(commentsOf(spec.comments(), unknown), study::setTreatmentComments);

            Study saved = studyRepository.save(study);
            addChildren(studyLinks.recordingUnits(), saved.getId(), units, context.project());
            addChildren(studyLinks.specimens(), saved.getId(), finds, context.project());
        } catch (Exception e) {
            throw new IllegalStateException("[Étude ligne " + spec.excelRowNumber() + "] '" + spec.identifier()
                    + "' : " + e.getMessage(), e);
        }
    }

    private static void addChildren(RelationBetween relation, Long studyId, Set<Long> added, ActionUnit project) {
        if (added.isEmpty()) return;
        Set<Long> all = new LinkedHashSet<>(relation.childrenOf(List.of(studyId)).getOrDefault(studyId, Set.of()));
        all.addAll(added);
        relation.setChildrenUnchecked(studyId, all, project.getCreatedByInstitution().getId(), project.getId());
    }

    private static <T> void set(T value, java.util.function.Consumer<T> setter) {
        if (value != null) setter.accept(value);
    }

    private static String commentsOf(String comments, List<String> unknown) {
        if (unknown.isEmpty()) return comments;
        String note = "Non trouvé à l'import : " + String.join(", ", unknown);
        String result = comments == null ? note : comments + "\n" + note;
        return result.length() > Study.MAX_TEXT_LENGTH ? result.substring(0, Study.MAX_TEXT_LENGTH) : result;
    }

    private Concept concept(ConceptSeeder.ConceptKey key, Context context) {
        if (key == null) return null;
        return context.concepts().computeIfAbsent(key, k -> conceptRepository
                .findAllByExternalVocabularyIdIgnoreCaseAndExternalIdIgnoreCaseIn(
                        k.vocabularyExtId(), Set.of(k.conceptExtId().toLowerCase(Locale.ROOT)))
                .stream().findFirst()
                .orElseThrow(() -> MissingConceptException.of(conceptSeeder, k,
                        context.project().getCreatedByInstitution().getId())));
    }
}
