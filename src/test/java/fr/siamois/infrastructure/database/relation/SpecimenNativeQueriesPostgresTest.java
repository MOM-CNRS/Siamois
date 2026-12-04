package fr.siamois.infrastructure.database.relation;

import fr.siamois.infrastructure.database.PostgresTestDatabase;
import fr.siamois.ui.bean.SessionSettingsBean;
import fr.siamois.infrastructure.database.repositories.specimen.SpecimenRepository;
import org.springframework.data.domain.PageRequest;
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

/** The native queries on the finds, now that their unit and its place are on relation_link, and the old column gone. Skipped without Docker. */
@Testcontainers(disabledWithoutDocker = true)
@DataJpaTest(properties = {
        "spring.autoconfigure.exclude=",
        "spring.liquibase.enabled=false",
        "spring.jpa.hibernate.ddl-auto=validate"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class SpecimenNativeQueriesPostgresTest {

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
    private SpecimenRepository specimens;


    @Test
    void theFindsAreListedByProjectUnitAndPlaceAndFoundByTheGlobalSearch() {
        long person = id("INSERT INTO person (username, password) VALUES ('s-' || gen_random_uuid(), 'x') RETURNING person_id");
        long institution = id("INSERT INTO institution (creation_date, identifier, institution_name) "
                + "VALUES (now(), 's-' || gen_random_uuid(), 's') RETURNING institution_id");
        long place = id("INSERT INTO spatial_unit (validation_status, name, fk_created_by, fk_institution_id) "
                + "VALUES ('INCOMPLETE', 'lieu', " + person + ", " + institution + ") RETURNING spatial_unit_id");
        long project = id("INSERT INTO action_unit (fk_created_by, fk_institution_id, validation_status, full_identifier, "
                + "identifier, name) VALUES (" + person + ", " + institution
                + ", 'INCOMPLETE', 'D-' || gen_random_uuid(), 'D-' || gen_random_uuid(), 'd') RETURNING action_unit_id");
        long unit = id("INSERT INTO recording_unit (sync_revision, fk_created_by, fk_institution_id, fk_action_unit_id, "
                + "fk_author_id, validation_status, full_identifier) VALUES (0, " + person + ", " + institution + ", "
                + project + ", " + person + ", 'INCOMPLETE', 'UE-1') RETURNING recording_unit_id");
        long find = id("INSERT INTO specimen (fk_created_by, fk_institution_id, fk_action_unit_id, validation_status, full_identifier) "
                + "VALUES (" + person + ", " + institution + ", " + project + ", 'INCOMPLETE', 'M-ZZZ-1') RETURNING specimen_id");
        link(-326, "RECORDING_UNIT", unit, "SPECIMEN", find, institution);
        link(-304, "RECORDING_UNIT", unit, "SPATIAL_UNIT", place, institution);
        link(-435, "SPECIMEN", find, "SPATIAL_UNIT", place, institution);

        // A native query that returns finds also reads where each is kept, which is a link
        assertThat(specimens.findAllByActionUnitIdAndByFullIdentifierContainingAndByTypesAndByGlobalContaining(
                project, null, null, null, "fr", PageRequest.of(0, 10)).getContent().get(0).getStoragePlace().getId())
                .isEqualTo(place);

        assertThat(specimens.findAllByActionUnitIdAndByFullIdentifierContainingAndByTypesAndByGlobalContaining(
                project, null, null, null, "fr", PageRequest.of(0, 10)).getTotalElements()).isEqualTo(1);
        assertThat(specimens.findAllBySpatialUnitIdAndByFullIdentifierContainingAndByTypesAndByGlobalContaining(
                place, null, null, null, "fr", PageRequest.of(0, 10)).getTotalElements()).isEqualTo(1);
        assertThat(specimens.findAllByInstitutionAndRecordingUnitIdAndByFullIdentifierContainingAndByTypesAndByGlobalContaining(
                institution, unit, null, null, null, "fr", "s.full_identifier ASC", PageRequest.of(0, 10)).getTotalElements()).isEqualTo(1);
        assertThat(specimens.findByFullIdentifierAndInstitutionIdAndRecordingUnitFullIdentifierAndActionUnitFullIdentifier(
                "M-ZZZ-1", institution, "UE-1", jdbc.queryForObject("SELECT full_identifier FROM action_unit WHERE action_unit_id = ?",
                        String.class, project))).isPresent();
        assertThat(jdbc.queryForList("SELECT entity_id FROM global_search('M-ZZZ', ?, NULL, NULL, NULL, 10)", Long.class, institution))
                .contains(find);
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
