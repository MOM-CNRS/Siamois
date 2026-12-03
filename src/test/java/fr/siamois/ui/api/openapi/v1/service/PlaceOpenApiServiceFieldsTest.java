package fr.siamois.ui.api.openapi.v1.service;

import fr.siamois.domain.models.form.customfield.CustomField;
import fr.siamois.domain.models.spatialunit.SpatialUnit;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The place list's columns are the details form's fields; the {@code fields=} parameter picks some.
 */
class PlaceOpenApiServiceFieldsTest {

    private static final String NAME = String.valueOf(SpatialUnit.NAME_FIELD.getId());
    private static final String TYPE = String.valueOf(SpatialUnit.SPATIAL_UNIT_TYPE_FIELD.getId());
    private static final String NUMBER = String.valueOf(SpatialUnit.PLACE_NUMBER_FIELD.getId());
    private static final String ADDRESS = String.valueOf(SpatialUnit.ADDRESS_FIELD.getId());
    private static final String INSEE = String.valueOf(SpatialUnit.INSEE_CODE_FIELD.getId());
    private static final String LOCALITY = String.valueOf(SpatialUnit.LOCALITY_NAME_FIELD.getId());
    private static final String SHOM = String.valueOf(SpatialUnit.SHOM_MAP_NUMBER_FIELD.getId());
    private static final String STREET = String.valueOf(SpatialUnit.ADDRESS_STREET_FIELD.getId());
    private static final String POSTCODE = String.valueOf(SpatialUnit.ADDRESS_POSTCODE_FIELD.getId());
    private static final String CITY = String.valueOf(SpatialUnit.ADDRESS_CITY_FIELD.getId());
    private static final String SECTION = String.valueOf(SpatialUnit.PARCEL_SECTION_FIELD.getId());
    private static final String PARCEL_NUMBER = String.valueOf(SpatialUnit.PARCEL_NUMBER_FIELD.getId());
    private static final String COMMENTS = String.valueOf(SpatialUnit.COMMENTS_FIELD.getId());
    private static final String GEOM = String.valueOf(SpatialUnit.GEOM_FIELD.getId());
    private static final String COMMUNE = String.valueOf(SpatialUnit.COMMUNE_FIELD.getId());

    @Test
    void aPlaceListShowsEveryFormFieldButTheAddress() {
        List<String> ids = PlaceOpenApiService.listableFields().stream()
                .map(CustomField::getId).map(String::valueOf).toList();

        assertThat(ids).containsExactlyInAnyOrder(NAME, TYPE, NUMBER, INSEE, LOCALITY, SHOM, STREET, POSTCODE, CITY, SECTION, PARCEL_NUMBER, COMMENTS, GEOM, COMMUNE).doesNotContain(ADDRESS);
    }

    @Test
    void noFieldsParameterMeansNoProjection() {
        assertThat(PlaceOpenApiService.requestedFieldIds(null)).isNull();
        assertThat(PlaceOpenApiService.requestedFieldIds("")).isNull();
        assertThat(PlaceOpenApiService.requestedFieldIds("   ")).isNull();
    }

    @Test
    void allMeansEveryListableField() {
        assertThat(PlaceOpenApiService.requestedFieldIds("all")).containsExactlyInAnyOrder(NAME, TYPE, NUMBER, INSEE, LOCALITY, SHOM, STREET, POSTCODE, CITY, SECTION, PARCEL_NUMBER, COMMENTS, GEOM, COMMUNE);
        assertThat(PlaceOpenApiService.requestedFieldIds(" ALL ")).containsExactlyInAnyOrder(NAME, TYPE, NUMBER, INSEE, LOCALITY, SHOM, STREET, POSTCODE, CITY, SECTION, PARCEL_NUMBER, COMMENTS, GEOM, COMMUNE);
    }

    @Test
    void aListOfIdsKeepsTheKnownOnesAndIgnoresTheRest() {
        Set<String> requested = PlaceOpenApiService.requestedFieldIds(NUMBER + ", 999999," + INSEE + "," + ADDRESS);

        // The address has no list value, so it is never projected either.
        assertThat(requested).containsExactly(NUMBER, INSEE);
    }

    @Test
    void onlyUnknownIdsProjectNothing() {
        assertThat(PlaceOpenApiService.requestedFieldIds("999999")).isEmpty();
    }
}
