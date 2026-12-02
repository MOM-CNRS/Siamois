package fr.siamois.ui.bean.dialog.document;

import fr.siamois.infrastructure.database.repositories.vocabulary.dto.ConceptAutocompleteDTO;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Finds, in the « Format du fichier » vocabulary, the value a file's extension stands for.
 */
final class BulkFileFormatMatcher {

    /** Extensions the vocabulary names differently. */
    private static final Map<String, String> ALIASES = Map.of(
            "jpg", "jpeg",
            "jpe", "jpeg",
            "tif", "tiff",
            "gpkg", "geopackage",
            "htm", "html");

    private BulkFileFormatMatcher() {
    }

    /** The only format named after the extension; empty when none is, or several are. */
    static Optional<ConceptAutocompleteDTO> match(String extension, List<ConceptAutocompleteDTO> formats) {
        if (extension == null || formats == null) {
            return Optional.empty();
        }
        String wanted = ALIASES.getOrDefault(extension, extension);
        List<ConceptAutocompleteDTO> matches = formats.stream()
                .filter(format -> namesOf(format).contains(wanted))
                .toList();
        return matches.size() == 1 ? Optional.of(matches.get(0)) : Optional.empty();
    }

    /** The names a value answers to: « PDF / PDF-A » is pdf and pdf-a, « DNG (RAW) » is dng and raw. */
    private static Set<String> namesOf(ConceptAutocompleteDTO format) {
        Set<String> names = new HashSet<>();
        Stream<String> labels = Stream.concat(
                Stream.of(format.getOriginalPrefLabel(), format.getConceptLabelToDisplay() == null
                        ? null : format.getConceptLabelToDisplay().getLabel()),
                format.getAltLabels() == null ? Stream.empty() : format.getAltLabels().stream());
        labels.filter(Objects::nonNull)
                .flatMap(label -> Arrays.stream(label.split("[/(),]")))
                .map(BulkRowListState::normalize)
                .filter(part -> !part.isEmpty())
                .forEach(names::add);
        return names;
    }
}
