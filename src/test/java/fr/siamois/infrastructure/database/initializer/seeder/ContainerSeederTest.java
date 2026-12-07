package fr.siamois.infrastructure.database.initializer.seeder;

import fr.siamois.domain.models.actionunit.ActionUnit;
import fr.siamois.domain.models.container.Container;
import fr.siamois.domain.models.institution.Institution;
import fr.siamois.domain.models.misc.SeedCounts;
import fr.siamois.infrastructure.database.repositories.ContainerRepository;
import fr.siamois.infrastructure.database.repositories.actionunit.ActionUnitRepository;
import fr.siamois.infrastructure.dataimport.ImportSchema;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ContainerSeederTest {

    @Mock
    ContainerRepository containerRepository;
    @Mock
    ActionUnitRepository actionUnitRepository;
    @Mock
    PersonSeeder personSeeder;
    @InjectMocks
    ContainerSeeder seeder;
    @Captor
    ArgumentCaptor<List<Container>> saved;

    @Test
    void seed_createsTheSheetAndTheReferencedContainers_once() {
        ActionUnit project = new ActionUnit();
        project.setCreatedByInstitution(new Institution());
        when(actionUnitRepository.findById(1L)).thenReturn(Optional.of(project));
        Container existing = new Container();
        existing.setIdentifier("2");
        when(containerRepository.findAllByActionUnitId(1L)).thenReturn(List.of(existing));
        SeedCounts counts = new SeedCounts();

        seeder.seed(List.of(new ContainerSeeder.ContainerSpecs("5001", null, 2)),
                new LinkedHashSet<>(List.of("2", "5001", "14")), 1L, counts);

        verify(containerRepository).saveAll(saved.capture());
        assertThat(saved.getValue()).extracting(Container::getIdentifier).containsExactly("5001", "14");
        assertThat(counts.get(ImportSchema.CONTAINER).created()).isEqualTo(2);
    }

    @Test
    void seed_doesNothing_withoutContainers() {
        seeder.seed(List.of(), Set.of(), 1L, new SeedCounts());

        verifyNoInteractions(containerRepository, actionUnitRepository);
    }
}
