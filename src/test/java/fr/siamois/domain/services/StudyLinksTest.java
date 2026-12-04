package fr.siamois.domain.services;

import fr.siamois.domain.models.relation.RelationSide;
import fr.siamois.domain.services.relation.RelationBetween;
import fr.siamois.domain.services.relation.RelationFieldIndex;
import fr.siamois.domain.services.relation.RelationLinkService;
import fr.siamois.infrastructure.database.repositories.relation.RelationTreeQueries;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class StudyLinksTest {

    private final RelationFieldIndex index = mock(RelationFieldIndex.class);
    private final StudyLinks links = new StudyLinks(index, mock(RelationTreeQueries.class), mock(RelationLinkService.class));

    @Test
    void theRecordingUnitsAndTheFindsAreTwoRelationsOfTheStudy() {
        when(index.sides()).thenReturn(Map.of(
                StudyLinks.RECORDING_UNITS_FIELD_ID, new RelationFieldIndex.Side(7L, RelationSide.SOURCE, false, false),
                StudyLinks.SPECIMENS_FIELD_ID, new RelationFieldIndex.Side(8L, RelationSide.SOURCE, false, false)));

        assertThat(links.recordingUnits().definitionId()).isEqualTo(7L);
        assertThat(links.specimens().definitionId()).isEqualTo(8L);
    }

    @Test
    void withoutTheFieldsTheRelationsAreNotDefined() {
        when(index.sides()).thenReturn(Map.of());

        RelationBetween units = links.recordingUnits();
        RelationBetween finds = links.specimens();

        assertThatThrownBy(units::definitionId).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(finds::definitionId).isInstanceOf(IllegalStateException.class);
    }
}
