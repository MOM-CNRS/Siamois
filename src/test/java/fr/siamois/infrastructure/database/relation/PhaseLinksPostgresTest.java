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

/** The phases of the recording units and of the finds, and the finds in containers, as the changelog defines them, and the old tables gone. Skipped without Docker. */
@Testcontainers(disabledWithoutDocker = true)
@DataJpaTest(properties = {
        "spring.autoconfigure.exclude=",
        "spring.liquibase.enabled=false",
        "spring.jpa.hibernate.ddl-auto=validate"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class PhaseLinksPostgresTest {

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
    void thePhasesAreSimpleHierarchicalRelationsFromThePhaseToTheRecordingUnitsAndTheFinds() {
        assertDefinition(-511L, -324L, "TARGET:RECORDING_UNIT");
        assertDefinition(-512L, -422L, "TARGET:SPECIMEN");
    }

    private void assertDefinition(long sourceField, long targetField, String targetKind) {
        assertDefinition(sourceField, targetField, targetKind, "SOURCE:PHASE");
    }

    private void assertDefinition(long sourceField, long targetField, String targetKind, String sourceKind) {
        long definition = id("SELECT relation_definition_id FROM relation_definition WHERE fk_source_field_id = " + sourceField);

        assertThat(jdbc.queryForObject("SELECT fk_target_field_id FROM relation_definition WHERE relation_definition_id = ?",
                Long.class, definition)).isEqualTo(targetField);
        assertThat(jdbc.queryForObject("SELECT is_hierarchical FROM relation_definition WHERE relation_definition_id = ?",
                Boolean.class, definition)).isTrue();
        assertThat(jdbc.queryForObject("SELECT cross_project FROM relation_rule WHERE " + PLATFORM_RULE, Boolean.class, definition)).isFalse();
        assertThat(jdbc.queryForList("SELECT k.side || ':' || k.kind FROM relation_rule_kind k JOIN relation_rule r "
                        + "ON r.relation_rule_id = k.fk_relation_rule_id WHERE r.fk_relation_definition_id = ? "
                        + "AND r.fk_institution_id IS NULL AND r.fk_action_unit_id IS NULL", String.class, definition))
                .containsExactlyInAnyOrder(sourceKind, targetKind);
    }

    @Test
    void theFindsInContainersAreASimpleHierarchicalRelationFromTheContainerToTheFind() {
        assertDefinition(-609L, -421L, "TARGET:SPECIMEN", "SOURCE:CONTAINER");
    }

    @Test
    void theStudiesAreSimpleHierarchicalRelationsFromTheStudyToTheRecordingUnitsAndTheFinds() {
        assertDefinition(-806L, -333L, "TARGET:RECORDING_UNIT", "SOURCE:STUDY");
        assertDefinition(-807L, -439L, "TARGET:SPECIMEN", "SOURCE:STUDY");
    }

    @Test
    void theSpatialContextOfAProjectIsASimpleNonHierarchicalRelationToThePlaces() {
        long definition = id("SELECT relation_definition_id FROM relation_definition WHERE fk_source_field_id = -104");

        assertThat(jdbc.queryForObject("SELECT fk_target_field_id FROM relation_definition WHERE relation_definition_id = ?",
                Long.class, definition)).isEqualTo(-220L);
        assertThat(jdbc.queryForObject("SELECT is_hierarchical FROM relation_definition WHERE relation_definition_id = ?",
                Boolean.class, definition)).isFalse();
        assertThat(jdbc.queryForList("SELECT k.side || ':' || k.kind FROM relation_rule_kind k JOIN relation_rule r "
                        + "ON r.relation_rule_id = k.fk_relation_rule_id WHERE r.fk_relation_definition_id = ? "
                        + "AND r.fk_institution_id IS NULL AND r.fk_action_unit_id IS NULL", String.class, definition))
                .containsExactlyInAnyOrder("SOURCE:ACTION_UNIT", "TARGET:SPATIAL_UNIT");
    }

    @Test
    void theOldJoinTablesAreGone() {
        assertThat(jdbc.queryForObject("SELECT count(*) FROM information_schema.tables WHERE table_name IN "
                + "('recording_unit_phase', 'specimen_phase', 'specimen_container', 'study_recording_unit', "
                + "'study_specimen', 'action_unit_spatial_context', 'action_unit_spatial_context_aud')", Integer.class)).isZero();
    }

    @Test
    void deletingARecordingUnitRemovesItsPhaseLinks() {
        long person = id("INSERT INTO person (username, password) VALUES ('s-' || gen_random_uuid(), 'x') RETURNING person_id");
        long institution = id("INSERT INTO institution (creation_date, identifier, institution_name) "
                + "VALUES (now(), 's-' || gen_random_uuid(), 's') RETURNING institution_id");
        long project = id("INSERT INTO action_unit (fk_created_by, fk_institution_id, validation_status, full_identifier, "
                + "identifier, name) VALUES (" + person + ", " + institution
                + ", 'INCOMPLETE', 'D-' || gen_random_uuid(), 'D-' || gen_random_uuid(), 'd') RETURNING action_unit_id");
        long phase = id("INSERT INTO phase (fk_created_by, fk_institution_id, fk_action_unit_id, validation_status, identifier) "
                + "VALUES (" + person + ", " + institution + ", " + project + ", 'INCOMPLETE', 'P-' || gen_random_uuid()) RETURNING phase_id");
        long unit = id("INSERT INTO recording_unit (sync_revision, fk_created_by, fk_institution_id, fk_action_unit_id, "
                + "fk_author_id, validation_status, full_identifier) VALUES (0, " + person + ", " + institution + ", "
                + project + ", " + person + ", 'INCOMPLETE', 'U-' || gen_random_uuid()) RETURNING recording_unit_id");
        long definition = id("SELECT relation_definition_id FROM relation_definition WHERE fk_source_field_id = -511");
        jdbc.update("INSERT INTO relation_link (fk_relation_definition_id, source_kind, source_id, target_kind, target_id, "
                + "uncertain, simple, fk_institution_id) VALUES (?, 'PHASE', ?, 'RECORDING_UNIT', ?, false, true, ?)",
                definition, phase, unit, institution);

        jdbc.update("DELETE FROM recording_unit WHERE recording_unit_id = ?", unit);

        assertThat(jdbc.queryForObject("SELECT count(*) FROM relation_link WHERE fk_relation_definition_id = ?",
                Integer.class, definition)).isZero();
    }

    private long id(String sql) {
        Long id = jdbc.queryForObject(sql, Long.class);
        return id == null ? 0 : id;
    }
}
