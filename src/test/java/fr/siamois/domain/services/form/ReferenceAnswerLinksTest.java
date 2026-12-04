package fr.siamois.domain.services.form;

import fr.siamois.domain.models.form.customfield.CustomField;
import fr.siamois.domain.models.form.customfield.actionunit.CustomFieldSelectOneActionUnit;
import fr.siamois.domain.models.form.customfield.basetypes.CustomFieldText;
import fr.siamois.domain.models.form.customfield.spatialunit.CustomFieldSelectMultipleSpatialUnit;
import fr.siamois.domain.models.form.customfield.spatialunit.CustomFieldSelectMultipleSpatialUnitTree;
import fr.siamois.domain.models.form.customfield.spatialunit.CustomFieldSelectOneSpatialUnit;
import fr.siamois.domain.models.relation.RelationEndKind;
import fr.siamois.infrastructure.database.repositories.relation.RelationTreeQueries;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The reference answers on the links, against a mocked entity manager (the SQL itself is run by the Postgres test). */
class ReferenceAnswerLinksTest {

    private final EntityManager entityManager = mock(EntityManager.class);
    private final RelationTreeQueries treeQueries = mock(RelationTreeQueries.class);
    private final Query query = mock(Query.class, RETURNS_SELF);
    private ReferenceAnswerLinks links;

    @BeforeEach
    void setUp() {
        links = new ReferenceAnswerLinks(treeQueries);
        ReflectionTestUtils.setField(links, "entityManager", entityManager);
        when(entityManager.createNativeQuery(anyString())).thenReturn(query);
    }

    private static List<Object> rows(Object[]... rows) {
        return new ArrayList<>(List.of(rows));
    }

    private static <T extends CustomField> T field(T field, long id, boolean system) {
        field.setId(id);
        field.setIsSystemField(system);
        return field;
    }

    @Test
    void onlyTheNonSystemPlaceAndProjectFieldsAreReferenceFields() {
        assertThat(ReferenceAnswerLinks.isReferenceField(field(new CustomFieldSelectOneSpatialUnit(), 1, false))).isTrue();
        assertThat(ReferenceAnswerLinks.isReferenceField(field(new CustomFieldSelectMultipleSpatialUnit(), 2, false))).isTrue();
        assertThat(ReferenceAnswerLinks.isReferenceField(field(new CustomFieldSelectMultipleSpatialUnitTree(), 3, false))).isTrue();
        assertThat(ReferenceAnswerLinks.isReferenceField(field(new CustomFieldSelectOneActionUnit(), 4, false))).isTrue();
        assertThat(ReferenceAnswerLinks.isReferenceField(field(new CustomFieldSelectOneActionUnit(), 5, true))).isFalse();
        assertThat(ReferenceAnswerLinks.isReferenceField(field(new CustomFieldText(), 6, false))).isFalse();
        assertThat(ReferenceAnswerLinks.isReferenceField(null)).isFalse();
    }

    @Test
    void aFieldPointsAtProjectsOrPlaces() {
        assertThat(ReferenceAnswerLinks.targetKindOf(field(new CustomFieldSelectOneActionUnit(), 4, false)))
                .isEqualTo(RelationEndKind.ACTION_UNIT);
        assertThat(ReferenceAnswerLinks.targetKindOf(field(new CustomFieldSelectOneSpatialUnit(), 1, false)))
                .isEqualTo(RelationEndKind.SPATIAL_UNIT);
    }

    @Test
    void writeReplacesTheLinksOfTheRecordInThePickedOrderWithItsInstitutionAndProject() {
        CustomField field = field(new CustomFieldSelectMultipleSpatialUnit(), 8, false);
        when(query.getSingleResult()).thenReturn(40L);
        when(query.getResultList()).thenReturn(rows(new Object[]{3L, 9L}));

        links.write(field, RelationEndKind.SPECIMEN, 12L, List.of(5L, 4L));

        verify(treeQueries).replaceChildrenUnchecked(40L, RelationEndKind.SPECIMEN, RelationEndKind.SPATIAL_UNIT, 12L,
                new LinkedHashSet<>(List.of(5L, 4L)), 3L, 9L);
    }

    @Test
    void writeKeepsARecordWithoutProjectUnscopedAndIgnoresAMissingRecord() {
        CustomField field = field(new CustomFieldSelectOneSpatialUnit(), 8, false);
        when(query.getSingleResult()).thenReturn(40L);
        when(query.getResultList()).thenReturn(rows(new Object[]{3L, null}));

        links.write(field, RelationEndKind.DOCUMENT, 12L, List.of(5L));

        verify(treeQueries).replaceChildrenUnchecked(eq(40L), eq(RelationEndKind.DOCUMENT), eq(RelationEndKind.SPATIAL_UNIT),
                eq(12L), any(Collection.class), eq(3L), isNull());

        org.mockito.Mockito.clearInvocations(treeQueries);
        when(query.getResultList()).thenReturn(List.of());
        links.write(field, RelationEndKind.STUDY, 13L, List.of(5L));
        verify(treeQueries, never()).replaceChildrenUnchecked(org.mockito.ArgumentMatchers.anyLong(), any(), any(),
                org.mockito.ArgumentMatchers.anyLong(), any(), org.mockito.ArgumentMatchers.anyLong(), any());
    }

    @Test
    void readGroupsThePicksByRecordThenFieldInTheirOrder() {
        when(query.getResultList()).thenReturn(rows(new Object[]{1L, 8L, 5L}, new Object[]{1L, 8L, 4L},
                new Object[]{2L, 9L, 6L}));

        Map<Long, Map<Long, List<Long>>> picks = links.read(RelationEndKind.RECORDING_UNIT, List.of(1L, 2L), List.of(8L, 9L));

        assertThat(picks.get(1L)).containsEntry(8L, List.of(5L, 4L));
        assertThat(picks.get(2L)).containsEntry(9L, List.of(6L));
        assertThat(links.read(RelationEndKind.RECORDING_UNIT, 1L)).containsEntry(8L, List.of(5L, 4L));
    }

    @Test
    void readOfNothingAsksNothing() {
        assertThat(links.read(RelationEndKind.RECORDING_UNIT, new ArrayList<>(), null)).isEmpty();
        assertThat(links.read(RelationEndKind.RECORDING_UNIT, List.of(1L), List.of())).isEmpty();
        assertThat(links.read(RelationEndKind.RECORDING_UNIT, null, null)).isEmpty();
        verify(entityManager, never()).createNativeQuery(anyString());
    }

    @Test
    void readOfEveryFieldNeedsNoFieldFilter() {
        when(query.getResultList()).thenReturn(List.of());

        assertThat(links.read(RelationEndKind.PHASE, List.of(1L), null)).isEmpty();

        verify(query, never()).setParameter(eq("fields"), any());
    }

    @Test
    void forgetDropsTheLinksThenTheDefinition() {
        links.forget(8L);

        verify(entityManager, times(2)).createNativeQuery(anyString());
        verify(query, times(2)).executeUpdate();
    }

    @Test
    void countAnswersCountsTheRecordsOfTheProject() {
        when(query.getSingleResult()).thenReturn(3L);

        assertThat(links.countAnswers(8L, 9L)).isEqualTo(3L);
    }
}
