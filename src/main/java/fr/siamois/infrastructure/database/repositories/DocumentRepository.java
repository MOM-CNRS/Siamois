package fr.siamois.infrastructure.database.repositories;

import fr.siamois.domain.models.document.Document;
import fr.siamois.domain.models.institution.Institution;
import jakarta.transaction.Transactional;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.CrudRepository;
import org.springframework.data.repository.history.RevisionRepository;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface DocumentRepository extends CrudRepository<Document, Long>, RevisionRepository<Document, Long, Long>,
        JpaSpecificationExecutor<Document> {
    List<Document> findAllByArkIsNullAndCreatedByInstitution(Institution institution);

    /** Tous les documents d'un projet — lecture pour l'export. */
    List<Document> findAllByActionUnitId(Long actionUnitId);

    boolean existsByFileCode(String fileCode);

    Optional<Document> findByFileCode(String fileCode);

    @Query(
            nativeQuery = true,
            value = "SELECT d.document_id FROM siamois_document d " +
                    "JOIN spatial_unit_document sud ON d.document_id = sud.fk_document_id " +
                    "WHERE sud.fk_spatial_unit_id = :spatialUnitId"
    )
    List<Long> findDocumentIdsBySpatialUnit(Long spatialUnitId);

    /** The documents, read as entities (a native query cannot hydrate the storage place, which is read on relation_link). */
    default List<Document> findDocumentsBySpatialUnit(Long spatialUnitId) {
        return java.util.stream.StreamSupport.stream(findAllById(findDocumentIdsBySpatialUnit(spatialUnitId)).spliterator(), false).toList();
    }

    @Query(
            nativeQuery = true,
            value = "SELECT d.document_id FROM siamois_document d " +
                    "JOIN recording_unit_document sud ON d.document_id = sud.fk_document_id " +
                    "WHERE sud.fk_recording_unit_id = :recordingUnitId"
    )
    List<Long> findDocumentIdsByRecordingUnit(Long recordingUnitId);

    /** The documents, read as entities (a native query cannot hydrate the storage place, which is read on relation_link). */
    default List<Document> findDocumentsByRecordingUnit(Long recordingUnitId) {
        return java.util.stream.StreamSupport.stream(findAllById(findDocumentIdsByRecordingUnit(recordingUnitId)).spliterator(), false).toList();
    }

    @Query(
            nativeQuery = true,
            value = "SELECT d.document_id FROM siamois_document d " +
                    "JOIN specimen_document sud ON d.document_id = sud.fk_document_id " +
                    "WHERE sud.fk_specimen_id = :specimenId"
    )
    List<Long> findDocumentIdsBySpecimen(Long specimenId);

    /** The documents, read as entities (a native query cannot hydrate the storage place, which is read on relation_link). */
    default List<Document> findDocumentsBySpecimen(Long specimenId) {
        return java.util.stream.StreamSupport.stream(findAllById(findDocumentIdsBySpecimen(specimenId)).spliterator(), false).toList();
    }

    @Transactional
    @Modifying
    @Query(
            nativeQuery = true,
            value = "INSERT INTO spatial_unit_document(fk_document_id, fk_spatial_unit_id) " +
                    "VALUES (:documentId, :spatialUnitId)"
    )
    void addDocumentToSpatialUnit(Long documentId, Long spatialUnitId);

    @Query(
            nativeQuery = true,
            value = "SELECT COUNT(*) > 0 " +
                    "FROM spatial_unit_document sud " +
                    "JOIN siamois_document sd ON sud.fk_document_id = sd.document_id " +
                    "WHERE sud.fk_spatial_unit_id = :spatialUnitId AND sd.md5_sum = :hash"
    )
    boolean existsByHashInSpatialUnit(Long spatialUnitId, String hash);

    @Transactional
    @Modifying
    @Query(
            nativeQuery = true,
            value = "INSERT INTO recording_unit_document(fk_document_id, fk_recording_unit_id) " +
                    "VALUES (:documentId, :recordingUnitId)"
    )
    void addDocumentToRecordingUnit(Long documentId, Long recordingUnitId);

    @Transactional
    @Modifying
    @Query(
            nativeQuery = true,
            value = "INSERT INTO specimen_document(fk_document_id, fk_specimen_id) " +
                    "VALUES (:documentId, :specimenId)"
    )
    void addDocumentToSpecimen(Long documentId, Long specimenId);

    @Query(
            nativeQuery = true,
            value = "SELECT COUNT(*) > 0 " +
                    "FROM recording_unit_document sud " +
                    "JOIN siamois_document sd ON sud.fk_document_id = sd.document_id " +
                    "WHERE sud.fk_recording_unit_id = :recordingUnitId AND sd.md5_sum = :hash"
    )
    boolean existsByHashInRecordingUnit(Long recordingUnitId, String hash);

    /** For each of these recording units, the lowest id among its linked image documents: {@code [unitId, documentId]} rows. */
    @Query(nativeQuery = true,
            value = "SELECT l.fk_recording_unit_id, MIN(d.document_id) FROM recording_unit_document l " +
                    "JOIN siamois_document d ON d.document_id = l.fk_document_id " +
                    "WHERE l.fk_recording_unit_id IN (:ids) AND d.mime_type LIKE 'image/%' " +
                    "GROUP BY l.fk_recording_unit_id")
    List<Object[]> findFirstImageIdsOfRecordingUnits(@Param("ids") java.util.Collection<Long> ids);

    /** Same, for finds (specimens). */
    @Query(nativeQuery = true,
            value = "SELECT l.fk_specimen_id, MIN(d.document_id) FROM specimen_document l " +
                    "JOIN siamois_document d ON d.document_id = l.fk_document_id " +
                    "WHERE l.fk_specimen_id IN (:ids) AND d.mime_type LIKE 'image/%' " +
                    "GROUP BY l.fk_specimen_id")
    List<Object[]> findFirstImageIdsOfSpecimens(@Param("ids") java.util.Collection<Long> ids);

    @Query(
            nativeQuery = true,
            value = "SELECT COUNT(*) > 0 " +
                    "FROM specimen_document sud " +
                    "JOIN siamois_document sd ON sud.fk_document_id = sd.document_id " +
                    "WHERE sud.fk_specimen_id = :specimenId AND sd.md5_sum = :hash"
    )
    boolean existsByHashInSpecimen(Long specimenId, String hash);

    @Modifying
    @Transactional
    @Query(nativeQuery = true, value = "DELETE FROM spatial_unit_document WHERE fk_document_id = :documentId")
    void deleteSpatialUnitDocumentLinks(@Param("documentId") Long documentId);

    @Modifying
    @Transactional
    @Query(nativeQuery = true, value = "DELETE FROM spatial_unit_document WHERE fk_spatial_unit_id = :spatialUnitId")
    void deleteAllSpatialUnitDocumentLinksBySpatialUnitId(@Param("spatialUnitId") Long spatialUnitId);

    @Modifying
    @Transactional
    @Query(nativeQuery = true, value = "DELETE FROM recording_unit_document WHERE fk_document_id = :documentId")
    void deleteRecordingUnitDocumentLinks(@Param("documentId") Long documentId);

    @Modifying
    @Transactional
    @Query(nativeQuery = true, value = "DELETE FROM recording_unit_document WHERE fk_recording_unit_id = :recordingUnitId")
    void deleteAllRecordingUnitDocumentLinksByRecordingUnitId(@Param("recordingUnitId") Long recordingUnitId);

    @Modifying
    @Transactional
    @Query(nativeQuery = true, value = "DELETE FROM specimen_document WHERE fk_document_id = :documentId")
    void deleteSpecimenDocumentLinks(@Param("documentId") Long documentId);

    @Modifying
    @Transactional
    @Query(nativeQuery = true, value = "DELETE FROM specimen_document WHERE fk_specimen_id = :specimenId")
    void deleteAllSpecimenDocumentLinksBySpecimenId(@Param("specimenId") long specimenId);

    @Modifying
    @Transactional
    @Query(nativeQuery = true, value = "DELETE FROM study_document WHERE fk_document_id = :documentId")
    void deleteStudyDocumentLinks(@Param("documentId") Long documentId);

    /** Attaches the document to its project: the project is a column of the document, not a link table. */
    @Transactional
    @Modifying
    @Query(nativeQuery = true,
            value = "UPDATE siamois_document SET fk_action_unit_id = :actionUnitId WHERE document_id = :documentId")
    void attachToActionUnit(@Param("documentId") Long documentId, @Param("actionUnitId") Long actionUnitId);

    @Query(nativeQuery = true,
            value = "SELECT COUNT(*) > 0 FROM siamois_document WHERE fk_action_unit_id = :actionUnitId AND md5_sum = :hash")
    boolean existsByHashInActionUnit(@Param("actionUnitId") Long actionUnitId, @Param("hash") String hash);

    @Modifying
    @Transactional
    @Query(nativeQuery = true, value = "DELETE FROM phase_document WHERE fk_document_id = :documentId")
    void deletePhaseDocumentLinks(@Param("documentId") Long documentId);

    @Modifying
    @Transactional
    @Query(nativeQuery = true, value = "DELETE FROM container_document WHERE fk_document_id = :documentId")
    void deleteContainerDocumentLinks(@Param("documentId") Long documentId);

    @Modifying
    @Transactional
    @Query(nativeQuery = true, value = "DELETE FROM phase_document WHERE fk_phase_id = :phaseId")
    void deleteAllPhaseDocumentLinksByPhaseId(@Param("phaseId") long phaseId);

    @Modifying
    @Transactional
    @Query(nativeQuery = true, value = "DELETE FROM container_document WHERE fk_container_id = :containerId")
    void deleteAllContainerDocumentLinksByContainerId(@Param("containerId") long containerId);

    /** {@code [full identifier, id]} of the project's recording units: what an imported document may name. */
    @Query("select r.fullIdentifier, r.id from RecordingUnit r where r.actionUnit.id = :projectId")
    List<Object[]> findRecordingUnitIdentifiers(@Param("projectId") Long projectId);

    /** {@code [full identifier, id]} of the project's finds. */
    @Query("select s.fullIdentifier, s.id from Specimen s where s.actionUnit.id = :projectId")
    List<Object[]> findSpecimenIdentifiers(@Param("projectId") Long projectId);

    /** {@code [identifier, id]} of the project's phases. */
    @Query("select p.identifier, p.id from Phase p where p.actionUnit.id = :projectId")
    List<Object[]> findPhaseIdentifiers(@Param("projectId") Long projectId);

    boolean existsByActionUnitIdAndIdentifier(Long actionUnitId, String identifier);

    /**
     * Highest trailing 6-digit counter among project documents whose identifier is exactly
     * {@code prefix_######} (attachment-based naming). Returns {@code null} when none match.
     */
    @Query(
            nativeQuery = true,
            value = "SELECT MAX(CAST(SUBSTRING(d.identifier FROM LENGTH(CAST(:prefix AS TEXT)) + 2) AS INTEGER)) "
                    + "FROM siamois_document d "
                    + "WHERE d.fk_action_unit_id = :actionUnitId "
                    + "AND d.identifier LIKE CONCAT(CAST(:prefix AS TEXT), '\\_%') ESCAPE '\\' "
                    + "AND LENGTH(d.identifier) = LENGTH(CAST(:prefix AS TEXT)) + 7 "
                    + "AND SUBSTRING(d.identifier FROM LENGTH(CAST(:prefix AS TEXT)) + 2) ~ '^[0-9]{6}$'"
    )
    Integer findMaxAttachmentCounter(@Param("actionUnitId") Long actionUnitId, @Param("prefix") String prefix);

    Optional<Document> findByIdentifierAndActionUnitId(String identifier, Long actionUnitId);

    int countByActionUnitId(Long actionUnitId);

    Optional<Document> findFirstByActionUnitIdAndCreationTimeAfterOrderByCreationTimeAsc(Long actionUnitId, java.time.OffsetDateTime createdAt);

    Optional<Document> findFirstByActionUnitIdAndCreationTimeBeforeOrderByCreationTimeDesc(Long actionUnitId, java.time.OffsetDateTime createdAt);

    Optional<Document> findFirstByActionUnitIdOrderByCreationTimeAsc(Long actionUnitId);

    Optional<Document> findFirstByActionUnitIdOrderByCreationTimeDesc(Long actionUnitId);
}
