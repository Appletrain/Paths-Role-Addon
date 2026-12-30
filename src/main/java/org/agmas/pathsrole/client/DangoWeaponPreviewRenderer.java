package org.agmas.pathsrole.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import com.mojang.math.Axis;
import org.agmas.pathsrole.game.roles.paths.abundance.dango.DangoPlayerComponent;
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
 * 团子按下「变成刀 / 变成盾 / 变成开锁器」技能进入 READY（10 秒待拿起窗口）时，直接在团子位置播放
 * GeckoLib 刀 / 盾 / 开锁器模型的皮肤粒子重组（materialize）动画 + 皮肤粒子爆发；
 * 不再等到主人把物品拿在手上才开始播粒子重组。
 */
public final class DangoWeaponPreviewRenderer {

    private static final RawAnimation IDLE = RawAnimation.begin().thenLoop("idle");
    private static final RawAnimation MATERIALIZE = RawAnimation.begin().thenPlay("materialize");
    private static final Map<UUID, Preview> PREVIEWS = new ConcurrentHashMap<>();
    private static GeoObjectRenderer<Preview> renderer;

    private DangoWeaponPreviewRenderer() {
    }

    /** 团子刚进入 READY（或 READY 中切换刀/盾形态）时调用：重置并重新播放 materialize 粒子重组动画。 */
    public static void trigger(AbstractClientPlayer player, int form) {
        Preview preview = PREVIEWS.computeIfAbsent(player.getUUID(), Preview::new);
        boolean formChanged = preview.form != form;
        preview.form = form;
        if (formChanged || !preview.started) {
            preview.started = true;
            preview.pendingTrigger = true;
        } else {
            preview.pendingTrigger = true;
        }
    }

    /** 在 DangoRenderer.render 的 READY 分支调用：在团子所在位置渲染刀/盾皮肤粒子重组动画。 */
    public static void render(AbstractClientPlayer player, int form, PoseStack poseStack,
                              MultiBufferSource buffers, int light, float tickDelta) {
        Preview preview = PREVIEWS.computeIfAbsent(player.getUUID(), Preview::new);
        if (preview.form != form) {
            preview.form = form;
            preview.pendingTrigger = true;
        }
        if (renderer == null) {
            renderer = new GeoObjectRenderer<>(new PreviewModel());
            renderer.withScale(0.65F);
        }
        if (preview.pendingTrigger) {
            preview.pendingTrigger = false;
            preview.getAnimatableInstanceCache().getManagerForId(preview.hashCode())
                    .tryTriggerAnimation("main", "materialize");
        }

        ResourceLocation texture = DangoItemGeoRenderer.skinFor(player.getUUID());
        RenderType renderType = RenderType.entityTranslucent(texture);
        VertexConsumer consumer = buffers.getBuffer(renderType);

        float bodyYaw = Mth.rotLerp(tickDelta, player.yBodyRotO, player.yBodyRot);
        poseStack.pushPose();
        // 团子中心高度（团子 0.5 格正方体，中心约 0.25 格）+ 略微悬浮
        poseStack.translate(0.0D, 0.32D, 0.0D);
        poseStack.mulPose(Axis.YP.rotationDegrees(180.0F - bodyYaw));
        // GeoObjectRenderer.preRender 会 translate(+0.5, +0.51, +0.5)，先抵消掉，保持模型居中在团子位置
        poseStack.translate(-0.5D, -0.5D, -0.5D);
        renderer.render(poseStack, preview, buffers, renderType, consumer, light, tickDelta);
        poseStack.popPose();
    }

    /** 每个团子玩家一份 GeckoLib 动画实例（geo/anim 与物品共用同一套刀/盾粒子重组资源）。 */
    private static final class Preview implements GeoAnimatable {
        final UUID playerId;
        final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);
        volatile int form = DangoPlayerComponent.FORM_KNIFE;
        volatile boolean pendingTrigger;
        volatile boolean started;

        Preview(UUID playerId) {
            this.playerId = playerId;
        }

        String modelName() {
            if (form == DangoPlayerComponent.FORM_SHIELD) return "dango_shield";
            if (form == DangoPlayerComponent.FORM_LOCKPICK) return "dango_lockpick";
            return "dango_knife";
        }

        @Override
        public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
            controllers.add(new AnimationController<Preview>(this, "main", 0,
                    state -> state.setAndContinue(IDLE))
                    .triggerableAnim("materialize", MATERIALIZE));
        }

        @Override
        public AnimatableInstanceCache getAnimatableInstanceCache() {
            return cache;
        }

        @Override
        public double getTick(Object object) {
            return Minecraft.getInstance().level != null ? Minecraft.getInstance().level.getGameTime() : 0;
        }
    }

    private static final class PreviewModel extends GeoModel<Preview> {
        @Override
        public ResourceLocation getModelResource(Preview animatable) {
            return ResourceLocation.fromNamespaceAndPath("pathsrole",
                    "geo/item/" + animatable.modelName() + ".geo.json");
        }

        @Override
        public ResourceLocation getTextureResource(Preview animatable) {
            return DangoItemGeoRenderer.skinFor(animatable.playerId);
        }

        @Override
        public ResourceLocation getAnimationResource(Preview animatable) {
            return ResourceLocation.fromNamespaceAndPath("pathsrole",
                    "animations/item/" + animatable.modelName() + ".animation.json");
        }
    }
}