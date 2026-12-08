package fr.siamois.domain.services.actionunit;

import fr.siamois.domain.models.UserInfo;
import fr.siamois.domain.models.exceptions.api.InvalidEndpointException;
import fr.siamois.dto.entity.vocabulary.ConceptDTO;
import fr.siamois.dto.entity.vocabulary.VocabularyDTO;
import fr.siamois.domain.models.form.config.FieldDefault;
import fr.siamois.domain.models.form.config.FormConfig;
import fr.siamois.domain.models.form.customfield.CustomField;
import fr.siamois.domain.models.form.customfield.vocabulary.CustomFieldConcept;
import fr.siamois.domain.models.form.customfield.vocabulary.CustomFieldConceptFromFieldCode;
import fr.siamois.domain.models.settings.tableconfig.ConfigurableTable;
import fr.siamois.domain.models.settings.tableconfig.TypeFormConfig;
import fr.siamois.domain.models.vocabulary.Concept;
import fr.siamois.domain.models.vocabulary.Vocabulary;
import fr.siamois.domain.models.relation.RelationKind;
import fr.siamois.domain.services.form.FormConfigService;
import fr.siamois.domain.services.form.layout.FormLayoutService;
import fr.siamois.domain.services.relation.RelationFieldSettingsService;
import fr.siamois.domain.services.relation.RelationRuleService;
import fr.siamois.domain.services.relation.RelationScope;
import fr.siamois.infrastructure.database.repositories.relation.RelationDefinitionRepository;
import fr.siamois.infrastructure.database.repositories.relation.RelationField;
import fr.siamois.domain.services.settings.tableconfig.TableFieldConfigService;
import fr.siamois.domain.services.vocabulary.CodeSourceService;
import fr.siamois.domain.services.vocabulary.FieldCodeResolver;
import fr.siamois.infrastructure.database.repositories.vocabulary.ConceptRepository;
import fr.siamois.infrastructure.database.repositories.vocabulary.VocabularyRepository;
import fr.siamois.ui.table.definitions.SystemFieldCatalog;
import fr.siamois.utils.context.ExecutionContextHolder;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Configures a new project from the {@link DefaultProjectDefinition}: for each table, the types the definition names, and for
 * each type the vocabulary of its fields: the subtree of the field's own code in the thesaurus, when the thesaurus
 * defines it. Which of those values a type offers is not decided here: the thesaurus relates them to the type, and the
 * {@code RELATED_TO_TYPE} rule of the layouts reads that relation. A field the thesaurus restricts to a single value for a type
 * starts with it: the definition's {@code defaults}.
 * The types of each table are redirected to the thesaurus ({@link CodeSourceService}), so they are its candidates.
 *
 * <p>Nothing here reads the thesaurus: it was imported when the application started
 * ({@code DefaultProjectThesaurusInitializer}). A step whose concept, collection or code is not in the local database is
 * skipped rather than failing project creation, which has already committed when this runs.
 *
 * <p>The seeding runs after the creation's transaction committed, when its entity manager is still bound but would never
 * flush: a service that joins that transaction writes nothing. Each table's code source and each type is therefore written
 * in a transaction of its own, so one failing type loses only itself.
 *
 * <p>The table configuration is read and written in the context of a user (their institution), which a REST request does
 * not bind to its thread the way a JSF one does: the caller hands it over, and it is bound here for the seeding.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ThesaurusProjectConfigSeeder {

    private static final int MIN_CODE = 1;
    private static final int MAX_CODE = 999;

    private final DefaultProjectDefinition definition;
    private final VocabularyRepository vocabularyRepository;
    private final ConceptRepository conceptRepository;
    private final FieldCodeResolver fieldCodeResolver;
    private final CodeSourceService codeSourceService;
    private final TableFieldConfigService tableFieldConfigService;
    private final FormConfigService formConfigService;
    private final FormLayoutService formLayoutService;
    private final RelationFieldSettingsService relationFieldSettingsService;
    private final fr.siamois.domain.services.form.layout.FormLayoutSeeds formLayoutSeeds;
    private final PlatformTransactionManager transactionManager;
    private final RelationDefinitionRepository relationDefinitionRepository;
    private final RelationRuleService relationRuleService;

    /**
     * What a template changes to the default project: the fields read in another thesaurus, each as the subtree of a
     * branch of it, and the types of the tables whose type list is one of those fields.
     *
     * @param thesaurus the URL of the other thesaurus, e.g. {@code https://thesaurus.mom.fr/?idt=th354}
     * @param fields    field code to the identifier of its branch there
     */
    public record Overlay(String thesaurus, Map<String, String> fields, List<DefaultProjectDefinition.Table> tables) {

        private static final String MARKER = "?idt=";

        public static final Overlay NONE = new Overlay("", Map.of(), List.of());

        public String vocabularyId() {
            return thesaurus.substring(thesaurus.indexOf(MARKER) + MARKER.length());
        }

        ConceptDTO branchOf(String fieldCode) {
            return ConceptDTO.builder()
                    .externalId(fields.get(fieldCode))
                    .vocabulary(VocabularyDTO.builder()
                            .baseUri(thesaurus.substring(0, thesaurus.indexOf(MARKER)))
                            .externalVocabularyId(vocabularyId())
                            .build())
                    .deleted(false)
                    .build();
        }

        DefaultProjectDefinition.Table tableOr(DefaultProjectDefinition.Table fallback) {
            return tables.stream().filter(t -> t.table() == fallback.table()).findFirst().orElse(fallback);
        }
    }

    public void seed(UserInfo info, Long projectId) {
        seed(info, projectId, Overlay.NONE);
    }

    /** The default project, changed by the overlay. The overlay's branches are read from its server. */
    public void seed(UserInfo info, Long projectId, Overlay overlay) {
        UserInfo previous = ExecutionContextHolder.get();
        ExecutionContextHolder.set(info);
        try {
            seedAll(info, projectId, overlay);
        } catch (RuntimeException e) {
            log.warn("The default project {} could not be configured from {}", projectId, definition.thesaurusUrl(), e);
        } finally {
            if (previous != null) {
                ExecutionContextHolder.set(previous);
            } else {
                ExecutionContextHolder.clear();
            }
        }
    }

    private void seedAll(UserInfo info, Long projectId, Overlay overlay) {
        Optional<Vocabulary> vocabulary = vocabularyRepository.findVocabularyByBaseUriAndVocabExternalId(
                definition.baseUri(), definition.externalVocabularyId());
        if (vocabulary.isEmpty()) {
            log.warn("Thesaurus {} is not imported: project {} starts without the default configuration",
                    definition.thesaurusUrl(), projectId);
            return;
        }
        overlay.fields().keySet().forEach(fieldCode -> useBranch(projectId, fieldCode, overlay));
        for (DefaultProjectDefinition.Table table : definition.tables()) {
            seedTable(info, projectId, vocabulary.get(), overlay.tableOr(table), overlay);
        }
        seedStratigraphyMirrors(info, projectId, vocabulary.get());
    }

    /**
     * Adds the definition's mirror pairs to the rules the project reads, which gives it a rule set of its own. A pair
     * whose concepts are missing, or already paired, is left out.
     */
    private void seedStratigraphyMirrors(UserInfo info, Long projectId, Vocabulary vocabulary) {
        if (definition.stratigraphyMirrors().isEmpty()) {
            return;
        }
        try {
            inNewTransaction(() -> {
                Long definitionId = relationDefinitionRepository
                        .findByField(RelationField.Stratigraphy.ORDER_SOURCE_FIELD).orElseThrow().getId();
                RelationRuleService.RuleSpec spec =
                        RelationRuleService.RuleSpec.of(relationRuleService.rulesFor(definitionId, projectId));
                Map<Long, Long> mirrors = new HashMap<>(spec.mirrorByConcept());
                definition.stratigraphyMirrors().forEach(pair -> addMirror(mirrors, vocabulary, pair));
                if (mirrors.size() == spec.mirrorByConcept().size()) {
                    return;
                }
                relationRuleService.save(definitionId,
                        RelationScope.project(info.getInstitution().getId(), projectId),
                        new RelationRuleService.RuleSpec(spec.noCycle(), spec.source(), spec.target(), spec.kinds(),
                                mirrors, spec.excludedDefinitionIds(), spec.crossProject()),
                        info.getUser());
            });
        } catch (RuntimeException e) {
            log.warn("Could not set the stratigraphic mirrors of project {}", projectId, e);
        }
    }

    private void addMirror(Map<Long, Long> mirrors, Vocabulary vocabulary, DefaultProjectDefinition.MirrorPair pair) {
        Optional<Concept> qualifier = conceptRepository.findConceptByExternalIdIgnoreCase(
                vocabulary.getExternalVocabularyId(), pair.qualifier());
        Optional<Concept> mirror = conceptRepository.findConceptByExternalIdIgnoreCase(
                vocabulary.getExternalVocabularyId(), pair.mirror());
        if (qualifier.isEmpty() || mirror.isEmpty()) {
            log.warn("Mirror '{}' is not in the local copy of {}: not set", pair.label(), definition.thesaurusUrl());
            return;
        }
        Long qualifierId = qualifier.get().getId();
        Long mirrorId = mirror.get().getId();
        if (Stream.of(qualifierId, mirrorId).noneMatch(id -> mirrors.containsKey(id) || mirrors.containsValue(id))) {
            mirrors.put(qualifierId, mirrorId);
        }
    }

    private void useBranch(Long projectId, String fieldCode, Overlay overlay) {
        try {
            inNewTransaction(() -> {
                try {
                    codeSourceService.useBranch(projectId, fieldCode, overlay.branchOf(fieldCode), null);
                } catch (InvalidEndpointException e) {
                    throw new IllegalStateException(e);
                }
            });
        } catch (RuntimeException e) {
            log.warn("The list of {} could not be read from {} for project {}", fieldCode, overlay.thesaurus(), projectId, e);
        }
    }

    private void seedTable(UserInfo info, Long projectId, Vocabulary vocabulary, DefaultProjectDefinition.Table definitionTable,
                           Overlay overlay) {
        ConfigurableTable table = definitionTable.table();
        if (fieldCodeResolver.findIn(vocabulary, definitionTable.typeCode()).isEmpty()) {
            log.warn("Thesaurus {} does not define {}: the {} table of project {} starts without types",
                    definition.thesaurusUrl(), definitionTable.typeCode(), table, projectId);
            return;
        }
        // a type list the overlay replaces is already the project's source
        boolean overlaidTypes = overlay.fields().containsKey(definitionTable.typeCode());
        if (!overlaidTypes) {
            inNewTransaction(() -> codeSourceService.useFieldCode(projectId, definitionTable.typeCode(), vocabulary, definitionTable.typeCode()));
        }
        String typeVocabulary = overlaidTypes ? overlay.vocabularyId() : vocabulary.getExternalVocabularyId();
        List<SeededField> vocabularyFields = seededFieldsOf(vocabulary, table);
        TableSeed context = new TableSeed(info, projectId, vocabulary, table, vocabularyFields, overlay, typeVocabulary);
        for (DefaultProjectDefinition.Type type : definitionTable.types()) {
            try {
                inNewTransaction(() -> seedType(context, type));
            } catch (RuntimeException e) {
                log.warn("Could not seed the default {} type '{}' for project {}", table, type.label(), projectId, e);
            }
        }
    }

    /** What the types of one table are all seeded with. */
    private record TableSeed(UserInfo info, Long projectId, Vocabulary vocabulary, ConfigurableTable table,
                             List<SeededField> vocabularyFields, Overlay overlay, String typeVocabulary) {
    }

    private void seedType(TableSeed seed, DefaultProjectDefinition.Type type) {
        UserInfo info = seed.info();
        Long projectId = seed.projectId();
        Vocabulary vocabulary = seed.vocabulary();
        ConfigurableTable table = seed.table();
        List<SeededField> vocabularyFields = seed.vocabularyFields();
        Overlay overlay = seed.overlay();
        String typeVocabulary = seed.typeVocabulary();
        Optional<Concept> concept = conceptRepository.findConceptByExternalIdIgnoreCase(
                type.vocabulary() != null ? type.vocabulary() : typeVocabulary, type.concept());
        if (concept.isEmpty()) {
            log.warn("Type '{}' ({}) of table {} is not in the local copy of {}: not seeded",
                    type.label(), type.concept(), table, definition.thesaurusUrl());
            return;
        }
        Long typeConceptId = concept.get().getId();
        tableFieldConfigService.saveFormConfig(projectId, table, typeConceptId, TypeFormConfig.builder()
                .identifierFormat(type.identifierFormat() != null ? type.identifierFormat() : table.getDefaultIdentifierFormat())
                .minCode(MIN_CODE)
                .maxCode(MAX_CODE)
                .build());
        Optional<FormConfig> formConfig = tableFieldConfigService.createOrGetFormConfig(projectId, table, typeConceptId);
        if (formConfig.isEmpty()) {
            return;
        }
        for (SeededField seeded : vocabularyFields) {
            if (overlay.fields().containsKey(seeded.fieldCode())) {
                formConfigService.addConceptConfigForLoadedBranch(formConfig.get(), seeded.field(), overlay.branchOf(seeded.fieldCode()));
            } else if (seeded.definedByThesaurus()) {
                formConfigService.addFieldCodeConfigFor(formConfig.get(), seeded.field(), vocabulary, seeded.fieldCode());
            }
        }
        seedDefaults(projectId, vocabulary, table, typeConceptId, type, vocabularyFields);
        seedAdditionalFields(info, projectId, vocabulary, table, typeConceptId, type);
        hideSectionsOfOtherTypes(projectId, table, typeConceptId,
                type.vocabulary() != null ? type.vocabulary() : typeVocabulary, type);
    }

    /** The concept, created without a label when the thesaurus does not define it yet. */
    private Concept conceptOf(Vocabulary vocabulary, String externalId) {
        return conceptRepository.findConceptByExternalIdIgnoreCase(vocabulary.getExternalVocabularyId(), externalId)
                .orElseGet(() -> {
                    Concept concept = new Concept();
                    concept.setVocabulary(vocabulary);
                    concept.setExternalId(externalId);
                    return conceptRepository.save(concept);
                });
    }

    /** The sections of the form that belong to other types (samples, human remains) are switched off. */
    private void hideSectionsOfOtherTypes(Long projectId, ConfigurableTable table, Long typeConceptId,
                                          String typeVocabulary, DefaultProjectDefinition.Type type) {
        java.util.Set<Long> fieldIds = formLayoutSeeds.fieldIdsNotForType(table, typeVocabulary, type.concept());
        if (fieldIds.isEmpty()) {
            return;
        }
        tableFieldConfigService.typeNameOf(projectId, table, typeConceptId).ifPresentOrElse(
                typeName -> formLayoutService.deactivateFields(projectId, table, typeName, fieldIds),
                () -> log.warn("Type '{}' of table {} is not configured in project {}: its form is not trimmed",
                        type.label(), table, projectId));
    }

    /**
     * The additional fields and relation fields of the type. One that cannot be created is logged and left out: it never
     * fails the type.
     */
    private void seedAdditionalFields(UserInfo info, Long projectId, Vocabulary vocabulary, ConfigurableTable table, Long typeConceptId,
                                      DefaultProjectDefinition.Type type) {
        if (type.fields().isEmpty() && type.relations().isEmpty()) {
            return;
        }
        Optional<String> typeName = tableFieldConfigService.typeNameOf(projectId, table, typeConceptId);
        if (typeName.isEmpty()) {
            log.warn("Type '{}' of table {} is not configured in project {}: its additional fields are not seeded", type.label(), table, projectId);
            return;
        }
        for (DefaultProjectDefinition.ExtraField field : type.fields()) {
            try {
                tableFieldConfigService.createField(projectId, table, typeName.get(), field.name(), field.fieldType(), field.description());
                if (field.alignedOn() != null) {
                    tableFieldConfigService.alignField(projectId, table, typeName.get(), field.name(),
                            conceptOf(vocabulary, field.alignedOn()));
                }
            } catch (RuntimeException e) {
                log.warn("Could not add the field '{}' to type '{}' of project {}", field.name(), type.label(), projectId, e);
            }
        }
        for (DefaultProjectDefinition.RelationField relation : type.relations()) {
            try {
                relationFieldSettingsService.createRelationField(projectId, table, typeName.get(), relation.name(), relation.description(),
                        new RelationFieldSettingsService.Draft(RelationKind.SIMPLE, false, false, relation.mirror(), relation.targets()),
                        info.getUser());
            } catch (RuntimeException e) {
                log.warn("Could not add the relation '{}' to type '{}' of project {}", relation.name(), type.label(), projectId, e);
            }
        }
    }

    /**
     * The values a new record of the type starts with. One that cannot be resolved is left out: it never fails the type.
     */
    private void seedDefaults(Long projectId, Vocabulary vocabulary, ConfigurableTable table, Long typeConceptId,
                              DefaultProjectDefinition.Type type, List<SeededField> vocabularyFields) {
        if (type.defaults().isEmpty()) {
            return;
        }
        Optional<String> typeName = tableFieldConfigService.typeNameOf(projectId, table, typeConceptId);
        if (typeName.isEmpty()) {
            log.warn("Type '{}' of table {} is not configured in project {}: its defaults are not seeded", type.label(), table, projectId);
            return;
        }
        for (Map.Entry<String, String> entry : type.defaults().entrySet()) {
            seedDefault(projectId, vocabulary, table, typeName.get(), type, vocabularyFields, entry);
        }
    }

    /**
     * Stores one default of the type: the concept a field starts with.
     */
    private void seedDefault(Long projectId, Vocabulary vocabulary, ConfigurableTable table, String typeName,
                             DefaultProjectDefinition.Type type, List<SeededField> vocabularyFields,
                             Map.Entry<String, String> fieldDefault) {
        Optional<SeededField> seeded = vocabularyFields.stream()
                .filter(candidate -> candidate.fieldCode().equals(fieldDefault.getKey()))
                .findFirst();
        Optional<Concept> value = seeded.isEmpty() ? Optional.empty()
                : conceptRepository.findConceptByExternalIdIgnoreCase(vocabulary.getExternalVocabularyId(), fieldDefault.getValue());
        if (value.isEmpty()) {
            log.warn("Default {} of field {} for type '{}' cannot be resolved: not seeded",
                    fieldDefault.getValue(), fieldDefault.getKey(), type.label());
            return;
        }
        formLayoutService.saveDefault(projectId, table, typeName, seeded.get().field().getId(),
                FieldDefault.ofConceptIds(List.of(String.valueOf(value.get().getId()))));
    }

    /**
     * A vocabulary field of a table, with its entity and whether the thesaurus defines its list: all are the same for
     * every type of the table, so they are resolved once for the table rather than once per type.
     */
    private record SeededField(String fieldCode, CustomFieldConcept field, boolean definedByThesaurus) {
    }

    /**
     * Resolves the vocabulary fields of a table once, for all the types seeded on it.
     */
    private List<SeededField> seededFieldsOf(Vocabulary vocabulary, ConfigurableTable table) {
        List<SeededField> seeded = new ArrayList<>();
        for (CustomFieldConceptFromFieldCode spec : vocabularyFieldsOf(table)) {
            boolean defined = fieldCodeResolver.findIn(vocabulary, spec.getFieldCode()).isPresent();
            Optional<CustomField> field = tableFieldConfigService.findSystemField(table, spec.getLabel());
            if (field.isPresent() && field.get() instanceof CustomFieldConcept conceptField) {
                seeded.add(new SeededField(spec.getFieldCode(), conceptField, defined));
            } else {
                log.warn("No vocabulary field '{}' on table {}", spec.getLabel(), table);
            }
        }
        return seeded;
    }

    /** The vocabulary fields of a table other than its type, whose list the thesaurus can define. */
    private static List<CustomFieldConceptFromFieldCode> vocabularyFieldsOf(ConfigurableTable table) {
        return SystemFieldCatalog.specsOf(table).stream()
                .map(spec -> spec.field())
                .filter(CustomFieldConceptFromFieldCode.class::isInstance)
                .map(CustomFieldConceptFromFieldCode.class::cast)
                .filter(field -> field.getFieldCode() != null && !field.getFieldCode().equals(table.getFieldCode()))
                .toList();
    }

    private void inNewTransaction(Runnable work) {
        TransactionTemplate template = new TransactionTemplate(transactionManager);
        template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        template.executeWithoutResult(status -> work.run());
    }
}
