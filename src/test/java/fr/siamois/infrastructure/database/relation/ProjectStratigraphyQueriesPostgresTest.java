package fr.siamois.infrastructure.database.relation;

import fr.siamois.infrastructure.database.PostgresTestDatabase;
import fr.siamois.infrastructure.database.repositories.relation.ProjectStratigraphyQueries;
import fr.siamois.infrastructure.database.repositories.relation.ProjectStratigraphyQueries.Pair;
import fr.siamois.infrastructure.database.repositories.relation.ProjectStratigraphyQueries.UnitRow;
import fr.siamois.ui.bean.SessionSettingsBean;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.core.convert.ConversionService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The project's stratigraphy as its Harris matrix reads it: its links only, the units they join and those above
 * them, the places of the linked units and those above. Skipped without Docker.
 */
@Testcontainers(disabledWithoutDocker = true)
@DataJpaTest(properties = {
        "spring.autoconfigure.exclude=",
        "spring.liquibase.enabled=false",
        "spring.jpa.hibernate.ddl-auto=validate"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(ProjectStratigraphyQueries.class)
class ProjectStratigraphyQueriesPostgresTest {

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
    private ProjectStratigraphyQueries queries;
    @Autowired
    private JdbcTemplate jdbc;

    private long person;
    private long institution;
    private long project;
    private long order;
    private long synchrony;

    @BeforeEach
    void createFixtures() {
        person = id("INSERT INTO person (username, password) VALUES ('s-' || gen_random_uuid(), 'x') RETURNING person_id");
        institution = id("INSERT INTO institution (creation_date, identifier, institution_name) "
                + "VALUES (now(), 's-' || gen_random_uuid(), 's') RETURNING institution_id");
        project = project();
        order = id("SELECT relation_definition_id FROM relation_definition WHERE fk_source_field_id = -328");
        synchrony = id("SELECT relation_definition_id FROM relation_definition WHERE fk_source_field_id = -330");
    }

    @Test
    void readsTheProjectsLinksFromTheMoreRecentUnit() {
        long a = unit(project, "A", null);
        long b = unit(project, "B", null);
        long c = unit(project, "C", null);
        link(project, order, a, b, true);
        link(project, synchrony, b, c, false);
        long other = project();
        link(other, order, unit(other, "X", null), unit(other, "Y", null), false);

        assertThat(queries.links(project)).extracting(l -> l.kind() + ":" + l.fromId() + ">" + l.toId() + ":" + l.uncertain())
                .containsExactly("stratigraphy:" + a + ">" + b + ":true", "synchronous:" + b + ">" + c + ":false");
    }

    @Test
    void readsTheLinkedUnitsAndTheUnitsAboveThem() {
        long a = unit(project, "A", null);
        long b = unit(project, "B", null);
        long alone = unit(project, "Alone", null);
        long structure = unit(project, "ST 1", null);
        long zone = unit(project, "Zone", null);
        parent(structure, a);
        parent(zone, structure);
        link(project, order, a, b, false);

        assertThat(queries.units(project)).extracting(UnitRow::id, UnitRow::linked).containsExactlyInAnyOrder(
                org.assertj.core.groups.Tuple.tuple(a, true), org.assertj.core.groups.Tuple.tuple(b, true),
                org.assertj.core.groups.Tuple.tuple(structure, false), org.assertj.core.groups.Tuple.tuple(zone, false));
        assertThat(queries.unitHierarchy(project)).containsExactlyInAnyOrder(new Pair(a, structure), new Pair(structure, zone));
        assertThat(queries.units(project)).extracting(UnitRow::id).doesNotContain(alone);
    }

    @Test
    void readsThePlacesOfTheLinkedUnitsAndThoseAbove() {
        long sector = place("Secteur 5");
        long trench = place("Sondage 1");
        long elsewhere = place("Ailleurs");
        // the hierarchy of the places lives on relation_link (system definition, source field -217): the parent is the source
        long placeHierarchy = id("SELECT relation_definition_id FROM relation_definition WHERE fk_source_field_id = -217");
        jdbc.update("INSERT INTO relation_link (fk_relation_definition_id, source_kind, source_id, target_kind, target_id, "
                + "uncertain, simple, fk_institution_id) VALUES (?, 'SPATIAL_UNIT', ?, 'SPATIAL_UNIT', ?, false, true, ?)",
                placeHierarchy, sector, trench, institution);
        long a = unit(project, "A", trench);
        long b = unit(project, "B", null);
        unit(project, "C", elsewhere);
        link(project, order, a, b, false);

        assertThat(queries.places(project)).extracting(ProjectStratigraphyQueries.PlaceRow::id).containsExactlyInAnyOrder(sector, trench);
        assertThat(queries.placeHierarchy(project)).containsExactly(new Pair(trench, sector));
        assertThat(queries.units(project)).filteredOn(u -> u.id() == a).extracting(UnitRow::placeId).containsExactly(trench);
    }

    private long project() {
        return id("INSERT INTO action_unit (fk_created_by, fk_institution_id, validation_status, full_identifier, "
                + "identifier, name) VALUES (" + person + ", " + institution
                + ", 'INCOMPLETE', 'S-' || gen_random_uuid(), 'S-' || gen_random_uuid(), 's') RETURNING action_unit_id");
    }

    private long unit(long inProject, String label, Long place) {
        long unit = id("INSERT INTO recording_unit (sync_revision, fk_created_by, fk_institution_id, fk_action_unit_id, "
                + "fk_author_id, validation_status, full_identifier) VALUES (0, " + person + ", "
                + institution + ", " + inProject + ", " + person + ", 'INCOMPLETE', '" + label + "') RETURNING recording_unit_id");
        if (place != null) {
            jdbc.update("INSERT INTO relation_link (fk_relation_definition_id, source_kind, source_id, target_kind, target_id, "
                    + "uncertain, simple, fk_institution_id, fk_action_unit_id) VALUES ((SELECT relation_definition_id FROM "
                    + "relation_definition WHERE fk_source_field_id = -304), 'RECORDING_UNIT', ?, 'SPATIAL_UNIT', ?, false, true, ?, ?)",
                    unit, place, institution, inProject);
        }
        return unit;
    }

    private long place(String name) {
        return id("INSERT INTO spatial_unit (fk_created_by, fk_institution_id, validation_status, name) VALUES ("
                + person + ", " + institution + ", 'INCOMPLETE', '" + name + "') RETURNING spatial_unit_id");
    }

    private void parent(long parent, long child) {
        // the hierarchy lives on relation_link (system definition, source field -320): the parent is the source
        long hierarchy = id("SELECT relation_definition_id FROM relation_definition WHERE fk_source_field_id = -320");
        link(project, hierarchy, parent, child, false);
    }

    private void link(long inProject, long definition, long sourceId, long targetId, boolean uncertain) {
        jdbc.update("INSERT INTO relation_link (fk_relation_definition_id, fk_action_unit_id, source_kind, source_id, "
                + "target_kind, target_id, uncertain, simple, fk_institution_id) VALUES (?, ?, 'RECORDING_UNIT', ?, "
                + "'RECORDING_UNIT', ?, ?, false, (SELECT fk_institution_id FROM action_unit WHERE action_unit_id = ?))",
                definition, inProject, sourceId, targetId, uncertain, inProject);
    }

    private long id(String sql) {
        Long id = jdbc.queryForObject(sql, Long.class);
        assertThat(id).isNotNull();
        return id;
    }
}
