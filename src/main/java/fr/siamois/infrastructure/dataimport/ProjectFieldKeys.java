package fr.siamois.infrastructure.dataimport;

import java.util.Locale;

/**
 * How a mapping names a field of the project rather than a column of the import: by its concept, as export templates
 * do, written {@code @thesaurus/concept}. The same text is the field's key on the import screen, in the {@code _meta}
 * sheet and as the target of a template.
 */
public final class ProjectFieldKeys {

    private static final String PREFIX = "@";

    private ProjectFieldKeys() {
        throw new UnsupportedOperationException();
    }

    public static String of(String thesaurusId, String conceptId) {
        return (PREFIX + thesaurusId + "/" + conceptId).toLowerCase(Locale.ROOT);
    }

    public static boolean isProjectField(String key) {
        return key != null && key.startsWith(PREFIX) && key.indexOf('/') > 1;
    }
}
