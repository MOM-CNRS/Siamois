package fr.siamois.infrastructure.database.initializer.seeder;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;

@Slf4j
@Service
public class SpatialUnitRelSeeder {

    public record SpatialUnitRelDTO(String parent, String child) {

    }

    /**
     * To rework with the import: the hierarchy of the places now lives on {@code relation_link} (the hierarchical relation of the
     * system fields -217 / -216, source = parent), not on the former {@code spatial_hierarchy} table this used to
     * fill. The parent/child pairs read by the import are ignored until the import is reworked: create the links
     * through {@code RelationLinkService.apply} (loop and institution checks included).
     *
     * @param specs parent/child name pairs of the import
     * @param institutionId institution the places belong to
     */
    public void seed(List<SpatialUnitRelDTO> specs, Long institutionId) {
        if (specs != null && !specs.isEmpty()) {
            log.warn("Place hierarchy import skipped ({} pairs): not yet ported to relation_link", specs.size());
        }
    }
}
