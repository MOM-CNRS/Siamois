package fr.siamois.domain.services.vocabulary;

import fr.siamois.domain.models.settings.tableconfig.ConfigurableTable;
import com.fasterxml.jackson.core.JsonProcessingException;
import fr.siamois.domain.events.publisher.ConceptChangeEventPublisher;
import fr.siamois.domain.models.UserInfo;
import fr.siamois.domain.models.exceptions.ErrorProcessingExpansionException;
import fr.siamois.domain.models.institution.Institution;
import fr.siamois.domain.models.misc.ProgressWrapper;
import fr.siamois.domain.models.settings.ConceptFieldConfig;
import fr.siamois.domain.models.vocabulary.Concept;
import fr.siamois.domain.models.vocabulary.ConceptHierarchy;
import fr.siamois.domain.models.vocabulary.LocalizedConceptData;
import fr.siamois.domain.models.vocabulary.Vocabulary;
import fr.siamois.domain.models.vocabulary.label.ConceptLabel;
import fr.siamois.dto.entity.vocabulary.*;
import fr.siamois.infrastructure.api.ConceptApi;
import fr.siamois.infrastructure.api.dto.FullInfoDTO;
import fr.siamois.infrastructure.api.dto.PurlInfoDTO;
import fr.siamois.infrastructure.api.dto.concept.ConceptAutocompleteDetachedDTO;
import fr.siamois.infrastructure.api.dto.concept.ConceptBranchDTO;
import fr.siamois.infrastructure.api.dto.concept.ConceptRemoteAutocompleteDTO;
import fr.siamois.infrastructure.database.repositories.vocabulary.ConceptHierarchyRepository;
import fr.siamois.infrastructure.database.repositories.vocabulary.ConceptRepository;
import fr.siamois.infrastructure.database.repositories.vocabulary.LocalizedConceptDataRepository;
import fr.siamois.infrastructure.database.repositories.vocabulary.label.ConceptLabelRepository;
import fr.siamois.utils.context.ExecutionContextHolder;
import fr.siamois.utils.vocabulary.ConceptApiUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationContext;
import org.springframework.core.convert.ConversionService;
import org.springframework.lang.NonNull;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClientException;

import java.util.*;

