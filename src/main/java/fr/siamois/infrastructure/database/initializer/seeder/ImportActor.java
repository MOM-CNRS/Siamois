package fr.siamois.infrastructure.database.initializer.seeder;

import fr.siamois.domain.models.auth.Person;

import java.util.function.Supplier;

/**
 * The person running the import on this thread: whoever creates the rows, their {@code createdBy}. This is not the
 * author a record states. Outside an import (the datasets seeded at startup) there is none.
 */
final class ImportActor {

    private static final ThreadLocal<Person> CURRENT = new ThreadLocal<>();

    private ImportActor() {
    }

    static void run(Person actor, Runnable action) {
        CURRENT.set(actor);
        try {
            action.run();
        } finally {
            CURRENT.remove();
        }
    }

    static Person creatorOr(Supplier<Person> fallback) {
        Person actor = CURRENT.get();
        return actor != null ? actor : fallback.get();
    }
}
