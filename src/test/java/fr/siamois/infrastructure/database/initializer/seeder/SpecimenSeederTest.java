package fr.siamois.infrastructure.database.initializer.seeder;

import fr.siamois.domain.models.actionunit.ActionUnit;
import fr.siamois.domain.models.institution.Institution;
import fr.siamois.domain.models.misc.ImportProgress;
import fr.siamois.domain.models.misc.SeedCounts;
import fr.siamois.domain.models.recordingunit.RecordingUnit;
import fr.siamois.domain.models.vocabulary.Concept;
import fr.siamois.infrastructure.database.repositories.institution.InstitutionRepository;
import fr.siamois.infrastructure.database.repositories.specimen.SpecimenRepository;
import fr.siamois.infrastructure.database.repositories.vocabulary.ConceptRepository;
import fr.siamois.infrastructure.dataimport.ImportSchema;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.AssertionsForClassTypes.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class SpecimenSeederTest {

    @Mock
    InstitutionRepository institutionRepository;
    @Mock
    ConceptRepository conceptRepository;
    @Mock
    SpecimenRepository specimenRepository;
    @Mock
    PersonSeeder personSeeder;
    @Mock
    RecordingUnitSeeder recordingUnitSeeder;
    @Mock
    ConceptSeeder conceptSeeder;
    @Mock
    EntityManager entityManager;
    @Mock
    fr.siamois.domain.services.SpecimenOriginLinks originLinks;

    @InjectMocks
    SpecimenSeeder seeder;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(seeder, "entityManager", entityManager);
    }

    private static final String VOCABULARY_ID = "th240";

    List<SpecimenSeeder.SpecimenSpecs> toInsert = List.of(
            new SpecimenSeeder.SpecimenSpecs(
                    "chartres-C309_01-1100-1",
                    1,
                    null,
                    new ConceptSeeder.ConceptKey(VOCABULARY_ID, "4286252"),
                    null,
                    "author@siamois.fr",
                    "chartres",
                    List.of("author@siamois.fr"),
                    List.of("author@siamois.fr"),
                    OffsetDateTime.of(2012, 6, 22, 0, 0, 0, 0, ZoneOffset.UTC),
                    new RecordingUnitSeeder.RecordingUnitKey("chartres-C309_01-1100", ""),
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null
            )
    );

    private void stubTypeFound() {
        Concept c = new Concept();
        c.setExternalId("4286252");
        when(conceptRepository.findAllByExternalVocabularyIdIgnoreCaseAndExternalIdIgnoreCaseIn(eq(VOCABULARY_ID), anyCollection()))
                .thenReturn(List.of(c));
    }

    private void stubInstitutionFound() {
        Institution inst = new Institution();
        inst.setIdentifier("chartres");
        when(institutionRepository.findAllByIdentifierIn(anyCollection())).thenReturn(List.of(inst));
    }

    private RecordingUnit stubRecordingUnitFound() {
        ActionUnit au = new ActionUnit();
        au.setFullIdentifier("action-full-id");
        RecordingUnit ru = new RecordingUnit();
        ru.setFullIdentifier("chartres-C309_01-1100");
        ru.setActionUnit(au);
        when(recordingUnitSeeder.bulkGetRecordingUnitsFromKeys(anyCollection(), eq(1L)))
                .thenReturn(Map.of(new RecordingUnitSeeder.RecordingUnitKey("chartres-C309_01-1100", ""), ru));
        return ru;
    }

    @Test
    void seed_CategoryDoesNotExist() {
        // conceptRepository left unstubbed -> empty -> category not found
        stubInstitutionFound();
        when(conceptSeeder.describeMissingConcept(any(), any())).thenReturn("Concept non chargé dans Siamois (test)");
        IllegalStateException ex = assertThrows(IllegalStateException.class, () -> seeder.seed(toInsert, 1L));

        assertThat(ex.getMessage()).contains("Concept non chargé dans Siamois");
    }

    @Test
    void seed_MaterialDoesNotExist() {
        stubTypeFound();
        stubInstitutionFound();
        stubRecordingUnitFound();
        when(conceptSeeder.describeMissingConcept(any(), any())).thenReturn("Concept non chargé dans Siamois (test)");
        SpecimenSeeder.SpecimenSpecs base = toInsert.get(0);
        var withMaterial = List.of(new SpecimenSeeder.SpecimenSpecs(base.fullIdentifier(), base.identifier(),
                java.util.Set.of(new ConceptSeeder.ConceptKey(VOCABULARY_ID, "unknown")), base.type(), null, base.authorEmail(),
                base.institutionIdentifier(), base.authors(), base.collectors(), base.creationTime(), base.recordingUnitKey(),
                null, null, null, null, null, null, null, null, null, null, null, null));

        IllegalStateException ex = assertThrows(IllegalStateException.class, () -> seeder.seed(withMaterial, 1L));

        assertThat(ex.getMessage()).contains("Concept non chargé dans Siamois");
    }

    @Test
    void seed_AuthorDoesNotExist() {
        stubTypeFound();
        stubInstitutionFound();
        when(personSeeder.resolveCached(any(), eq("author@siamois.fr"), any()))
                .thenThrow(new IllegalStateException("Person introuvable"));

        IllegalStateException ex = assertThrows(IllegalStateException.class, () -> seeder.seed(toInsert, 1L));

        assertThat(ex.getMessage()).contains("Person introuvable");
    }

    @Test
    void seed_InstitutionDoesNotExist() {
        stubTypeFound();
        // institutionRepository left unstubbed -> empty -> institution not found
        IllegalStateException ex = assertThrows(IllegalStateException.class, () -> seeder.seed(toInsert, 1L));

        assertThat(ex.getMessage()).contains("Institution introuvable");
    }

    @Test
    void seed_RecordingUnitDoesNotExist() {
        stubTypeFound();
        stubInstitutionFound();
        // recordingUnitSeeder bulk lookup left unstubbed -> empty -> recording unit not found
        IllegalStateException ex = assertThrows(IllegalStateException.class, () -> seeder.seed(toInsert, 1L));

        assertThat(ex.getMessage()).contains("Recording unit introuvable");
    }

    @Test
    void seed_AlreadyExists_updatesExistingInstead() {
        stubTypeFound();
        stubInstitutionFound();
        RecordingUnit ru = stubRecordingUnitFound();

        fr.siamois.domain.models.specimen.Specimen existing = new fr.siamois.domain.models.specimen.Specimen();
        existing.setFullIdentifier("chartres-C309_01-1100-1");
        existing.setRecordingUnit(ru);
        existing.setActionUnit(ru.getActionUnit());
        // must match the built specimen's dedup key, whose institution id is null (stubInstitutionFound
        // never sets it) — leaving this unset too, same as the pre-upsert version of this test did.
        existing.setCreatedByInstitution(new Institution());
        when(specimenRepository.findAllByInstitutionIdAndActionUnitFullIdentifier(
                any(), eq(ru.getActionUnit().getFullIdentifier())))
                .thenReturn(List.of(existing));

        SeedCounts seedCounts = new SeedCounts();
        seeder.seed(toInsert, 1L, new ImportProgress(), seedCounts);

        verify(specimenRepository, times(1)).saveAll(argThat(list -> {
            var it = list.iterator();
            return it.hasNext() && it.next() == existing;
        }));
        SeedCounts.Counts counts = seedCounts.get(ImportSchema.SPECIMEN);
        assertThat(counts.created()).isZero();
        assertThat(counts.updated()).isEqualTo(1);
        assertThat(counts.skippedDuplicate()).isZero();
    }

    @Test
    void seed_Created() {
        stubTypeFound();
        stubInstitutionFound();
        stubRecordingUnitFound();
        // specimenRepository bulk-existence lookup left unstubbed -> empty -> not already present

        SeedCounts seedCounts = new SeedCounts();
        seeder.seed(toInsert, 1L, new ImportProgress(), seedCounts);

        verify(specimenRepository, times(1)).saveAll(argThat(list -> {
            int count = 0;
            for (var ignored : list) count++;
            return count == 1;
        }));
        verify(entityManager, times(1)).flush();
        verify(entityManager, times(1)).clear();
        SeedCounts.Counts counts = seedCounts.get(ImportSchema.SPECIMEN);
        assertThat(counts.created()).isEqualTo(1);
        assertThat(counts.updated()).isZero();
        assertThat(counts.skippedDuplicate()).isZero();
    }

    @Test
    void seed_Created_setsActionUnitFromRecordingUnit() {
        stubTypeFound();
        stubInstitutionFound();
        RecordingUnit ru = stubRecordingUnitFound();

        seeder.seed(toInsert, 1L);

        verify(specimenRepository, times(1)).saveAll(argThat(list -> {
            var it = list.iterator();
            return it.hasNext() && it.next().getActionUnit() == ru.getActionUnit();
        }));
    }
}
