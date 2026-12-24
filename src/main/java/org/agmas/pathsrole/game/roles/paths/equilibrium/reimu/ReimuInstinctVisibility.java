package org.agmas.pathsrole.game.roles.paths.equilibrium.reimu;

import io.wifi.starrailexpress.api.RoleVisibilityService;
import io.wifi.starrailexpress.api.RoleVisibilityService.InstinctOverride;
import io.wifi.starrailexpress.api.SRERole;
import io.wifi.starrailexpress.cca.SREGameWorldComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/**
 * Server-authoritative anonymous instinct visibility and color rules for Reimu under SRE Role View v2.
 *
 * <p>Reimu is a pure neutral role, so Role View v2 intentionally omits her role ID from surviving
 * non-spectator clients. Computing her pink-purple ({@code 0xFF00FF}) killer-instinct highlight and
 * non-killer/non-neutral hiding server-side preserves her visual contract without disclosing her role ID.
 */
public final class ReimuInstinctVisibility {
    public static final ResourceLocation REIMU_ID = ResourceLocation.fromNamespaceAndPath("pathsrole", "reimu");
    public static final int REIMU_INSTINCT_COLOR = 0xFF00FF;
    public static final int PROVIDER_PRIORITY = 10;
    private static boolean registered;

    private ReimuInstinctVisibility() {}

    public static void register() {
        if (registered) {
            return;
        }
        registered = true;
        RoleVisibilityService.registerInstinctProvider(PROVIDER_PRIORITY, ReimuInstinctVisibility::evaluate);
    }

    static InstinctOverride evaluate(
            ServerLevel level,
            ServerPlayer viewer,
            SRERole viewerRole,
            ServerPlayer target,
            SRERole targetRole) {
        if (viewer == null || target == null || viewer.getUUID().equals(target.getUUID())) {
            return InstinctOverride.pass();
        }
        if (viewerRole == null || targetRole == null || !isReimu(targetRole)) {
            return InstinctOverride.pass();
        }
        boolean convertedToKiller = false;
        if (!viewerRole.isKillerTeam() && level != null) {
            SREGameWorldComponent game = SREGameWorldComponent.KEY.getNullable(level);
            convertedToKiller = game != null && game.isKillerTeam(viewer);
        }
        return evaluateForRole(viewerRole, convertedToKiller, targetRole);
    }

    /**
     * Pure decision helper for unit tests and server evaluation.
     *
     * @param viewerRole        viewer's assigned role
     * @param convertedToKiller whether a non-killer-role viewer has been converted to the killer team
     * @param targetRole        target's assigned role
     */
    public static InstinctOverride evaluateForRole(
            SRERole viewerRole,
            boolean convertedToKiller,
            SRERole targetRole) {
        if (viewerRole == null || targetRole == null || !isReimu(targetRole)) {
            return InstinctOverride.pass();
        }
        boolean killerTeamViewer = convertedToKiller || viewerRole.isKillerTeam();
        boolean canPerceiveReimu = killerTeamViewer
                || viewerRole.isNeutralForKiller()
                || viewerRole.isNeutrals();
        if (!canPerceiveReimu) {
            return InstinctOverride.hide();
        }
        if (convertedToKiller || (viewerRole.isKillerTeam() && viewerRole.canUseInstinct())) {
            return InstinctOverride.color(REIMU_INSTINCT_COLOR);
        }
        return InstinctOverride.pass();
    }

    private static boolean isReimu(SRERole role) {
        return role != null && REIMU_ID.equals(role.identifier());
    }
}
