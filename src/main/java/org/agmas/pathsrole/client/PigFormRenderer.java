package org.agmas.pathsrole.client;

import com.mojang.authlib.GameProfile;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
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
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import com.mojang.math.Axis;
import org.agmas.pathsrole.cca.PathsroleComponents;
import org.joml.Matrix4f;
import org.agmas.pathsrole.game.roles.paths.abundance.pig.PigFormOffsets;
import org.agmas.pathsrole.game.roles.paths.abundance.pig.PigPlayerComponent;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

final class PigFormRenderer {

    private static final ResourceLocation PIG_TEXTURE =
            ResourceLocation.withDefaultNamespace("textures/entity/pig/pig.png");

    // 睡觉姿态参数（基于原版 PigModel / QuadrupedModel 模型数据，单位：模型像素，1 px = 1/16 格）：
    //  - 头 offset y=12（模型 y 8..16），躯干 offset y=11 绕 X 转 90° 后占 y=10..18（肚皮底 y=18），
    //    四腿 pivot y=18、脚底 y=24（站立时地面）；头/鼻在 -Z（前方），后腿 pivot z=7，前腿 pivot z=-5。
    //  - 腿的方块相对各自 pivot 为 y∈[0,6]、z∈[-2,2]；绕 X 旋转 θ 后腿尖 (y=6, z=0) 落在 (6cosθ, 6sinθ)：
    //      θ = -π/2 → 腿尖指向 -Z（前）；θ = +π/2 → 腿尖指向 +Z（后）。即前腿 -π/2 往前平伸、后腿 +π/2 往后平伸。
    /** 睡姿四腿水平外伸 90°：前腿向前（-Z，-π/2），后腿向后（+Z，+π/2），整体趴地摊开。 */
    private static final float SLEEP_LEG_SPLAY_RAD = (float) (Math.PI / 2.0);
    /** 整体下沉 6px（0.375 格）：趴地时肚皮底 y=18 落到地面 y=24；水平外伸的腿厚 4px（y 16..20）随之压到贴地。 */
    private static final float SLEEP_DROP_PX = 6.0F;
    /** 玩家头趴下时低头的目标俯仰角。 */
    private static final float SLEEP_HEAD_PITCH_RAD = 0.35F;
    /** 站姿 <-> 睡姿过渡时长（秒）。 */
    private static final float SLEEP_TRANSITION_SECONDS = 0.35F;
    /** 头顶大号 ZZZ：字号倍率（相对名牌基准 0.025 缩放）、离地基准高度（格）、前移到头顶的水平距离（格）。 */
    private static final float SLEEP_ZZZ_SCALE = 3.2F;
    private static final float SLEEP_ZZZ_HEIGHT = 1.05F;
    private static final float SLEEP_ZZZ_FORWARD = 0.35F;
    private static final int SLEEP_ZZZ_COLOR = 0xFFE8F4FF;
    private static final Component SLEEP_ZZZ_TEXT = Component.literal("ZZZ");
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
            // 四腿绕各自 pivot（y=18）水平外伸 90°：前腿向前（-Z）、后腿向后（+Z），像趴在地上把腿摊开
            pm.rightFrontLeg.xRot = Mth.lerp(s, pm.rightFrontLeg.xRot, -SLEEP_LEG_SPLAY_RAD);
            pm.leftFrontLeg.xRot = Mth.lerp(s, pm.leftFrontLeg.xRot, -SLEEP_LEG_SPLAY_RAD);
            pm.rightHindLeg.xRot = Mth.lerp(s, pm.rightHindLeg.xRot, SLEEP_LEG_SPLAY_RAD);
            pm.leftHindLeg.xRot = Mth.lerp(s, pm.leftHindLeg.xRot, SLEEP_LEG_SPLAY_RAD);
            // 模型坐标 +Y 向下：玩家头定位直接读取 pigHead.y，因此会随猪身一起下沉
            pm.head.y = origPigHeadY + SLEEP_DROP_PX * s;
        }

        // 头顶大号 ZZZ：在实体原点（未叠加猪身变换）的 PoseStack 上按镜头朝向做 billboard
        float bodyYaw = Mth.rotLerp(g, player.yBodyRotO, player.yBodyRot);
        if (pigPoseModified) {
            float yawRad = (float) Math.toRadians(bodyYaw);
            float forwardX = -Mth.sin(yawRad);
            float forwardZ = Mth.cos(yawRad);
            renderSleepZzz(poseStack, bufferSource, packedLight, sleepProgress, ageInTicks,
                    forwardX * SLEEP_ZZZ_FORWARD, forwardZ * SLEEP_ZZZ_FORWARD);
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

    /**
     * 睡觉时头顶飘浮的大号「ZZZ」：始终面向镜头（billboard），随睡姿进度从小放大并轻微上下浮动/呼吸缩放。
     * 只在睡姿过渡/趴睡期间调用；自身 pushPose/popPose 用 try/finally 保护，不污染外层渲染栈。
     */
    private static void renderSleepZzz(PoseStack poseStack, MultiBufferSource bufferSource, int packedLight,
                                       float sleepProgress, float ageInTicks, float offsetX, float offsetZ) {
        Minecraft client = Minecraft.getInstance();
        if (client.font == null || client.getEntityRenderDispatcher() == null) return;
        float s = Mth.clamp(sleepProgress, 0.0F, 1.0F);
        float bob = Mth.sin(ageInTicks * 0.12F) * 0.06F;
        float pulse = 1.0F + Mth.sin(ageInTicks * 0.18F) * 0.06F;
        float textScale = SLEEP_ZZZ_SCALE * (0.6F + 0.4F * s) * pulse;
        poseStack.pushPose();
        try {
            poseStack.translate(offsetX, SLEEP_ZZZ_HEIGHT * s + bob, offsetZ);
            poseStack.mulPose(client.getEntityRenderDispatcher().cameraOrientation());
            poseStack.scale(-0.025F * textScale, -0.025F * textScale, 0.025F * textScale);
            Matrix4f matrix = poseStack.last().pose();
            float halfWidth = client.font.width(SLEEP_ZZZ_TEXT) / 2.0F;
            client.font.drawInBatch(SLEEP_ZZZ_TEXT, -halfWidth, 0.0F, SLEEP_ZZZ_COLOR, true, matrix,
                    bufferSource, Font.DisplayMode.NORMAL, 0, packedLight);
        } finally {
            poseStack.popPose();
        }
    }
}
