package fr.siamois.infrastructure.database.initializer.seeder;

import fr.siamois.domain.models.auth.Person;
import fr.siamois.domain.models.container.Container;
import fr.siamois.domain.models.institution.Institution;
import fr.siamois.domain.models.misc.ImportProgress;
import fr.siamois.domain.models.misc.SeedCounts;
import fr.siamois.domain.models.recordingunit.RecordingUnit;
import fr.siamois.domain.models.specimen.Specimen;
import fr.siamois.domain.models.vocabulary.Concept;
import fr.siamois.infrastructure.database.repositories.institution.InstitutionRepository;
import fr.siamois.infrastructure.database.repositories.specimen.SpecimenRepository;
import fr.siamois.infrastructure.database.repositories.vocabulary.ConceptRepository;
import fr.siamois.infrastructure.dataimport.ImportSchema;
import java.util.stream.Stream;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.*;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class SpecimenSeeder {

    private static final int FLUSH_CHUNK_SIZE = 100;

    private final InstitutionRepository institutionRepository;
    private final RecordingUnitSeeder recordingUnitSeeder;
    private final SpecimenRepository specimenRepository;
    private final fr.siamois.domain.services.SpecimenOriginLinks originLinks;
    private final fr.siamois.domain.services.ContainerSpecimenLinks containerSpecimenLinks;
    private final fr.siamois.infrastructure.database.repositories.ContainerRepository containerRepository;
    private final PersonSeeder personSeeder;
    private final ConceptRepository conceptRepository;
    private final ConceptSeeder conceptSeeder;

    @PersistenceContext
    private EntityManager entityManager;

    public record SpecimenSpecs(String fullIdentifier, Integer identifier,
                                     Set<ConceptSeeder.ConceptKey> material,
                                     ConceptSeeder.ConceptKey type,
                                     ConceptSeeder.ConceptKey interpretation,
                                     String authorEmail,
                                     String institutionIdentifier,
                                     List<String> authors,
                                     List<String> collectors,
                                     OffsetDateTime creationTime,
                                     RecordingUnitSeeder.RecordingUnitKey recordingUnitKey,
                                     String description,
                                     String comments,
                                     String isolationNumber,
                                     Integer taq,
                                     Integer tpq,
                                     String otherIdentifier,
                                     Set<ConceptSeeder.ConceptKey> chronologicalAttribution,
                                     Integer numberOfElements,
                                     OffsetDateTime collectionDate,
                                     ConceptSeeder.ConceptKey sanitaryState,
                                     Set<ConceptSeeder.ConceptKey> materialClass,
                                     Integer excelRowNumber,
                                     List<String> containers,
                                     List<DocumentSeeder.PersonName> collectorNames) {
        /** A find naming no container. */
        public SpecimenSpecs(String fullIdentifier,
                             Integer identifier,
                             Set<ConceptSeeder.ConceptKey> material,
                             ConceptSeeder.ConceptKey type,
                             ConceptSeeder.ConceptKey interpretation,
                             String authorEmail,
                             String institutionIdentifier,
                             List<String> authors,
                             List<String> collectors,
                             OffsetDateTime creationTime,
                             RecordingUnitSeeder.RecordingUnitKey recordingUnitKey,
                             String description,
                             String comments,
                             String isolationNumber,
                             Integer taq,
                             Integer tpq,
                             String otherIdentifier,
                             Set<ConceptSeeder.ConceptKey> chronologicalAttribution,
                             Integer numberOfElements,
                             OffsetDateTime collectionDate,
                             ConceptSeeder.ConceptKey sanitaryState,
                             Set<ConceptSeeder.ConceptKey> materialClass,
                             Integer excelRowNumber) {
            this(fullIdentifier, identifier, material, type, interpretation, authorEmail, institutionIdentifier, authors, collectors, creationTime, recordingUnitKey, description, comments, isolationNumber, taq, tpq, otherIdentifier, chronologicalAttribution, numberOfElements, collectionDate, sanitaryState, materialClass, excelRowNumber,
                    List.of(), List.of());
        }
    }

    /** The persons a file names without an address; a name that is not a first and a last name is left out. */
    private void addByName(List<Person> persons, List<DocumentSeeder.PersonName> names, Institution institution) {
        for (DocumentSeeder.PersonName name : names) {
            if (name.firstname() != null) {
                Person person = personSeeder.findOrCreateByName(name.firstname(), name.lastname(), institution);
                if (!persons.contains(person)) persons.add(person);
            }
        }
    }

    private List<Person> buildPersonList(Map<String, Person> personCache, List<String> emails, String fieldPrefix, Institution institution) {
        List<Person> persons = new ArrayList<>();
        if (emails == null) return persons;
        for (var email : emails) {
            persons.add(SeederUtils.field(fieldPrefix + "[" + email + "]", () -> personSeeder.resolveCached(personCache, email, institution)));
        }
        return persons;
    }

    // -------------------------------------------------------------------------
    // Bulk seeding: collect distinct lookup keys, fetch each reference type in a
    // handful of queries instead of per-row, then build + batch-write with periodic
    // flush+clear to bound the persistence context for large imports. Safe to chunk
    // (unlike SpatialUnitSeeder/RecordingUnitRelSeeder) since specimens never
    // reference each other, only externally pre-existing entities.
    // -------------------------------------------------------------------------

    public void seed(List<SpecimenSpecs> specs, Long institutionId) {
        seed(specs, institutionId, new ImportProgress());
    }

    public void seed(List<SpecimenSpecs> specs, Long institutionId, ImportProgress progress) {
        seed(specs, institutionId, progress, new SeedCounts());
    }

    public void seed(List<SpecimenSpecs> specs, Long institutionId, ImportProgress progress, SeedCounts seedCounts) {
        if (specs.isEmpty()) return;

        log.info("[SpecimenSeeder] starting seed of {} specs", specs.size());
        Map<String, Institution> institutionsByIdentifier = fetchInstitutions(specs);
        Map<String, Person> personCache = prefetchPersons(specs);
        Map<ConceptSeeder.ConceptKey, Concept> conceptsByKey = fetchConcepts(specs);
        Map<RecordingUnitSeeder.RecordingUnitKey, RecordingUnit> recordingUnitsByKey =
                recordingUnitSeeder.bulkGetRecordingUnitsFromKeys(
                        specs.stream().map(SpecimenSpecs::recordingUnitKey).filter(Objects::nonNull).collect(Collectors.toSet()),
                        institutionId);
        log.info("[SpecimenSeeder] bulk-fetch done (institutions={}, persons={}, concepts={}, recordingUnits={})",
                institutionsByIdentifier.size(), personCache.size(), conceptsByKey.size(), recordingUnitsByKey.size());

        List<Specimen> built = new ArrayList<>();
        for (int i = 0; i < specs.size(); i++) {
            built.add(buildSpecimen(specs.get(i), i, institutionsByIdentifier, personCache, conceptsByKey, recordingUnitsByKey));
        }

        log.info("[SpecimenSeeder] {} specs built, resolving existing specimens...", built.size());
        Map<String, Specimen> existingByKey = fetchExistingSpecimens(built);
        log.info("[SpecimenSeeder] existing-specimen lookup done ({} existing found)", existingByKey.size());

        List<Specimen> toInsert = new ArrayList<>();
        List<Specimen> toUpdate = new ArrayList<>();
        Set<String> queuedKeys = new HashSet<>();
        for (Specimen sp : built) {
            String key = dedupKey(sp);
            if (!queuedKeys.add(key)) continue; // in-batch duplicate, keep first build already queued
            Specimen existing = existingByKey.get(key);
            if (existing != null) {
                mergeSpecimenInto(sp, existing);
                toUpdate.add(existing);
            } else {
                toInsert.add(sp);
            }
        }
        log.info("[SpecimenSeeder] {} to insert, {} to update, in batches of {}", toInsert.size(), toUpdate.size(), FLUSH_CHUNK_SIZE);

        flushInBatches(toInsert, progress);
        flushInBatches(toUpdate, progress);
        linkContainers(specs, built, toInsert, toUpdate);
        // specs skipped as in-batch duplicates never went into toInsert/toUpdate,
        // so they'd otherwise never be accounted for in the running total.
        progress.advance(specs.size() - toInsert.size() - toUpdate.size());
        seedCounts.recordCounts(ImportSchema.SPECIMEN, toInsert.size(), toUpdate.size(),
                specs.size() - toInsert.size() - toUpdate.size());
    }

    /**
     * Overwrites the content fields of an already-persisted specimen with those of a freshly-built
     * one from a re-import, so re-importing the same file with corrected values updates the existing
     * row instead of being a no-op. Identity (fullIdentifier/recordingUnit/actionUnit) and provenance
     * (createdBy/creationTime) are left untouched.
     */
    private void mergeSpecimenInto(Specimen built, Specimen existing) {
        existing.setIdentifier(built.getIdentifier());
        existing.setType(built.getType());
        existing.setAuthors(built.getAuthors());
        existing.setCollectors(built.getCollectors());
        existing.setMaterial(built.getMaterial());
        existing.setNormalizedInterpretation(built.getNormalizedInterpretation());
        existing.setDescription(built.getDescription());
        existing.setComments(built.getComments());
        existing.setIsolationNumber(built.getIsolationNumber());
        existing.setTaq(built.getTaq());
        existing.setTpq(built.getTpq());
        existing.setOtherIdentifier(built.getOtherIdentifier());
        existing.setChronologicalAttribution(built.getChronologicalAttribution());
        existing.setNumberOfElements(built.getNumberOfElements());
        existing.setCollectionDate(built.getCollectionDate());
        existing.setSanitaryState(built.getSanitaryState());
        existing.setMaterialClass(built.getMaterialClass());
    }

    private Specimen buildSpecimen(SpecimenSpecs s, int index, Map<String, Institution> institutionsByIdentifier,
                                    Map<String, Person> personCache, Map<ConceptSeeder.ConceptKey, Concept> conceptsByKey,
                                    Map<RecordingUnitSeeder.RecordingUnitKey, RecordingUnit> recordingUnitsByKey) {
        try {
            Institution institution = SeederUtils.field("institutionIdentifier", () -> {
                Institution inst = institutionsByIdentifier.get(s.institutionIdentifier());
                if (inst == null) throw new IllegalStateException("Institution introuvable");
                return inst;
            });
            Long institutionId = institution.getId();

            Concept cat = SeederUtils.field("type", () -> {
                if (s.type() == null) throw new IllegalStateException("Type obligatoire manquant");
                Concept c = conceptsByKey.get(s.type());
                if (c == null) throw MissingConceptException.of(conceptSeeder, s.type(), institutionId);
                return c;
            });
            Set<Concept> material = resolveConcepts(conceptsByKey, "material", s.material(), institutionId);
            Concept interpretation = resolveOptionalConcept(conceptsByKey, "interpretation", s.interpretation(), institutionId);
            Set<Concept> chronologicalAttribution = resolveConcepts(conceptsByKey, "chronologicalAttribution", s.chronologicalAttribution(), institutionId);
            Concept sanitaryState = resolveOptionalConcept(conceptsByKey, "sanitaryState", s.sanitaryState(), institutionId);
            Set<Concept> materialClass = resolveConcepts(conceptsByKey, "materialClass", s.materialClass(), institutionId);
            Person author = SeederUtils.field("authorEmail", () -> personSeeder.resolveCached(personCache, s.authorEmail(), institution));

            List<Person> authors    = buildPersonList(personCache, s.authors,    "authors", institution);
            List<Person> collectors = buildPersonList(personCache, s.collectors, "collectors", institution);
            addByName(collectors, s.collectorNames(), institution);

            RecordingUnit ru = SeederUtils.field("UE", () -> {
                RecordingUnit found = recordingUnitsByKey.get(s.recordingUnitKey());
                if (found == null) throw new IllegalStateException("Recording unit introuvable");
                return found;
            });

            Specimen toGetOrCreate = new Specimen();
            toGetOrCreate.setCreatedByInstitution(institution);
            toGetOrCreate.setIdentifier(s.identifier);
            toGetOrCreate.setType(cat);
            toGetOrCreate.setCreatedBy(ImportActor.creatorOr(() -> author));
            toGetOrCreate.setFullIdentifier(s.fullIdentifier);
            toGetOrCreate.setRecordingUnit(ru);
            toGetOrCreate.setActionUnit(ru.getActionUnit());
            toGetOrCreate.setAuthors(authors);
            toGetOrCreate.setCollectors(collectors);
            toGetOrCreate.setCreationTime(s.creationTime);
            // mutable — Hibernate needs to write into this collection when merging onto an already-
            // persisted specimen during a re-import (Set.of() throws UnsupportedOperationException then)
            toGetOrCreate.setMaterial(material);
            toGetOrCreate.setNormalizedInterpretation(interpretation);
            toGetOrCreate.setDescription(s.description());
            toGetOrCreate.setComments(s.comments());
            toGetOrCreate.setIsolationNumber(s.isolationNumber());
            toGetOrCreate.setTaq(s.taq());
            toGetOrCreate.setTpq(s.tpq());
            toGetOrCreate.setOtherIdentifier(s.otherIdentifier());
            toGetOrCreate.setChronologicalAttribution(chronologicalAttribution);
            toGetOrCreate.setNumberOfElements(s.numberOfElements());
            toGetOrCreate.setCollectionDate(s.collectionDate());
            toGetOrCreate.setSanitaryState(sanitaryState);
            toGetOrCreate.setMaterialClass(materialClass);
            return toGetOrCreate;
        } catch (Exception e) {
            throw new IllegalStateException(
                    "[Spécimen ligne " + SeederUtils.lineNumber(s.excelRowNumber(), index) + "] '" + s.fullIdentifier() + "' : " + e.getMessage(), e);
        }
    }

    private static Set<ConceptSeeder.ConceptKey> orEmpty(Set<ConceptSeeder.ConceptKey> keys) {
        return keys == null ? Set.of() : keys;
    }

    private Set<Concept> resolveConcepts(Map<ConceptSeeder.ConceptKey, Concept> conceptsByKey, String fieldName,
                                         Set<ConceptSeeder.ConceptKey> keys, Long institutionId) {
        Set<Concept> result = new HashSet<>();
        orEmpty(keys).forEach(key -> result.add(resolveOptionalConcept(conceptsByKey, fieldName, key, institutionId)));
        return result;
    }

    private Concept resolveOptionalConcept(Map<ConceptSeeder.ConceptKey, Concept> conceptsByKey, String fieldName, ConceptSeeder.ConceptKey key, Long institutionId) {
        if (key == null) return null;
        return SeederUtils.field(fieldName, () -> {
            Concept c = conceptsByKey.get(key);
            if (c == null) throw MissingConceptException.of(conceptSeeder, key, institutionId);
            return c;
        });
    }

    private void flushInBatches(List<Specimen> toInsert, ImportProgress progress) {
        for (int i = 0; i < toInsert.size(); i += FLUSH_CHUNK_SIZE) {
            List<Specimen> chunk = toInsert.subList(i, Math.min(i + FLUSH_CHUNK_SIZE, toInsert.size()));
            specimenRepository.saveAll(chunk);
            linkOrigins(chunk);
            entityManager.flush();
            entityManager.clear();
            progress.advance(chunk.size());
            SeederUtils.logBatch("SpecimenSeeder", i + chunk.size(), FLUSH_CHUNK_SIZE, toInsert.size());
        }
    }

    /** The origin unit of the finds just saved, on relation_link (written as the import's file says, without checks). */
    private void linkOrigins(List<Specimen> chunk) {
        for (Specimen sp : chunk) {
            if (sp.getId() == null || sp.getRecordingUnit() == null || sp.getRecordingUnit().getId() == null) continue;
            Long projectId = sp.getActionUnit() == null ? null : sp.getActionUnit().getId();
            originLinks.relation().setParentsUnchecked(sp.getId(), Set.of(sp.getRecordingUnit().getId()),
                    sp.getCreatedByInstitution().getId(), projectId);
        }
    }

    /**
     * The containers the lines name, for the finds just saved; a find on several lines is in all of their containers.
     * A find whose lines name none keeps the ones it has.
     */
    private void linkContainers(List<SpecimenSpecs> specs, List<Specimen> built, List<Specimen> inserted,
                                List<Specimen> updated) {
        Map<String, Set<String>> namedByFind = new HashMap<>();
        for (int i = 0; i < built.size(); i++) {
            List<String> named = specs.get(i).containers();
            if (!named.isEmpty()) {
                namedByFind.computeIfAbsent(dedupKey(built.get(i)), k -> new LinkedHashSet<>()).addAll(named);
            }
        }
        if (namedByFind.isEmpty()) return;

        Map<Long, Map<String, Long>> containersByProject = new HashMap<>();
        Stream.concat(inserted.stream(), updated.stream()).forEach(sp -> {
            Set<String> named = namedByFind.get(dedupKey(sp));
            if (named == null || sp.getId() == null) return;
            Long projectId = sp.getRecordingUnit().getActionUnit().getId();
            Map<String, Long> ids = containersByProject.computeIfAbsent(projectId, id -> containerRepository
                    .findAllByActionUnitId(id).stream()
                    .collect(Collectors.toMap(Container::getIdentifier, Container::getId, (a, b) -> a)));
            Set<Long> parents = named.stream().map(ids::get).filter(Objects::nonNull).collect(Collectors.toSet());
            containerSpecimenLinks.relation().setParentsUnchecked(sp.getId(), parents,
                    sp.getCreatedByInstitution().getId(), projectId);
        });
    }

    private String dedupKey(Specimen sp) {
        return sp.getCreatedByInstitution().getId() + "|" + sp.getRecordingUnit().getFullIdentifier()
                + "|" + sp.getRecordingUnit().getActionUnit().getFullIdentifier() + "|" + sp.getFullIdentifier();
    }

    /**
     * Grouped by (institution, action unit) only — NOT by recording unit — so this stays a handful of
     * queries even when there are thousands of recording units, each with only one or two specimens.
     * Grouping by recording unit here (as earlier revisions did) degenerates to one query per recording
     * unit for that common shape, which is effectively N+1 again and can silently stall this whole step.
     */
    private Map<String, Specimen> fetchExistingSpecimens(List<Specimen> built) {
        record GroupKey(Long institutionId, String actionUnitFullIdentifier) {}
        Set<GroupKey> groups = new HashSet<>();
        for (Specimen sp : built) {
            groups.add(new GroupKey(sp.getCreatedByInstitution().getId(), sp.getRecordingUnit().getActionUnit().getFullIdentifier()));
        }
        Map<String, Specimen> result = new HashMap<>();
        for (GroupKey key : groups) {
            List<Specimen> existingOnes = specimenRepository.findAllByInstitutionIdAndActionUnitFullIdentifier(
                    key.institutionId(), key.actionUnitFullIdentifier());
            originLinks.fill(existingOnes);
            for (Specimen existing : existingOnes) {
                if (existing.getRecordingUnit() != null) result.put(dedupKey(existing), existing);
            }
        }
        return result;
    }

    private Map<String, Institution> fetchInstitutions(List<SpecimenSpecs> specs) {
        Set<String> identifiers = specs.stream().map(SpecimenSpecs::institutionIdentifier)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        if (identifiers.isEmpty()) return Map.of();
        return institutionRepository.findAllByIdentifierIn(identifiers).stream()
                .collect(Collectors.toMap(Institution::getIdentifier, i -> i, (a, b) -> a));
    }

    private Map<String, Person> prefetchPersons(List<SpecimenSpecs> specs) {
        List<String> nameLastNameStrings = new ArrayList<>();
        for (SpecimenSpecs s : specs) {
            nameLastNameStrings.add(s.authorEmail());
            if (s.authors() != null) nameLastNameStrings.addAll(s.authors());
            if (s.collectors() != null) nameLastNameStrings.addAll(s.collectors());
        }
        return personSeeder.prefetchByNameLastName(nameLastNameStrings);
    }

    private Map<ConceptSeeder.ConceptKey, Concept> fetchConcepts(List<SpecimenSpecs> specs) {
        Map<String, Set<String>> lowerIdcsByVocab = new HashMap<>();
        for (SpecimenSpecs s : specs) {
            addConceptKey(lowerIdcsByVocab, s.type());
            orEmpty(s.material()).forEach(key -> addConceptKey(lowerIdcsByVocab, key));
            addConceptKey(lowerIdcsByVocab, s.interpretation());
            orEmpty(s.chronologicalAttribution()).forEach(key -> addConceptKey(lowerIdcsByVocab, key));
            addConceptKey(lowerIdcsByVocab, s.sanitaryState());
            orEmpty(s.materialClass()).forEach(key -> addConceptKey(lowerIdcsByVocab, key));
        }
        Map<ConceptSeeder.ConceptKey, Concept> result = new HashMap<>();
        for (var entry : lowerIdcsByVocab.entrySet()) {
            for (Concept c : conceptRepository.findAllByExternalVocabularyIdIgnoreCaseAndExternalIdIgnoreCaseIn(entry.getKey(), entry.getValue())) {
                result.put(new ConceptSeeder.ConceptKey(entry.getKey(), c.getExternalId()), c);
            }
        }
        return result;
    }

    private void addConceptKey(Map<String, Set<String>> lowerIdcsByVocab, ConceptSeeder.ConceptKey key) {
        if (key == null) return;
        lowerIdcsByVocab.computeIfAbsent(key.vocabularyExtId(), k -> new HashSet<>()).add(key.conceptExtId().toLowerCase());
    }
}
