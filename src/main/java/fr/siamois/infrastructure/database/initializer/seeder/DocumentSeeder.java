package fr.siamois.infrastructure.database.initializer.seeder;

import fr.siamois.domain.models.actionunit.ActionUnit;
import fr.siamois.domain.models.auth.Person;
import fr.siamois.domain.models.container.Container;
import fr.siamois.domain.models.document.Document;
import fr.siamois.domain.models.institution.Institution;
import fr.siamois.domain.models.misc.ImportProgress;
import fr.siamois.domain.models.misc.SeedCounts;
import fr.siamois.domain.models.phase.Phase;
import fr.siamois.domain.models.recordingunit.RecordingUnit;
import fr.siamois.domain.models.specimen.Specimen;
import fr.siamois.domain.models.vocabulary.Concept;
import fr.siamois.infrastructure.database.repositories.ContainerRepository;
import fr.siamois.infrastructure.database.repositories.DocumentRepository;
import fr.siamois.infrastructure.database.repositories.actionunit.ActionUnitRepository;
import fr.siamois.infrastructure.database.repositories.vocabulary.ConceptRepository;
import fr.siamois.infrastructure.dataimport.ImportSchema;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import fr.siamois.utils.PersonLinkDiagnostics;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.*;

/**
 * The documents of an imported project, with their links to the recording units, finds, phases and containers they
 * name. A name that matches nothing does not stop the import: it is kept in the document's comments.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DocumentSeeder {

    private static final int FLUSH_CHUNK_SIZE = 100;
    private final DocumentRepository documentRepository;
    private final ActionUnitRepository actionUnitRepository;
    private final ContainerRepository containerRepository;
    private final ConceptRepository conceptRepository;
    private final ConceptSeeder conceptSeeder;
    private final PersonSeeder personSeeder;

    @PersistenceContext
    private EntityManager entityManager;

    /** A person as a file names them: first and last names told apart, or the text as written when they are not. */
    public record PersonName(String firstname, String lastname, String raw) {
    }

    public record DocumentSpecs(String identifier, String title, ConceptSeeder.ConceptKey type,
                                ConceptSeeder.ConceptKey category, String description,
                                Set<ConceptSeeder.ConceptKey> supportNatures, String format,
                                List<PersonName> authors, List<PersonName> contributors, String publisher,
                                OffsetDateTime productionDate, Integer itemCount, List<String> elements,
                                List<String> containers, String comments, Integer excelRowNumber) {
    }

    /** What the lines of a seed share. */
    private record Context(ActionUnit project, Person importer,
                           ElementNames units, ElementNames finds, ElementNames phases,
                           Map<String, Long> containers, Map<ConceptSeeder.ConceptKey, Concept> concepts,
                           Map<String, Person> persons) {
    }

    public void seed(List<DocumentSpecs> specs, Long projectId, ImportProgress progress, SeedCounts seedCounts) {
        if (specs.isEmpty()) return;

        Context context = contextOf(projectId);
        Map<String, Document> existing = new HashMap<>();
        documentRepository.findAllByActionUnitId(projectId).forEach(d -> existing.put(d.getIdentifier(), d));

        Set<String> seen = new HashSet<>();
        int created = 0;
        int updated = 0;
        int pending = 0;
        List<Document> chunk = new ArrayList<>();
        for (DocumentSpecs spec : specs) {
            if (!seen.add(spec.identifier())) continue;
            Document document = existing.get(spec.identifier());
            if (document == null) {
                document = new Document();
                document.setIdentifier(spec.identifier());
                document.setActionUnit(context.project());
                document.setCreatedByInstitution(context.project().getCreatedByInstitution());
                document.setCreatedBy(ImportActor.creatorOr(context::importer));
                apply(spec, document, context);
                documentRepository.save(document);
                created++;
            } else {
                apply(spec, document, context);
                updated++;
            }
            chunk.add(document);
            if (++pending == FLUSH_CHUNK_SIZE) {
                flush(chunk);
                progress.advance(pending);
                pending = 0;
            }
        }
        flush(chunk);
        progress.advance(specs.size() - (created + updated) + pending);
        seedCounts.recordCounts(ImportSchema.DOCUMENT, created, updated, specs.size() - created - updated);
    }

    /** Flushes what the lines wrote; when the database refuses, says which documents and which persons were in it. */
    private void flush(List<Document> chunk) {
        try {
            entityManager.flush();
        } catch (RuntimeException e) {
            log.error("[diag doublon] échec de l'écriture de {} documents : {}", chunk.size(),
                    chunk.stream().map(d -> d.getIdentifier() + " auteurs=" + PersonLinkDiagnostics.ids(d.getAuthors())
                            + " contributeurs=" + PersonLinkDiagnostics.ids(d.getContributors()))
                            .collect(java.util.stream.Collectors.joining("; ")), e);
            throw e;
        } finally {
            chunk.clear();
        }
    }

    private Context contextOf(Long projectId) {
        ActionUnit project = actionUnitRepository.findById(projectId)
                .orElseThrow(() -> new IllegalStateException("Projet introuvable"));
        Map<String, Long> containers = new HashMap<>();
        containerRepository.findAllByActionUnitId(projectId)
                .forEach(c -> containers.put(c.getIdentifier(), c.getId()));
        return new Context(project,
                personSeeder.resolveCached(new HashMap<>(), ImportSchema.SIAMOIS_SYSTEM, project.getCreatedByInstitution()),
                new ElementNames(documentRepository.findRecordingUnitIdentifiers(projectId)),
                new ElementNames(documentRepository.findSpecimenIdentifiers(projectId)),
                new ElementNames(documentRepository.findPhaseIdentifiers(projectId)),
                containers, new HashMap<>(), new HashMap<>());
    }

    /** Writes what the line says; an empty cell leaves what the document already has, and links are only added. */
    private void apply(DocumentSpecs spec, Document document, Context context) {
        try {
            Institution institution = context.project().getCreatedByInstitution();
            set(truncated(spec.title(), Document.MAX_TITLE_LENGTH), document::setTitle);
            set(concept(spec.type(), context), document::setType);
            set(concept(spec.category(), context), document::setCategory);
            set(spec.description(), document::setDescription);
            set(spec.format(), document::setFormat);
            set(spec.publisher(), document::setPublisher);
            set(spec.productionDate(), document::setProductionDate);
            set(spec.itemCount(), document::setItemCount);
            spec.supportNatures().forEach(key -> document.getSupportNatures().add(concept(key, context)));

            List<String> unknown = new ArrayList<>();
            addPersons(spec.authors(), document.getAuthors(), institution, context, unknown);
            addPersons(spec.contributors(), document.getContributors(), institution, context, unknown);
            traceLinkedPersons(spec, document);
            spec.elements().forEach(name -> link(name, document, context, unknown));
            spec.containers().stream().map(context.containers()::get).filter(Objects::nonNull)
                    .forEach(id -> document.getContainers().add(entityManager.getReference(Container.class, id)));

            set(commentsOf(spec.comments(), unknown), document::setComments);
        } catch (Exception e) {
            throw new IllegalStateException("[Document ligne " + spec.excelRowNumber() + "] '" + spec.identifier()
                    + "' : " + e.getMessage(), e);
        }
    }

    /** A debug line with the persons the line links, and a warning if one is linked twice (see {@link PersonLinkDiagnostics}). */
    private static void traceLinkedPersons(DocumentSpecs spec, Document document) {
        String owner = "document ligne " + spec.excelRowNumber() + " " + spec.identifier();
        log.debug("[diag doublon] {} : auteurs={} contributeurs={}", owner,
                PersonLinkDiagnostics.ids(document.getAuthors()), PersonLinkDiagnostics.ids(document.getContributors()));
        PersonLinkDiagnostics.warnOnSamePersonTwice(log, owner, "authors", document.getAuthors());
        PersonLinkDiagnostics.warnOnSamePersonTwice(log, owner, "contributors", document.getContributors());
    }

    private static <T> void set(T value, java.util.function.Consumer<T> setter) {
        if (value != null) setter.accept(value);
    }

    static String truncated(String value, int maxLength) {
        return value == null || value.length() <= maxLength ? value : value.substring(0, maxLength);
    }

    private static String commentsOf(String comments, List<String> unknown) {
        if (unknown.isEmpty()) return comments;
        String note = "Non trouvé à l'import : " + String.join(", ", unknown);
        String result = comments == null ? note : comments + "\n" + note;
        return truncated(result, Document.MAX_DESCRIPTION_LENGTH);
    }

    private void addPersons(List<PersonName> names, Set<Person> target, Institution institution, Context context,
                            List<String> unknown) {
        for (PersonName name : names) {
            if (name.lastname() == null) {
                unknown.add(name.raw());
                continue;
            }
            target.add(context.persons().computeIfAbsent(name.raw().toLowerCase(Locale.ROOT),
                    k -> personSeeder.findOrCreateByName(name.firstname(), name.lastname(), institution)));
        }
    }

    private void link(String name, Document document, Context context, List<String> unknown) {
        Set<Long> units = context.units().find(name);
        Set<Long> finds = context.finds().find(name);
        Set<Long> phases = context.phases().find(name);
        units.forEach(id -> document.getRecordingUnits().add(entityManager.getReference(RecordingUnit.class, id)));
        finds.forEach(id -> document.getFinds().add(entityManager.getReference(Specimen.class, id)));
        phases.forEach(id -> document.getPhases().add(entityManager.getReference(Phase.class, id)));
        if (units.isEmpty() && finds.isEmpty() && phases.isEmpty()) {
            unknown.add(name);
        }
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
