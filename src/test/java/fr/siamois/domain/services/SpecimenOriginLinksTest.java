package fr.siamois.domain.services;

import fr.siamois.domain.models.recordingunit.RecordingUnit;
import fr.siamois.domain.models.relation.RelationEndKind;
import fr.siamois.domain.models.relation.RelationSide;
import fr.siamois.domain.models.specimen.Specimen;
import fr.siamois.domain.services.relation.RelationFieldIndex;
import fr.siamois.domain.services.relation.RelationLinkService;
import fr.siamois.infrastructure.database.repositories.recordingunit.RecordingUnitRepository;
import fr.siamois.infrastructure.database.repositories.relation.RelationTreeQueries;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SpecimenOriginLinksTest {

    private final RelationFieldIndex index = mock(RelationFieldIndex.class);
    private final RelationTreeQueries queries = mock(RelationTreeQueries.class);
    private final RecordingUnitRepository units = mock(RecordingUnitRepository.class);
    private final SpecimenOriginLinks links = new SpecimenOriginLinks(index, queries, mock(RelationLinkService.class), units);

    @BeforeEach
    void definition() {
        when(index.sides()).thenReturn(Map.of(SpecimenOriginLinks.FINDS_FIELD_ID,
                new RelationFieldIndex.Side(9L, RelationSide.SOURCE, true, false)));
    }

    private static Specimen find(long id) {
        Specimen s = new Specimen();
        s.setId(id);
        return s;
    }

    @Test
    void fillGivesEachFindItsUnitInTwoQueries() {
        Specimen first = find(1);
        Specimen loose = find(2);
        RecordingUnit unit = new RecordingUnit();
        unit.setId(50L);
        when(queries.pairs(eq(9L), eq(RelationEndKind.RECORDING_UNIT), eq(RelationEndKind.SPECIMEN), anyCollection(), eq(true)))
                .thenReturn(List.<Object[]>of(new Object[]{1L, 50L}));
        when(units.findAllById(anyCollection())).thenReturn(List.of(unit));

        links.fill(List.of(first, loose));

        assertThat(first.getRecordingUnit()).isSameAs(unit);
        assertThat(loose.getRecordingUnit()).isNull();
    }

    @Test
    void fillSkipsTheFindsThatAlreadyHaveAUnit() {
        Specimen done = find(1);
        done.setRecordingUnit(new RecordingUnit());

        links.fill(List.of(done));

        verify(queries, never()).pairs(anyLong(), any(), any(), anyCollection(), any(Boolean.class));
    }

    @Test
    void theStaticSpecificationsReadTheDefinitionOfTheLinksOnceRegistered() {
        links.register();
        when(queries.pairs(eq(9L), eq(RelationEndKind.RECORDING_UNIT), eq(RelationEndKind.SPECIMEN), anyCollection(), eq(false)))
                .thenReturn(List.<Object[]>of(new Object[]{50L, 1L}, new Object[]{50L, 2L}));

        assertThat(SpecimenOriginLinks.definitionIds()).containsExactly(9L);
        assertThat(links.relation()).isNotNull();
        assertThat(links.specimenIdsOf(50L)).containsExactlyInAnyOrder(1L, 2L);
    }
}
