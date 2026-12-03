package org.agmas.pathsrole.game.roles.paths.equilibrium.reimu;

import io.wifi.starrailexpress.cca.SREArmorPlayerComponent;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import org.agmas.noellesroles.init.ModEffects;
import org.agmas.pathsrole.init.ModItems;

public class PeepingEyeEvents {
    private static final int VISION_DURATION = 20;
    private static final int SCAN_INTERVAL = 10;

    public static void init() {
        ServerTickEvents.END_SERVER_TICK.register(PeepingEyeEvents::onServerTick);
    }

    private static void onServerTick(MinecraftServer server) {
        if (server.getTickCount() % SCAN_INTERVAL != 0) {
            return;
        }

        var players = server.getPlayerList().getPlayers();
        boolean anyHolder = false;

        // First pass: holders get the outline so they are eligible to see it.
        for (ServerPlayer player : players) {
            if (!isHoldingEye(player)) continue;
            anyHolder = true;
            if (!player.hasEffect(ModEffects.BACKWORLD_OUTLINE)) {
                player.addEffect(new MobEffectInstance(
                        ModEffects.BACKWORLD_OUTLINE, VISION_DURATION, 0, false, false, false
                ));
            }
        }
        if (!anyHolder) return;

        // Second pass: only shielded players need the outline, and only once per scan.
        for (ServerPlayer other : players) {
            if (isHoldingEye(other)) continue;
            SREArmorPlayerComponent armor = SREArmorPlayerComponent.KEY.get(other);
            if (armor != null && armor.getArmor() > 0 && !other.hasEffect(ModEffects.BACKWORLD_OUTLINE)) {
                other.addEffect(new MobEffectInstance(
                        ModEffects.BACKWORLD_OUTLINE, VISION_DURATION, 0, false, false, false
                ));
            }
        }
    }

    private static boolean isHoldingEye(ServerPlayer player) {
        return player.getMainHandItem().is(ModItems.PEEPING_EYE);
    }
}
