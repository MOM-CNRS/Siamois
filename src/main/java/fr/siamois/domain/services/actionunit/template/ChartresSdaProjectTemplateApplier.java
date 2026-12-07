package fr.siamois.domain.services.actionunit.template;

import fr.siamois.domain.models.UserInfo;
import fr.siamois.domain.services.actionunit.ThesaurusProjectConfigSeeder;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** The default project, with the lists of {@link ChartresSdaProjectDefinition} read in the operation's thesaurus. */
@Component
@RequiredArgsConstructor
public class ChartresSdaProjectTemplateApplier implements ProjectTemplateApplier {

    private final ChartresSdaProjectDefinition definition;
    private final ThesaurusProjectConfigSeeder seeder;
    private final ProjectThesaurusAssigner thesaurusAssigner;

    @Override
    public boolean supports(String templateId) {
        return ProjectTemplate.CHARTRES_SDA_ID.equals(templateId);
    }

    @Override
    public boolean transactional() {
        return false;
    }

    @Override
    public void apply(UserInfo info, String templateId, Long newProjectId) {
        seeder.seed(info, newProjectId, definition.overlay());
        thesaurusAssigner.assignInstitutionOrCommonCore(newProjectId);
    }
}
