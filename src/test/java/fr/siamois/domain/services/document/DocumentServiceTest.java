package fr.siamois.domain.services.document;

import fr.siamois.domain.models.UserInfo;
import fr.siamois.domain.models.auth.Person;
import fr.siamois.domain.models.document.Document;
import fr.siamois.domain.models.exceptions.InvalidFileSizeException;
import fr.siamois.domain.models.exceptions.InvalidFileTypeException;
import fr.siamois.domain.models.institution.Institution;
import fr.siamois.domain.services.document.compressor.FileCompressor;
import fr.siamois.domain.services.form.CustomFieldAnswerService;
import fr.siamois.domain.services.identifier.EntityIdentifierGenerator;
import fr.siamois.domain.services.permissions.ProfilePermissionService;
import fr.siamois.domain.services.settings.tableconfig.TableFieldConfigService;
import fr.siamois.dto.entity.*;
import fr.siamois.infrastructure.database.repositories.DocumentRepository;
import fr.siamois.infrastructure.files.DocumentStorage;
import fr.siamois.mapper.DocumentMapper;
import fr.siamois.mapper.InstitutionMapper;
import fr.siamois.mapper.PersonMapper;
import fr.siamois.utils.DocumentUtils;
import org.apache.tomcat.util.http.fileupload.InvalidFileNameException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.util.MimeType;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class DocumentServiceTest {

    @Mock
    private DocumentRepository documentRepository;

    @Mock
    private DocumentStorage documentStorage;

    @Mock
    private FileCompressor fileCompressor;

    @Mock
    private PersonMapper personMapper;

    @Mock
    private InstitutionMapper institutionMapper;

    @Mock
    private DocumentMapper documentMapper;

    @Mock
    private EntityIdentifierGenerator identifierGenerator;

    @Mock
    private ProfilePermissionService profilePermissionService;

    @Mock
    private CustomFieldAnswerService customFieldAnswerService;

    @Mock
    private TableFieldConfigService tableFieldConfigService;

    @InjectMocks
    private DocumentService documentService;

    private final List<MimeType> mimeTypes = List.of(MimeType.valueOf("application/pdf"), MimeType.valueOf("image/png"));

    private final fr.siamois.domain.services.EntityLinkGuard entityLinkGuard = mock(fr.siamois.domain.services.EntityLinkGuard.class);
    private final fr.siamois.domain.services.PlaceLinks placeLinks = mock(fr.siamois.domain.services.PlaceLinks.class);

    @BeforeEach
    void setUp() {
        documentService = new DocumentService(documentRepository, personMapper, institutionMapper, documentMapper,
                identifierGenerator, profilePermissionService, customFieldAnswerService, tableFieldConfigService,
                documentStorage, List.of(fileCompressor), entityLinkGuard, placeLinks);
    }

    @Test
    void findWithoutArk() {
        Institution institution = new Institution();
        institution.setId(1L);
        Document document = new Document();

        when(documentRepository.findAllByArkIsNullAndCreatedByInstitution(institution))
                .thenReturn(Collections.singletonList(document));

        List<Document> result = documentService.findWithoutArk(institution);

        assertNotNull(result);
        assertEquals(1, result.size());
        verify(documentRepository, times(1))
                .findAllByArkIsNullAndCreatedByInstitution(institution);
    }

    @Test
    void saveWithoutFile() {
        UserInfo userInfo = new UserInfo(new InstitutionDTO(), new PersonDTO(), "fr");
        Document document = new Document();
        Person person = new Person();
        Institution institution = new Institution();

        when(personMapper.invertConvert(userInfo.getUser())).thenReturn(person);
        when(institutionMapper.invertConvert(userInfo.getInstitution())).thenReturn(institution);
        when(documentRepository.save(document)).thenReturn(document);

        Document result = documentService.saveWithoutFile(userInfo, document);

        assertNotNull(result);
        assertEquals(document, result);
        assertEquals(person, document.getCreatedBy());
        assertEquals(institution, document.getCreatedByInstitution());
        verify(documentRepository, times(1)).save(document);
    }

    @Test
    void save() {
        Document document = new Document();

        when(documentRepository.save(document)).thenReturn(document);

        Document result = (Document) documentService.save(document);

        assertNotNull(result);
        assertEquals(document, result);
        verify(documentRepository, times(1)).save(document);
    }

    @Test
    void supportedMimeTypes() {
        when(documentStorage.supportedMimeTypes()).thenReturn(mimeTypes);

        List<MimeType> result = documentService.supportedMimeTypes();

        assertNotNull(result);
        assertEquals(2, result.size());
        assertEquals(MimeType.valueOf("application/pdf"), result.get(0));
        assertEquals(MimeType.valueOf("image/png"), result.get(1));
    }

    @Test
    void saveFile() throws Exception {
        UserInfo userInfo = new UserInfo(new InstitutionDTO(), new PersonDTO(), "fr");
        userInfo.getInstitution().setId(1L);
        userInfo.getInstitution().setIdentifier("fr");
        Document document = new Document();
        document.setMimeType("application/pdf"); // Set MIME type
        document.setFileName("test.pdf"); // Set file name
        document.setSize(1024L); // Set file size
        InputStream inputStream = new ByteArrayInputStream("test data".getBytes());

        when(personMapper.invertConvert(any(PersonDTO.class))).thenReturn(new Person());
        when(institutionMapper.invertConvert(any(InstitutionDTO.class))).thenReturn(new Institution());
        when(documentRepository.save(document)).thenReturn(document);
        when(documentStorage.supportedMimeTypes()).thenReturn(mimeTypes);
        when(documentStorage.getMaxUploadSize()).thenReturn("10MB");

        Document result = documentService.saveFile(userInfo, document, inputStream, "/context");

        assertNotNull(result);
        assertEquals(document, result);
        verify(documentRepository, times(1)).save(document);
    }

    @Test
    void findFile() {
        Document document = new Document();
        document.setId(1L);
        document.setFileName("test.pdf");
        document.setMimeType("application/pdf");
        document.setSize(1024L);
        File file = new File("");

        when(documentStorage.find(document)).thenReturn(Optional.of(file));

        Optional<File> result = documentService.findFile(document);

        assertTrue(result.isPresent());
        assertEquals(file, result.get());
        verify(documentStorage, times(1)).find(document);
    }

    @Test
    void findByFileCode() {
        Document document = new Document();
        when(documentRepository.findByFileCode("code")).thenReturn(Optional.of(document));

        Optional<Document> result = documentService.findByFileCode("code");

        assertTrue(result.isPresent());
        assertEquals(document, result.get());
    }

    @Test
    void findForSpatialUnit() {
        SpatialUnitDTO spatialUnit = new SpatialUnitDTO();
        spatialUnit.setId(1L);
        Document document = new Document();

        when(documentRepository.findAll(any(Specification.class)))
                .thenReturn(Collections.singletonList(document));

        List<Document> result = documentService.findForSpatialUnit(spatialUnit);

        assertNotNull(result);
        assertEquals(1, result.size());
        verify(documentRepository, times(1)).findAll(any(Specification.class));
    }

    @Test
    void addToSpatialUnit() {
        Document document = new Document();
        SpatialUnitDTO spatialUnit = new SpatialUnitDTO();

        documentService.addToSpatialUnit(document, spatialUnit);

        verify(documentRepository, times(1))
                .addDocumentToSpatialUnit(document.getId(), spatialUnit.getId());
    }

    @Test
    void addToRecordingUnit() {
        Document document = new Document();
        RecordingUnitDTO recordingUnit = new RecordingUnitDTO();

        documentService.addToRecordingUnit(document, recordingUnit);

        verify(documentRepository, times(1))
                .addDocumentToRecordingUnit(document.getId(), recordingUnit.getId());
    }


    @Test
    void findInputStreamOfDocument() throws IOException {
        Document document = new Document();
        byte[] data = "test data".getBytes();
        when(documentStorage.findStreamOf(document)).thenReturn(Optional.of(data));

        Optional<InputStream> result = documentService.findInputStreamOfDocument(document);

        assertTrue(result.isPresent());
        assertArrayEquals(data, result.get().readAllBytes());
        verify(documentStorage, times(1)).findStreamOf(document);
    }

    @Test
    void maxFileSize() {
        when(documentStorage.getMaxUploadSize()).thenReturn("10MB");

        long result = documentService.maxFileSize();

        assertEquals(10 * 1024 * 1024, result);
    }

    @Test
    void findCompressorOf() {
        Document document = new Document();
        document.setMimeType("application/json");
        when(fileCompressor.isMatchingCompressor(MimeType.valueOf("application/json"))).thenReturn(true);

        FileCompressor result = documentService.findCompressorOf(document);

        assertEquals(fileCompressor, result);
    }

    @Test
    void getMD5Sum() throws IOException {
        InputStream inputStream = new ByteArrayInputStream("test data".getBytes());
        String expectedMd5 = "eb733a00c0c9d336e65691a37ab54293"; // MD5 of "test data"

        String result = documentService.getMD5Sum(inputStream);

        assertEquals(expectedMd5, result);
    }

    @Test
    void existInSpatialUnitByHash() {
        SpatialUnitDTO spatialUnit = new SpatialUnitDTO();
        spatialUnit.setId(1L);
        String hash = "testhash";
        when(documentRepository.existsByHashInSpatialUnit(spatialUnit.getId(), hash)).thenReturn(true);

        boolean result = documentService.existInSpatialUnitByHash(spatialUnit, hash);

        assertTrue(result);
        verify(documentRepository, times(1)).existsByHashInSpatialUnit(spatialUnit.getId(), hash);
    }

    @Test
    void existInRecordingUnitByHash() {
        RecordingUnitDTO recordingUnit = new RecordingUnitDTO();
        recordingUnit.setId(1L);
        String hash = "testhash";
        when(documentRepository.existsByHashInRecordingUnit(recordingUnit.getId(), hash)).thenReturn(true);

        boolean result = documentService.existInRecordingUnitByHash(recordingUnit, hash);

        assertTrue(result);
        verify(documentRepository, times(1)).existsByHashInRecordingUnit(recordingUnit.getId(), hash);
    }

    @Test
    void checkFileDataShouldThrowInvalidFileTypeException() {
        Document document = new Document();
        document.setMimeType("application/unsupported");

        when(documentStorage.supportedMimeTypes()).thenReturn(List.of());

        assertThrows(InvalidFileTypeException.class, () -> documentService.checkFileData(document));
    }

    @Test
    void checkFileDataShouldThrowInvalidFileNameException() {
        Document document = new Document();
        document.setFileName("a".repeat(Document.MAX_FILE_NAME_LENGTH + 1));
        document.setMimeType("application/pdf");

        MimeType mimeType = MimeType.valueOf("application/pdf");

        when(documentStorage.supportedMimeTypes()).thenReturn(List.of(mimeType));

        assertThrows(InvalidFileNameException.class, () -> documentService.checkFileData(document));
    }

    @Test
    void checkFileDataShouldThrowInvalidFileSizeException() {
        Document document = new Document();
        document.setMimeType("application/pdf");
        document.setFileName("Regular name");

        when(documentStorage.getMaxUploadSize()).thenReturn("10KB");

        document.setSize(DocumentUtils.byteParser("10KB") + 1);

        MimeType mimeType = MimeType.valueOf("application/pdf");
        when(documentStorage.supportedMimeTypes()).thenReturn(List.of(mimeType));

        assertThrows(InvalidFileSizeException.class, () -> documentService.checkFileData(document));
    }

    @Test
    void findInputStreamOfDocumentShouldReturnOptional() {
        Document document = new Document();

        Optional<InputStream> result = documentService.findInputStreamOfDocument(document);

        assertTrue(result.isEmpty());
    }

    @Test
    void findCompressorOf_whenNoCompressor() {
        Document document = new Document();
        document.setMimeType("application/pdf");

        when(fileCompressor.isMatchingCompressor(any(MimeType.class))).thenReturn(false);

        assertThrows(IllegalStateException.class, () -> documentService.findCompressorOf(document));
    }

    @Test
    void existInSpecimenByHash_returnsTrue_whenRepositorySaysSo() {
        long specimenId = 101L;
        String hash = "abc123";
        SpecimenDTO specimen = new SpecimenDTO();
        specimen.setId(specimenId);

        when(documentRepository.existsByHashInSpecimen(specimenId, hash)).thenReturn(true);

        boolean result = documentService.existInSpecimenByHash(specimen, hash);

        assertTrue(result);
        verify(documentRepository).existsByHashInSpecimen(specimenId, hash);

    }

    @Test
    void existInSpecimenByHash_returnsFalse_whenRepositorySaysSo() {
        long specimenId = 101L;
        String hash = "missing";
        SpecimenDTO specimen = new SpecimenDTO();
        specimen.setId(specimenId);
        when(documentRepository.existsByHashInSpecimen(specimenId, hash)).thenReturn(false);

        boolean result = documentService.existInSpecimenByHash(specimen, hash);

        assertFalse(result);
        verify(documentRepository).existsByHashInSpecimen(specimenId, hash);

    }

    // -------- existInRecordingUnitByHash --------
    @Test
    void existInRecordingUnitByHash_returnsTrue_whenRepositorySaysSo() {
        long ruId = 202L;
        String hash = "rec-999";
        RecordingUnitDTO recordingUnit = new RecordingUnitDTO();
        recordingUnit.setId(ruId);

        when(documentRepository.existsByHashInRecordingUnit(ruId, hash)).thenReturn(true);

        boolean result = documentService.existInRecordingUnitByHash(recordingUnit, hash);

        assertTrue(result);

        verify(documentRepository).existsByHashInRecordingUnit(ruId, hash);

    }

    @Test
    void existInRecordingUnitByHash_returnsFalse_whenRepositorySaysSo() {
        long ruId = 202L;
        String hash = "not-there";
        RecordingUnitDTO recordingUnit = new RecordingUnitDTO();

        recordingUnit.setId(ruId);
        when(documentRepository.existsByHashInRecordingUnit(ruId, hash)).thenReturn(false);

        boolean result = documentService.existInRecordingUnitByHash(recordingUnit, hash);

        assertFalse(result);
        verify(documentRepository).existsByHashInRecordingUnit(ruId, hash);

    }

    // -------- existInActionUnitByHash --------
    @Test
    void existInActionUnitByHash_returnsTrue_whenRepositorySaysSo() {
        long auId = 303L;
        String hash = "act-111";
        ActionUnitDTO actionUnit = new ActionUnitDTO();
        actionUnit.setId(auId);


        when(documentRepository.existsByHashInActionUnit(auId, hash)).thenReturn(true);

        boolean result = documentService.existInActionUnitByHash(actionUnit, hash);

        assertTrue(result);
        verify(documentRepository).existsByHashInActionUnit(auId, hash);

    }

    @Test
    void existInActionUnitByHash_returnsFalse_whenRepositorySaysSo() {
        long auId = 303L;
        String hash = "nope";
        ActionUnitDTO actionUnit = new ActionUnitDTO();

        actionUnit.setId(auId);
        when(documentRepository.existsByHashInActionUnit(auId, hash)).thenReturn(false);

        boolean result = documentService.existInActionUnitByHash(actionUnit, hash);

        assertFalse(result);
        verify(documentRepository).existsByHashInActionUnit(auId, hash);

    }

    // -------- addToSpecimen --------
    @Test
    void addToSpecimen_delegatesToRepository_withCorrectIds() {
        long docId = 1L;
        long specimenId = 42L;
        Document document = new Document();
        SpecimenDTO specimen = new SpecimenDTO();
        document.setId(docId);
        specimen.setId(specimenId);

        documentService.addToSpecimen(document, specimen);

        verify(documentRepository).addDocumentToSpecimen(docId, specimenId);
    }

    // -------- addToActionUnit --------
    @Test
    void addToActionUnit_delegatesToRepository_withCorrectIds() {
        long docId = 7L;
        long actionUnitId = 88L;
        Document document = new Document();
        document.setId(docId);
        ActionUnitDTO actionUnit = new ActionUnitDTO();
        actionUnit.setId(actionUnitId);


        documentService.addToActionUnit(document, actionUnit);

        verify(documentRepository).attachToActionUnit(docId, actionUnitId);

    }

    @Test
    void deleteDocument_removesStorageAndEntity_whenUnlinked() {
        long id = 12L;
        Document document = new Document();
        document.setId(id);
        Institution institution = new Institution();
        institution.setId(3L);
        document.setCreatedByInstitution(institution);

        documentService.deleteDocument(document);

        verify(entityLinkGuard).requireNoLinks(fr.siamois.domain.services.EntityLinkGuard.Kind.DOCUMENT, id, "le document");
        verify(customFieldAnswerService).deleteAdditionalFieldAnswers(any(DocumentDTO.class));
        verify(documentStorage).deleteStoredFile(document);
        verify(documentRepository).delete(document);
    }

    @Test
    void deleteDocument_linked_throwsAndDeletesNothing() {
        Document document = new Document();
        document.setId(12L);
        doThrow(new IllegalStateException("liens")).when(entityLinkGuard)
                .requireNoLinks(fr.siamois.domain.services.EntityLinkGuard.Kind.DOCUMENT, 12L, "le document");

        assertThrows(IllegalStateException.class, () -> documentService.deleteDocument(document));

        verify(documentRepository, never()).delete(any(Document.class));
        verify(documentStorage, never()).deleteStoredFile(any());
    }

    @Test
    void deleteDocument_nullId_throws() {
        Document document = new Document();
        assertThrows(IllegalArgumentException.class, () -> documentService.deleteDocument(document));
    }

    @Test
    void findById_null_returnsEmpty() {
        assertTrue(documentService.findById(null).isEmpty());
    }

    @Test
    void findById_present_delegatesToRepository() {
        Document document = new Document();
        document.setId(5L);
        when(documentRepository.findById(5L)).thenReturn(Optional.of(document));

        assertTrue(documentService.findById(5L).isPresent());
        verify(documentRepository).findById(5L);
    }

    @Test
    void save_AbstractEntityDTO_throwsUnsupportedOperation() {
        AbstractEntityDTO dto = mock(AbstractEntityDTO.class);
        assertThrows(UnsupportedOperationException.class, () -> documentService.save(dto));
    }

    @Test
    void findForActionUnit_delegatesToRepository() {
        ActionUnitDTO actionUnit = new ActionUnitDTO();
        actionUnit.setId(11L);
        Document doc = new Document();
        when(documentRepository.findAll(any(Specification.class))).thenReturn(List.of(doc));

        List<Document> result = documentService.findForActionUnit(actionUnit);

        assertEquals(1, result.size());
        verify(documentRepository).findAll(any(Specification.class));
    }

    @Test
    void findForRecordingUnit_delegatesToRepository() {
        RecordingUnitDTO ru = new RecordingUnitDTO();
        ru.setId(22L);
        Document doc = new Document();
        when(documentRepository.findAll(any(Specification.class))).thenReturn(List.of(doc));

        List<Document> result = documentService.findForRecordingUnit(ru);

        assertEquals(1, result.size());
        verify(documentRepository).findAll(any(Specification.class));
    }

    @Test
    void findForSpecimen_delegatesToRepository() {
        SpecimenDTO specimen = new SpecimenDTO();
        specimen.setId(33L);
        Document doc = new Document();
        when(documentRepository.findAll(any(Specification.class))).thenReturn(List.of(doc));

        List<Document> result = documentService.findForSpecimen(specimen);

        assertEquals(1, result.size());
        verify(documentRepository).findAll(any(Specification.class));
    }

    @Test
    void checkFileData_acceptsAnyMimeWhenWildcardConfigured() {
        Document document = new Document();
        document.setMimeType("application/octet-stream");
        document.setFileName("file.bin");
        document.setSize(100L);
        when(documentStorage.supportedMimeTypes()).thenReturn(List.of(MimeType.valueOf("*/*")));
        when(documentStorage.getMaxUploadSize()).thenReturn("10MB");

        assertDoesNotThrow(() -> documentService.checkFileData(document));
    }

    @Test
    void checkFileData_validDocument_passes() {
        Document document = new Document();
        document.setMimeType("application/pdf");
        document.setFileName("ok.pdf");
        document.setSize(1024L);
        when(documentStorage.supportedMimeTypes()).thenReturn(mimeTypes);
        when(documentStorage.getMaxUploadSize()).thenReturn("10MB");

        assertDoesNotThrow(() -> documentService.checkFileData(document));
    }

    @Test
    void saveFile_generatesUniqueFileCodeAfterCollision() throws Exception {
        UserInfo userInfo = new UserInfo(new InstitutionDTO(), new PersonDTO(), "fr");
        userInfo.getInstitution().setId(1L);
        userInfo.getInstitution().setIdentifier("fr");
        Document document = new Document();
        document.setMimeType("application/pdf");
        document.setFileName("test.pdf");
        document.setSize(512L);
        InputStream inputStream = new ByteArrayInputStream("payload".getBytes());

        when(personMapper.invertConvert(any(PersonDTO.class))).thenReturn(new Person());
        when(institutionMapper.invertConvert(any(InstitutionDTO.class))).thenReturn(new Institution());
        when(documentRepository.save(document)).thenReturn(document);
        when(documentStorage.supportedMimeTypes()).thenReturn(mimeTypes);
        when(documentStorage.getMaxUploadSize()).thenReturn("10MB");
        when(documentRepository.existsByFileCode(anyString())).thenReturn(true, false);

        Document result = documentService.saveFile(userInfo, document, inputStream, "/ctx");

        assertNotNull(result.getFileCode());
        verify(documentRepository, atLeast(2)).existsByFileCode(anyString());
    }

    @Test
    void saveFile_throwsWhenFileCodeGenerationExhausted() {
        UserInfo userInfo = new UserInfo(new InstitutionDTO(), new PersonDTO(), "fr");
        userInfo.getInstitution().setId(1L);
        Document document = new Document();
        document.setMimeType("application/pdf");
        document.setFileName("test.pdf");
        document.setSize(512L);
        InputStream inputStream = new ByteArrayInputStream("payload".getBytes());

        when(documentStorage.supportedMimeTypes()).thenReturn(mimeTypes);
        when(documentStorage.getMaxUploadSize()).thenReturn("10MB");
        when(documentRepository.existsByFileCode(anyString())).thenReturn(true);

        assertThrows(IllegalStateException.class,
                () -> documentService.saveFile(userInfo, document, inputStream, "/ctx"));
    }

    @Test
    void suggestIdentifier_withAConfiguredFormat_peeksForTheMappedNewDocument() {
        fr.siamois.dto.entity.DocumentDTO dto = new fr.siamois.dto.entity.DocumentDTO();
        Document entity = new Document();
        fr.siamois.domain.models.actionunit.ActionUnit project = new fr.siamois.domain.models.actionunit.ActionUnit();
        project.setId(7L);
        entity.setActionUnit(project);
        when(documentMapper.invertConvert(dto)).thenReturn(entity);
        when(tableFieldConfigService.isTypeFieldConfigured(7L, fr.siamois.domain.models.settings.tableconfig.ConfigurableTable.DOCUMENT)).thenReturn(true);
        when(identifierGenerator.suggestIdentifier(org.mockito.ArgumentMatchers.eq(entity), any()))
                .thenReturn(new fr.siamois.domain.services.identifier.GeneratedIdentifier(3, "DOC-003"));

        assertEquals("DOC-003", documentService.suggestIdentifier(dto));
        verify(identifierGenerator, never()).generateIdentifierIfRequired(any(), any());
        verify(documentRepository, never()).save(any());
    }

    @Test
    void suggestIdentifier_forAnUnsavedDocument_suggestsNothingWithoutAProject() {
        assertNull(documentService.suggestIdentifier(new Document(), java.util.Set.of("DOC-001")));
        verifyNoInteractions(identifierGenerator);
    }

    @Test
    void suggestIdentifier_forAnUnsavedDocument_suggestsNothingWithoutAConfiguredFormat() {
        Document document = documentOfProject(7L);
        when(tableFieldConfigService.isTypeFieldConfigured(7L, fr.siamois.domain.models.settings.tableconfig.ConfigurableTable.DOCUMENT)).thenReturn(false);

        assertNull(documentService.suggestIdentifier(document, java.util.Set.of()));
        verifyNoInteractions(identifierGenerator);
    }

    @Test
    @SuppressWarnings("unchecked")
    void suggestIdentifier_forAnUnsavedDocument_stepsOverTheReservedIdentifiersAndTheTakenOnes() {
        Document document = documentOfProject(7L);
        fr.siamois.domain.models.vocabulary.Concept type = new fr.siamois.domain.models.vocabulary.Concept();
        type.setId(147L);
        document.setType(type);
        document.getActionUnit().setFullIdentifier("SITE");
        when(tableFieldConfigService.isTypeFieldConfigured(7L, fr.siamois.domain.models.settings.tableconfig.ConfigurableTable.DOCUMENT)).thenReturn(true);
        org.mockito.ArgumentCaptor<fr.siamois.domain.services.identifier.IdentifierGenerationSpec<Document>> spec =
                org.mockito.ArgumentCaptor.forClass(fr.siamois.domain.services.identifier.IdentifierGenerationSpec.class);
        when(identifierGenerator.suggestIdentifier(org.mockito.ArgumentMatchers.eq(document), spec.capture()))
                .thenReturn(new fr.siamois.domain.services.identifier.GeneratedIdentifier(2, "DOC-002"));
        when(documentRepository.existsByActionUnitIdAndIdentifier(7L, "DOC-TAKEN")).thenReturn(true);
        when(documentRepository.existsByActionUnitIdAndIdentifier(7L, "DOC-FREE")).thenReturn(false);

        assertEquals("DOC-002", documentService.suggestIdentifier(document, java.util.Set.of("DOC-001")));

        var captured = spec.getValue();
        assertTrue(captured.identifierAlreadyUsed().test(document, "DOC-001"));
        assertTrue(captured.identifierAlreadyUsed().test(document, "DOC-TAKEN"));
        assertFalse(captured.identifierAlreadyUsed().test(document, "DOC-FREE"));
        assertEquals(147L, captured.typeId().apply(document));
        document.setType(null);
        assertNull(captured.typeId().apply(document));
        assertEquals("SITE", captured.displayValues().get("ID_UA").apply(document));
    }

    private static Document documentOfProject(long projectId) {
        Document document = new Document();
        fr.siamois.domain.models.actionunit.ActionUnit project = new fr.siamois.domain.models.actionunit.ActionUnit();
        project.setId(projectId);
        document.setActionUnit(project);
        return document;
    }

    @Test
    void suggestIdentifier_withoutAConfiguredFormat_suggestsNothing() {
        // The document is then named DOC-<id> once it exists: there is nothing to suggest beforehand.
        fr.siamois.dto.entity.DocumentDTO dto = new fr.siamois.dto.entity.DocumentDTO();
        Document entity = new Document();
        fr.siamois.domain.models.actionunit.ActionUnit project = new fr.siamois.domain.models.actionunit.ActionUnit();
        project.setId(7L);
        entity.setActionUnit(project);
        when(documentMapper.invertConvert(dto)).thenReturn(entity);
        when(tableFieldConfigService.isTypeFieldConfigured(7L, fr.siamois.domain.models.settings.tableconfig.ConfigurableTable.DOCUMENT)).thenReturn(false);

        assertNull(documentService.suggestIdentifier(dto));
        verifyNoInteractions(identifierGenerator);
    }

    @Test
    void suggestAttachmentBasedIdentifier_resumesAfterDbAndReservedMax() {
        ActionUnitDTO project = new ActionUnitDTO();
        project.setId(7L);
        project.setName("Site");
        RecordingUnitSummaryDTO ru = new RecordingUnitSummaryDTO();
        ru.setFullIdentifier("UE-1");
        SpecimenSummaryDTO find = new SpecimenSummaryDTO();
        find.setFullIdentifier("MOB-2");

        when(documentRepository.findMaxAttachmentCounter(7L, "Site_UE-1_MOB-2")).thenReturn(1);
        when(documentRepository.existsByActionUnitIdAndIdentifier(7L, "Site_UE-1_MOB-2_000003")).thenReturn(false);

        String suggested = documentService.suggestAttachmentBasedIdentifier(
                project, List.of(ru), List.of(find), List.of("Site_UE-1_MOB-2_000002"));

        assertEquals("Site_UE-1_MOB-2_000003", suggested);
        verify(documentRepository).findMaxAttachmentCounter(7L, "Site_UE-1_MOB-2");
        verify(documentRepository, never()).existsByActionUnitIdAndIdentifier(7L, "Site_UE-1_MOB-2_000001");
        verify(documentRepository, never()).existsByActionUnitIdAndIdentifier(7L, "Site_UE-1_MOB-2_000002");
        verifyNoInteractions(identifierGenerator);
    }

    @Test
    void suggestAttachmentBasedIdentifier_resumesAfterHighestExistingWithoutFillingGaps() {
        ActionUnitDTO project = new ActionUnitDTO();
        project.setId(7L);
        project.setName("Site");
        when(documentRepository.findMaxAttachmentCounter(7L, "Site")).thenReturn(15);
        when(documentRepository.existsByActionUnitIdAndIdentifier(7L, "Site_000016")).thenReturn(false);

        assertEquals("Site_000016",
                documentService.suggestAttachmentBasedIdentifier(project, null, null, null));
        verify(documentRepository, never()).existsByActionUnitIdAndIdentifier(7L, "Site_000001");
    }

    @Test
    void suggestAttachmentBasedIdentifier_requiresPersistedProjectWithLabel() {
        assertNull(documentService.suggestAttachmentBasedIdentifier(null, null, null, null));

        ActionUnitDTO withoutId = new ActionUnitDTO();
        withoutId.setName("Site");
        assertNull(documentService.suggestAttachmentBasedIdentifier(withoutId, null, null, null));

        ActionUnitDTO withoutLabel = new ActionUnitDTO();
        withoutLabel.setId(7L);
        assertNull(documentService.suggestAttachmentBasedIdentifier(withoutLabel, List.of(), List.of(), null));
        verifyNoInteractions(documentRepository);
    }

    @Test
    void suggestAttachmentBasedIdentifier_firstFreeWhenNothingReserved() {
        ActionUnitDTO project = new ActionUnitDTO();
        project.setId(7L);
        project.setName("Site");
        when(documentRepository.findMaxAttachmentCounter(7L, "Site")).thenReturn(null);
        when(documentRepository.existsByActionUnitIdAndIdentifier(7L, "Site_000001")).thenReturn(false);

        assertEquals("Site_000001",
                documentService.suggestAttachmentBasedIdentifier(project, null, null, null));
    }
}
