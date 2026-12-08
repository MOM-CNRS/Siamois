package fr.siamois.domain.services.relation;

import fr.siamois.domain.models.form.config.ConceptState;
import fr.siamois.domain.models.form.config.VocabularyMode;
import fr.siamois.domain.models.form.customfield.vocabulary.CustomFieldConcept;
import fr.siamois.domain.models.relation.RelationDefinition;
import fr.siamois.domain.models.relation.RelationEndKind;
import fr.siamois.domain.models.relation.RelationLink;
import fr.siamois.domain.models.relation.RelationSide;
import fr.siamois.domain.models.vocabulary.Concept;
import fr.siamois.domain.models.vocabulary.FieldVocabularyConfig;
import fr.siamois.domain.services.relation.RelationLinkException.Reason;
import fr.siamois.domain.services.vocabulary.FieldConfigurationService;
import fr.siamois.dto.entity.PersonDTO;
import fr.siamois.infrastructure.database.repositories.relation.RelationDefinitionRepository;
import fr.siamois.infrastructure.database.repositories.relation.RelationLinkQueries;
import fr.siamois.infrastructure.database.repositories.relation.RelationLinkRepository;
import fr.siamois.infrastructure.database.repositories.relation.RelationRuleExclusionRepository;
import fr.siamois.infrastructure.database.repositories.vocabulary.ConceptRepository;
import lombok.RequiredArgsConstructor;
import org.hibernate.Hibernate;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Map;
import java.util.Set;

/**
 * Writes the links of the configurable relations, with the checks of docs/modele-relations.md, §4: the records
 * exist and are within reach, the caller may edit them, both belong to the same institution, the rules of their
 * project (or, for a link between two projects or to a place, of their institution) accept their kinds, and the link
 * breaks no rule (duplicate, single choice, exclusion, cycle).
 * <p>
 * A link is entered from one record, through the field of one side: the source field ("Postérieur à") or the target
 * one, its mirror ("Antérieur à"). It is stored once, from its source to its target; a qualifier picked from the
 * target's side is stored as the concept it is the mirror of. A symmetric pair is stored in one order only.
 */
@Service
@RequiredArgsConstructor
public class RelationLinkService {

    private final RelationDefinitionRepository definitionRepository;
    private final RelationLinkRepository linkRepository;
    private final RelationLinkQueries linkQueries;
    private final RelationRuleExclusionRepository exclusionRepository;
    private final RelationRuleResolver ruleResolver;
    private final RelationEndpointResolver endpointResolver;
    private final RelationWriteAuthorizer authorizer;
    private final ConceptRepository conceptRepository;
    private final FieldConfigurationService fieldConfigurationService;

    /**
     * @param side      the side of the field the link is entered through
     * @param edited    the record being edited, on that side
     * @param other     the record at the other end
     * @param qualifier for a complex relation, the qualifier as the edited record shows it, or null
     */
    public record CreateRequest(Long definitionId, RelationSide side, End edited, End other,
                                @Nullable Long qualifier, boolean uncertain) {
    }

    /** @param side the side of the field the link is edited through */
    public record UpdateRequest(RelationSide side, @Nullable Long qualifier, boolean uncertain) {
    }

    /**
     * Where a link sits: the project both records belong to, when they share one, and their institution. A link with
     * no project (two projects, or a place) obeys the rules of its institution.
     */
    private record Placement(@Nullable Long projectId, long institutionId) {
    }

    /** A record, by kind and id. */
    public record End(RelationEndKind kind, Long id) {
    }

    /** The stored link and the warnings of the rules it breaks without being refused (a cycle through an uncertain link). */
    public record Result(RelationLink link, List<RuleViolation> warnings) {
    }

    @Transactional(rollbackFor = Exception.class)
    public Result create(CreateRequest request, PersonDTO caller, Set<Long> accessibleInstitutionIds) {
        return createWithin(request, caller, accessibleInstitutionIds);
    }

