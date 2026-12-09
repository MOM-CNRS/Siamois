package fr.siamois.infrastructure.database.initializer.seeder;

import fr.siamois.domain.models.auth.Person;
import fr.siamois.domain.models.auth.pending.PendingPerson;
import fr.siamois.domain.models.institution.Institution;
import fr.siamois.domain.services.permissions.PersonProfileAssignmentService;
import fr.siamois.infrastructure.database.repositories.person.PendingPersonRepository;
import fr.siamois.infrastructure.database.repositories.person.PersonRepository;
import fr.siamois.infrastructure.dataimport.ImportSchema;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;

import java.util.*;

@Service
@RequiredArgsConstructor
public class PersonSeeder {
    public static final String INST = "#inst:";
    private static final int OPAQUE_USERNAME_LENGTH = 24;
    private final PersonRepository personRepository;
    private final PersonProfileAssignmentService personProfileAssignmentService;
    private final PendingPersonRepository pendingPersonRepository;
    private final BCryptPasswordEncoder passwordEncoder;

    public record PersonSpec(String email, String name, String lastname, String username) {
    }

    /**
     * Finds a person by their email address (case-insensitive) or returns null if not found.
     *
     * @param email the email address
     * @return the Person found, or null
     */
    public Person findPersonOrReturnNull(String email) {
        return personRepository
                .findByEmailIgnoreCase(email)
                .orElse(null);
    }

    /**
     * Finds a person by their email address or throws an {@link IllegalStateException}.
     *
     * @param email the email address
     * @return the Person found
     */
    public Person findPersonOrThrow(String email) {
        Person p = findPersonOrReturnNull(email);
        if (p == null) {
            throw new IllegalStateException("Person " + email + " introuvable");
        }
        return p;
    }

    /**
     * Finds or creates a person from a "Firstname Lastname" or email string.
     * <p>
     * Organizations are watertight: with an institution, only the persons holding a profile of that institution
     * are looked at, and one that is not found is created there, without account (see
     * {@link #createAwaitingAccount}). Whoever exists in another organization is never found, reused or
     * attached. Without an institution the search is platform-wide: only the demo dataset runs that way.
     *
     * @param nameLastName "Firstname Lastname" or email string
     * @param institution the institution the person is named in, or null
     * @return the found or newly created {@link Person}
     */
    public Person findOrCreatePerson(String nameLastName, Institution institution) {
        if (nameLastName == null || nameLastName.isBlank()) {
            throw new IllegalArgumentException("Nom/Prénom incorrect: " + nameLastName);
        }
        String trimmed = nameLastName.trim();
        if (!scoped(institution) || isSystemName(trimmed)) {
            return trimmed.contains("@") ? findOrCreatePersonFromEmail(trimmed) : findOrCreatePersonFromName(trimmed);
        }
        if (trimmed.contains("@")) {
            Person member = personRepository.findByEmailInInstitution(trimmed, institution.getId()).orElse(null);
            if (member != null) {
                return member;
            }
            String username = trimmed.substring(0, trimmed.indexOf('@'));
            int dot = username.indexOf('.');
            boolean dotted = dot >= 1 && dot < username.length() - 1;
            String firstname = capitalize(dotted ? username.substring(0, dot) : username);
            String lastname = capitalize(dotted ? username.substring(dot + 1) : username);
            return resolveInInstitution(firstname, lastname, trimmed, institution);
        }
        int lastSpace = trimmed.lastIndexOf(' ');
        if (lastSpace < 1) {
            throw new IllegalArgumentException("Nom/Prénom incorrect: " + nameLastName);
        }
        return resolveInInstitution(trimmed.substring(0, lastSpace).trim(), trimmed.substring(lastSpace + 1).trim(),
                null, institution);
    }

    /**
     * Same as {@link #findOrCreatePerson} when the first and last names are already told apart: the
     * homonym of the institution, or a new person without account created there.
     */
    public Person findOrCreateByName(String firstname, String lastname, Institution institution) {
        if (!scoped(institution) || isSystemName(firstname + " " + lastname)) {
            Person resolved = getOrCreatePerson(null, firstname, lastname,
                    firstname.replaceAll("\\s+", "") + "." + lastname.replaceAll("\\s+", ""));
            if (institution != null) {
                ensureMemberOfInstitution(resolved, institution);
            }
            return resolved;
        }
        return resolveInInstitution(firstname.trim(), lastname.trim(), null, institution);
    }

