package fr.siamois.domain.models.form.customfieldanswer.actionunit;

import fr.siamois.domain.models.actionunit.ActionUnit;
import fr.siamois.domain.models.form.customfieldanswer.CustomFieldAnswer;
import jakarta.persistence.*;

import java.util.List;
import java.util.Objects;

@Entity
public abstract class CustomFieldAnswerActionUnit extends CustomFieldAnswer {

    /** Not stored here: the picks of a reference field are links of relation_link (ReferenceAnswerLinks). */
    @Transient
    protected List<ActionUnit> actionUnits;

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof CustomFieldAnswerActionUnit that)) return false;
        if (!super.equals(o)) return false;
        return Objects.equals(actionUnits, that.actionUnits);
    }

    @Override
    public int hashCode() {
        return Objects.hash(super.hashCode(), actionUnits);
    }
}
