package fr.siamois.ui.form.dto;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import fr.siamois.domain.models.form.customfield.basetypes.CustomFieldText;
import fr.siamois.domain.models.form.rules.Condition;
import fr.siamois.domain.models.form.rules.FieldRules;
import fr.siamois.domain.models.form.rules.FieldValueSpec;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class FormUiDtoLayoutJsonTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    private static CustomFieldText field(long id) {
        CustomFieldText field = new CustomFieldText();
        field.setId(id);
        return field;
    }

    private JsonNode firstColumn(CustomColUiDto col) throws Exception {
        CustomFormPanelUiDto panel = new CustomFormPanelUiDto.Builder()
                .name("panel")
                .addRow(new CustomRowUiDto.Builder().addColumn(col).build())
                .build();

        String json = FormUiDtoLayoutJson.serialize(List.of(panel));
        return objectMapper.readTree(json).get(0).get("rows").get(0).get("columns").get(0);
    }

    @Test
    void serialize_emitsAStructuredWidthObjectForAColumnBuiltWithWidth() throws Exception {
        JsonNode column = firstColumn(new CustomColUiDto.Builder().width(ColumnWidth.STANDARD).field(field(42)).build());

        assertThat(column.get("width").get("span").asInt()).isEqualTo(12);
        assertThat(column.get("width").get("md").asInt()).isEqualTo(6);
        assertThat(column.get("width").get("lg").asInt()).isEqualTo(3);
        assertThat(column.get("hidden").asBoolean()).isFalse();
        assertThat(column.has("className")).isFalse();
    }

    @Test
    void serialize_omitsAbsentBreakpointsFromTheWidthObject() throws Exception {
        JsonNode column = firstColumn(new CustomColUiDto.Builder().width(new ColumnWidth(12, null, null)).field(field(42)).build());

        assertThat(column.get("width").get("span").asInt()).isEqualTo(12);
        assertThat(column.get("width").has("md")).isFalse();
        assertThat(column.get("width").has("lg")).isFalse();
    }

    @Test
    void serialize_emitsTheUnitsAFormConfigurationOffersForAMeasurement() throws Exception {
        JsonNode column = firstColumn(new CustomColUiDto.Builder().width(ColumnWidth.STANDARD).field(field(42))
                .units(new fr.siamois.domain.models.form.config.FieldUnits(2L, List.of(
                        new fr.siamois.domain.models.form.config.FieldUnits.UnitRef(1L, "m²"),
                        new fr.siamois.domain.models.form.config.FieldUnits.UnitRef(2L, "ha")))).build());

        assertThat(column.get("units").get("default").asText()).isEqualTo("ha");
        assertThat(column.get("units").get("symbols")).extracting(JsonNode::asText).containsExactly("m²", "ha");
    }

    @Test
    void serialize_flagsAColumnTheMobileAppDoesNotShowAsNotFieldwork() throws Exception {
        JsonNode column = firstColumn(new CustomColUiDto.Builder().width(ColumnWidth.STANDARD).field(field(42))
                .fieldwork(false).build());

        assertThat(column.get("fieldwork").asBoolean()).isFalse();
    }

    @Test
    void serialize_leavesOutTheFieldworkFlagWhenTheFieldIsShownOnSite() throws Exception {
        assertThat(firstColumn(new CustomColUiDto.Builder().width(ColumnWidth.STANDARD).field(field(42)).build())
                .has("fieldwork")).isFalse();
    }

    @Test
    void serialize_leavesOutUnitsWhenThereAreNone() throws Exception {
        assertThat(firstColumn(new CustomColUiDto.Builder().width(ColumnWidth.STANDARD).field(field(42)).build()).has("units")).isFalse();
    }

    @Test
    void serialize_marksAHiddenColumn() throws Exception {
        JsonNode column = firstColumn(new CustomColUiDto.Builder().width(ColumnWidth.STANDARD).hidden(true).field(field(42)).build());

        assertThat(column.get("hidden").asBoolean()).isTrue();
    }

    @Test
    void serialize_fallsBackToClassNameForAColumnWithNoWidth() throws Exception {
        JsonNode column = firstColumn(new CustomColUiDto.Builder().className("ui-g-12 ui-md-6 ui-lg-4").field(field(42)).build());

        assertThat(column.get("className").asText()).isEqualTo("ui-g-12 ui-md-6 ui-lg-4");
        assertThat(column.has("width")).isFalse();
    }

    @Test
    void serialize_emitsRulesWithConceptIds() throws Exception {
        CustomColUiDto col = new CustomColUiDto.Builder().width(ColumnWidth.STANDARD).field(field(42))
                .rules(FieldRules.NONE.withEnabledWhen(Condition.eq(7L, FieldValueSpec.concept(5L))))
                .build();
        CustomFormPanelUiDto panel = new CustomFormPanelUiDto.Builder()
                .name("panel")
                .addRow(new CustomRowUiDto.Builder().addColumn(col).build())
                .build();

        String json = FormUiDtoLayoutJson.serialize(List.of(panel));
        JsonNode column = objectMapper.readTree(json).get(0).get("rows").get(0).get("columns").get(0);

        JsonNode leaf = column.get("rules").get("enabledWhen");
        assertThat(leaf.get("fieldId").asLong()).isEqualTo(7L);
        assertThat(leaf.get("values").get(0).get("conceptId").asText()).isEqualTo("5");
    }

    @Test
    void serialize_omitsRulesForAColumnWithout() throws Exception {
        JsonNode column = firstColumn(new CustomColUiDto.Builder().width(ColumnWidth.STANDARD).field(field(42)).build());

        assertThat(column.has("rules")).isFalse();
        assertThat(column.has("enabledWhen")).isFalse();
        assertThat(column.has("dependsOn")).isFalse();
    }
}
