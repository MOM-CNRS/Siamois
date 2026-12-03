package fr.siamois.ui.api.openapi.v1.service;

import fr.siamois.domain.models.actionunit.ActionUnit;
import fr.siamois.domain.models.form.config.FieldUnits;
import fr.siamois.domain.models.form.customfield.CustomField;
import fr.siamois.domain.models.form.customfield.actionunit.CustomFieldSelectOneActionUnit;
import fr.siamois.domain.models.form.customfield.basetypes.*;
import fr.siamois.domain.models.form.customfield.container.CustomFieldSelectMultipleContainer;
import fr.siamois.domain.models.form.customfield.person.CustomFieldSelectMultiplePerson;
import fr.siamois.domain.models.form.customfield.person.CustomFieldSelectOnePerson;
import fr.siamois.domain.models.form.customfield.phase.CustomFieldSelectMultiplePhase;
import fr.siamois.domain.models.form.customfield.recordingunit.CustomFieldMeasurement;
import fr.siamois.domain.models.form.customfield.recordingunit.CustomFieldSelectMultipleRecordingUnit;
import fr.siamois.domain.models.form.customfield.recordingunit.CustomFieldSelectOneRecordingUnit;
import fr.siamois.domain.models.form.customfield.spatialunit.CustomFieldSelectMultipleSpatialUnitTree;
import fr.siamois.domain.models.form.customfield.spatialunit.CustomFieldSelectOneSpatialUnit;
import fr.siamois.domain.models.form.customfield.specimen.CustomFieldSelectMultipleSpecimen;
import fr.siamois.domain.models.form.customfield.vocabulary.CustomFieldSelectMultiple;
import fr.siamois.domain.models.form.customfield.vocabulary.CustomFieldSelectMultipleFromFieldCode;
import fr.siamois.domain.models.form.customfield.vocabulary.CustomFieldSelectOne;
import fr.siamois.domain.models.form.customfield.vocabulary.CustomFieldSelectOneFromFieldCode;
import fr.siamois.domain.models.form.measurement.UnitDefinition;
import fr.siamois.domain.models.form.rules.FieldConstraint;
import fr.siamois.domain.services.form.FormService;
import fr.siamois.domain.services.form.rules.FieldRulesEvaluator;
import fr.siamois.domain.services.form.rules.RuleValues;
import fr.siamois.domain.services.vocabulary.FieldConfigurationService;
import fr.siamois.domain.models.exceptions.vocabulary.NoConfigForFieldException;
import fr.siamois.domain.models.form.customfield.vocabulary.CustomFieldConceptFromFieldCode;
import fr.siamois.domain.models.vocabulary.Concept;
import fr.siamois.dto.entity.vocabulary.ConceptDTO;
import fr.siamois.utils.context.ExecutionContextHolder;
import fr.siamois.dto.entity.MeasurementAnswerDTO;
import fr.siamois.dto.entity.StudyDTO;
import fr.siamois.dto.entity.DocumentDTO;
import fr.siamois.dto.entity.ContainerDTO;
import fr.siamois.dto.entity.PhaseDTO;
import fr.siamois.dto.entity.SpecimenDTO;
import fr.siamois.dto.entity.RecordingUnitDTO;
import fr.siamois.domain.services.form.OnTheFlyFieldService;
import fr.siamois.domain.models.settings.tableconfig.ConfigurableTable;
import fr.siamois.infrastructure.database.repositories.ContainerRepository;
import fr.siamois.infrastructure.database.repositories.PhaseRepository;
import fr.siamois.infrastructure.database.repositories.SpatialUnitRepository;
import fr.siamois.infrastructure.database.repositories.actionunit.ActionUnitRepository;
import fr.siamois.infrastructure.database.repositories.measurement.UnitDefinitionRepository;
import fr.siamois.infrastructure.database.repositories.person.PersonRepository;
import fr.siamois.infrastructure.database.repositories.recordingunit.RecordingUnitRepository;
import fr.siamois.infrastructure.database.repositories.specimen.SpecimenRepository;
import fr.siamois.infrastructure.database.repositories.vocabulary.ConceptRepository;
import fr.siamois.mapper.*;
import fr.siamois.ui.api.openapi.v1.mapper.geom.GeometryText;
import fr.siamois.ui.api.openapi.v1.mapper.geom.InvalidGeometryTextException;
import fr.siamois.ui.api.openapi.v1.request.recordingunit.FieldAnswerMaps;
import fr.siamois.ui.form.dto.CustomColUiDto;
import fr.siamois.ui.form.dto.FormUiDto;
import fr.siamois.ui.form.fieldsource.FieldSource;
import fr.siamois.ui.form.fieldsource.PanelFieldSource;
import fr.siamois.ui.viewmodel.CustomFormResponseViewModel;
import fr.siamois.ui.viewmodel.fieldanswer.CustomFieldAnswerViewModel;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.hibernate.Hibernate;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.*;
import java.util.function.Function;
import java.util.function.LongFunction;
import java.util.stream.Collectors;

