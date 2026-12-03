package fr.siamois.infrastructure.database.relation;

import fr.siamois.infrastructure.database.PostgresTestDatabase;
import fr.siamois.ui.bean.SessionSettingsBean;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.core.convert.ConversionService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.assertj.core.api.Assertions.assertThat;

/** The projects' hierarchy as the changelog defines it, and the old table and flag gone. Skipped without Docker. */
@Testcontainers(disabledWithoutDocker = true)
@DataJpaTest(properties = {
        "spring.autoconfigure.exclude=",
        "spring.liquibase.enabled=false",
        "spring.jpa.hibernate.ddl-auto=validate"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class ActionUnitHierarchyPostgresTest {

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

    @Test
    void theProjectsHierarchyIsASimpleHierarchicalRelationBetweenProjects() {
        long definition = id("SELECT relation_definition_id FROM relation_definition WHERE fk_source_field_id = -142");

        assertThat(jdbc.queryForObject("SELECT fk_target_field_id FROM relation_definition WHERE relation_definition_id = ?",
                Long.class, definition)).isEqualTo(-141L);
        assertThat(jdbc.queryForObject("SELECT is_hierarchical FROM relation_definition WHERE relation_definition_id = ?",
                Boolean.class, definition)).isTrue();
        assertThat(jdbc.queryForObject("SELECT kind FROM relation_definition WHERE relation_definition_id = ?",
                String.class, definition)).isEqualTo("SIMPLE");
    }

    @Test
    void theDefaultRuleForbidsLoopsAcceptsLinksBetweenProjectsAndOnlyProjects() {
        long definition = id("SELECT relation_definition_id FROM relation_definition WHERE fk_source_field_id = -142");
        String platform = "fk_relation_definition_id = ? AND fk_institution_id IS NULL AND fk_action_unit_id IS NULL";

        assertThat(jdbc.queryForObject("SELECT no_cycle FROM relation_rule WHERE " + platform, Boolean.class, definition)).isTrue();
        // a project is its own project: its link to its parent has none, which only this rule lets through
        assertThat(jdbc.queryForObject("SELECT cross_project FROM relation_rule WHERE " + platform, Boolean.class, definition)).isTrue();
        assertThat(jdbc.queryForList("SELECT k.side || ':' || k.kind FROM relation_rule_kind k JOIN relation_rule r "
                        + "ON r.relation_rule_id = k.fk_relation_rule_id WHERE r.fk_relation_definition_id = ? "
                        + "AND r.fk_institution_id IS NULL AND r.fk_action_unit_id IS NULL", String.class, definition))
                .containsExactlyInAnyOrder("SOURCE:ACTION_UNIT", "TARGET:ACTION_UNIT");
    }

    @Test
    void theOldTableAndItsFlagAreGone() {
        assertThat(jdbc.queryForObject("SELECT to_regclass('public.action_hierarchy') IS NULL", Boolean.class)).isTrue();
        assertThat(jdbc.queryForObject("SELECT to_regclass('public.action_hierarchy_aud') IS NULL", Boolean.class)).isTrue();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM information_schema.columns "
                + "WHERE table_name = 'action_unit' AND column_name = 'has_childrens'", Integer.class)).isZero();
    }

    @Test
    void deletingAProjectRemovesItsHierarchyLinks() {
        long person = id("INSERT INTO person (username, password) VALUES ('s-' || gen_random_uuid(), 'x') RETURNING person_id");
        long institution = id("INSERT INTO institution (creation_date, identifier, institution_name) "
                + "VALUES (now(), 's-' || gen_random_uuid(), 's') RETURNING institution_id");
        long parent = project(person, institution);
        long child = project(person, institution);
        long definition = id("SELECT relation_definition_id FROM relation_definition WHERE fk_source_field_id = -142");
        jdbc.update("INSERT INTO relation_link (fk_relation_definition_id, source_kind, source_id, target_kind, target_id, "
                + "uncertain, simple, fk_institution_id) VALUES (?, 'ACTION_UNIT', ?, 'ACTION_UNIT', ?, false, true, ?)",
                definition, parent, child, institution);

        jdbc.update("DELETE FROM action_unit WHERE action_unit_id = ?", child);

        assertThat(jdbc.queryForObject("SELECT count(*) FROM relation_link WHERE fk_relation_definition_id = ?",
                Integer.class, definition)).isZero();
    }

    private long project(long person, long institution) {
        return id("INSERT INTO action_unit (fk_created_by, fk_institution_id, validation_status, full_identifier, "
                + "identifier, name) VALUES (" + person + ", " + institution
                + ", 'INCOMPLETE', 'H-' || gen_random_uuid(), 'H-' || gen_random_uuid(), 'h') RETURNING action_unit_id");
    }

    private long id(String sql) {
        Long id = jdbc.queryForObject(sql, Long.class);
        return id == null ? 0 : id;
    }
}
