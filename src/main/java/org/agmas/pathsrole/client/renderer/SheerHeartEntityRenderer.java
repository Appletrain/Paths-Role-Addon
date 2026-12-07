package org.agmas.pathsrole.client.renderer;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import org.agmas.pathsrole.client.model.SheerHeartModelConfig;
import org.agmas.pathsrole.content.entity.SheerHeartEntity;
import software.bernie.geckolib.cache.object.BakedGeoModel;
import software.bernie.geckolib.cache.object.GeoBone;
import software.bernie.geckolib.renderer.GeoEntityRenderer;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * 枯萎穿心的渲染器（GeckoLib）。
 *
 * <p>所有可调参数都来自 {@code config/pathsrole/sheer_heart_model.json}：
 * 整体缩放/位移/旋转、一次性隐藏网格近似块、以及每个骨骼单独的隐藏/位移/旋转/缩放。
 * 改文件后游戏内约 1 秒自动生效，按 F6 可立即重载。
 */
public class SheerHeartEntityRenderer extends GeoEntityRenderer<SheerHeartEntity> {

    /** 每个烘焙模型第一次渲染时的骨骼原始变换，避免每帧叠加 */
    private static final Map<BakedGeoModel, Map<String, float[]>> BASE_TRANSFORMS = new WeakHashMap<>();

    public SheerHeartEntityRenderer(EntityRendererProvider.Context context) {
        super(context, new SheerHeartEntityModel());
        this.shadowRadius = 0.0F;
    }

    @Override
    public void scaleModelForRender(float widthScale, float heightScale, PoseStack poseStack,
                                    SheerHeartEntity animatable, BakedGeoModel model,
                                    boolean isReRender, float partialTick, int packedLight, int packedOverlay) {
        SheerHeartModelConfig cfg = SheerHeartModelConfig.get();
        if (cfg.enabled) {
            float scale = (float) cfg.scale;
            poseStack.scale(scale, scale, scale);
        }
        super.scaleModelForRender(widthScale, heightScale, poseStack, animatable, model,
                isReRender, partialTick, packedLight, packedOverlay);
    }

    @Override
    public void preRender(PoseStack poseStack, SheerHeartEntity animatable, BakedGeoModel model,
                          MultiBufferSource bufferSource, VertexConsumer buffer, boolean isReRender,
                          float partialTick, int packedLight, int packedOverlay, int colour) {
        SheerHeartModelConfig cfg = SheerHeartModelConfig.get();
        if (cfg.enabled) {
            poseStack.translate(cfg.offset[0], cfg.offset[1], cfg.offset[2]);
            poseStack.mulPose(Axis.YP.rotationDegrees((float) cfg.rotation[1]));
            poseStack.mulPose(Axis.XP.rotationDegrees((float) cfg.rotation[0]));
            poseStack.mulPose(Axis.ZP.rotationDegrees((float) cfg.rotation[2]));
            applyBones(model, cfg);
        }
        super.preRender(poseStack, animatable, model, bufferSource, buffer, isReRender,
                partialTick, packedLight, packedOverlay, colour);
    }

    /** 按配置逐骨骼设置隐藏/位移/旋转/缩放（每次都按“原始值 + 偏移”写，避免累积） */
    private static void applyBones(BakedGeoModel model, SheerHeartModelConfig cfg) {
        cfg.ensureBones(model);
        Map<String, float[]> base = BASE_TRANSFORMS.computeIfAbsent(model, SheerHeartEntityRenderer::captureBase);
        Deque<GeoBone> stack = new ArrayDeque<>(model.topLevelBones());
        while (!stack.isEmpty()) {
            GeoBone bone = stack.pop();
            stack.addAll(bone.getChildBones());
            String name = bone.getName();
            SheerHeartModelConfig.BoneTuning tuning = cfg.bone(name);
            if (tuning == null) {
                continue;
            }
            boolean hidden = tuning.hidden
                    || (cfg.hideAllApproximatedMeshes && name.startsWith("approx_"));
            bone.setHidden(hidden);

            float[] b = base.get(name);
            if (b == null) {
                continue;
            }
            bone.setPosX(b[0] + (float) tuning.offset[0]);
            bone.setPosY(b[1] + (float) tuning.offset[1]);
            bone.setPosZ(b[2] + (float) tuning.offset[2]);
            bone.setRotX(b[3] + (float) tuning.rotation[0]);
            bone.setRotY(b[4] + (float) tuning.rotation[1]);
            bone.setRotZ(b[5] + (float) tuning.rotation[2]);
            bone.setScaleX(b[6] * (float) tuning.scale[0]);
            bone.setScaleY(b[7] * (float) tuning.scale[1]);
            bone.setScaleZ(b[8] * (float) tuning.scale[2]);
        }
    }

    private static Map<String, float[]> captureBase(BakedGeoModel model) {
        Map<String, float[]> map = new HashMap<>();
        Deque<GeoBone> stack = new ArrayDeque<>(model.topLevelBones());
        while (!stack.isEmpty()) {
            GeoBone bone = stack.pop();
            stack.addAll(bone.getChildBones());
            map.put(bone.getName(), new float[]{
                    bone.getPosX(), bone.getPosY(), bone.getPosZ(),
                    bone.getRotX(), bone.getRotY(), bone.getRotZ(),
                    bone.getScaleX(), bone.getScaleY(), bone.getScaleZ()
            });
        }
        return map;
    }
}
