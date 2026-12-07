package fr.siamois.infrastructure.dataimport;

import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;

import java.util.List;
import java.util.Map;

/**
 * Gives the rows of a sheet the type chosen for the whole sheet ({@link SheetMetadata#sheetTypes()}), in the workbook
 * read in memory, before the parsers: a row that has its own type keeps it.
 */
final class SheetTypeFiller {

    private SheetTypeFiller() {
        throw new UnsupportedOperationException();
    }

    static void fill(Workbook workbook, SheetMetadata meta) {
        meta.tableToSheets().forEach((tableId, sheetNames) -> {
            String typeKey = ImportSchema.typeKeyOf(tableId);
            if (typeKey != null) {
                sheetNames.forEach(name -> fillSheet(workbook.getSheet(name), typeKey, meta));
            }
        });
    }

    private static void fillSheet(Sheet sheet, String typeKey, SheetMetadata meta) {
        if (sheet == null || sheet.getRow(0) == null) return;
        String type = meta.sheetTypes().get(sheet.getSheetName());
        if (type == null || type.isBlank()) return;

        int column = typeColumn(sheet.getRow(0), typeKey,
                meta.columnAliases().getOrDefault(sheet.getSheetName(), Map.of()));
        for (int r = 1; r <= sheet.getLastRowNum(); r++) {
            Row row = sheet.getRow(r);
            if (row != null && hasContent(row) && isBlank(row.getCell(column))) {
                row.createCell(column).setCellValue(type.trim());
            }
        }
    }

    /** The column read as the type, added at the end of the header row (under the internal key) if there is none. */
    private static int typeColumn(Row header, String typeKey, Map<String, String> aliases) {
        for (Cell cell : header) {
            String name = ExcelCellHelper.normalize(cell.toString());
            if (typeKey.equals(aliases.getOrDefault(name, name))) {
                return cell.getColumnIndex();
            }
        }
        int added = Math.max(header.getLastCellNum(), 0);
        header.createCell(added).setCellValue(typeKey);
        return added;
    }

    private static boolean hasContent(Row row) {
        for (Cell cell : row) {
            if (!isBlank(cell)) return true;
        }
        return false;
    }

    private static boolean isBlank(Cell cell) {
        return cell == null || cell.getCellType() == CellType.BLANK
                || (cell.getCellType() == CellType.STRING && cell.getStringCellValue().isBlank());
    }
}
