package fr.siamois.infrastructure.database.relation;

import fr.siamois.domain.models.actionunit.ActionUnit;
import fr.siamois.domain.models.relation.RelationEndKind;
import fr.siamois.domain.models.relation.RelationSide;
import fr.siamois.domain.models.spatialunit.SpatialUnit;
import fr.siamois.domain.services.SpatialContextLinks;
import fr.siamois.domain.services.relation.RelationFieldIndex;
import fr.siamois.domain.services.relation.RelationLinkService;
import fr.siamois.infrastructure.database.PostgresTestDatabase;
import fr.siamois.infrastructure.database.repositories.SpatialUnitRepository;
import fr.siamois.infrastructure.database.repositories.actionunit.ActionUnitRepository;
import fr.siamois.infrastructure.database.repositories.relation.RelationTreeQueries;
import fr.siamois.infrastructure.database.repositories.specs.ActionUnitSpec;
import fr.siamois.infrastructure.database.repositories.specs.SpatialUnitSpec;
import fr.siamois.ui.bean.SessionSettingsBean;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.Sort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The spatial context of the projects on relation_link, read by the JPA specifications and the native queries that
 * used the join table. Skipped without Docker.
 */
@Testcontainers(disabledWithoutDocker = true)
@DataJpaTest(properties = {
        "spring.autoconfigure.exclude=",
        "spring.liquibase.enabled=false",
        "spring.jpa.hibernate.ddl-auto=validate"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(RelationTreeQueries.class)
class SpatialContextPostgresTest {

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> PostgresTestDatabase.get().getJdbcUrl());
        registry.add("spring.datasource.username", () -> PostgresTestDatabase.get().getUsername());
        registry.add("spring.datasource.password", () -> PostgresTestDatabase.get().getPassword());
    }

    @MockBean
    private SessionSettingsBean sessionSettingsBean;
    @MockBean
    private ConversionService conversionService;

    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private RelationTreeQueries tree;
    @Autowired
    private ActionUnitRepository actionUnitRepository;
    @Autowired
    private SpatialUnitRepository spatialUnitRepository;

    private long definition;
    private long institution;
    private long project;
    private long place;
    private long otherPlace;

    @BeforeEach
    void data() {
        definition = id("SELECT relation_definition_id FROM relation_definition WHERE fk_source_field_id = -104");
        RelationFieldIndex index = mock(RelationFieldIndex.class);
        when(index.sides()).thenReturn(Map.of(SpatialContextLinks.CONTEXT_FIELD_ID,
                new RelationFieldIndex.Side(definition, RelationSide.SOURCE, false, false)));
        SpatialContextLinks.use(new SpatialContextLinks(index, tree, mock(RelationLinkService.class),
                mock(SpatialUnitRepository.class)));
        long person = id("INSERT INTO person (username, password) VALUES ('s-' || gen_random_uuid(), 'x') RETURNING person_id");
        institution = id("INSERT INTO institution (creation_date, identifier, institution_name) "
                + "VALUES (now(), 's-' || gen_random_uuid(), 's') RETURNING institution_id");
        project = id("INSERT INTO action_unit (fk_created_by, fk_institution_id, validation_status, full_identifier, "
                + "identifier, name) VALUES (" + person + ", " + institution
                + ", 'INCOMPLETE', 'D-' || gen_random_uuid(), 'D-' || gen_random_uuid(), 'd') RETURNING action_unit_id");
        place = spatialUnit(person);
        otherPlace = spatialUnit(person);
    }

    private long spatialUnit(long person) {
        return id("INSERT INTO spatial_unit (fk_created_by, fk_institution_id, validation_status, name) VALUES ("
                + person + ", " + institution + ", 'INCOMPLETE', 'p-' || gen_random_uuid()) RETURNING spatial_unit_id");
    }

    private void writeContext(Set<Long> places) {
        tree.replaceChildrenUnchecked(definition, RelationEndKind.ACTION_UNIT, RelationEndKind.SPATIAL_UNIT, project,
                places, institution, null);
    }

    @Test
    void theProjectsOfAPlaceAreReadOnRelationLink() {
        writeContext(Set.of(place));

        List<ActionUnit> inPlace = actionUnitRepository.findAll(ActionUnitSpec.inSpatialContext(List.of(place)));
        List<ActionUnit> inOther = actionUnitRepository.findAll(ActionUnitSpec.inSpatialContext(List.of(otherPlace)));

        assertThat(inPlace).extracting(ActionUnit::getId).containsExactly(project);
        assertThat(inOther).isEmpty();
        assertThat(actionUnitRepository.countBySpatialContext(place)).isEqualTo(1);
        assertThat(actionUnitRepository.countByLocation(place)).isEqualTo(1);
        assertThat(actionUnitRepository.countByLocation(otherPlace)).isZero();
    }

    @Test
    void replacingTheContextRemovesWhatIsNotWantedAnymore() {
        writeContext(Set.of(place, otherPlace));
        writeContext(Set.of(otherPlace));

        assertThat(actionUnitRepository.countBySpatialContext(place)).isZero();
        assertThat(actionUnitRepository.countBySpatialContext(otherPlace)).isEqualTo(1);
    }

    @Test
    void theMainLocationCountsEvenWithoutSpatialContext() {
        jdbc.update("INSERT INTO relation_link (fk_relation_definition_id, source_kind, source_id, target_kind, target_id, "
                + "uncertain, simple, fk_institution_id) VALUES ((SELECT relation_definition_id FROM relation_definition "
                + "WHERE fk_source_field_id = -108), 'ACTION_UNIT', ?, 'SPATIAL_UNIT', ?, false, true, ?)", project, place, institution);

        assertThat(actionUnitRepository.countByLocation(place)).isEqualTo(1);
        assertThat(actionUnitRepository.findAll(ActionUnitSpec.actionUnitInSpatialUnit(place))).hasSize(1);
    }

    @Test
    void deletingTheProjectOrThePlaceRemovesTheContextLinks() {
        writeContext(Set.of(place));
        jdbc.update("DELETE FROM spatial_unit WHERE spatial_unit_id = ?", place);

        assertThat(jdbc.queryForObject("SELECT count(*) FROM relation_link WHERE fk_relation_definition_id = ?",
                Integer.class, definition)).isZero();
    }

    @Test
    void thePlacesCanBeSortedByTheNumberOfProjectsThatUseThem() {
        writeContext(Set.of(place));

        List<SpatialUnit> byCount = spatialUnitRepository.findAll(SpatialUnitSpec.orderByActionsCount(Sort.Direction.DESC));

        assertThat(byCount).extracting(SpatialUnit::getId).startsWith(place);
    }

    private long id(String sql) {
        Long id = jdbc.queryForObject(sql, Long.class);
        return id == null ? 0 : id;
    }
}
