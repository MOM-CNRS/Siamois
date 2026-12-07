package fr.siamois.domain.services.form.layout;

import fr.siamois.domain.models.settings.tableconfig.ConfigurableTable;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/** The sampling section is for samples only, the human remains one for human remains only. */
class FormLayoutTypeSectionsTest {

    private static final Long[] REMAINS = {-430L, -431L};
    private static final Long[] SAMPLING = {-437L, -434L, -432L, -433L};

    private final FormLayoutSeeds seeds = new FormLayoutSeeds(mock(fr.siamois.domain.models.form.rules.ConceptIdLookup.class));

    @Test
    void eachSectionIsKeptOnItsOwnTypeOnly() {
        assertThat(seeds.fieldIdsNotForType(ConfigurableTable.MOBILIER, "th338", "1431")).containsExactlyInAnyOrder(SAMPLING);
        assertThat(seeds.fieldIdsNotForType(ConfigurableTable.MOBILIER, "th338", "1432")).containsExactlyInAnyOrder(REMAINS);
        assertThat(seeds.fieldIdsNotForType(ConfigurableTable.MOBILIER, "th354", "1426"))
                .contains(REMAINS).contains(SAMPLING).hasSize(6);
        assertThat(seeds.fieldIdsNotForType(ConfigurableTable.UE, "th338", "1199")).isEmpty();
    }

    @Test
    void aTreatmentHasNoStudyDate() {
        assertThat(seeds.fieldIdsNotForType(ConfigurableTable.STUDY, "th354", "4292037")).containsExactly(-805L);
        assertThat(seeds.fieldIdsNotForType(ConfigurableTable.STUDY, "th338", "1652")).isEmpty();
    }
}