    private Result createWithin(CreateRequest request, PersonDTO caller, Set<Long> accessibleInstitutionIds) {
        RelationDefinition definition = definitionRepository.findById(request.definitionId())
                .orElseThrow(() -> new RelationLinkException(Reason.DEFINITION_NOT_FOUND,
                        "Relation inconnue : " + request.definitionId()));
        RelationEndpoint edited = endpoint(request.edited(), accessibleInstitutionIds);
        RelationEndpoint other = endpoint(request.other(), accessibleInstitutionIds);
        boolean fromTarget = request.side() == RelationSide.TARGET && !definition.isSymmetric();
        RelationEndpoint source = fromTarget ? other : edited;
        RelationEndpoint target = fromTarget ? edited : other;

        if (source.sameRecord(target)) {
            throw new RelationLinkException(Reason.SELF_LINK, "Une fiche ne peut pas être reliée à elle-même");
        }
        Placement place = placementOf(source, target);
        requireCanEdit(edited, caller);
        if (fromTarget) requireCanEdit(source, caller);

        RelationRuleSet rules = rulesIn(definition, place);
        requireCrossProjectAllowed(rules, place, source, target);
        requireAccepted(rules, source, target);
        Concept qualifier = qualifierOf(definition, rules, request.qualifier(), fromTarget, place);

        if (definition.isSymmetric() && source.isAfter(target)) {
            RelationEndpoint swapped = source;
            source = target;
            target = swapped;
        }
        if (rules.needsLock()) lock(rules, place);
        if (definition.isSimple() && linkQueries.linked(definition.getId(), source.kind(), source.id(),
                target.kind(), target.id())) {
            throw duplicate();
        }
        // A complex relation links two records several times, but not twice the same way.
        if (!definition.isSimple() && linkQueries.linkedAs(definition.getId(), source.kind(), source.id(),
                target.kind(), target.id(), idOf(qualifier), null)) {
            throw duplicate();
        }
        List<RuleViolation> warnings = checkRules(rules, place, source, target, request.uncertain());

        RelationLink link = new RelationLink();
        link.setDefinition(definition);
        link.setProjectId(place.projectId());
        link.setInstitutionId(place.institutionId());
        link.setSourceKind(source.kind());
        link.setSourceId(source.id());
        link.setTargetKind(target.kind());
        link.setTargetId(target.id());
        link.setQualifier(qualifier);
        link.setUncertain(request.uncertain());
        link.setSimple(definition.isSimple());
        try {
            return new Result(linkRepository.saveAndFlush(link), warnings);
        } catch (DataIntegrityViolationException e) {
            // The partial unique index caught a duplicate written meanwhile by another transaction.
            throw duplicate();
        }
    }

    /** A link to create from the owner of the field: the record at the other end, its qualifier as the owner reads it. */
    public record Addition(End other, @Nullable Long qualifier, boolean uncertain) {
    }

    /**
     * A link to modify. A qualifier or an uncertainty left out keeps the link's own; {@code qualifier} is read as the
     * owner of the field reads it, like the one a link is created with.
     */
    public record Modification(Long linkId, boolean qualifierGiven, @Nullable Long qualifier,
                               @Nullable Boolean uncertain) {
    }

    /**
     * What a write on a relation field of one record asks, whole: removals, then updates, then additions.
     *
     * @param side the side of the field the owner stands on
     */
    public record Changes(Long definitionId, RelationSide side, End owner, List<Addition> add,
                          List<Modification> update, List<Long> removeLinkIds) {
        public Changes {
            add = List.copyOf(add);
            update = List.copyOf(update);
            removeLinkIds = List.copyOf(removeLinkIds);
        }
    }

    /**
     * Writes the changes of one relation field in one transaction, with the checks of a single link each, and
     * returns the warnings of the rules they break without being refused. Nothing is kept if one is refused.
     */
    @Transactional(rollbackFor = Exception.class)
    public List<RuleViolation> apply(Changes changes, PersonDTO caller, Set<Long> accessibleInstitutionIds) {
        List<RuleViolation> warnings = new ArrayList<>();
        for (Long linkId : changes.removeLinkIds()) {
            deleteWithin(linkId, changes.side(), caller, accessibleInstitutionIds);
        }
        for (Modification change : changes.update()) {
            RelationLink link = linkOf(change.linkId());
            Long qualifier = change.qualifierGiven() ? change.qualifier() : qualifierAsRead(link, changes.side());
            boolean uncertain = change.uncertain() != null ? change.uncertain() : link.isUncertain();
            warnings.addAll(updateWithin(change.linkId(), new UpdateRequest(changes.side(), qualifier, uncertain), caller,
                    accessibleInstitutionIds).warnings());
        }
        for (Addition addition : changes.add()) {
            warnings.addAll(createWithin(new CreateRequest(changes.definitionId(), changes.side(), changes.owner(),
                    addition.other(), addition.qualifier(), addition.uncertain()), caller,
                    accessibleInstitutionIds).warnings());
        }
        return warnings;
    }

