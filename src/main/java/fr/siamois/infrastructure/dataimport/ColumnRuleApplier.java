package fr.siamois.infrastructure.dataimport;

import org.apache.poi.ss.usermodel.*;

import java.util.*;
import java.util.regex.Pattern;

/**
 * Applies the {@link ColumnRules} to the workbook read in memory, before the parsers: a field built from a split, a
 * list or several columns gets a column of its own, and the columns it was built from are no longer read.
 */
final class ColumnRuleApplier {

    /** A piece of a field: a whole column, or one part of it. */
    private record Piece(int column, ColumnRules.Split split, int part, String listSeparator, String unit) {
    }

    private ColumnRuleApplier() {
        throw new UnsupportedOperationException();
    }

    /** @return the mapping to read the rewritten workbook with */
    static SheetMetadata apply(Workbook workbook, SheetMetadata meta) {
        Map<String, Map<String, String>> aliases = new HashMap<>(meta.columnAliases());
        meta.tableToSheets().values().forEach(names -> names.forEach(name -> {
            Sheet sheet = workbook.getSheet(name);
            if (sheet != null && sheet.getRow(0) != null) {
                applyTo(sheet, meta.rules().get(name), aliases);
            }
        }));
        return new SheetMetadata(meta.tableToSheets(), aliases, meta.exact(), meta.sheetTypes(), meta.rules());
    }

    private static void applyTo(Sheet sheet, ColumnRules rules, Map<String, Map<String, String>> allAliases) {
        String name = sheet.getSheetName();
        Map<String, String> aliases = new HashMap<>(allAliases.getOrDefault(name, Map.of()));
        ColumnRules applied = rules != null ? rules : new ColumnRules(Map.of(), Map.of(), Map.of());
        Map<String, List<Piece>> fields = piecesByField(sheet.getRow(0), aliases, applied);
        // a field read from one column as it is stays so, unless that column also feeds something else
        Set<Integer> touched = touchedColumns(fields);
        fields.values().removeIf(pieces -> pieces.stream().noneMatch(piece -> touched.contains(piece.column())));
        if (fields.isEmpty()) return;

        Set<Integer> consumed = new HashSet<>();
        int next = sheet.getRow(0).getLastCellNum();
        for (Map.Entry<String, List<Piece>> field : fields.entrySet()) {
            String header = "~r" + next;
            sheet.getRow(0).createCell(next).setCellValue(header);
            aliases.put(header, field.getKey());
            String join = applied.joins().getOrDefault(field.getKey(), ColumnRules.defaultJoin(field.getKey()));
            for (int r = 1; r <= sheet.getLastRowNum(); r++) {
                Row row = sheet.getRow(r);
                if (row == null) continue;
                String value = valueOf(row, field.getKey(), field.getValue(), join);
                if (!value.isEmpty()) row.createCell(next).setCellValue(value);
            }
            field.getValue().forEach(piece -> consumed.add(piece.column()));
            next++;
        }
        consumed.forEach(column -> sheet.getRow(0).getCell(column).setCellValue(ImportSchema.IGNORED_COLUMN));
        allAliases.put(name, aliases);
    }

    private static Map<String, List<Piece>> piecesByField(Row header, Map<String, String> aliases, ColumnRules rules) {
        Map<String, List<Piece>> whole = new LinkedHashMap<>();
        Map<String, List<Piece>> parts = new LinkedHashMap<>();
        for (Cell cell : header) {
            String column = ExcelCellHelper.normalize(cell.toString());
            ColumnRules.Split split = rules.splits().get(column);
            if (split != null) {
                addParts(parts, cell.getColumnIndex(), split);
            }
            List<String> keys = new ArrayList<>(rules.copies().getOrDefault(column, List.of()));
            String own = aliases.get(column);
            if (split == null && own != null) {
                keys.add(0, own);
            }
            for (String key : keys) {
                if (!key.isEmpty() && !ImportSchema.IGNORED_COLUMN.equals(key)) {
                    String list = ColumnRules.takesList(key) ? rules.lists().get(column) : null;
                    whole.computeIfAbsent(key, k -> new ArrayList<>())
                            .add(new Piece(cell.getColumnIndex(), null, 0, list,
                                    ProjectFieldKeys.isProjectField(key) ? rules.units().get(column) : null));
                }
            }
        }
        // a field fed by whole columns does not also take a part of a split one
        parts.forEach(whole::putIfAbsent);
        return whole;
    }

    private static void addParts(Map<String, List<Piece>> parts, int column, ColumnRules.Split split) {
        for (int i = 0; i < split.fields().size(); i++) {
            String key = split.fields().get(i);
            if (!key.isEmpty()) {
                parts.computeIfAbsent(key, k -> new ArrayList<>()).add(new Piece(column, split, i, null, null));
            }
        }
    }

    /** The columns that are rewritten: split, with a separator, or not feeding exactly one field on their own. */
    private static Set<Integer> touchedColumns(Map<String, List<Piece>> fields) {
        Set<Integer> touched = new HashSet<>();
        Set<Integer> seen = new HashSet<>();
        fields.values().forEach(pieces -> pieces.forEach(piece -> {
            if (!seen.add(piece.column()) || pieces.size() > 1 || piece.split() != null
                    || piece.listSeparator() != null || piece.unit() != null) {
                touched.add(piece.column());
            }
        }));
        return touched;
    }

    private static String valueOf(Row row, String key, List<Piece> pieces, String join) {
        StringJoiner joined = new StringJoiner(join);
        joined.setEmptyValue("");
        for (Piece piece : pieces) {
            String value = textOf(row, piece.column());
            if (piece.split() != null) {
                String[] cut = value.split(splitPattern(piece.split().separator()),
                        Math.max(2, piece.split().fields().size()));
                value = piece.part() < cut.length ? cut[piece.part()].trim() : "";
            } else if (piece.listSeparator() != null && ColumnRules.isPersonName(key)) {
                value = String.join(";", Arrays.stream(value.split("[|;]"))
                        .map(name -> name.trim().replaceFirst(Pattern.quote(piece.listSeparator()), "&"))
                        .filter(name -> !name.isEmpty()).toList());
            } else if (piece.listSeparator() != null) {
                value = String.join(ColumnRules.canonicalSeparator(key),
                        Arrays.stream(value.split(Pattern.quote(piece.listSeparator())))
                                .map(String::trim).filter(v -> !v.isEmpty()).toList());
            }
            if (!value.isEmpty()) joined.add(piece.unit() == null ? value : value + " " + piece.unit());
        }
        return joined.toString();
    }

    /** {@code ,|&} cuts at either; any other separator, a lone {@code |} included, is taken as written. */
    private static String splitPattern(String separator) {
        List<String> choices = Arrays.stream(separator.split("\\|")).filter(s -> !s.isEmpty()).toList();
        if (choices.size() < 2) return Pattern.quote(separator);
        return String.join("|", choices.stream().map(Pattern::quote).toList());
    }

    private static String textOf(Row row, int column) {
        Cell cell = row.getCell(column);
        if (cell != null && cell.getCellType() == CellType.NUMERIC && DateUtil.isCellDateFormatted(cell)) {
            return cell.getLocalDateTimeCellValue().toLocalDate().toString();
        }
        String value = ExcelCellHelper.getStringCellOrNull(row, column);
        return value == null ? "" : value.trim();
    }
}
