package org.agmas.pathsrole.client;

import io.wifi.starrailexpress.api.role.RoleClient;
import java.awt.Color;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.minecraft.world.entity.player.Player;
import net.minecraft.core.BlockPos;
import net.minecraft.client.Minecraft;
import org.agmas.noellesroles.client.TaskBlockOverlayRenderer;
import org.agmas.pathsrole.content.block.DonationBoxDataManager;
import org.agmas.pathsrole.init.ModRoles;

@Environment(value=EnvType.CLIENT)
public final class DonationBoxRenderer {
    private static final Color REIMU_COLOR = new Color(255, 50, 50);

    public static void render(WorldRenderContext context) {
        var client = Minecraft.getInstance();
        if (client.player == null || client.level == null) {
            return;
        }
        if (RoleClient.game() == null || !RoleClient.game().isRunning()) {
            return;
        }
        if (!RoleClient.game().isRole((Player)client.player, ModRoles.REIMU)) {
            return;
        }
        if (!RoleClient.isInstinctEnabled()) {
            return;
        }
        var boxes = DonationBoxDataManager.getClientOwnedBoxes();
        if (boxes != null) {
            for (BlockPos pos : boxes) {
                TaskBlockOverlayRenderer.renderBlockOverlay(context, pos, REIMU_COLOR, 1.0f, true, 0.0f);
            }
        }
    }
}