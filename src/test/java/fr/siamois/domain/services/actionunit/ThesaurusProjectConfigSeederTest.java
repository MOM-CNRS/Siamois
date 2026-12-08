package fr.siamois.domain.services.actionunit;

import fr.siamois.domain.models.UserInfo;
import fr.siamois.domain.models.form.config.FormConfig;
import fr.siamois.domain.models.form.customfield.vocabulary.CustomFieldConcept;
import fr.siamois.domain.models.form.customfield.vocabulary.CustomFieldSelectOneFromFieldCode;
import fr.siamois.domain.models.recordingunit.RecordingUnit;
import fr.siamois.domain.models.settings.ConceptFieldConfig;
import fr.siamois.domain.models.settings.tableconfig.ConfigurableTable;
import fr.siamois.domain.models.settings.tableconfig.FieldType;
import fr.siamois.domain.services.relation.RelationFieldSettingsService;
import fr.siamois.dto.entity.PersonDTO;
import fr.siamois.domain.models.settings.tableconfig.TypeFormConfig;
import fr.siamois.domain.models.vocabulary.Concept;
import fr.siamois.domain.models.vocabulary.Vocabulary;
import fr.siamois.domain.services.form.FormConfigService;
import fr.siamois.domain.services.settings.tableconfig.TableFieldConfigService;
import fr.siamois.domain.services.vocabulary.CodeSourceService;
import fr.siamois.domain.services.vocabulary.FieldCodeResolver;
import fr.siamois.infrastructure.database.repositories.vocabulary.ConceptRepository;
import fr.siamois.infrastructure.database.repositories.vocabulary.VocabularyRepository;
import fr.siamois.utils.context.ExecutionContextHolder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ThesaurusProjectConfigSeederTest {

    private static final Long PROJECT_ID = 42L;
    private static final String UE_TYPE_CODE = ConfigurableTable.UE.getFieldCode();

    private final DefaultProjectDefinition definition = new DefaultProjectDefinition();
    private final DefaultProjectDefinition.Type us = definition.tables().stream()
            .filter(table -> table.table() == ConfigurableTable.UE).findFirst().orElseThrow().types().get(0);

    @Mock private VocabularyRepository vocabularyRepository;
    @Mock private ConceptRepository conceptRepository;
    @Mock private FieldCodeResolver fieldCodeResolver;
    @Mock private CodeSourceService codeSourceService;
    @Mock private TableFieldConfigService tableFieldConfigService;
    @Mock private FormConfigService formConfigService;
    @Mock private fr.siamois.domain.services.form.layout.FormLayoutService formLayoutService;
    @Mock private org.springframework.transaction.PlatformTransactionManager transactionManager;

    private final Vocabulary vocabulary = new Vocabulary();
    private final FormConfig usFormConfig = new FormConfig();
    @Mock private RelationFieldSettingsService relationFieldSettingsService;
    private ThesaurusProjectConfigSeeder seeder;
    @Mock private fr.siamois.infrastructure.database.repositories.relation.RelationDefinitionRepository relationDefinitionRepository;
    @Mock private fr.siamois.domain.services.relation.RelationRuleService relationRuleService;
    @Mock private fr.siamois.domain.services.form.layout.FormLayoutSeeds formLayoutSeeds;

    @BeforeEach
    void setUp() {
        seeder = new ThesaurusProjectConfigSeeder(definition, vocabularyRepository, conceptRepository,
                fieldCodeResolver, codeSourceService, tableFieldConfigService, formConfigService, formLayoutService, relationFieldSettingsService, formLayoutSeeds, transactionManager,
                relationDefinitionRepository, relationRuleService);
        vocabulary.setExternalVocabularyId(definition.externalVocabularyId());
        when(vocabularyRepository.findVocabularyByBaseUriAndVocabExternalId(definition.baseUri(), definition.externalVocabularyId()))
                .thenReturn(Optional.of(vocabulary));
        when(fieldCodeResolver.findIn(any(), anyString())).thenReturn(Optional.empty());
        when(tableFieldConfigService.createOrGetFormConfig(eq(PROJECT_ID), eq(ConfigurableTable.UE), anyLong()))
                .thenReturn(Optional.of(usFormConfig));
        when(tableFieldConfigService.findSystemField(eq(ConfigurableTable.UE), anyString()))
                .thenAnswer(invocation -> Optional.of(CustomFieldSelectOneFromFieldCode.builder().build()));
    }

    @AfterEach
    void tearDown() {
        ExecutionContextHolder.clear();
    }

    private static Concept conceptOf(long id) {
        Concept concept = new Concept();
        concept.setId(id);
        return concept;
    }

    private int ueTypeCount() {
        return definition.tables().stream().filter(table -> table.table() == ConfigurableTable.UE).findFirst().orElseThrow().types().size();
    }

    private void thesaurusDefinesUeTypes() {
        ConceptFieldConfig typeCode = new ConceptFieldConfig();
        typeCode.setFieldCode(UE_TYPE_CODE);
        when(fieldCodeResolver.findIn(vocabulary, UE_TYPE_CODE)).thenReturn(Optional.of(typeCode));
        definition.tables().stream().filter(table -> table.table() == ConfigurableTable.UE).findFirst().orElseThrow().types()
                .forEach(type -> when(conceptRepository.findConceptByExternalIdIgnoreCase(definition.externalVocabularyId(), type.concept()))
                        .thenReturn(Optional.of(conceptOf(Long.parseLong(type.concept())))));
    }

    @Test
    void seed_redirectsTheTypesOfTheTableToTheThesaurus_andConfiguresEachTypeOfTheDefinition() {
        thesaurusDefinesUeTypes();

        seeder.seed(mock(UserInfo.class), PROJECT_ID);

        verify(codeSourceService).useFieldCode(PROJECT_ID, UE_TYPE_CODE, vocabulary, UE_TYPE_CODE);
        verify(tableFieldConfigService, times(ueTypeCount())).saveFormConfig(eq(PROJECT_ID), eq(ConfigurableTable.UE), anyLong(), any(TypeFormConfig.class));
        org.mockito.ArgumentCaptor<TypeFormConfig> config = org.mockito.ArgumentCaptor.forClass(TypeFormConfig.class);
        verify(tableFieldConfigService).saveFormConfig(eq(PROJECT_ID), eq(ConfigurableTable.UE), eq(Long.parseLong(us.concept())), config.capture());
        assertThat(config.getValue().getIdentifierFormat()).isEqualTo("US{NUM_UE:000}");
    }

    @Test
    void seed_readsEachVocabularyFieldFromItsCodeInTheThesaurus_onceForEachType() {
        thesaurusDefinesUeTypes();
        when(fieldCodeResolver.findIn(vocabulary, RecordingUnit.INTERPRETATION_FIELD_CODE)).thenReturn(Optional.of(new ConceptFieldConfig()));

        seeder.seed(mock(UserInfo.class), PROJECT_ID);

        // which of the field's values a type offers is the thesaurus's relation, read by the layout's RELATED_TO_TYPE rule
        verify(formConfigService, times(ueTypeCount())).addFieldCodeConfigFor(eq(usFormConfig), any(CustomFieldConcept.class), eq(vocabulary),
                eq(RecordingUnit.INTERPRETATION_FIELD_CODE));
    }

    @Test
    void seed_resolvesTheFieldsOfATableOnce_whateverTheNumberOfItsTypes() {
        thesaurusDefinesUeTypes();

        seeder.seed(mock(UserInfo.class), PROJECT_ID);

        verify(fieldCodeResolver, times(1)).findIn(vocabulary, RecordingUnit.INTERPRETATION_FIELD_CODE);
        verify(tableFieldConfigService, never()).findField(anyLong(), any(ConfigurableTable.class), anyLong(), anyString());
    }

    @Test
    void seed_skipsAFieldTheThesaurusDoesNotDefine() {
        thesaurusDefinesUeTypes();

        seeder.seed(mock(UserInfo.class), PROJECT_ID);

        verify(formConfigService, never()).addFieldCodeConfigFor(any(FormConfig.class), any(CustomFieldConcept.class), eq(vocabulary),
                eq(RecordingUnit.INTERPRETATION_FIELD_CODE));
    }

    @Test
    void seed_startsATypeWithTheOnlyValueTheThesaurusAllowsItForAField() {
        thesaurusDefinesUeTypes();
        DefaultProjectDefinition.Type fait = definition.tables().stream()
                .filter(table -> table.table() == ConfigurableTable.UE).findFirst().orElseThrow().types().get(1);
        assertThat(fait.defaults()).containsKey("SIARU.NATURE");
        when(fieldCodeResolver.findIn(vocabulary, "SIARU.NATURE")).thenReturn(Optional.of(new ConceptFieldConfig()));
        when(conceptRepository.findConceptByExternalIdIgnoreCase(definition.externalVocabularyId(), fait.defaults().get("SIARU.NATURE")))
                .thenReturn(Optional.of(conceptOf(5555L)));
        when(tableFieldConfigService.typeNameOf(PROJECT_ID, ConfigurableTable.UE, Long.parseLong(fait.concept()))).thenReturn(Optional.of("Fait"));
        when(tableFieldConfigService.findSystemField(eq(ConfigurableTable.UE), anyString()))
                .thenAnswer(invocation -> Optional.of(CustomFieldSelectOneFromFieldCode.builder().id(99L).build()));

        seeder.seed(mock(UserInfo.class), PROJECT_ID);

        verify(formLayoutService).saveDefault(PROJECT_ID, ConfigurableTable.UE, "Fait", 99L,
                fr.siamois.domain.models.form.config.FieldDefault.ofConceptIds(java.util.List.of("5555")));
    }

    @Test
    void seed_skipsATypeThatIsNotInTheLocalCopy_andSeedsTheOthers() {
        thesaurusDefinesUeTypes();
        DefaultProjectDefinition.Type ensemble = definition.tables().stream()
                .filter(table -> table.table() == ConfigurableTable.UE).findFirst().orElseThrow().types().get(2);
        when(conceptRepository.findConceptByExternalIdIgnoreCase(definition.externalVocabularyId(), ensemble.concept()))
                .thenReturn(Optional.empty());

        seeder.seed(mock(UserInfo.class), PROJECT_ID);

        verify(tableFieldConfigService, times(ueTypeCount() - 1)).saveFormConfig(eq(PROJECT_ID), eq(ConfigurableTable.UE), anyLong(), any(TypeFormConfig.class));
    }

    @Test
    void seed_doesNothingWhenTheThesaurusWasNeverImported() {
        when(vocabularyRepository.findVocabularyByBaseUriAndVocabExternalId(any(), any())).thenReturn(Optional.empty());

        seeder.seed(mock(UserInfo.class), PROJECT_ID);

        verifyNoInteractions(codeSourceService, tableFieldConfigService, formConfigService, transactionManager);
    }

    @Test
    void seed_restoresTheContextOfTheCaller() {
        UserInfo previous = mock(UserInfo.class);
        ExecutionContextHolder.set(previous);
        UserInfo user = mock(UserInfo.class);

        seeder.seed(user, PROJECT_ID);

        assertThat(ExecutionContextHolder.get()).isSameAs(previous);
    }

    @Test
    void seed_addsTheMirrorsOfTheDefinitionToTheRulesOfTheProject() {
        DefaultProjectDefinition.MirrorPair pair = definition.stratigraphyMirrors().get(0);
        fr.siamois.domain.models.relation.RelationDefinition order = new fr.siamois.domain.models.relation.RelationDefinition();
        order.setId(7L);
        when(relationDefinitionRepository.findByField(anyLong())).thenReturn(Optional.of(order));
        when(relationRuleService.rulesFor(7L, PROJECT_ID))
                .thenReturn(fr.siamois.domain.services.relation.RelationRuleSet.none(order));
        when(conceptRepository.findConceptByExternalIdIgnoreCase(definition.externalVocabularyId(), pair.qualifier()))
                .thenReturn(Optional.of(conceptOf(11L)));
        when(conceptRepository.findConceptByExternalIdIgnoreCase(definition.externalVocabularyId(), pair.mirror()))
                .thenReturn(Optional.of(conceptOf(12L)));
        UserInfo info = mock(UserInfo.class);
        fr.siamois.dto.entity.InstitutionDTO institution = new fr.siamois.dto.entity.InstitutionDTO();
        institution.setId(3L);
        when(info.getInstitution()).thenReturn(institution);

        seeder.seed(info, PROJECT_ID);

        org.mockito.ArgumentCaptor<fr.siamois.domain.services.relation.RelationRuleService.RuleSpec> spec =
                org.mockito.ArgumentCaptor.forClass(fr.siamois.domain.services.relation.RelationRuleService.RuleSpec.class);
        verify(relationRuleService).save(eq(7L), eq(fr.siamois.domain.services.relation.RelationScope.project(3L, PROJECT_ID)),
                spec.capture(), any());
        assertThat(spec.getValue().mirrorByConcept()).containsExactly(java.util.Map.entry(11L, 12L));
    }

    private DefaultProjectDefinition.Type movementType() {
        return definition.tables().stream().filter(table -> table.table() == ConfigurableTable.STUDY).findFirst().orElseThrow()
                .types().stream().filter(type -> "Mouvement".equals(type.label())).findFirst().orElseThrow();
    }

    private void thesaurusDefinesTheMovementType() {
        ConceptFieldConfig typeCode = new ConceptFieldConfig();
        typeCode.setFieldCode("SIAST.TYPE");
        when(fieldCodeResolver.findIn(vocabulary, "SIAST.TYPE")).thenReturn(Optional.of(typeCode));
        when(conceptRepository.findConceptByExternalIdIgnoreCase(definition.externalVocabularyId(), movementType().concept()))
                .thenReturn(Optional.of(conceptOf(77L)));
        when(tableFieldConfigService.createOrGetFormConfig(eq(PROJECT_ID), eq(ConfigurableTable.STUDY), anyLong()))
                .thenReturn(Optional.of(new FormConfig()));
        when(tableFieldConfigService.typeNameOf(PROJECT_ID, ConfigurableTable.STUDY, 77L)).thenReturn(Optional.of("Mouvement"));
    }

    @Test
    void seed_addsTheAdditionalFieldsAndTheRelationsOfAType() {
        thesaurusDefinesTheMovementType();
        UserInfo info = mock(UserInfo.class);
        PersonDTO person = new PersonDTO();
        when(info.getUser()).thenReturn(person);

        seeder.seed(info, PROJECT_ID);

        verify(tableFieldConfigService).createField(PROJECT_ID, ConfigurableTable.STUDY, "Mouvement", "Date de début du mouvement",
                FieldType.DATETIME, "Date à laquelle un déplacement de biens commence.");
        verify(tableFieldConfigService).createField(eq(PROJECT_ID), eq(ConfigurableTable.STUDY), eq("Mouvement"),
                eq("Transporteur spécialisé"), eq(FieldType.BOOLEAN), anyString());
        verify(relationFieldSettingsService, times(4)).createRelationField(eq(PROJECT_ID), eq(ConfigurableTable.STUDY), eq("Mouvement"),
                anyString(), anyString(), any(RelationFieldSettingsService.Draft.class), eq(person));
        verify(relationFieldSettingsService).createRelationField(eq(PROJECT_ID), eq(ConfigurableTable.STUDY), eq("Mouvement"),
                eq("Lieu d'origine"), anyString(), argThat(draft -> draft.otherKinds().equals(
                        java.util.List.of(fr.siamois.domain.models.relation.RelationEndKind.SPATIAL_UNIT))), eq(person));
    }

    @Test
    void seed_givesAnAlignedFieldItsConcept() {
        var type = definition.tables().stream().filter(table -> table.table() == ConfigurableTable.MOBILIER)
                .findFirst().orElseThrow().types().get(0);
        ConceptFieldConfig typeCode = new ConceptFieldConfig();
        typeCode.setFieldCode("SIAS.CAT");
        when(fieldCodeResolver.findIn(vocabulary, "SIAS.CAT")).thenReturn(Optional.of(typeCode));
        when(conceptRepository.findConceptByExternalIdIgnoreCase(definition.externalVocabularyId(), type.concept()))
                .thenReturn(Optional.of(conceptOf(88L)));
        when(tableFieldConfigService.createOrGetFormConfig(eq(PROJECT_ID), eq(ConfigurableTable.MOBILIER), anyLong()))
                .thenReturn(Optional.of(new FormConfig()));
        when(tableFieldConfigService.typeNameOf(PROJECT_ID, ConfigurableTable.MOBILIER, 88L)).thenReturn(Optional.of("Céramique"));
        var concept = conceptOf(89L);
        when(conceptRepository.findConceptByExternalIdIgnoreCase(vocabulary.getExternalVocabularyId(), "specimen.freedetermination"))
                .thenReturn(Optional.of(concept));

        seeder.seed(mock(UserInfo.class), PROJECT_ID);

        verify(tableFieldConfigService).alignField(PROJECT_ID, ConfigurableTable.MOBILIER, "Céramique", "Détermination libre", concept);
    }

    @Test
    void seed_aFieldThatCannotBeCreatedDoesNotStopTheOthers() {
        thesaurusDefinesTheMovementType();
        when(tableFieldConfigService.createField(eq(PROJECT_ID), eq(ConfigurableTable.STUDY), anyString(), eq("Date de début du mouvement"),
                any(FieldType.class), anyString())).thenThrow(new IllegalStateException("boom"));
        when(relationFieldSettingsService.createRelationField(anyLong(), any(), anyString(), eq("Lieu d'origine"), anyString(), any(), any()))
                .thenThrow(new IllegalStateException("boom"));

        seeder.seed(mock(UserInfo.class), PROJECT_ID);

        verify(tableFieldConfigService).createField(eq(PROJECT_ID), eq(ConfigurableTable.STUDY), eq("Mouvement"),
                eq("Transporteur spécialisé"), any(FieldType.class), anyString());
        verify(relationFieldSettingsService).createRelationField(eq(PROJECT_ID), eq(ConfigurableTable.STUDY), eq("Mouvement"),
                eq("Contenant de destination"), anyString(), any(), any());
    }

    @Test
    void seed_aTypeNotConfiguredInTheProjectGetsNoAdditionalField() {
        thesaurusDefinesTheMovementType();
        when(tableFieldConfigService.typeNameOf(PROJECT_ID, ConfigurableTable.STUDY, 77L)).thenReturn(Optional.empty());

        seeder.seed(mock(UserInfo.class), PROJECT_ID);

        verify(tableFieldConfigService, never()).createField(anyLong(), any(), anyString(), anyString(), any(FieldType.class), anyString());
        verifyNoInteractions(relationFieldSettingsService);
    }
}
