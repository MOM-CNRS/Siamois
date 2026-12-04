package fr.siamois.domain.services.actionunit.template;

import fr.siamois.domain.models.UserInfo;
import fr.siamois.domain.models.settings.tableconfig.ConfigurableTable;
import fr.siamois.domain.services.actionunit.DefaultProjectDefinition;
import fr.siamois.domain.services.settings.tableconfig.TableFieldConfigService;
import fr.siamois.infrastructure.database.repositories.vocabulary.ConceptRepository;
import fr.siamois.utils.context.ExecutionContextHolder;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * The Musée national de Préhistoire template: the default project, then the museum's fields as additional fields of the
 * types they concern (see {@link MuseeProjectDefinition}). A field is created on the first type that carries it, then
 * reused from the catalog on the others. A type the default project does not have yet, or a step that fails, is logged
 * and skipped rather than failing the creation.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class MuseeProjectTemplateApplier implements ProjectTemplateApplier {

    private final MuseeProjectDefinition definition;
    private final DefaultProjectDefinition commonCore;
    private final DefaultProjectTemplateApplier defaultApplier;
    private final ConceptRepository conceptRepository;
    private final TableFieldConfigService tableFieldConfigService;
    private final PlatformTransactionManager transactionManager;

    @Override
    public boolean supports(String templateId) {
        return ProjectTemplate.MUSEE_ID.equals(templateId);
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
            addExtraFields(newProjectId);
        } catch (RuntimeException e) {
            log.warn("The museum project {} could not be fully configured from {}", newProjectId, definition.thesaurusUrl(), e);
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

    private void addExtraFields(Long projectId) {
        List<ConfiguredType> configured = new ArrayList<>();
        for (DefaultProjectDefinition.Table table : commonCore.tables()) {
            for (DefaultProjectDefinition.Type type : table.types()) {
                configuredType(projectId, table.table(), type).ifPresent(configured::add);
            }
        }
        for (MuseeProjectDefinition.ExtraField field : definition.extraFields()) {
            List<ConfiguredType> targets = configured.stream()
                    .filter(type -> type.table() == field.table() && (field.types().isEmpty() || containsIgnoreCase(field.types(), type.label())))
                    .toList();
            for (String label : field.types()) {
                if (targets.stream().noneMatch(type -> type.label().equalsIgnoreCase(label))) {
                    log.warn("Museum template: type '{}' of table {} is not in the default project, field '{}' not added to it",
                            label, field.table(), field.name());
                }
            }
            boolean created = false;
            for (ConfiguredType type : targets) {
                boolean reuse = created;
                created = runSafely("field '" + field.name() + "' on " + type.label(), () -> addField(projectId, type, field, reuse)) || created;
            }
        }
    }

    private static boolean containsIgnoreCase(List<String> labels, String label) {
        return labels.stream().anyMatch(candidate -> candidate.equalsIgnoreCase(label));
    }

    private Optional<ConfiguredType> configuredType(Long projectId, ConfigurableTable table, DefaultProjectDefinition.Type type) {
        return conceptRepository.findConceptByExternalIdIgnoreCase(commonCore.externalVocabularyId(), type.concept())
                .flatMap(concept -> tableFieldConfigService.typeNameOf(projectId, table, concept.getId())
                        .map(name -> new ConfiguredType(table, type.label().toLowerCase(Locale.ROOT).equals(name.toLowerCase(Locale.ROOT)) ? name : type.label(),
                                concept.getId(), name)));
    }

    /** The first type creates the field; the next ones take it from the catalog, or create it again if that fails. */
    private void addField(Long projectId, ConfiguredType type, MuseeProjectDefinition.ExtraField spec, boolean fromCatalog) {
        if (fromCatalog) {
            try {
                tableFieldConfigService.addExistingField(projectId, type.table(), type.name(), spec.name());
                return;
            } catch (RuntimeException e) {
                log.debug("Museum template: '{}' is not in the catalog, created again on {}", spec.name(), type.label());
            }
        }
        tableFieldConfigService.createField(projectId, type.table(), type.name(), spec.name(), spec.fieldType(), spec.description());
    }

    private boolean runSafely(String what, Runnable work) {
        try {
            TransactionTemplate template = new TransactionTemplate(transactionManager);
            template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
            template.executeWithoutResult(status -> work.run());
            return true;
        } catch (RuntimeException e) {
            log.warn("Museum template: {} was not configured", what, e);
            return false;
        }
    }
}
