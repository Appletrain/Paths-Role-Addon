package org.agmas.pathsrole.mixin;

import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import org.agmas.pathsrole.cca.PathsroleComponents;
import org.agmas.pathsrole.game.roles.paths.abundance.pig.PigPlayerComponent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 猪形态眼高（视角位置）。
 * <p>{@code Player.getDefaultDimensions(Pose)} 覆写了 {@code LivingEntity.getDefaultDimensions(Pose)}
 * 且不会调用 {@code super}，原来注入 {@code LivingEntity} 对玩家完全不生效，导致猪的视角一直停留在人类眼高。
 * <p>这里改为注入 {@link Player#getDefaultDimensions(Pose)}，并将眼高设为原版猪的眼高
 * （{@code EntityType.PIG.getDimensions().eyeHeight() == 0.765F}，与原版猪头部位置一致）；
 * 同时保留玩家原本的碰撞宽度，避免 0.9F 宽度卡在列车开启后净宽 0.875 格的舱门中。
 */
@Mixin(Player.class)
public abstract class PigEntityMixin {

    @Inject(method = "getDefaultDimensions", at = @At("RETURN"), cancellable = true)
    private void pathsrole$pigDimensions(Pose pose, CallbackInfoReturnable<EntityDimensions> cir) {
        if (pose == Pose.SWIMMING || pose == Pose.SLEEPING) {
            return;
        }
        Player player = (Player) (Object) this;
        if (player.isSpectator()) {
            return;
        }
        PigPlayerComponent comp = PathsroleComponents.PIG_PLAYER_KEY.getNullable(player);
        if (comp == null || !comp.isInPigForm()) {
            return;
        }
        EntityDimensions base = cir.getReturnValue();
        if (base == null) {
            return;
        }
        float pigEyeHeight = EntityType.PIG.getDimensions().eyeHeight();
        float eyeHeight = Math.min(base.eyeHeight(), pigEyeHeight);
        if (eyeHeight != base.eyeHeight()) {
            cir.setReturnValue(base.withEyeHeight(eyeHeight));
        }
    }
}
