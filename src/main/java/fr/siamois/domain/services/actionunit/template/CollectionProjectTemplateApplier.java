package fr.siamois.domain.services.actionunit.template;

import fr.siamois.domain.models.UserInfo;
import fr.siamois.domain.models.relation.RelationKind;
import fr.siamois.domain.models.settings.tableconfig.ConfigurableTable;
import fr.siamois.domain.services.actionunit.DefaultProjectDefinition;
import fr.siamois.domain.services.relation.RelationFieldSettingsService;
import fr.siamois.domain.services.settings.tableconfig.TableFieldConfigService;
import fr.siamois.dto.entity.PersonDTO;
import fr.siamois.infrastructure.database.repositories.vocabulary.ConceptRepository;
import fr.siamois.utils.context.ExecutionContextHolder;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * The museum and collection template: the default project, then the fields of the complementary thesaurus as additional
 * fields (and relation fields) of the types they concern (see {@link CollectionProjectDefinition}). A field is created
 * on the first type that carries it, then reused from the catalog on the others. Nothing here reads the complementary
 * thesaurus: it is not imported. A type the default project does not have, or a step that fails, is logged and skipped
 * rather than failing the creation.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class CollectionProjectTemplateApplier implements ProjectTemplateApplier {

    private final CollectionProjectDefinition definition;
    private final DefaultProjectDefinition commonCore;
    private final DefaultProjectTemplateApplier defaultApplier;
    private final ConceptRepository conceptRepository;
    private final TableFieldConfigService tableFieldConfigService;
    private final RelationFieldSettingsService relationFieldSettingsService;
    private final PlatformTransactionManager transactionManager;

    @Override
    public boolean supports(String templateId) {
        return ProjectTemplate.COLLECTION_ID.equals(templateId);
    }

    @Override
    public boolean transactional() {
        return false;
    }

    @Override
    public void apply(UserInfo info, String templateId, Long newProjectId) {
        defaultApplier.apply(info, ProjectTemplate.DEFAULT_ID, newProjectId);
        UserInfo previous = ExecutionContextHolder.get();
        ExecutionContextHolder.set(info);
        try {
            addFields(info.getUser(), newProjectId);
        } catch (RuntimeException e) {
            log.warn("The collection project {} could not be fully configured from {}", newProjectId, definition.thesaurusUrl(), e);
        } finally {
            if (previous != null) {
                ExecutionContextHolder.set(previous);
            } else {
                ExecutionContextHolder.clear();
            }
        }
    }

    /** A type of the default project once configured in the project. */
    private record ConfiguredType(ConfigurableTable table, String label, Long conceptId, String name) {
    }

    private void addFields(PersonDTO caller, Long projectId) {
        List<ConfiguredType> configured = new ArrayList<>();
        for (DefaultProjectDefinition.Table table : commonCore.tables()) {
            for (DefaultProjectDefinition.Type type : table.types()) {
                configuredType(projectId, table.table(), type).ifPresent(configured::add);
            }
        }
        Set<String> missing = new LinkedHashSet<>();
        for (CollectionProjectDefinition.ExtraField field : definition.extraFields()) {
            List<ConfiguredType> targets = targetsOf(configured, field.table(), field.types(), missing);
            addEverywhere(projectId, targets, field.name(),
                    (type, reuse) -> addField(projectId, type, field, reuse));
        }
        for (CollectionProjectDefinition.RelationField field : definition.relationFields()) {
            List<ConfiguredType> targets = targetsOf(configured, field.table(), field.types(), missing);
            addEverywhere(projectId, targets, field.name(),
                    (type, reuse) -> addRelation(caller, projectId, type, field, reuse));
        }
        if (!missing.isEmpty()) {
            log.warn("Collection template: these types are not in the default project, their fields were not added: {}", missing);
        }
    }

    private interface Step {
        void run(ConfiguredType type, boolean fromCatalog);
    }

    /** The first type creates the field, the next ones reuse it. */
    private void addEverywhere(Long projectId, List<ConfiguredType> targets, String name, Step step) {
        boolean created = false;
        for (ConfiguredType type : targets) {
            boolean reuse = created;
            created = runSafely("field '" + name + "' on " + type.label(), () -> step.run(type, reuse)) || created;
        }
    }

    private static List<ConfiguredType> targetsOf(List<ConfiguredType> all, ConfigurableTable table, List<String> labels, Set<String> missing) {
        List<ConfiguredType> targets = all.stream()
                .filter(type -> type.table() == table && (labels.isEmpty() || labels.stream().anyMatch(label -> label.equalsIgnoreCase(type.label()))))
                .toList();
        for (String label : labels) {
            if (targets.stream().noneMatch(type -> type.label().equalsIgnoreCase(label))) {
                missing.add(table + "/" + label);
            }
        }
        return targets;
    }

    private Optional<ConfiguredType> configuredType(Long projectId, ConfigurableTable table, DefaultProjectDefinition.Type type) {
        return conceptRepository.findConceptByExternalIdIgnoreCase(commonCore.externalVocabularyId(), type.concept())
                .flatMap(concept -> tableFieldConfigService.typeNameOf(projectId, table, concept.getId())
                        .map(name -> new ConfiguredType(table, type.label(), concept.getId(), name)));
    }

    private void addField(Long projectId, ConfiguredType type, CollectionProjectDefinition.ExtraField spec, boolean fromCatalog) {
        if (fromCatalog && reuse(projectId, type, spec.name())) {
            return;
        }
        tableFieldConfigService.createField(projectId, type.table(), type.name(), spec.name(), spec.fieldType(), spec.description());
    }

    private void addRelation(PersonDTO caller, Long projectId, ConfiguredType type, CollectionProjectDefinition.RelationField spec,
                             boolean fromCatalog) {
        if (fromCatalog && reuse(projectId, type, spec.name())) {
            return;
        }
        relationFieldSettingsService.createRelationField(projectId, type.table(), type.name(), spec.name(), spec.description(),
                new RelationFieldSettingsService.Draft(RelationKind.SIMPLE, false, false, spec.mirror(), spec.targets()), caller);
    }

    private boolean reuse(Long projectId, ConfiguredType type, String name) {
        try {
            tableFieldConfigService.addExistingField(projectId, type.table(), type.name(), name);
            return true;
        } catch (RuntimeException e) {
            log.debug("Collection template: '{}' is not in the catalog, created again on {}", name, type.label());
            return false;
        }
    }

    private boolean runSafely(String what, Runnable work) {
        try {
            TransactionTemplate template = new TransactionTemplate(transactionManager);
            template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
            template.executeWithoutResult(status -> work.run());
            return true;
        } catch (RuntimeException e) {
            log.warn("Collection template: {} was not configured", what, e);
            return false;
        }
    }
}
