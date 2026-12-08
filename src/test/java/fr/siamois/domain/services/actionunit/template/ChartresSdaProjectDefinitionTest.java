package fr.siamois.domain.services.actionunit.template;

import fr.siamois.domain.services.actionunit.DefaultProjectDefinition;
import fr.siamois.domain.models.settings.tableconfig.ConfigurableTable;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ChartresSdaProjectDefinitionTest {

    @Test
    void theDefinition_namesItsThesaurusItsListsAndItsTypes() {
        var overlay = new ChartresSdaProjectDefinition().overlay();

        assertThat(overlay.vocabularyId()).isEqualTo("th354");
        assertThat(overlay.fields()).hasSize(14).containsKeys("SIARU.TYPE", "SIAS.CAT", "SIAD.TYPE", "SIAST.TYPE");
        assertThat(overlay.tables()).extracting(DefaultProjectDefinition.Table::table)
                .containsExactly(ConfigurableTable.UE, ConfigurableTable.MOBILIER, ConfigurableTable.DOCUMENT,
                        ConfigurableTable.STUDY);
        assertThat(overlay.tables()).allSatisfy(table -> assertThat(overlay.fields()).containsKey(table.typeCode()));
    }
}
