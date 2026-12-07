package fr.siamois.infrastructure.database.initializer.seeder;

import fr.siamois.domain.models.auth.Person;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ImportActorTest {

    @Test
    void duringAnImport_theImporterIsTheCreator() {
        Person importer = new Person();
        Person author = new Person();

        ImportActor.run(importer, () -> assertThat(ImportActor.creatorOr(() -> author)).isSameAs(importer));

        assertThat(ImportActor.creatorOr(() -> author)).isSameAs(author);
    }
}
