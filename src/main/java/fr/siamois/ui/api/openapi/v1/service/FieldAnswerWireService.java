package fr.siamois.ui.api.openapi.v1.service;

import fr.siamois.domain.services.vocabulary.FieldTextService;
import fr.siamois.domain.models.form.customfield.CustomField;
import fr.siamois.domain.models.form.customfield.basetypes.*;
import fr.siamois.domain.models.form.customfield.recordingunit.CustomFieldMeasurement;
import fr.siamois.domain.models.form.customfield.vocabulary.CustomFieldSelectMultipleFromFieldCode;
import fr.siamois.domain.models.form.customfield.vocabulary.CustomFieldSelectOneFromFieldCode;
import fr.siamois.domain.models.form.measurement.UnitDefinition;
import fr.siamois.domain.services.form.FormService;
import fr.siamois.domain.services.vocabulary.LabelService;
import fr.siamois.dto.PlaceSuggestionDTO;
import fr.siamois.dto.entity.*;
import fr.siamois.dto.entity.vocabulary.ConceptDTO;
import fr.siamois.infrastructure.database.repositories.vocabulary.dto.ConceptAutocompleteDTO;
import fr.siamois.ui.api.openapi.v1.resource.form.*;
import fr.siamois.ui.viewmodel.fieldanswer.CustomFieldAnswerViewModel;
import jakarta.persistence.DiscriminatorValue;
import lombok.RequiredArgsConstructor;
import org.hibernate.Hibernate;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import fr.siamois.domain.models.form.customfield.CustomFieldRelation;
import java.util.*;

/**
 * Turns a form answer's value (what {@link FormService#readAnswerValueForApi} reads off a view
 * model: scalars, DTOs, collections of DTOs) into its API wire shape — a {@link FieldAnswer}
 * envelope whose references are {@link ResourceRef}s. Shared by every entity detail, so a field
 * kind serializes the same way whatever entity it sits on.
 */
@Service
@RequiredArgsConstructor
public class FieldAnswerWireService {

    // Discriminators of the fields typed by their target, before they were all served as RELATION.
    private static final String LEGACY_RECORDING_UNIT = "SELECT_MULTIPLE_RECORDING_UNIT";
    private static final String LEGACY_SPECIMEN = "SELECT_MULTIPLE_SPECIMEN";
    private static final String LEGACY_CONTAINER = "SELECT_MULTIPLE_CONTAINER";
    private static final String LEGACY_PHASE = "SELECT_MULTIPLE_PHASE";
    private static final String LEGACY_STRATIGRAPHY = "SELECT_MULTIPLE_STRATIGRAPHY";
    private static final String RECORDING_UNITS = "recording-units";

    private static final String SPATIAL_UNITS = "places";

    public static final String CONCEPTS = "concepts";

    private final FormService formService;
    private final LabelService labelService;

    /**
     * The {@code answerType} the API exposes for a field: its {@code answer_type} discriminator, except that a
     * vocabulary field is always {@code SELECT_ONE} or {@code SELECT_MULTIPLE}. Where its list comes from (a field
     * code, a branch, a collection) is the field's configuration, not its type: a client reads the list by field id.
     */
    public static String answerTypeOf(CustomField field) {
        Class<?> fieldClass = Hibernate.getClass(field);
        DiscriminatorValue dv = fieldClass.getAnnotation(DiscriminatorValue.class);
        String discriminator = dv != null ? dv.value() : fieldClass.getSimpleName();
        return switch (discriminator) {
            case "SELECT_ONE_FROM_FIELD_CODE" -> "SELECT_ONE";
            case "SELECT_MULTIPLE_FROM_FIELD_CODE" -> "SELECT_MULTIPLE";
            // What points at a record is one answerType, whatever stores it (docs/modele-relations.md, §3.7).
            case LEGACY_RECORDING_UNIT, LEGACY_SPECIMEN, LEGACY_CONTAINER,
                 LEGACY_PHASE, LEGACY_STRATIGRAPHY -> "RELATION";
            default -> discriminator;
        };
    }

