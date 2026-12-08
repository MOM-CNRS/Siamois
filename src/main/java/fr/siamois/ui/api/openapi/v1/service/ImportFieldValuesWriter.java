package fr.siamois.ui.api.openapi.v1.service;

import fr.siamois.domain.models.form.customfield.CustomFieldRelation;
import fr.siamois.domain.models.UserInfo;
import fr.siamois.domain.models.exceptions.vocabulary.NoConfigForFieldException;
import fr.siamois.domain.models.misc.ImportProgress;
import fr.siamois.domain.models.form.customfield.CustomField;
import fr.siamois.domain.models.form.customfield.basetypes.CustomFieldBoolean;
import fr.siamois.domain.models.form.customfield.basetypes.CustomFieldDateTime;
import fr.siamois.domain.models.form.customfield.basetypes.CustomFieldDecimal;
import fr.siamois.domain.models.form.customfield.basetypes.CustomFieldInteger;
import fr.siamois.domain.models.form.customfield.basetypes.CustomFieldText;
import fr.siamois.domain.models.form.customfield.recordingunit.CustomFieldMeasurement;
import fr.siamois.domain.models.form.customfield.spatialunit.CustomFieldSelectOneSpatialUnit;
import fr.siamois.domain.models.form.customfield.vocabulary.CustomFieldConcept;
import fr.siamois.domain.models.form.customfield.vocabulary.CustomFieldSelectMultiple;
import fr.siamois.domain.models.form.customfield.vocabulary.CustomFieldSelectMultipleFromFieldCode;
import fr.siamois.domain.models.misc.SeedCounts;
import fr.siamois.domain.models.settings.tableconfig.ConfigurableTable;
import fr.siamois.domain.models.vocabulary.Concept;
import fr.siamois.domain.services.ContainerService;
import fr.siamois.domain.services.PhaseService;
import fr.siamois.domain.services.document.DocumentService;
import fr.siamois.domain.services.form.CustomFieldAnswerService;
import fr.siamois.domain.services.form.EffectiveFormResolver;
import fr.siamois.domain.services.recordingunit.RecordingUnitService;
import fr.siamois.domain.services.specimen.SpecimenService;
import fr.siamois.domain.services.study.StudyService;
import fr.siamois.domain.services.vocabulary.FieldConfigurationService;
import fr.siamois.dto.entity.*;
import fr.siamois.infrastructure.database.initializer.seeder.ProjectFieldValues;
import fr.siamois.infrastructure.database.repositories.ContainerRepository;
import fr.siamois.infrastructure.database.repositories.DocumentRepository;
import fr.siamois.infrastructure.database.repositories.StudyRepository;
import fr.siamois.infrastructure.database.repositories.vocabulary.dto.ConceptAutocompleteDTO;
import fr.siamois.infrastructure.dataimport.ImportSchema;
import fr.siamois.infrastructure.dataimport.ProjectFieldKeys;
import fr.siamois.ui.api.openapi.v1.OpenApiExecutionContext;
import fr.siamois.ui.form.dto.CustomColUiDto;
import fr.siamois.ui.form.dto.FormUiDto;
import fr.siamois.ui.table.definitions.SystemFieldCatalog;
import fr.siamois.ui.viewmodel.fieldanswer.CustomFieldAnswerViewModel;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import org.hibernate.Hibernate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.util.*;

/**
 * Writes the values an imported file gives to fields of the project, through the same form and the same
 * {@link FieldAnswerPatchService} as the record's own page, so the same rules apply. A value that cannot be written
 * is reported and left out; the rest of the import stands.
 * <p>
 * Persons and links to records other than a place are not written yet.
 */
@Service
@RequiredArgsConstructor
public class ImportFieldValuesWriter {

    private static final int MAX_WARNINGS = 200;

    /**
     * The import is one transaction: records left in the persistence context are checked for changes at every following
     * query, which makes each record slower than the one before. It is emptied every so many records.
     */
    private static final int RECORDS_PER_FLUSH = 20;

    private final EffectiveFormResolver effectiveFormResolver;
    private final FieldAnswerPatchService fieldAnswerPatchService;
    private final FieldConfigurationService fieldConfigurationService;
    private final RecordingUnitService recordingUnitService;
    private final SpecimenService specimenService;
    private final PhaseService phaseService;
    private final ContainerService containerService;
    private final DocumentService documentService;
    private final StudyService studyService;
    private final CustomFieldAnswerService customFieldAnswerService;
    private final DocumentRepository documentRepository;
    private final ContainerRepository containerRepository;
    private final StudyRepository studyRepository;
    private final ImportPlaces places;

