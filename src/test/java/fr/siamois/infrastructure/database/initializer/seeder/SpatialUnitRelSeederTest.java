package fr.siamois.infrastructure.database.initializer.seeder;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

class SpatialUnitRelSeederTest {

    private final SpatialUnitRelSeeder relSeeder = new SpatialUnitRelSeeder();

    @Test
    void seed_isIgnoredUntilTheImportIsPortedToRelationLink() {
        assertDoesNotThrow(() -> relSeeder.seed(List.of(new SpatialUnitRelSeeder.SpatialUnitRelDTO("A", "B")), 1L));
    }

    @Test
    void seed_emptyOrNullSpecs_isANoOp() {
        assertDoesNotThrow(() -> relSeeder.seed(List.of(), 1L));
        assertDoesNotThrow(() -> relSeeder.seed(null, 1L));
    }
}
