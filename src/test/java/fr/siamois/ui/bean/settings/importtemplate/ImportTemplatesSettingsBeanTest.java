package fr.siamois.ui.bean.settings.importtemplate;

import fr.siamois.domain.models.UserInfo;
import fr.siamois.domain.models.exceptions.permission.ForbiddenOperationException;
import fr.siamois.domain.models.exporttemplate.InvalidExportTemplateException;
import fr.siamois.domain.models.importtemplate.DuplicateImportTemplateException;
import fr.siamois.domain.models.permissions.PermissionConstants;
import fr.siamois.domain.services.dataimport.ImportTemplateService;
import fr.siamois.domain.services.permissions.ProfilePermissionService;
import fr.siamois.dto.entity.ImportTemplateDTO;
import fr.siamois.dto.entity.InstitutionDTO;
import fr.siamois.dto.entity.PersonDTO;
import fr.siamois.ui.bean.LangBean;
import fr.siamois.ui.bean.RedirectBean;
import fr.siamois.ui.bean.SessionSettingsBean;
import fr.siamois.utils.MessageUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ImportTemplatesSettingsBeanTest {

    @Mock private ImportTemplateService service;
    @Mock private ProfilePermissionService permissions;
    @Mock private SessionSettingsBean session;
    @Mock private LangBean langBean;
    @Mock private RedirectBean redirectBean;

    private ImportTemplatesSettingsBean bean;
    private final PersonDTO person = new PersonDTO();
    private final UserInfo userInfo = new UserInfo(new InstitutionDTO(), person, "fr");

    private static ImportTemplateDTO dto(long id, String name, boolean published) {
        return new ImportTemplateDTO(id, "u" + id, name, "1.0.0", Instant.now(), Instant.now(), published);
    }

    @BeforeEach
    void setUp() {
        bean = new ImportTemplatesSettingsBean(service, permissions, session, langBean, redirectBean);
        org.mockito.Mockito.lenient().when(session.getUserInfo()).thenReturn(userInfo);
    }

    @Test
    void init_listsTheTemplates_andTheFilterIgnoresCaseAndAccents() {
        when(service.findAll(userInfo)).thenReturn(List.of(dto(1, "Fichier Chartres", false), dto(2, "Étude Lyon", true)));

        bean.init();
        assertThat(bean.getFilteredTemplates()).hasSize(2);

        bean.setFilterText("etude");
        bean.onFilterType();

        assertThat(bean.getFilteredTemplates()).extracting(ImportTemplateDTO::name).containsExactly("Étude Lyon");
    }

    @Test
    void canManage_followsTheSettingsPermissions() {
        when(permissions.hasInstancePermission(person, PermissionConstants.INSTANCE_MANAGE_SETTINGS)).thenReturn(false);
        when(permissions.hasOrganizationPermission(userInfo, PermissionConstants.ORGANIZATION_MANAGE_SETTINGS)).thenReturn(true);

        assertThat(bean.canManage()).isTrue();
    }

    @Test
    void duplicate_createsACopyUnderTheCopyName_andReloadsTheList() {
        when(langBean.msg("importTemplates.copyName", "Chartres")).thenReturn("Chartres (copie)");
        when(service.duplicate(userInfo, 1L, "Chartres (copie)")).thenReturn(dto(9, "Chartres (copie)", false));
        when(service.findAll(userInfo)).thenReturn(List.of());

        try (MockedStatic<MessageUtils> messages = mockStatic(MessageUtils.class)) {
            bean.duplicate(dto(1, "Chartres", true));

            messages.verify(() -> MessageUtils.displayInfoMessage(langBean, "importTemplates.duplicated", "Chartres (copie)"));
        }
        verify(service).findAll(userInfo);
    }

    @Test
    void publish_anIncompleteTemplate_showsTheProblemAndKeepsTheList() {
        when(service.publish(userInfo, 1L)).thenThrow(new InvalidExportTemplateException("Invalid import template: x"));

        try (MockedStatic<MessageUtils> messages = mockStatic(MessageUtils.class)) {
            bean.publish(dto(1, "Brouillon", false));

            messages.verify(() -> MessageUtils.displayErrorMessage(langBean, "importTemplates.error.cannotPublish",
                    "Invalid import template: x"));
        }
        verify(service, never()).findAll(any());
    }

    @Test
    void importJson_withoutText_asksForIt() {
        bean.setImportedJson("  ");

        try (MockedStatic<MessageUtils> messages = mockStatic(MessageUtils.class)) {
            bean.importJson();

            messages.verify(() -> MessageUtils.displayErrorMessage(langBean, "importTemplates.error.jsonRequired"));
        }
        verify(service, never()).importJson(any(), anyString());
    }

    @Test
    void importJson_aNameAlreadyTaken_isReported() {
        bean.setImportedJson("{}");
        when(service.importJson(userInfo, "{}")).thenThrow(new DuplicateImportTemplateException("Chartres", "1.0.0"));

        try (MockedStatic<MessageUtils> messages = mockStatic(MessageUtils.class)) {
            bean.importJson();

            messages.verify(() -> MessageUtils.displayErrorMessage(langBean, "importTemplates.error.duplicateVersion",
                    "Chartres", "1.0.0"));
        }
    }

    @Test
    void importJson_withoutPermission_isReportedAsForbidden() {
        bean.setImportedJson("{}");
        when(service.importJson(userInfo, "{}")).thenThrow(new ForbiddenOperationException("no"));

        try (MockedStatic<MessageUtils> messages = mockStatic(MessageUtils.class)) {
            bean.importJson();

            messages.verify(() -> MessageUtils.displayErrorMessage(langBean, "common.error.forbidden"));
        }
    }

    @Test
    void downloadJson_namesTheFileAfterTheTemplate() {
        when(service.exportJson(userInfo, 1L)).thenReturn("{\"a\":1}");

        assertThat(bean.downloadJson(dto(1, "Fichier d'été — Chartres", false)).getName())
                .isEqualTo("fichier-d-ete-chartres.json");
    }

    @Test
    void confirmRename_withoutAName_isRefused() {
        bean.setTemplateToRename(dto(1, "A", false));
        bean.setNewName(" ");

        try (MockedStatic<MessageUtils> messages = mockStatic(MessageUtils.class)) {
            bean.confirmRename();

            messages.verify(() -> MessageUtils.displayErrorMessage(langBean, "importTemplates.error.nameRequired"), times(1));
        }
        verify(service, never()).rename(any(), anyLong(), anyString());
    }
}
