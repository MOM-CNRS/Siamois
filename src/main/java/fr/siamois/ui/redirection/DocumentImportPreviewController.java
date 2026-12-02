package fr.siamois.ui.redirection;

import fr.siamois.domain.models.UserInfo;
import fr.siamois.domain.services.document.DocumentImportDraftService;
import fr.siamois.ui.bean.SessionSettingsBean;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.util.Optional;

/**
 * Serves the files of the bulk import draft to its preview. They are not documents yet, so {@code /content}
 * does not know them.
 */
@Slf4j
@Controller
@RequiredArgsConstructor
public class DocumentImportPreviewController {

    private final SessionSettingsBean sessionSettingsBean;
    private final DocumentImportDraftService draftService;

    /** Only the caller's own draft is read, and only the kinds {@link DocumentImportDraftService#previewType} allows. */
    @GetMapping("/bulk-import/preview/{itemId}")
    public ResponseEntity<byte[]> preview(@PathVariable long itemId) {
        UserInfo user = sessionSettingsBean.getUserInfo();
        if (user == null || user.getUser() == null || user.getInstitution() == null) {
            return ResponseEntity.notFound().build();
        }
        Optional<DocumentImportDraftService.Preview> found;
        try {
            found = draftService.readPreview(user.getUser().getId(), user.getInstitution().getId(), itemId);
        } catch (IOException e) {
            log.warn("Unable to read the draft file of item {}", itemId, e);
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "The draft file could not be read", e);
        }
        if (found.isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        DocumentImportDraftService.Preview preview = found.get();
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(preview.contentType()))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.inline().build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .cacheControl(CacheControl.noStore())
                .body(preview.content());
    }
}
