package fr.siamois.dto.entity;

import lombok.Data;

import java.io.Serializable;
import java.time.OffsetDateTime;


@Data
public class InstitutionDTO implements Serializable {

        private String name;
        private String description;
        private String identifier;
        private Long id;
        /** Null when the organisation has no logo; changes with each upload. */
        private Long logoVersion;
        private OffsetDateTime creationDate;

        @Override
        public String toString() {
                return name;
        }
}
