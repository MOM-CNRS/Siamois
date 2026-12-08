package fr.siamois.infrastructure.dataimport;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * How the columns of one sheet are rewritten before they are read. Not part of the {@code _meta} sheet: set on the
 * import screen and kept in import templates.
 *
 * @param splits normalized column name → the column cut into several fields
 * @param lists  normalized column name → the separator between its values
 * @param joins  field key → the text put between the columns feeding it
 * @param copies normalized column name → the other fields that receive the same value
 * @param units  normalized column name → the unit its numbers are written in, for a measurement field
 */
public record ColumnRules(Map<String, Split> splits, Map<String, String> lists, Map<String, String> joins,
                          Map<String, List<String>> copies, Map<String, String> units) {

    public ColumnRules(Map<String, Split> splits, Map<String, String> lists, Map<String, String> joins,
                       Map<String, List<String>> copies) {
        this(splits, lists, joins, copies, new java.util.HashMap<>());
    }

    public ColumnRules(Map<String, Split> splits, Map<String, String> lists, Map<String, String> joins) {
        this(splits, lists, joins, new java.util.HashMap<>());
    }

    /** @param fields the field of each part, in order; empty for a part not read. The last one takes the rest. */
    public record Split(String separator, List<String> fields) {
    }

    private static final Set<String> MULTIPLE = Set.of("contributeurs email", "collecteurs emails", "phases",
            "periodes label", "mots cles label", "chronologie label", "matiere label", "classe matiere label", ImportSchema.KEY_CONTAINERS, "elements associes", "nature support",
            "auteurs", "contributeurs", "sujets", "collecteurs noms", "responsable traitement",
            "responsable scientifique");

    /**
     * Fields holding persons by name: the separator set on their column is the one between the last and the first
     * name, persons being separated by « | » or « ; ».
     */
    private static final Set<String> PERSON_NAMES = Set.of("collecteurs noms", "auteurs", "contributeurs",
            "responsable traitement", "responsable scientifique");

    public static boolean isPersonName(String key) {
        return PERSON_NAMES.contains(key);
    }

    public boolean isEmpty() {
        return splits.isEmpty() && lists.isEmpty() && joins.isEmpty() && copies.isEmpty() && units.isEmpty();
    }

    /** Whether a field can receive several values; a field of the project may, its kind is not known here. */
    public static boolean takesList(String key) {
        return "enfants".equals(key) || MULTIPLE.contains(key) || ProjectFieldKeys.isProjectField(key);
    }

    /** What the parsers expect between the values of a field. */
    static String canonicalSeparator(String key) {
        return "enfants".equals(key) ? "&&" : ";";
    }

    public static String defaultJoin(String key) {
        return takesList(key) && !ProjectFieldKeys.isProjectField(key) ? canonicalSeparator(key) : " ";
    }

    /** The fields a column feeds whole: its own, unless it is split, then those it is copied to. */
    List<String> wholeKeys(String column, Map<String, String> aliases) {
        List<String> keys = new ArrayList<>(copies().getOrDefault(column, List.of()));
        String own = aliases.get(column);
        if (!splits().containsKey(column) && own != null) {
            keys.add(0, own);
        }
        keys.removeIf(key -> key.isEmpty() || ImportSchema.IGNORED_COLUMN.equals(key));
        return keys;
    }
}
