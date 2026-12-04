package fr.siamois.infrastructure.database.repositories;

import fr.siamois.domain.models.document.Document;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;

/** The documents of a place, a unit or a find: read as ids by a native query, then loaded as entities. */
class DocumentRepositoryDefaultsTest {

    private final DocumentRepository repository = mock(DocumentRepository.class, CALLS_REAL_METHODS);
    private final Document document = new Document();

    @Test
    void theDocumentsAreLoadedFromTheirIdentifiers() {
        doReturn(List.of(1L)).when(repository).findDocumentIdsBySpatialUnit(10L);
        doReturn(List.of(2L)).when(repository).findDocumentIdsByRecordingUnit(11L);
        doReturn(List.of(3L)).when(repository).findDocumentIdsBySpecimen(12L);
        doReturn(List.of(document)).when(repository).findAllById(List.of(1L));
        doReturn(List.of(document)).when(repository).findAllById(List.of(2L));
        doReturn(List.of(document)).when(repository).findAllById(List.of(3L));

        assertThat(repository.findDocumentsBySpatialUnit(10L)).containsExactly(document);
        assertThat(repository.findDocumentsByRecordingUnit(11L)).containsExactly(document);
        assertThat(repository.findDocumentsBySpecimen(12L)).containsExactly(document);
    }
}
