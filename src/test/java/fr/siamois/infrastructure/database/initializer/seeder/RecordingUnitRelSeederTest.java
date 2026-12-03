package fr.siamois.infrastructure.database.initializer.seeder;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThatCode;

class RecordingUnitRelSeederTest {

    private final RecordingUnitRelSeeder relSeeder = new RecordingUnitRelSeeder();

    @Test
    void seed_isIgnoredUntilTheImportIsPortedToRelationLink() {
        assertThatCode(() -> relSeeder.seed(
                List.of(new RecordingUnitRelSeeder.RecordingUnitRelDTO("P1", "C1")), 1L, "AU")).doesNotThrowAnyException();
        assertThatCode(() -> relSeeder.seed(List.of(), 1L, "AU")).doesNotThrowAnyException();
    }
}
