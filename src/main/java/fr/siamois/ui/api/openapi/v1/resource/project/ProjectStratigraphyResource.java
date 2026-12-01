package fr.siamois.ui.api.openapi.v1.resource.project;

import io.swagger.v3.oas.annotations.media.Schema;
import org.springframework.lang.Nullable;

import java.util.List;

/**
 * The stratigraphy of a project, for its Harris matrix: what the client needs to lay the units out in columns (by
 * a type of place) and in boxes (by a type of containing unit) without asking again.
 *
 * @param units  the units joined by a stratigraphic link ({@code linked}), and the units that contain them, up the
 *               hierarchy, that only serve to group them
 * @param places the places of the linked units and every place above them
 * @param links  the stratigraphic links between the project's units
 */
@Schema(description = "Stratigraphie d'un projet : unités liées, unités qui les contiennent, lieux et relations")
public record ProjectStratigraphyResource(List<Unit> units, List<Place> places, List<Link> links) {

    /** A concept typing a unit, a place or a link, labelled in the asked language. */
    public record TypeRef(String id, String label) {
    }

    @Schema(description = "Une UE : liée par une relation stratigraphique (linked) ou seulement parente d'une UE liée")
    public record Unit(String id, @Nullable String label, @Nullable TypeRef type, @Nullable String placeId,
                       List<String> parentIds, boolean linked) {
    }

    @Schema(description = "Un lieu d'une UE liée, ou un lieu au-dessus d'un tel lieu")
    public record Place(String id, @Nullable String label, @Nullable TypeRef type, List<String> parentIds) {
    }

    @Schema(description = "Une relation : stratigraphy va de l'UE la plus récente (from) à la plus ancienne (to) ; "
            + "synchronous dans un sens quelconque")
    public record Link(String from, String to, String kind, @Nullable TypeRef type, boolean uncertain) {
    }
}
