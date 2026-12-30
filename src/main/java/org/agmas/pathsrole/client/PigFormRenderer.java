package org.agmas.pathsrole.client;

import com.mojang.authlib.GameProfile;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.PigModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import com.mojang.math.Axis;
import org.agmas.pathsrole.cca.PathsroleComponents;
import org.agmas.pathsrole.game.roles.paths.abundance.pig.PigFormOffsets;
import org.agmas.pathsrole.game.roles.paths.abundance.pig.PigPlayerComponent;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

final class PigFormRenderer {

    private static final ResourceLocation PIG_TEXTURE =
            ResourceLocation.withDefaultNamespace("textures/entity/pig/pig.png");

    // 睡觉姿态参数（单位：模型像素，1 px = 1/16 格；四足猪腿长 6px，腿底 y=24、肚皮底 y=18）
    /** 四腿折叠角：≈100°，腿向腹部下方收拢并略微上收，避免脚穿地。 */
    private static final float SLEEP_LEG_FOLD_RAD = 1.75F;
    /** 整体下沉 5px（约 0.29 格），使肚皮贴近地面、腿收进肚下。 */
    private static final float SLEEP_DROP_PX = 5.0F;
    /** 玩家头趴下时低头的目标俯仰角。 */
    private static final float SLEEP_HEAD_PITCH_RAD = 0.35F;
    /** 站姿 <-> 睡姿过渡时长（秒）。 */
    private static final float SLEEP_TRANSITION_SECONDS = 0.35F;
    private static final Map<UUID, SleepPoseState> SLEEP_POSE_STATES = new HashMap<>();

    private record SleepPoseState(float progress, long updatedAtNanos) {
    }

    private static PigModel pigModel;

    private static PigModel getPigModel() {
        if (pigModel == null) {
            LayerDefinition layer = PigModel.createBodyLayer(CubeDeformation.NONE);
            pigModel = new PigModel(layer.bakeRoot());
        }
        return pigModel;
    }

    /**
     * 站姿与睡姿之间的平滑过渡进度（0=站立，1=趴睡）。
     * 只驱动客户端渲染动画，不参与任何服务端判定。
     */
    private static float updateSleepProgress(UUID id, boolean sleeping) {
        long now = System.nanoTime();
        SleepPoseState state = SLEEP_POSE_STATES.get(id);
        float current = state != null ? state.progress() : 0.0F;
        long last = state != null ? state.updatedAtNanos() : now;
        float deltaSeconds = (float) Math.min(0.1D, Math.max(0.0D, (now - last) / 1.0e9D));
        float target = sleeping ? 1.0F : 0.0F;
        float maxStep = deltaSeconds / SLEEP_TRANSITION_SECONDS;
        float next = current + Mth.clamp(target - current, -maxStep, maxStep);
        if (next <= 0.001F && !sleeping) {
            SLEEP_POSE_STATES.remove(id);
            return 0.0F;
        }
        if (SLEEP_POSE_STATES.size() > 128) {
            SLEEP_POSE_STATES.clear();
        }
        SLEEP_POSE_STATES.put(id, new SleepPoseState(next, now));
        return next;
    }

    static boolean render(AbstractClientPlayer player, float g, PoseStack poseStack,
                          MultiBufferSource bufferSource, int packedLight) {
        var comp = PathsroleComponents.PIG_PLAYER_KEY.peek(player);
        if (comp == null || !comp.isInPigForm() || player.isSpectator()) return false;
        var client = Minecraft.getInstance();
        if (player == client.player && client.options.getCameraType().isFirstPerson()) return true;
        if (!(client.getEntityRenderDispatcher().getRenderer(player) instanceof PlayerRenderer renderer)) return false;
        renderAsPig(renderer, player, g, poseStack, bufferSource, packedLight);
        return true;
    }

