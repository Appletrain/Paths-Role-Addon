package org.agmas.pathsrole.mixin;

import com.cowboymod.network.CowboyDuelPacket;
import io.wifi.starrailexpress.cca.SREGameWorldComponent;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import org.agmas.pathsrole.init.ModRoles;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.UUID;

@Mixin(CowboyDuelPacket.class)
public class CowboyDuelPacketMixin {

    @Inject(method = "handle", at = @At("HEAD"), cancellable = true)
    private static void checkReimuImmunity(ServerPlayer player, UUID targetUuid, CallbackInfo ci) {
        if (player == null || player.getServer() == null || targetUuid == null) {
            return;
        }
        ServerPlayer tsp = player.getServer().getPlayerList().getPlayer(targetUuid);
        if (tsp == null) {
            return;
        }

        SREGameWorldComponent game = SREGameWorldComponent.KEY.get(tsp.level());
        if (game == null || !game.isRunning()) {
            return;
        }

        if (ModRoles.REIMU != null && game.isRole(tsp, ModRoles.REIMU)) {
            player.displayClientMessage(
                    Component.translatable("message.pathsrole.reimu.cannot_duel")
                            .withStyle(ChatFormatting.RED),
                    true);
            ci.cancel();
        }
    }
}