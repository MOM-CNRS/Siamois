package fr.siamois.domain.models.institution;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** The logo image of an organisation (already cropped), kept apart from {@link Institution} so it is only read on demand. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "institution_logo")
public class InstitutionLogo {

    @Id
    @Column(name = "fk_institution_id")
    private Long institutionId;

    @Column(name = "content", nullable = false)
    private byte[] content;

    @Column(name = "content_type", nullable = false, length = 100)
    private String contentType;

    public InstitutionLogo(Long institutionId, byte[] content, String contentType) {
        this.institutionId = institutionId;
        this.content = content;
        this.contentType = contentType;
    }
}