    private static void renderAsPig(PlayerRenderer renderer, AbstractClientPlayer player, float g,
                                    PoseStack poseStack, MultiBufferSource bufferSource, int packedLight) {
        PlayerModel<AbstractClientPlayer> playerModel = renderer.getModel();

        float limbSwing = player.walkAnimation.position(g);
        float limbSwingAmount = player.walkAnimation.speed(g);
        float ageInTicks = player.tickCount + g;
        float netHeadYaw = Mth.rotLerp(g, player.yHeadRotO, player.yHeadRot);
        float headPitch = Mth.lerp(g, player.xRotO, player.getXRot());

        playerModel.attackTime = player.getAttackAnim(g);
        playerModel.riding = player.isPassenger();
        playerModel.young = player.isBaby();
        playerModel.setupAnim(player, limbSwing, limbSwingAmount, ageInTicks, netHeadYaw, headPitch);

        PigModel pm = getPigModel();
        pm.riding = player.isPassenger();
        pm.young = player.isBaby();
        pm.setupAnim(null, limbSwing, limbSwingAmount, ageInTicks, 0, 0);

        PigPlayerComponent comp = PathsroleComponents.PIG_PLAYER_KEY.peek(player);
        // 只有落地进入正式睡眠才播放趴睡姿态；空中正在下落时保持站姿，落地后才趴下
        boolean sleeping = comp != null && comp.isInPigForm() && comp.isSleepLanded();
        float sleepProgress = updateSleepProgress(player.getUUID(), sleeping);

        // setupAnim 每次都会重写腿/头旋转；基准值在每个渲染帧开始时保存，睡觉姿态只在当帧叠加并在 finally 还原
        float origPigHeadY = pm.head.y;
        float origRightFrontLegXRot = pm.rightFrontLeg.xRot;
        float origLeftFrontLegXRot = pm.leftFrontLeg.xRot;
        float origRightHindLegXRot = pm.rightHindLeg.xRot;
        float origLeftHindLegXRot = pm.leftHindLeg.xRot;
        boolean pigPoseModified = sleepProgress > 0.001F;
        if (pigPoseModified) {
            float s = sleepProgress;
            // 四腿绕各自 pivot（y=18）折叠：前腿向 +Z（腹下后方）收、后腿向 -Z（腹下前方）收
            pm.rightFrontLeg.xRot = Mth.lerp(s, pm.rightFrontLeg.xRot, SLEEP_LEG_FOLD_RAD);
            pm.leftFrontLeg.xRot = Mth.lerp(s, pm.leftFrontLeg.xRot, SLEEP_LEG_FOLD_RAD);
            pm.rightHindLeg.xRot = Mth.lerp(s, pm.rightHindLeg.xRot, -SLEEP_LEG_FOLD_RAD);
            pm.leftHindLeg.xRot = Mth.lerp(s, pm.leftHindLeg.xRot, -SLEEP_LEG_FOLD_RAD);
            // 模型坐标 +Y 向下：玩家头定位直接读取 pigHead.y，因此会随猪身一起下沉
            pm.head.y = origPigHeadY + SLEEP_DROP_PX * s;
        }

        poseStack.pushPose();

        ModelPart pigHead = null;
        ModelPart playerHead = null;
        ModelPart playerHat = null;
        float origX = 0f;
        float origY = 0f;
        float origZ = 0f;
        float origYRot = 0f;
        float origXRot = 0f;
        float origHatX = 0f;
        float origHatY = 0f;
        float origHatZ = 0f;
        float origHatYRot = 0f;
        float origHatXRot = 0f;
        boolean headSaved = false;
        boolean hatSaved = false;

        // pushPose 与共享骨骼的改写必须无条件还原，否则会污染后续渲染（甚至会抛 Pose stack not empty）
        try {
            float bodyScale = 0.9375F;
            poseStack.scale(bodyScale, bodyScale, bodyScale);
            poseStack.mulPose(Axis.XP.rotationDegrees(180));
            poseStack.translate(0, -1.4, 0);

            float bodyYaw = Mth.rotLerp(g, player.yBodyRotO, player.yBodyRot);
            poseStack.mulPose(Axis.YP.rotationDegrees(bodyYaw));

            poseStack.translate(
                    PigFormOffsets.invertBodyX ? -PigFormOffsets.bodyX : PigFormOffsets.bodyX,
                    PigFormOffsets.invertBodyY ? -PigFormOffsets.bodyY : PigFormOffsets.bodyY,
                    PigFormOffsets.invertBodyZ ? -PigFormOffsets.bodyZ : PigFormOffsets.bodyZ
            );

            pigHead = pm.head;
            pigHead.visible = false;

            poseStack.pushPose();
            try {
                float sleepDropPx = pigPoseModified ? SLEEP_DROP_PX * sleepProgress : 0.0F;
                // 趴睡时轻微呼吸起伏（模型像素）
                float breathPx = pigPoseModified
                        ? Mth.sin(ageInTicks * 0.1F) * 0.45F * sleepProgress : 0.0F;
                // 基准 translate(0,-0.2,0) 保持不变；rotateX(180) 后本地 +Y 对应世界向下，正数即整体下沉
                poseStack.translate(0, -0.2 + (sleepDropPx + breathPx) / 16.0F, 0);
                VertexConsumer pigConsumer = bufferSource.getBuffer(pm.renderType(PIG_TEXTURE));
                pm.renderToBuffer(poseStack, pigConsumer, packedLight, OverlayTexture.NO_OVERLAY, -1);
            } finally {
                poseStack.popPose();
            }

            pigHead.visible = true;

            playerHead = playerModel.head;
            origX = playerHead.x;
            origY = playerHead.y;
            origZ = playerHead.z;
            origYRot = playerHead.yRot;
            origXRot = playerHead.xRot;
            headSaved = true;

            playerHead.x = pigHead.x + (PigFormOffsets.invertHeadX ? -PigFormOffsets.headX : PigFormOffsets.headX);
            playerHead.y = pigHead.y + (PigFormOffsets.invertHeadY ? -PigFormOffsets.headY : PigFormOffsets.headY);
            playerHead.z = pigHead.z + (PigFormOffsets.invertHeadZ ? -PigFormOffsets.headZ : PigFormOffsets.headZ) + 0.6F;

            float lookYawRad = (float) Math.toRadians(netHeadYaw - bodyYaw);
            float lookPitchRad = (float) Math.toRadians(Mth.clamp(headPitch, -80, 80));
            if (pigPoseModified) {
                // 睡姿：头随身体下沉（pigHead.y 已含下沉量），面朝前下方趴着睡
                playerHead.yRot = Mth.lerp(sleepProgress, lookYawRad, 0.0F);
                playerHead.xRot = Mth.lerp(sleepProgress, lookPitchRad, SLEEP_HEAD_PITCH_RAD);
            } else {
                playerHead.yRot = lookYawRad;
                playerHead.xRot = lookPitchRad;
            }

            UUID lookupUuid = (comp != null) ? comp.getSkinOwnerUuid() : player.getUUID();
            if (lookupUuid == null || lookupUuid.equals(Util.NIL_UUID))
                lookupUuid = player.getUUID();

            var skinManager = Minecraft.getInstance().getSkinManager();
            if (skinManager == null) {
                return;
            }
            var skin = skinManager.getInsecureSkin(new GameProfile(lookupUuid, player.getGameProfile().getName()));
            if (skin == null) {
                return;
            }
            ResourceLocation skinTexture = skin.texture();

            VertexConsumer headConsumer = bufferSource.getBuffer(RenderType.entityTranslucent(skinTexture));
            playerHead.render(poseStack, headConsumer, packedLight, OverlayTexture.NO_OVERLAY, -1);

            playerHat = playerModel.hat;
            origHatX = playerHat.x;
            origHatY = playerHat.y;
            origHatZ = playerHat.z;
            origHatYRot = playerHat.yRot;
            origHatXRot = playerHat.xRot;
            hatSaved = true;

            playerHat.x = playerHead.x;
            playerHat.y = playerHead.y;
            playerHat.z = playerHead.z;
            playerHat.yRot = playerHead.yRot;
            playerHat.xRot = playerHead.xRot;

            playerHat.render(poseStack, headConsumer, packedLight, OverlayTexture.NO_OVERLAY, -1);
        } finally {
            if (pigPoseModified) {
                pm.head.y = origPigHeadY;
                pm.rightFrontLeg.xRot = origRightFrontLegXRot;
                pm.leftFrontLeg.xRot = origLeftFrontLegXRot;
                pm.rightHindLeg.xRot = origRightHindLegXRot;
                pm.leftHindLeg.xRot = origLeftHindLegXRot;
            }
            if (pigHead != null) {
                pigHead.visible = true;
            }
            if (playerHead != null && headSaved) {
                playerHead.x = origX;
                playerHead.y = origY;
                playerHead.z = origZ;
                playerHead.yRot = origYRot;
                playerHead.xRot = origXRot;
            }
            if (playerHat != null && hatSaved) {
                playerHat.x = origHatX;
                playerHat.y = origHatY;
                playerHat.z = origHatZ;
                playerHat.yRot = origHatYRot;
                playerHat.xRot = origHatXRot;
            }
            poseStack.popPose();
        }
    }
}
