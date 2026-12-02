package fr.siamois.ui.bean.dialog.document;

import fr.siamois.dto.entity.vocabulary.ConceptDTO;
import fr.siamois.infrastructure.database.repositories.vocabulary.dto.ConceptAutocompleteDTO;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class BulkFileFormatMatcherTest {

    private static final ConceptAutocompleteDTO PDF = format(1L, "PDF / PDF-A");
    private static final ConceptAutocompleteDTO JPEG = format(2L, "JPEG");
    private static final ConceptAutocompleteDTO TIFF = format(3L, "TIFF");
    private static final ConceptAutocompleteDTO GEOTIFF = format(4L, "GeoTIFF");
    private static final ConceptAutocompleteDTO DNG = format(5L, "DNG (RAW)");
    private static final List<ConceptAutocompleteDTO> FORMATS = List.of(PDF, JPEG, TIFF, GEOTIFF, DNG);

    @Test
    void match_readsTheNamesOfALabelAndTheUsualAliases() {
        assertThat(BulkFileFormatMatcher.match("pdf", FORMATS)).contains(PDF);
        assertThat(BulkFileFormatMatcher.match("jpg", FORMATS)).contains(JPEG);
        assertThat(BulkFileFormatMatcher.match("tif", FORMATS)).contains(TIFF);
        assertThat(BulkFileFormatMatcher.match("dng", FORMATS)).contains(DNG);
    }

    @Test
    void match_isEmptyWhenNoValueOrSeveralFit() {
        assertThat(BulkFileFormatMatcher.match("txt", FORMATS)).isEmpty();
        assertThat(BulkFileFormatMatcher.match(null, FORMATS)).isEmpty();
        assertThat(BulkFileFormatMatcher.match("pdf", List.of(PDF, format(6L, "PDF")))).isEmpty();
    }

    @Test
    void match_alsoReadsTheAlternativeLabels() {
        ConceptAutocompleteDTO withAlias = ConceptAutocompleteDTO.builder()
                .conceptLabelToDisplay(format(7L, "Photographie").getConceptLabelToDisplay())
                .originalPrefLabel("Photographie")
                .altLabels(List.of("JPEG / JPG"))
                .build();

        // The extension is only named by an alternative label of the value, not by its preferred one.
        assertThat(BulkFileFormatMatcher.match("jpg", List.of(PDF, withAlias))).contains(withAlias);
    }

    @Test
    void match_copesWithValuesThatHaveNoLabelAtAll() {
        ConceptAutocompleteDTO nameless = ConceptAutocompleteDTO.builder().build();

        assertThat(BulkFileFormatMatcher.match("pdf", List.of(nameless, PDF))).contains(PDF);
        assertThat(BulkFileFormatMatcher.match("pdf", null)).isEmpty();
        assertThat(BulkFileFormatMatcher.match("pdf", List.of())).isEmpty();
    }

    private static ConceptAutocompleteDTO format(long id, String label) {
        ConceptDTO concept = new ConceptDTO();
        concept.setId(id);
        return new ConceptAutocompleteDTO(concept, label, "fr");
    }
}
