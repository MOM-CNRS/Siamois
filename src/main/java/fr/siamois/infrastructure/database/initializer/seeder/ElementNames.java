package fr.siamois.infrastructure.database.initializer.seeder;

import java.util.*;
import java.util.regex.Pattern;

/** The records of a project by identifier, to find those a file names. Reading only: no name is rewritten. */
final class ElementNames {

    /** The operation code an inventory code starts with ({@code 0612659_US_1000}). */
    private static final Pattern OPERATION_PREFIX = Pattern.compile("^\\d+_");

    private final Map<String, Set<Long>> byIdentifier = new HashMap<>();

    /** @param rows {@code [identifier, id]} */
    ElementNames(List<Object[]> rows) {
        for (Object[] row : rows) {
            byIdentifier.computeIfAbsent((String) row[0], k -> new LinkedHashSet<>()).add((Long) row[1]);
        }
    }

    /** By the name as written, else without the operation code in front of it. */
    Set<Long> find(String name) {
        Set<Long> found = byIdentifier.get(name);
        if (found == null) {
            found = byIdentifier.get(OPERATION_PREFIX.matcher(name).replaceFirst(""));
        }
        return found == null ? Set.of() : found;
    }
}
