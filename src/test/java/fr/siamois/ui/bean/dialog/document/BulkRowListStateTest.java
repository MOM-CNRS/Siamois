package fr.siamois.ui.bean.dialog.document;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BulkRowListStateTest {

    private final BulkRowListState state = new BulkRowListState();

    @Test
    void toggleSort_goesAscending_thenDescending_thenBackToTheImportOrder() {
        state.toggleSort("name");
        assertThat(state.getSortColumn()).isEqualTo("name");
        assertThat(state.isSortDescending()).isFalse();

        state.toggleSort("name");
        assertThat(state.isSortDescending()).isTrue();

        state.toggleSort("name");
        assertThat(state.getSortColumn()).isNull();
        assertThat(state.isSortDescending()).isFalse();
    }

    @Test
    void toggleSort_onAnotherColumn_startsAscendingAgain() {
        state.toggleSort("name");
        state.toggleSort("name");

        state.toggleSort("type");

        assertThat(state.getSortColumn()).isEqualTo("type");
        assertThat(state.isSortDescending()).isFalse();
    }

    @Test
    void sortIcon_showsTheDirectionOnlyOnTheSortedColumn() {
        assertThat(state.sortIcon("name")).isEqualTo("pi pi-sort-alt");

        state.toggleSort("name");
        assertThat(state.sortIcon("name")).isEqualTo("pi pi-sort-amount-up-alt");
        assertThat(state.sortIcon("type")).isEqualTo("pi pi-sort-alt");

        state.toggleSort("name");
        assertThat(state.sortIcon("name")).isEqualTo("pi pi-sort-amount-down");
    }

    @Test
    void isFiltering_isTrueAsSoonAsOneFilterHasAValue() {
        assertThat(state.isFiltering()).isFalse();

        state.setNameQuery("   ");
        assertThat(state.isFiltering()).isFalse();

        state.setNameQuery("plan");
        assertThat(state.isFiltering()).isTrue();

        state.setNameQuery(null);
        state.setTypes(new ArrayList<>(List.of("1")));
        assertThat(state.isFiltering()).isTrue();

        state.setTypes(new ArrayList<>());
        state.setStates(new ArrayList<>(List.of("READY")));
        assertThat(state.isFiltering()).isTrue();

        state.setTypes(null);
        state.setStates(null);
        assertThat(state.isFiltering()).isFalse();
    }

    @Test
    void addFilter_keepsTheOrderOfAddition_ignoresDuplicatesAndUnknownColumns() {
        state.addFilter(BulkRowListState.STATE);
        state.addFilter(BulkRowListState.NAME);
        state.addFilter(BulkRowListState.STATE);
        state.addFilter("nope");

        assertThat(state.getShownFilters()).containsExactly("state", "name");
        assertThat(state.isShown(BulkRowListState.NAME)).isTrue();
        assertThat(state.isShown(BulkRowListState.TYPE)).isFalse();
        assertThat(state.isFilterAvailable()).isTrue();

        state.addFilter(BulkRowListState.TYPE);
        assertThat(state.isFilterAvailable()).isFalse();
    }

    @Test
    void removeFilter_dropsTheChipAndWhatItFilteredOn() {
        state.addFilter(BulkRowListState.NAME);
        state.setNameMode(BulkRowListState.NAME_STARTS_WITH);
        state.setNameQuery("plan");
        state.removeFilter(BulkRowListState.NAME);
        assertThat(state.getNameQuery()).isNull();
        assertThat(state.getNameMode()).isEqualTo(BulkRowListState.NAME_CONTAINS);

        state.addFilter(BulkRowListState.TYPE);
        state.setTypeOperator(BulkRowListState.OP_NOT_IN);
        state.setTypes(new ArrayList<>(List.of("1")));
        state.removeFilter(BulkRowListState.TYPE);
        assertThat(state.getTypes()).isEmpty();
        assertThat(state.getTypeOperator()).isEqualTo(BulkRowListState.OP_IN);

        state.addFilter(BulkRowListState.STATE);
        state.setStateOperator(BulkRowListState.OP_NOT_IN);
        state.setStates(new ArrayList<>(List.of("READY")));
        state.removeFilter(BulkRowListState.STATE);
        assertThat(state.getStates()).isEmpty();
        assertThat(state.getStateOperator()).isEqualTo(BulkRowListState.OP_IN);

        assertThat(state.getShownFilters()).isEmpty();
        assertThat(state.isFiltering()).isFalse();
    }

    @Test
    void removeFilter_ofAnUnknownColumn_isRefused() {
        assertThatThrownBy(() -> state.removeFilter("nope")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void matchesName_withoutAQueryKeepsEverything_includingAMissingName() {
        assertThat(state.matchesName("plan.pdf")).isTrue();
        assertThat(state.matchesName(null)).isTrue();
    }

    @Test
    void matchesName_containsOrStartsWith_ignoringCaseAndAccents() {
        state.setNameQuery(" ELEV ");
        assertThat(state.matchesName("plan elevation.pdf")).isTrue();
        assertThat(state.matchesName("\u00c9l\u00e9vation.pdf")).isTrue();
        assertThat(state.matchesName("photo.jpg")).isFalse();
        assertThat(state.matchesName(null)).isFalse();

        state.setNameMode(BulkRowListState.NAME_STARTS_WITH);
        assertThat(state.matchesName("plan elevation.pdf")).isFalse();
        assertThat(state.matchesName("\u00c9l\u00e9vation.pdf")).isTrue();
    }

    @Test
    void normalize_foldsAccentsAndCase_andReadsNullAsEmpty() {
        assertThat(BulkRowListState.normalize(null)).isEmpty();
        assertThat(BulkRowListState.normalize("  \u00c9COLE ")).isEqualTo("ecole");
    }

    @Test
    void matchesChoice_isKeepsTheCheckedOnes_isNotKeepsTheOthers() {
        Set<String> checked = Set.of("a");

        assertThat(BulkRowListState.matchesChoice(BulkRowListState.OP_IN, checked, "a")).isTrue();
        assertThat(BulkRowListState.matchesChoice(BulkRowListState.OP_IN, checked, "b")).isFalse();
        assertThat(BulkRowListState.matchesChoice(BulkRowListState.OP_NOT_IN, checked, "a")).isFalse();
        assertThat(BulkRowListState.matchesChoice(BulkRowListState.OP_NOT_IN, checked, "b")).isTrue();
    }
}
