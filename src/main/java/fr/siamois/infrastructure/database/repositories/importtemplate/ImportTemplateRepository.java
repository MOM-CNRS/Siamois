package fr.siamois.infrastructure.database.repositories.importtemplate;

import fr.siamois.domain.models.importtemplate.ImportTemplate;
import fr.siamois.domain.models.institution.Institution;
import org.springframework.data.repository.CrudRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface ImportTemplateRepository extends CrudRepository<ImportTemplate, Long> {

    List<ImportTemplate> findByInstitutionOrderByNameAsc(Institution institution);

    Optional<ImportTemplate> findByIdAndInstitution(Long id, Institution institution);

    Optional<ImportTemplate> findByInstitutionAndTemplateUuid(Institution institution, String templateUuid);

    boolean existsByInstitutionAndTemplateUuid(Institution institution, String templateUuid);

    boolean existsByInstitutionAndNameIgnoreCaseAndVersion(Institution institution, String name, String version);

    boolean existsByInstitutionAndNameIgnoreCaseAndVersionAndIdNot(Institution institution, String name, String version, Long id);
}
