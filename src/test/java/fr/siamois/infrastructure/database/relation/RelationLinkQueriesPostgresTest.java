package fr.siamois.infrastructure.database.relation;

import fr.siamois.domain.models.relation.RelationEndKind;
import fr.siamois.domain.models.relation.RelationSide;
import fr.siamois.infrastructure.database.PostgresTestDatabase;
import fr.siamois.infrastructure.database.repositories.relation.RelationLinkQueries;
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
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The native queries of the configurable relations, on PostgreSQL: the cycle check along a definition's links, the
 * links in cycles, the pairs two definitions share, which projects read a rule set, and the project lock. Loading
 * the JPA context also checks every entity against the schema the changelog builds. Skipped without Docker.
 */
@Testcontainers(disabledWithoutDocker = true)
@DataJpaTest(properties = {
        "spring.autoconfigure.exclude=",
        "spring.liquibase.enabled=false",
        "spring.jpa.hibernate.ddl-auto=validate"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({RelationLinkQueries.class, fr.siamois.infrastructure.database.repositories.relation.RelationTreeQueries.class})
class RelationLinkQueriesPostgresTest {

    private static final RelationEndKind UE = RelationEndKind.RECORDING_UNIT;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> PostgresTestDatabase.get().getJdbcUrl());
        registry.add("spring.datasource.username", () -> PostgresTestDatabase.get().getUsername());
        registry.add("spring.datasource.password", () -> PostgresTestDatabase.get().getPassword());
    }

    /** Needed by the Envers revision listener, which records who made a change. */
    @MockBean
    private SessionSettingsBean sessionSettingsBean;
    @MockBean
    private ConversionService conversionService;

    @Autowired
    private RelationLinkQueries queries;
    @Autowired
    private fr.siamois.infrastructure.database.repositories.relation.RelationTreeQueries tree;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PlatformTransactionManager transactionManager;

    private long institution;
    private long otherInstitution;
    private long project;
    private long order;
    private long synchrony;
    private long person;

    @BeforeEach
    void createFixtures() {
        person = id("INSERT INTO person (username, password) VALUES ('q-' || gen_random_uuid(), 'x') RETURNING person_id");
        institution = id("INSERT INTO institution (creation_date, identifier, institution_name) "
                + "VALUES (now(), 'q-' || gen_random_uuid(), 'q') RETURNING institution_id");
        otherInstitution = id("INSERT INTO institution (creation_date, identifier, institution_name) "
                + "VALUES (now(), 'q-' || gen_random_uuid(), 'q') RETURNING institution_id");
        project = project(person, institution);
        order = definition();
        synchrony = definition();
    }

    @Test
    void reachesFollowsTheLinksOfTheDefinitionOnly() {
        link(order, 1, 2, false);
        link(order, 2, 3, false);
        link(synchrony, 3, 4, false);

        assertThat(queries.reaches(order, UE, 1, UE, 3, true)).isTrue();
        assertThat(queries.reaches(order, UE, 3, UE, 1, true)).isFalse();
        assertThat(queries.reaches(order, UE, 1, UE, 4, false)).isFalse();
    }

    @Test
    void reachedFromUpwardGivesTheAnswerOfReachesWalkingTheOtherWay() {
        link(order, 1, 2, false);
        link(order, 2, 3, true);
        link(synchrony, 3, 4, false);

        for (long from : new long[]{1, 2, 3, 4}) {
            for (long to : new long[]{1, 2, 3, 4}) {
                for (boolean certainOnly : new boolean[]{true, false}) {
                    // does `from` lead to `to` (down) == is `from` among the ancestors of `to` (up)
                    assertThat(queries.reachedFromUpward(order, UE, to, UE, from, certainOnly))
                            .as("%d -> %d certainOnly=%s", from, to, certainOnly)
                            .isEqualTo(queries.reaches(order, UE, from, UE, to, certainOnly));
                }
            }
        }
    }

    @Test
    void treeQueriesReadOneDefinitionBetweenUnitsOfTheKind() {
        // 1 -> 2, 1 -> 3, 2 -> 4, 3 -> 4 (a unit with two parents), and an unrelated link of another definition
        link(order, 1, 2, false);
        link(order, 1, 3, false);
        link(order, 2, 4, false);
        link(order, 3, 4, false);
        link(synchrony, 4, 5, false);

        assertThat(tree.parentEdges(List.of(order), UE, List.of(4L, 2L)))
                .extracting(r -> ((Number) r[0]).longValue() + ">" + ((Number) r[1]).longValue())
                .containsExactlyInAnyOrder("4>2", "4>3", "2>1");
        assertThat(tree.childEdges(List.of(order), UE, List.of(1L)))
                .extracting(r -> ((Number) r[1]).longValue()).containsExactlyInAnyOrder(2L, 3L);
        assertThat(tree.countParents(List.of(order), UE, List.of(4L, 1L)))
                .extracting(r -> ((Number) r[0]).longValue() + "=" + ((Number) r[1]).longValue()).containsExactly("4=2");
        assertThat(tree.countChildren(List.of(order), UE, List.of(1L, 4L)))
                .extracting(r -> ((Number) r[0]).longValue() + "=" + ((Number) r[1]).longValue()).containsExactly("1=2");
        assertThat(tree.countDescendants(List.of(order), UE, 1)).isEqualTo(3);
        assertThat(tree.countDescendantsAmong(List.of(order), UE, 1, List.of(2L, 4L, 99L))).isEqualTo(2);
        assertThat(tree.ancestorsWithDepth(List.of(order), UE, 4))
                .extracting(r -> ((Number) r[0]).longValue() + "@" + ((Number) r[1]).longValue())
                .containsExactly("2@1", "3@1", "1@2");
    }

    @Test
    void reachedFromUpwardFollowsSeveralDefinitionsAsOneHierarchy() {
        // 1 is the parent of 2 by "order", 2 the parent of 3 by "synchrony": 1 is an ancestor of 3 only across both
        link(order, 1, 2, false);
        link(synchrony, 2, 3, false);

        assertThat(queries.reachedFromUpward(order, UE, 3, UE, 1, false)).isFalse();
        assertThat(queries.reachedFromUpward(java.util.List.of(order, synchrony), UE, 3, UE, 1, false)).isTrue();
        assertThat(queries.reachedFromUpward(java.util.List.of(order, synchrony), UE, 1, UE, 3, false)).isFalse();
    }

    @Test
    void treeQueriesReadSeveralDefinitionsAndCountAPairOnce() {
        // 1 -> 2 in "order", 1 -> 2 again and 3 -> 2 in "synchrony" (the same pair on two definitions)
        link(order, 1, 2, false);
        link(synchrony, 1, 2, false);
        link(synchrony, 3, 2, false);
        List<Long> both = List.of(order, synchrony);

        assertThat(tree.parentEdges(both, UE, List.of(2L)))
                .extracting(r -> ((Number) r[1]).longValue()).containsExactlyInAnyOrder(1L, 3L);
        assertThat(tree.parentEdges(List.of(order), UE, List.of(2L)))
                .extracting(r -> ((Number) r[1]).longValue()).containsExactly(1L);
        assertThat(tree.countParents(both, UE, List.of(2L)))
                .extracting(r -> ((Number) r[1]).longValue()).containsExactly(2L);
        assertThat(tree.countDescendants(both, UE, 1)).isEqualTo(1);
    }

    @Test
    void pairsReadTheLinksOfOneDefinitionBetweenTwoKinds() {
        // the phase 10 contains the units 1 and 2, the phase 11 the unit 2; a link of another pair of kinds is left out
        jdbc.update("INSERT INTO relation_link (fk_relation_definition_id, source_kind, source_id, target_kind, target_id, "
                + "uncertain, simple, fk_institution_id) VALUES (?, 'PHASE', 10, 'RECORDING_UNIT', 1, false, true, ?), "
                + "(?, 'PHASE', 10, 'RECORDING_UNIT', 2, false, true, ?), (?, 'PHASE', 11, 'RECORDING_UNIT', 2, false, true, ?), "
                + "(?, 'PHASE', 10, 'SPECIMEN', 3, false, true, ?)", order, institution, order, institution, order, institution,
                order, institution);

        assertThat(tree.pairs(order, RelationEndKind.PHASE, UE, List.of(2L), true))
                .extracting(r -> ((Number) r[1]).longValue()).containsExactlyInAnyOrder(10L, 11L);
        assertThat(tree.pairs(order, RelationEndKind.PHASE, UE, List.of(10L), false))
                .extracting(r -> ((Number) r[1]).longValue()).containsExactlyInAnyOrder(1L, 2L);
        assertThat(tree.pairs(order, RelationEndKind.PHASE, UE, List.of(), true)).isEmpty();
        assertThat(tree.pairLinkIds(order, RelationEndKind.PHASE, UE, 2L, true)).hasSize(2);
        assertThat(tree.pairLinkIds(order, RelationEndKind.PHASE, UE, 10L, false)).hasSize(2);
    }

    @Test
    void theImportReplacesTheParentsOfAChildAndKeepsTheOthers() {
        tree.replaceParentsUnchecked(order, RelationEndKind.PHASE, UE, 1L, List.of(10L, 11L), institution, project);
        tree.replaceParentsUnchecked(order, RelationEndKind.PHASE, UE, 2L, List.of(10L), institution, project);
        // the unit 1 now only has the phase 12, whatever the same call said before
        tree.replaceParentsUnchecked(order, RelationEndKind.PHASE, UE, 1L, List.of(12L), institution, project);

        assertThat(tree.pairs(order, RelationEndKind.PHASE, UE, List.of(1L), true))
                .extracting(r -> ((Number) r[1]).longValue()).containsExactly(12L);
        assertThat(tree.pairs(order, RelationEndKind.PHASE, UE, List.of(2L), true))
                .extracting(r -> ((Number) r[1]).longValue()).containsExactly(10L);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM relation_link WHERE fk_action_unit_id = ?", Integer.class, project))
                .isEqualTo(2);
    }

    @Test
    void certainOnlyDoesNotFollowUncertainLinks() {
        link(order, 1, 2, true);
        link(order, 2, 3, false);

        assertThat(queries.reaches(order, UE, 1, UE, 3, true)).isFalse();
        assertThat(queries.reaches(order, UE, 1, UE, 3, false)).isTrue();
    }

    @Test
    void reachesEndsOnLinksThatAlreadyLoop() {
        link(order, 1, 2, false);
        link(order, 2, 1, false);

        assertThat(queries.reaches(order, UE, 1, UE, 9, false)).isFalse();
    }

    @Test
    void linksInCyclesAreOnlyThoseOnACycle() {
        long a = link(order, 1, 2, false);
        long b = link(order, 2, 3, false);
        long c = link(order, 3, 1, false);
        link(order, 3, 4, false);

        assertThat(queries.linksInCycles(order, List.of(project))).containsExactly(a, b, c);
    }

    @Test
    void linksSharingAPairWithAnotherDefinitionInEitherDirection() {
        long shared = link(order, 1, 2, false);
        link(order, 2, 3, false);
        link(synchrony, 2, 1, false);

        assertThat(queries.linksSharingAPairWith(order, synchrony, List.of(project))).containsExactly(shared);
        assertThat(queries.linkedEitherWay(List.of(synchrony), UE, 1, UE, 2)).isTrue();
        assertThat(queries.linkedEitherWay(List.of(synchrony), UE, 2, UE, 3)).isFalse();
    }

    @Test
    void countAtCountsOneSideOrBoth() {
        link(order, 1, 2, false);
        link(order, 3, 1, false);

        assertThat(queries.countAt(order, RelationSide.SOURCE, false, UE, 1)).isEqualTo(1);
        assertThat(queries.countAt(order, RelationSide.TARGET, false, UE, 1)).isEqualTo(1);
        assertThat(queries.countAt(order, RelationSide.SOURCE, true, UE, 1)).isEqualTo(2);
    }

    @Test
    void theProjectsReadingARuleSet() {
        long withOwnRules = project(person, institution);
        long ofOtherInstitution = project(person, otherInstitution);
        link(order, 1, 2, false);
        linkIn(withOwnRules, order, 1, 2);
        linkIn(ofOtherInstitution, order, 1, 2);
        jdbc.update("INSERT INTO relation_rule (fk_relation_definition_id, fk_institution_id, fk_action_unit_id) "
                + "VALUES (?, ?, ?)", order, institution, withOwnRules);
        jdbc.update("INSERT INTO relation_rule (fk_relation_definition_id, fk_institution_id) VALUES (?, ?)",
                order, otherInstitution);

        assertThat(queries.projectsReading(order, null, null)).containsExactly(project);
        assertThat(queries.projectsReading(order, institution, null)).containsExactly(project);
        assertThat(queries.projectsReading(order, otherInstitution, null)).containsExactly(ofOtherInstitution);
        assertThat(queries.projectsReading(order, institution, withOwnRules)).containsExactly(withOwnRules);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void theProjectLockSerializesTwoTransactions() throws Exception {
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);
        long lockedProject = 424242L;
        CountDownLatch locked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);

        CompletableFuture<Void> first = CompletableFuture.runAsync(() -> transaction.executeWithoutResult(s -> {
            queries.lockProject(lockedProject);
            locked.countDown();
            await(release);
        }));
        assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue();
        CompletableFuture<Void> second = CompletableFuture.runAsync(() -> transaction.executeWithoutResult(s ->
                queries.lockProject(lockedProject)));

        // still waiting on the first transaction's lock after a while
        assertThatThrownBy(() -> second.get(300, TimeUnit.MILLISECONDS)).isInstanceOf(TimeoutException.class);
        release.countDown();
        first.get(10, TimeUnit.SECONDS);
        second.get(10, TimeUnit.SECONDS);
    }

    private long link(long definition, long sourceId, long targetId, boolean uncertain) {
        return id("INSERT INTO relation_link (fk_relation_definition_id, fk_action_unit_id, source_kind, source_id, "
                + "target_kind, target_id, uncertain, simple, fk_institution_id) VALUES (" + definition + ", " + project
                + ", 'RECORDING_UNIT', " + sourceId + ", 'RECORDING_UNIT', " + targetId + ", " + uncertain
                + ", false, (SELECT fk_institution_id FROM action_unit WHERE action_unit_id = " + project
                + ")) RETURNING relation_link_id");
    }

    private void linkIn(long inProject, long definition, long sourceId, long targetId) {
        jdbc.update("INSERT INTO relation_link (fk_relation_definition_id, fk_action_unit_id, source_kind, source_id, "
                + "target_kind, target_id, simple, fk_institution_id) VALUES (?, ?, 'RECORDING_UNIT', ?, "
                + "'RECORDING_UNIT', ?, false, (SELECT fk_institution_id FROM action_unit WHERE action_unit_id = ?))",
                definition, inProject, sourceId, targetId, inProject);
    }

    private long project(long person, long ofInstitution) {
        return id("INSERT INTO action_unit (fk_created_by, fk_institution_id, validation_status, full_identifier, "
                + "identifier, name) VALUES (" + person + ", " + ofInstitution
                + ", 'INCOMPLETE', 'Q-' || gen_random_uuid(), 'Q-' || gen_random_uuid(), 'q') RETURNING action_unit_id");
    }

    private long definition() {
        long source = id("INSERT INTO custom_field (custom_field_id, answer_type, label) "
                + "VALUES (nextval('custom_field_id_seq'), 'RELATION', 's') RETURNING custom_field_id");
        long target = id("INSERT INTO custom_field (custom_field_id, answer_type, label) "
                + "VALUES (nextval('custom_field_id_seq'), 'RELATION', 't') RETURNING custom_field_id");
        return id("INSERT INTO relation_definition (fk_source_field_id, fk_target_field_id, kind) VALUES ("
                + source + ", " + target + ", 'COMPLEX') RETURNING relation_definition_id");
    }

    private long id(String sql) {
        Long id = jdbc.queryForObject(sql, Long.class);
        assertThat(id).isNotNull();
        return id;
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await(10, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
