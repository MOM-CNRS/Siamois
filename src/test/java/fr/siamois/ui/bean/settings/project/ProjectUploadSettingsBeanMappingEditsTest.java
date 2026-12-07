package fr.siamois.ui.bean.settings.project;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import fr.siamois.domain.models.UserInfo;
import fr.siamois.domain.models.exporttemplate.ExportTemplateDefinition;
import fr.siamois.domain.models.exporttemplate.ExportTemplateJson;
import fr.siamois.domain.models.importtemplate.DuplicateImportTemplateException;
import fr.siamois.domain.services.dataimport.ImportAsyncRunner;
import fr.siamois.domain.services.dataimport.ImportTemplateCatalog;
import fr.siamois.domain.services.dataimport.ImportTemplateService;
import fr.siamois.domain.services.dataimport.ImportVocabularyLinkService;
import fr.siamois.dto.entity.ImportTemplateDTO;
import fr.siamois.infrastructure.database.initializer.seeder.ProjectDataSeeder;
import fr.siamois.infrastructure.dataimport.ImportResult;
import fr.siamois.infrastructure.dataimport.ImportSchema;
import fr.siamois.infrastructure.dataimport.ImportTemplateMapper;
import fr.siamois.infrastructure.dataimport.OOXMLImportService;
import fr.siamois.infrastructure.dataimport.SheetMetadata;
import fr.siamois.ui.bean.SessionSettingsBean;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ProjectUploadSettingsBeanMappingEditsTest {

    @Mock private OOXMLImportService importService;
    @Mock private ProjectDataSeeder seeder;
    @Mock private ImportAsyncRunner asyncRunner;
    @Mock private ImportVocabularyLinkService linkService;
    @Mock private ImportTemplateCatalog catalog;
    @Mock private SessionSettingsBean session;
    @Mock private ImportTemplateService templateService;

    private ProjectUploadSettingsBean bean;
    private final UserInfo userInfo = new UserInfo(null, null, "fr");

    @BeforeEach
    void setUp() {
        bean = new ProjectUploadSettingsBean(importService, seeder, asyncRunner, linkService, catalog, session, null, null, null, templateService);
        // « Contextes » est rattachée aux UE ; « Matériau » n'est pas reconnue, « Couche » l'est.
        SheetMetadata meta = new SheetMetadata(
                Map.of(ImportSchema.RECORDING_UNIT, List.of("Contextes")),
                Map.of("Contextes", Map.of("couche", "identifiant")));
        bean.setImportResult(new ImportResult(null, List.of(), meta, Map.of("Contextes", List.of("Couche", "Matériau"))));
        bean.initMappingState();
    }

    private String editKey(String column) {
        return bean.getSheetMappings().get(0).getColumnAliases().stream()
                .filter(c -> c.getAlias().equals(column)).findFirst().orElseThrow().getEditKey();
    }

    private void markEdited() {
        bean.getColumnFields().put(editKey("Matériau"), "nature label");
        bean.setUploadedBytes(new byte[]{1, 2, 3});
        bean.applyMappingEdits();
        // the background read answers: the analysis now is the edited mapping
        ArgumentCaptor<SheetMetadata> imposed = ArgumentCaptor.forClass(SheetMetadata.class);
        verify(asyncRunner).parseAsync(any(), any(), any(), any(), imposed.capture(), any(), any());
        bean.setImportResult(new ImportResult(null, List.of(), imposed.getValue(), Map.of("Contextes", List.of("Couche", "Matériau"))));
        bean.initMappingState();
    }

    @Test
    void sheetMappings_flagTheColumnsNoFieldClaims() {
        var columns = bean.getSheetMappings().get(0).getColumnAliases();

        assertThat(columns).extracting("alias", "columnUnmapped").containsExactly(
                org.assertj.core.groups.Tuple.tuple("Couche", false), org.assertj.core.groups.Tuple.tuple("Matériau", true));
    }

    @Test
    void counts_followTheMenus_beforeAnythingIsApplied() {
        var sheet = bean.getSheetMappings().get(0);
        assertThat(bean.mappedCount(sheet)).isEqualTo(1);
        assertThat(bean.toMapCount(sheet)).isEqualTo(1);
        assertThat(bean.notReadCount(sheet)).isZero();

        bean.getColumnFields().put(editKey("Couche"), "");

        assertThat(bean.mappedCount(sheet)).isZero();
        assertThat(bean.toMapCount(sheet)).isEqualTo(1);
        assertThat(bean.notReadCount(sheet)).isEqualTo(1);

        bean.getColumnFields().put(editKey("Matériau"), "nature label");

        assertThat(bean.mappedCount(sheet)).isEqualTo(1);
        assertThat(bean.toMapCount(sheet)).isZero();
    }

    @Test
    void menusStartOnTheAnalysis() {
        assertThat(bean.getSheetTables()).containsEntry("Contextes", ImportSchema.RECORDING_UNIT);
        assertThat(bean.getColumnFields()).containsEntry(editKey("Couche"), "identifiant")
                .containsEntry(editKey("Matériau"), "");
        assertThat(bean.isHasPendingEdits()).isFalse();
    }

    @Test
    void fieldChoices_listTheFieldsOfTheSheetsTable_withoutTheOnesAProjectImportIgnores() {
        assertThat(bean.fieldChoices("Contextes")).extracting("label")
                .contains("Identifiant", "Nature").doesNotContain("Institution", "Projet");
    }

    @Test
    void applyMappingEdits_withNothingPicked_doesNothing() {
        bean.setUploadedBytes(new byte[]{1});

        bean.applyMappingEdits();

        verify(asyncRunner, never()).parseAsync(any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void applyMappingEdits_readsTheFileAgainWithTheMappingTheMenusShow() {
        byte[] bytes = {1, 2, 3};
        bean.setUploadedBytes(bytes);
        bean.getColumnFields().put(editKey("Matériau"), "nature label");
        bean.getColumnFields().put(editKey("Couche"), "");
        assertThat(bean.isHasPendingEdits()).isTrue();

        bean.applyMappingEdits();

        ArgumentCaptor<SheetMetadata> imposed = ArgumentCaptor.forClass(SheetMetadata.class);
        verify(asyncRunner).parseAsync(eq(bytes), eq(OOXMLImportService.ImportScope.PROJECT), any(), any(),
                imposed.capture(), any(), any());
        assertThat(imposed.getValue().exact()).isTrue();
        assertThat(imposed.getValue().columnAliases().get("Contextes"))
                .containsEntry("materiau", "nature label")
                .containsEntry("couche", ImportSchema.IGNORED_COLUMN);
        assertThat(bean.isMappingEdited()).isTrue();
    }

    @Test
    void refreshValidation_readsTheFileAgain_thoughNothingWasEdited() {
        bean.setUploadedBytes(new byte[]{1});

        bean.refreshValidation();

        verify(asyncRunner).parseAsync(any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void pickingATemplate_showsItsNameAndVersion() {
        bean.setUploadedBytes(new byte[]{1});
        bean.setTemplateOptions(new java.util.ArrayList<>(List.of(option(true))));
        bean.setSelectedTemplateKey("5");

        bean.onMappingSourceChange();

        assertThat(bean.getSaveName()).isEqualTo("Chartres");
        assertThat(bean.getSaveVersion()).isEqualTo("1.0.0");
    }

    @Test
    void discardPendingEdits_putsTheMenusBack() {
        bean.getColumnFields().put(editKey("Matériau"), "nature label");

        bean.discardPendingEdits();

        assertThat(bean.isHasPendingEdits()).isFalse();
    }

    @Test
    void aSheetPutOnAnotherTable_isFlaggedUntilApplied() {
        bean.getSheetTables().put("Contextes", ImportSchema.SPATIAL_UNIT);

        assertThat(bean.isSheetRetabled("Contextes")).isTrue();
    }

    @Test
    void changingTheMappingSource_readsTheFileAgainWithTheTemplate_andDropsTheCorrections() {
        byte[] bytes = {9};
        bean.setUploadedBytes(bytes);
        when(session.getUserInfo()).thenReturn(userInfo);
        SheetMetadata fromTemplate = new SheetMetadata(Map.of(), Map.of());
        when(catalog.metadataOf(userInfo, "7")).thenReturn(fromTemplate);
        bean.setSelectedTemplateKey("7");

        bean.onMappingSourceChange();

        verify(asyncRunner).parseAsync(eq(bytes), any(), any(), any(), eq(fromTemplate), any(), any());
        assertThat(bean.isMappingEdited()).isFalse();
    }

    @Test
    void theSectionIsOpenByDefault_itsSheetsAreNot() {
        assertThat(bean.isMappingOpen()).isTrue();
        assertThat(bean.isSheetOpen("Contextes")).isFalse();
    }

    @Test
    void theInterfaceStateSurvivesAMappingChange() {
        bean.toggleMapping();
        boolean mappingOpen = bean.isMappingOpen();
        bean.toggleSheet("Contextes");
        boolean sheetOpen = bean.isSheetOpen("Contextes");
        bean.setValidationTab(3);
        bean.setUploadedBytes(new byte[]{1});
        bean.setSelectedTemplateKey("");

        bean.onMappingSourceChange();
        bean.initMappingState();

        assertThat(bean.isMappingOpen()).isEqualTo(mappingOpen);
        assertThat(bean.isSheetOpen("Contextes")).isEqualTo(sheetOpen);
        assertThat(bean.getValidationTab()).isEqualTo(3);
    }

    // ─── Saving ─────────────────────────────────────────────────────────────

    private ImportTemplateCatalog.Option option(boolean published) {
        return new ImportTemplateCatalog.Option("5", "Chartres (1.0.0)", "uuid-5", "Chartres", "1.0.0", published);
    }

    @Test
    void saveMode_dependsOnTheTemplateTheMappingStartedFrom() {
        assertThat(bean.getSaveMode()).isEqualTo(ProjectUploadSettingsBean.SaveMode.NEW);
        bean.setTemplateOptions(List.of(option(true)));
        bean.setSelectedTemplateKey("5");
        assertThat(bean.getSaveMode()).isEqualTo(ProjectUploadSettingsBean.SaveMode.NEW_VERSION);
        bean.setTemplateOptions(List.of(option(false)));
        assertThat(bean.getSaveMode()).isEqualTo(ProjectUploadSettingsBean.SaveMode.UPDATE);
    }

    @Test
    void applying_prefillsTheSaveFields_perMode() {
        bean.setTemplateOptions(List.of(option(true)));
        bean.setSelectedTemplateKey("5");

        markEdited();

        assertThat(bean.getSaveName()).isEqualTo("Chartres");
        assertThat(bean.getSaveVersion()).isEqualTo("1.0.1");
    }

    @Test
    void save_isOfferedFromTheFirstChange_andPrefilled() {
        assertThat(bean.isShowSave()).isFalse();
        bean.getColumnFields().put(editKey("Matériau"), "nature label");

        bean.onMappingMenuChange();

        assertThat(bean.isShowSave()).isTrue();
        assertThat(bean.getSaveVersion()).isEqualTo("1.0.0");
    }

    @Test
    void save_beforeApplying_savesWhatTheMenusShow_andReadsTheFileWithIt() {
        when(session.getUserInfo()).thenReturn(userInfo);
        when(templateService.importJson(eq(userInfo), anyString()))
                .thenReturn(new ImportTemplateDTO(5L, "u", "Chartres", "1.0.0", Instant.now(), Instant.now(), false));
        bean.setUploadedBytes(new byte[]{1});
        bean.getColumnFields().put(editKey("Matériau"), "nature label");
        bean.setSaveName("Chartres");
        bean.setSaveVersion("1.0.0");

        bean.saveMapping();

        ArgumentCaptor<String> json = ArgumentCaptor.forClass(String.class);
        verify(templateService).importJson(eq(userInfo), json.capture());
        assertThat(ImportTemplateMapper.toSheetMetadata(ExportTemplateJson.parse(json.getValue())).columnAliases().get("Contextes"))
                .containsEntry("materiau", "nature label");
        verify(asyncRunner).parseAsync(any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void changingTheSource_withUnsavedCorrections_asksFirst() {
        bean.setUploadedBytes(new byte[]{1});
        bean.getColumnFields().put(editKey("Matériau"), "nature label");
        bean.setSelectedTemplateKey("7");

        try (var primeFaces = mockStatic(org.primefaces.PrimeFaces.class)) {
            org.primefaces.PrimeFaces current = mock(org.primefaces.PrimeFaces.class);
            primeFaces.when(org.primefaces.PrimeFaces::current).thenReturn(current);

            bean.onMappingSourceChange();

            verify(current).executeScript(anyString());
        }
        assertThat(bean.getSelectedTemplateKey()).isEqualTo(ImportTemplateCatalog.FROM_FILE);
        verify(asyncRunner, never()).parseAsync(any(), any(), any(), any(), any(), any(), any());

        when(session.getUserInfo()).thenReturn(userInfo);
        bean.confirmMappingSourceChange();

        assertThat(bean.getSelectedTemplateKey()).isEqualTo("7");
        verify(asyncRunner).parseAsync(any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void save_new_withoutAName_asksForOne() {
        markEdited();
        bean.setSaveName("  ");

        bean.saveMapping();

        assertThat(bean.getSaveMessage()).contains("nom");
        assertThat(bean.isSaveFailed()).isTrue();
        verify(templateService, never()).importJson(any(), anyString());
    }

    @Test
    void save_new_storesTheColumnsUnderTheirFileHeader_andSelectsTheTemplate() {
        when(session.getUserInfo()).thenReturn(userInfo);
        when(templateService.importJson(eq(userInfo), anyString()))
                .thenReturn(new ImportTemplateDTO(5L, "u", "Chartres", "2.0.0", Instant.now(), Instant.now(), false));
        markEdited();
        bean.setSaveName("Chartres");
        bean.setSaveVersion("2.0.0");

        bean.saveMapping();

        ArgumentCaptor<String> json = ArgumentCaptor.forClass(String.class);
        verify(templateService).importJson(eq(userInfo), json.capture());
        ExportTemplateDefinition saved = ExportTemplateJson.parse(json.getValue());
        assertThat(saved.version()).isEqualTo("2.0.0");
        assertThat(ImportTemplateMapper.check(saved)).isEmpty();
        assertThat(ImportTemplateMapper.toSheetMetadata(saved).columnAliases().get("Contextes"))
                .contains(Map.entry("couche", "identifiant"), Map.entry("materiau", "nature label"));
        assertThat(bean.getSelectedTemplateKey()).isEqualTo("5");
        assertThat(bean.isSaveFailed()).isFalse();
        assertThat(bean.isMappingEdited()).isFalse();
    }

    @Test
    void save_aDraft_updatesItInPlace_underItsOwnIdentifier() {
        when(session.getUserInfo()).thenReturn(userInfo);
        when(templateService.updateDefinition(eq(userInfo), eq(5L), any()))
                .thenReturn(new ImportTemplateDTO(5L, "uuid-5", "Chartres 2", "1.0.1", Instant.now(), Instant.now(), false));
        bean.setTemplateOptions(List.of(option(false)));
        bean.setSelectedTemplateKey("5");
        markEdited();
        bean.setSaveName("Chartres 2");
        bean.setSaveVersion("1.0.1");

        bean.saveMapping();

        ArgumentCaptor<ExportTemplateDefinition> def = ArgumentCaptor.forClass(ExportTemplateDefinition.class);
        verify(templateService).updateDefinition(eq(userInfo), eq(5L), def.capture());
        assertThat(def.getValue().id()).isEqualTo("uuid-5");
        assertThat(def.getValue().name()).isEqualTo("Chartres 2");
        assertThat(def.getValue().version()).isEqualTo("1.0.1");
        verify(templateService, never()).importJson(any(), anyString());
    }

    @Test
    void saveAsNewVersion_leavesTheDraft_andBumpsTheVersionLeftAsItWas() {
        when(session.getUserInfo()).thenReturn(userInfo);
        when(templateService.importJson(eq(userInfo), anyString()))
                .thenReturn(new ImportTemplateDTO(6L, "u6", "Chartres", "1.0.1", Instant.now(), Instant.now(), false));
        bean.setTemplateOptions(List.of(option(false)));
        bean.setSelectedTemplateKey("5");
        markEdited();

        bean.saveAsNewVersion();

        ArgumentCaptor<String> json = ArgumentCaptor.forClass(String.class);
        verify(templateService).importJson(eq(userInfo), json.capture());
        assertThat(ExportTemplateJson.parse(json.getValue()).version()).isEqualTo("1.0.1");
        verify(templateService, never()).updateDefinition(any(), any(), any());
    }

    @Test
    void save_aPublishedTemplate_makesANewVersion_underANewIdentifier() {
        when(session.getUserInfo()).thenReturn(userInfo);
        when(templateService.importJson(eq(userInfo), anyString()))
                .thenReturn(new ImportTemplateDTO(6L, "u6", "Chartres", "1.0.1", Instant.now(), Instant.now(), false));
        bean.setTemplateOptions(List.of(option(true)));
        bean.setSelectedTemplateKey("5");
        markEdited();

        bean.saveMapping();

        ArgumentCaptor<String> json = ArgumentCaptor.forClass(String.class);
        verify(templateService).importJson(eq(userInfo), json.capture());
        ExportTemplateDefinition saved = ExportTemplateJson.parse(json.getValue());
        assertThat(saved.name()).isEqualTo("Chartres");
        assertThat(saved.version()).isEqualTo("1.0.1");
        assertThat(saved.id()).isNotEqualTo("uuid-5");
        assertThat(bean.getSelectedTemplateKey()).isEqualTo("6");
    }

    @Test
    void save_nameAndVersionAlreadyTaken_isReportedAndNothingIsSelected() {
        when(session.getUserInfo()).thenReturn(userInfo);
        when(templateService.importJson(eq(userInfo), anyString())).thenThrow(new DuplicateImportTemplateException("Chartres", "1.0.0"));
        markEdited();
        bean.setSaveName("Chartres");
        bean.setSaveVersion("1.0.0");

        bean.saveMapping();

        assertThat(bean.isSaveFailed()).isTrue();
        assertThat(bean.getSelectedTemplateKey()).isEqualTo(ImportTemplateCatalog.FROM_FILE);
    }
}
