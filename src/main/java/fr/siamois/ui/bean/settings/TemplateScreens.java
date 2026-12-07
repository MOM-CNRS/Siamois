package fr.siamois.ui.bean.settings;

import org.primefaces.PrimeFaces;
import org.primefaces.model.DefaultStreamedContent;
import org.primefaces.model.StreamedContent;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** Ce que partagent les écrans de paramètres des modèles (export, import) : filtre, dates, dialogues, téléchargement. */
public final class TemplateScreens {

    private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("dd/MM/yyyy").withZone(ZoneId.systemDefault());

    private TemplateScreens() {
    }

    public static String formatDate(Instant instant) {
        return instant == null ? "" : DATE_FORMAT.format(instant);
    }

    /** Sans accents ni majuscules, pour filtrer et nommer un fichier ; vide pour null. */
    public static String normalize(String s) {
        if (s == null) return "";
        return Normalizer.normalize(s, Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT)
                .trim();
    }

    public static boolean blank(String s) {
        return s == null || s.isBlank();
    }

    /** @param fallbackName nom du fichier quand celui du modèle n'a aucun caractère utilisable */
    public static StreamedContent jsonDownload(String json, String name, String fallbackName) {
        String ascii = normalize(name).replaceAll("[^a-z0-9]+", "-").replaceAll("^-", "").replaceAll("-$", "");
        return DefaultStreamedContent.builder()
                .name((ascii.isEmpty() ? fallbackName : ascii) + ".json")
                .contentType("application/json")
                .stream(() -> new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)))
                .build();
    }

    public static void showDialog(String widgetVar) {
        PrimeFaces.current().ajax().update(widgetVar);
        PrimeFaces.current().executeScript("PF('" + widgetVar + "').show();");
    }

    public static void hideDialog(String widgetVar) {
        PrimeFaces.current().executeScript("PF('" + widgetVar + "').hide();");
    }
}