    /** What a relation field links, for the legacy fields that were typed by their target; null for other fields. */
    private static FieldResource.Relation relationOf(Object field) {
        if (field instanceof CustomFieldRelation) return new FieldResource.Relation(List.of(), true, true);
        String discriminator = Hibernate.getClass(field).getAnnotation(DiscriminatorValue.class) == null ? ""
                : Hibernate.getClass(field).getAnnotation(DiscriminatorValue.class).value();
        return switch (discriminator) {
            case LEGACY_RECORDING_UNIT -> new FieldResource.Relation(List.of(RECORDING_UNITS), false, false);
            case LEGACY_SPECIMEN -> new FieldResource.Relation(List.of("finds"), false, false);
            case LEGACY_CONTAINER -> new FieldResource.Relation(List.of("containers"), false, false);
            case LEGACY_PHASE -> new FieldResource.Relation(List.of("phases"), false, false);
            case LEGACY_STRATIGRAPHY -> new FieldResource.Relation(List.of(RECORDING_UNITS), true, false);
            default -> null;
        };
    }

    /**
     * A field's catalog entry. {@code label} and {@code hint} come already resolved in the caller's
     * language (their resolution service differs between callers).
     */
    public static FieldResource fieldResourceOf(CustomField field, String label, String hint) {
        Object f = Hibernate.unproxy(field);
        String fieldCode = null;
        if (f instanceof CustomFieldSelectOneFromFieldCode one) {
            fieldCode = one.getFieldCode();
        } else if (f instanceof CustomFieldSelectMultipleFromFieldCode multi) {
            fieldCode = multi.getFieldCode();
        }
        return new FieldResource(
                String.valueOf(field.getId()),
                "fields",
                label,
                answerTypeOf(field),
                hint,
                field.getIsSystemField(),
                field.getValueBinding(),
                fieldCode,
                f instanceof CustomFieldText text ? text.getIsTextArea() : null,
                field.getIcon(),
                // Its concept's page, a system field read from the database included (its row has no concept).
                CustomField.conceptUriOf(FieldTextService.conceptOf(field)),
                constraintsOf(f))
                .withRelation(relationOf(f));
    }

    /**
     * The symbols a measurement can be entered in, the default unit first; empty when the field has
     * a single unit, which the client then shows in a disabled selector.
     */
    private static List<String> unitsOf(CustomFieldMeasurement m) {
        Set<UnitDefinition> choices = m.unitsToChooseFrom();
        if (choices.size() < 2) return List.of();
        String defaultSymbol = m.getUnit() != null ? m.getUnit().getSymbol() : null;
        return choices.stream()
                .sorted(Comparator.comparing((UnitDefinition u) -> !Objects.equals(u.getSymbol(), defaultSymbol))
                        .thenComparing(UnitDefinition::getFactorToBase, Comparator.nullsLast(Comparator.naturalOrder())))
                .map(UnitDefinition::getSymbol)
                .toList();
    }

    /** A bound as a double, or null when it is absent or is the "unbounded" default. */
    private static Double boundOrNull(Number value, double unbounded) {
        return value == null || value.doubleValue() == unbounded ? null : value.doubleValue();
    }

    /**
     * The entry constraints a field carries. The defaults its classes fall back to (Integer.MIN_VALUE,
     * ±Double.MAX_VALUE) mean "unbounded" and are dropped rather than sent as bounds.
     */
    private static FieldResource.Constraints constraintsOf(Object f) {
        if (f instanceof CustomFieldInteger i) {
            return bounded(boundOrNull(i.getMinValue(), Integer.MIN_VALUE), boundOrNull(i.getMaxValue(), Integer.MAX_VALUE));
        }
        if (f instanceof CustomFieldDecimal d) {
            return bounded(boundOrNull(d.getMinValue(), -Double.MAX_VALUE), boundOrNull(d.getMaxValue(), Double.MAX_VALUE));
        }
        if (f instanceof CustomFieldMeasurement m) {
            return measurementConstraints(m);
        }
        if (f instanceof CustomFieldDateTime dt) {
            return dt.getShowTime() == null ? null : new FieldResource.Constraints(null, null, dt.getShowTime(), null, null, null);
        }
        if (f instanceof CustomFieldBoolean b && b.isNoAnswerAllowed()) {
            return new FieldResource.Constraints(null, null, null, null, null, Boolean.TRUE);
        }
        return null;
    }

