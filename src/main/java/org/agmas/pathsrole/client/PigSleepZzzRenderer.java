package org.agmas.pathsrole.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import software.bernie.geckolib.animatable.GeoAnimatable;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.animation.AnimationController;
import software.bernie.geckolib.animation.RawAnimation;
import software.bernie.geckolib.model.GeoModel;
import software.bernie.geckolib.renderer.GeoObjectRenderer;
import software.bernie.geckolib.util.GeckoLibUtil;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 丰饶猪趴睡时头顶的「大号 ZZZ」：用本模组已依赖的 GeckoLib 渲染 3D 体素字形 + 循环飘浮动画。
 *
 * <p>原来用 {@code Font.drawInBatch} 画文字，在 {@code PlayerPoseRenderRegistry.BEFORE_PLAYER}
 * 这个实体渲染阶段（原版玩家渲染被 {@code ci.cancel()} 取消）实际上看不到。这里改为与
 * {@link DangoWeaponPreviewRenderer} 相同的、在本项目已被验证可用的 GeckoLib 路径：
 * {@link GeoObjectRenderer} + 自定义 {@link GeoModel} + {@code geo / animations / textures} 资源，
 * 用 {@code RenderType.entityTranslucent} 把顶点写进实体阶段的 {@link MultiBufferSource}（由 LevelRenderer 统一 flush）。
 *
 * <p>每个猪玩家一份 {@link Zzz} 动画实例，动画由 GeckoLib 的 {@code float} 循环动画驱动：
 * 三个 Z 由小到大斜向上排布、依次上浮、呼吸缩放并轻微摆动；整体再乘上睡姿过渡进度做出现/消失缩放。
 */
public final class PigSleepZzzRenderer {

    private static final ResourceLocation TEXTURE =
            ResourceLocation.fromNamespaceAndPath("pathsrole", "textures/entity/pig_sleep_zzz.png");
    /** GeoObjectRenderer 自身的模型缩放（见 withScale）；ZZZ 组整体约 1.4 格宽、1.5 格高，足够大。 */
    private static final float MODEL_SCALE = 0.85F;
    private static final RawAnimation FLOAT = RawAnimation.begin().thenLoop("float");
    private static final Map<UUID, Zzz> ANIMATABLES = new ConcurrentHashMap<>();
    private static GeoObjectRenderer<Zzz> renderer;
    private static boolean broken;

    private PigSleepZzzRenderer() {
    }

    /**
     * 在实体原点（未叠加猪身变换）的 PoseStack 上按镜头朝向 billboard 渲染 ZZZ。
     * 自身 pushPose/popPose 用 try/finally 保护，不污染外层渲染栈。
     */
    public static void render(UUID playerId, PoseStack poseStack, MultiBufferSource bufferSource,
                              int packedLight, float partialTick, float sleepProgress, float ageInTicks,
                              float height, float offsetX, float offsetZ) {
        if (broken) return;
        Minecraft client = Minecraft.getInstance();
        if (client == null || client.getEntityRenderDispatcher() == null || client.level == null) return;
        try {
            if (renderer == null) {
                renderer = new GeoObjectRenderer<>(new ZzzModel());
                renderer.withScale(MODEL_SCALE);
            }
            Zzz zzz = ANIMATABLES.computeIfAbsent(playerId, id -> new Zzz());
            float s = Mth.clamp(sleepProgress, 0.0F, 1.0F);
            float appear = 0.6F + 0.4F * s;
            float bob = Mth.sin(ageInTicks * 0.12F) * 0.06F;

            RenderType renderType = RenderType.entityTranslucent(TEXTURE);
            VertexConsumer consumer = bufferSource.getBuffer(renderType);

            poseStack.pushPose();
            try {
                poseStack.translate(offsetX, height * s + bob, offsetZ);
                poseStack.mulPose(client.getEntityRenderDispatcher().cameraOrientation());
                poseStack.scale(appear, appear, appear);
                // GeoObjectRenderer.preRender 会先 scale(withScale) 再 translate(0.5, 0.51, 0.5)；
                // 这里在同等缩放空间里抵消掉，保证 ZZZ 以实体原点为中心而不是偏移半格。
                poseStack.translate(-0.5F * MODEL_SCALE, -0.51F * MODEL_SCALE, -0.5F * MODEL_SCALE);
                renderer.render(poseStack, zzz, bufferSource, renderType, consumer, packedLight, partialTick);
            } finally {
                poseStack.popPose();
            }
        } catch (Throwable t) {
            // 运行中替换 jar / 资源缺失时不拖垮整个实体渲染流水线，只停用 ZZZ 并告警一次。
            broken = true;
            org.agmas.pathsrole.PathsRoleMod.LOGGER.warn("[pathsrole] failed to render pig sleep ZZZ via GeckoLib", t);
        }
    }

    /** 清理已不存在的玩家的动画实例（断线/换服时由客户端入口调用亦可，不调用也只占少量内存）。 */
    public static void clear() {
        ANIMATABLES.clear();
    }

    /** 每个猪玩家一份 GeckoLib 动画实例，保证各自的循环动画相位与 startTime 独立。 */
    private static final class Zzz implements GeoAnimatable {
        private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);

        @Override
        public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
            controllers.add(new AnimationController<Zzz>(this, "float", 0,
                    state -> state.setAndContinue(FLOAT)));
        }

        @Override
        public AnimatableInstanceCache getAnimatableInstanceCache() {
            return cache;
        }

        @Override
        public double getTick(Object object) {
            Minecraft client = Minecraft.getInstance();
            return client != null && client.level != null ? client.level.getGameTime() : 0;
        }
    }

    private static final class ZzzModel extends GeoModel<Zzz> {
        @Override
        public ResourceLocation getModelResource(Zzz animatable) {
            return ResourceLocation.fromNamespaceAndPath("pathsrole", "geo/entity/pig_sleep_zzz.geo.json");
        }

        @Override
        public ResourceLocation getTextureResource(Zzz animatable) {
            return TEXTURE;
        }

        @Override
        public ResourceLocation getAnimationResource(Zzz animatable) {
            return ResourceLocation.fromNamespaceAndPath("pathsrole", "animations/entity/pig_sleep_zzz.animation.json");
        }
    }
}
