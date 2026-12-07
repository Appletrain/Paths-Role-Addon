package org.agmas.pathsrole.client.renderer;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import org.agmas.pathsrole.content.entity.SheerHeartEntity;
import software.bernie.geckolib.cache.object.BakedGeoModel;
import software.bernie.geckolib.renderer.GeoEntityRenderer;

/**
 * 枯萎穿心的渲染器（GeckoLib）。
 *
 * <p>视觉尺寸沿用旧模型：旧模型宽 12 像素、渲染缩放 0.5（约 0.375 格），
 * 新模型宽 29.76 像素，因此缩放取 0.5 × 12 / 29.76 ≈ 0.20。
 */
public class SheerHeartEntityRenderer extends GeoEntityRenderer<SheerHeartEntity> {

    /** 视觉缩放；想改大小只改这里 */
    private static final float MODEL_SCALE = 0.20F;

    /** 模型底部略低于脚底，抬起来一点 */
    private static final float Y_OFFSET = 0.045F;

    public SheerHeartEntityRenderer(EntityRendererProvider.Context context) {
        super(context, new SheerHeartEntityModel());
        this.withScale(MODEL_SCALE);
        this.shadowRadius = 0.0F;
    }

    @Override
    public void preRender(PoseStack poseStack, SheerHeartEntity animatable, BakedGeoModel model,
                          MultiBufferSource bufferSource, VertexConsumer buffer, boolean isReRender,
                          float partialTick, int packedLight, int packedOverlay, int colour) {
        poseStack.translate(0.0F, Y_OFFSET, 0.0F);
        super.preRender(poseStack, animatable, model, bufferSource, buffer, isReRender,
                partialTick, packedLight, packedOverlay, colour);
    }
}
