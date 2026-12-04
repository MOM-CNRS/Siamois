package fr.siamois.domain.models.importtemplate;

import lombok.Getter;

@Getter
public class DuplicateImportTemplateException extends RuntimeException {

    private final String templateName;
    private final String templateVersion;

    public DuplicateImportTemplateException(String templateName, String templateVersion) {
        super("An import template named '" + templateName + "' in version '" + templateVersion + "' already exists");
        this.templateName = templateName;
        this.templateVersion = templateVersion;
    }
}
