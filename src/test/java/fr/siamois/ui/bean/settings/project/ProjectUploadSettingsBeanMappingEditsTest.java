package fr.siamois.ui.bean.settings.project;

import fr.siamois.domain.models.UserInfo;
import fr.siamois.domain.models.exporttemplate.ExportTemplateDefinition;
import fr.siamois.domain.models.exporttemplate.ExportTemplateJson;
import fr.siamois.domain.models.importtemplate.DuplicateImportTemplateException;
import fr.siamois.domain.services.dataimport.ImportAsyncRunner;
import fr.siamois.domain.services.dataimport.ImportTemplateCatalog;
import fr.siamois.domain.services.dataimport.ImportTemplateService;
import fr.siamois.domain.services.dataimport.ImportVocabularyLinkService;
import fr.siamois.dto.entity.ImportTemplateDTO;
import fr.siamois.infrastructure.database.initializer.seeder.ImportSpecs;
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
        bean = new ProjectUploadSettingsBean(importService, seeder, asyncRunner, linkService, catalog, session, templateService);
        // « Contextes » est rattachée aux UE ; « Matériau » n'est pas reconnue, « Couche » l'est.
        SheetMetadata meta = new SheetMetadata(
                Map.of(ImportSchema.RECORDING_UNIT, List.of("Contextes")),
                Map.of("Contextes", Map.of("couche", "identifiant")));
        bean.setImportResult(new ImportResult(null, List.of(), meta, Map.of("Contextes", List.of("Couche", "Matériau"))));
    }

    private static String editKey(ProjectUploadSettingsBean bean, String column) {
        return bean.getSheetMappings().get(0).getColumnAliases().stream()
                .filter(c -> c.getAlias().equals(column)).findFirst().orElseThrow().getEditKey();
    }

    @Test
    void sheetMappings_flagTheColumnsNoFieldClaims() {
        var columns = bean.getSheetMappings().get(0).getColumnAliases();

        assertThat(columns).extracting("alias", "columnUnmapped").containsExactly(
                org.assertj.core.groups.Tuple.tuple("Couche", false), org.assertj.core.groups.Tuple.tuple("Matériau", true));
    }

    @Test
    void fieldChoices_listTheFieldsOfTheTable_withoutTheOnesAProjectImportIgnores() {
        assertThat(bean.fieldChoices(ImportSchema.RECORDING_UNIT)).extracting("label")
                .contains("Identifiant", "Nature").doesNotContain("Institution", "Projet");
    }

    @Test
    void applyMappingEdits_withNothingPicked_doesNothing() {
        bean.setUploadedBytes(new byte[]{1});

        bean.applyMappingEdits();

        verify(asyncRunner, never()).parseAsync(any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void applyMappingEdits_readsTheFileAgainWithTheCorrectionsOnTopOfTheMapping() {
        byte[] bytes = {1, 2, 3};
        bean.setUploadedBytes(bytes);
        bean.getPendingColumns().put(editKey(bean, "Matériau"), "nature label");
        assertThat(bean.isHasPendingEdits()).isTrue();

        bean.applyMappingEdits();

        ArgumentCaptor<SheetMetadata> imposed = ArgumentCaptor.forClass(SheetMetadata.class);
        verify(asyncRunner).parseAsync(eq(bytes), eq(OOXMLImportService.ImportScope.PROJECT), any(), any(),
                imposed.capture(), any(), any());
        assertThat(imposed.getValue().columnAliases().get("Contextes"))
                .containsEntry("couche", "identifiant")
                .containsEntry("materiau", "nature label");
        assertThat(bean.isMappingEdited()).isTrue();
        assertThat(bean.isHasPendingEdits()).isFalse();
    }

    @Test
    void saveMappingAsTemplate_withoutAName_asksForOne() {
        bean.setNewTemplateName("  ");

        bean.saveMappingAsTemplate();

        assertThat(bean.getTemplateSaveMessage()).contains("nom");
        assertThat(bean.isTemplateSaveFailed()).isTrue();
        verify(templateService, never()).importJson(any(), anyString());
    }

    @Test
    void saveMappingAsTemplate_storesTheColumnsUnderTheirFileHeader_andSelectsTheTemplate() {
        when(session.getUserInfo()).thenReturn(userInfo);
        when(templateService.importJson(eq(userInfo), anyString()))
                .thenReturn(new ImportTemplateDTO(5L, "u", "Chartres", "1.0.0", Instant.now(), Instant.now(), false));
        bean.setNewTemplateName("Chartres");

        bean.saveMappingAsTemplate();

        ArgumentCaptor<String> json = ArgumentCaptor.forClass(String.class);
        verify(templateService).importJson(eq(userInfo), json.capture());
        ExportTemplateDefinition saved = ExportTemplateJson.parse(json.getValue());
        assertThat(ImportTemplateMapper.check(saved)).isEmpty();
        assertThat(ImportTemplateMapper.toSheetMetadata(saved).columnAliases().get("Contextes"))
                .containsOnly(Map.entry("couche", "identifiant"));
        assertThat(bean.getSelectedTemplateKey()).isEqualTo("5");
        assertThat(bean.isTemplateSaveFailed()).isFalse();
        assertThat(bean.getTemplateSaveMessage()).contains("Chartres");
    }

    @Test
    void saveMappingAsTemplate_nameAlreadyTaken_isReportedAndNothingIsSelected() {
        when(session.getUserInfo()).thenReturn(userInfo);
        when(templateService.importJson(eq(userInfo), anyString())).thenThrow(new DuplicateImportTemplateException("Chartres", "1.0.0"));
        bean.setNewTemplateName("Chartres");

        bean.saveMappingAsTemplate();

        assertThat(bean.isTemplateSaveFailed()).isTrue();
        assertThat(bean.getSelectedTemplateKey()).isEqualTo(ImportTemplateCatalog.FROM_FILE);
    }
}