    /** The qualifier of a link as the record on one side reads it. */
    private Long qualifierAsRead(RelationLink link, RelationSide side) {
        if (link.getQualifier() == null) return null;
        Long stored = link.getQualifier().getId();
        if (side != RelationSide.TARGET || link.getDefinition().isSymmetric()) return stored;
        return rulesIn(link.getDefinition(), new Placement(link.getProjectId(), link.getInstitutionId()))
                .mirrorOf(stored);
    }

    @Transactional(rollbackFor = Exception.class)
    public Result update(Long linkId, UpdateRequest request, PersonDTO caller, Set<Long> accessibleInstitutionIds) {
        return updateWithin(linkId, request, caller, accessibleInstitutionIds);
    }

    private Result updateWithin(Long linkId, UpdateRequest request, PersonDTO caller, Set<Long> accessibleInstitutionIds) {
        RelationLink link = linkOf(linkId);
        RelationDefinition definition = link.getDefinition();
        RelationEndpoint source = endpoint(new End(link.getSourceKind(), link.getSourceId()), accessibleInstitutionIds);
        RelationEndpoint target = endpoint(new End(link.getTargetKind(), link.getTargetId()), accessibleInstitutionIds);
        boolean fromTarget = request.side() == RelationSide.TARGET && !definition.isSymmetric();
        requireCanEditLink(definition, request.side(), source, target, caller);

        Placement place = new Placement(link.getProjectId(), link.getInstitutionId());
        RelationRuleSet rules = rulesIn(definition, place);
        Concept qualifier = qualifierOf(definition, rules, request.qualifier(), fromTarget, place);
        if (!definition.isSimple() && !Objects.equals(idOf(qualifier), idOf(link.getQualifier()))
                && linkQueries.linkedAs(definition.getId(), link.getSourceKind(), link.getSourceId(),
                link.getTargetKind(), link.getTargetId(), idOf(qualifier), link.getId())) {
            throw duplicate();
        }
        link.setQualifier(qualifier);
        List<RuleViolation> warnings = List.of();
        if (link.isUncertain() && !request.uncertain() && rules.forbidsCycles() && !definition.isSymmetric()) {
            // A cycle this link only took part in as uncertain becomes a refusal once the link is certain.
            lock(rules, place);
            warnings = cycleCheck(rules, place, source, target, false);
        }
        link.setUncertain(request.uncertain());
        return new Result(linkRepository.save(link), warnings);
    }

    @Transactional(rollbackFor = Exception.class)
    public void delete(Long linkId, RelationSide side, PersonDTO caller, Set<Long> accessibleInstitutionIds) {
        deleteWithin(linkId, side, caller, accessibleInstitutionIds);
    }

    private void deleteWithin(Long linkId, RelationSide side, PersonDTO caller, Set<Long> accessibleInstitutionIds) {
        RelationLink link = linkOf(linkId);
        RelationEndpoint source = endpoint(new End(link.getSourceKind(), link.getSourceId()), accessibleInstitutionIds);
        RelationEndpoint target = endpoint(new End(link.getTargetKind(), link.getTargetId()), accessibleInstitutionIds);
        requireCanEditLink(link.getDefinition(), side, source, target, caller);
        linkRepository.delete(link);
    }

    // ---- checks ----

    private RelationEndpoint endpoint(End end, Set<Long> accessibleInstitutionIds) {
        RelationEndpoint endpoint = end == null ? null : endpointResolver.find(end.kind(), end.id()).orElse(null);
        if (endpoint == null || (endpoint.institutionId() != null && accessibleInstitutionIds != null
                && !accessibleInstitutionIds.contains(endpoint.institutionId()))) {
            throw new RelationLinkException(Reason.ENDPOINT_NOT_FOUND, "Fiche introuvable : "
                    + (end == null ? "" : end.kind() + " " + end.id()));
        }
        return endpoint;
    }

    /**
     * Both records belong to one institution, which the link keeps; and to one project when they share one (a place
     * belongs to none).
     */
    private static Placement placementOf(RelationEndpoint source, RelationEndpoint target) {
        if (source.institutionId() == null || !source.institutionId().equals(target.institutionId())) {
            throw new RelationLinkException(Reason.CROSS_PROJECT,
                    "Les deux fiches doivent appartenir à la même institution");
        }
        Long project = source.projectId() != null && source.projectId().equals(target.projectId())
                ? source.projectId() : null;
        return new Placement(project, source.institutionId());
    }

