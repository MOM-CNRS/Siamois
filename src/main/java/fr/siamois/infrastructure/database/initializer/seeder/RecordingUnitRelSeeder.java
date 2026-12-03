package fr.siamois.infrastructure.database.initializer.seeder;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;

@Slf4j
@Service
public class RecordingUnitRelSeeder {

    public record RecordingUnitRelDTO(String parent, String child) {

    }

    /**
     * TODO(import): the hierarchy of the recording units now lives on {@code relation_link} (the hierarchical
     * relation of the system fields -320 / -319, source = parent), not on the former {@code recording_unit_hierarchy}
     * table this used to fill. The parent/child pairs read by the import are ignored until the import is reworked:
     * create the links through {@code RelationLinkService.apply} (loop and project checks included).
     *
     * @param specs parent/child identifier pairs of the import
     * @param institutionId institution the recording units belong to
     * @param actionUnitIdentifier action unit identifier shared by the recording units
     */
    public void seed(List<RecordingUnitRelDTO> specs, Long institutionId, String actionUnitIdentifier) {
        if (specs != null && !specs.isEmpty()) {
            log.warn("Recording unit hierarchy import skipped ({} pairs): not yet ported to relation_link", specs.size());
        }
    }
}
