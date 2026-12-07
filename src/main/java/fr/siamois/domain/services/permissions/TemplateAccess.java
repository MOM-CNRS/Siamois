package fr.siamois.domain.services.permissions;

import fr.siamois.domain.models.UserInfo;
import fr.siamois.domain.models.exceptions.permission.ForbiddenOperationException;
import fr.siamois.domain.models.permissions.PermissionConstants;

/**
 * Les droits sur les modèles (export, import) d'une institution : les lire demande de voir ses données, les écrire la
 * gestion des paramètres (instance ou organisation).
 */
public final class TemplateAccess {

    private TemplateAccess() {
    }

    public static boolean canManage(ProfilePermissionService permissions, UserInfo userInfo) {
        return permissions.hasInstancePermission(userInfo.getUser(), PermissionConstants.INSTANCE_MANAGE_SETTINGS)
                || permissions.hasOrganizationPermission(userInfo, PermissionConstants.ORGANIZATION_MANAGE_SETTINGS);
    }

    /** @param templates ce que l'on protège, pour le message : « export templates », « import templates » */
    public static void assertCanView(ProfilePermissionService permissions, UserInfo userInfo, String templates) {
        requireUser(userInfo);
        if (!permissions.canViewInstitutionData(userInfo.getUser(), userInfo.getInstitution())) {
            throw new ForbiddenOperationException("Cannot view the " + templates + " of this institution");
        }
    }

    public static void assertCanManage(ProfilePermissionService permissions, UserInfo userInfo, String templates) {
        requireUser(userInfo);
        if (!canManage(permissions, userInfo)) {
            throw new ForbiddenOperationException("Cannot manage the " + templates + " of this institution");
        }
    }

    private static void requireUser(UserInfo userInfo) {
        if (userInfo == null) {
            throw new ForbiddenOperationException("No user in the session");
        }
    }
}
