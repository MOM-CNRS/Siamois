package fr.siamois.infrastructure.database.initializer.seeder;


import fr.siamois.domain.models.auth.Person;
import fr.siamois.domain.models.institution.Institution;
import fr.siamois.domain.models.misc.SeedCounts;
import fr.siamois.domain.models.spatialunit.SpatialUnit;
import fr.siamois.domain.models.vocabulary.Concept;
import fr.siamois.infrastructure.database.repositories.SpatialUnitRepository;
import fr.siamois.infrastructure.database.repositories.institution.InstitutionRepository;
import fr.siamois.infrastructure.database.repositories.vocabulary.ConceptRepository;
import fr.siamois.infrastructure.dataimport.ImportSchema;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.stream.Collectors;


@Service
@RequiredArgsConstructor

public class SpatialUnitSeeder {
    private final PersonSeeder personSeeder;
    private final InstitutionRepository institutionRepository;
    private final ConceptRepository conceptRepository;
    private final SpatialUnitRepository spatialUnitRepository;


    /** The optional details of a place, as read from the sheet (null: the column is absent or the cell blank). */
    public record Details(String inseeCode, String localityName, String addressStreet, String addressPostcode,
                          String addressCity, String parcelSection, String parcelNumber, String shomMapNumber,
                          String comments) {
        public static final Details NONE = new Details(null, null, null, null, null, null, null, null, null);
    }

    public record SpatialUnitSpecs(String name, String typeVocabularyExtId, String typeConceptExtId, String authorEmail,
                                   String institutionIdentifier, Details details) {

        public SpatialUnitSpecs(String name, String typeVocabularyExtId, String typeConceptExtId, String authorEmail,
                                String institutionIdentifier) {
            this(name, typeVocabularyExtId, typeConceptExtId, authorEmail, institutionIdentifier, Details.NONE);
        }
    }

    public record SpatialUnitKey(String unitName) {}

    public SpatialUnit findSpatialUnitOrNull(String name, long institutionId) {
        Optional<SpatialUnit> opt = spatialUnitRepository.findByNameAndInstitution(name, institutionId);
        return opt.orElse(null);
    }


    /**
     * Bulk-seeds spatial units, resolving each spec's institution, type concept, author and
     * (self-referential) children, then persisting the newly-built ones in a single {@code saveAll}.
     *
     * @param specs spatial unit specs to seed; a no-op returning an empty map if empty
     * @return every resolved spatial unit (newly created or already-existing) keyed by name
     */
    public Map<String, SpatialUnit> seed(List<SpatialUnitSpecs> specs) {
        return seed(specs, new SeedCounts());
    }

    public Map<String, SpatialUnit> seed(List<SpatialUnitSpecs> specs, SeedCounts seedCounts) {
        if (specs.isEmpty()) return Map.of();

        Map<String, Institution> institutionsByIdentifier = fetchInstitutions(specs);
        Map<String, Person> personCache = personSeeder.prefetchByNameLastName(
                specs.stream().map(SpatialUnitSpecs::authorEmail).toList());
        Map<ConceptSeeder.ConceptKey, Concept> conceptsByKey = fetchConcepts(specs);

        Map<String, SpatialUnit> builtByName = buildEntities(specs, institutionsByIdentifier, personCache, conceptsByKey);
        Map<String, SpatialUnit> existingByKey = fetchExistingSpatialUnits(specs, institutionsByIdentifier);

        Map<String, SpatialUnit> result = new LinkedHashMap<>();
        List<SpatialUnit> toInsert = new ArrayList<>();
        List<SpatialUnit> toUpdate = new ArrayList<>();
        Set<String> queuedNames = new HashSet<>();
        for (int i = 0; i < specs.size(); i++) {
            resolveSpatialUnit(specs.get(i), i, builtByName, existingByKey, institutionsByIdentifier, queuedNames, toInsert, toUpdate, result);
        }

        if (!toInsert.isEmpty()) {
            spatialUnitRepository.saveAll(toInsert);
            SeederUtils.logBatch("SpatialUnitSeeder", toInsert.size(), toInsert.size(), toInsert.size());
        }
        if (!toUpdate.isEmpty()) {
            spatialUnitRepository.saveAll(toUpdate);
            SeederUtils.logBatch("SpatialUnitSeeder", toUpdate.size(), toUpdate.size(), toUpdate.size());
        }
        seedCounts.recordCounts(ImportSchema.SPATIAL_UNIT, toInsert.size(), toUpdate.size(),
                specs.size() - toInsert.size() - toUpdate.size());

        return result;
    }

