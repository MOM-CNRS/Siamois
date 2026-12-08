package fr.siamois.infrastructure.dataimport;

import fr.siamois.domain.models.form.customfield.person.CustomFieldSelectOnePerson;
import fr.siamois.domain.models.form.customfield.basetypes.CustomFieldText;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ImportedFieldsTest {

    @Test
    void aSystemFieldWithItsOwnColumnIsNotOfferedAgain() {
        CustomFieldText field = new CustomFieldText();
        assertThat(ImportedFields.isCovered(ImportSchema.CONTAINER, field)).isFalse();
        field.setValueBinding("identifier");
        assertThat(ImportedFields.isCovered(ImportSchema.CONTAINER, field)).isTrue();
        field.setValueBinding("weight");
        assertThat(ImportedFields.isCovered(ImportSchema.CONTAINER, field)).isFalse();
    }

    @Test
    void personsAreNotWritable() {
        assertThat(ImportedFields.isWritable(new CustomFieldText())).isTrue();
        assertThat(ImportedFields.isWritable(new CustomFieldSelectOnePerson())).isFalse();
    }
}