    /** The rules a link of the placement obeys: its project's, else its institution's, else the platform default. */
    private RelationRuleSet rulesIn(RelationDefinition definition, Placement place) {
        return place.projectId() != null
                ? ruleResolver.rulesFor(definition, place.projectId())
                : ruleResolver.rulesForInstitution(definition, place.institutionId());
    }

    /** Two records of two projects are linked only by a relation whose rules accept links between projects. */
    private static void requireCrossProjectAllowed(RelationRuleSet rules, Placement place, RelationEndpoint source,
                                                   RelationEndpoint target) {
        boolean betweenProjects = place.projectId() == null && source.projectId() != null && target.projectId() != null;
        if (betweenProjects && !rules.crossProject()) {
            throw new RelationLinkException(Reason.CROSS_PROJECT,
                    "Cette relation n'accepte pas de lien entre deux projets");
        }
    }

    /**
     * Serializes the writes a check guards: per project, or per institution when the link, or a rule set that
     * accepts links between projects, lets a path cross projects.
     */
    private void lock(RelationRuleSet rules, Placement place) {
        if (place.projectId() == null || rules.crossProject()) {
            linkQueries.lockInstitution(place.institutionId());
        } else {
            linkQueries.lockProject(place.projectId());
        }
    }

    /**
     * Editing an existing link: through the source field, the right to edit the source; through the mirror field,
     * the right to edit both records; for a symmetric relation, whose pair is stored in an order of its own, the
     * right to edit either record.
     */
    private void requireCanEditLink(RelationDefinition definition, RelationSide side, RelationEndpoint source,
                                    RelationEndpoint target, PersonDTO caller) {
        boolean allowed = definition.isSymmetric()
                ? authorizer.canEdit(source, caller) || authorizer.canEdit(target, caller)
                : authorizer.canEdit(source, caller) && (side != RelationSide.TARGET || authorizer.canEdit(target, caller));
        if (!allowed) {
            throw new RelationLinkException(Reason.FORBIDDEN, "Modification non autorisée");
        }
    }

    private void requireCanEdit(RelationEndpoint endpoint, PersonDTO caller) {
        if (!authorizer.canEdit(endpoint, caller)) {
            throw new RelationLinkException(Reason.FORBIDDEN, "Modification non autorisée");
        }
    }

    /** Each end is accepted by its side; a symmetric relation has one field, so either side's kinds will do. */
    private static void requireAccepted(RelationRuleSet rules, RelationEndpoint source, RelationEndpoint target) {
        boolean symmetric = rules.definition().isSymmetric();
        requireAccepted(rules, symmetric ? null : RelationSide.SOURCE, source);
        requireAccepted(rules, symmetric ? null : RelationSide.TARGET, target);
    }

    private static void requireAccepted(RelationRuleSet rules, @Nullable RelationSide side, RelationEndpoint end) {
        Long typeId = end.type() != null ? end.type().getId() : null;
        List<RelationSide> sides = side != null ? List.of(side) : List.of(RelationSide.values());
        if (sides.stream().anyMatch(s -> rules.accepts(s, end.kind(), typeId))) return;
        if (sides.stream().anyMatch(s -> rules.acceptsKind(s, end.kind()))) {
            throw new RelationLinkException(Reason.TYPE_NOT_ALLOWED,
                    "Le type de cette fiche n'est pas accepté de ce côté de la relation");
        }
        throw new RelationLinkException(Reason.KIND_NOT_ALLOWED,
                "Ce genre de fiche n'est pas accepté de ce côté de la relation");
    }

    /**
     * The qualifier to store: none for a simple relation; for a complex one, the source's view of the picked concept,
     * which the qualifier field must offer in the project (as for any answer of that field).
     */
    private Concept qualifierOf(RelationDefinition definition, RelationRuleSet rules, @Nullable Long picked,
                                boolean fromTarget, Placement place) {
        if (picked == null) return null;
        if (definition.isSimple()) {
            throw new RelationLinkException(Reason.INVALID_QUALIFIER, "Une relation simple n'a pas de qualificatif");
        }
        Long stored = fromTarget ? rules.qualifierForMirror(picked) : picked;
        Concept concept = conceptRepository.findById(stored).orElseThrow(() ->
                new RelationLinkException(Reason.INVALID_QUALIFIER, "Qualificatif inconnu : " + stored));
        if (Hibernate.unproxy(definition.getQualifierField()) instanceof CustomFieldConcept field
                && !offered(fieldConfigurationService.describeVocabulary(field, place.projectId(), null), stored)) {
            throw new RelationLinkException(Reason.INVALID_QUALIFIER,
                    "Ce qualificatif n'est pas proposé pour cette relation dans ce projet");
        }
        return concept;
    }

