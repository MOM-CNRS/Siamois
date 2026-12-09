package fr.siamois.domain.models.auth;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/** A person and the lazy reference Hibernate may hand out for it are one person. */
class PersonEqualsTest {

    private static Person person() {
        Person person = new Person();
        person.setId(21L);
        person.setName("Séverine");
        person.setLastname("Fissette");
        person.setUsername("severine.fissette");
        person.setEmail("severine.fissette@example.org");
        return person;
    }

    /** What a Hibernate proxy is: a subclass with no field of its own, whose getters read the real person. */
    private static final class LazyReference extends Person {
        private final transient Person target;

        LazyReference(Person target) {
            this.target = target;
        }

        @Override
        public Long getId() {
            return target.getId();
        }

        @Override
        public String getName() {
            return target.getName();
        }

        @Override
        public String getLastname() {
            return target.getLastname();
        }

        @Override
        public String getUsername() {
            return target.getUsername();
        }

        @Override
        public String getEmail() {
            return target.getEmail();
        }

        @Override
        public boolean equals(Object o) {
            return target.equals(o);
        }

        @Override
        public int hashCode() {
            return target.hashCode();
        }
    }

    @Test
    void aPersonEqualsTheLazyReferenceToIt() {
        Person real = person();

        assertThat(real).isEqualTo(new LazyReference(real));
        assertThat(new LazyReference(real)).isEqualTo(real);
    }

    @Test
    void aSetKeepsOnlyOneOfAPersonAndItsLazyReference() {
        Person real = person();
        Set<Person> authors = new HashSet<>();

        authors.add(new LazyReference(real));
        authors.add(real);

        assertThat(authors).hasSize(1);
    }

    @Test
    void personsWithDifferentFieldsAreDifferent() {
        Person other = person();
        other.setUsername("someone.else");

        assertThat(person()).isNotEqualTo(other).isNotEqualTo(new LazyReference(other));
    }
}
