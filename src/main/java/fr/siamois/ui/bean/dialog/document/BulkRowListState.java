package fr.siamois.ui.bean.dialog.document;

import lombok.Getter;
import lombok.Setter;

import java.io.Serializable;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * How the file list of the bulk import is filtered and sorted. It only decides what is shown: saving and
 * sending still concern every file of the import.
 */
@Getter
@Setter
public class BulkRowListState implements Serializable {

    public static final String NAME_CONTAINS = "CONTAINS";
    public static final String NAME_STARTS_WITH = "STARTS_WITH";

    private String nameMode = NAME_CONTAINS;
    private String nameQuery;
    /** Keys of the checked types, see the bean's type options. */
    private List<String> types = new ArrayList<>();
    /** Names of the checked row states. */
    private List<String> states = new ArrayList<>();

    /** Sorted column, or null for the order the files were added in. */
    private String sortColumn;
    private boolean sortDescending;

    /** A header click goes ascending, then descending, then back to the order the files were added in. */
    public void toggleSort(String column) {
        if (!column.equals(sortColumn)) {
            sortColumn = column;
            sortDescending = false;
        } else if (!sortDescending) {
            sortDescending = true;
        } else {
            sortColumn = null;
            sortDescending = false;
        }
    }

    public String sortIcon(String column) {
        if (!column.equals(sortColumn)) {
            return "pi pi-sort-alt";
        }
        return sortDescending ? "pi pi-sort-amount-down" : "pi pi-sort-amount-up-alt";
    }

    public boolean isFiltering() {
        return !normalize(nameQuery).isEmpty() || !isEmpty(types) || !isEmpty(states);
    }

    public void clearFilters() {
        nameMode = NAME_CONTAINS;
        nameQuery = null;
        types = new ArrayList<>();
        states = new ArrayList<>();
    }

    /** Ignores case and accents. */
    boolean matchesName(String fileName) {
        String query = normalize(nameQuery);
        if (query.isEmpty()) {
            return true;
        }
        String name = normalize(fileName);
        return NAME_STARTS_WITH.equals(nameMode) ? name.startsWith(query) : name.contains(query);
    }

    static String normalize(String value) {
        if (value == null) {
            return "";
        }
        return Normalizer.normalize(value.trim(), Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT);
    }

    private static boolean isEmpty(List<String> values) {
        return values == null || values.isEmpty();
    }
}
