package fr.siamois.domain.services.dataimport;

import fr.siamois.domain.models.UserInfo;
import fr.siamois.domain.models.auth.Person;
import fr.siamois.domain.models.exceptions.permission.ForbiddenOperationException;
import fr.siamois.domain.models.exporttemplate.ExportTemplateDefinition;
import fr.siamois.domain.models.exporttemplate.ExportTemplateJson;
import fr.siamois.domain.models.exporttemplate.InvalidExportTemplateException;
import fr.siamois.domain.models.importtemplate.DuplicateImportTemplateException;
import fr.siamois.domain.models.importtemplate.ImportTemplate;
import fr.siamois.domain.models.institution.Institution;
import fr.siamois.domain.models.permissions.PermissionConstants;
import fr.siamois.domain.services.permissions.ProfilePermissionService;
import fr.siamois.dto.entity.ImportTemplateDTO;
import fr.siamois.dto.entity.InstitutionDTO;
import fr.siamois.dto.entity.PersonDTO;
import fr.siamois.infrastructure.database.repositories.importtemplate.ImportTemplateRepository;
import fr.siamois.infrastructure.dataimport.ImportSchema;
import fr.siamois.infrastructure.dataimport.ImportTemplateMapper;
import fr.siamois.infrastructure.dataimport.SheetMetadata;
import fr.siamois.mapper.InstitutionMapper;
import fr.siamois.mapper.PersonMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ImportTemplateServiceTest {

    private static final String UE = "Unité d'enregistrement";

    @Mock private ImportTemplateRepository repository;
    @Mock private ProfilePermissionService permissions;
    @Mock private InstitutionMapper institutionMapper;
    @Mock private PersonMapper personMapper;

    private ImportTemplateService service;
    private UserInfo userInfo;
    private InstitutionDTO institutionDto;
    private PersonDTO personDto;
    private Institution institution;

    @BeforeEach
    void setUp() {
        service = new ImportTemplateService(repository, permissions, institutionMapper, personMapper);
        institutionDto = new InstitutionDTO();
        institutionDto.setId(7L);
        personDto = new PersonDTO();
        userInfo = new UserInfo(institutionDto, personDto, "fr");
        institution = new Institution();
        institution.setId(7L);
        lenient().when(institutionMapper.invertConvert(institutionDto)).thenReturn(institution);
        lenient().when(personMapper.invertConvert(personDto)).thenReturn(new Person());
        lenient().when(repository.save(any(ImportTemplate.class))).thenAnswer(i -> {
            ImportTemplate t = i.getArgument(0);
            if (t.getId() == null) t.setId(1L);
            return t;
        });
    }

    private void allowView() {
        when(permissions.canViewInstitutionData(personDto, institutionDto)).thenReturn(true);
    }

    private void allowManage() {
        when(permissions.hasInstancePermission(personDto, PermissionConstants.INSTANCE_MANAGE_SETTINGS)).thenReturn(false);
        when(permissions.hasOrganizationPermission(userInfo, PermissionConstants.ORGANIZATION_MANAGE_SETTINGS)).thenReturn(true);
    }

    private ImportTemplate stored(Long id, String json) {
        ExportTemplateDefinition d = ExportTemplateJson.parse(json);
        ImportTemplate t = new ImportTemplate();
        t.setId(id);
        t.setInstitution(institution);
        t.setTemplateUuid(d.id());
        t.setName(d.name());
        t.setVersion(d.version());
        t.setDefinition(json);
        return t;
    }

    private static String contextesJson(String uuid, String name) {
        return "{\"version\":3,\"id\":\"" + uuid + "\",\"templateVersion\":\"1.0.0\",\"name\":\"" + name + "\","
                + "\"sources\":{\"C_1\":{\"kind\":\"TABLE\",\"name\":\"Contextes\"}},"
                + "\"root_connections\":[{\"target_root\":\"" + UE + "\",\"source_topterm\":\"C_1\"}],"
                + "\"schema_target\":{\"" + UE + ".Identifiant\":{}},"
                + "\"fields\":[{\"target\":\"" + UE + ".Identifiant\",\"source\":\"C_1\",\"field\":\"Couche\"}]}";
    }

    @Test
    void findAll_withoutViewPermission_isForbidden() {
        when(permissions.canViewInstitutionData(personDto, institutionDto)).thenReturn(false);

        assertThatThrownBy(() -> service.findAll(userInfo)).isInstanceOf(ForbiddenOperationException.class);
        verifyNoInteractions(repository);
    }

    @Test
    void findAll_addsThePublishedStandardTemplateWhenMissing() {
        allowView();
        when(repository.findByInstitutionAndTemplateUuid(institution, ImportTemplateMapper.STANDARD_ID)).thenReturn(Optional.empty());
        when(repository.existsByInstitutionAndTemplateUuid(institution, ImportTemplateMapper.STANDARD_ID)).thenReturn(false);
        when(repository.findByInstitutionOrderByNameAsc(institution)).thenReturn(List.of());

        service.findAll(userInfo);

        ArgumentCaptor<ImportTemplate> saved = ArgumentCaptor.forClass(ImportTemplate.class);
        verify(repository, atLeastOnce()).save(saved.capture());
        ImportTemplate last = saved.getAllValues().get(saved.getAllValues().size() - 1);
        assertThat(last.getTemplateUuid()).isEqualTo(ImportTemplateMapper.STANDARD_ID);
        assertThat(last.isPublished()).isTrue();
    }

    @Test
    void importJson_withoutManagePermission_isForbidden() {
        when(permissions.hasInstancePermission(personDto, PermissionConstants.INSTANCE_MANAGE_SETTINGS)).thenReturn(false);
        when(permissions.hasOrganizationPermission(userInfo, PermissionConstants.ORGANIZATION_MANAGE_SETTINGS)).thenReturn(false);

        String json = contextesJson("u1", "A");

        assertThatThrownBy(() -> service.importJson(userInfo, json))
                .isInstanceOf(ForbiddenOperationException.class);
        verifyNoInteractions(repository);
    }

    @Test
    void importJson_validTemplate_isStoredWithItsDefinition() {
        allowManage();

        ImportTemplateDTO dto = service.importJson(userInfo, contextesJson("u1", "Chartres"));

        assertThat(dto.name()).isEqualTo("Chartres");
        assertThat(dto.published()).isFalse();
        verify(repository).save(any(ImportTemplate.class));
    }

    @Test
    void importJson_anExportTemplate_isRejected() {
        allowManage();
        String export = "{\"version\":3,\"id\":\"e1\",\"templateVersion\":\"1.0.0\",\"name\":\"Export\","
                + "\"sources\":{\"OA_1\":{\"kind\":\"PROJECT\"}},"
                + "\"root_connections\":[{\"target_root\":\"OA\",\"source_topterm\":\"OA_1\"}],"
                + "\"schema_target\":{\"OA.c\":{}},"
                + "\"fields\":[{\"target\":\"OA.c\",\"source\":\"OA_1\",\"constant\":\"x\"}]}";

        assertThatThrownBy(() -> service.importJson(userInfo, export))
                .isInstanceOf(InvalidExportTemplateException.class)
                .hasMessageContaining("Invalid import template");
        verify(repository, never()).save(any());
    }

    @Test
    void importJson_sameGlobalIdAlreadyThere_isStoredUnderANewId() {
        allowManage();
        when(repository.existsByInstitutionAndTemplateUuid(institution, "u1")).thenReturn(true);

        service.importJson(userInfo, contextesJson("u1", "Chartres"));

        ArgumentCaptor<ImportTemplate> saved = ArgumentCaptor.forClass(ImportTemplate.class);
        verify(repository).save(saved.capture());
        assertThat(saved.getValue().getTemplateUuid()).isNotEqualTo("u1");
    }

    @Test
    void importJson_sameNameAndVersion_isADuplicate() {
        allowManage();
        when(repository.existsByInstitutionAndNameIgnoreCaseAndVersion(institution, "Chartres", "1.0.0")).thenReturn(true);

        String json = contextesJson("u1", "Chartres");

        assertThatThrownBy(() -> service.importJson(userInfo, json))
                .isInstanceOf(DuplicateImportTemplateException.class);
    }

    @Test
    void createBlank_isADraftWithAnEmptySheet() {
        allowManage();

        ImportTemplateDTO dto = service.createBlank(userInfo, "Neuf", UE);

        assertThat(dto.name()).isEqualTo("Neuf");
        assertThat(dto.published()).isFalse();
    }

    @Test
    void updateDefinition_onAPublishedTemplate_isForbidden() {
        allowManage();
        ImportTemplate published = stored(3L, contextesJson("u1", "A"));
        published.setPublished(true);
        when(repository.findByIdAndInstitution(3L, institution)).thenReturn(Optional.of(published));

        ExportTemplateDefinition definition = ExportTemplateJson.parse(contextesJson("u1", "A"));

        assertThatThrownBy(() -> service.updateDefinition(userInfo, 3L, definition))
                .isInstanceOf(ForbiddenOperationException.class);
    }

    @Test
    void updateDefinition_withAnInvalidMapping_isRejected() {
        allowManage();
        when(repository.findByIdAndInstitution(3L, institution)).thenReturn(Optional.of(stored(3L, contextesJson("u1", "A"))));
        String badColumn = contextesJson("u1", "A").replace(".Identifiant", ".Colonne inventée");

        ExportTemplateDefinition definition = ExportTemplateJson.parse(badColumn);

        assertThatThrownBy(() -> service.updateDefinition(userInfo, 3L, definition))
                .isInstanceOf(InvalidExportTemplateException.class)
                .hasMessageContaining("unknown column");
        verify(repository, never()).save(any());
    }

    @Test
    void updateDefinition_changingTheGlobalId_isRejected() {
        allowManage();
        when(repository.findByIdAndInstitution(3L, institution)).thenReturn(Optional.of(stored(3L, contextesJson("u1", "A"))));

        ExportTemplateDefinition definition = ExportTemplateJson.parse(contextesJson("autre", "A"));

        assertThatThrownBy(() -> service.updateDefinition(userInfo, 3L, definition))
                .isInstanceOf(InvalidExportTemplateException.class);
    }

    @Test
    void publish_makesTheTemplateReadOnly() {
        allowManage();
        ImportTemplate template = stored(3L, contextesJson("u1", "A"));
        when(repository.findByIdAndInstitution(3L, institution)).thenReturn(Optional.of(template));

        assertThat(service.publish(userInfo, 3L).published()).isTrue();
    }

    @Test
    void publish_aDraftWithAnUnfedTable_isRejected() {
        allowManage();
        service = new ImportTemplateService(repository, permissions, institutionMapper, personMapper);
        String unfed = "{\"version\":3,\"id\":\"u2\",\"templateVersion\":\"1.0.0\",\"name\":\"Vide\","
                + "\"sources\":{},\"root_connections\":[],\"schema_target\":{\"" + UE + ".Identifiant\":{}},\"fields\":[]}";
        when(repository.findByIdAndInstitution(4L, institution)).thenReturn(Optional.of(stored(4L, unfed)));

        assertThatThrownBy(() -> service.publish(userInfo, 4L)).isInstanceOf(InvalidExportTemplateException.class);
    }

    @Test
    void duplicate_givesANewGlobalIdAndAFreeName() {
        allowManage();
        when(repository.findByIdAndInstitution(3L, institution)).thenReturn(Optional.of(stored(3L, contextesJson("u1", "A"))));
        when(repository.existsByInstitutionAndNameIgnoreCaseAndVersion(institution, "Copie", "1.0.0")).thenReturn(true);

        service.duplicate(userInfo, 3L, "Copie");

        ArgumentCaptor<ImportTemplate> saved = ArgumentCaptor.forClass(ImportTemplate.class);
        verify(repository).save(saved.capture());
        assertThat(saved.getValue().getName()).isEqualTo("Copie 2");
        assertThat(saved.getValue().getTemplateUuid()).isNotEqualTo("u1");
    }

    @Test
    void getSheetMetadata_readsTheStoredMapping() {
        allowView();
        when(repository.findByIdAndInstitution(3L, institution)).thenReturn(Optional.of(stored(3L, contextesJson("u1", "A"))));

        SheetMetadata meta = service.getSheetMetadata(userInfo, 3L);

        assertThat(meta.tableToSheets()).containsEntry(ImportSchema.RECORDING_UNIT, List.of("Contextes"));
        assertThat(meta.columnAliases().get("Contextes")).containsEntry("couche", "identifiant");
    }

    @Test
    void find_unknownOrOtherInstitution_isNotFound() {
        allowView();
        when(repository.findByIdAndInstitution(anyLong(), eq(institution))).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.find(userInfo, 99L)).isInstanceOf(NoSuchElementException.class);
    }
}