    /** Whether a field's vocabulary in a project offers a concept: the rule the answers of the field follow. */
    private static boolean offered(@Nullable FieldVocabularyConfig vocabulary, Long conceptId) {
        if (vocabulary == null) return true;
        ConceptState state = vocabulary.states().get(conceptId);
        return vocabulary.mode() == VocabularyMode.FROZEN ? state == ConceptState.ENABLED : state != ConceptState.DISABLED;
    }

    /** Blocking violations refuse the write; the warnings come back with the stored link. */
    private List<RuleViolation> checkRules(RelationRuleSet rules, Placement place, RelationEndpoint source,
                                           RelationEndpoint target, boolean uncertain) {
        RelationDefinition definition = rules.definition();
        boolean symmetric = definition.isSymmetric();
        if (symmetric) {
            RelationRuleSet.Limits both = rules.limitsOf(RelationSide.SOURCE);
            requireRoom(definition, both, RelationSide.SOURCE, true, source);
            requireRoom(definition, both, RelationSide.TARGET, true, target);
        } else {
            requireRoom(definition, rules.source(), RelationSide.SOURCE, false, source);
            requireRoom(definition, rules.target(), RelationSide.TARGET, false, target);
        }
        Set<Long> excluded = excludedDefinitions(rules, place);
        if (linkQueries.linkedEitherWay(excluded, source.kind(), source.id(), target.kind(), target.id())) {
            throw refused(new RuleViolation(RuleViolation.Rule.EXCLUSION, true,
                    "Ces deux fiches sont déjà reliées par une relation exclusive de celle-ci", List.of()));
        }
        return rules.forbidsCycles() && !symmetric
                ? cycleCheck(rules, place, source, target, uncertain)
                : List.of();
    }

    /** Refuses a link that would give the record more links through the side than its maximum. */
    private void requireRoom(RelationDefinition definition, RelationRuleSet.Limits limits, RelationSide side,
                             boolean bothSides, RelationEndpoint end) {
        if (!limits.bounded()) return;
        if (limits.full(linkQueries.countAt(definition.getId(), side, bothSides, end.kind(), end.id()))) {
            throw refused(new RuleViolation(RuleViolation.Rule.SINGLE_CHOICE, true, limits.max() == 1
                    ? "Cette fiche a déjà un lien pour cette relation, qui n'en accepte qu'un"
                    : "Cette fiche a déjà " + limits.max() + " liens pour cette relation, le maximum", List.of()));
        }
    }

    /**
     * The definitions this one cannot share a pair with in the project: those its rules exclude, and those whose
     * own rules in the project exclude it, so that an exclusion declared on one side only still holds.
     */
    private Set<Long> excludedDefinitions(RelationRuleSet rules, Placement place) {
        Set<Long> excluded = new HashSet<>(rules.excludedDefinitionIds());
        Long definitionId = rules.definition().getId();
        for (Long otherId : exclusionRepository.findDefinitionsExcluding(definitionId)) {
            if (excluded.contains(otherId) || otherId.equals(definitionId)) continue;
            definitionRepository.findById(otherId)
                    .map(other -> rulesIn(other, place))
                    .filter(otherRules -> otherRules.excludedDefinitionIds().contains(definitionId))
                    .ifPresent(otherRules -> excluded.add(otherId));
        }
        return excluded;
    }

    /**
     * Adding source → target closes a cycle when the target already leads to the source. Refused when the new link
     * and a path back are all certain; a warning when only uncertain links close it.
     */
    private boolean closesLoop(Set<Long> hierarchy, long definitionId, RelationEndpoint source, RelationEndpoint target,
                               boolean certainOnly) {
        return hierarchy.isEmpty()
                ? linkQueries.reaches(definitionId, target.kind(), target.id(), source.kind(), source.id(), certainOnly)
                : linkQueries.reachedFromUpward(hierarchy, source.kind(), source.id(), target.kind(), target.id(), certainOnly);
    }

