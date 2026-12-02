package fr.siamois.ui.redirection;

import fr.siamois.domain.models.UserInfo;
import fr.siamois.domain.services.document.DocumentImportDraftService;
import fr.siamois.dto.entity.InstitutionDTO;
import fr.siamois.dto.entity.PersonDTO;
import fr.siamois.ui.bean.SessionSettingsBean;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DocumentImportPreviewControllerTest {

    @Mock private SessionSettingsBean sessionSettingsBean;
    @Mock private DocumentImportDraftService draftService;

    private DocumentImportPreviewController controller;

    @BeforeEach
    void setUp() {
        controller = new DocumentImportPreviewController(sessionSettingsBean, draftService);
    }

    private UserInfo signedIn() {
        PersonDTO person = new PersonDTO();
        person.setId(7L);
        InstitutionDTO institution = new InstitutionDTO();
        institution.setId(10L);
        return new UserInfo(institution, person, "fr");
    }

    @Test
    void preview_servesTheFileWithTheTypeTheServiceDecided() throws Exception {
        when(sessionSettingsBean.getUserInfo()).thenReturn(signedIn());
        when(draftService.readPreview(7L, 10L, 55L))
                .thenReturn(Optional.of(new DocumentImportDraftService.Preview("image/png", new byte[]{1, 2, 3})));

        ResponseEntity<byte[]> response = controller.preview(55L);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).containsExactly(1, 2, 3);
        assertThat(response.getHeaders().getContentType()).hasToString("image/png");
        assertThat(response.getHeaders().getFirst("X-Content-Type-Options")).isEqualTo("nosniff");
        assertThat(response.getHeaders().getCacheControl()).contains("no-store");
    }

    @Test
    void preview_isNotFoundWhenThereIsNoSuchFileInTheCallersDraft() throws Exception {
        when(sessionSettingsBean.getUserInfo()).thenReturn(signedIn());
        when(draftService.readPreview(7L, 10L, 99L)).thenReturn(Optional.empty());

        assertThat(controller.preview(99L).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void preview_isNotFoundWithoutASignedInUserAndReadsNothing() {
        when(sessionSettingsBean.getUserInfo()).thenReturn(null);

        assertThat(controller.preview(55L).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        verifyNoInteractions(draftService);
    }

    @Test
    void preview_isAServerErrorWhenTheStoredFileCannotBeRead() throws Exception {
        when(sessionSettingsBean.getUserInfo()).thenReturn(signedIn());
        when(draftService.readPreview(7L, 10L, 55L)).thenThrow(new IOException("disk"));

        assertThatThrownBy(() -> controller.preview(55L))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR));
    }
}
