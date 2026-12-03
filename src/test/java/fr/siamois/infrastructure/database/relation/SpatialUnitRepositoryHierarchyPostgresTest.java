package fr.siamois.infrastructure.database.relation;

import fr.siamois.domain.services.EntityLinkGuard;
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
    @jakarta.persistence.PersistenceContext
    private jakarta.persistence.EntityManager entityManager;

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

    @Test
    void theCommuneRelationIsDefinedByTheChangelogAsAHierarchyOfOneCommunePerPlace() {
        long definition = id("SELECT relation_definition_id FROM relation_definition WHERE fk_source_field_id = -219");

        assertThat(jdbc.queryForObject("SELECT fk_target_field_id FROM relation_definition WHERE relation_definition_id = ?",
                Long.class, definition)).isEqualTo(-218L);
        assertThat(jdbc.queryForObject("SELECT is_hierarchical FROM relation_definition WHERE relation_definition_id = ?",
                Boolean.class, definition)).isTrue();
        // the platform default: no loop, at most one commune for the target (the parcel or the address)
        assertThat(jdbc.queryForObject("SELECT target_max FROM relation_rule WHERE fk_relation_definition_id = ? "
                + "AND fk_institution_id IS NULL AND fk_action_unit_id IS NULL", Integer.class, definition)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT no_cycle FROM relation_rule WHERE fk_relation_definition_id = ? "
                + "AND fk_institution_id IS NULL AND fk_action_unit_id IS NULL", Boolean.class, definition)).isTrue();
    }

    @Test
    void aParcelWithACommuneIsNotARoot() {
        long person = id("INSERT INTO person (username, password) VALUES ('s-' || gen_random_uuid(), 'x') RETURNING person_id");
        long institution = institution();
        long commune = place(person, institution);
        long parcel = place(person, institution);
        long communeDefinition = id("SELECT relation_definition_id FROM relation_definition WHERE fk_source_field_id = -219");
        link(communeDefinition, commune, parcel, institution);

        // the commune is a root, the parcel is not: a root exists on the commune definition alone...
        assertThat(repository.existsRootByInstitution(institution, List.of(communeDefinition))).isTrue();
        // ...and the parcel is below it
        assertThat(jdbc.queryForObject("SELECT count(*) FROM relation_link WHERE fk_relation_definition_id = ? "
                + "AND target_id = ?", Integer.class, communeDefinition, parcel)).isEqualTo(1);
    }

    @Test
    void namesAreNotUniqueAndAHomonymousCommuneIsToldByItsCode() {
        long person = id("INSERT INTO person (username, password) VALUES ('s-' || gen_random_uuid(), 'x') RETURNING person_id");
        long institution = institution();
        long vocabulary = id("INSERT INTO vocabulary (fk_type_id, fk_vocabulary_instance_id, external_id) VALUES ("
                + id("INSERT INTO vocabulary_type (label) VALUES ('t') RETURNING vocabulary_type_id") + ", "
                + id("INSERT INTO vocabulary_instance (base_uri) VALUES ('https://example.test') RETURNING vocabulary_instance_id")
                + ", 'v-' || gen_random_uuid()) RETURNING vocabulary_id");
        long type = id("INSERT INTO concept (fk_vocabulary_id) VALUES (" + vocabulary + ") RETURNING concept_id");
        long paris = commune(person, institution, type, "Saint-Denis", "93066");
        long reunion = commune(person, institution, type, "Saint-Denis", "97411");
        long uncoded = commune(person, institution, type, "Saint-Denis", null);

        // homonyms coexist, oldest first
        assertThat(repository.findByNameTypeAndInstitution("saint-denis", type, institution))
                .extracting(su -> su.getId()).containsExactly(paris, reunion, uncoded);
        // the seeders' lookup by name still answers one place when several share it
        assertThat(repository.findByNameAndInstitution("Saint-Denis", institution)).isPresent();
    }

    @Test
    void aParcelWithACommuneCanBeDeletedButACommuneWithParcelsCannot() {
        long person = id("INSERT INTO person (username, password) VALUES ('s-' || gen_random_uuid(), 'x') RETURNING person_id");
        long institution = institution();
        long commune = place(person, institution);
        long parcel = place(person, institution);
        long site = place(person, institution);
        long communeDefinition = id("SELECT relation_definition_id FROM relation_definition WHERE fk_source_field_id = -219");
        long hierarchy = id("SELECT relation_definition_id FROM relation_definition WHERE fk_source_field_id = -217");
        link(communeDefinition, commune, parcel, institution);
        link(hierarchy, site, parcel, institution);
        EntityLinkGuard guard = new EntityLinkGuard();
        org.springframework.test.util.ReflectionTestUtils.setField(guard, "entityManager", entityManager);

        // the commune still has a place below it; the parcel's own link to its commune is not what blocks it
        assertThat(guard.blockingLinks(EntityLinkGuard.Kind.SPATIAL_UNIT, commune)).isNotEmpty();
        assertThat(guard.blockingLinks(EntityLinkGuard.Kind.SPATIAL_UNIT, parcel)).isNotEmpty(); // its parent site does
        jdbc.update("DELETE FROM relation_link WHERE fk_relation_definition_id = ?", hierarchy);
        assertThat(guard.blockingLinks(EntityLinkGuard.Kind.SPATIAL_UNIT, parcel)).isEmpty();
    }

    @Test
    void theCreationLockCanBeTakenTwiceInATransaction() {
        assertThat(repository.lockForCreation("commune:1:75056")).isEqualTo(1);
        assertThat(repository.lockForCreation("commune:1:75056")).isEqualTo(1);
    }

    private long commune(long person, long institution, long type, String name, String code) {
        return id("INSERT INTO spatial_unit (fk_created_by, fk_institution_id, validation_status, name, fk_concept_type_id, insee_code) "
                + "VALUES (" + person + ", " + institution + ", 'INCOMPLETE', '" + name + "', " + type + ", "
                + (code == null ? "NULL" : "'" + code + "'") + ") RETURNING spatial_unit_id");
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
