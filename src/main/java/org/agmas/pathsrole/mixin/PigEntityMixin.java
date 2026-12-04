package org.agmas.pathsrole.mixin;

import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import org.agmas.pathsrole.cca.PathsroleComponents;
import org.agmas.pathsrole.game.roles.paths.abundance.pig.PigPlayerComponent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 猪形态碰撞箱。
 * <p>{@code LivingEntity.getDimensions(Pose)} 是 {@code public final} 且直接返回
 * {@code getDefaultDimensions(Pose)}，所以原来注入 {@code Entity.getDimensions} 永远不可达；
 * 这里改注入 {@code LivingEntity.getDefaultDimensions(Pose)}（protected，可注入）。
 * <p>同时把眼高统一在这里（0.4F，与猪的身高一致），原来那个单独的 {@code PigPlayerEyeHeightMixin}
 * 因为漏了描述符绑到了 {@code getEyeHeight(Pose)} 上，而且和 0.4F 自相矛盾，已删除。
 */
@Mixin(LivingEntity.class)
public abstract class PigEntityMixin {

    private static final EntityDimensions PIG_DIMENSIONS = EntityDimensions.scalable(0.9F, 0.9F)
            .withEyeHeight(0.4F);

    @Inject(method = "getDefaultDimensions", at = @At("HEAD"), cancellable = true)
    private void pathsrole$pigDimensions(Pose pose, CallbackInfoReturnable<EntityDimensions> cir) {
        if (!((Object) this instanceof Player player)) {
            return;
        }
        if (player.getPose() == Pose.SWIMMING) {
            return;
        }
        PigPlayerComponent comp = PathsroleComponents.PIG_PLAYER_KEY.getNullable(player);
        if (comp != null && comp.isInPigForm()) {
            cir.setReturnValue(PIG_DIMENSIONS);
        }
    }
}
