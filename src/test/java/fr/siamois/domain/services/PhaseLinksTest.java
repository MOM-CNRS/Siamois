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

class PhaseLinksTest {

    private final RelationFieldIndex index = mock(RelationFieldIndex.class);
    private final PhaseLinks links = new PhaseLinks(index, mock(RelationTreeQueries.class), mock(RelationLinkService.class));

    @Test
    void theRecordingUnitsAndTheFindsHaveADefinitionEach() {
        when(index.sides()).thenReturn(Map.of(
                PhaseLinks.RECORDING_UNITS_FIELD_ID, new RelationFieldIndex.Side(7L, RelationSide.SOURCE, false, false),
                PhaseLinks.SPECIMENS_FIELD_ID, new RelationFieldIndex.Side(8L, RelationSide.SOURCE, false, false)));
        PhaseLinks.use(links);

        assertThat(links.recordingUnits().definitionId()).isEqualTo(7L);
        assertThat(links.specimens().definitionId()).isEqualTo(8L);
        assertThat(PhaseLinks.recordingUnitDefinitionOf()).containsExactly(7L);
        assertThat(PhaseLinks.specimenDefinitionOf()).containsExactly(8L);
    }

    @Test
    void withoutTheFieldsTheRelationsAreNotDefined() {
        when(index.sides()).thenReturn(Map.of());

        RelationBetween recordingUnits = links.recordingUnits();
        RelationBetween specimens = links.specimens();

        assertThatThrownBy(recordingUnits::definitionId).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(specimens::definitionId).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void registerMakesTheLinksAvailableToTheSpecifications() {
        when(index.sides()).thenReturn(Map.of(
                PhaseLinks.RECORDING_UNITS_FIELD_ID, new RelationFieldIndex.Side(3L, RelationSide.SOURCE, false, false)));
        links.register();

        assertThat(PhaseLinks.recordingUnitDefinitionOf()).containsExactly(3L);
    }
}
