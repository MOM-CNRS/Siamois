package fr.siamois.infrastructure.database.repositories.vocabulary;

import fr.siamois.domain.models.vocabulary.Concept;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.CrudRepository;
import org.springframework.data.repository.history.RevisionRepository;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface ConceptRepository extends CrudRepository<Concept, Long>, RevisionRepository<Concept, Long, Long> {

    /**
     * Find a concept by its external ids.
     * @param idt The ID of the external vocabulary
     * @param idc The ID of the concept in the external vocabulary
     * @return An optional containing the concept if found
     */
    @Query(
            "SELECT c FROM Concept c " +
                    "JOIN c.vocabulary v " +
                    "WHERE LOWER(v.externalVocabularyId) = LOWER(:idt) AND LOWER(c.externalId) = LOWER(:idc)"
    )
    Optional<Concept> findConceptByExternalIdIgnoreCase(String idt, String idc);

    /**
     * Bulk variant of {@link #findConceptByExternalIdIgnoreCase} — one query per distinct vocabulary
     * rather than one per concept. Callers should lowercase {@code lowerIdcs} themselves.
     */
    @Query(
            "SELECT c FROM Concept c " +
                    "JOIN c.vocabulary v " +
                    "WHERE LOWER(v.externalVocabularyId) = LOWER(:idt) AND LOWER(c.externalId) IN (:lowerIdcs)"
    )
    List<Concept> findAllByExternalVocabularyIdIgnoreCaseAndExternalIdIgnoreCaseIn(String idt, Collection<String> lowerIdcs);


    @Query(
            nativeQuery = true,
            value = "SELECT DISTINCT c.* "+
                    "FROM action_unit su "+
                    "LEFT JOIN concept c ON su.fk_type = c.concept_id "+
                    "WHERE su.fk_institution_id = :institutionId"
    )
    List<Concept> findAllByActionUnitOfInstitution(@Param("institutionId") Long institutionId);

    /**
     * Finds concepts whose pref or alt label exactly matches (case-insensitive, accent-sensitive) the
     * given label, within the subtree of a field's configured root concept — including the root
     * concept itself, whose own label isn't tagged with fk_field_parent_concept_id pointing to itself
     * (only its descendants are), so it needs a separate match on the concept id.
     * @param fieldConceptId The id of the field's root concept (from ConceptFieldConfig)
     * @param lang The language code of the label
     * @param label The label to match exactly (case-insensitive, accent-sensitive)
     * @return All concepts matching the label — callers should treat anything other than exactly one as an error
     */
    @Query(
            nativeQuery = true,
            value = "SELECT DISTINCT c.* FROM concept c " +
                    "JOIN concept_label cl ON cl.fk_concept_id = c.concept_id " +
                    "WHERE (cl.fk_field_parent_concept_id = :fieldConceptId OR c.concept_id = :fieldConceptId) " +
                    "AND cl.lang_code = :lang " +
                    "AND NOT c.is_deleted " +
                    "AND cl.label ILIKE :label"
    )
    List<Concept> findAllByFieldContextAndExactLabel(Long fieldConceptId, String lang, String label);

    /**
     * Same match among the descendants of a branch read from another thesaurus: its labels are not tagged with a
     * field, only the hierarchy says they belong to it.
     */
    @Query(
            nativeQuery = true,
            value = "SELECT DISTINCT c.* FROM concept c " +
                    "JOIN concept_label cl ON cl.fk_concept_id = c.concept_id " +
                    "WHERE c.concept_id = ANY(concept_branch_concept_ids(:topTermId)) " +
                    "AND cl.lang_code = :lang " +
                    "AND NOT c.is_deleted " +
                    "AND cl.label ILIKE :label"
    )
    List<Concept> findAllInBranchByExactLabel(Long topTermId, String lang, String label);

    /**
     * Idempotently records a {@code skos:related} link between two concepts. Thesaurus subtrees can
     * overlap across field configs and syncs, so the same pair may be processed more than once across
     * separate transactions — {@code ON CONFLICT DO NOTHING} avoids a {@code concept_related_pkey}
     * violation in that case.
     */
    @Modifying
    @Query(
            nativeQuery = true,
            value = "INSERT INTO concept_related (fk_concept_id, fk_related_concept_id) " +
                    "VALUES (:conceptId, :relatedConceptId) ON CONFLICT DO NOTHING"
    )
    void addRelatedConceptIfAbsent(@Param("conceptId") Long conceptId, @Param("relatedConceptId") Long relatedConceptId);

    /**
     * Bulk variant of {@link #addRelatedConceptIfAbsent} : the pair at index {@code i} of both arrays is
     * one link. One statement for a whole import — a native query flushes the persistence context, so
     * running one per link re-checked every entity the import had loaded, once per link.
     */
    @Modifying
    @Query(
            nativeQuery = true,
            value = "INSERT INTO concept_related (fk_concept_id, fk_related_concept_id) " +
                    "SELECT * FROM unnest(CAST(:conceptIds AS bigint[]), CAST(:relatedConceptIds AS bigint[])) " +
                    "ON CONFLICT DO NOTHING"
    )
    void addRelatedConceptsIfAbsent(@Param("conceptIds") Long[] conceptIds, @Param("relatedConceptIds") Long[] relatedConceptIds);

    Optional<Concept> findByUri(String uri);

    /**
     * The concepts related to the given concept that are still stubs : rows created for a
     * {@code skos:related} link without ever being fetched from the thesaurus, so they carry a URI but
     * no label.
     *
     * @param conceptId the concept whose related concepts to look at
     * @return the related concepts left to load, empty once they all have been
     */
    @Query("SELECT r FROM Concept c " +
            "JOIN c.relatedConcepts r " +
            "WHERE c.id = :conceptId AND r.isLoaded = FALSE AND r.uri IS NOT NULL")
    List<Concept> findUnloadedRelatedConceptsOf(@Param("conceptId") Long conceptId);

    /**
     * Whether {@code relatedConceptId} is among the concepts related to {@code conceptId} — the same
     * direction the dependent-list autocomplete reads ({@code concept_autocomplete_related}).
     */
    @Query(
            nativeQuery = true,
            value = "SELECT EXISTS (SELECT 1 FROM concept_related " +
                    "WHERE fk_concept_id = :conceptId AND fk_related_concept_id = :relatedConceptId)"
    )
    boolean isRelated(@Param("conceptId") Long conceptId, @Param("relatedConceptId") Long relatedConceptId);

    /** The types configured on a table of a project that bear this label, whatever thesaurus each comes from. */
    @Query(nativeQuery = true, value = """
            SELECT c.* FROM concept c
            WHERE c.concept_id IN (SELECT f.fk_value_concept_id FROM form_config f
                                   JOIN concept_label l ON l.fk_concept_id = f.fk_value_concept_id
                                   WHERE f.fk_action_unit_id = :actionUnitId AND f.configured_table = :table
                                     AND l.lang_code = :lang AND l.label = :label)
            """)
    List<Concept> findProjectTypesByExactLabel(@Param("actionUnitId") Long actionUnitId, @Param("table") String table,
                                               @Param("lang") String lang, @Param("label") String label);
}
