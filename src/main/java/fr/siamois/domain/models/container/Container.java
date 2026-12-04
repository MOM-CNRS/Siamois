package fr.siamois.domain.models.container;


import com.fasterxml.jackson.annotation.JsonIgnore;
import fr.siamois.domain.models.FieldCode;
import fr.siamois.domain.models.TraceableEntity;
import fr.siamois.domain.models.actionunit.ActionUnit;
import fr.siamois.domain.models.form.measurement.MeasurementAnswer;
import fr.siamois.domain.models.identifier.ProjectIdentifierConstraints;
import fr.siamois.domain.models.spatialunit.SpatialUnit;
import fr.siamois.domain.models.vocabulary.Concept;
import fr.siamois.domain.models.form.customfield.recordingunit.CustomFieldOnTheFly;
import jakarta.persistence.*;
import jakarta.validation.constraints.NotNull;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.ToString;
import org.hibernate.envers.Audited;
import org.hibernate.envers.NotAudited;

import java.util.HashSet;
import java.util.Set;

@Data
@Entity
@Table(name = "container",
        indexes = @Index(name = "idx_container_action_unit", columnList = "fk_action_unit_id"),
        uniqueConstraints = @UniqueConstraint(name = ProjectIdentifierConstraints.CONTAINER,
                columnNames = {"fk_action_unit_id", "identifier"}))
@Audited
@NoArgsConstructor
public class Container extends TraceableEntity {

    @FieldCode
    public static final String TYPE_FIELD = "SIAC.TYPE";

    /**
     * Not persisted: the hierarchy of the containers lives on relation_link (see ContainerHierarchy). The parent only
     * carries what a save asks for (and what the identifier format reads of it).
     */
    @jakarta.persistence.Transient
    @JsonIgnore
    @EqualsAndHashCode.Exclude
    @ToString.Exclude
    private Set<Container> children = new HashSet<>();

    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "fk_type")
    protected Concept type;

    // Read from relation_link (PlaceLinks writes it): a formula, so that every query on the place keeps working.
    @ManyToOne(fetch = FetchType.LAZY)
    @org.hibernate.annotations.JoinFormula(referencedColumnName = "spatial_unit_id", value =
            "(SELECT l.target_id FROM relation_link l JOIN relation_definition d ON d.relation_definition_id = l.fk_relation_definition_id "
            + "WHERE d.fk_source_field_id = -603 AND l.source_kind = 'CONTAINER' AND l.source_id = container_id AND l.target_kind = 'SPATIAL_UNIT' LIMIT 1)")
    @org.hibernate.envers.NotAudited
    protected SpatialUnit spatialUnit;

    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "fk_action_unit_id")
    protected ActionUnit actionUnit;

    @jakarta.persistence.Transient
    @JsonIgnore
    @EqualsAndHashCode.Exclude
    @ToString.Exclude
    private Container parent;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "container_id", nullable = false)
    private Long id;

    /** Measurement (and other) fields added on the fly to this record's fiche. */
    @NotAudited
    @JsonIgnore
    @OneToMany
    @JoinTable(
            name = "container_on_the_fly_fields",
            joinColumns = { @JoinColumn(name = "fk_container_id") },
            inverseJoinColumns = { @JoinColumn(name = "fk_custom_field_id") }
    )
    private Set<CustomFieldOnTheFly> onTheFlyFields = new HashSet<>();

    @NotNull
    @Column(name = "identifier")
    protected String identifier;

    /** Raw allocated counter value; kept separately because it cannot be inferred from the format. */
    @Column(name = "generated_number")
    protected Integer generatedNumber;

    @OneToOne(cascade = CascadeType.ALL, orphanRemoval = true)
    @JoinColumn(name = "fk_length")
    @NotAudited
    private MeasurementAnswer length;

    @OneToOne(cascade = CascadeType.ALL, orphanRemoval = true)
    @JoinColumn(name = "fk_width")
    @NotAudited
    private MeasurementAnswer width;

    @OneToOne(cascade = CascadeType.ALL, orphanRemoval = true)
    @JoinColumn(name = "fk_height")
    @NotAudited
    private MeasurementAnswer height;

    @OneToOne(cascade = CascadeType.ALL, orphanRemoval = true)
    @JoinColumn(name = "fk_weight")
    @NotAudited
    private MeasurementAnswer weight;



}