    /** Numeric bounds, or no constraints at all when both are open. */
    private static FieldResource.Constraints bounded(Double min, Double max) {
        return min == null && max == null ? null : new FieldResource.Constraints(min, max, null, null, null, null);
    }

    private static FieldResource.Constraints measurementConstraints(CustomFieldMeasurement m) {
        Double min = m.getMinValue() != null ? m.getMinValue().doubleValue() : null;
        Double max = m.getMaxValue() != null ? m.getMaxValue().doubleValue() : null;
        String unit = m.getUnit() != null ? m.getUnit().getSymbol() : null;
        List<String> offered = unitsOf(m);
        List<String> units = offered.isEmpty() ? null : offered;
        if (min == null && max == null && unit == null && units == null) {
            return null;
        }
        return new FieldResource.Constraints(min, max, null, unit, units, null);
    }

    /**
     * The answers to an entity's additional fields, keyed by field id, as the detail resources'
     * {@code answers} map carries them (the envelope's {@code field} is left out: the client has
     * the catalog already).
     */
    public Map<String, Object> additionalAnswers(Map<CustomField, CustomFieldAnswerViewModel> loaded, String lang) {
        Map<String, Object> out = new LinkedHashMap<>();
        loaded.forEach((field, viewModel) -> {
            if (field == null || field.getId() == null) return;
            out.put(String.valueOf(field.getId()),
                    toTypedAnswer(answerTypeOf(field), null, formService.readAnswerValueForApi(viewModel), lang));
        });
        return out;
    }

    public FieldAnswer toTypedAnswer(String answerType, FieldResource field, Object raw, String lang) {
        return switch (answerType) {
            case "TEXT", "GEOMETRY" -> new TextFieldAnswer(answerType, field, raw instanceof String s ? s : null);
            case "INTEGER" -> new IntegerFieldAnswer(answerType, field, raw instanceof Number n ? n.intValue() : null);
            case "DECIMAL" -> new DecimalFieldAnswer(answerType, field, raw instanceof Number n ? n.doubleValue() : null);
            case "BOOLEAN" -> new BooleanFieldAnswer(answerType, field, raw instanceof Boolean b ? b : null);
            case "DATETIME" -> new DateFieldAnswer(answerType, field, toOffsetDateTime(raw));
            case "SELECT_ONE_PERSON", "SELECT_ONE_ACTION_UNIT",
                 "SELECT_ONE_SPATIAL_UNIT", "SELECT_ONE_RECORDING_UNIT", "SELECT_ONE_DOCUMENT",
                 "SELECT_ADDRESS", "SELECT_ONE" ->
                    new SelectOneFieldAnswer(answerType, field, raw == null ? null : toResourceRef(answerType, first(raw), lang));
            case "SELECT_MULTIPLE_PERSON",
                 LEGACY_RECORDING_UNIT, "SELECT_MULTIPLE_SPATIAL_UNIT_TREE", "SELECT_MULTIPLE_SPATIAL_UNIT",
                 LEGACY_SPECIMEN, LEGACY_CONTAINER,
                 LEGACY_PHASE, "SELECT_MULTIPLE", LEGACY_STRATIGRAPHY, "RELATION" ->
                    new SelectManyFieldAnswer(answerType, field, toResourceRefList(answerType, raw, lang));
            case "MEASUREMENT" -> new MeasurementFieldAnswer(answerType, field, toMeasurementRef(raw));
            default -> new TextFieldAnswer(answerType, field, raw != null ? raw.toString() : null);
        };
    }

    private static Object first(Object raw) {
        if (raw instanceof Collection<?> c) return c.isEmpty() ? null : c.iterator().next();
        return raw;
    }

    private static OffsetDateTime toOffsetDateTime(Object raw) {
        if (raw instanceof OffsetDateTime dt) return dt;
        if (raw instanceof LocalDateTime dt) return dt.atOffset(ZoneOffset.UTC);
        return null;
    }