/**
 * Service for managing concepts in the vocabulary.
 * This service provides methods to save, retrieve, and update concepts,
 * as well as to find concepts related to spatial and action units of an institution.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ConceptService {

    private final ConceptRepository conceptRepository;
    private final ConceptApi conceptApi;
    private final LabelService labelService;
    private final LocalizedConceptDataRepository localizedConceptDataRepository;
    private final ConceptChangeEventPublisher conceptChangeEventPublisher;
    private final ConceptLabelRepository conceptLabelRepository;
    private final ConceptHierarchyRepository conceptHierarchyRepository;
    private final ConversionService conversionService;
    private final FieldCodeResolver fieldCodeResolver;

    private static final String DEFAULT_LABEL_RESOLUTION_LANG = "fr";
    private final ApplicationContext applicationContext;

    /**
     * Resolves a concept by exact label (case/accent-insensitive) within the institution's
     * configured thesaurus subtree for the given field code. Used as a fallback when an import
     * column provides a label instead of a concept URI.
     *
     * @param institutionId the institution whose field configuration to use
     * @param fieldCode     the field code (e.g. RecordingUnit.TYPE_FIELD_CODE) identifying which configured thesaurus subtree to search
     * @param label         the label to match exactly
     * @return the matching concept
     * @throws IllegalStateException if no thesaurus is configured for the field, or if the label matches zero or more than one concept
     */
    @NonNull
    public Concept resolveConceptByLabel(@NonNull Long institutionId, @NonNull String fieldCode, @NonNull String label) {
        return resolveConceptByLabel(institutionId, null, fieldCode, label);
    }

    /**
     * Same, in the list the project reads the field in, when it has chosen one. For the type of a table, the types the
     * project configured come first: one of them may come from another thesaurus than the list.
     */
    public Concept resolveConceptByLabel(@NonNull Long institutionId, @Nullable Long actionUnitId,
                                         @NonNull String fieldCode, @NonNull String label) {
        if (actionUnitId != null) {
            for (ConfigurableTable table : ConfigurableTable.projectScopedTables()) {
                if (!fieldCode.equals(table.getFieldCode())) continue;
                List<Concept> types = conceptRepository.findProjectTypesByExactLabel(
                        actionUnitId, table.name(), DEFAULT_LABEL_RESOLUTION_LANG, label);
                if (types.size() == 1) {
                    return types.get(0);
                }
            }
        }
        ConceptFieldConfig config = fieldCodeResolver.find(institutionId, actionUnitId, fieldCode)
                .orElseThrow(() -> new IllegalStateException("Aucun thésaurus configuré pour ce champ"));

        List<Concept> matches = conceptRepository.findAllByFieldContextAndExactLabel(
                config.getConcept().getId(), DEFAULT_LABEL_RESOLUTION_LANG, label);
        if (matches.isEmpty()) {
            matches = conceptRepository.findAllInBranchByExactLabel(
                    config.getConcept().getId(), DEFAULT_LABEL_RESOLUTION_LANG, label);
        }

        if (matches.isEmpty()) {
            throw new IllegalStateException("Concept '" + label + "' introuvable dans le thésaurus configuré");
        }
        if (matches.size() > 1) {
            throw new IllegalStateException("Label '" + label + "' ambigu (" + matches.size() + " concepts correspondants)");
        }
        return matches.get(0);
    }

    /**
     * The address, in the thesaurus, of the branch holding a field's values for an institution (and project):
     * the concept that carries the field code, whose subtree is the list of values.
     *
     * @return the concept's URI, or the thesaurus's own address when the concept has none; empty when no thesaurus
     *         is configured for the field
     */
    @Transactional(readOnly = true)
    public Optional<String> findFieldBranchUri(@NonNull Long institutionId, @Nullable Long actionUnitId, @NonNull String fieldCode) {
        return fieldCodeResolver.find(institutionId, actionUnitId, fieldCode).map(config -> {
            Concept concept = config.getConcept();
            if (concept.getUri() != null && !concept.getUri().isBlank()) {
                return concept.getUri();
            }
            return config.getVocabulary().getUri();
        });
    }

    /** The external id of the thesaurus a field's values are read in (th338…), resolved as {@link #findFieldBranchUri} does. */
    public Optional<String> findFieldVocabularyId(@NonNull Long institutionId, @Nullable Long actionUnitId, @NonNull String fieldCode) {
        return fieldCodeResolver.find(institutionId, actionUnitId, fieldCode)
                .map(config -> config.getVocabulary().getExternalVocabularyId());
    }

    /**
     * Saves a concept if it does not already exist in the repository.
     *
     * @param conceptDTO the concept to save or retrieve
     * @return the saved or existing concept
     */
    @NonNull
    @Transactional
    public Concept saveOrGetConcept(@NonNull ConceptDTO conceptDTO) {
        Concept concept = conversionService.convert(conceptDTO, Concept.class);
        Objects.requireNonNull(concept, "concept must not be null");
        Vocabulary vocabulary = concept.getVocabulary();
        Optional<Concept> optConcept = conceptRepository.findConceptByExternalIdIgnoreCase(
                vocabulary.getExternalVocabularyId(), concept.getExternalId());
        return optConcept.orElseGet(() -> conceptRepository.save(concept));
    }

    /**
     * Saves a concept if it does not already exist in the repository.
     *
     * @param concept the concept to save or retrieve
     * @return the saved or existing concept
     */
    @NonNull
    @Transactional
    public Concept saveOrGetConcept(@NonNull Concept concept) {
        Vocabulary vocabulary = concept.getVocabulary();
        Optional<Concept> optConcept = conceptRepository.findConceptByExternalIdIgnoreCase(
                vocabulary.getExternalVocabularyId(), concept.getExternalId());
        return optConcept.orElseGet(() -> conceptRepository.save(concept));
    }


    /**
     * Finds all concepts related to action units of a given institution.
     *
     * @param institution the institution for which to find concepts
     * @return a list of concepts associated with action units of the institution
     */
    @NonNull
    public List<Concept> findAllByActionUnitOfInstitution(@NonNull Institution institution) {
        return conceptRepository.findAllByActionUnitOfInstitution(institution.getId());
    }

    /**
     * Saves or retrieves a concept based on the provided FullInfoDTO.
     *
     * @param vocabulary         The vocabulary to which the concept belongs
     * @param conceptDTO         The FullInfoDTO containing concept information
     * @param fieldParentConcept The parent concept in the field context, if applicable
     * @return the saved or existing concept
     */
    @NonNull
    public Concept saveOrGetConceptFromFullDTO(@NonNull Vocabulary vocabulary, @NonNull FullInfoDTO conceptDTO, @Nullable Concept fieldParentConcept) {
        Optional<Concept> optConcept = conceptRepository
                .findConceptByExternalIdIgnoreCase(
                        vocabulary.getExternalVocabularyId(),
                        conceptDTO.getIdentifier()[0].getValue()
                );

        Concept concept;

        if (optConcept.isPresent()) {
            concept = optConcept.get();
            concept.setDeleted(false);
        } else {
            concept = new Concept();
            concept.setVocabulary(vocabulary);
            concept.setExternalId(conceptDTO.getIdentifier()[0].getValue());
        }

        concept.setLoaded(true);

        concept = conceptRepository.save(concept);

        updateAllLabelsFromDTO(concept, conceptDTO, fieldParentConcept);
        updateAllDefinitionsFromDTO(concept, conceptDTO);

        return concept;
    }

    /**
     * Bulk variant of {@link #saveOrGetConceptFromFullDTO} for a whole branch or collection : the existing
     * concepts, labels and definitions are read with one query each, compared in memory, and only what is
     * new or changed is written. Saving concept by concept took several lookups per concept, each flushing
     * — and dirty-checking — everything the import had saved so far : a time that grew with the square of
     * the size of the collection.
     *
     * @param conceptsByUrl      the concepts of the thesaurus, keyed by their URL
     * @param fieldParentConcept the parent concept in the field context, if applicable
     * @return the saved concepts, keyed by the same URLs
     */
    @NonNull
    public Map<String, Concept> saveOrGetConceptsFromFullDTOs(@NonNull Vocabulary vocabulary,
                                                              @NonNull Map<String, FullInfoDTO> conceptsByUrl,
                                                              @Nullable Concept fieldParentConcept) {
        Map<String, Concept> byLowerExternalId = new HashMap<>();
        Set<String> lowerExternalIds = new HashSet<>();
        for (FullInfoDTO dto : conceptsByUrl.values()) {
            lowerExternalIds.add(dto.getIdentifier()[0].getValue().toLowerCase(Locale.ROOT));
        }
        for (List<String> chunk : ConceptApiUtils.chunksOf(lowerExternalIds)) {
            for (Concept existing : conceptRepository.findAllByExternalVocabularyIdIgnoreCaseAndExternalIdIgnoreCaseIn(vocabulary.getExternalVocabularyId(), chunk)) {
                byLowerExternalId.putIfAbsent(existing.getExternalId().toLowerCase(Locale.ROOT), existing);
            }
        }

        // several URLs of a thesaurus can designate the same concept : it is saved once, see mergeDescriptions
        Map<String, Concept> byUrl = new LinkedHashMap<>();
        Set<Concept> toSave = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Map.Entry<String, FullInfoDTO> entry : conceptsByUrl.entrySet()) {
            String externalId = entry.getValue().getIdentifier()[0].getValue();
            Concept concept = byLowerExternalId.computeIfAbsent(externalId.toLowerCase(Locale.ROOT), key -> {
                Concept created = new Concept();
                created.setVocabulary(vocabulary);
                created.setExternalId(externalId);
                return created;
            });
            if (concept.getId() == null || concept.isDeleted() || !concept.isLoaded()) {
                concept.setDeleted(false);
                concept.setLoaded(true);
                toSave.add(concept);
            }
            byUrl.put(entry.getKey(), concept);
        }
        if (!toSave.isEmpty()) {
            // outside a transaction save merges, and returns another instance than the one given
            Map<Concept, Concept> saved = new IdentityHashMap<>();
            for (Concept concept : toSave) {
                saved.put(concept, conceptRepository.save(concept));
            }
            byUrl.replaceAll((url, concept) -> saved.getOrDefault(concept, concept));
        }

        Map<Concept, FullInfoDTO> dtoByConcept = new LinkedHashMap<>();
        for (Map.Entry<String, Concept> entry : byUrl.entrySet()) {
            dtoByConcept.merge(entry.getValue(), conceptsByUrl.get(entry.getKey()), ConceptService::mergeDescriptions);
        }
        labelService.updateAllLabelsFromDTOs(dtoByConcept, fieldParentConcept);
        updateAllDefinitionsFromDTOs(dtoByConcept);
        return byUrl;
    }

    /**
     * Two descriptions of the same concept, under two URLs — an ark and the URL of a partner institution
     * sharing its identifier, say — read as if saved one after the other : pref labels and definitions
     * add up language by language, the later winning, and the later alt labels replace the earlier ones
     * unless it has none. Keeping only one of them would drop the labels of the other.
     */
    @NonNull
    private static FullInfoDTO mergeDescriptions(@NonNull FullInfoDTO earlier, @NonNull FullInfoDTO later) {
        FullInfoDTO merged = new FullInfoDTO();
        merged.setIdentifier(later.getIdentifier());
        merged.setPrefLabel(concat(earlier.getPrefLabel(), later.getPrefLabel()));
        merged.setAltLabel(later.getAltLabel() != null ? later.getAltLabel() : earlier.getAltLabel());
        merged.setDefinition(concat(earlier.getDefinition(), later.getDefinition()));
        return merged;
    }

    @Nullable
    private static PurlInfoDTO[] concat(@Nullable PurlInfoDTO[] first, @Nullable PurlInfoDTO[] second) {
        if (first == null) return second;
        if (second == null) return first;
        PurlInfoDTO[] both = Arrays.copyOf(first, first.length + second.length);
        System.arraycopy(second, 0, both, first.length, second.length);
        return both;
    }

    private void updateAllDefinitionsFromDTOs(@NonNull Map<Concept, FullInfoDTO> dtoByConcept) {
        Map<Long, Map<String, LocalizedConceptData>> existingByConceptId = new HashMap<>();
        for (List<Concept> chunk : ConceptApiUtils.chunksOf(dtoByConcept.keySet())) {
            for (LocalizedConceptData data : localizedConceptDataRepository.findAllByConceptIn(chunk)) {
                existingByConceptId.computeIfAbsent(data.getId().getConceptId(), id -> new HashMap<>()).put(data.getLangCode(), data);
            }
        }
        Set<LocalizedConceptData> toSave = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Map.Entry<Concept, FullInfoDTO> entry : dtoByConcept.entrySet()) {
            if (entry.getValue().getDefinition() == null) {
                continue;
            }
            Map<String, LocalizedConceptData> existing = existingByConceptId.computeIfAbsent(entry.getKey().getId(), id -> new HashMap<>());
            for (PurlInfoDTO definition : entry.getValue().getDefinition()) {
                LocalizedConceptData data = existing.get(definition.getLang());
                if (data == null) {
                    data = new LocalizedConceptData();
                    data.setConcept(entry.getKey());
                    data.setLangCode(definition.getLang());
                    existing.put(definition.getLang(), data);
                } else if (Objects.equals(data.getDefinition(), definition.getValue())) {
                    continue;
                }
                data.setDefinition(definition.getValue());
                toSave.add(data);
            }
        }
        localizedConceptDataRepository.saveAll(toSave);
    }

    /**
     * Fetches the concept designated by a thesaurus URI and persists it (or returns the existing
     * local copy), unlike {@link #fetchConceptDesignatedBy(VocabularyDTO, String)} which only
     * returns a detached preview.
     *
     * @param vocabulary         the vocabulary the concept belongs to
     * @param uri                the thesaurus URI designating the concept
     * @param fieldParentConcept the parent concept in the field context, if applicable
     * @return the saved or existing concept
     * @throws IllegalStateException if the thesaurus did not return the concept
     */
    @NonNull
    @Transactional
    public Concept saveOrGetConceptFromUri(@NonNull Vocabulary vocabulary, @NonNull String uri,
                                            @Nullable Concept fieldParentConcept) {
        FullInfoDTO info = conceptApi.fetchConceptInfoByUri(vocabulary.getBaseUri(), uri);
        if (info == null || info.getPrefLabel() == null || info.getPrefLabel().length == 0) {
            throw new IllegalStateException("The thesaurus did not return the concept designated by " + uri);
        }
        return saveOrGetConceptFromFullDTO(vocabulary, info, fieldParentConcept);
    }

    /**
     * Fetches from the thesaurus every concept related to {@code baseValue} that is still a stub — a row
     * created for a {@code skos:related} link during an import, which records the link without fetching
     * the concept behind it. Nothing reads a related concept until an autocomplete asks for the
     * candidates of a dependent field, so that read is where the deferred fetch belongs.
     *
     * @param baseValue          the concept whose related concepts are about to be read
     * @param fieldParentConcept the field context to tag the loaded labels with, or null for none
     */
    public void loadUnloadedRelatedConceptsOf(@NonNull Concept baseValue, @Nullable Concept fieldParentConcept) {
        if (baseValue.getId() == null) {
            return;
        }
        List<Concept> unloaded = conceptRepository.findUnloadedRelatedConceptsOf(baseValue.getId());
        if (unloaded.isEmpty()) {
            return;
        }
        log.debug("Loading {} related concepts of concept {} from the thesaurus", unloaded.size(), baseValue.getId());
        for (Concept concept : unloaded) {
            loadConceptFromThesaurus(concept, fieldParentConcept);
        }
    }

    /**
     * Fetches from the thesaurus a concept that is still a stub, saved with its URI only; a loaded concept is left
     * as it is.
     */
    public void loadIfUnloaded(@NonNull Concept concept) {
        if (!concept.isLoaded()) {
            loadConceptFromThesaurus(concept, null);
        }
    }

    private void loadConceptFromThesaurus(@NonNull Concept concept, @Nullable Concept fieldParentConcept) {
        String uri = concept.getUri();
        if (uri == null || uri.isBlank()) {
            log.warn("Cannot load concept {} : it carries no URI to fetch it from", concept.getId());
            return;
        }

        FullInfoDTO info;
        try {
            info = conceptApi.fetchConceptInfoByUri(concept.getVocabulary(), uri);
        } catch (RestClientException e) {
            log.error("Could not fetch concept {} from the thesaurus : {}", uri, e.getMessage(), e);
            return;
        }
        if (info == null || info.getIdentifier() == null || info.getIdentifier().length == 0) {
            log.warn("The thesaurus returned no usable info for concept {}, it stays unloaded", uri);
            return;
        }

        if (concept.getExternalId() == null) {
            concept.setExternalId(info.getIdentifierStr());
        }
        concept.setLoaded(true);
        Concept loadedConcept = conceptRepository.save(concept);

        updateAllLabelsFromDTO(loadedConcept, info, fieldParentConcept);
        updateAllDefinitionsFromDTO(loadedConcept, info);
    }

    /**
     * Updates all labels of a saved concept from FullInfoDTO
     *
     * @param savedConcept       the concept to update
     * @param conceptDto         the FullInfoDTO containing label information
     * @param fieldParentConcept The parent concept in the field context, if applicable
     */
    public void updateAllLabelsFromDTO(@NonNull Concept savedConcept, @NonNull FullInfoDTO conceptDto, @Nullable Concept fieldParentConcept) {
        if (conceptDto.getPrefLabel() != null) {
            for (PurlInfoDTO label : conceptDto.getPrefLabel()) {
                labelService.updateLabel(savedConcept, label.getLang(), label.getValue(), fieldParentConcept);
            }
        }

        if (conceptDto.getAltLabel() != null) {
            labelService.replaceAltLabels(savedConcept, conceptDto.getAltLabel(), fieldParentConcept);
        }
    }


    private void updateDefinition(Concept savedConcept, String lang, String definition) {
        Optional<LocalizedConceptData> optData = localizedConceptDataRepository.findByConceptAndLangCode(savedConcept.getId(), lang);
        LocalizedConceptData localizedConceptData;
        if (optData.isPresent()) {
            localizedConceptData = optData.get();
        } else {
            localizedConceptData = new LocalizedConceptData();
            localizedConceptData.setConcept(savedConcept);
            localizedConceptData.setLangCode(lang);
        }
        localizedConceptData.setDefinition(definition);
        localizedConceptDataRepository.save(localizedConceptData);
    }

    /**
     * Gets localized concept data by concept and language code.
     *
     * @param concept the concept
     * @param lang    the language code
     * @return the localized concept data, or null if not found
     */
    @Nullable
    public LocalizedConceptData getLocalizedConceptDataByConceptAndLangCode(@NonNull Concept concept, @NonNull String lang) {
        return localizedConceptDataRepository.findByConceptAndLangCode(concept.getId(), lang).orElse(null);
    }

    /**
     * Updates all definitions of a saved concept from FullInfoDTO
     *
     * @param savedConcept the concept to update
     * @param conceptDto   the FullInfoDTO containing definition information
     */
    public void updateAllDefinitionsFromDTO(@NonNull Concept savedConcept, @NonNull FullInfoDTO conceptDto) {
        if (conceptDto.getDefinition() != null) {
            for (PurlInfoDTO definition : conceptDto.getDefinition()) {
                updateDefinition(savedConcept, definition.getLang(), definition.getValue());
            }
        }
    }

    /**
     * Saves all sub-concepts data and relations if there are updates in the down expansion of the concept field config.
     *
     * @param config          the concept field configuration
     * @param progressWrapper the progress wrapper to track progress
     * @throws ErrorProcessingExpansionException if an error occurs during processing
     */
    public void saveAllSubConceptOfIfUpdated(@NonNull ConceptFieldConfig config, @NonNull ProgressWrapper progressWrapper) throws ErrorProcessingExpansionException {
        log.trace("API call to fetch down expansion for concept FieldCode : {}", config.getFieldCode());
        try {
            Concept parentSavedConcept = config.getConcept();
            Vocabulary vocabulary = parentSavedConcept.getVocabulary();
            ConceptBranchDTO branchDTO = conceptApi.fetchDownExpansion(config);
            progressWrapper.incrementStep();
            if (branchDTO == null) {
                progressWrapper.incrementStep(4);
                log.trace("No update found for concept FieldCode : {}", config.getFieldCode());
                return;
            }
            conceptChangeEventPublisher.publishEvent(config.getFieldCode());

            Map<String, Concept> urlToSavedConceptMap = new HashMap<>();
            FullInfoDTO parentConcept = findAndSetParentConceptDTO(branchDTO, parentSavedConcept);
            progressWrapper.incrementStep();
            if (parentConcept.getNarrower() == null) {
                progressWrapper.incrementStep(3);
                return;
            }

            saveOrGetAllConceptsFromBranchAndStoreInMap(config, branchDTO, urlToSavedConceptMap, vocabulary);
            progressWrapper.incrementStep();

            ConceptApiUtils.BranchLoadComponents components = new ConceptApiUtils.BranchLoadComponents(applicationContext);
            ConceptApiUtils.saveAllConceptsOfBranch(components, vocabulary, branchDTO, urlToSavedConceptMap);
            progressWrapper.incrementStep();

            processDeletedConcepts(urlToSavedConceptMap, parentSavedConcept);
            progressWrapper.incrementStep();

        } catch (RuntimeException e) {
            log.error(e.getMessage(), e);
            throw new ErrorProcessingExpansionException("Error processing expansion for concept field config id " + config.getId());
        }

    }

    private void processDeletedConcepts(Map<String, Concept> urlToSavedConceptMap, Concept parentSavedConcept) {
        Set<Concept> conceptsInBranch = new HashSet<>(urlToSavedConceptMap.values());
        Set<Concept> deletedConcepts = new HashSet<>();
        for (ConceptLabel conceptLabel : conceptLabelRepository.findAllByParentConcept(parentSavedConcept)) {
            Concept currentConcept = conceptLabel.getConcept();
            if (!currentConcept.isDeleted() && !conceptsInBranch.contains(conceptLabel.getConcept())) {
                if (!deletedConcepts.contains(currentConcept)) {
                    currentConcept.setDeleted(true);
                    conceptRepository.save(currentConcept);
                    deletedConcepts.add(currentConcept);
                }
                conceptLabel.setParentConcept(null);
                conceptLabelRepository.save(conceptLabel);
            }
        }
        log.trace("Mark as deleted {} concepts for parent concept {} in {}", deletedConcepts.size(), parentSavedConcept.getExternalId(), parentSavedConcept.getVocabulary().getExternalVocabularyId());
    }

    private void saveOrGetAllConceptsFromBranchAndStoreInMap(ConceptFieldConfig config, ConceptBranchDTO branchDTO, Map<String, Concept> concepts, Vocabulary vocabulary) {
        for (Map.Entry<String, FullInfoDTO> entry : branchDTO.getData().entrySet()) {
            concepts.put(entry.getKey(), saveOrGetConceptFromFullDTO(vocabulary, entry.getValue(), config.getConcept()));
        }
    }

    private static FullInfoDTO findAndSetParentConceptDTO(ConceptBranchDTO branchDTO, Concept concept) {

        for (String url : branchDTO.getData().keySet()) {
            FullInfoDTO dto = branchDTO.getData().get(url);
            if (dto.getIdentifier() != null) {
                for (PurlInfoDTO identifier : dto.getIdentifier()) {
                    Objects.requireNonNull(concept.getExternalId(), "concept external id must not be null");
                    if (concept.getExternalId().equalsIgnoreCase(identifier.getValue())) {
                        branchDTO.setParentUrl(url);
                        return dto;
                    }
                }
            }
        }

        throw new IllegalStateException("No concept found for " + concept.getExternalId());
    }

    /**
     * Finds a concept by its ID.
     *
     * @param id the ID of the concept
     * @return an Optional containing the concept if found, or empty if not found
     */
    @NonNull
    public Optional<Concept> findById(long id) {
        return conceptRepository.findById(id);
    }

    /**
     * Finds all parent concepts of a given concept within the context of a specified parent field concept.
     *
     * @param concept            the concept whose parents are to be found
     * @param parentFieldConcept the parent field concept defining the context
     * @return a list of parent concepts, ordered from the highest level to the immediate parent
     */
    @NonNull
    public List<Concept> findParentsOfConceptInField(@NonNull Concept concept, @NonNull Concept parentFieldConcept) {
        List<Concept> result = new ArrayList<>();
        List<ConceptHierarchy> parents = conceptHierarchyRepository.findAllByChildAndParentFieldContext(concept, parentFieldConcept);
        while (!parents.isEmpty()) {
            Concept toAdd = parents.get(0).getParent();
            result.add(0, toAdd);
            concept = parents.get(0).getParent();
            parents = conceptHierarchyRepository.findAllByChildAndParentFieldContext(concept, parentFieldConcept);
        }
        return result;
    }

    /**
     * Fetches autocomplete suggestions straight from a remote thesaurus, for concepts that are not
     * imported in the local database.
     * The results carry no language, since the remote autocomplete does not tell which language each
     * label is written in, and no hierarchy, since it does not expose the ancestors of a concept.
     *
     * @param vocabularyDTO the remote vocabulary to search into
     * @param input         the input string to match against concept labels
     * @return a list of matching ConceptAutocompleteDetachedDTO, one per matching label
     */
    @NonNull
    public List<ConceptAutocompleteDetachedDTO> fetchAutocompleteFromRemoteThesaurus(VocabularyDTO vocabularyDTO, String input) throws JsonProcessingException {
        if (input == null || input.isBlank()) {
            return Collections.emptyList();
        }
        UserInfo info = ExecutionContextHolder.get();
        String lang = Objects.isNull(info) ? null : info.getLang();
        List<ConceptRemoteAutocompleteDTO> autocompleteDTOS = conceptApi.fetchRemoteAutocomplete(vocabularyDTO.getBaseUri(), vocabularyDTO.getExternalVocabularyId(), input, lang);
        Map<Long, List<ConceptRemoteAutocompleteDTO>> conceptIdToResults = new LinkedHashMap<>();
        Map<Long, ConceptRemoteAutocompleteDTO> conceptIdToPrefLabel = new HashMap<>();
        for (ConceptRemoteAutocompleteDTO autocompleteDTO : autocompleteDTOS) {
            if (!conceptIdToResults.containsKey(autocompleteDTO.identifier())) {
                conceptIdToResults.put(autocompleteDTO.identifier(), new ArrayList<>());
            }
            if (!isAltLabel(autocompleteDTO)) {
                conceptIdToPrefLabel.put(autocompleteDTO.identifier(), autocompleteDTO);
            }
            conceptIdToResults.get(autocompleteDTO.identifier()).add(autocompleteDTO);
        }

        List<ConceptAutocompleteDetachedDTO> results = new ArrayList<>();
        for (Map.Entry<Long, List<ConceptRemoteAutocompleteDTO>> entry : conceptIdToResults.entrySet()) {
            results.addAll(detachedResultsOfConcept(vocabularyDTO, entry.getValue(), conceptIdToPrefLabel.get(entry.getKey())));
        }
        return results;
    }

    /**
     * Turns every label matching the input for one remote concept into its own autocomplete result.
     * All of them share the labels and the definition of that concept, so the caller displays the same
     * information whichever label was matched.
     *
     * @param vocabularyDTO   the vocabulary the concept belongs to
     * @param labelsOfConcept the matching labels of that concept, in the order the thesaurus returned them
     * @param prefLabel       the preferred label of that concept, null when only alt labels matched
     * @return one result per label, or an empty list when the concept cannot be identified
     */
    @NonNull
    private List<ConceptAutocompleteDetachedDTO> detachedResultsOfConcept(@NonNull VocabularyDTO vocabularyDTO,
                                                                          @NonNull List<ConceptRemoteAutocompleteDTO> labelsOfConcept,
                                                                          @Nullable ConceptRemoteAutocompleteDTO prefLabel) {
        ConceptRemoteAutocompleteDTO reference = prefLabel != null ? prefLabel : labelsOfConcept.get(0);

        // The thesaurus's own "identifier" field, not its uri : a uri can be an ark, which does not
        // encode the canonical numeric id (see ConceptService#fetchConceptDesignatedBy) and must never
        // be saved as external_id.
        if (reference.identifier() == null) {
            log.warn("Ignoring remote autocomplete result '{}' : the thesaurus returned no identifier", reference.label());
            return List.of();
        }
        String externalId = String.valueOf(reference.identifier());

        ConceptDTO concept = ConceptDTO.builder()
                .externalId(externalId)
                .vocabulary(vocabularyDTO)
                .deleted(false)
                .build();

        List<String> altLabels = labelsOfConcept.stream()
                .filter(ConceptService::isAltLabel)
                .map(ConceptRemoteAutocompleteDTO::label)
                .toList();

        String definition = labelsOfConcept.stream()
                .map(ConceptRemoteAutocompleteDTO::definition)
                .filter(value -> value != null && !value.isBlank())
                .findFirst()
                .orElse("");

        List<ConceptAutocompleteDetachedDTO> results = new ArrayList<>();
        for (ConceptRemoteAutocompleteDTO matchingLabel : labelsOfConcept) {
            results.add(new ConceptAutocompleteDetachedDTO(
                    labelToDisplay(matchingLabel, concept),
                    reference.label(),
                    altLabels,
                    definition,
                    vocabularyDTO.completeUri()));
        }
        return results;
    }

    @NonNull
    public Optional<ConceptAutocompleteDetachedDTO> fetchConceptDesignatedBy(@NonNull VocabularyDTO vocabularyDTO, @NonNull String uri) {
        String externalId = ConceptApiUtils.externalIdFromUri(uri);
        if (externalId == null) {
            return Optional.empty();
        }
        FullInfoDTO info;
        try {
            info = conceptApi.fetchConceptInfoByUri(vocabularyDTO.getBaseUri(), uri);
        } catch (RuntimeException e) {
            log.warn("Could not read the concept designated by {} on {}", uri, vocabularyDTO.getBaseUri(), e);
            return Optional.empty();
        }
        if (info == null || info.getPrefLabel() == null || info.getPrefLabel().length == 0) {
            log.warn("The URL {} designates the concept {}, which the thesaurus did not return", uri, externalId);
            return Optional.empty();
        }

        if (externalId.startsWith("ark:")) {
            // The ark does not encode the thesaurus's canonical numeric id (e.g. ark:/26678/pcrtp9tsh62g34
            // resolves to 266341 on Pactols), so it must never be saved as external_id : the same concept
            // designated once by ark and once by idc would then be saved as two different local Concept
            // rows, and whichever one branch/collection configs point at could be missing the labels and
            // hierarchy children only imported under the other. ConceptApi#conceptIdOf enforces the same
            // rule before calling the down-expansion endpoint.
            if (info.getIdentifier() == null || info.getIdentifier().length == 0) {
                log.warn("The thesaurus did not return a canonical id for ark {}, refusing to save it as external_id", externalId);
                return Optional.empty();
            }
            externalId = info.getIdentifierStr();
        }

        ConceptDTO concept = ConceptDTO.builder()
                .externalId(externalId)
                .vocabulary(vocabularyDTO)
                .deleted(false)
                .build();

        String prefLabel = valueInUserLang(info.getPrefLabel());
        ConceptLabelDTO labelToDisplay = new ConceptPrefLabelDTO();
        labelToDisplay.setConcept(concept);
        labelToDisplay.setVocabulary(vocabularyDTO);
        labelToDisplay.setLabel(prefLabel);

        return Optional.of(new ConceptAutocompleteDetachedDTO(
                labelToDisplay,
                prefLabel,
                altLabelsOf(info),
                Objects.requireNonNullElse(valueInUserLang(info.getDefinition()), ""),
                vocabularyDTO.completeUri()));
    }

    @Nullable
    private String valueInUserLang(@Nullable PurlInfoDTO[] values) {
        if (values == null || values.length == 0) {
            return null;
        }
        UserInfo info = ExecutionContextHolder.get();
        String lang = Objects.isNull(info) ? null : info.getLang();
        return Arrays.stream(values)
                .filter(value -> lang != null && lang.equalsIgnoreCase(value.getLang()))
                .map(PurlInfoDTO::getValue)
                .findFirst()
                .orElseGet(() -> values[0].getValue());
    }

    @NonNull
    private List<String> altLabelsOf(@NonNull FullInfoDTO info) {
        if (info.getAltLabel() == null) {
            return List.of();
        }
        return Arrays.stream(info.getAltLabel()).map(PurlInfoDTO::getValue).toList();
    }

    @NonNull
    private ConceptLabelDTO labelToDisplay(@NonNull ConceptRemoteAutocompleteDTO remoteLabel, @NonNull ConceptDTO concept) {
        ConceptLabelDTO label = isAltLabel(remoteLabel) ? new ConceptAltLabelDTO() : new ConceptPrefLabelDTO();
        label.setConcept(concept);
        label.setVocabulary(concept.getVocabulary());
        label.setLabel(remoteLabel.label());
        return label;
    }

    private static boolean isAltLabel(@NonNull ConceptRemoteAutocompleteDTO remoteLabel) {
        return Boolean.TRUE.equals(remoteLabel.isAltLabel());
    }
}
