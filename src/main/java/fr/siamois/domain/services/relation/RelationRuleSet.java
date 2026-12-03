package fr.siamois.domain.services.relation;

import fr.siamois.domain.models.relation.RelationDefinition;
import fr.siamois.domain.models.relation.RelationEndKind;
import fr.siamois.domain.models.relation.RelationRule;
import fr.siamois.domain.models.relation.RelationSide;
import org.springframework.lang.Nullable;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * The rules a link of a definition obeys, read whole from one scope (docs/modele-relations.md, §3.3).
 *
 * @param rule                  the stored rule set they come from, or null when the definition has none in any scope
 *                              (then nothing is restricted)
 * @param source                how many links a record has as the source of the relation
 * @param target                how many links a record has as the target of the relation
 * @param kinds                 the kinds each side accepts; none on a side: any record
 * @param mirrorByConcept       qualifier concept id → its mirror's id; a concept with no pair is its own mirror
 * @param excludedDefinitionIds the definitions that cannot link the same pair
 * @param crossProject          links between two projects are accepted (rules of an institution or the platform)
 */
public record RelationRuleSet(RelationDefinition definition,
                              @Nullable RelationRule rule,
                              boolean noCycle,
                              Limits source,
                              Limits target,
                              List<AcceptedKind> kinds,
                              Map<Long, Long> mirrorByConcept,
                              List<Long> excludedDefinitionIds,
                              boolean crossProject) {

    /**
     * How many links a record has through one side of a relation, from {@code min} to {@code max} (no upper limit
     * when max is null). The maximum is refused when writing; the minimum is an indication for the clients.
     */
    public record Limits(int min, @Nullable Integer max) {

        public static final Limits NONE = new Limits(0, null);

        public Limits {
            if (min < 0) throw new IllegalArgumentException("min < 0");
            if (max != null && (max < 1 || max < min)) throw new IllegalArgumentException("max must be at least 1 and min");
        }

        /** "A record has only one link": the old boolean, at most one. */
        public static Limits unique(boolean unique) {
            return unique ? new Limits(0, 1) : NONE;
        }

        public boolean bounded() {
            return max != null;
        }

        /** Whether a record that has {@code count} links already has the most it can. */
        public boolean full(long count) {
            return max != null && count >= max;
        }
    }

    /** A rule set whose limits are the old booleans: at most one link, or none. */
    public RelationRuleSet(RelationDefinition definition, @Nullable RelationRule rule, boolean noCycle,
                           boolean sourceUnique, boolean targetUnique, List<AcceptedKind> kinds,
                           Map<Long, Long> mirrorByConcept, List<Long> excludedDefinitionIds, boolean crossProject) {
        this(definition, rule, noCycle, Limits.unique(sourceUnique), Limits.unique(targetUnique), kinds,
                mirrorByConcept, excludedDefinitionIds, crossProject);
    }

    /** A rule set that does not accept links between two projects. */
    public RelationRuleSet(RelationDefinition definition, @Nullable RelationRule rule, boolean noCycle,
                           boolean sourceUnique, boolean targetUnique, List<AcceptedKind> kinds,
                           Map<Long, Long> mirrorByConcept, List<Long> excludedDefinitionIds) {
        this(definition, rule, noCycle, sourceUnique, targetUnique, kinds, mirrorByConcept, excludedDefinitionIds,
                false);
    }

    /** A kind one side accepts, narrowed to a type concept or not. */
    public record AcceptedKind(RelationSide side, RelationEndKind kind, @Nullable Long subtypeId) {
    }

    public RelationRuleSet {
        kinds = List.copyOf(kinds);
        mirrorByConcept = Map.copyOf(mirrorByConcept);
        excludedDefinitionIds = List.copyOf(excludedDefinitionIds);
    }

    /** No restriction at all: a definition with no rule set in any scope. */
    public static RelationRuleSet none(RelationDefinition definition) {
        return new RelationRuleSet(definition, null, false, Limits.NONE, Limits.NONE, List.of(), Map.of(), List.of(), false);
    }

    /** Cycles are refused when the rule set says so, and always for a hierarchical relation. */
    public boolean forbidsCycles() {
        return noCycle || definition.isHierarchical();
    }

    /** Whether the writes of this definition need the project lock: a check reads other links. */
    public boolean needsLock() {
        return forbidsCycles() || source.bounded() || target.bounded() || !excludedDefinitionIds.isEmpty();
    }

    /** A record has at most one link as the source of the relation. */
    public boolean sourceUnique() {
        return source.max() != null && source.max() == 1;
    }

    /** A record has at most one link as the target of the relation. */
    public boolean targetUnique() {
        return target.max() != null && target.max() == 1;
    }

    /** The limits of the links a record has through a field: its side of the relation, or either for a symmetric one. */
    public Limits limitsOf(RelationSide side) {
        if (definition.isSymmetric()) {
            // One field, both ends: the tighter maximum of the two applies, the larger minimum.
            return new Limits(Math.max(source.min(), target.min()), tighter(source.max(), target.max()));
        }
        return side == RelationSide.SOURCE ? source : target;
    }

    /** The tighter of two maximums, null meaning unlimited. */
    private static Integer tighter(Integer a, Integer b) {
        if (a == null) return b;
        if (b == null) return a;
        return Math.min(a, b);
    }

    /** Whether one side accepts the record's kind at all, whatever its type. */
    public boolean acceptsKind(RelationSide side, RelationEndKind kind) {
        List<AcceptedKind> ofSide = kindsOf(side);
        return ofSide.isEmpty() || ofSide.stream().anyMatch(k -> k.kind() == kind);
    }

    /** Whether one side accepts the record: its kind, and its type when the accepted kind is narrowed to one. */
    public boolean accepts(RelationSide side, RelationEndKind kind, @Nullable Long typeId) {
        List<AcceptedKind> ofSide = kindsOf(side);
        return ofSide.isEmpty() || ofSide.stream().anyMatch(k -> k.kind() == kind
                && (k.subtypeId() == null || Objects.equals(k.subtypeId(), typeId)));
    }

    public List<AcceptedKind> kindsOf(RelationSide side) {
        return kinds.stream().filter(k -> k.side() == side).toList();
    }

    /** The qualifier as the target shows it ("est recouverte par" for "recouvre"). */
    public Long mirrorOf(Long conceptId) {
        return mirrorByConcept.getOrDefault(conceptId, conceptId);
    }

    /** The qualifier to store for a concept picked from the target's side: the concept it is the mirror of. */
    public Long qualifierForMirror(Long mirrorConceptId) {
        return mirrorByConcept.entrySet().stream()
                .filter(e -> Objects.equals(e.getValue(), mirrorConceptId))
                .map(Map.Entry::getKey)
                .findFirst()
                .orElse(mirrorConceptId);
    }
}
