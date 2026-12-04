package fr.siamois.domain.models.form.customfieldanswer.spatialunit;

import fr.siamois.domain.models.form.customfieldanswer.CustomFieldAnswer;
import fr.siamois.domain.models.spatialunit.SpatialUnit;
import jakarta.persistence.*;

import java.util.List;
import java.util.Objects;

@Entity
public abstract class CustomFieldAnswerSpatialUnit extends CustomFieldAnswer {

    /** Not stored here: the picks of a reference field are links of relation_link (ReferenceAnswerLinks). */
    @Transient
    protected List<SpatialUnit> spatialUnits;

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof CustomFieldAnswerSpatialUnit that)) return false;
        if (!super.equals(o)) return false;
        return Objects.equals(spatialUnits, that.spatialUnits);
    }

    @Override
    public int hashCode() {
        return Objects.hash(super.hashCode(), spatialUnits);
    }
}