    /** Every simple hierarchical definition when this one is hierarchical (itself included), else none. */
    private Set<Long> hierarchicalDefinitions(RelationRuleSet rules) {
        if (!rules.definition().isHierarchical()) return Set.of();
        Set<Long> ids = new HashSet<>();
        ids.add(rules.definition().getId());
        for (RelationDefinition other : definitionRepository.findAll()) {
            if (other.isHierarchical() && other.isSimple()) ids.add(other.getId());
        }
        return ids;
    }

    private List<RuleViolation> cycleCheck(RelationRuleSet rules, Placement place, RelationEndpoint source,
                                           RelationEndpoint target, boolean uncertain) {
        long definitionId = rules.definition().getId();
        // A hierarchy has few parents and possibly thousands of descendants: ask the loop question upward.
        // The hierarchy is one, whichever fields declare it: a loop through any hierarchical definition is a loop.
        Set<Long> hierarchy = hierarchicalDefinitions(rules);
        Set<Long> walked = hierarchy.isEmpty() ? Set.of(definitionId) : hierarchy;
        if (!uncertain && closesLoop(hierarchy, definitionId, source, target, true)) {
            throw refused(new RuleViolation(RuleViolation.Rule.NO_CYCLE, true, "Ce lien créerait une boucle",
                    pathBetween(walked, place, target, source, true)));
        }
        if (closesLoop(hierarchy, definitionId, source, target, false)) {
            return List.of(new RuleViolation(RuleViolation.Rule.NO_CYCLE, false,
                    "Ce lien crée une boucle, qui passe par un lien incertain",
                    pathBetween(walked, place, target, source, false)));
        }
        return List.of();
    }

    /** One shortest path of links from one record to another, for the message of a cycle (breadth first). */
    private List<Long> pathBetween(Set<Long> definitionIds, Placement place, RelationEndpoint from, RelationEndpoint to,
                                   boolean certainOnly) {
        Map<String, List<RelationLink>> outgoing = outgoingLinks(definitionIds, place, certainOnly);
        String goal = key(to.kind(), to.id());
        Map<String, RelationLink> reachedBy = new HashMap<>();
        Set<String> visited = new LinkedHashSet<>();
        Deque<String> queue = new ArrayDeque<>();
        String start = key(from.kind(), from.id());
        queue.add(start);
        visited.add(start);
        while (!queue.isEmpty()) {
            String current = queue.poll();
            if (current.equals(goal)) break;
            for (RelationLink link : outgoing.getOrDefault(current, List.of())) {
                String next = key(link.getTargetKind(), link.getTargetId());
                if (visited.add(next)) {
                    reachedBy.put(next, link);
                    queue.add(next);
                }
            }
        }
        List<Long> path = new ArrayList<>();
        RelationLink step = reachedBy.get(goal);
        while (step != null) {
            path.add(0, step.getId());
            step = reachedBy.get(key(step.getSourceKind(), step.getSourceId()));
        }
        return path;
    }

    /** The links of the definitions in the institution, by their source (the uncertain ones left out when asked). */
    private Map<String, List<RelationLink>> outgoingLinks(Set<Long> definitionIds, Placement place, boolean certainOnly) {
        Map<String, List<RelationLink>> outgoing = new HashMap<>();
        for (Long definitionId : definitionIds) {
            for (RelationLink link : linkRepository.findOfInstitution(definitionId, place.institutionId())) {
                if (certainOnly && link.isUncertain()) continue;
                outgoing.computeIfAbsent(key(link.getSourceKind(), link.getSourceId()), k -> new ArrayList<>()).add(link);
            }
        }
        return outgoing;
    }

    private static String key(RelationEndKind kind, Long id) {
        return kind.name() + ':' + id;
    }

    private RelationLink linkOf(Long linkId) {
        return linkRepository.findById(linkId).orElseThrow(() ->
                new RelationLinkException(Reason.LINK_NOT_FOUND, "Lien introuvable : " + linkId));
    }

    private static Long idOf(@Nullable Concept concept) {
        return concept == null ? null : concept.getId();
    }

    private static RelationLinkException duplicate() {
        return new RelationLinkException(Reason.DUPLICATE, "Ces deux fiches sont déjà reliées par cette relation");
    }

    private static RelationLinkException refused(RuleViolation violation) {
        return new RelationLinkException(Reason.RULE_VIOLATION, violation.message(), List.of(violation));
    }
}
