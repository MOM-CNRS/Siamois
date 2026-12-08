package fr.siamois.infrastructure.database.relation;

import fr.siamois.infrastructure.database.PostgresTestDatabase;
import fr.siamois.ui.bean.SessionSettingsBean;
import fr.siamois.infrastructure.database.repositories.actionunit.ActionUnitRepository;
import fr.siamois.infrastructure.database.repositories.recordingunit.RecordingUnitRepository;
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

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/** The queries that return units and projects: their place is a formula on relation_link, which a native query cannot read. Skipped without Docker. */
@Testcontainers(disabledWithoutDocker = true)
@DataJpaTest(properties = {
        "spring.autoconfigure.exclude=",
        "spring.liquibase.enabled=false",
        "spring.jpa.hibernate.ddl-auto=validate"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class UnitAndProjectQueriesPostgresTest {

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
    private RecordingUnitRepository units;
    @Autowired
    private ActionUnitRepository projects;
    @Autowired
    private fr.siamois.infrastructure.database.repositories.vocabulary.ConceptRepository concepts;

    @Test
    void unitsAndProjectsAreReadWithTheirPlace() {
        long person = id("INSERT INTO person (username, password) VALUES ('u-' || gen_random_uuid(), 'x') RETURNING person_id");
        long institution = id("INSERT INTO institution (creation_date, identifier, institution_name) "
                + "VALUES (now(), 'u-' || gen_random_uuid(), 'u') RETURNING institution_id");
        String identifier = jdbc.queryForObject("SELECT identifier FROM institution WHERE institution_id = ?", String.class, institution);
        long place = id("INSERT INTO spatial_unit (validation_status, name, fk_created_by, fk_institution_id) "
                + "VALUES ('INCOMPLETE', 'lieu', " + person + ", " + institution + ") RETURNING spatial_unit_id");
        long project = id("INSERT INTO action_unit (creation_time, fk_created_by, fk_institution_id, validation_status, full_identifier, "
                + "identifier, name) VALUES (now(), " + person + ", " + institution
                + ", 'INCOMPLETE', 'PRJ-' || " + institution + ", 'PRJ-' || " + institution + ", 'd') RETURNING action_unit_id");
        long unit = id("INSERT INTO recording_unit (sync_revision, fk_created_by, fk_institution_id, fk_action_unit_id, "
                + "validation_status, full_identifier) VALUES (0, " + person + ", " + institution + ", "
                + project + ", 'INCOMPLETE', 'UE-1') RETURNING recording_unit_id");
        // the free texts of a unit have no length limit
        jdbc.update("UPDATE recording_unit SET description = ?, comments = ? WHERE recording_unit_id = ?",
                "d".repeat(10_000), "c".repeat(1_000), unit);
        link(-304, "RECORDING_UNIT", unit, "SPATIAL_UNIT", place, institution);
        String projectIdentifier = "PRJ-" + institution;

        assertThat(units.findByFullIdentifierAndInstitutionIdAndActionUnitFullIdentifier("UE-1", institution, projectIdentifier))
                .get().extracting(u -> u.getSpatialUnit().getId()).isEqualTo(place);
        assertThat(units.findAllByFullIdentifierInAndInstitutionIdAndActionUnitFullIdentifier(List.of("UE-1"), institution, projectIdentifier))
                .hasSize(1);
        assertThat(units.findByFullIdentifierAndInstitutionIdentifier("UE-1", identifier)).isPresent();
        assertThat(units.findFirstByFullIdentifierAndInstitutionIdIn("UE-1", Set.of(institution))).isPresent();
        assertThat(units.findAllWithoutArkOfInstitution(institution)).hasSize(1);

        // runs against the real schema; this project has no configured type
        assertThat(concepts.findProjectTypesByExactLabel(project, "MOBILIER", "fr", "Prélèvement")).isEmpty();

        assertThat(projects.findFirst(institution)).get().extracting(p -> p.getId()).isEqualTo(project);
        assertThat(projects.findLast(institution)).isPresent();
        assertThat(projects.findNext(institution, OffsetDateTime.now().minusDays(1), 0L)).isPresent();
        assertThat(projects.findPrevious(institution, OffsetDateTime.now().plusDays(1), 0L)).isPresent();
    }

    private void link(long sourceField, String sourceKind, long source, String targetKind, long target, long institution) {
        long definition = id("SELECT relation_definition_id FROM relation_definition WHERE fk_source_field_id = " + sourceField);
        jdbc.update("INSERT INTO relation_link (fk_relation_definition_id, source_kind, source_id, target_kind, target_id, "
                + "uncertain, simple, fk_institution_id) VALUES (?, ?, ?, ?, ?, false, true, ?)",
                definition, sourceKind, source, targetKind, target, institution);
    }

    private long id(String sql) {
        Long id = jdbc.queryForObject(sql, Long.class);
        return id == null ? 0 : id;
    }
}
