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
    public static final String OP_IN = "IN";
    public static final String OP_NOT_IN = "NOT_IN";

    public static final String NAME = "name";
    public static final String TYPE = "type";
    public static final String STATE = "state";
    private static final List<String> FILTERABLE = List.of(NAME, TYPE, STATE);

    /** The filters that have a chip in the bar, in the order they were added. */
    private List<String> shownFilters = new ArrayList<>();
    private String typeOperator = OP_IN;
    private String stateOperator = OP_IN;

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

    public boolean isShown(String column) {
        return shownFilters.contains(column);
    }

    /** True while some column has no chip yet. */
    public boolean isFilterAvailable() {
        return shownFilters.size() < FILTERABLE.size();
    }

    public void addFilter(String column) {
        if (FILTERABLE.contains(column) && !isShown(column)) {
            shownFilters.add(column);
        }
    }

    /** Removes the chip along with what it filtered on. */
    public void removeFilter(String column) {
        shownFilters.remove(column);
        switch (column) {
            case NAME -> {
                nameMode = NAME_CONTAINS;
                nameQuery = null;
            }
            case TYPE -> {
                typeOperator = OP_IN;
                types = new ArrayList<>();
            }
            case STATE -> {
                stateOperator = OP_IN;
                states = new ArrayList<>();
            }
            default -> throw new IllegalArgumentException("Unknown filter: " + column);
        }
    }

    /** Whether a value passes a list filter: « is » keeps the checked ones, « is not » the others. */
    static boolean matchesChoice(String operator, java.util.Collection<String> checked, String value) {
        return OP_NOT_IN.equals(operator) != checked.contains(value);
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
