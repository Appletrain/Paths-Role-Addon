package org.agmas.pathsrole.mixin;

import com.cowboymod.WesternCowboyComponent;
import io.wifi.starrailexpress.cca.SREGameWorldComponent;
import net.minecraft.server.level.ServerPlayer;
import org.agmas.pathsrole.init.ModRoles;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.UUID;

@Mixin(WesternCowboyComponent.class)
public class WesternCowboyComponentMixin {

    @Inject(method = "tryStartDuelFor", at = @At("HEAD"), cancellable = true)
    private static void pathsrole$blockDuelAgainstReimu(
            ServerPlayer cowboy, UUID targetUuid, CallbackInfoReturnable<String> cir) {
        if (cowboy == null || cowboy.getServer() == null || targetUuid == null || ModRoles.REIMU == null) {
            return;
        }
        ServerPlayer target = cowboy.getServer().getPlayerList().getPlayer(targetUuid);
        if (target == null) {
            return;
        }
        SREGameWorldComponent game = SREGameWorldComponent.KEY.get(target.level());
        if (game != null && game.isRunning() && game.isRole(target, ModRoles.REIMU)) {
            cir.setReturnValue("error.target");
        }
    }
}