    private Map<String, SpatialUnit> buildEntities(List<SpatialUnitSpecs> specs, Map<String, Institution> institutionsByIdentifier,
                                                     Map<String, Person> personCache, Map<ConceptSeeder.ConceptKey, Concept> conceptsByKey) {
        Map<String, SpatialUnit> builtByName = new LinkedHashMap<>();
        for (int i = 0; i < specs.size(); i++) {
            var s = specs.get(i);
            try {
                builtByName.put(s.name(), buildSpatialUnit(s, institutionsByIdentifier, personCache, conceptsByKey));
            } catch (Exception e) {
                throw new IllegalStateException(
                        "[Lieu Ligne " + (i + 1) + "] '" + s.name() + "' : " + e.getMessage(), e);
            }
        }
        return builtByName;
    }

    private SpatialUnit buildSpatialUnit(SpatialUnitSpecs s, Map<String, Institution> institutionsByIdentifier,
                                          Map<String, Person> personCache, Map<ConceptSeeder.ConceptKey, Concept> conceptsByKey) {
        Concept type = SeederUtils.field("type", () -> {
            Concept c = conceptsByKey.get(new ConceptSeeder.ConceptKey(s.typeVocabularyExtId(), s.typeConceptExtId()));
            if (c == null) throw new IllegalStateException("Concept introuvable");
            return c;
        });
        Person author = SeederUtils.field("auteur", () -> personSeeder.resolveCached(personCache, s.authorEmail(), institutionsByIdentifier.get(s.institutionIdentifier())));
        Institution institution = SeederUtils.field("institutionIdentifier", () -> {
            Institution inst = institutionsByIdentifier.get(s.institutionIdentifier());
            if (inst == null) throw new IllegalStateException("Institution introuvable");
            return inst;
        });

        SpatialUnit toGetOrCreate = new SpatialUnit();
        toGetOrCreate.setName(s.name());
        toGetOrCreate.setCreatedByInstitution(institution);
        toGetOrCreate.setCreatedBy(ImportActor.creatorOr(() -> author));
        toGetOrCreate.setType(type);
        applyDetails(toGetOrCreate, s.details());
        return toGetOrCreate;
    }

    private void resolveSpatialUnit(SpatialUnitSpecs s, int index, Map<String, SpatialUnit> builtByName,
                                     Map<String, SpatialUnit> existingByKey, Map<String, Institution> institutionsByIdentifier,
                                     Set<String> queuedNames, List<SpatialUnit> toInsert, List<SpatialUnit> toUpdate,
                                     Map<String, SpatialUnit> result) {
        try {
            SpatialUnit built = builtByName.get(s.name());

            SpatialUnit existing = findExistingSpatialUnit(s, institutionsByIdentifier, existingByKey);
            if (existing != null) {
                // multiple spec rows can share the same name — merge and queue the existing entity
                // for update only once, or saveAll would update the same object twice
                if (queuedNames.add(s.name())) {
                    mergeSpatialUnitInto(built, existing);
                    toUpdate.add(existing);
                }
                result.put(s.name(), existing);
                return;
            }
            // multiple spec rows can share the same name (last-write-wins in builtByName above) —
            // only queue the built entity once, or saveAll would insert the same object twice
            if (queuedNames.add(s.name())) {
                toInsert.add(built);
            }
            result.put(s.name(), built);
        } catch (Exception e) {
            throw new IllegalStateException(
                    "[Lieu Ligne " + (index + 1) + "] '" + s.name() + "' : " + e.getMessage(), e);
        }
    }