    @PersistenceContext
    private EntityManager entityManager;

    /** What is read once for many lines: a file repeats the same types and terms on thousands of them. */
    private static final class Cache {
        private final Map<TermKey, Long> terms = new HashMap<>();
        /** Emptied with the persistence context, whose fields the forms hold. */
        private final Map<FormKey, FormUiDto> forms = new HashMap<>();
        private int pending;
    }

    private record FormKey(ConfigurableTable table, Long typeId) {
    }

    /**
     * A record ready to be patched: its form's table and type, how it is saved, and how the answers to the project's
     * own fields are saved when nothing of the record itself changed.
     */
    private record Target(Object dto, ConfigurableTable table, Long typeId,
                          java.util.function.Consumer<Map<CustomField, CustomFieldAnswerViewModel>> save,
                          java.util.function.Consumer<Map<CustomField, CustomFieldAnswerViewModel>> saveAnswers) {
    }

    public void write(List<ProjectFieldValues> lines, ActionUnitDTO project, UserInfo userInfo, SeedCounts seedCounts,
                      ImportProgress progress) {
        if (lines.isEmpty()) return;
        Map<String, Map<String, List<Long>>> idsByTable = new HashMap<>();
        // The seeding steps before this one leave what they loaded: thousands of records on a real file
        emptyPersistenceContext();
        Cache cache = new Cache();
        for (ProjectFieldValues line : lines) {
            List<Long> ids = idsByTable
                    .computeIfAbsent(line.tableId(), table -> idsOf(table, project.getId()))
                    .getOrDefault(line.identifier(), List.of());
            if (ids.isEmpty()) {
                warn(seedCounts, line, "fiche '" + line.identifier() + "' introuvable");
            }
            for (Long id : ids) {
                OpenApiExecutionContext.callWithUserInfo(userInfo, () -> {
                    writeRecord(line, id, project, userInfo, seedCounts, cache);
                    return null;
                });
                if (++cache.pending >= RECORDS_PER_FLUSH) {
                    emptyPersistenceContext();
                    cache.forms.clear();
                    cache.pending = 0;
                }
            }
            progress.increment();
        }
    }

    private void emptyPersistenceContext() {
        entityManager.flush();
        entityManager.clear();
    }

    private void writeRecord(ProjectFieldValues line, Long id, ActionUnitDTO project, UserInfo userInfo,
                             SeedCounts seedCounts, Cache cache) {
        Target target = targetOf(line.tableId(), id, userInfo);
        if (target == null) {
            warn(seedCounts, line, "fiche '" + line.identifier() + "' introuvable");
            return;
        }
        FormUiDto form = cache.forms.computeIfAbsent(new FormKey(target.table(), target.typeId()),
                key -> effectiveFormResolver.resolveEffectiveForm(project.getId(), key.table(), key.typeId()));
        Map<CustomField, CustomFieldAnswerViewModel> additional = new HashMap<>();
        boolean written = false;
        boolean recordChanged = false;
        for (Map.Entry<String, String> value : line.values().entrySet()) {
            CustomField field = fieldOf(form, target.table(), value.getKey());
            if (field == null) {
                warn(seedCounts, line, "champ " + value.getKey() + " absent du formulaire de ce type");
                continue;
            }
            try {
                Object answer = placeAnswer(field, value.getValue(), userInfo);
                if (answer == null) {
                    answer = answerOf(field, value.getValue(), project.getId(), target.typeId(), cache.terms);
                }
                additional.putAll(fieldAnswerPatchService.apply(target.dto(), form,
                        Map.of(String.valueOf(field.getId()), answer), project.getId()));
                written = true;
                recordChanged |= !Boolean.FALSE.equals(field.getIsSystemField());
            } catch (ResponseStatusException e) {
                warn(seedCounts, line, "'" + value.getValue() + "' : " + e.getReason());
            } catch (Exception e) {
                warn(seedCounts, line, "'" + value.getValue() + "' : " + e.getMessage());
            }
        }
        if (recordChanged) {
            target.save().accept(additional);
        } else if (written) {
            target.saveAnswers().accept(additional);
        }
    }

    private static CustomField fieldOf(FormUiDto form, ConfigurableTable table, String key) {
        // A system field's row has no concept (see SystemFieldInitializer): it is the one of its definition in code
        Map<Long, Concept> system = new HashMap<>();
        SystemFieldCatalog.sharedFieldsOf(table).stream()
                .filter(definition -> definition.getConcept() != null)
                .forEach(definition -> system.put(definition.getId(), definition.getConcept()));
        return form.getLayout().stream()
                .flatMap(panel -> panel.getRows().stream())
                .flatMap(row -> row.getColumns().stream())
                .map(CustomColUiDto::getField)
                .filter(field -> field != null
                        && key.equals(keyOf(system.getOrDefault(field.getId(), field.getConcept()))))
                .findFirst()
                .orElse(null);
    }

