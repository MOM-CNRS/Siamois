package fr.siamois.ui.api.openapi.v1.service;

import fr.siamois.domain.models.settings.tableconfig.ConfigurableTable;
import fr.siamois.domain.services.form.layout.FormLayoutService;
import fr.siamois.domain.services.permissions.ProfilePermissionService;
import fr.siamois.domain.services.settings.tableconfig.TableFieldConfigService;
import fr.siamois.dto.api.AccessibleProjectForApi;
import fr.siamois.dto.entity.ActionUnitDTO;
import fr.siamois.dto.entity.InstitutionDTO;
import fr.siamois.dto.entity.PersonDTO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class FormFieldConfigOpenApiServiceTest {

    @Mock private ProjectApiService projectApiService;
    @Mock private ProfilePermissionService profilePermissionService;
    @Mock private TableFieldConfigService tableFieldConfigService;
    @Mock private FormLayoutService formLayoutService;

    private FormFieldConfigOpenApiService service;
    private final ProjectApiCaller caller = new ProjectApiCaller(new PersonDTO(), Set.of(1L), List.of());

    @BeforeEach
    void setUp() {
        service = new FormFieldConfigOpenApiService(projectApiService, profilePermissionService,
                tableFieldConfigService, formLayoutService);
        ActionUnitDTO project = new ActionUnitDTO();
        project.setId(7L);
        project.setCreatedByInstitution(new InstitutionDTO());
        AccessibleProjectForApi row = mock(AccessibleProjectForApi.class);
        when(row.actionUnit()).thenReturn(project);
        when(projectApiService.requireAccessibleProject(caller, "7")).thenReturn(row);
    }

    @Test
    void refusesWhoMayNotConfigureTheProject() {
        when(profilePermissionService.hasProjectSettingsPermission(any(), anyLong())).thenReturn(false);

        assertThatThrownBy(() -> service.setFieldwork(caller, "7", "UE", 3L, 9L, false, "fr"))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN));
        verify(formLayoutService, never()).saveFieldwork(anyLong(), any(), any(), anyLong(), anyBoolean());
    }

    @Test
    void savesTheFlagUnderTheTypeName() {
        when(profilePermissionService.hasProjectSettingsPermission(any(), anyLong())).thenReturn(true);
        when(tableFieldConfigService.typeNameOf(7L, ConfigurableTable.UE, 3L)).thenReturn(Optional.of("Couche"));
        when(formLayoutService.fieldworkOf(7L, ConfigurableTable.UE, "Couche", 9L)).thenReturn(Optional.of(false));

        service.setFieldwork(caller, "7", "UE", 3L, 9L, false, "fr");

        verify(formLayoutService).saveFieldwork(7L, ConfigurableTable.UE, "Couche", 9L, false);
    }

    @Test
    void reportsAFieldTheInstitutionLocksInsteadOfPretendingItChanged() {
        when(profilePermissionService.hasProjectSettingsPermission(any(), anyLong())).thenReturn(true);
        when(tableFieldConfigService.typeNameOf(7L, ConfigurableTable.UE, 3L)).thenReturn(Optional.of("Couche"));
        when(formLayoutService.fieldworkOf(7L, ConfigurableTable.UE, "Couche", 9L)).thenReturn(Optional.of(true));

        assertThatThrownBy(() -> service.setFieldwork(caller, "7", "UE", 3L, 9L, false, "fr"))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
    }

    @Test
    void refusesAnUnknownTable() {
        when(profilePermissionService.hasProjectSettingsPermission(any(), anyLong())).thenReturn(true);

        assertThatThrownBy(() -> service.setFieldwork(caller, "7", "NOPE", 3L, 9L, false, "fr"))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
    }

    private static boolean anyBoolean() {
        return org.mockito.ArgumentMatchers.anyBoolean();
    }
}
