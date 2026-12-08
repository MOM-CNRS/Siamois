package fr.siamois.infrastructure.database.initializer.seeder;

import java.util.Map;

/**
 * The values one line of a file gives to fields of the project, written once its record exists.
 *
 * @param tableId    the import table of the record
 * @param identifier the record's identifier
 * @param values     field key ({@code @thesaurus/concept}) → the cell as written
 */
public record ProjectFieldValues(String tableId, String identifier, Map<String, String> values,
                                 String sheet, int excelRowNumber) {
}
