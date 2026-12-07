package fr.siamois.infrastructure.dataimport;

import fr.siamois.infrastructure.database.initializer.seeder.ImportSpecs;

import java.util.List;
import java.util.Map;

/**
 * @param allSheetColumns  raw column headers per sheet (all except _meta), for display
 * @param fileHasMeta      whether the workbook has a {@code _meta} sheet (its own mapping, read when no template is chosen)
 */
public record ImportResult(
        ImportSpecs specs,
        List<ImportError> errors,
        SheetMetadata meta,
        Map<String, List<String>> allSheetColumns,
        boolean fileHasMeta
) {
    public ImportResult(ImportSpecs specs, List<ImportError> errors, SheetMetadata meta, Map<String, List<String>> allSheetColumns) {
        this(specs, errors, meta, allSheetColumns, false);
    }

    public boolean hasErrors() { return !errors.isEmpty(); }
}