    private static String keyOf(Concept concept) {
        if (concept == null || concept.getVocabulary() == null || concept.getExternalId() == null) return null;
        return ProjectFieldKeys.of(concept.getVocabulary().getExternalVocabularyId(), concept.getExternalId());
    }

    /**
     * The places a cell names, for a place field or the parcels relation; null for any other field. A parcel's name
     * holds a {@code &} ({@code AP & 24}): several parcels are separated by {@code ;} only.
     */
    private Object placeAnswer(CustomField field, String raw, UserInfo userInfo) {
        if (Hibernate.unproxy(field) instanceof CustomFieldSelectOneSpatialUnit) {
            return places.idByName(raw, userInfo);
        }
        if (Hibernate.unproxy(field) instanceof CustomFieldRelation && "parcels".equals(field.getValueBinding())) {
            return Arrays.stream(raw.split(";")).map(String::trim).filter(name -> !name.isEmpty())
                    .map(name -> places.idByName(name, userInfo)).toList();
        }
        return null;
    }

    /** The cell as the record's page would send it. */
    private Object answerOf(CustomField field, String raw, Long projectId, Long typeId,
                            Map<TermKey, Long> terms) throws NoConfigForFieldException {
        Object type = Hibernate.unproxy(field);
        if (type instanceof CustomFieldText || type instanceof CustomFieldInteger || type instanceof CustomFieldDecimal
                || type instanceof CustomFieldDateTime) {
            return raw;
        }
        if (type instanceof CustomFieldBoolean) {
            return booleanOf(raw);
        }
        if (type instanceof CustomFieldMeasurement) {
            return measureOf(raw);
        }
        if (type instanceof CustomFieldRelation) {
            throw new IllegalStateException("ce type de champ n'est pas encore importé");
        }
        if (type instanceof CustomFieldSelectMultiple || type instanceof CustomFieldSelectMultipleFromFieldCode) {
            List<Long> ids = new ArrayList<>();
            for (String label : raw.split("[&;]")) {
                if (!label.isBlank()) ids.add(conceptId((CustomFieldConcept) type, label.trim(), projectId, typeId, terms));
            }
            return ids;
        }
        if (type instanceof CustomFieldConcept concept) {
            return conceptId(concept, raw, projectId, typeId, terms);
        }
        throw new IllegalStateException("ce type de champ n'est pas encore importé");
    }

    /** A number, followed by its unit when the mapping or the cell gives one: {@code 0,8 g}. */
    static Map<String, String> measureOf(String raw) {
        String text = raw.trim();
        int cut = text.length();
        while (cut > 0 && !Character.isDigit(text.charAt(cut - 1))) cut--;
        String symbol = text.substring(cut).trim();
        return symbol.isEmpty() || cut == 0
                ? Map.of("numericValue", text)
                : Map.of("numericValue", text.substring(0, cut).trim(), "symbol", symbol);
    }

    static boolean booleanOf(String raw) {
        return switch (raw.trim().toLowerCase(Locale.ROOT)) {
            case "oui", "true", "vrai", "1" -> true;
            case "non", "false", "faux", "0" -> false;
            default -> throw new IllegalStateException("oui ou non attendu");
        };
    }

    private record TermKey(Long fieldId, Long typeId, String label) {
    }

    /** The term of the field's list written exactly so, whatever the case. */
    private Long conceptId(CustomFieldConcept field, String label, Long projectId, Long lineTypeId,
                           Map<TermKey, Long> terms) throws NoConfigForFieldException {
        TermKey key = new TermKey(field.getId(), lineTypeId, label);
        Long known = terms.get(key);
        if (known != null) {
            return known;
        }
        // a cell written as a sentence, whose term has no full stop
        Optional<Long> match = findTerm(field, label, projectId, lineTypeId);
        if (match.isEmpty() && label.endsWith(".")) {
            match = findTerm(field, label.substring(0, label.length() - 1).trim(), projectId, lineTypeId);
        }
        Long found = match.orElseThrow(() -> new IllegalStateException("terme absent du vocabulaire"));
        terms.put(key, found);
        return found;
    }