/**
 * Applies a PATCH's {@code answers} (field id → {@code AnswerInput}) to an entity DTO, for every
 * entity whose form goes through {@link FormService} (recording unit, find, phase, container).
 * <p>
 * One implementation of the "raw JSON value → typed form value" coercion for every field kind, so
 * the four PATCH endpoints accept the same set of fields: each used to carry its own partial copy.
 * System fields are written onto the DTO (including clearing one with {@code value: null}, which
 * {@link FormService#updateJpaEntityFromResponse} alone skips); answers to additional fields are
 * returned for the caller to persist with its service's {@code save(dto, additionalAnswers)}.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FieldAnswerPatchService {

    private static final String RECORDING_UNIT_LABEL = "Unité d'enregistrement";

    private final FormService formService;
    private final OnTheFlyFieldService onTheFlyFieldService;
    private final ConceptRepository conceptRepository;
    private final ConceptMapper conceptMapper;
    private final PersonRepository personRepository;
    private final PersonMapper personMapper;
    private final ActionUnitRepository actionUnitRepository;
    private final ActionUnitSummaryMapper actionUnitSummaryMapper;
    private final SpatialUnitRepository spatialUnitRepository;
    private final SpatialUnitSummaryMapper spatialUnitSummaryMapper;
    private final RecordingUnitRepository recordingUnitRepository;
    private final RecordingUnitSummaryMapper recordingUnitSummaryMapper;
    private final PhaseRepository phaseRepository;
    private final PhaseMapper phaseMapper;
    private final ContainerRepository containerRepository;
    private final ContainerMapper containerMapper;
    private final SpecimenRepository specimenRepository;
    private final SpecimenSummaryMapper specimenSummaryMapper;
    private final UnitDefinitionMapper unitDefinitionMapper;
    private final UnitDefinitionRepository unitDefinitionRepository;
    private final FieldDefaultResolver fieldDefaultResolver;
    private final FieldConfigurationService fieldConfigurationService;

    /** Writes the configurable relation fields; absent where a test builds the service by hand. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    @org.springframework.context.annotation.Lazy
    private RelationFieldWriter relationFieldWriter;

    /**
     * @param dto           the entity DTO to write system fields onto
     * @param effectiveForm the entity's effective form (system fields + the type's active additional
     *                      fields) — only fields it contains can be written
     * @param answers       field id → {@code AnswerInput} / legacy raw value, as the request carries them
     * @param projectId     the entity's project: references to phases, containers, finds and
     *                      recording units must belong to it
     * @return the answers to the additional fields this patch touched, to be persisted by the caller
     */
    public Map<CustomField, CustomFieldAnswerViewModel> apply(Object dto,
                                                              FormUiDto effectiveForm,
                                                              Map<String, ?> answers,
                                                              Long projectId) {
        return apply(dto, effectiveForm, answers, projectId, true);
    }

    /**
     * Same as {@link #apply(Object, FormUiDto, Map, Long)}, but a field absent from the form, of a
     * kind the API cannot write, or whose value does not parse is skipped (and logged) instead of
     * failing the request with a 400 — kept for the mobile client's legacy payloads. A reference to
     * an entity that does not exist still fails.
     */
    public Map<CustomField, CustomFieldAnswerViewModel> applyLenient(Object dto,
                                                                     FormUiDto effectiveForm,
                                                                     Map<String, ?> answers,
                                                                     Long projectId) {
        return apply(dto, effectiveForm, answers, projectId, false);
    }

    /**
     * Same as {@link #applyLenient}, for a new entity: the form's defaults are applied under the request's
     * answers, so a field the request answers (even to clear it) keeps its own value. A default is applied
     * only to a field the answers so far leave enabled, so one that a rule disables stays empty, and a chain
     * of defaults ({@code nature} enabling a field with a default of its own) settles in a few rounds. A
     * default never fails the creation: one that cannot be applied is left out and logged.
     *
     * @param typeConceptId the entity's type, which the defaults' vocabulary is resolved for
     */
    public Map<CustomField, CustomFieldAnswerViewModel> applyOnCreate(Object dto,
                                                                      FormUiDto effectiveForm,
                                                                      Map<String, ?> answers,
                                                                      Long projectId,
                                                                      Long typeConceptId) {
        Map<String, ?> given = answers == null ? Map.of() : answers;
        Map<String, Object> defaults = fieldDefaultResolver.defaultsOf(effectiveForm, projectId, typeConceptId, given.keySet());
        return apply(dto, effectiveForm, given, projectId, false, defaults);
    }

    private Map<CustomField, CustomFieldAnswerViewModel> apply(Object dto,
                                                               FormUiDto effectiveForm,
                                                               Map<String, ?> answers,
                                                               Long projectId,
                                                               boolean strict) {
        return apply(dto, effectiveForm, answers, projectId, strict, Map.of());
    }

    private Map<CustomField, CustomFieldAnswerViewModel> apply(Object dto,
                                                               FormUiDto effectiveForm,
                                                               Map<String, ?> answers,
                                                               Long projectId,
                                                               boolean strict,
                                                               Map<String, Object> defaults) {
        if ((answers == null || answers.isEmpty()) && defaults.isEmpty()) return Map.of();

        // The measurements added on the fly to this very record are part of its form too.
        effectiveForm = withOnTheFlyFields(effectiveForm, dto);
        FieldSource fieldSource = new PanelFieldSource(effectiveForm);
        CustomFormResponseViewModel response = formService.initOrReuseResponse(null, dto, fieldSource, true);

        // Every field's value once the patch is applied — what the form's rules are checked against.
        Map<Long, Object> values = new HashMap<>();
        for (CustomField field : fieldSource.getAllFields()) {
            values.put(field.getId(), formService.readAnswerValueForApi(viewModelOf(response, field)));
        }
        Patch patch = new Patch(dto, fieldSource, effectiveForm, response, projectId, strict, values,
                typeConceptIdOf(dto));
        if (answers != null) {
            for (Map.Entry<String, ?> entry : answers.entrySet()) {
                applyEntry(entry, patch);
            }
        }
        applyDefaults(defaults, patch);

        checkRules(effectiveForm, values, patch.written, strict, patch.typeConceptId, projectId);

        formService.updateJpaEntityFromResponse(response, dto);
        patch.clearedSystemFields.forEach(field -> formService.clearSystemField(dto, field));
        return patch.touchedAdditional;
    }

    /**
     * Writes the defaults whose field the rules leave enabled given everything written so far. Repeated
     * while a round enables a new one, since a default can enable another field that has its own.
     */
    private void applyDefaults(Map<String, Object> defaults, Patch patch) {
        Map<String, Object> pending = new LinkedHashMap<>(defaults);
        boolean progress = !pending.isEmpty();
        while (progress) {
            progress = false;
            Map<Long, FieldRulesEvaluator.FieldState> states =
                    new FieldRulesEvaluator().evaluate(ruledColumns(patch.effectiveForm), patch.values::get,
                            patch.typeConceptId == null ? null : String.valueOf(patch.typeConceptId));
            for (Iterator<Map.Entry<String, Object>> it = pending.entrySet().iterator(); it.hasNext(); ) {
                Map.Entry<String, Object> entry = it.next();
                FieldRulesEvaluator.FieldState state = states.get(Long.parseLong(entry.getKey()));
                if (state != null && !state.enabled()) continue;
                it.remove();
                int before = patch.written.size();
                applyEntry(entry, patch);
                progress |= patch.written.size() > before;
            }
        }
        pending.keySet().forEach(key -> log.debug("Valeur par défaut du champ {} ignorée : le champ est inactif", key));
    }

    private FormUiDto withOnTheFlyFields(FormUiDto form, Object dto) {
        if (dto instanceof RecordingUnitDTO d) return onTheFlyFieldService.withOnTheFlyFields(form, ConfigurableTable.UE, d.getId());
        if (dto instanceof SpecimenDTO d) return onTheFlyFieldService.withOnTheFlyFields(form, ConfigurableTable.MOBILIER, d.getId());
        if (dto instanceof PhaseDTO d) return onTheFlyFieldService.withOnTheFlyFields(form, ConfigurableTable.PHASE, d.getId());
        if (dto instanceof ContainerDTO d) return onTheFlyFieldService.withOnTheFlyFields(form, ConfigurableTable.CONTENANT, d.getId());
        if (dto instanceof DocumentDTO d) return onTheFlyFieldService.withOnTheFlyFields(form, ConfigurableTable.DOCUMENT, d.getId());
        if (dto instanceof StudyDTO d) return onTheFlyFieldService.withOnTheFlyFields(form, ConfigurableTable.STUDY, d.getId());
        return form;
    }

    /** What one {@code apply} call carries from answer to answer. */
    private static final class Patch {
        final Object dto;
        final FieldSource fieldSource;
        final FormUiDto effectiveForm;
        final CustomFormResponseViewModel response;
        final Long projectId;
        final boolean strict;
        final Map<Long, Object> values;
        final Long typeConceptId;
        final List<CustomField> written = new ArrayList<>();
        final Map<CustomField, CustomFieldAnswerViewModel> touchedAdditional = new HashMap<>();
        final List<CustomField> clearedSystemFields = new ArrayList<>();

        Patch(Object dto, FieldSource fieldSource, FormUiDto effectiveForm, CustomFormResponseViewModel response,
              Long projectId, boolean strict, Map<Long, Object> values, Long typeConceptId) {
            this.dto = dto;
            this.fieldSource = fieldSource;
            this.effectiveForm = effectiveForm;
            this.response = response;
            this.projectId = projectId;
            this.strict = strict;
            this.values = values;
            this.typeConceptId = typeConceptId;
        }
    }

    /** One {@code fieldId: value} of the patch: skipped (lenient), refused (strict) or written onto the response. */
    private void applyEntry(Map.Entry<String, ?> entry, Patch patch) {
        CustomField field;
        CustomFieldAnswerViewModel viewModel;
        FieldAnswerMaps.Delta delta;
        try {
            field = requireField(patch.fieldSource, entry.getKey());
            // A column the form marks readOnly — the project the entity belongs to, a generated
            // identifier — is never written: moving a recording unit to another project is not
            // an edit.
            if (isReadOnlyIn(patch.effectiveForm, field)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Champ non modifiable : " + field.getId());
            }
            if (relationFieldWriter != null && relationFieldWriter.handles(field)) {
                // The links are written by their own service, whatever the form's view model holds.
                relationFieldWriter.write(field, patch.dto, entry.getValue(), patch.projectId);
                patch.written.add(field);
                return;
            }
            viewModel = viewModelOf(patch.response, field);
            if (viewModel == null) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Champ non modifiable : " + field.getId());
            }
            delta = FieldAnswerMaps.delta(entry.getValue());
            if (delta != null && !isMultiple(field)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "add/remove ne s'appliquent qu'à un champ multivalué : " + field.getId());
            }
        } catch (ResponseStatusException e) {
            if (patch.strict) throw e;
            log.debug("Réponse ignorée pour le champ {} : {}", entry.getKey(), e.getReason());
            return;
        }
        Object raw = delta != null ? null : FieldAnswerMaps.unwrap(entry.getValue());
        if (delta == null && raw == null && isMultiple(field)) {
            return; // "values: null" = leave the multi-value field untouched ("values: []" clears it)
        }
        TypedValue typed = typedValue(field, viewModel, delta, raw, patch);
        if (typed == null) return;
        formService.applyTypedValueToAnswer(viewModel, typed.value());
        patch.values.put(field.getId(), typed.value());
        patch.written.add(field);

        recordWrite(patch, field, viewModel, delta == null && raw == null);
    }

    /**
     * What a written answer leaves for the caller: a system field is cleared on the entity when the
     * answer was explicitly emptied, an additional one is persisted from its view model. A delta is
     * never "emptied": its result is already on the view model, and nulling the property afterwards
     * would throw that result away.
     */
    private static void recordWrite(Patch patch, CustomField field, CustomFieldAnswerViewModel viewModel, boolean emptied) {
        if (!Boolean.TRUE.equals(field.getIsSystemField())) {
            patch.touchedAdditional.put(field, viewModel);
        } else if (emptied) {
            patch.clearedSystemFields.add(field);
        }
    }

    /** A value ready for the view model (possibly null: a cleared field). */
    private record TypedValue(Object value) {
    }

    /** The typed value of an answer, or null when the (lenient) patch leaves that answer out. */
    private TypedValue typedValue(CustomField field, CustomFieldAnswerViewModel viewModel, FieldAnswerMaps.Delta delta,
                                  Object raw, Patch patch) {
        if (delta != null) {
            return new TypedValue(applyDelta(field, viewModel, delta, patch.projectId));
        }
        if (raw == null) {
            return new TypedValue(emptyValueOf(field));
        }
        if (!patch.strict && !isWritable(field)) {
            log.debug("Type de champ non pris en charge pour l'API v1, réponse ignorée : {}", field.getClass().getSimpleName());
            return null;
        }
        try {
            return new TypedValue(coerce(field, raw, patch.projectId, unitsOfColumn(patch.effectiveForm, field)));
        } catch (InvalidAnswerValueException e) {
            if (patch.strict) throw e;
            log.warn("Valeur ignorée pour le champ {} : {}", field.getId(), e.getReason());
            return null;
        }
    }

    /**
     * The form's conditional rules, for the fields this patch wrote — never for the others: a value
     * a change elsewhere made incoherent is kept (and flagged by the client), not refused. Refused
     * with a 400: a value in a field the rules disable (clearing it is always accepted), a required
     * field left empty, a value breaking an ordering constraint with another field (either side), a
     * concept outside the ones related to the answer a dependent list follows. The lenient (mobile
     * legacy) path logs instead: an offline record is kept, its client flags it.
     */
    private void checkRules(FormUiDto form, Map<Long, Object> values, List<CustomField> written, boolean strict,
                            Long typeConceptId, Long projectId) {
        if (written.isEmpty()) return;
        List<FieldRulesEvaluator.RuledColumn> columns = ruledColumns(form);
        Map<Long, FieldRulesEvaluator.FieldState> states = new FieldRulesEvaluator().evaluate(columns, values::get,
                typeConceptId == null ? null : String.valueOf(typeConceptId));
        for (CustomField field : written) {
            FieldRulesEvaluator.FieldState state = states.get(field.getId());
            String violation = state == null ? null : violationOf(field, values.get(field.getId()), state, projectId);
            if (violation == null) continue;
            if (strict) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, violation);
            log.warn("Règle de formulaire non respectée, réponse conservée : {}", violation);
        }
    }

    private String violationOf(CustomField field, Object value, FieldRulesEvaluator.FieldState state, Long projectId) {
        long fieldId = field.getId();
        boolean empty = RuleValues.isEmpty(value);
        if (!state.enabled() && !empty) {
            return "Champ inactif avec les réponses actuelles : " + fieldId;
        }
        if (state.required() && empty) {
            return "Champ obligatoire : " + fieldId;
        }
        for (FieldRulesEvaluator.Incoherence incoherence : state.incoherent()) {
            if (incoherence.kind() == FieldRulesEvaluator.IncoherenceKind.CONSTRAINT) {
                return "Valeur incompatible avec le champ " + incoherence.otherFieldId() + " (" + describe(incoherence.op()) + ") : " + fieldId;
            }
        }
        FieldRulesEvaluator.OptionsContext options = state.optionsContext();
        if (!empty && options != null && "RELATED_CONCEPTS".equals(options.kind())) {
            return relatedConceptsViolation(fieldId, value, options);
        }
        if (!empty && options != null && "RELATED_TO_TYPE".equals(options.kind())) {
            return relatedToTypeViolation(field, value, options, projectId);
        }
        // REF_MATCH is only applied client side for now (the picker's own filter).
        return null;
    }

    private String relatedConceptsViolation(long fieldId, Object value, FieldRulesEvaluator.OptionsContext options) {
        if (options.value() == null) {
            return "Renseignez d'abord le champ " + options.parentFieldId() + " : " + fieldId;
        }
        long parent = Long.parseLong(options.value());
        for (Object id : RuleValues.scalarsOf(value)) {
            if (!conceptRepository.isRelated(parent, Long.parseLong(String.valueOf(id)))) {
                return "Concept " + id + " hors de la liste liée au champ " + options.parentFieldId() + " : " + fieldId;
            }
        }
        return null;
    }

    /**
     * A value must be one the thesaurus relates to the record's type — unless the type is related to no value of this
     * field (or there is no type yet, or no way to tell), in which case the whole list stands.
     */
    private String relatedToTypeViolation(CustomField field, Object value, FieldRulesEvaluator.OptionsContext options, Long projectId) {
        var context = ExecutionContextHolder.get();
        if (options.value() == null || !(field instanceof CustomFieldConceptFromFieldCode fromFieldCode) || context == null) {
            return null;
        }
        Concept type = conceptRepository.findById(Long.parseLong(options.value())).orElse(null);
        if (type == null) return null;
        try {
            if (fieldConfigurationService.fetchAutocompleteRelated(context, fromFieldCode.getFieldCode(), type, null, projectId).isEmpty()) {
                return null;
            }
        } catch (NoConfigForFieldException e) {
            return null;
        }
        long typeId = type.getId();
        for (Object id : RuleValues.scalarsOf(value)) {
            if (!conceptRepository.isRelated(typeId, Long.parseLong(String.valueOf(id)))) {
                return "Concept " + id + " hors de la liste liée au type de la fiche : " + field.getId();
            }
        }
        return null;
    }

    /** The concept id of the type of an entity DTO, null when it has none (or is not one of the typed entities). */
    private static Long typeConceptIdOf(Object dto) {
        ConceptDTO type = null;
        if (dto instanceof RecordingUnitDTO d) type = d.getType();
        else if (dto instanceof SpecimenDTO d) type = d.getType();
        else if (dto instanceof PhaseDTO d) type = d.getType();
        else if (dto instanceof ContainerDTO d) type = d.getType();
        else if (dto instanceof DocumentDTO d) type = d.getType();
        else if (dto instanceof StudyDTO d) type = d.getType();
        return type == null ? null : type.getId();
    }

    private static String describe(FieldConstraint.Op op) {
        return switch (op) {
            case GT -> "doit être supérieure";
            case GTE -> "doit être supérieure ou égale";
            case LT -> "doit être inférieure";
            case LTE -> "doit être inférieure ou égale";
        };
    }

    private static List<FieldRulesEvaluator.RuledColumn> ruledColumns(FormUiDto form) {
        if (form == null || form.getLayout() == null) return List.of();
        return form.getLayout().stream()
                .filter(Objects::nonNull)
                .flatMap(panel -> panel.getRows() == null ? java.util.stream.Stream.empty() : panel.getRows().stream())
                .flatMap(row -> row.getColumns() == null ? java.util.stream.Stream.empty() : row.getColumns().stream())
                .filter(column -> column.getField() != null && column.getField().getId() != null)
                .map(column -> new FieldRulesEvaluator.RuledColumn(column.getField().getId(), column.isRequired(), column.getRules()))
                .toList();
    }

    private static CustomField requireField(FieldSource fieldSource, String key) {
        long fieldId;
        try {
            fieldId = Long.parseLong(key);
        } catch (NumberFormatException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Identifiant de champ invalide : " + key);
        }
        CustomField field = fieldSource.findFieldById(fieldId);
        if (field == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Champ absent du formulaire de l'entité : " + key);
        }
        return field;
    }

    /** Whether {@code form} lays {@code field} out in a readOnly column. */
    static boolean isReadOnlyIn(FormUiDto form, CustomField field) {
        if (form == null || form.getLayout() == null || field == null || field.getId() == null) return false;
        return form.getLayout().stream()
                .filter(Objects::nonNull)
                .flatMap(panel -> panel.getRows() == null ? java.util.stream.Stream.empty() : panel.getRows().stream())
                .flatMap(row -> row.getColumns() == null ? java.util.stream.Stream.empty() : row.getColumns().stream())
                .anyMatch(column -> column.isReadOnly() && column.getField() != null
                        && Objects.equals(column.getField().getId(), field.getId()));
    }

    private static CustomFieldAnswerViewModel viewModelOf(CustomFormResponseViewModel response, CustomField field) {
        if (response.getAnswers() == null) return null;
        CustomFieldAnswerViewModel direct = response.getAnswers().get(field);
        if (direct != null) return direct;
        return response.getAnswers().entrySet().stream()
                .filter(e -> e.getKey() != null && Objects.equals(e.getKey().getId(), field.getId()))
                .map(Map.Entry::getValue)
                .findFirst()
                .orElse(null);
    }

    private static boolean isWritable(CustomField field) {
        Object f = Hibernate.unproxy(field);
        return isMultiple(field)
                || f instanceof CustomFieldText || f instanceof CustomFieldInteger || f instanceof CustomFieldDecimal
                || f instanceof CustomFieldDateTime || f instanceof CustomFieldMeasurement || f instanceof CustomFieldBoolean
                || f instanceof CustomFieldSelectOneFromFieldCode || f instanceof CustomFieldSelectOne
                || f instanceof CustomFieldSelectOnePerson || f instanceof CustomFieldSelectOneActionUnit
                || f instanceof CustomFieldSelectOneSpatialUnit
                || f instanceof CustomFieldSelectOneRecordingUnit;
    }

    private static boolean isMultiple(CustomField field) {
        Object f = Hibernate.unproxy(field);
        return f instanceof CustomFieldSelectMultipleFromFieldCode
                || f instanceof CustomFieldSelectMultiple
                || f instanceof CustomFieldSelectMultiplePerson
                || f instanceof CustomFieldSelectMultipleSpatialUnitTree
                || f instanceof CustomFieldSelectMultipleRecordingUnit
                || f instanceof CustomFieldSelectMultiplePhase
                || f instanceof CustomFieldSelectMultipleContainer
                || f instanceof CustomFieldSelectMultipleSpecimen;
    }

    /**
     * The field's current values with {@code delta} applied: its removed ids taken out, its added
     * ones (each checked like any written value) appended. What the field holds is only ever read
     * from the entity here, never from the client — which may have seen a truncated list of it.
     */
    private Object applyDelta(CustomField field, CustomFieldAnswerViewModel viewModel, FieldAnswerMaps.Delta delta,
                              Long projectId) {
        Object current = formService.readAnswerValueForApi(viewModel);
        // A value already there is ignored, not checked again.
        Set<Long> held = new HashSet<>();
        if (current instanceof Collection<?> c) c.forEach(item -> held.add(idOf(item)));
        List<Object> toAdd = delta.add().stream().filter(id -> !held.contains(idOf(id))).toList();
        Collection<?> added = toAdd.isEmpty() ? List.of() : (Collection<?>) coerce(field, toAdd, projectId);
        @SuppressWarnings("unchecked")
        Collection<Object> empty = (Collection<Object>) emptyValueOf(field);
        return delta.applyTo(current instanceof Collection<?> c ? c : null, added,
                FieldAnswerPatchService::idOf, empty);
    }

    /** The id a value of a multi-valued field — a DTO, or a raw id from the request — is referenced by. */
    private static Long idOf(Object item) {
        Long id;
        try {
            id = extractLongId(item);
        } catch (NumberFormatException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Identifiant numérique attendu : " + item);
        }
        if (id != null) return id;
        try {
            Object value = item.getClass().getMethod("getId").invoke(item);
            return value instanceof Number n ? n.longValue() : null;
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Valeur sans identifiant : " + item.getClass().getName(), e);
        }
    }

    /** What the view model takes for "cleared": an empty collection for multi-value fields (their handlers skip null). */
    private Object emptyValueOf(CustomField field) {
        Object f = Hibernate.unproxy(field);
        if (f instanceof CustomFieldSelectMultipleSpatialUnitTree
                || f instanceof CustomFieldSelectMultipleRecordingUnit
                || f instanceof CustomFieldSelectMultiplePhase
                || f instanceof CustomFieldSelectMultipleContainer) {
            return new LinkedHashSet<>();
        }
        if (isMultiple(field)) return new ArrayList<>();
        return null;
    }

    // ========== Coercion: raw JSON value → the typed value FormService's view-model handlers take ==========

    /** Marks a field kind a coercion step does not handle. */
    private static final Object UNHANDLED = new Object();

    private Object coerce(CustomField field, Object raw, Long projectId) {
        return coerce(field, raw, projectId, null);
    }

    /**
     * @param columnUnits the units the form configuration offers a measurement, null for the
     *                    field's own: see {@link #unitOf}
     */
    private Object coerce(CustomField field, Object raw, Long projectId, FieldUnits columnUnits) {
        Object f = Hibernate.unproxy(field);
        try {
            Object value = coerceScalar(f, raw, columnUnits);
            if (value == UNHANDLED) value = coerceReference(f, raw, projectId);
            if (value != UNHANDLED) return value;
        } catch (NumberFormatException | DateTimeParseException | InvalidGeometryTextException e) {
            // Only a value that does not parse; any other failure is a bug and must surface.
            throw new InvalidAnswerValueException("Valeur invalide pour le champ " + field.getId() + " : " + e.getMessage(), e);
        }
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                "Ce type de champ n'est pas modifiable via l'API : " + f.getClass().getSimpleName());
    }


    private Object coerceScalar(Object f, Object raw, FieldUnits columnUnits) {
        if (f instanceof CustomFieldGeometry geometry) return toGeometryText(geometry, raw);
        if (f instanceof CustomFieldText) return String.valueOf(raw);
        if (f instanceof CustomFieldInteger) return raw instanceof Number n ? n.intValue() : Integer.parseInt(String.valueOf(raw).trim());
        if (f instanceof CustomFieldDecimal) return toDouble(raw);
        if (f instanceof CustomFieldBoolean) return toBoolean(raw);
        if (f instanceof CustomFieldDateTime) return toOffsetDateTime(raw);
        if (f instanceof CustomFieldMeasurement measurement) return toMeasurement(raw, measurement, columnUnits);
        return UNHANDLED;
    }

    /**
     * A geometry's WKT or EWKT, checked: the record's own geometry must be of a type the API carries
     * (FormService turns it into one, keeping the current SRID when the text names none), an additional
     * geometry field is kept as its text, so it only has to be readable.
     */
    private static String toGeometryText(CustomFieldGeometry field, Object raw) {
        String text = String.valueOf(raw).strip();
        if (Boolean.TRUE.equals(field.getIsSystemField())) {
            GeometryText.parse(text, null);
        } else {
            GeometryText.requireReadable(text);
        }
        return text;
    }

    private Object coerceReference(Object f, Object raw, Long projectId) {
        if (f instanceof CustomFieldSelectOneFromFieldCode || f instanceof CustomFieldSelectOne) {
            return one(raw, "Concept", conceptRepository::findById, conceptMapper::convert);
        }
        if (f instanceof CustomFieldSelectMultipleFromFieldCode || f instanceof CustomFieldSelectMultiple) {
            return new ArrayList<>(many(raw, "Concept", conceptRepository::findById, conceptMapper::convert));
        }
        if (f instanceof CustomFieldSelectOnePerson) return one(raw, "Personne", personRepository::findById, personMapper::convert);
        if (f instanceof CustomFieldSelectMultiplePerson) {
            return new ArrayList<>(many(raw, "Personne", personRepository::findById, personMapper::convert));
        }
        if (f instanceof CustomFieldSelectOneActionUnit) {
            return one(raw, "Projet", actionUnitRepository::findById, actionUnitSummaryMapper::convert);
        }
        if (f instanceof CustomFieldSelectOneSpatialUnit) {
            return one(raw, "Unité spatiale", spatialUnitRepository::findById, spatialUnitSummaryMapper::convert);
        }
        if (f instanceof CustomFieldSelectMultipleSpatialUnitTree) {
            return many(raw, "Unité spatiale", spatialUnitRepository::findById, spatialUnitSummaryMapper::convert);
        }
        if (f instanceof CustomFieldSelectOneRecordingUnit) {
            return one(raw, RECORDING_UNIT_LABEL, id -> recordingUnitRepository.findById(id)
                    .map(ru -> inProject(ru.getActionUnit(), projectId, RECORDING_UNIT_LABEL, id, ru)), recordingUnitSummaryMapper::convert);
        }
        if (f instanceof CustomFieldSelectMultipleRecordingUnit) {
            return many(raw, RECORDING_UNIT_LABEL, id -> recordingUnitRepository.findById(id)
                    .map(ru -> inProject(ru.getActionUnit(), projectId, RECORDING_UNIT_LABEL, id, ru)), recordingUnitSummaryMapper::convert);
        }
        if (f instanceof CustomFieldSelectMultiplePhase) {
            return many(raw, "Phase", id -> phaseRepository.findById(id)
                    .map(p -> inProject(p.getActionUnit(), projectId, "Phase", id, p)), phaseMapper::convert);
        }
        if (f instanceof CustomFieldSelectMultipleContainer) {
            return many(raw, "Contenant", id -> containerRepository.findById(id)
                    .map(c -> inProject(c.getActionUnit(), projectId, "Contenant", id, c)), containerMapper::convert);
        }
        if (f instanceof CustomFieldSelectMultipleSpecimen) {
            return new ArrayList<>(many(raw, "Mobilier", id -> specimenRepository.findById(id)
                    .map(s -> inProject(s.getActionUnit(), projectId, "Mobilier", id, s)), specimenSummaryMapper::convert));
        }
        return UNHANDLED;
    }

    private static <E> E inProject(ActionUnit actionUnit, Long projectId, String label, long id, E entity) {
        if (projectId != null && actionUnit != null && !Objects.equals(actionUnit.getId(), projectId)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, label + " hors projet : " + id);
        }
        return entity;
    }

    private static <E, D> D one(Object raw, String label, LongFunction<Optional<E>> find, Function<E, D> convert) {
        long id = requireLongId(raw, label);
        return find.apply(id).map(convert)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, label + " introuvable : " + id));
    }

    /** A LinkedHashSet, keeping the picked order: the Set-based view-model handlers require a Set. */
    private static <E, D> Set<D> many(Object raw, String label, LongFunction<Optional<E>> find, Function<E, D> convert) {
        Collection<?> items = raw instanceof Collection<?> c ? c : List.of(raw);
        return items.stream()
                .map(item -> one(item, label, find, convert))
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    private static Double toDouble(Object raw) {
        if (raw instanceof Number n) return n.doubleValue();
        return Double.parseDouble(String.valueOf(raw).trim().replace(',', '.'));
    }

    /** ISO date-time, or a bare ISO date (what the React date picker sends) taken at midnight UTC. */
    private static OffsetDateTime toOffsetDateTime(Object raw) {
        if (raw instanceof OffsetDateTime odt) return odt;
        String s = String.valueOf(raw).trim();
        if (s.length() == 10) return LocalDate.parse(s).atStartOfDay().atOffset(ZoneOffset.UTC);
        return OffsetDateTime.parse(s);
    }

    private MeasurementAnswerDTO toMeasurement(Object raw, CustomFieldMeasurement field, FieldUnits columnUnits) {
        if (!(raw instanceof Map<?, ?>) && !(raw instanceof Number)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Mesure invalide : objet { numericValue, comment? } ou nombre attendu");
        }
        MeasurementAnswerDTO dto = new MeasurementAnswerDTO();
        if (raw instanceof Map<?, ?> map) {
            Object numeric = map.get("numericValue");
            if (hasText(numeric)) dto.setNumericValue(toDouble(numeric));
            Object comment = map.get("comment");
            if (hasText(comment)) dto.setComment(String.valueOf(comment).trim());
        } else {
            dto.setNumericValue(toDouble(raw));
        }
        UnitDefinition unit = unitOf(raw, field, columnUnits);
        if (unit != null) {
            dto.setUnit(unitDefinitionMapper.convert(unit));
        }
        return dto;
    }

    /**
     * The unit a measurement is entered in: the symbol the client sent when the field offers it,
     * the field's own unit when it sent none. A symbol the field does not offer is refused, since
     * the number would be stored under a unit nobody chose for this field.
     */
    private UnitDefinition unitOf(Object raw, CustomFieldMeasurement field, FieldUnits columnUnits) {
        Object symbol = raw instanceof Map<?, ?> map ? map.get("symbol") : null;
        boolean configured = columnUnits != null && !columnUnits.isEmpty();
        if (!hasText(symbol)) {
            return configured ? catalogueUnit(columnUnits.defaultSymbol(), field) : field.getUnit();
        }
        String wanted = String.valueOf(symbol).trim();
        if (configured) {
            if (!columnUnits.symbols().contains(wanted)) throw unitRefused(wanted, field);
            return catalogueUnit(wanted, field);
        }
        return field.unitsToChooseFrom().stream()
                .filter(u -> wanted.equals(u.getSymbol()))
                .findFirst()
                .orElseThrow(() -> unitRefused(wanted, field));
    }

    private static ResponseStatusException unitRefused(String symbol, CustomFieldMeasurement field) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST,
                "Unité « " + symbol + " » non proposée par le champ " + field.getId());
    }

    /** The catalogue unit of a symbol: the field's own when it is that one, the one of its dimension otherwise. */
    private UnitDefinition catalogueUnit(String symbol, CustomFieldMeasurement field) {
        if (field.getUnit() != null && symbol.equals(field.getUnit().getSymbol())) return field.getUnit();
        UnitDefinition.Dimension dimension = field.getUnit() == null ? null : field.getUnit().getDimension();
        return unitDefinitionRepository.findAllByOrderByLabelAsc().stream()
                .filter(u -> symbol.equals(u.getSymbol()) && (dimension == null || u.getDimension() == dimension))
                .findFirst()
                .orElseThrow(() -> unitRefused(symbol, field));
    }

    /** The units the form's column of this field offers, null when the form sets none. */
    private static FieldUnits unitsOfColumn(FormUiDto form, CustomField field) {
        if (form == null || form.getLayout() == null || field == null) return null;
        return form.getLayout().stream()
                .filter(Objects::nonNull)
                .flatMap(panel -> panel.getRows() == null ? java.util.stream.Stream.empty() : panel.getRows().stream())
                .flatMap(row -> row.getColumns() == null ? java.util.stream.Stream.empty() : row.getColumns().stream())
                .filter(column -> column.getField() != null && Objects.equals(column.getField().getId(), field.getId()))
                .map(CustomColUiDto::getUnits)
                .filter(Objects::nonNull)
                .findFirst().orElse(null);
    }

    private static Boolean toBoolean(Object raw) {
        if (raw instanceof Boolean b) return b;
        String text = String.valueOf(raw).trim();
        if ("true".equalsIgnoreCase(text)) return Boolean.TRUE;
        if ("false".equalsIgnoreCase(text)) return Boolean.FALSE;
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Booléen invalide : true ou false attendu");
    }

    private static boolean hasText(Object value) {
        return value != null && !String.valueOf(value).isBlank();
    }

    private static long requireLongId(Object raw, String label) {
        Long id = extractLongId(raw);
        if (id == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Identifiant numérique attendu pour " + label.toLowerCase(Locale.ROOT));
        }
        return id;
    }

    private static Long extractLongId(Object raw) {
        if (raw instanceof Number n) return n.longValue();
        if (raw instanceof Map<?, ?> m) {
            Object id = m.get("id");
            if (id == null) id = m.get("resourceId");
            if (id == null) id = m.get("conceptId");
            return extractLongId(id);
        }
        if (raw instanceof String s && !s.isBlank()) return Long.parseLong(s.trim());
        return null;
    }

    /** A value that does not parse for its field — a 400, or skipped by {@link #applyLenient}. */
    private static final class InvalidAnswerValueException extends ResponseStatusException {
        InvalidAnswerValueException(String reason, Throwable cause) {
            super(HttpStatus.BAD_REQUEST, reason, cause);
        }
    }
}