    /** An organization is told apart by its id: without one there is nothing to be watertight about. */
    private static boolean scoped(Institution institution) {
        return institution != null && institution.getId() != null;
    }

    /** The platform's own actor, not a member of any organization: found wherever an import runs. */
    private static boolean isSystemName(String name) {
        return ImportSchema.SIAMOIS_SYSTEM.equalsIgnoreCase(name.trim());
    }

    /**
     * The member of the institution that the e-mail (when given) or else the first and last names designate;
     * when there is none, a new person awaiting an account. Several homonyms: the oldest.
     */
    private Person resolveInInstitution(String firstname, String lastname, String email, Institution institution) {
        if (email != null) {
            Person byEmail = personRepository.findByEmailInInstitution(email, institution.getId()).orElse(null);
            if (byEmail != null) {
                return byEmail;
            }
        }
        List<Person> homonyms = personRepository.findAllByNameInInstitution(firstname, lastname, institution.getId());
        if (!homonyms.isEmpty()) {
            return homonyms.get(0);
        }
        return createAwaitingAccount(firstname, lastname, email, institution);
    }

    /**
     * Creates, in the institution, a person named in a file: disabled, with no account — a random password
     * nobody knows and a username that tells nothing about whoever may share their name elsewhere —
     * recorded as awaiting an account, so that a manager can give them one later without losing what names
     * them. They are a member of the institution (so that it finds them again) and of no project. The address
     * a file gives is kept unless another person already holds it, which stays unsaid.
     */
    private Person createAwaitingAccount(String firstname, String lastname, String email, Institution institution) {
        Person person = new Person();
        person.setName(truncated(firstname));
        person.setLastname(truncated(lastname));
        person.setUsername("p" + UUID.randomUUID().toString().replace("-", "").substring(0, OPAQUE_USERNAME_LENGTH));
        person.setPassword(passwordEncoder.encode(UUID.randomUUID().toString()));
        person.setEnabled(false);
        if (email != null && personRepository.findByEmailIgnoreCase(email).isEmpty()) {
            person.setEmail(email);
        }
        Person saved = personRepository.save(person);
        pendingPersonRepository.save(PendingPerson.awaitingAccountOf(saved));
        ensureMemberOfInstitution(saved, institution);
        return saved;
    }

    private static String truncated(String name) {
        return name.length() <= Person.NAME_MAX_LENGTH ? name : name.substring(0, Person.NAME_MAX_LENGTH);
    }

    private Person findOrCreatePersonFromEmail(String email) {
        Person existing = findPersonOrReturnNull(email);
        if (existing != null) {
            return existing;
        }
        String username = email.substring(0, email.indexOf('@'));
        String firstname;
        String lastname;
        int dot = username.indexOf('.');
        if (dot >= 1 && dot < username.length() - 1) {
            firstname = capitalize(username.substring(0, dot));
            lastname = capitalize(username.substring(dot + 1));
        } else {
            firstname = username;
            lastname = username;
        }
        return getOrCreatePerson(email, firstname, lastname, username);
    }

    private Person findOrCreatePersonFromName(String nameLastName) {
        int lastSpace = nameLastName.lastIndexOf(' ');
        if (lastSpace < 1) {
            throw new IllegalArgumentException("Nom/Prénom incorrect: " + nameLastName);
        }
        String firstname = nameLastName.substring(0, lastSpace).trim();
        String lastname = nameLastName.substring(lastSpace + 1).trim();
        String username = firstname.replaceAll("\\s+", "") + "." + lastname;
        return getOrCreatePerson(null, firstname, lastname, username);
    }

    private static String capitalize(String str) {
        if (str == null || str.isEmpty()) return str;
        return Character.toUpperCase(str.charAt(0)) + str.substring(1);
    }

    private Person getOrCreatePerson(String email, String name, String lastname, String username) {
        if (email != null && !email.isBlank()) {
            Person byEmail = personRepository.findByEmailIgnoreCase(email).orElse(null);
            if (byEmail != null) {
                return byEmail;
            }
        }
        Person authorGetOrCreated = personRepository
                .findByNameIgnoreCaseAndLastnameIgnoreCase(name, lastname)
                .orElse(null);
        if (authorGetOrCreated != null) {
            return authorGetOrCreated;
        } else {
            authorGetOrCreated = new Person();
            authorGetOrCreated.setEmail(email);
            authorGetOrCreated.setUsername(determineAvailableUsername(username));
            authorGetOrCreated.setName(name);
            authorGetOrCreated.setLastname(lastname);
            authorGetOrCreated.setPassword(passwordEncoder.encode(UUID.randomUUID().toString()));
            authorGetOrCreated = personRepository.save(authorGetOrCreated);
        }
        return authorGetOrCreated;
    }

