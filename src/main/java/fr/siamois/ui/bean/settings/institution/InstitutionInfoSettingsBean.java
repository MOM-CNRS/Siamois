package fr.siamois.ui.bean.settings.institution;

import fr.siamois.domain.events.publisher.InstitutionChangeEventPublisher;
import fr.siamois.domain.models.events.LoginEvent;
import fr.siamois.domain.services.InstitutionService;
import fr.siamois.dto.entity.InstitutionDTO;
import fr.siamois.ui.bean.LangBean;
import fr.siamois.ui.bean.SessionSettingsBean;
import fr.siamois.utils.MessageUtils;
import jakarta.faces.application.FacesMessage;
import lombok.Getter;
import lombok.Setter;
import org.springframework.context.annotation.Scope;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.io.Serializable;
import java.util.Base64;

@Getter
@Setter
@Component
@Scope(value = "session")
public class InstitutionInfoSettingsBean implements Serializable {

    private final transient InstitutionService institutionService;
    private final transient InstitutionChangeEventPublisher institutionChangeEventPublisher;
    private final LangBean langBean;
    private final SessionSettingsBean sessionSettingsBean;
    private InstitutionDTO institution;
    private String fName;
    /** The new (already cropped) logo as a PNG data URL, posted by the cropper; empty when unchanged. */
    private String logoData;
    /** Set when the user asked to drop the current logo. */
    private boolean removeLogo;

    private static final String PNG_DATA_PREFIX = "data:image/png;base64,";
    private static final int MAX_LOGO_BYTES = 512 * 1024;
    private static final byte[] PNG_MAGIC = {(byte) 0x89, 'P', 'N', 'G'};

    public InstitutionInfoSettingsBean(InstitutionService institutionService,
                                       InstitutionChangeEventPublisher institutionChangeEventPublisher, LangBean langBean,
                                       SessionSettingsBean sessionSettingsBean) {
        this.institutionService = institutionService;
        this.institutionChangeEventPublisher = institutionChangeEventPublisher;
        this.langBean = langBean;
        this.sessionSettingsBean = sessionSettingsBean;
    }

    public void init(InstitutionDTO institution) {
        this.institution = institution;
        fName = institution.getName();
        logoData = null;
        removeLogo = false;
    }

    /** Saves the name and the logo, whichever changed. */
    public void updateName() {
        boolean changed = false;
        if (fName != null && !fName.equalsIgnoreCase(institution.getName())) {
            institution.setName(fName);
            institution = institutionService.update(institution);
            changed = true;
        }
        byte[] png = decodeLogo();
        if (png != null) {
            institution = institutionService.setLogo(institution.getId(), png, "image/png");
            changed = true;
        } else if (removeLogo && institution.getLogoVersion() != null) {
            institution = institutionService.removeLogo(institution.getId());
            changed = true;
        }
        logoData = null;
        removeLogo = false;
        if (changed) {
            refreshSelectedInstitution();
            institutionChangeEventPublisher.publishInstitutionChangeEvent();
            MessageUtils.displayInfoMessage(langBean, "organisationSettings.action.infoUpdated");
        } else {
            MessageUtils.displayMessage(langBean, FacesMessage.SEVERITY_WARN, "organisationSettings.action.unchanged");
        }
    }

    /** The sidebar shows the selected institution: keep it in step with what was just saved. */
    private void refreshSelectedInstitution() {
        InstitutionDTO selected = sessionSettingsBean.getSelectedInstitution();
        if (selected != null && selected.getId().equals(institution.getId())) {
            selected.setName(institution.getName());
            selected.setLogoVersion(institution.getLogoVersion());
        }
    }

    /** @return the posted PNG bytes, or null when there is no (valid) new logo */
    private byte[] decodeLogo() {
        if (logoData == null || !logoData.startsWith(PNG_DATA_PREFIX)) {
            return null;
        }
        try {
            byte[] bytes = Base64.getDecoder().decode(logoData.substring(PNG_DATA_PREFIX.length()));
            if (bytes.length > MAX_LOGO_BYTES || bytes.length < PNG_MAGIC.length) {
                return null;
            }
            for (int i = 0; i < PNG_MAGIC.length; i++) {
                if (bytes[i] != PNG_MAGIC[i]) {
                    return null;
                }
            }
            return bytes;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    @EventListener(LoginEvent.class)
    public void reset() {
        institution = null;
        fName = null;
        logoData = null;
        removeLogo = false;
    }

}