    private Optional<Long> findTerm(CustomFieldConcept field, String label, Long projectId, Long lineTypeId)
            throws NoConfigForFieldException {
        return fieldConfigurationService.fetchAutocomplete(field, label, projectId, lineTypeId).stream()
                .filter(c -> label.equalsIgnoreCase(c.getOriginalPrefLabel())
                        || label.equalsIgnoreCase(c.getConceptLabelToDisplay().getLabel()))
                .map(ConceptAutocompleteDTO::getConceptLabelToDisplay)
                .map(l -> l.getConcept().getId())
                .findFirst();
    }

    private Map<String, List<Long>> idsOf(String tableId, Long projectId) {
        Map<String, List<Long>> ids = new HashMap<>();
        switch (tableId) {
            case ImportSchema.RECORDING_UNIT -> add(ids, documentRepository.findRecordingUnitIdentifiers(projectId));
            case ImportSchema.SPECIMEN -> add(ids, documentRepository.findSpecimenIdentifiers(projectId));
            case ImportSchema.PHASE -> add(ids, documentRepository.findPhaseIdentifiers(projectId));
            case ImportSchema.CONTAINER -> containerRepository.findAllByActionUnitId(projectId)
                    .forEach(c -> ids.put(c.getIdentifier(), List.of(c.getId())));
            case ImportSchema.DOCUMENT -> documentRepository.findAllByActionUnitId(projectId)
                    .forEach(d -> ids.put(d.getIdentifier(), List.of(d.getId())));
            case ImportSchema.STUDY -> studyRepository.findAllByActionUnitId(projectId)
                    .forEach(s -> ids.put(s.getIdentifier(), List.of(s.getId())));
            default -> throw new IllegalStateException("Table sans champs de projet : " + tableId);
        }
        return ids;
    }

    private static void add(Map<String, List<Long>> ids, List<Object[]> rows) {
        rows.forEach(row -> ids.computeIfAbsent((String) row[0], k -> new ArrayList<>()).add((Long) row[1]));
    }

    private Target targetOf(String tableId, Long id, UserInfo userInfo) {
        return switch (tableId) {
            case ImportSchema.RECORDING_UNIT -> {
                RecordingUnitDTO dto = recordingUnitService.findById(id.longValue());
                yield dto == null ? null : new Target(dto, ConfigurableTable.UE, typeId(dto.getType()),
                        answers -> recordingUnitService.save(dto, answers),
                        answers -> customFieldAnswerService.saveAdditionalFieldAnswers(dto, answers));
            }
            case ImportSchema.SPECIMEN -> specimenService
                    .findAccessibleById(id, Set.of(userInfo.getInstitution().getId()))
                    .map(dto -> new Target(dto, ConfigurableTable.MOBILIER, typeId(dto.getType()),
                            answers -> specimenService.save(dto, answers),
                        answers -> customFieldAnswerService.saveAdditionalFieldAnswers(dto, answers)))
                    .orElse(null);
            case ImportSchema.PHASE -> {
                PhaseDTO dto = phaseService.findById(id);
                yield dto == null ? null : new Target(dto, ConfigurableTable.PHASE, typeId(dto.getType()),
                        answers -> phaseService.save(dto, answers),
                        answers -> customFieldAnswerService.saveAdditionalFieldAnswers(dto, answers));
            }
            case ImportSchema.CONTAINER -> {
                ContainerDTO dto = containerService.findById(id);
                yield dto == null ? null : new Target(dto, ConfigurableTable.CONTENANT, typeId(dto.getType()),
                        answers -> containerService.save(dto, answers),
                        answers -> customFieldAnswerService.saveAdditionalFieldAnswers(dto, answers));
            }
            case ImportSchema.DOCUMENT -> {
                DocumentDTO dto = documentService.findDtoById(id);
                yield dto == null ? null : new Target(dto, ConfigurableTable.DOCUMENT, typeId(dto.getType()),
                        answers -> documentService.save(dto, answers),
                        answers -> customFieldAnswerService.saveAdditionalFieldAnswers(dto, answers));
            }
            case ImportSchema.STUDY -> {
                StudyDTO dto = studyService.findById(id);
                yield dto == null ? null : new Target(dto, ConfigurableTable.STUDY, typeId(dto.getType()),
                        answers -> studyService.save(dto, answers),
                        answers -> customFieldAnswerService.saveAdditionalFieldAnswers(dto, answers));
            }
            default -> null;
        };
    }

    private static Long typeId(fr.siamois.dto.entity.vocabulary.ConceptDTO type) {
        return type == null ? null : type.getId();
    }

    private static void warn(SeedCounts seedCounts, ProjectFieldValues line, String message) {
        if (seedCounts.getWarnings().size() < MAX_WARNINGS) {
            seedCounts.addWarning(line.sheet() + ", ligne " + line.excelRowNumber() + " : " + message);
        }
    }
}
