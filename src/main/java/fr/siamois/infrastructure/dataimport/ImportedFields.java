package fr.siamois.infrastructure.dataimport;

import fr.siamois.domain.models.form.customfield.CustomField;
import fr.siamois.domain.models.form.customfield.basetypes.CustomFieldBoolean;
import fr.siamois.domain.models.form.customfield.basetypes.CustomFieldDateTime;
import fr.siamois.domain.models.form.customfield.basetypes.CustomFieldDecimal;
import fr.siamois.domain.models.form.customfield.basetypes.CustomFieldInteger;
import fr.siamois.domain.models.form.customfield.basetypes.CustomFieldText;
import fr.siamois.domain.models.form.customfield.recordingunit.CustomFieldMeasurement;
import fr.siamois.domain.models.form.customfield.spatialunit.CustomFieldSelectOneSpatialUnit;
import fr.siamois.domain.models.form.customfield.vocabulary.CustomFieldConcept;

import java.util.Map;
import java.util.Set;

/** Which fields of a project a mapping can offer on top of the import's own columns. */
public final class ImportedFields {

    private static final String TYPE = "type";
    private static final String IDENTIFIER = "identifier";
    private static final String DESCRIPTION = "description";
    private static final String COMMENTS = "comments";
    private static final String ACTION_UNIT = "actionUnit";

    /** Table → the bindings of the system fields its import columns already fill. */
    private static final Map<String, Set<String>> COVERED = Map.of(
            ImportSchema.RECORDING_UNIT, Set.of("fullIdentifier", TYPE, "nature", "geomorphologicalCycle",
                    "geomorphologicalAgent", "normalizedInterpretation", "author", "contributors", "openingDate",
                    "creationTime", "closingDate", "endDate", "spatialUnit", ACTION_UNIT, "phases", DESCRIPTION,
                    COMMENTS, "taq", "tpq", "erosionShape", "erosionOrientation", "erosionProfile",
                    "chronologicalPhase", "matrixColor"),
            ImportSchema.SPECIMEN, Set.of("fullIdentifier", "otherIdentifier", "isolationNumber", "authors",
                    "collectors", TYPE, "collectionDate", "material", "materialClass", "normalizedInterpretation",
                    DESCRIPTION, COMMENTS, "chronologicalAttribution", "taq", "tpq", "numberOfElements",
                    "containers", "recordingUnit", ACTION_UNIT),
            ImportSchema.PHASE, Set.of(IDENTIFIER, TYPE, "title", DESCRIPTION, "orderNumber", "lowerBound",
                    "upperBound", "periods", "keywords", ACTION_UNIT),
            ImportSchema.CONTAINER, Set.of(IDENTIFIER, TYPE, ACTION_UNIT),
            ImportSchema.DOCUMENT, Set.of(IDENTIFIER, "title", TYPE, "category", DESCRIPTION, "supportNatures",
                    "format", "authors", "contributors", "publisher", "productionDate", "itemCount", COMMENTS,
                    ACTION_UNIT),
            ImportSchema.STUDY, Set.of(IDENTIFIER, TYPE, "studyDate", "reportCode", "treatmentStart", "treatmentEnd",
                    "treatmentPlace", "treatmentManager", "treatmentIdentifier", "treatmentComments", ACTION_UNIT));

    private ImportedFields() {
        throw new UnsupportedOperationException();
    }

    /** Whether the import already has a column for this system field of the table. */
    public static boolean isCovered(String tableId, CustomField systemField) {
        String binding = systemField.getValueBinding();
        return binding != null && COVERED.getOrDefault(tableId, Set.of()).contains(binding);
    }

    /** Whether values of this kind of field can be written: not persons nor links to records, except a place. */
    public static boolean isWritable(CustomField field) {
        return field instanceof CustomFieldText || field instanceof CustomFieldInteger
                || field instanceof CustomFieldDecimal || field instanceof CustomFieldDateTime
                || field instanceof CustomFieldBoolean || field instanceof CustomFieldMeasurement
                || field instanceof CustomFieldConcept || field instanceof CustomFieldSelectOneSpatialUnit;
    }
}