    private List<ResourceRef> toResourceRefList(String answerType, Object raw, String lang) {
        if (raw == null) return null;
        Collection<?> col = raw instanceof Collection<?> c ? c : List.of(raw);
        return col.stream()
                .map(item -> toResourceRef(answerType, item, lang))
                .filter(Objects::nonNull)
                .toList();
    }

    /** One referenced value, whatever DTO shape the form (or the entity's own property) holds it in. */
    private ResourceRef toResourceRef(String answerType, Object item, String lang) {
        if (item == null) return null;
        if (item instanceof ConceptDTO || item instanceof ConceptAutocompleteDTO) return conceptResourceRef(item, lang);
        if (item instanceof PersonDTO p) return ref(p.getId(), "persons", p.displayName());
        if (item instanceof PhaseDTO p) return ref(p.getId(), "phases", phaseLabel(p));
        if (item instanceof SpatialUnitSummaryDTO s) return ref(s.getId(), SPATIAL_UNITS, s.getName());
        if (item instanceof PlaceSuggestionDTO s) return ref(s.getId(), SPATIAL_UNITS, s.getName());
        if (item instanceof SpatialUnitDTO s) return ref(s.getId(), SPATIAL_UNITS, s.getName());
        if (item instanceof RecordingUnitSummaryDTO r) return ref(r.getId(), RECORDING_UNITS, r.getFullIdentifier());
        if (item instanceof ActionUnitSummaryDTO a) return ref(a.getId(), "projects", a.getName());
        if (item instanceof ActionUnitDTO a) return ref(a.getId(), "projects", a.getName());
        if (item instanceof DocumentSummaryDTO d) return ref(d.getId(), "documents", d.getTitle() != null ? d.getTitle() : d.getIdentifier());
        return toExcavationRef(answerType, item);
    }

    /** The reference of a container, a find, or any other entity DTO; null for anything else. */
    private static ResourceRef toExcavationRef(String answerType, Object item) {
        if (item instanceof ContainerDTO c) return ref(c.getId(), "containers", c.getIdentifier());
        if (item instanceof SpecimenSummaryDTO s) return ref(s.getId(), "finds", s.getFullIdentifier());
        if (item instanceof AbstractEntityDTO e) return ref(e.getId(), answerType.toLowerCase(Locale.ROOT), null);
        return null;
    }

    private static String phaseLabel(PhaseDTO p) {
        return p.getTitle() != null && !p.getTitle().isBlank() ? p.getTitle() : p.getIdentifier();
    }

    private static ResourceRef ref(Long id, String resourceType, String label) {
        return new ResourceRef(String.valueOf(id), resourceType, label);
    }

    private static String preferredLabelOf(ConceptAutocompleteDTO ac) {
        String label = ac.getConceptLabelToDisplay() != null ? ac.getConceptLabelToDisplay().getLabel() : null;
        if ((label == null || label.isBlank()) && ac.getOriginalPrefLabel() != null) {
            return ac.getOriginalPrefLabel();
        }
        return label;
    }

    private ResourceRef conceptResourceRef(Object raw, String lang) {
        ConceptDTO concept = null;
        String preferredLabel = null;
        if (raw instanceof ConceptDTO c) {
            concept = c;
        } else if (raw instanceof ConceptAutocompleteDTO ac) {
            concept = ac.concept();
            preferredLabel = preferredLabelOf(ac);
        }
        if (concept == null) {
            return null;
        }
        String label = preferredLabel;
        if (label == null || label.isBlank()) {
            try {
                label = labelService.findLabelOf(concept, lang).getLabel();
            } catch (RuntimeException ignored) {
                label = null;
            }
        }
        if (label == null || label.isBlank()) {
            label = concept.getExternalId();
        }
        return new ResourceRef(String.valueOf(concept.getId()), CONCEPTS, label);
    }

    private static MeasurementRef toMeasurementRef(Object raw) {
        if (raw instanceof MeasurementAnswerDTO m) {
            String symbol = m.getUnit() != null ? m.getUnit().getSymbol() : null;
            return new MeasurementRef(m.getNumericValue(), symbol, m.getNormalizedValue(), m.getComment());
        }
        return null;
    }
}
