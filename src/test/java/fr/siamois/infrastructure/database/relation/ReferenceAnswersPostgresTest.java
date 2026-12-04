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

/** The reference fields of the forms, whose answers are links of relation_link, and the old column gone. Skipped without Docker. */
@Testcontainers(disabledWithoutDocker = true)
@DataJpaTest(properties = {
        "spring.autoconfigure.exclude=",
        "spring.liquibase.enabled=false",
        "spring.jpa.hibernate.ddl-auto=validate"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class ReferenceAnswersPostgresTest {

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
    void aDefinitionNeedsNoFieldOnTheTargetSide() {
        jdbc.update("INSERT INTO custom_field (custom_field_id, answer_type, label, is_system_field) "
                + "VALUES (990001, 'SELECT_ONE_SPATIAL_UNIT', 'lieu', false)");

        long definition = id("SELECT public.ensure_reference_field_definition(990001, 'SPATIAL_UNIT')");

        assertThat(jdbc.queryForObject("SELECT fk_target_field_id FROM relation_definition WHERE relation_definition_id = ?",
                Long.class, definition)).isNull();
        assertThat(jdbc.queryForList("SELECT k.side || ':' || k.kind FROM relation_rule_kind k JOIN relation_rule r "
                        + "ON r.relation_rule_id = k.fk_relation_rule_id WHERE r.fk_relation_definition_id = ?", String.class, definition))
                .containsExactlyInAnyOrder("SOURCE:RECORDING_UNIT", "SOURCE:SPECIMEN", "SOURCE:PHASE", "SOURCE:CONTAINER",
                        "SOURCE:DOCUMENT", "SOURCE:STUDY", "TARGET:SPATIAL_UNIT");
    }

    @Test
    void theDefinitionIsMadeOnceWhateverTheNumberOfCalls() {
        jdbc.update("INSERT INTO custom_field (custom_field_id, answer_type, label, is_system_field) "
                + "VALUES (990002, 'SELECT_ONE_ACTION_UNIT', 'projet', false)");

        long first = id("SELECT public.ensure_reference_field_definition(990002, 'ACTION_UNIT')");
        long second = id("SELECT public.ensure_reference_field_definition(990002, 'ACTION_UNIT')");

        assertThat(second).isEqualTo(first);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM relation_rule WHERE fk_relation_definition_id = ?", Integer.class, first))
                .isEqualTo(1);
    }

    @Test
    void theOldAnswerTablesAreGone() {
        assertThat(jdbc.queryForObject("SELECT count(*) FROM information_schema.tables WHERE table_name IN "
                + "('custom_field_answer_spatial_unit_answers', 'custom_field_answer_action_unit_answers')", Integer.class)).isZero();
    }

    private long id(String sql) {
        Long id = jdbc.queryForObject(sql, Long.class);
        return id == null ? 0 : id;
    }
}
