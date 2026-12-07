package org.agmas.pathsrole.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.wifi.starrailexpress.cca.SREGameWorldComponent;
import io.wifi.starrailexpress.game.GameUtils;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import org.agmas.noellesroles.game.roles.neutral.pelican.PelicanPlayerComponent;
import org.agmas.pathsrole.init.ModRoles;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = PelicanPlayerComponent.class)
public abstract class PelicanPlayerComponentMixin {

    @Shadow
    public abstract Player getPlayer();

    @Inject(method = "tryEat", at = @At("HEAD"), cancellable = true)
    private void checkReimuTarget(ServerPlayer target, CallbackInfoReturnable<Boolean> cir) {
        if (ModRoles.REIMU == null || target == null) {
            return;
        }
        SREGameWorldComponent gameWorld = SREGameWorldComponent.KEY.get(target.level());
        if (gameWorld == null) {
            return;
        }
        if (gameWorld.isRole(target, ModRoles.REIMU)) {
            if (getPlayer() instanceof ServerPlayer sp) {
                sp.displayClientMessage(
                        Component.translatable("message.pathsrole.reimu.cannot_devour")
                                .withStyle(ChatFormatting.RED),
                        true);
            }
            cir.setReturnValue(false);
        }
    }

    /**
     * 在 {@code PelicanPlayerComponent#serverTick()} 计算 {@code newRequired} 时直接扣除存活博丽灵梦人数，
     * 避免原实现在 {@code checkWinCondition} 一次性修改 {@code requiredEaten} 后被下一 tick 立即覆写回原值。
     */
    @WrapOperation(
            method = "serverTick",
            at = @At(value = "INVOKE", target = "Ljava/lang/Math;max(II)I", ordinal = 0))
    private int pathsrole$subtractReimuFromRequiredEaten(int minVal, int computed, Operation<Integer> original) {
        int base = original.call(minVal, computed);
        if (ModRoles.REIMU == null) {
            return base;
        }
        Player player = getPlayer();
        if (player == null || !(player.level() instanceof ServerLevel level)) {
            return base;
        }
        SREGameWorldComponent game = SREGameWorldComponent.KEY.get(level);
        if (game == null || !game.isRunning()) {
            return base;
        }
        int reimuCount = 0;
        for (ServerPlayer p : level.players()) {
            if (GameUtils.isPlayerAliveAndSurvival(p) && game.isRole(p, ModRoles.REIMU)) {
                reimuCount++;
            }
        }
        if (reimuCount <= 0) {
            return base;
        }
        return Math.max(1, base - reimuCount);
    }
}