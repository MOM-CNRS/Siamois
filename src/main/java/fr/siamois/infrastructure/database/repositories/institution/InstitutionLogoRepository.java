package fr.siamois.infrastructure.database.repositories.institution;

import fr.siamois.domain.models.institution.InstitutionLogo;
import org.springframework.data.repository.CrudRepository;

public interface InstitutionLogoRepository extends CrudRepository<InstitutionLogo, Long> {
}
