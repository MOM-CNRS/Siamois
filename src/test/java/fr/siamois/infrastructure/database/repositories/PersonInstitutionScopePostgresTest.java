package fr.siamois.infrastructure.database.repositories;

import fr.siamois.domain.models.auth.Person;
import fr.siamois.infrastructure.database.PostgresTestDatabase;
import fr.siamois.infrastructure.database.repositories.person.PersonRepository;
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

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * What an import may find of a person: only those who hold a profile of its organization, even when the same
 * name or address exists in another one. Skipped without Docker.
 */
@Testcontainers(disabledWithoutDocker = true)
@DataJpaTest(properties = {
        "spring.autoconfigure.exclude=",
        "spring.liquibase.enabled=false",
        "spring.jpa.hibernate.ddl-auto=validate"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class PersonInstitutionScopePostgresTest {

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
    private PersonRepository personRepository;

    private long institution(String identifier) {
        return jdbc.queryForObject("insert into institution (institution_name, identifier, creation_date) "
                + "values (?, ?, now()) returning institution_id", Long.class, identifier, identifier);
    }

    private long person(String username, String name, String lastname, String email) {
        return jdbc.queryForObject("insert into person (username, name, lastname, mail, password) "
                + "values (?, ?, ?, ?, 'x') returning person_id", Long.class, username, name, lastname, email);
    }

    private void memberOf(long person, long institution) {
        long profile = jdbc.queryForObject("select coalesce(max(profile_id), 0) + 1 from profile", Long.class);
        jdbc.update("insert into profile (profile_id, code, scope, fk_institution_id) values (?, 'ORGANIZATION_MEMBER', 1, ?)",
                profile, institution);
        jdbc.update("insert into person_profile_assignment (fk_profile_id, fk_person_id) values (?, ?)", profile, person);
    }

    @Test
    void aNameIsOnlyFoundAmongTheMembersOfTheInstitution() {
        long a = institution("scope-a");
        long b = institution("scope-b");
        long inA = person("scope.severine.a", "Séverine", "Fissette", null);
        long inB = person("scope.severine.b", "Séverine", "Fissette", null);
        memberOf(inA, a);
        memberOf(inB, b);

        assertThat(ids(personRepository.findAllByNameInInstitution("Séverine", "Fissette", a))).containsExactly(inA);
        assertThat(ids(personRepository.findAllByNameInInstitution("Séverine", "Fissette", b))).containsExactly(inB);
    }

    @Test
    void aPersonOfAnotherInstitutionIsNotFoundAtAll() {
        long mine = institution("scope-mine");
        long other = institution("scope-other");
        long stranger = person("scope.stranger", "Alice", "Stranger", null);
        memberOf(stranger, other);

        assertThat(personRepository.findAllByNameInInstitution("Alice", "Stranger", mine)).isEmpty();
    }

    @Test
    void theNameMatchIgnoresCaseAccentsAndSpaces() {
        long a = institution("scope-fold");
        long p = person("scope.fold", "Séverine", "Fissette", null);
        memberOf(p, a);

        assertThat(ids(personRepository.findAllByNameInInstitution(" severine ", "FISSETTE", a))).containsExactly(p);
    }

    @Test
    void homonymsOfTheInstitutionComeOldestFirst() {
        long a = institution("scope-twins");
        long first = person("scope.twin.1", "Jean", "Martin", null);
        long second = person("scope.twin.2", "Jean", "Martin", null);
        memberOf(second, a);
        memberOf(first, a);

        assertThat(ids(personRepository.findAllByNameInInstitution("Jean", "Martin", a))).containsExactly(first, second);
    }

    @Test
    void anAddressIsOnlyFoundAmongTheMembersOfTheInstitution() {
        long a = institution("scope-mail-a");
        long b = institution("scope-mail-b");
        long p = person("scope.mail", "Marie", "Curie", "marie.curie@scope.test");
        memberOf(p, a);

        assertThat(personRepository.findByEmailInInstitution("MARIE.CURIE@scope.test", a)).map(Person::getId).contains(p);
        assertThat(personRepository.findByEmailInInstitution("marie.curie@scope.test", b)).isEmpty();
    }

    private static List<Long> ids(List<Person> persons) {
        return persons.stream().map(Person::getId).toList();
    }
}
