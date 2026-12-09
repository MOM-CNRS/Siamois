package fr.siamois.utils;

import fr.siamois.domain.models.auth.Person;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

class PersonLinkDiagnosticsTest {

    private final Logger log = mock(Logger.class);

    private static Person person(Long id, String username) {
        Person person = new Person();
        person.setId(id);
        person.setName("Séverine");
        person.setLastname("Fissette");
        person.setUsername(username);
        return person;
    }

    @Test
    void theSamePersonTwiceUnderTwoInstancesIsWarnedAbout() {
        // equals reads the username: the two look different to a Set, whatever their id
        Set<Person> authors = new HashSet<>(List.of(person(21L, "severine.fissette"), person(21L, "Severine.Fissette")));

        PersonLinkDiagnostics.warnOnSamePersonTwice(log, "document X", "authors", authors);

        verify(log).warn(anyString(), eq("document X"), eq("authors"), eq(2), eq(21L), anyString());
    }

    @Test
    void differentPersonsOrASinglePersonAreNotWarnedAbout() {
        PersonLinkDiagnostics.warnOnSamePersonTwice(log, "document X", "authors",
                List.of(person(21L, "a"), person(44L, "b")));
        PersonLinkDiagnostics.warnOnSamePersonTwice(log, "document X", "authors", List.of(person(21L, "a")));
        PersonLinkDiagnostics.warnOnSamePersonTwice(log, "document X", "authors", null);

        verifyNoInteractions(log);
    }

    @Test
    void personsWithoutIdAreIgnored() {
        PersonLinkDiagnostics.warnOnSamePersonTwice(log, "document X", "authors",
                List.of(person(null, "a"), person(null, "b")));

        verify(log, never()).warn(anyString(), anyString(), anyString(), anyInt(), anyLong(), anyString());
    }

    @Test
    void theIdsAreListedInOrder() {
        assertThat(PersonLinkDiagnostics.ids(List.of(person(21L, "a"), person(44L, "b")))).isEqualTo("[21,44]");
        assertThat(PersonLinkDiagnostics.ids(null)).isEqualTo("[]");
    }
}
