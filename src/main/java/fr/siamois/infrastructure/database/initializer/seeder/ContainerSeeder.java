package fr.siamois.infrastructure.database.initializer.seeder;

import fr.siamois.domain.models.actionunit.ActionUnit;
import fr.siamois.domain.models.auth.Person;
import fr.siamois.domain.models.container.Container;
import fr.siamois.domain.models.misc.SeedCounts;
import fr.siamois.domain.models.vocabulary.Concept;
import fr.siamois.infrastructure.database.repositories.ContainerRepository;
import fr.siamois.infrastructure.database.repositories.actionunit.ActionUnitRepository;
import fr.siamois.infrastructure.database.repositories.vocabulary.ConceptRepository;
import fr.siamois.infrastructure.dataimport.ImportSchema;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.*;

/**
 * The containers of an imported project: those of the Contenants sheet, and those the finds name without a line of
 * their own, created with their identifier only.
 */
@Service
@RequiredArgsConstructor
public class ContainerSeeder {

    private final ContainerRepository containerRepository;
    private final ActionUnitRepository actionUnitRepository;
    private final ConceptRepository conceptRepository;
    private final ConceptSeeder conceptSeeder;
    private final PersonSeeder personSeeder;

    public record ContainerSpecs(String identifier, ConceptSeeder.ConceptKey type, Integer excelRowNumber) {
    }

    /**
     * Creates the missing containers and gives an existing one the type its line carries.
     *
     * @param specs      the lines of the sheet; the first one wins for an identifier given twice
     * @param referenced the identifiers named by other records
     */
    public void seed(List<ContainerSpecs> specs, Set<String> referenced, Long projectId, SeedCounts seedCounts) {
        if (specs.isEmpty() && referenced.isEmpty()) return;

        ActionUnit project = actionUnitRepository.findById(projectId)
                .orElseThrow(() -> new IllegalStateException("Projet introuvable"));
        Map<String, Container> existing = new HashMap<>();
        containerRepository.findAllByActionUnitId(projectId).forEach(c -> existing.put(c.getIdentifier(), c));
        Person author = personSeeder.resolveCached(new HashMap<>(), ImportSchema.SIAMOIS_SYSTEM,
                project.getCreatedByInstitution());

        List<Container> toSave = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        int created = 0;
        int updated = 0;
        for (ContainerSpecs spec : specs) {
            if (!seen.add(spec.identifier())) continue;
            Concept type = typeOf(spec, project.getCreatedByInstitution().getId());
            Container container = existing.get(spec.identifier());
            if (container == null) {
                toSave.add(newContainer(spec.identifier(), type, project, author));
                created++;
            } else if (type != null) {
                container.setType(type);
                toSave.add(container);
                updated++;
            }
        }
        for (String identifier : referenced) {
            if (seen.add(identifier) && !existing.containsKey(identifier)) {
                toSave.add(newContainer(identifier, null, project, author));
                created++;
            }
        }
        containerRepository.saveAll(toSave);
        seedCounts.recordCounts(ImportSchema.CONTAINER, created, updated, 0);
    }

    private Concept typeOf(ContainerSpecs spec, Long institutionId) {
        ConceptSeeder.ConceptKey key = spec.type();
        if (key == null) return null;
        return conceptRepository.findAllByExternalVocabularyIdIgnoreCaseAndExternalIdIgnoreCaseIn(
                        key.vocabularyExtId(), Set.of(key.conceptExtId().toLowerCase())).stream()
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("[Contenant ligne " + spec.excelRowNumber() + "] '"
                        + spec.identifier() + "'",
                        MissingConceptException.of(conceptSeeder, key, institutionId)));
    }

    private static Container newContainer(String identifier, Concept type, ActionUnit project, Person author) {
        Container container = new Container();
        container.setIdentifier(identifier);
        container.setType(type);
        container.setActionUnit(project);
        container.setCreatedByInstitution(project.getCreatedByInstitution());
        container.setCreatedBy(ImportActor.creatorOr(() -> author));
        return container;
    }
}