    /**
     * Overwrites the content fields of an already-persisted spatial unit with those of a
     * freshly-built one from a re-import, so re-importing the same file with corrected values
     * updates the existing row instead of being a no-op. Identity (name/institution) and
     * provenance (createdBy/creationTime) are left untouched.
     */
    private void mergeSpatialUnitInto(SpatialUnit built, SpatialUnit existing) {
        existing.setType(built.getType());
        // A blank cell leaves the stored value alone: only what the sheet gives is overwritten.
        if (built.getInseeCode() != null) existing.setInseeCode(built.getInseeCode());
        if (built.getLocalityName() != null) existing.setLocalityName(built.getLocalityName());
        if (built.getAddressStreet() != null) existing.setAddressStreet(built.getAddressStreet());
        if (built.getAddressPostcode() != null) existing.setAddressPostcode(built.getAddressPostcode());
        if (built.getAddressCity() != null) existing.setAddressCity(built.getAddressCity());
        if (built.getParcelSection() != null) existing.setParcelSection(built.getParcelSection());
        if (built.getParcelNumber() != null) existing.setParcelNumber(built.getParcelNumber());
        if (built.getShomMapNumber() != null) existing.setShomMapNumber(built.getShomMapNumber());
        if (built.getComments() != null) existing.setComments(built.getComments());
    }

    private static void applyDetails(SpatialUnit unit, Details details) {
        if (details == null) return;
        unit.setInseeCode(details.inseeCode());
        unit.setLocalityName(details.localityName());
        unit.setAddressStreet(details.addressStreet());
        unit.setAddressPostcode(details.addressPostcode());
        unit.setAddressCity(details.addressCity());
        unit.setParcelSection(details.parcelSection());
        unit.setParcelNumber(details.parcelNumber());
        unit.setShomMapNumber(details.shomMapNumber());
        unit.setComments(details.comments());
    }

    private SpatialUnit findExistingSpatialUnit(SpatialUnitSpecs s, Map<String, Institution> institutionsByIdentifier,
                                                 Map<String, SpatialUnit> existingByKey) {
        Institution institution = institutionsByIdentifier.get(s.institutionIdentifier());
        return institution != null ? existingByKey.get(existingDedupKey(institution.getId(), s.name())) : null;
    }

    private Map<String, Institution> fetchInstitutions(List<SpatialUnitSpecs> specs) {
        Set<String> identifiers = specs.stream().map(SpatialUnitSpecs::institutionIdentifier)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        if (identifiers.isEmpty()) return Map.of();
        return institutionRepository.findAllByIdentifierIn(identifiers).stream()
                .collect(Collectors.toMap(Institution::getIdentifier, i -> i, (a, b) -> a));
    }

    private Map<ConceptSeeder.ConceptKey, Concept> fetchConcepts(List<SpatialUnitSpecs> specs) {
        Map<String, Set<String>> lowerIdcsByVocab = new HashMap<>();
        for (SpatialUnitSpecs s : specs) {
            if (s.typeVocabularyExtId() == null || s.typeConceptExtId() == null) continue;
            lowerIdcsByVocab.computeIfAbsent(s.typeVocabularyExtId(), k -> new HashSet<>()).add(s.typeConceptExtId().toLowerCase());
        }
        Map<ConceptSeeder.ConceptKey, Concept> result = new HashMap<>();
        for (var entry : lowerIdcsByVocab.entrySet()) {
            for (Concept c : conceptRepository.findAllByExternalVocabularyIdIgnoreCaseAndExternalIdIgnoreCaseIn(entry.getKey(), entry.getValue())) {
                result.put(new ConceptSeeder.ConceptKey(entry.getKey(), c.getExternalId()), c);
            }
        }
        return result;
    }

    private Map<String, SpatialUnit> fetchExistingSpatialUnits(List<SpatialUnitSpecs> specs, Map<String, Institution> institutionsByIdentifier) {
        Map<Long, List<String>> namesByInstitutionId = new HashMap<>();
        for (SpatialUnitSpecs s : specs) {
            Institution inst = institutionsByIdentifier.get(s.institutionIdentifier());
            if (inst == null) continue;
            namesByInstitutionId.computeIfAbsent(inst.getId(), k -> new ArrayList<>()).add(s.name().toUpperCase());
        }
        Map<String, SpatialUnit> result = new HashMap<>();
        for (var entry : namesByInstitutionId.entrySet()) {
            for (SpatialUnit su : spatialUnitRepository.findAllByNameInAndInstitution(entry.getValue(), entry.getKey())) {
                result.put(existingDedupKey(entry.getKey(), su.getName()), su);
            }
        }
        return result;
    }

    private String existingDedupKey(Long institutionId, String name) {
        return institutionId + "|" + name.toUpperCase();
    }
}
