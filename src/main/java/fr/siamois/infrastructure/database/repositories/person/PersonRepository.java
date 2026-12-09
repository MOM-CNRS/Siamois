package fr.siamois.infrastructure.database.repositories.person;

import fr.siamois.domain.models.auth.Person;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;

@Repository
public interface PersonRepository extends JpaRepository<Person, Long>, JpaSpecificationExecutor<Person> {

    Optional<Person> findByUsernameIgnoreCase(String username);

    /** Broad prefetch by firstname only — callers narrow to an exact (name, lastname) pair themselves. */
    List<Person> findAllByNameIgnoreCaseIn(Collection<String> names);


    /**
     * Persons created from their name only, still awaiting the creation of their account (a pending person
     * without registration token), whose first and last names are the given ones, ignoring case and accents.
     *
     * @param firstName     the first name, trimmed
     * @param lastName      the last name, trimmed
     * @param institutionId when not null, only the persons holding a profile of this institution
     * @return the matching persons, oldest first
     */
    @Query(
            nativeQuery = true,
            value = """
                    SELECT p.*
                    FROM person p
                             JOIN pending_person pp ON pp.fk_person_id = p.person_id
                    WHERE pp.register_token IS NULL
                      AND LOWER(public.unaccent(TRIM(COALESCE(p.name, '')))) = LOWER(public.unaccent(CAST(:firstName AS TEXT)))
                      AND LOWER(public.unaccent(TRIM(COALESCE(p.lastname, '')))) = LOWER(public.unaccent(CAST(:lastName AS TEXT)))
                      AND (CAST(:institutionId AS BIGINT) IS NULL OR EXISTS (
                            SELECT 1
                            FROM person_profile_assignment ppa
                                     JOIN profile prof ON prof.profile_id = ppa.fk_profile_id
                            WHERE ppa.fk_person_id = p.person_id
                              AND prof.fk_institution_id = CAST(:institutionId AS BIGINT)))
                    ORDER BY p.person_id
                    """
    )
    List<Person> findAwaitingAccountByName(@Param("firstName") String firstName,
                                           @Param("lastName") String lastName,
                                           @Param("institutionId") Long institutionId);

    @Query(
            nativeQuery = true,
            value = "SELECT DISTINCT p.* " +
            "FROM person p " +
            "JOIN spatial_unit su ON su.fk_created_by = p.person_id " +
                    "WHERE su.fk_institution_id = :institutionId"
    )
    List<Person> findAllAuthorsOfSpatialUnitByInstitution(Long institutionId);

    @Query(
            nativeQuery = true,
            value = "SELECT DISTINCT p.* " +
                    "FROM person p " +
                    "JOIN action_unit au ON au.fk_created_by = p.person_id " +
                    "WHERE au.fk_institution_id = :institutionId"
    )
    List<Person> findAllAuthorsOfActionUnitByInstitution(Long institutionId);

    /**
     * The persons of this first and last name who hold a profile of the institution, ignoring case and accents:
     * the only persons a name found in an import may designate, whatever else exists on the platform.
     *
     * @param firstName     the first name, trimmed
     * @param lastName      the last name, trimmed
     * @param institutionId the institution the import runs in
     * @return the matching persons, oldest first
     */
    @Query(
            nativeQuery = true,
            value = """
                    SELECT p.*
                    FROM person p
                    WHERE LOWER(public.unaccent(TRIM(COALESCE(p.name, '')))) = LOWER(public.unaccent(TRIM(CAST(:firstName AS TEXT))))
                      AND LOWER(public.unaccent(TRIM(COALESCE(p.lastname, '')))) = LOWER(public.unaccent(TRIM(CAST(:lastName AS TEXT))))
                      AND EXISTS (
                            SELECT 1
                            FROM person_profile_assignment ppa
                                     JOIN profile prof ON prof.profile_id = ppa.fk_profile_id
                            WHERE ppa.fk_person_id = p.person_id
                              AND prof.fk_institution_id = :institutionId)
                    ORDER BY p.person_id
                    """
    )
    List<Person> findAllByNameInInstitution(@Param("firstName") String firstName,
                                            @Param("lastName") String lastName,
                                            @Param("institutionId") Long institutionId);

    /**
     * The person of this e-mail address who holds a profile of the institution.
     *
     * @param email         the address, ignoring case
     * @param institutionId the institution the import runs in
     * @return the person, or empty when the address belongs to no member of the institution
     */
    @Query("""
            SELECT p FROM Person p
            WHERE LOWER(p.email) = LOWER(:email)
              AND EXISTS (SELECT 1 FROM PersonProfileAssignment a JOIN a.profile prof
                          WHERE a.person = p AND prof.institution.id = :institutionId)
            """)
    Optional<Person> findByEmailInInstitution(@Param("email") String email,
                                              @Param("institutionId") Long institutionId);

    Optional<Person> findById(long id);

    Optional<Person> findByEmailIgnoreCase(String email);

    Optional<Person> findByNameIgnoreCaseAndLastnameIgnoreCase(String name, String lastname);

