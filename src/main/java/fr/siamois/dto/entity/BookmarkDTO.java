package fr.siamois.dto.entity;

import fr.siamois.domain.models.Bookmark;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Map;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class BookmarkDTO {

    private static final String GROUND_COLOR = "var(--ground-main-color)";

    private Long id;
    private String title;
    private String resourceUri;
    private PersonDTO person;
    private InstitutionDTO institution;
    /** Name of the project of the bookmarked fiche, read when the bookmarks are listed; null when it has none. */
    private String projectName;

    // Static mapping configurations moved cleanly into presentation layer constants
    private static final Map<String, String> COLOR_MAP = Map.of(
            "/phase", GROUND_COLOR,
            "/container", "var(--third-main-color)",
            "/spatial-unit", "var(--context-main-color)",
            "/action-unit", "var(--context-main-color)",
            "/recording-unit", GROUND_COLOR,
            "/specimen", GROUND_COLOR
    );

    private static final Map<String, String> ICON_MAP = Map.of(
            "/phase", "bi bi-layers",
            "/container", "bi bi-box-seam",
            "/spatial-unit", "bi bi-geo-alt",
            "/action-unit", "bi bi-arrow-down-square",
            "/recording-unit", "bi bi-pencil-square",
            "/specimen", "bi bi-diamond"
    );

    /**
     * Map Constructor to cleanly transform your JPA database model into a UI-safe DTO
     */
    public BookmarkDTO(Bookmark entity) {
        this.id = entity.getId();
        this.title = entity.getTitleCode(); // Map your title code database field here
        this.resourceUri = entity.getResourceUri();
    }

    public String getBookmarkColor() {
        if (resourceUri == null) return "var(--siamois-green)";
        return COLOR_MAP.entrySet().stream()
                .filter(entry -> resourceUri.startsWith(entry.getKey()))
                .map(Map.Entry::getValue)
                .findFirst()
                .orElse("var(--siamois-green)");
    }

    public String getBookmarkIcon() {
        if (resourceUri == null) return "bi bi-bookmark";
        return ICON_MAP.entrySet().stream()
                .filter(entry -> resourceUri.startsWith(entry.getKey()))
                .map(Map.Entry::getValue)
                .findFirst()
                .orElse("bi bi-bookmark");
    }
}