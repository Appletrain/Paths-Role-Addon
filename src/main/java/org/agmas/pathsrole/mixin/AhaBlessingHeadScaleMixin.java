package org.agmas.pathsrole.mixin;

import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import org.agmas.pathsrole.modifier.aha_blessing.AhaBlessingHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 阿哈赐福的「大头」效果。
 * <p>原来的实现注入 {@code HumanoidModel.renderToBuffer}，但 1.21.1 里 {@code HumanoidModel}
 * 并没有这个方法（它继承自 {@code AgeableListModel}），所以 100% 静默失效。
 * <p>改成在 {@code setupAnim} 末尾直接缩放头部骨骼：玩家整体被 SHRINK 修饰符缩小，
 * 这里把 head（含 hat 子骨骼）反向放大，视觉效果就是「大头」。条件不满足时重置为 1，
 * 不会把缩放残留给别的实体（原来的 {@code pathsrole$storedEntity} 引用泄漏也一并去掉）。
 */
@Mixin(HumanoidModel.class)
public abstract class AhaBlessingHeadScaleMixin<T extends LivingEntity> {

    @Shadow
    protected abstract Iterable<ModelPart> headParts();

    @Inject(method = "setupAnim(Lnet/minecraft/world/entity/LivingEntity;FFFFF)V", at = @At("TAIL"))
    private void pathsrole$adjustHeadScale(T entity, float limbSwing, float limbSwingAmount, float ageInTicks,
                                           float netHeadYaw, float headPitch, CallbackInfo ci) {
        float scale = 1.0f;
        if (entity instanceof Player player) {
            var scaleAttr = player.getAttribute(Attributes.SCALE);
            if (scaleAttr != null && scaleAttr.hasModifier(AhaBlessingHandler.SHRINK_MODIFIER_ID)) {
                scale = 1.0f / AhaBlessingHandler.SHRINK_SCALE;
            }
        }
        for (ModelPart part : this.headParts()) {
            part.xScale = scale;
            part.yScale = scale;
            part.zScale = scale;
        }
    }
}
