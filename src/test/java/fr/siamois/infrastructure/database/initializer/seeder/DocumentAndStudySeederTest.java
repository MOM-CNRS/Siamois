package fr.siamois.infrastructure.database.initializer.seeder;

import fr.siamois.domain.models.actionunit.ActionUnit;
import fr.siamois.domain.models.auth.Person;
import fr.siamois.domain.models.container.Container;
import fr.siamois.domain.models.document.Document;
import fr.siamois.domain.models.institution.Institution;
import fr.siamois.domain.models.misc.ImportProgress;
import fr.siamois.domain.models.misc.SeedCounts;
import fr.siamois.domain.models.recordingunit.RecordingUnit;
import fr.siamois.domain.models.study.Study;
import fr.siamois.domain.models.vocabulary.Concept;
import fr.siamois.domain.services.StudyLinks;
import fr.siamois.infrastructure.database.repositories.ContainerRepository;
import fr.siamois.infrastructure.database.repositories.DocumentRepository;
import fr.siamois.infrastructure.database.repositories.StudyRepository;
import fr.siamois.infrastructure.database.repositories.actionunit.ActionUnitRepository;
import fr.siamois.infrastructure.database.repositories.vocabulary.ConceptRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class DocumentAndStudySeederTest {

    @Mock DocumentRepository documentRepository;
    @Mock StudyRepository studyRepository;
    @Mock ActionUnitRepository actionUnitRepository;
    @Mock ContainerRepository containerRepository;
    @Mock ConceptRepository conceptRepository;
    @Mock ConceptSeeder conceptSeeder;
    @Mock PersonSeeder personSeeder;
    @Mock StudyLinks studyLinks;
    @Mock EntityManager entityManager;
    @Mock ImportProgress progress;

    private final ConceptSeeder.ConceptKey key = new ConceptSeeder.ConceptKey("th1", "12");
    private final Concept concept = new Concept();
    private final Person person = new Person();
    private DocumentSeeder documents;
    private StudySeeder studies;

    @BeforeEach
    void setUp() {
        ActionUnit project = new ActionUnit();
        project.setId(1L);
        Institution institution = new Institution();
        institution.setId(2L);
        project.setCreatedByInstitution(institution);
        when(actionUnitRepository.findById(1L)).thenReturn(Optional.of(project));
        when(personSeeder.findOrCreateByName(anyString(), anyString(), any())).thenReturn(person);
        when(conceptRepository.findAllByExternalVocabularyIdIgnoreCaseAndExternalIdIgnoreCaseIn(eq("th1"), any()))
                .thenReturn(List.of(concept));
        when(documentRepository.findRecordingUnitIdentifiers(1L)).thenReturn(List.<Object[]>of(new Object[]{"US_1", 5L}));
        when(documentRepository.findSpecimenIdentifiers(1L)).thenReturn(List.of());
        when(documentRepository.findPhaseIdentifiers(1L)).thenReturn(List.of());
        Container container = new Container();
        container.setId(9L);
        container.setIdentifier("C1");
        when(containerRepository.findAllByActionUnitId(1L)).thenReturn(List.of(container));
        when(entityManager.getReference(Container.class, 9L)).thenReturn(container);
        RecordingUnit unit = mock(RecordingUnit.class);
        when(entityManager.getReference(RecordingUnit.class, 5L)).thenReturn(unit);
        documents = new DocumentSeeder(documentRepository, actionUnitRepository, containerRepository,
                conceptRepository, conceptSeeder, personSeeder);
        ReflectionTestUtils.setField(documents, "entityManager", entityManager);
        studies = new StudySeeder(studyRepository, documentRepository, actionUnitRepository, conceptRepository,
                conceptSeeder, personSeeder, studyLinks);
    }

    private DocumentSeeder.DocumentSpecs document(String identifier, ConceptSeeder.ConceptKey type) {
        var known = new DocumentSeeder.PersonName("Ada", "Lovelace", "Ada Lovelace");
        var unknown = new DocumentSeeder.PersonName(null, null, "SDA");
        return new DocumentSeeder.DocumentSpecs(identifier, "Titre", type, null, "Description", Set.of(key), "A4",
                List.of(known), List.of(unknown), "Éditeur", OffsetDateTime.now(), 2,
                List.of("0612659_US_1", "US_404"), List.of("C1", "C404"), "Commentaire", 2);
    }

    @Test
    void documents_areCreatedOnceThenUpdated_andUnknownNamesGoToTheComments() {
        Document existing = new Document();
        existing.setIdentifier("D2");
        when(documentRepository.findAllByActionUnitId(1L)).thenReturn(List.of(existing));
        SeedCounts counts = new SeedCounts();

        documents.seed(List.of(document("D1", key), document("D1", key), document("D2", null)), 1L, progress, counts);

        ArgumentCaptor<Document> saved = ArgumentCaptor.forClass(Document.class);
        verify(documentRepository).save(saved.capture());
        Document created = saved.getValue();
        assertThat(created.getType()).isSameAs(concept);
        assertThat(created.getAuthors()).containsExactly(person);
        assertThat(created.getRecordingUnits()).hasSize(1);
        assertThat(created.getContainers()).hasSize(1);
        assertThat(created.getComments()).isEqualTo("Commentaire\nNon trouvé à l'import : SDA, US_404");
        assertThat(existing.getTitle()).isEqualTo("Titre");
    }

    @Test
    void documents_nothingToDo_andAFailingLineIsNamed() {
        documents.seed(List.of(), 1L, progress, new SeedCounts());
        when(conceptRepository.findAllByExternalVocabularyIdIgnoreCaseAndExternalIdIgnoreCaseIn(eq("th1"), any()))
                .thenReturn(List.of());
        List<DocumentSeeder.DocumentSpecs> specs = List.of(document("D1", key));
        SeedCounts counts = new SeedCounts();

        assertThatThrownBy(() -> documents.seed(specs, 1L, progress, counts))
                .hasMessageContaining("[Document ligne 2] 'D1'");
        assertThat(DocumentSeeder.truncated("abcd", 2)).isEqualTo("ab");
    }

    private StudySeeder.StudySpecs study(String identifier, DocumentSeeder.PersonName manager) {
        return new StudySeeder.StudySpecs(identifier, key, OffsetDateTime.now(), "R1", OffsetDateTime.now(),
                OffsetDateTime.now(), "Labo", manager, "T1", List.of("US_1", "US_404"), null, 3);
    }

    @Test
    void studies_areCreatedThenUpdated_withTheirUnits() {
        Study existing = new Study();
        existing.setIdentifier("S2");
        when(studyRepository.findAllByActionUnitId(1L)).thenReturn(List.of(existing));
        when(studyRepository.save(any())).thenAnswer(call -> {
            Study saved = call.getArgument(0);
            saved.setId(7L);
            return saved;
        });
        var units = mock(fr.siamois.domain.services.relation.RelationBetween.class);
        when(studyLinks.recordingUnits()).thenReturn(units);
        var finds = mock(fr.siamois.domain.services.relation.RelationBetween.class);
        when(studyLinks.specimens()).thenReturn(finds);
        var named = new DocumentSeeder.PersonName("Ada", "Lovelace", "Ada Lovelace");
        var unnamed = new DocumentSeeder.PersonName(null, null, "SDA");

        studies.seed(List.of(study("S1", named), study("S2", unnamed), study("S2", null)), 1L, progress, new SeedCounts());

        assertThat(existing.getTreatmentComments()).isEqualTo("Non trouvé à l'import : SDA, US_404");
        verify(units, times(2)).setChildrenUnchecked(7L, Set.of(5L), 2L, 1L);
    }

    @Test
    void studies_nothingToDo_andAFailingLineIsNamed() {
        studies.seed(List.of(), 1L, progress, new SeedCounts());
        when(studyRepository.save(any())).thenThrow(new IllegalStateException("refus"));
        List<StudySeeder.StudySpecs> specs = List.of(study("S1", null));
        SeedCounts counts = new SeedCounts();

        assertThatThrownBy(() -> studies.seed(specs, 1L, progress, counts)).hasMessageContaining("[Étude ligne 3] 'S1'");
    }

    @Test
    void containers_areCreatedOrRetyped_includingThoseOnlyNamed() {
        ContainerSeeder seeder = new ContainerSeeder(containerRepository, actionUnitRepository, conceptRepository,
                conceptSeeder, personSeeder);
        SeedCounts counts = new SeedCounts();

        seeder.seed(List.of(), Set.of(), 1L, counts);
        seeder.seed(List.of(new ContainerSeeder.ContainerSpecs("C1", key, 2), new ContainerSeeder.ContainerSpecs("C2", null, 3),
                new ContainerSeeder.ContainerSpecs("C2", null, 4)), Set.of("C3", "C1"), 1L, counts);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Iterable<Container>> saved = ArgumentCaptor.forClass(Iterable.class);
        verify(containerRepository).saveAll(saved.capture());
        assertThat(saved.getValue()).extracting(Container::getIdentifier).containsExactly("C1", "C2", "C3");
        assertThat(saved.getValue().iterator().next().getType()).isSameAs(concept);

        when(conceptRepository.findAllByExternalVocabularyIdIgnoreCaseAndExternalIdIgnoreCaseIn(eq("th1"), any()))
                .thenReturn(List.of());
        List<ContainerSeeder.ContainerSpecs> unknownType = List.of(new ContainerSeeder.ContainerSpecs("C9", key, 5));
        assertThatThrownBy(() -> seeder.seed(unknownType, Set.of(), 1L, counts)).hasMessageContaining("[Contenant ligne 5]");
    }
}
