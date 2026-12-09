package fr.siamois.utils;

import fr.siamois.domain.models.auth.Person;
import org.hibernate.proxy.HibernateProxy;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * Traces to read when a person is linked twice to the same record (a duplicate row in a link table such as
 * {@code document_author}): a collection of persons holds several instances of one person, which
 * {@link Person#equals} takes for different ones, and the database then refuses the second insert.
 * <p>
 * Nothing is logged unless such a duplicate exists, apart from {@link #ids}, a compact list for debug lines.
 */
public final class PersonLinkDiagnostics {

    private PersonLinkDiagnostics() {
        throw new UnsupportedOperationException();
    }

    /**
     * Warns when the collection holds the same person (same id) more than once, saying for each instance what
     * tells it apart: its Java class (a Hibernate proxy or not), its identity and the fields of
     * {@link Person#equals} — and so what made the two look different.
     *
     * @param log        where to warn
     * @param owner      what the collection belongs to, e.g. {@code document 033280850379_0004210117}
     * @param collection the collection's role, e.g. {@code authors}
     * @param persons    the persons linked
     */
    public static void warnOnSamePersonTwice(Logger log, String owner, String collection, Collection<Person> persons) {
        if (persons == null || persons.size() < 2) {
            return;
        }
        Map<Long, List<Person>> byId = new LinkedHashMap<>();
        for (Person person : persons) {
            if (person != null && person.getId() != null) {
                byId.computeIfAbsent(person.getId(), id -> new ArrayList<>()).add(person);
            }
        }
        byId.forEach((id, instances) -> {
            if (instances.size() > 1) {
                log.warn("[diag doublon] {} : « {} » porte {} instances de la personne {} : {}",
                        owner, collection, instances.size(), id,
                        instances.stream().map(PersonLinkDiagnostics::describe).collect(Collectors.joining(" | ")));
            }
        });
    }

    /**
     * The ids of the persons, for a debug line.
     *
     * @param persons the persons linked
     * @return the ids, in the collection's order, or {@code []}
     */
    public static String ids(Collection<Person> persons) {
        if (persons == null) {
            return "[]";
        }
        return persons.stream().map(p -> p == null ? "null" : String.valueOf(p.getId()))
                .collect(Collectors.joining(",", "[", "]"));
    }

    private static String describe(Person person) {
        return String.format("%s@%x%s{hash=%d, name=%s, lastname=%s, username=%s, email=%s}",
                person.getClass().getSimpleName(), System.identityHashCode(person),
                person instanceof HibernateProxy ? " (proxy)" : "",
                person.hashCode(), person.getName(), person.getLastname(), person.getUsername(),
                Objects.toString(person.getEmail(), null));
    }
}