    @Query(
            nativeQuery = true,
            value = "SELECT p.* FROM person p " +
                    "WHERE p.mail LIKE CONCAT('%', :input, '%') " +
                    "ORDER BY similarity(p.mail, :input) DESC " +
                    "LIMIT 10"
    )
    Set<Person> findClosestByEmailLimit10(String input);

    @Query(
            nativeQuery = true,
            value = "SELECT p.* FROM person p " +
                    "WHERE p.username LIKE CONCAT('%', :input, '%') " +
                    "ORDER BY similarity(p.username, :input) DESC " +
                    "LIMIT 10"
    )
    Set<Person> findClosestByUsernameLimit10(String input);

    @Query(
            nativeQuery = true,
            value = "SELECT p.* FROM person p " +
                    "WHERE p.name ILIKE CONCAT('%', :input, '%') " +
                    "OR p.lastname ILIKE CONCAT('%', :input, '%') " +
                    "OR CONCAT(p.name, ' ', p.lastname) ILIKE CONCAT('%', :input, '%') " +
                    "ORDER BY similarity(CONCAT(p.name, ' ', p.lastname), :input) DESC " +
                    "LIMIT 10"
    )
    Set<Person> findClosestByNameLimit10(String input);

    @Query("""
            SELECT COUNT(DISTINCT p.id)
            FROM PersonProfileAssignment a
            JOIN a.person p
            JOIN a.profile prof
            WHERE prof.institution.id = :institutionId AND prof.actionUnit IS NULL
            """)
    long countPersonsInInstitution(Long institutionId);

    /**
     * Bulk version of {@link #countPersonsInInstitution} : member count per institution, in one query
     * instead of one per institution — used to render an institution list page's member count column
     * without an N+1. Counts the same population as {@code findAllAssignmentsByInstitutionId} (the
     * institution's Members page): organisation-scoped assignments only ({@code actionUnit IS NULL}) —
     * project-scoped profiles are excluded even though they also carry the institution's id, so a
     * project-only member isn't counted as an institution member here either.
     */
    @Query("""
            SELECT prof.institution.id, COUNT(DISTINCT p.id)
            FROM PersonProfileAssignment a
            JOIN a.person p
            JOIN a.profile prof
            WHERE prof.institution.id IN :institutionIds AND prof.actionUnit IS NULL
            GROUP BY prof.institution.id
            """)
    List<Object[]> countPersonsByInstitutionIds(@Param("institutionIds") Collection<Long> institutionIds);

    /**
     * Personnes rattachées à une institution, c'est-à-dire ayant au moins un profil
     * (ORGANISATION ou PROJECT) rattaché à cette institution.
     */
    @Query(
            value = """
                    SELECT DISTINCT p.*
                    FROM person p
                             JOIN person_profile_assignment ppa ON ppa.fk_person_id = p.person_id
                             JOIN profile prof ON prof.profile_id = ppa.fk_profile_id
                    WHERE prof.fk_institution_id = :institutionId
                      AND (CAST(:search AS TEXT) IS NULL
                        OR LOWER(COALESCE(p.name, '')) LIKE LOWER(CONCAT('%', CAST(:search AS TEXT), '%'))
                        OR LOWER(COALESCE(p.lastname, '')) LIKE LOWER(CONCAT('%', CAST(:search AS TEXT), '%'))
                        OR LOWER(p.mail) LIKE LOWER(CONCAT('%', CAST(:search AS TEXT), '%'))
                        OR LOWER(CAST(p.username AS TEXT)) LIKE LOWER(CONCAT('%', CAST(:search AS TEXT), '%')))
                    ORDER BY p.lastname NULLS LAST, p.name NULLS LAST, p.person_id ASC
                    """,
            nativeQuery = true)
    List<Person> findAllInInstitution(@Param("institutionId") Long institutionId, @Param("search") String search);

    @Query("""
            SELECT DISTINCT p
            FROM PersonProfileAssignment a
            JOIN a.person p
            JOIN a.profile prof
            WHERE prof.institution.id = :id
              AND prof.code = fr.siamois.domain.models.permissions.ProfileConstants.ORGANIZATION_MANAGER
            """)
    Set<Person> findManagersOfInstitution(@Param("id") Long institutionId);

    @Modifying
    @Query("UPDATE Person p SET p.password = :password, p.passToModify = false WHERE p.id = :id")
    int updatePasswordById(@Param("id") Long id,
                           @Param("password") String password);

    @Modifying
    @Query("UPDATE Person p SET p.email = :email, p.mailVerified = true WHERE p.id = :id")
    int updateEmailById(@Param("id") Long id,
                        @Param("email") String email);

    @Modifying
    @Query("UPDATE Person p SET p.mailVerified = true WHERE p.id = :id")
    int markMailVerifiedById(@Param("id") Long id);

    /** How many accounts were created through the given invitation link. */
    long countByInvitationLinkId(Long invitationLinkId);

    /** Same count for several links at once, as (link id, count) rows; links without account are absent. */
    @Query("SELECT p.invitationLink.id, COUNT(p) FROM Person p WHERE p.invitationLink.id IN :linkIds GROUP BY p.invitationLink.id")
    List<Object[]> countByInvitationLinkIds(@Param("linkIds") Collection<Long> linkIds);
}
