package fr.siamois.domain.services.actionunit.template;

import fr.siamois.domain.models.UserInfo;
import fr.siamois.domain.models.settings.tableconfig.ConfigurableTable;
import fr.siamois.domain.models.settings.tableconfig.FieldType;
import fr.siamois.domain.models.vocabulary.Concept;
import fr.siamois.domain.services.actionunit.DefaultProjectDefinition;
import fr.siamois.domain.services.relation.RelationFieldSettingsService;
import fr.siamois.domain.services.settings.tableconfig.TableFieldConfigService;
import fr.siamois.dto.entity.PersonDTO;
import fr.siamois.infrastructure.database.repositories.vocabulary.ConceptRepository;
import fr.siamois.utils.context.ExecutionContextHolder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.transaction.PlatformTransactionManager;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class CollectionProjectTemplateApplierTest {

    private static final long PROJECT = 7L;

    private final CollectionProjectDefinition definition = new CollectionProjectDefinition();
    private final DefaultProjectDefinition commonCore = new DefaultProjectDefinition();

    @Mock private DefaultProjectTemplateApplier defaultApplier;
    @Mock private ConceptRepository conceptRepository;
    @Mock private TableFieldConfigService tableFieldConfigService;
    @Mock private RelationFieldSettingsService relationFieldSettingsService;
    @Mock private PlatformTransactionManager transactionManager;

    private final UserInfo info = mock(UserInfo.class);
    private final PersonDTO person = new PersonDTO();
    private CollectionProjectTemplateApplier applier;

    @BeforeEach
    void setUp() {
        applier = new CollectionProjectTemplateApplier(definition, commonCore, defaultApplier, conceptRepository,
                tableFieldConfigService, relationFieldSettingsService, transactionManager);
        when(info.getUser()).thenReturn(person);
        when(conceptRepository.findConceptByExternalIdIgnoreCase(eq(commonCore.externalVocabularyId()), any())).thenAnswer(call -> {
            Concept concept = new Concept();
            concept.setId(Long.parseLong(call.<String>getArgument(1)));
            return Optional.of(concept);
        });
        when(tableFieldConfigService.typeNameOf(eq(PROJECT), any(), anyLong()))
                .thenAnswer(call -> Optional.of("type-" + call.getArgument(2)));
    }

    @AfterEach
    void tearDown() {
        ExecutionContextHolder.clear();
    }

    private long typesOf(ConfigurableTable table) {
        return commonCore.tables().stream().filter(t -> t.table() == table).mapToLong(t -> t.types().size()).sum();
    }

    @Test
    void supportsOnlyTheCollectionTemplate() {
        assertThat(applier.supports(ProjectTemplate.COLLECTION_ID)).isTrue();
        assertThat(applier.supports(ProjectTemplate.DEFAULT_ID)).isFalse();
        assertThat(applier.supports(null)).isFalse();
        assertThat(applier.transactional()).isFalse();
    }

    @Test
    void startsFromTheDefaultProject() {
        applier.apply(info, ProjectTemplate.COLLECTION_ID, PROJECT);

        verify(defaultApplier).apply(info, ProjectTemplate.DEFAULT_ID, PROJECT);
    }

    @Test
    void aFieldOfEveryTypeIsCreatedOnceThenReusedFromTheCatalog() {
        CollectionProjectDefinition.ExtraField field = definition.extraFields().stream()
                .filter(f -> f.table() == ConfigurableTable.MOBILIER && f.types().isEmpty()).findFirst().orElseThrow();

        applier.apply(info, ProjectTemplate.COLLECTION_ID, PROJECT);

        verify(tableFieldConfigService, times(1)).createField(eq(PROJECT), eq(ConfigurableTable.MOBILIER), anyString(),
                eq(field.name()), eq(field.fieldType()), eq(field.description()));
        verify(tableFieldConfigService, times((int) typesOf(ConfigurableTable.MOBILIER) - 1)).addExistingField(eq(PROJECT),
                eq(ConfigurableTable.MOBILIER), anyString(), eq(field.name()));
    }

    @Test
    void aFieldMissingFromTheCatalogIsCreatedAgain() {
        CollectionProjectDefinition.ExtraField field = definition.extraFields().stream()
                .filter(f -> f.table() == ConfigurableTable.MOBILIER && f.types().isEmpty()).findFirst().orElseThrow();
        when(tableFieldConfigService.addExistingField(eq(PROJECT), eq(ConfigurableTable.MOBILIER), anyString(), eq(field.name())))
                .thenThrow(new IllegalStateException("not in the catalog"));

        applier.apply(info, ProjectTemplate.COLLECTION_ID, PROJECT);

        verify(tableFieldConfigService, times((int) typesOf(ConfigurableTable.MOBILIER))).createField(eq(PROJECT),
                eq(ConfigurableTable.MOBILIER), anyString(), eq(field.name()), eq(field.fieldType()), eq(field.description()));
    }

    @Test
    void aLinkFieldBecomesARelationOfItsTargets() {
        CollectionProjectDefinition.RelationField field = definition.relationFields().stream()
                .filter(f -> "mn0299".equals(f.reference())).findFirst().orElseThrow();

        applier.apply(info, ProjectTemplate.COLLECTION_ID, PROJECT);

        verify(relationFieldSettingsService, times(1)).createRelationField(eq(PROJECT), eq(ConfigurableTable.STUDY), anyString(),
                eq(field.name()), eq(field.description()), any(RelationFieldSettingsService.Draft.class), eq(person));
        verify(tableFieldConfigService, times((int) typesOf(ConfigurableTable.STUDY) - 1)).addExistingField(eq(PROJECT),
                eq(ConfigurableTable.STUDY), anyString(), eq(field.name()));
    }

    @Test
    void aTypeTheDefaultProjectDoesNotHaveGetsNoField() {
        applier.apply(info, ProjectTemplate.COLLECTION_ID, PROJECT);

        // "Dépôt" is no type of the default project: its fields are left out, and so is its relation field
        assertThat(commonCore.tables().stream().flatMap(t -> t.types().stream()).map(DefaultProjectDefinition.Type::label))
                .doesNotContain("Dépôt");
        verify(tableFieldConfigService, never()).createField(eq(PROJECT), eq(ConfigurableTable.STUDY), anyString(),
                eq("Mise en dépôt"), any(FieldType.class), anyString());
    }

    @Test
    void aStepThatFailsDoesNotStopTheOthers() {
        when(tableFieldConfigService.createField(eq(PROJECT), eq(ConfigurableTable.MOBILIER), anyString(), anyString(),
                any(FieldType.class), anyString())).thenThrow(new IllegalStateException("boom"));

        applier.apply(info, ProjectTemplate.COLLECTION_ID, PROJECT);

        verify(tableFieldConfigService, times(1)).createField(eq(PROJECT), eq(ConfigurableTable.DOCUMENT), anyString(),
                eq("Motif de la numérisation"), any(FieldType.class), anyString());
    }

    @Test
    void anUnexpectedFailureIsLoggedAndTheCallerContextRestored() {
        UserInfo previous = mock(UserInfo.class);
        ExecutionContextHolder.set(previous);
        when(tableFieldConfigService.typeNameOf(eq(PROJECT), any(), anyLong())).thenThrow(new IllegalStateException("boom"));

        applier.apply(info, ProjectTemplate.COLLECTION_ID, PROJECT);

        assertThat(ExecutionContextHolder.get()).isSameAs(previous);
    }

    @Test
    void theContextIsClearedWhenThereWasNoneBefore() {
        applier.apply(info, ProjectTemplate.COLLECTION_ID, PROJECT);

        assertThat(ExecutionContextHolder.get()).isNull();
    }
}
