package fr.siamois.domain.services.exporttemplate;

import fr.siamois.domain.models.recordingunit.RecordingUnit;
import fr.siamois.domain.models.specimen.Specimen;
import fr.siamois.domain.models.study.Study;
import fr.siamois.domain.services.ContainerSpecimenLinks;
import fr.siamois.domain.services.PhaseLinks;
import fr.siamois.domain.services.StudyLinks;
import fr.siamois.domain.services.relation.RelationBetween;
import fr.siamois.domain.services.relation.RelationFieldIndex;
import fr.siamois.domain.services.relation.RelationLinkService;
import fr.siamois.infrastructure.database.repositories.ContainerRepository;
import fr.siamois.infrastructure.database.repositories.PhaseRepository;
import fr.siamois.infrastructure.database.repositories.SpatialUnitRepository;
import fr.siamois.infrastructure.database.repositories.recordingunit.RecordingUnitRepository;
import fr.siamois.infrastructure.database.repositories.relation.RelationTreeQueries;
import fr.siamois.infrastructure.database.repositories.specimen.SpecimenRepository;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ExportLinksTest {

    @Test
    void fill_givesStudiesTheirUnitsAndFinds_andEveryOwnerASet() {
        ContainerSpecimenLinks containers = mock(ContainerSpecimenLinks.class);
        PhaseLinks phases = mock(PhaseLinks.class);
        StudyLinks studies = mock(StudyLinks.class);
        RelationBetween studyUnits = mock(RelationBetween.class);
        RelationBetween none = mock(RelationBetween.class);
        when(studies.recordingUnits()).thenReturn(studyUnits);
        when(studies.specimens()).thenReturn(none);
        when(containers.relation()).thenReturn(none);
        when(phases.specimens()).thenReturn(none);
        when(phases.recordingUnits()).thenReturn(none);
        RecordingUnitRepository units = mock(RecordingUnitRepository.class);
        RecordingUnit unit = new RecordingUnit();
        unit.setId(3L);
        Study study = new Study();
        study.setId(1L);
        Specimen specimen = new Specimen();
        specimen.setId(2L);
        when(studyUnits.childrenOf(any())).thenReturn(Map.of(1L, Set.of(3L, 99L)));
        when(units.findAllById(any())).thenReturn(List.of(unit));

        ExportLinks links = new ExportLinks(containers, phases, studies,
                mock(RelationFieldIndex.class, Mockito.RETURNS_DEEP_STUBS), mock(RelationTreeQueries.class),
                mock(RelationLinkService.class), mock(ContainerRepository.class), mock(PhaseRepository.class), units,
                mock(SpecimenRepository.class), mock(SpatialUnitRepository.class));

        links.fill(List.of(study, specimen, unit));

        assertThat(study.getRecordingUnits()).containsExactly(unit);
        assertThat(study.getSpecimens()).isEmpty();
        assertThat(specimen.getContainers()).isEmpty();
        assertThat(specimen.getParcels()).isEmpty();
        assertThat(unit.getPhases()).isEmpty();
    }
}
