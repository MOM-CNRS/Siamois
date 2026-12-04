package fr.siamois.infrastructure.database.relation;

import fr.siamois.infrastructure.database.PostgresTestDatabase;
import fr.siamois.ui.bean.SessionSettingsBean;
import fr.siamois.domain.models.actionunit.ActionUnit;
import fr.siamois.domain.models.container.Container;
import fr.siamois.domain.models.recordingunit.RecordingUnit;
import jakarta.persistence.EntityManager;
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

/** The places of the projects, units and containers as the changelog defines them, read back through the entities, and the old column gone. Skipped without Docker. */
@Testcontainers(disabledWithoutDocker = true)
@DataJpaTest(properties = {
        "spring.autoconfigure.exclude=",
        "spring.liquibase.enabled=false",
        "spring.jpa.hibernate.ddl-auto=validate"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@org.springframework.context.annotation.Import(fr.siamois.domain.services.EntityLinkGuard.class)
class PlaceLinksPostgresTest {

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
    private EntityManager em;
    @Autowired
    private fr.siamois.domain.services.EntityLinkGuard guard;


    @Test
    void thePlacesAreSimpleNonHierarchicalRelationsFromTheRecordToThePlace() {
        assertDefinition(-108L, -221L, "ACTION_UNIT");
        assertDefinition(-304L, -222L, "RECORDING_UNIT");
        assertDefinition(-603L, -223L, "CONTAINER");
        assertDefinition(-435L, -224L, "SPECIMEN");
        assertDefinition(-729L, -225L, "DOCUMENT");
    }

    private void assertDefinition(long sourceField, long targetField, String sourceKind) {
        long definition = id("SELECT relation_definition_id FROM relation_definition WHERE fk_source_field_id = " + sourceField);
        assertThat(jdbc.queryForObject("SELECT fk_target_field_id FROM relation_definition WHERE relation_definition_id = ?",
                Long.class, definition)).isEqualTo(targetField);
        assertThat(jdbc.queryForObject("SELECT is_hierarchical FROM relation_definition WHERE relation_definition_id = ?",
                Boolean.class, definition)).isFalse();
        assertThat(jdbc.queryForList("SELECT k.side || ':' || k.kind FROM relation_rule_kind k JOIN relation_rule r "
                        + "ON r.relation_rule_id = k.fk_relation_rule_id WHERE r.fk_relation_definition_id = ? "
                        + "AND r.fk_institution_id IS NULL AND r.fk_action_unit_id IS NULL", String.class, definition))
                .containsExactlyInAnyOrder("SOURCE:" + sourceKind, "TARGET:SPATIAL_UNIT");
    }

    @Test
    void theOldColumnsAreGone() {
        assertThat(jdbc.queryForObject("SELECT count(*) FROM information_schema.columns WHERE "
                + "(table_name IN ('action_unit', 'action_unit_aud') AND column_name = 'fk_main_location') "
                + "OR (table_name IN ('recording_unit', 'recording_unit_aud', 'container', 'container_aud') "
                + "AND column_name = 'fk_spatial_unit_id') "
                + "OR (table_name IN ('specimen', 'specimen_aud', 'siamois_document', 'siamois_document_aud') "
                + "AND column_name IN ('fk_storage_place', 'fk_storage_place_mod'))", Integer.class)).isZero();
    }

    @Test
    void theEntitiesReadTheirPlaceFromTheLinks() {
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
                + project + ", " + person + ", 'INCOMPLETE', 'U-' || gen_random_uuid()) RETURNING recording_unit_id");
        long container = id("INSERT INTO container (fk_created_by, fk_institution_id, validation_status, identifier) "
                + "VALUES (" + person + ", " + institution + ", 'INCOMPLETE', 'C-' || gen_random_uuid()) RETURNING container_id");
        link(-108, "ACTION_UNIT", project, place, institution);
        link(-304, "RECORDING_UNIT", unit, place, institution);
        link(-603, "CONTAINER", container, place, institution);
        long find = id("INSERT INTO specimen (fk_created_by, fk_institution_id, fk_action_unit_id, validation_status, full_identifier) "
                + "VALUES (" + person + ", " + institution + ", " + project + ", 'INCOMPLETE', 'M-' || gen_random_uuid()) RETURNING specimen_id");
        long document = id("INSERT INTO siamois_document (validation_status, identifier, fk_created_by, fk_institution_id, fk_action_unit_id) "
                + "VALUES ('INCOMPLETE', 'DOC-' || gen_random_uuid(), " + person + ", " + institution + ", " + project
                + ") RETURNING document_id");
        link(-435, "SPECIMEN", find, place, institution);
        link(-729, "DOCUMENT", document, place, institution);
        em.flush();
        em.clear();

        // The place goes with the record: it does not forbid deleting it, but the place itself is used.
        assertThat(guard.blockingLinks(fr.siamois.domain.services.EntityLinkGuard.Kind.RECORDING_UNIT, unit)).isEmpty();
        assertThat(guard.blockingLinks(fr.siamois.domain.services.EntityLinkGuard.Kind.CONTAINER, container)).isEmpty();
        assertThat(guard.blockingLinks(fr.siamois.domain.services.EntityLinkGuard.Kind.SPECIMEN, find)).isEmpty();
        assertThat(guard.blockingLinks(fr.siamois.domain.services.EntityLinkGuard.Kind.DOCUMENT, document)).isEmpty();
        assertThat(guard.blockingLinks(fr.siamois.domain.services.EntityLinkGuard.Kind.SPATIAL_UNIT, place)).isNotEmpty();

        assertThat(em.find(ActionUnit.class, project).getMainLocation().getId()).isEqualTo(place);
        assertThat(em.find(RecordingUnit.class, unit).getSpatialUnit().getId()).isEqualTo(place);
        assertThat(em.find(Container.class, container).getSpatialUnit().getId()).isEqualTo(place);
        assertThat(em.find(fr.siamois.domain.models.specimen.Specimen.class, find).getStoragePlace().getId()).isEqualTo(place);
        assertThat(em.find(fr.siamois.domain.models.document.Document.class, document).getStoragePlace().getId()).isEqualTo(place);
        assertThat(em.createQuery("select count(r) from RecordingUnit r where r.spatialUnit.id = :id", Long.class)
                .setParameter("id", place).getSingleResult()).isEqualTo(1L);
        assertThat(em.createQuery("select count(a) from ActionUnit a where a.mainLocation.id = :id", Long.class)
                .setParameter("id", place).getSingleResult()).isEqualTo(1L);
        assertThat(em.createQuery("select count(c) from Container c where c.spatialUnit.id = :id", Long.class)
                .setParameter("id", place).getSingleResult()).isEqualTo(1L);
    }

    @Test
    void aRecordWithoutALinkHasNoPlace() {
        long person = id("INSERT INTO person (username, password) VALUES ('s-' || gen_random_uuid(), 'x') RETURNING person_id");
        long institution = id("INSERT INTO institution (creation_date, identifier, institution_name) "
                + "VALUES (now(), 's-' || gen_random_uuid(), 's') RETURNING institution_id");
        long container = id("INSERT INTO container (fk_created_by, fk_institution_id, validation_status, identifier) "
                + "VALUES (" + person + ", " + institution + ", 'INCOMPLETE', 'C-' || gen_random_uuid()) RETURNING container_id");
        em.flush();
        em.clear();

        assertThat(em.find(Container.class, container).getSpatialUnit()).isNull();
    }

    private void link(long sourceField, String kind, long source, long place, long institution) {
        long definition = id("SELECT relation_definition_id FROM relation_definition WHERE fk_source_field_id = " + sourceField);
        jdbc.update("INSERT INTO relation_link (fk_relation_definition_id, source_kind, source_id, target_kind, target_id, "
                + "uncertain, simple, fk_institution_id) VALUES (?, ?, ?, 'SPATIAL_UNIT', ?, false, true, ?)",
                definition, kind, source, place, institution);
    }

    private long id(String sql) {
        Long id = jdbc.queryForObject(sql, Long.class);
        return id == null ? 0 : id;
    }
}
