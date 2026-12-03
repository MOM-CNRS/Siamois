package fr.siamois.domain.models.relation;

import fr.siamois.domain.models.actionunit.ActionUnit;
import fr.siamois.domain.models.institution.Institution;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.envers.Audited;
import org.hibernate.envers.RelationTargetAuditMode;

/**
 * The rules of a relation in one scope (docs/modele-relations.md, §3.3): the platform default (no institution, no
 * project), an institution (no project) or a project. A link obeys the rules of its project, else of its
 * institution, else the platform default; a rule set is complete, the levels are never merged. Links always join two
 * records of the same project, so rules that differ from one project to another never contradict each other.
 * <p>
 * The accepted kinds, mirror pairs and exclusions are rows of {@link RelationRuleKind},
 * {@link RelationRuleMirrorConcept} and {@link RelationRuleExclusion}, which point to their rule set.
 */
@Getter
@Setter
@Entity
@Audited
@NoArgsConstructor
@Table(name = "relation_rule")
public class RelationRule {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "relation_rule_id", nullable = false)
    private Long id;

    @Audited(targetAuditMode = RelationTargetAuditMode.NOT_AUDITED)
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "fk_relation_definition_id", nullable = false)
    private RelationDefinition definition;

    /** Null for the platform default. */
    @Audited(targetAuditMode = RelationTargetAuditMode.NOT_AUDITED)
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "fk_institution_id")
    private Institution institution;

    /** Null for the platform default and for an institution's rules. */
    @Audited(targetAuditMode = RelationTargetAuditMode.NOT_AUDITED)
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "fk_action_unit_id")
    private ActionUnit actionUnit;

    /** No cycle in the links of the definition, within a project. Always on for a hierarchical definition. */
    @Column(name = "no_cycle", nullable = false)
    private boolean noCycle;

    /** The fewest links a record has on the source side: an indication, never refused when writing. */
    @Column(name = "source_min", nullable = false)
    private int sourceMin;

    /** The most links a record has on the source side (it points to that many records at most); null: no limit. */
    @Column(name = "source_max")
    private Integer sourceMax;

    /** The fewest links a record has on the target side: an indication, never refused when writing. */
    @Column(name = "target_min", nullable = false)
    private int targetMin;

    /** The most links a record has on the target side (that many records at most point to it); null: no limit. */
    @Column(name = "target_max")
    private Integer targetMax;

    /**
     * Links between two projects are accepted. Meaningful for the institution and platform scopes only: a link
     * between two projects obeys no project's rules. Links to a place need no such rule.
     */
    @Column(name = "cross_project", nullable = false)
    private boolean crossProject;

    public boolean isPlatformDefault() {
        return institution == null && actionUnit == null;
    }
}
