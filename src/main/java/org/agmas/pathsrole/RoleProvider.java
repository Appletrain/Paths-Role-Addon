package org.agmas.pathsrole;

import com.habitrain.core.api.role.v2.RoleExtensionEntrypoint;
import com.habitrain.core.api.role.v2.RoleExtensionRegistrar;
import com.habitrain.core.api.role.v2.definition.RoleDefinition;
import org.agmas.pathsrole.init.ModRoles;

public final class RoleProvider implements RoleExtensionEntrypoint {
    @Override public boolean requiresClient() { return true; }

    @Override
    public void register(RoleExtensionRegistrar registrar) {
        registrar.add(RoleDefinition.fromRole(ModRoles.REIMU));
        registrar.add(RoleDefinition.fromRole(ModRoles.BOUNTY_HUNTER));
        registrar.add(RoleDefinition.fromRole(ModRoles.SHION));
        registrar.add(RoleDefinition.fromRole(ModRoles.KIRA));
        registrar.add(RoleDefinition.fromRole(ModRoles.JOSUKE));
        registrar.add(RoleDefinition.fromRole(ModRoles.PIG));
    }
}
