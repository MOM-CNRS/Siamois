package fr.siamois.ui.form.dto;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import fr.siamois.domain.models.exceptions.form.CantSerializeFormPanelException;
import fr.siamois.domain.models.form.rules.FieldRulesJson;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Serializes a {@link FormUiDto} layout to the same compact JSON shape as
 * {@code CustomFormLayoutConverter#convertToDatabaseColumn}, for system forms that are built in
 * memory (never persisted) but still need to expose their layout as JSON over the API.
 */
public final class FormUiDtoLayoutJson {

    private static final ObjectMapper objectMapper = new ObjectMapper();
    private static final String CLASS_NAME_KEY = "className";

    private FormUiDtoLayoutJson() {
        throw new UnsupportedOperationException();
    }

    public static String serialize(List<CustomFormPanelUiDto> layout) {
        if (layout == null || layout.isEmpty()) {
            return "[]";
        }
        try {
            List<Map<String, Object>> serializedLayout = layout.stream()
                    .map(panel -> serializePanel(panel))
                    .toList();
            return objectMapper.writeValueAsString(serializedLayout);
        } catch (JsonProcessingException e) {
            throw new CantSerializeFormPanelException(e.getMessage());
        }
    }

    private static Map<String, Object> serializePanel(CustomFormPanelUiDto panel) {
        Map<String, Object> panelMap = new HashMap<>();
        panelMap.put(CLASS_NAME_KEY, panel.getClassName());
        panelMap.put("name", panel.getName());
        panelMap.put("canUserAddFields", panel.getCanUserAddFields());
        panelMap.put("isSystemPanel", panel.getIsSystemPanel());

        List<Map<String, Object>> rows = Optional.ofNullable(panel.getRows()).orElse(List.of()).stream()
                .map(row -> serializeRow(row))
                .toList();

        panelMap.put("rows", rows);
        return panelMap;
    }

    private static Map<String, Object> serializeRow(CustomRowUiDto row) {
        Map<String, Object> rowMap = new HashMap<>();
        List<Map<String, Object>> columns = Optional.ofNullable(row.getColumns()).orElse(List.of()).stream()
                .map(col -> serializeCol(col))
                .toList();
        rowMap.put("columns", columns);
        return rowMap;
    }

    private static Map<String, Object> serializeCol(CustomColUiDto col) {
        Map<String, Object> colMap = new HashMap<>();
        if (col.getWidth() != null) {
            // The structured shape (React converts this to PrimeFlex's own col-N/md:col-N/lg:col-N
            // itself — see entities/project/form.ts's toPrimeFlexClass) rather than the PrimeFaces
            // class string CustomColUiDto#getClassName() computes from the same ColumnWidth for
            // the JSF side.
            Map<String, Object> width = new HashMap<>();
            width.put("span", col.getWidth().span());
            if (col.getWidth().md() != null) {
                width.put("md", col.getWidth().md());
            }
            if (col.getWidth().lg() != null) {
                width.put("lg", col.getWidth().lg());
            }
            colMap.put("width", width);
            colMap.put("hidden", col.isHidden());
        } else {
            // Fallback for a column still built the old way (not exercised by
            // ActionUnitDetailsForm/RecordingUnitDetailsForm today, but FormUiDtoLayoutJson makes
            // no assumption that every caller has migrated).
            colMap.put(CLASS_NAME_KEY, col.getClassName());
        }
        colMap.put("isRequired", col.isRequired());
        colMap.put("isReadOnly", col.isReadOnly());
        if (col.getField() != null) {
            colMap.put("fieldId", col.getField().getId());
        }
        if (col.getRules() != null && !col.getRules().isEmpty()) {
            colMap.put("rules", FieldRulesJson.toWire(col.getRules()));
        }
        if (col.getUnits() != null && !col.getUnits().isEmpty()) {
            Map<String, Object> units = new HashMap<>();
            units.put("default", col.getUnits().defaultSymbol());
            units.put("symbols", col.getUnits().symbols());
            colMap.put("units", units);
        }
        if (!col.isFieldwork()) {
            // Written only when off: a client reads a missing flag as "shown", like every column before it existed.
            colMap.put("fieldwork", false);
        }
        if (col.getDefaultValue() != null && !col.getDefaultValue().isEmpty()) {
            colMap.put("defaultValue", Map.of("concepts", col.getDefaultValue().concepts().stream()
                    .map(c -> Map.of("conceptId", c.conceptId())).toList()));
        }
        return colMap;
    }
}
