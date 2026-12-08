package fr.siamois.domain.services.dataimport;

import fr.siamois.domain.models.UserInfo;
import fr.siamois.domain.models.exceptions.permission.ForbiddenOperationException;
import fr.siamois.domain.models.exporttemplate.ExportTemplateDefinition;
import fr.siamois.domain.models.exporttemplate.ExportTemplateDefinition.Sheet;
import fr.siamois.domain.models.exporttemplate.ExportTemplateJson;
import fr.siamois.domain.models.exporttemplate.InvalidExportTemplateException;
import fr.siamois.domain.models.importtemplate.DuplicateImportTemplateException;
import fr.siamois.domain.models.importtemplate.ImportTemplate;
import fr.siamois.domain.models.institution.Institution;
import fr.siamois.domain.services.exporttemplate.ExportTemplateService;
import fr.siamois.domain.services.permissions.ProfilePermissionService;
import fr.siamois.domain.services.permissions.TemplateAccess;
import fr.siamois.dto.entity.ImportTemplateDTO;
import fr.siamois.infrastructure.database.repositories.importtemplate.ImportTemplateRepository;
import fr.siamois.infrastructure.dataimport.ImportTemplateMapper;
import fr.siamois.infrastructure.dataimport.SheetMetadata;
import fr.siamois.mapper.InstitutionMapper;
import fr.siamois.mapper.PersonMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * Gestion des modèles d'import d'une institution : liste, création, copie, import/export du JSON, édition de la
 * définition. Même règles que {@link ExportTemplateService} : lire demande l'accès aux données de l'institution,
 * écrire demande la gestion des paramètres (instance ou organisation), un modèle publié est en lecture seule.
 * Toute définition est vérifiée par {@link ImportTemplateMapper#check} avant d'être enregistrée.
 */
@Service
@RequiredArgsConstructor
public class ImportTemplateService {

    private static final List<String> SHIPPED_RESOURCES = List.of("import-templates/inventaire-detaille-oa.json",
            "import-templates/inventaire-contenants.json");

    private final ImportTemplateRepository importTemplateRepository;
    private final ProfilePermissionService profilePermissionService;
    private final InstitutionMapper institutionMapper;
    private final PersonMapper personMapper;

    // ------------------------------------------------------------------ lecture

    /** Liste des modèles de l'institution ; les modèles livrés avec l'application y sont ajoutés, publiés, s'ils manquent. */
    @Transactional
    public List<ImportTemplateDTO> findAll(UserInfo userInfo) {
        assertCanView(userInfo);
        shippedTemplates().forEach(shipped -> provision(userInfo, shipped));
        return importTemplateRepository.findByInstitutionOrderByNameAsc(institutionOf(userInfo)).stream()
                .map(ImportTemplateService::toDto)
                .toList();
    }

    @Transactional(readOnly = true)
    public ImportTemplateDTO find(UserInfo userInfo, Long id) {
        assertCanView(userInfo);
        return toDto(load(userInfo, id));
    }

    @Transactional(readOnly = true)
    public ExportTemplateDefinition getDefinition(UserInfo userInfo, Long id) {
        assertCanView(userInfo);
        return ExportTemplateJson.parse(load(userInfo, id).getDefinition());
    }

    /** Le mapping que décrit le modèle, au format que lisent les parseurs de l'import. */
    @Transactional(readOnly = true)
    public SheetMetadata getSheetMetadata(UserInfo userInfo, Long id) {
        assertCanView(userInfo);
        return ImportTemplateMapper.toSheetMetadata(ExportTemplateJson.parse(load(userInfo, id).getDefinition()));
    }

    /** JSON partageable d'un modèle (sans aucune donnée locale). */
    @Transactional(readOnly = true)
    public String exportJson(UserInfo userInfo, Long id) {
        assertCanView(userInfo);
        return load(userInfo, id).getDefinition();
    }

    // ------------------------------------------------------------------ création

    /** Modèle neuf : la feuille d'une table, sans source ni colonne (à brancher dans l'éditeur). */
    @Transactional
    public ImportTemplateDTO createBlank(UserInfo userInfo, String name, String tableLabel) {
        assertCanManage(userInfo);
        Sheet sheet = new Sheet(tableLabel, false, List.of(), List.of(), List.of());
        ExportTemplateDefinition definition = new ExportTemplateDefinition(
                ExportTemplateDefinition.CURRENT_SCHEMA_VERSION, UUID.randomUUID().toString(), "1.0.0", name, null, List.of(sheet));
        return toDto(save(userInfo, definition, false));
    }

    /**
     * Importe un JSON (fichier saisi ou issu d'une instance centrale). Il est validé par la grammaire puis par
     * {@link ImportTemplateMapper#check} ; si l'institution a déjà un modèle de même identifiant global, l'import
     * est enregistré sous un nouvel identifiant.
     */
    @Transactional
    public ImportTemplateDTO importJson(UserInfo userInfo, String json) {
        assertCanManage(userInfo);
        return toDto(save(userInfo, ExportTemplateJson.parse(json), true));
    }

    /** Les modèles livrés avec l'application : « SIAMOIS standard », puis ceux des ressources. */
    static List<ExportTemplateDefinition> shippedTemplates() {
        return Stream.concat(Stream.of(ImportTemplateMapper.standardTemplate()),
                SHIPPED_RESOURCES.stream().map(ImportTemplateService::readResource)).toList();
    }

    private static ExportTemplateDefinition readResource(String path) {
        try (InputStream in = new ClassPathResource(path).getInputStream()) {
            return ExportTemplateJson.parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read the shipped import template " + path, e);
        }
    }

    /** Ajoute à l'institution un modèle livré s'il manque, ou le remet à jour s'il a changé dans l'application. */
    private void provision(UserInfo userInfo, ExportTemplateDefinition shipped) {
        Institution institution = institutionOf(userInfo);
        Optional<ImportTemplate> present = importTemplateRepository.findByInstitutionAndTemplateUuid(institution, shipped.id());
        if (present.isPresent()) {
            refresh(present.get(), shipped);
        } else if (!importTemplateRepository.existsByInstitutionAndNameIgnoreCaseAndVersion(institution, shipped.name(), shipped.version())) {
            ImportTemplate template = save(userInfo, shipped, true);
            template.setPublished(true);
            importTemplateRepository.save(template);
        }
    }

    private void refresh(ImportTemplate template, ExportTemplateDefinition shipped) {
        String json = ExportTemplateJson.toJson(shipped);
        if (!template.isPublished() || json.equals(ExportTemplateJson.toJson(ExportTemplateJson.parse(template.getDefinition())))) {
            return;
        }
        apply(template, shipped, json);
        importTemplateRepository.save(template);
    }

    @Transactional
    public ImportTemplateDTO duplicate(UserInfo userInfo, Long id, String newName) {
        assertCanManage(userInfo);
        ImportTemplate source = load(userInfo, id);
        ExportTemplateDefinition d = ExportTemplateJson.parse(source.getDefinition());
        String name = newName;
        for (int n = 2; importTemplateRepository.existsByInstitutionAndNameIgnoreCaseAndVersion(source.getInstitution(), name, d.version()); n++) {
            name = newName + " " + n;
        }
        return toDto(save(userInfo, new ExportTemplateDefinition(
                d.schemaVersion(), UUID.randomUUID().toString(), d.version(), name, d.fileNamePattern(), d.sheets()), true));
    }

    /** Nouvelle version d'un modèle : même nom, nouvelle étiquette de version, non publiée. */
    @Transactional
    public ImportTemplateDTO newVersion(UserInfo userInfo, Long id) {
        assertCanManage(userInfo);
        ImportTemplate source = load(userInfo, id);
        ExportTemplateDefinition d = ExportTemplateJson.parse(source.getDefinition());
        String version = d.version();
        do {
            version = ExportTemplateService.nextVersion(version);
        } while (importTemplateRepository.existsByInstitutionAndNameIgnoreCaseAndVersion(source.getInstitution(), d.name(), version));
        return toDto(save(userInfo, new ExportTemplateDefinition(
                d.schemaVersion(), UUID.randomUUID().toString(), version, d.name(), d.fileNamePattern(), d.sheets()), true));
    }

    // ------------------------------------------------------------------ modification

    /** Remplace la définition ; l'identifiant global ne change jamais. */
    @Transactional
    public ImportTemplateDTO updateDefinition(UserInfo userInfo, Long id, ExportTemplateDefinition definition) {
        assertCanManage(userInfo);
        return replaceDefinition(loadEditable(userInfo, id), definition);
    }

    private ImportTemplateDTO replaceDefinition(ImportTemplate template, ExportTemplateDefinition definition) {
        if (!template.getTemplateUuid().equals(definition.id())) {
            throw new InvalidExportTemplateException("The template id cannot change");
        }
        assertValid(definition, true);
        assertUnique(template.getInstitution(), definition.name(), definition.version(), template.getId());
        // Un aller-retour par le codec garantit que ce qui est stocké respecte la grammaire.
        String json = ExportTemplateJson.toJson(ExportTemplateJson.parse(ExportTemplateJson.toJson(definition)));
        apply(template, definition, json);
        return toDto(importTemplateRepository.save(template));
    }

    @Transactional
    public ImportTemplateDTO rename(UserInfo userInfo, Long id, String newName) {
        assertCanManage(userInfo);
        ImportTemplate template = loadEditable(userInfo, id);
        ExportTemplateDefinition d = ExportTemplateJson.parse(template.getDefinition());
        return replaceDefinition(template, new ExportTemplateDefinition(
                d.schemaVersion(), d.id(), d.version(), newName, d.fileNamePattern(), d.sheets()));
    }

    /** Publie le modèle : il devient en lecture seule, pour tout appel, et ne reste que duplicable. */
    @Transactional
    public ImportTemplateDTO publish(UserInfo userInfo, Long id) {
        assertCanManage(userInfo);
        ImportTemplate template = load(userInfo, id);
        ExportTemplateDefinition definition = ExportTemplateJson.parse(template.getDefinition());
        assertValid(definition, false);
        template.setPublished(true);
        return toDto(importTemplateRepository.save(template));
    }

    @Transactional
    public void delete(UserInfo userInfo, Long id) {
        assertCanManage(userInfo);
        importTemplateRepository.delete(load(userInfo, id));
    }

    // ------------------------------------------------------------------ interne

    /**
     * @param allowIncomplete un brouillon peut avoir des feuilles sans source ni colonne (modèle neuf) ; un modèle
     *                        qu'on publie doit alimenter ses tables
     */
    private static void assertValid(ExportTemplateDefinition definition, boolean allowIncomplete) {
        List<String> problems = ImportTemplateMapper.check(definition, allowIncomplete);
        if (!problems.isEmpty()) {
            throw new InvalidExportTemplateException("Invalid import template: " + String.join("; ", problems));
        }
    }

    private ImportTemplate save(UserInfo userInfo, ExportTemplateDefinition parsed, boolean validate) {
        Institution institution = institutionOf(userInfo);
        ExportTemplateDefinition definition = parsed;
        if (validate) {
            assertValid(definition, true);
        }
        if (importTemplateRepository.existsByInstitutionAndTemplateUuid(institution, definition.id())) {
            definition = new ExportTemplateDefinition(
                    definition.schemaVersion(), UUID.randomUUID().toString(), definition.version(),
                    definition.name(), definition.fileNamePattern(), definition.sheets());
        }
        assertUnique(institution, definition.name(), definition.version(), null);
        ImportTemplate template = new ImportTemplate();
        template.setInstitution(institution);
        template.setCreatedBy(personMapper.invertConvert(userInfo.getUser()));
        apply(template, definition, ExportTemplateJson.toJson(definition));
        return importTemplateRepository.save(template);
    }

    /** La paire nom + version identifie un modèle dans l'institution. */
    private void assertUnique(Institution institution, String name, String version, Long excludeId) {
        boolean taken = excludeId == null
                ? importTemplateRepository.existsByInstitutionAndNameIgnoreCaseAndVersion(institution, name, version)
                : importTemplateRepository.existsByInstitutionAndNameIgnoreCaseAndVersionAndIdNot(institution, name, version, excludeId);
        if (taken) {
            throw new DuplicateImportTemplateException(name, version);
        }
    }

    private static void apply(ImportTemplate template, ExportTemplateDefinition definition, String json) {
        template.setTemplateUuid(definition.id());
        template.setName(definition.name());
        template.setVersion(definition.version());
        template.setDefinition(json);
    }

    private ImportTemplate load(UserInfo userInfo, Long id) {
        return importTemplateRepository.findByIdAndInstitution(id, institutionOf(userInfo))
                .orElseThrow(() -> new NoSuchElementException("Import template " + id + " not found"));
    }

    /** Charge un modèle à modifier : un modèle publié est refusé. */
    private ImportTemplate loadEditable(UserInfo userInfo, Long id) {
        ImportTemplate template = load(userInfo, id);
        if (template.isPublished()) {
            throw new ForbiddenOperationException("The import template " + id + " is published and read-only");
        }
        return template;
    }

    private Institution institutionOf(UserInfo userInfo) {
        return institutionMapper.invertConvert(userInfo.getInstitution());
    }

    private void assertCanView(UserInfo userInfo) {
        TemplateAccess.assertCanView(profilePermissionService, userInfo, "import templates");
    }

    private void assertCanManage(UserInfo userInfo) {
        TemplateAccess.assertCanManage(profilePermissionService, userInfo, "import templates");
    }

    private static ImportTemplateDTO toDto(ImportTemplate t) {
        return new ImportTemplateDTO(t.getId(), t.getTemplateUuid(), t.getName(), t.getVersion(),
                t.getCreatedAt(), t.getUpdatedAt(), t.isPublished());
    }
}
