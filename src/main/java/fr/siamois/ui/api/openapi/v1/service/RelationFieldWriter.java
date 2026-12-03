package fr.siamois.ui.api.openapi.v1.service;

import fr.siamois.domain.models.form.customfield.CustomField;
import fr.siamois.domain.models.form.customfield.CustomFieldRelation;
import fr.siamois.domain.models.relation.RelationDefinition;
import fr.siamois.domain.models.relation.RelationEndKind;
import fr.siamois.domain.models.relation.RelationLink;
import fr.siamois.domain.models.relation.RelationSide;
import fr.siamois.domain.services.relation.RelationLinkService;
import fr.siamois.domain.services.relation.RelationLinkService.Addition;
import fr.siamois.domain.services.relation.RelationLinkService.End;
import fr.siamois.domain.services.relation.RelationLinkService.Modification;
import fr.siamois.domain.services.relation.RelationRuleService;
import fr.siamois.domain.services.relation.RelationRuleSet;
import fr.siamois.domain.services.relation.RuleViolation;
import fr.siamois.dto.entity.AbstractEntityDTO;
import fr.siamois.dto.entity.ActionUnitDTO;
import fr.siamois.dto.entity.ContainerDTO;
import fr.siamois.dto.entity.DocumentDTO;
import fr.siamois.dto.entity.PhaseDTO;
import fr.siamois.dto.entity.RecordingUnitDTO;
import fr.siamois.dto.entity.SpatialUnitDTO;
import fr.siamois.dto.entity.SpecimenDTO;
import fr.siamois.dto.entity.StudyDTO;
import fr.siamois.infrastructure.database.repositories.relation.RelationDefinitionRepository;
import fr.siamois.infrastructure.database.repositories.relation.RelationLinkRepository;
import fr.siamois.ui.api.openapi.v1.request.recordingunit.FieldAnswerMaps;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.hibernate.Hibernate;
import org.springframework.http.HttpStatus;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Writes the value of a configurable relation field, as a PATCH carries it (docs/modele-relations.md, §3.7): the
 * same {@code values}, {@code add}, {@code update} and {@code remove} as any other multi-valued answer, each item
 * being a bare id or the value as it was read, link included. The links themselves are written by
 * {@link RelationLinkService}, with the checks of every other way in: the PATCH changes nothing the relation
 * endpoints would refuse.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class RelationFieldWriter {

    private static final String LINK = "link";
    private static final String RESOURCE_ID = "resourceId";

    private final RelationDefinitionRepository definitionRepository;
    private final RelationLinkRepository linkRepository;
    private final RelationLinkService linkService;
    private final RelationRuleService ruleService;
    private final ProjectApiService projectApiService;

    /** What one answer changes: the links to create, to modify and to remove. */
    private static final class Plan {
        final List<Addition> additions = new ArrayList<>();
        final List<Modification> modifications = new ArrayList<>();
        final Set<Long> removals = new LinkedHashSet<>();
    }

    /** One item of an answer: a record at the other end, and/or the link, with what it says of the link. */
    private record Item(@Nullable Long targetId, @Nullable String resourceType, @Nullable Long linkId,
                        boolean qualifierGiven, @Nullable Long qualifier, @Nullable Boolean uncertain) {
    }

    /** Whether a field is a configurable relation, written here rather than as a form answer. */
    public boolean handles(CustomField field) {
        return field != null && Hibernate.unproxy(field) instanceof CustomFieldRelation;
    }

    /**
     * @param entry     the answer as the request carries it: an {@code AnswerInput}, a map or a bare list
     * @param projectId the owner's project, whose rules say which records the other end may be
     */
    public void write(CustomField field, Object owner, Object entry, @Nullable Long projectId) {
        RelationDefinition definition = definitionRepository.findByField(field.getId()).orElseThrow(() ->
                badRequest("Ce champ n'est le côté d'aucune relation : " + field.getId()));
        End ownerEnd = ownerOf(owner);
        RelationSide side = definition.isSymmetric() || definition.getSourceField().getId().equals(field.getId())
                ? RelationSide.SOURCE : RelationSide.TARGET;
        if (projectId == null) throw badRequest("Le projet de la fiche est inconnu");
        RelationRuleSet rules = ruleService.rulesFor(definition.getId(), projectId);

        List<RelationLink> mine = linksOf(definition, ownerEnd, side);
        FieldAnswerMaps.Delta delta = FieldAnswerMaps.delta(entry);
        Plan plan = new Plan();
        if (delta != null) {
            readDelta(delta, definition, rules, side, ownerEnd, mine, plan);
        } else {
            Object raw = FieldAnswerMaps.unwrap(entry);
            if (raw == null) return;
            readValues(raw, definition, rules, side, ownerEnd, mine, plan);
        }
        var caller = projectApiService.requireCaller();
        List<RuleViolation> warnings = linkService.apply(new RelationLinkService.Changes(definition.getId(), side,
                ownerEnd, plan.additions, plan.modifications, new ArrayList<>(plan.removals)), caller.person(),
                caller.accessibleInstitutionIds());
        warnings.forEach(w -> log.info("Relation {} : {}", definition.getId(), w.message()));
    }

    // ---- reading the request ----

    private void readDelta(FieldAnswerMaps.Delta delta, RelationDefinition definition, RelationRuleSet rules,
                           RelationSide side, End owner, List<RelationLink> mine, Plan plan) {
        for (Object raw : delta.remove()) {
            Item item = item(raw);
            if (item.linkId() != null) {
                plan.removals.add(item.linkId());
                continue;
            }
            End other = otherEnd(item, definition, rules, side);
            mine.stream().filter(l -> sameEnd(otherOf(l, owner), other)).forEach(l -> plan.removals.add(l.getId()));
        }
        for (Object raw : delta.update()) {
            Item item = item(raw);
            if (item.linkId() == null) throw badRequest("update demande link.id pour nommer le lien à modifier");
            plan.modifications.add(new Modification(item.linkId(), item.qualifierGiven(), item.qualifier(), item.uncertain()));
        }
        for (Object raw : delta.add()) {
            Item item = item(raw);
            End other = otherEnd(item, definition, rules, side);
            // Adding what a simple relation already holds changes nothing, as for any other multi-valued answer.
            if (definition.isSimple() && mine.stream().anyMatch(l -> sameEnd(otherOf(l, owner), other))) continue;
            plan.additions.add(new Addition(other, item.qualifier(), Boolean.TRUE.equals(item.uncertain())));
        }
    }

    /** The whole value: the links it names are kept (or modified), the others created, the ones left out removed. */
    private void readValues(Object raw, RelationDefinition definition, RelationRuleSet rules, RelationSide side,
                            End owner, List<RelationLink> mine, Plan plan) {
        List<?> list = raw instanceof List<?> l ? l : List.of(raw);
        Set<Long> kept = new HashSet<>();
        for (Object each : list) {
            Item item = item(each);
            if (item.linkId() != null) {
                kept.add(item.linkId());
                if (item.qualifierGiven() || item.uncertain() != null) {
                    plan.modifications.add(new Modification(item.linkId(), item.qualifierGiven(), item.qualifier(),
                            item.uncertain()));
                }
                continue;
            }
            End other = otherEnd(item, definition, rules, side);
            RelationLink existing = mine.stream().filter(l -> !kept.contains(l.getId()))
                    .filter(l -> sameEnd(otherOf(l, owner), other)).findFirst().orElse(null);
            if (existing != null) {
                kept.add(existing.getId());
                if (item.qualifierGiven() || item.uncertain() != null) {
                    plan.modifications.add(new Modification(existing.getId(), item.qualifierGiven(), item.qualifier(),
                            item.uncertain()));
                }
            } else {
                plan.additions.add(new Addition(other, item.qualifier(), Boolean.TRUE.equals(item.uncertain())));
            }
        }
        mine.stream().map(RelationLink::getId).filter(id -> !kept.contains(id)).forEach(plan.removals::add);
    }

    /** The id a reference carries, as resourceId or as id. */
    private static Object idOf(java.util.Map<?, ?> reference) {
        return reference.get(RESOURCE_ID) != null ? reference.get(RESOURCE_ID) : reference.get("id");
    }

    private static Item item(Object raw) {
        if (raw instanceof Number || raw instanceof String) {
            return new Item(longOf(raw), null, null, false, null, null);
        }
        if (!(raw instanceof java.util.Map<?, ?> map)) throw badRequest("Valeur de relation illisible : " + raw);
        Object id = idOf(map);
        String type = map.get("resourceType") instanceof String s ? s : null;
        Long linkId = null;
        boolean qualifierGiven = false;
        Long qualifier = null;
        Boolean uncertain = null;
        if (map.get(LINK) instanceof java.util.Map<?, ?> link) {
            linkId = longOf(link.get("id"));
            qualifierGiven = link.containsKey("qualifier");
            Object q = link.get("qualifier");
            qualifier = q instanceof java.util.Map<?, ?> qm ? longOf(idOf(qm)) : longOf(q);
            uncertain = link.get("uncertain") instanceof Boolean b ? b : null;
        }
        Long target = longOf(id);
        if (target == null && linkId == null) throw badRequest("Valeur de relation sans resourceId ni link.id");
        return new Item(target, type, linkId, qualifierGiven, qualifier, uncertain);
    }

    private End otherEnd(Item item, RelationDefinition definition, RelationRuleSet rules, RelationSide side) {
        if (item.targetId() == null) throw badRequest("resourceId obligatoire pour ajouter un lien");
        RelationEndKind kind;
        if (item.resourceType() != null) {
            kind = RelationResourceTypes.kindOf(item.resourceType());
        } else {
            RelationSide otherSide = !definition.isSymmetric() && side == RelationSide.SOURCE
                    ? RelationSide.TARGET : RelationSide.SOURCE;
            List<RelationEndKind> accepted = rules.kindsOf(otherSide).stream()
                    .map(RelationRuleSet.AcceptedKind::kind).distinct().toList();
            if (accepted.size() != 1) {
                throw badRequest("resourceType obligatoire : ce champ accepte plusieurs types de fiches");
            }
            kind = accepted.get(0);
        }
        return new End(kind, item.targetId());
    }

    // ---- the links of the owner ----

    private List<RelationLink> linksOf(RelationDefinition definition, End owner, RelationSide side) {
        return linkRepository.findAllOfRecord(owner.kind(), owner.id()).stream()
                .filter(l -> l.getDefinition().getId().equals(definition.getId()))
                .filter(l -> definition.isSymmetric() || (side == RelationSide.SOURCE ? isSource(l, owner) : isTarget(l, owner)))
                .toList();
    }

    private static boolean isSource(RelationLink link, End owner) {
        return link.getSourceKind() == owner.kind() && Objects.equals(link.getSourceId(), owner.id());
    }

    private static boolean isTarget(RelationLink link, End owner) {
        return link.getTargetKind() == owner.kind() && Objects.equals(link.getTargetId(), owner.id());
    }

    private static End otherOf(RelationLink link, End owner) {
        return isSource(link, owner) ? new End(link.getTargetKind(), link.getTargetId())
                : new End(link.getSourceKind(), link.getSourceId());
    }

    private static boolean sameEnd(End a, End b) {
        return a.kind() == b.kind() && Objects.equals(a.id(), b.id());
    }

    /** The record a patch is written on, by its DTO. */
    private static End ownerOf(Object dto) {
        if (!(dto instanceof AbstractEntityDTO entity) || entity.getId() == null) {
            throw badRequest("Une relation s'écrit sur une fiche déjà créée");
        }
        RelationEndKind kind;
        if (dto instanceof RecordingUnitDTO) kind = RelationEndKind.RECORDING_UNIT;
        else if (dto instanceof SpecimenDTO) kind = RelationEndKind.SPECIMEN;
        else if (dto instanceof PhaseDTO) kind = RelationEndKind.PHASE;
        else if (dto instanceof ContainerDTO) kind = RelationEndKind.CONTAINER;
        else if (dto instanceof DocumentDTO) kind = RelationEndKind.DOCUMENT;
        else if (dto instanceof StudyDTO) kind = RelationEndKind.STUDY;
        else if (dto instanceof ActionUnitDTO) kind = RelationEndKind.ACTION_UNIT;
        else if (dto instanceof SpatialUnitDTO) kind = RelationEndKind.SPATIAL_UNIT;
        else throw badRequest("Cette fiche ne porte pas de relation");
        return new End(kind, entity.getId());
    }

    @Nullable
    private static Long longOf(@Nullable Object raw) {
        if (raw instanceof Number n) return n.longValue();
        if (raw instanceof String s && !s.isBlank()) {
            try {
                return Long.parseLong(s.trim());
            } catch (NumberFormatException e) {
                throw badRequest("Identifiant numérique attendu : " + s);
            }
        }
        return null;
    }

    private static ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
