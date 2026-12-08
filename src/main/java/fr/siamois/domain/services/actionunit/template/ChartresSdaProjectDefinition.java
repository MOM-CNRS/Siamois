package fr.siamois.domain.services.actionunit.template;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import fr.siamois.domain.services.actionunit.DefaultProjectDefinition;
import fr.siamois.domain.services.actionunit.ThesaurusProjectConfigSeeder;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.Map;

/**
 * What the "Chartres - SDA" template changes to the default project, written in
 * {@code chartres-sda-project/definition.json}: the vocabulary fields read in the operation's own thesaurus (field code
 * to the identifier of its branch there), and the types of the tables whose type list is one of them.
 */
@Component
public class ChartresSdaProjectDefinition {

    static final String RESOURCE = "chartres-sda-project/definition.json";

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record Content(String thesaurus, Map<String, String> fields, List<DefaultProjectDefinition.Table> tables) {
    }

    private final ThesaurusProjectConfigSeeder.Overlay overlay;

    public ChartresSdaProjectDefinition() {
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(RESOURCE)) {
            if (in == null) {
                throw new IllegalStateException("Missing resource " + RESOURCE);
            }
            Content content = new ObjectMapper().readValue(in, Content.class);
            this.overlay = new ThesaurusProjectConfigSeeder.Overlay(content.thesaurus(), content.fields(), content.tables());
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read " + RESOURCE, e);
        }
    }

    public ThesaurusProjectConfigSeeder.Overlay overlay() {
        return overlay;
    }
}