    private String determineAvailableUsername(String baseUsername) {
        String candidate = baseUsername;
        if (candidate.length() > Person.USERNAME_MAX_LENGTH) {
            candidate = candidate.substring(0, Person.USERNAME_MAX_LENGTH);
        }
        if (personRepository.findByUsernameIgnoreCase(candidate).isEmpty()) {
            return candidate;
        }
        for (int suffix = 1; suffix < 1000; suffix++) {
            String suffixStr = String.valueOf(suffix);
            int maxBaseLen = Person.USERNAME_MAX_LENGTH - suffixStr.length();
            String prefix = candidate.length() > maxBaseLen ? candidate.substring(0, maxBaseLen) : candidate;
            String attempt = prefix + suffixStr;
            if (personRepository.findByUsernameIgnoreCase(attempt).isEmpty()) {
                return attempt;
            }
        }
        return candidate;
    }

    /**
     * Ensures that the person is assigned the organization member profile of the institution,
     * unless the person represents a system account.
     *
     * @param person the person to add
     * @param institution the institution
     */
    public void ensureMemberOfInstitution(Person person, Institution institution) {
        if (person == null || institution == null || person.getId() == null || institution.getId() == null) {
            return;
        }
        if (isSystemPerson(person)) {
            return;
        }
        personProfileAssignmentService.assignOrganizationMemberProfile(institution, person);
    }

    private boolean isSystemPerson(Person person) {
        if (person == null) return true;
        if (ImportSchema.SIAMOIS_SYSTEM.equalsIgnoreCase(person.getUsername())) return true;
        if ("siamois.system".equalsIgnoreCase(person.getUsername())) return true;
        if ("siamois".equalsIgnoreCase(person.getName()) && "system".equalsIgnoreCase(person.getLastname())) return true;
        return person.getEmail() != null && ImportSchema.SIAMOIS_SYSTEM.equalsIgnoreCase(person.getEmail());
    }

    public Person resolveCached(Map<String, Person> cache, String nameLastName) {
        return resolveCached(cache, nameLastName, null);
    }

    /**
     * The person a name or an address designates in the institution, remembered in the cache under the
     * institution's key: a person found for one organization is never handed out for another.
     *
     * @param cache         what a seed already resolved
     * @param nameLastName  "Firstname Lastname" or an e-mail address
     * @param institution   the institution the person is named in, or null
     * @return the person, or null when the text names nobody
     */
    public Person resolveCached(Map<String, Person> cache, String nameLastName, Institution institution) {
        String key = normalizeKey(nameLastName);
        if (key == null) return null;

        String slot = scoped(institution) && !isSystemName(nameLastName) ? key + INST + institution.getId() : key;
        Person cached = cache.get(slot);
        if (cached != null) return cached;

        Person resolved = findOrCreatePerson(nameLastName, institution);
        cache.put(slot, resolved);
        return resolved;
    }

    private String normalizeKey(String nameLastName) {
        if (nameLastName == null || nameLastName.isBlank()) return null;
        String trimmed = nameLastName.trim();
        if (trimmed.contains("@")) return trimmed.toLowerCase();
        int lastSpace = trimmed.lastIndexOf(' ');
        if (lastSpace < 1) return null;
        return cacheKey(trimmed.substring(0, lastSpace).trim(), trimmed.substring(lastSpace + 1).trim());
    }

    private String cacheKey(String name, String lastname) {
        return name.toLowerCase() + "|" + lastname.toLowerCase();
    }

    /**
     * Seeds persons from a list of specs.
     *
     * @param specs the person specs to insert or retrieve
     * @return map of email to Person
     */
    public Map<String, Person> seed(List<PersonSpec> specs) {
        Map<String, Person> result = new HashMap<>();
        for (int i = 0; i < specs.size(); i++) {
            var s = specs.get(i);
            try {
                result.put(s.email, getOrCreatePerson(s.email, s.name, s.lastname, s.username));
            } catch (Exception e) {
                throw new IllegalStateException(
                        "[Personne ligne " + (i + 1) + "] '" + s.email + "' : " + e.getMessage(), e);
            }
        }
        return result;
    }
}
