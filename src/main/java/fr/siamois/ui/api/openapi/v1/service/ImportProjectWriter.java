package fr.siamois.ui.api.openapi.v1.service;

import fr.siamois.domain.models.UserInfo;
import fr.siamois.domain.models.actionunit.ActionUnit;
import fr.siamois.domain.models.exceptions.actionunit.ActionUnitAlreadyExistsException;
import fr.siamois.domain.models.misc.SeedCounts;
import fr.siamois.domain.services.actionunit.ActionUnitService;
import fr.siamois.domain.services.vocabulary.ConceptService;
import fr.siamois.dto.entity.ActionUnitDTO;
import fr.siamois.dto.entity.vocabulary.ConceptDTO;
import fr.siamois.infrastructure.database.initializer.seeder.PersonSeeder;
import fr.siamois.infrastructure.database.initializer.seeder.ProjectFieldValues;
import fr.siamois.infrastructure.database.repositories.institution.InstitutionRepository;
import fr.siamois.infrastructure.database.repositories.DocumentRepository;
import fr.siamois.mapper.ConceptMapper;
import fr.siamois.mapper.DocumentSummaryMapper;
import fr.siamois.mapper.PersonMapper;
import fr.siamois.ui.api.openapi.v1.OpenApiExecutionContext;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.*;

/**
 * Updates the project an import runs in from the one line of its project sheet: a filled cell replaces the value, an
 * empty one leaves it. The identifier is never changed.
 */
@Service
@RequiredArgsConstructor
public class ImportProjectWriter {

    private final ActionUnitService actionUnitService;
    private final ConceptService conceptService;
    private final ConceptMapper conceptMapper;
    private final PersonSeeder personSeeder;
    private final PersonMapper personMapper;
    private final InstitutionRepository institutionRepository;
    private final DocumentRepository documentRepository;
    private final DocumentSummaryMapper documentSummaryMapper;

    public void write(List<ProjectFieldValues> lines, ActionUnitDTO project, UserInfo userInfo, SeedCounts seedCounts) {
        if (lines.isEmpty()) return;
        if (lines.size() > 1) {
            seedCounts.addWarning("Fiche projet : " + lines.size()
                    + " lignes au lieu d'une, le projet n'a pas été modifié");
            return;
        }
        ProjectFieldValues line = lines.get(0);
        Long institutionId = userInfo.getInstitution().getId();
        OpenApiExecutionContext.callWithUserInfo(userInfo, () -> {
            ActionUnitDTO dto = actionUnitService
                    .findAccessibleProjectByKey(String.valueOf(project.getId()), Set.of(institutionId))
                    .actionUnit();
            line.values().forEach((key, raw) -> {
                try {
                    apply(dto, key, raw, institutionId);
                } catch (RuntimeException e) {
                    seedCounts.addWarning(line.sheet() + ", ligne " + line.excelRowNumber() + " : '" + raw
                            + "' : " + e.getMessage());
                }
            });
            try {
                actionUnitService.save(userInfo, dto, dto.getType());
            } catch (ActionUnitAlreadyExistsException e) {
                throw new IllegalStateException("Fiche projet : " + e.getMessage(), e);
            }
            return null;
        });
    }

    void apply(ActionUnitDTO dto, String key, String raw, Long institutionId) {
        switch (key) {
            case "nom" -> rename(dto, raw, institutionId);
            case "type label" -> dto.setType(concept(raw, ActionUnit.TYPE_FIELD_CODE, institutionId, dto.getId()));
            case "code oa" -> dto.setOaCode(raw);
            case "debut terrain" -> dto.setFieldBeginDate(date(raw));
            case "fin terrain" -> dto.setFieldEndDate(date(raw));
            case "periodes label" -> dto.setPeriods(concepts(raw, ActionUnit.PERIODS_FIELD_CODE, institutionId, dto.getId()));
            case "sujets" -> dto.setSubjects(concepts(raw, ActionUnit.SUBJECTS_FIELD_CODE, institutionId, dto.getId()));
            case "responsable scientifique" -> setManager(dto, raw, institutionId);
            case "structure rattachement" -> dto.setHostStructure(raw);
            case "facade maritime" -> dto.setRegionMaritimeFacade(raw);
            case "document georeferencement" -> setGeoreferencing(dto, raw);
            case "commentaire" -> dto.setComments(raw);
            default -> throw new IllegalStateException("colonne inconnue : " + key);
        }
    }

    /** A name another project of the institution has would make the whole import fail on save. */
    private void rename(ActionUnitDTO dto, String name, Long institutionId) {
        if (name.equals(dto.getName())) return;
        if (actionUnitService.projectNameExists(institutionId, name)) {
            throw new IllegalStateException("un autre projet porte déjà ce nom");
        }
        dto.setName(name);
    }

    /** « Nom &amp; Prénom » or « Prénom Nom ». */
    private void setManager(ActionUnitDTO dto, String raw, Long institutionId) {
        int and = raw.indexOf('&');
        int space = raw.lastIndexOf(' ');
        if (and < 0 && space < 0) {
            throw new IllegalStateException("« Nom & Prénom » ou « Prénom Nom » attendu");
        }
        String first = (and >= 0 ? raw.substring(and + 1) : raw.substring(0, space)).trim();
        String last = (and >= 0 ? raw.substring(0, and) : raw.substring(space + 1)).trim();
        if (first.isEmpty() || last.isEmpty()) {
            throw new IllegalStateException("« Nom & Prénom » ou « Prénom Nom » attendu");
        }
        dto.setScientificManager(personMapper.convert(personSeeder.findOrCreateByName(first, last,
                institutionRepository.findById(institutionId).orElse(null))));
    }

    /** By the document's identifier, with or without the operation code before it. */
    private void setGeoreferencing(ActionUnitDTO dto, String raw) {
        var document = documentRepository.findByIdentifierAndActionUnitId(raw, dto.getId())
                .or(() -> documentRepository.findByIdentifierAndActionUnitId(raw.replaceFirst("^\\d+_", ""), dto.getId()))
                .orElseThrow(() -> new IllegalStateException("document introuvable dans le projet"));
        dto.setGeoreferencingDocument(documentSummaryMapper.convert(document));
    }

    private static OffsetDateTime date(String raw) {
        try {
            return LocalDate.parse(raw).atStartOfDay().atOffset(ZoneOffset.UTC);
        } catch (DateTimeParseException e) {
            throw new IllegalStateException("date AAAA-MM-JJ attendue", e);
        }
    }

    private ConceptDTO concept(String label, String fieldCode, Long institutionId, Long projectId) {
        return conceptMapper.convert(conceptService.resolveConceptByLabel(institutionId, projectId, fieldCode, label));
    }

    /** All or nothing: a term not found keeps the project's current list. */
    private Set<ConceptDTO> concepts(String raw, String fieldCode, Long institutionId, Long projectId) {
        Set<ConceptDTO> result = new LinkedHashSet<>();
        for (String label : raw.split("[&;]")) {
            if (!label.isBlank()) result.add(concept(label.trim(), fieldCode, institutionId, projectId));
        }
        return result;
    }
}
