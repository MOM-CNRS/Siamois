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

/** The containers' hierarchy as the changelog defines it, and the old column gone. Skipped without Docker. */
@Testcontainers(disabledWithoutDocker = true)
@DataJpaTest(properties = {
        "spring.autoconfigure.exclude=",
        "spring.liquibase.enabled=false",
        "spring.jpa.hibernate.ddl-auto=validate"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class ContainerHierarchyPostgresTest {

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

    private static final String PLATFORM_RULE = "fk_relation_definition_id = ? AND fk_institution_id IS NULL AND fk_action_unit_id IS NULL";

    @Test
    void theContainersHierarchyIsASimpleHierarchicalRelationWithOneParentAtMost() {
        long definition = id("SELECT relation_definition_id FROM relation_definition WHERE fk_source_field_id = -611");

        assertThat(jdbc.queryForObject("SELECT fk_target_field_id FROM relation_definition WHERE relation_definition_id = ?",
                Long.class, definition)).isEqualTo(-610L);
        assertThat(jdbc.queryForObject("SELECT is_hierarchical FROM relation_definition WHERE relation_definition_id = ?",
                Boolean.class, definition)).isTrue();
        assertThat(jdbc.queryForObject("SELECT no_cycle FROM relation_rule WHERE " + PLATFORM_RULE, Boolean.class, definition)).isTrue();
        assertThat(jdbc.queryForObject("SELECT target_max FROM relation_rule WHERE " + PLATFORM_RULE, Integer.class, definition)).isEqualTo(1);
        assertThat(jdbc.queryForList("SELECT k.side || ':' || k.kind FROM relation_rule_kind k JOIN relation_rule r "
                        + "ON r.relation_rule_id = k.fk_relation_rule_id WHERE r.fk_relation_definition_id = ? "
                        + "AND r.fk_institution_id IS NULL AND r.fk_action_unit_id IS NULL", String.class, definition))
                .containsExactlyInAnyOrder("SOURCE:CONTAINER", "TARGET:CONTAINER");
    }

    @Test
    void theOldParentColumnIsGone() {
        assertThat(jdbc.queryForObject("SELECT count(*) FROM information_schema.columns WHERE table_name IN "
                + "('container', 'container_aud') AND column_name = 'fk_parent_id'", Integer.class)).isZero();
    }

    @Test
    void deletingAContainerRemovesItsHierarchyLinks() {
        long person = id("INSERT INTO person (username, password) VALUES ('s-' || gen_random_uuid(), 'x') RETURNING person_id");
        long institution = id("INSERT INTO institution (creation_date, identifier, institution_name) "
                + "VALUES (now(), 's-' || gen_random_uuid(), 's') RETURNING institution_id");
        long parent = container(person, institution);
        long child = container(person, institution);
        long definition = id("SELECT relation_definition_id FROM relation_definition WHERE fk_source_field_id = -611");
        jdbc.update("INSERT INTO relation_link (fk_relation_definition_id, source_kind, source_id, target_kind, target_id, "
                + "uncertain, simple, fk_institution_id) VALUES (?, 'CONTAINER', ?, 'CONTAINER', ?, false, true, ?)",
                definition, parent, child, institution);

        jdbc.update("DELETE FROM container WHERE container_id = ?", child);

        assertThat(jdbc.queryForObject("SELECT count(*) FROM relation_link WHERE fk_relation_definition_id = ?",
                Integer.class, definition)).isZero();
    }

    private long container(long person, long institution) {
        return id("INSERT INTO container (fk_created_by, fk_institution_id, validation_status, identifier) "
                + "VALUES (" + person + ", " + institution + ", 'INCOMPLETE', 'C-' || gen_random_uuid()) RETURNING container_id");
    }

    private long id(String sql) {
        Long id = jdbc.queryForObject(sql, Long.class);
        return id == null ? 0 : id;
    }
}
