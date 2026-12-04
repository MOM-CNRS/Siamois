package fr.siamois.domain.services;

import fr.siamois.domain.models.relation.RelationEndKind;
import fr.siamois.domain.models.relation.RelationSide;
import fr.siamois.domain.services.relation.RelationFieldIndex;
import fr.siamois.domain.services.relation.RelationLinkService;
import fr.siamois.infrastructure.database.repositories.relation.RelationTreeQueries;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Set;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PlaceLinksTest {

    private final RelationFieldIndex index = mock(RelationFieldIndex.class);
    private final RelationTreeQueries queries = mock(RelationTreeQueries.class);
    private final PlaceLinks links = new PlaceLinks(index, queries, mock(RelationLinkService.class));

    @BeforeEach
    void definitions() {
        when(index.sides()).thenReturn(Map.of(
                PlaceLinks.MAIN_LOCATION_FIELD_ID, new RelationFieldIndex.Side(1L, RelationSide.SOURCE, false, false),
                PlaceLinks.RECORDING_UNIT_PLACE_FIELD_ID, new RelationFieldIndex.Side(2L, RelationSide.SOURCE, false, false),
                PlaceLinks.CONTAINER_PLACE_FIELD_ID, new RelationFieldIndex.Side(3L, RelationSide.SOURCE, false, false),
                PlaceLinks.SPECIMEN_STORAGE_FIELD_ID, new RelationFieldIndex.Side(4L, RelationSide.SOURCE, false, false),
                PlaceLinks.DOCUMENT_STORAGE_FIELD_ID, new RelationFieldIndex.Side(5L, RelationSide.SOURCE, false, false)));
    }

    @Test
    void theMainLocationOfAProjectIsWrittenWithoutAProject() {
        links.setMainLocation(10L, 77L, 5L);

        verify(queries).replaceChildrenUnchecked(1L, RelationEndKind.ACTION_UNIT, RelationEndKind.SPATIAL_UNIT,
                10L, Set.of(77L), 5L, null);
    }

    @Test
    void thePlaceOfAUnitCarriesItsProject() {
        links.setRecordingUnitPlace(11L, 77L, 5L, 9L);

        verify(queries).replaceChildrenUnchecked(2L, RelationEndKind.RECORDING_UNIT, RelationEndKind.SPATIAL_UNIT,
                11L, Set.of(77L), 5L, 9L);
    }

    @Test
    void noPlaceRemovesTheLink() {
        links.setContainerPlace(12L, null, 5L, null);

        verify(queries).replaceChildrenUnchecked(3L, RelationEndKind.CONTAINER, RelationEndKind.SPATIAL_UNIT,
                12L, Set.of(), 5L, null);
    }

    @Test
    void theStoragePlaceOfAFindAndOfADocumentCarryTheirProject() {
        links.setSpecimenStorage(13L, 77L, 5L, 9L);
        links.setDocumentStorage(14L, null, 5L, 9L);

        verify(queries).replaceChildrenUnchecked(4L, RelationEndKind.SPECIMEN, RelationEndKind.SPATIAL_UNIT,
                13L, Set.of(77L), 5L, 9L);
        verify(queries).replaceChildrenUnchecked(5L, RelationEndKind.DOCUMENT, RelationEndKind.SPATIAL_UNIT,
                14L, Set.of(), 5L, 9L);
    }
}
