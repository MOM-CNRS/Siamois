package fr.siamois.domain.models.settings.tableconfig;

import fr.siamois.domain.models.form.rules.RuleFieldFamily;
import lombok.*;

import java.io.Serializable;

/**
 * Mirrors {@code fr.siamois.domain.models.form.config.FieldFormConfig} (join of a
 * {@code CustomField} to a {@code FormConfig}): {@code systemField} stands in for
 * {@code CustomField.isSystemField}, {@code active}/{@code mandatory}/{@code institutionLocked}
 * mirror {@code isActive}/{@code isMandatory}/{@code isInstitutionLocked}. {@code name}/{@code type}
 * are UI-only display stand-ins for what would be read through the linked {@code CustomField};
 * {@code configurable}/{@code sourceLabel} are UI-only with no entity equivalent.
 * <p>
 * {@code institutionLocked} is read-only from the project screen — it can only be set on the
 * (not yet implemented) institution-level settings screens.
 * <p>
 * {@code valueBinding} is mock/UI-only bridging: it mirrors {@code CustomField.valueBinding} so a
 * mock field entry can be matched to the real rendered {@code CustomField} it stands in for (see
 * {@code CustomFormComposer.withoutFields}). The real {@code FieldFormConfig} has no such property —
 * it links to the actual {@code CustomField} row directly via FK instead.
 * <p>
 * {@code description} is likewise a UI-only display stand-in for what would be read through the
 * linked concept's description.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder(toBuilder = true)
public class TypeFieldFormConfig implements Serializable {
    /** The custom field's id: what rules refer to. */
    private Long id;
    private String name;
    private FieldType type;
    private String description;
    private boolean systemField;
    private boolean active;
    private boolean mandatory;
    private boolean institutionLocked;
    /** Whether the mobile (on-site) app shows the field; the app stores it either way. */
    @Builder.Default
    private boolean fieldwork = true;
    private boolean configurable;
    private String sourceLabel;
    private String valueBinding;
    private RuleFieldFamily ruleFamily;
    /** What the field carries besides its type (no-answer, units); {@link FieldOptions#NONE} when it has none. */
    @Builder.Default
    private FieldOptions options = FieldOptions.NONE;
    /** MEASUREMENT: the concepts that define the measure — what it measures, and its nature; null when it has none. */
    private ConceptSummary measureType;
    private ConceptSummary measureNature;
}
