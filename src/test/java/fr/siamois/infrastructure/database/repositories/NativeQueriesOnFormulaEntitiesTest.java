package fr.siamois.infrastructure.database.repositories;

import fr.siamois.domain.models.recordingunit.RecordingUnit;
import fr.siamois.domain.models.specimen.Specimen;
import org.hibernate.annotations.Formula;
import org.hibernate.annotations.JoinFormula;
import org.junit.jupiter.api.Test;
import org.springframework.core.ResolvableType;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.core.type.classreading.CachingMetadataReaderFactory;
import org.springframework.core.type.classreading.MetadataReaderFactory;
import org.springframework.data.jpa.repository.Query;

import java.io.IOException;
import java.lang.reflect.AnnotatedElement;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Some entities read a value through a Hibernate formula (the place of a unit, of a project...). A native query that
 * returns such an entity does not select that value, and fails at runtime with "Unable to find column position by
 * name". Write the query in JPQL, or return identifiers and load the entities; if it has to stay native, select the
 * formula under its Hibernate name, as {@link Specimen#STORAGE_PLACE_COLUMN} does.
 * <p>
 * Only {@code @Query} methods are checked, not {@code EntityManager.createNativeQuery(sql, Entity.class)}.
 */
class NativeQueriesOnFormulaEntitiesTest {

    /** The alias Hibernate expects for a formula carries this marker. */
    private static final String FORMULA_ALIAS = "$PlaceHolder$";

    @Test
    void nativeQueriesReturningAnEntityWithAFormulaSelectIt() throws Exception {
        List<String> offenders = new ArrayList<>();
        for (Class<?> repository : repositories()) {
            if (repository == Samples.class) {
                continue;
            }
            offenders.addAll(offendersOf(repository));
        }

        assertThat(offenders).isEmpty();
    }

    @Test
    void theGuardSeesAForgottenFormulaAndAcceptsASelectedOne() {
        assertThat(offendersOf(Samples.class))
                .containsExactlyInAnyOrder("Samples.forgotten", "Samples.forgottenInAList");
    }

    private interface Samples {
        @Query(value = "SELECT * FROM recording_unit", nativeQuery = true)
        RecordingUnit forgotten();

        @Query(value = "SELECT * FROM specimen", nativeQuery = true)
        List<Specimen> forgottenInAList();

        @Query(value = "SELECT s.*, " + Specimen.STORAGE_PLACE_COLUMN + " FROM specimen s", nativeQuery = true)
        List<Specimen> selected();

        @Query(value = "SELECT recording_unit_id FROM recording_unit", nativeQuery = true)
        List<Long> identifiers();

        @Query("SELECT ru FROM RecordingUnit ru")
        List<RecordingUnit> jpql();
    }

    private static List<String> offendersOf(Class<?> repository) {
        List<String> offenders = new ArrayList<>();
        for (Method method : repository.getDeclaredMethods()) {
            Query query = method.getAnnotation(Query.class);
            if (query != null && query.nativeQuery() && hasFormula(returnedClass(method))
                    && !query.value().contains(FORMULA_ALIAS)) {
                offenders.add(repository.getSimpleName() + "." + method.getName());
            }
        }
        return offenders;
    }

    /** The element of a Page, List, Optional..., else the return type itself. */
    private static Class<?> returnedClass(Method method) {
        ResolvableType type = ResolvableType.forMethodReturnType(method);
        while (type.hasGenerics()) {
            type = type.getGeneric(0);
        }
        return type.resolve(Object.class);
    }

    private static boolean hasFormula(Class<?> type) {
        for (Class<?> current = type; current != null && current != Object.class; current = current.getSuperclass()) {
            boolean found = Stream.<AnnotatedElement>concat(
                            Stream.of(current.getDeclaredFields()), Stream.of(current.getDeclaredMethods()))
                    .anyMatch(e -> e.isAnnotationPresent(Formula.class) || e.isAnnotationPresent(JoinFormula.class));
            if (found) {
                return true;
            }
        }
        return false;
    }

    private static List<Class<?>> repositories() throws IOException, ClassNotFoundException {
        MetadataReaderFactory readers = new CachingMetadataReaderFactory();
        List<Class<?>> classes = new ArrayList<>();
        for (Resource resource : new PathMatchingResourcePatternResolver()
                .getResources("classpath*:fr/siamois/infrastructure/database/repositories/**/*.class")) {
            classes.add(Class.forName(readers.getMetadataReader(resource).getClassMetadata().getClassName()));
        }
        assertThat(classes).as("the repositories were found").hasSizeGreaterThan(20);
        return classes;
    }
}
