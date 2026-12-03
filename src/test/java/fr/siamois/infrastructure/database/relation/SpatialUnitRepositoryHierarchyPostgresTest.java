package fr.siamois.infrastructure.database.relation;

import fr.siamois.infrastructure.database.PostgresTestDatabase;
import fr.siamois.infrastructure.database.repositories.SpatialUnitRepository;
import fr.siamois.ui.bean.SessionSettingsBean;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.core.convert.ConversionService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** The roots of the places' tree, read on relation_link. Skipped without Docker. */
@Testcontainers(disabledWithoutDocker = true)
@DataJpaTest(properties = {
        "spring.autoconfigure.exclude=",
        "spring.liquibase.enabled=false",
        "spring.jpa.hibernate.ddl-auto=validate"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class SpatialUnitRepositoryHierarchyPostgresTest {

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
    private SpatialUnitRepository repository;
    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void anInstitutionHasARootWhenOneOfItsPlacesHasNoParent() {
        long person = id("INSERT INTO person (username, password) VALUES ('s-' || gen_random_uuid(), 'x') RETURNING person_id");
        long first = institution();
        long second = institution();
        long parent = place(person, first);
        long child = place(person, first);
        long orphanedElsewhere = place(person, second);
        long definition = id("SELECT relation_definition_id FROM relation_definition WHERE fk_source_field_id = -217");
        link(definition, parent, child, first);
        link(definition, parent, orphanedElsewhere, second);

        assertThat(repository.existsRootByInstitution(first, List.of(definition))).isTrue();
        // its only place has a parent: no root
        assertThat(repository.existsRootByInstitution(second, List.of(definition))).isFalse();
        // read on no definition, nothing is a parent
        assertThat(repository.existsRootByInstitution(second, List.of(-1L))).isTrue();
    }

    private long institution() {
        return id("INSERT INTO institution (creation_date, identifier, institution_name) "
                + "VALUES (now(), 's-' || gen_random_uuid(), 's') RETURNING institution_id");
    }

    private long place(long person, long institution) {
        return id("INSERT INTO spatial_unit (fk_created_by, fk_institution_id, validation_status, name) VALUES ("
                + person + ", " + institution + ", 'INCOMPLETE', 'p-' || gen_random_uuid()) RETURNING spatial_unit_id");
    }

    private void link(long definition, long source, long target, long institution) {
        jdbc.update("INSERT INTO relation_link (fk_relation_definition_id, source_kind, source_id, target_kind, target_id, "
                + "uncertain, simple, fk_institution_id) VALUES (?, 'SPATIAL_UNIT', ?, 'SPATIAL_UNIT', ?, false, true, ?)",
                definition, source, target, institution);
    }

    private long id(String sql) {
        Long id = jdbc.queryForObject(sql, Long.class);
        return id == null ? 0 : id;
    }
}
