package fr.siamois.domain.models.form.config;

import fr.siamois.domain.models.form.customfield.CustomField;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.envers.Audited;
import org.hibernate.envers.RelationTargetAuditMode;
import org.hibernate.type.SqlTypes;
import org.springframework.lang.NonNull;

import java.util.Objects;

/**
 * Un FieldFormConfig est la configuration d'un champ d'une fiche par rapport à un type donnée.
 * Un FieldFormConfig est rattaché à un FormConfig qui indiqué à quelle configuration il est rattaché
 */
@Data
@Entity
@Table(name = "field_form_config", indexes = {
        @Index(name = "idx_field_form_config_config", columnList = "fk_form_config_id")
})
@NoArgsConstructor
@AllArgsConstructor
@Inheritance(strategy = InheritanceType.JOINED)
@Audited
public class FieldFormConfig {

    @EmbeddedId
    protected FieldFormConfigId id = new FieldFormConfigId();

    @NonNull
    @MapsId("customFieldId")
    @Audited(targetAuditMode = RelationTargetAuditMode.NOT_AUDITED)
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "fk_custom_field_id", nullable = false)
    protected CustomField field;

    @NonNull
    @MapsId("formsConfigId")
    @Audited(targetAuditMode = RelationTargetAuditMode.NOT_AUDITED)
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "fk_form_config_id", nullable = false)
    protected FormConfig formConfig;

    @Column(name = "is_active", columnDefinition = "BOOLEAN DEFAULT TRUE")
    protected boolean isActive = true;

    @Column(name = "is_mandatory", columnDefinition = "BOOLEAN DEFAULT FALSE")
    protected boolean isMandatory = false;

    /**
     * Whether the field is shown by the mobile (on-site) app under this configuration. A field that is
     * not a fieldwork field is still stored and synced by the app, only hidden. True unless set otherwise.
     */
    @Column(name = "is_fieldwork", nullable = false, columnDefinition = "BOOLEAN DEFAULT TRUE")
    protected boolean isFieldwork = true;

    @Column(name = "is_institution_locked", columnDefinition = "BOOLEAN DEFAULT FALSE")
    protected boolean isInstitutionLocked = false;

    /**
     * Defines the position of the field in the additional fields. 0 if no position set, order may be random if position = 0
     */
    @Column(name = "position", columnDefinition = "INT DEFAULT 0")
    protected int position = 0;

    /**
     * The group the field is displayed in. Null only for a configuration that has not been given a
     * layout yet (see {@code FormLayoutMigration}).
     */
    @Audited(targetAuditMode = RelationTargetAuditMode.NOT_AUDITED)
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "fk_group_id")
    protected FormConfigGroup group;

    @Enumerated(EnumType.STRING)
    @Column(name = "width")
    protected FieldWidth width = FieldWidth.QUARTER;

    /**
     * The field's conditional rules, in the {@code FieldRulesJson} format, or null for none. They
     * replace, as a whole, any rule the field would otherwise have.
     */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "rules", columnDefinition = "jsonb")
    protected String rules;

    /**
     * For a measurement: the units it can be entered in under this configuration, in the
     * {@link FieldUnits} JSON format, or null to keep the field's own unit.
     */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "units", columnDefinition = "jsonb")
    protected String units;

    /**
     * The value a new entity starts with for this field, in the {@link FieldDefault} JSON format, or null
     * for none. Applied when the entity is created, never to an existing one.
     */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "default_value", columnDefinition = "jsonb")
    protected String defaultValue;

    public FieldFormConfig(FieldFormConfig fieldFormConfig) {
        this.id = fieldFormConfig.getId();
        this.field = fieldFormConfig.getField();
        this.formConfig = fieldFormConfig.getFormConfig();
        this.isActive = fieldFormConfig.isActive();
        this.isMandatory = fieldFormConfig.isMandatory();
        this.isInstitutionLocked = fieldFormConfig.isInstitutionLocked();
        this.isFieldwork = fieldFormConfig.isFieldwork();
        this.position = fieldFormConfig.getPosition();
        this.group = fieldFormConfig.getGroup();
        this.width = fieldFormConfig.getWidth();
        this.rules = fieldFormConfig.getRules();
        this.units = fieldFormConfig.getUnits();
        this.defaultValue = fieldFormConfig.getDefaultValue();
    }

    public void setField(@NonNull CustomField field) {
        this.field = field;
        this.id.customFieldId = field.getId();
    }

    public void setFormConfig(@NonNull FormConfig formConfig) {
        this.formConfig = formConfig;
        this.id.formsConfigId = formConfig.getId();
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof FieldFormConfig that)) return false;
        return Objects.equals(id, that.id);
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(id);
    }

    @Data
    @Embeddable
    @EqualsAndHashCode
    public static class FieldFormConfigId {
        protected Long customFieldId;
        protected Long formsConfigId;
    }

}
